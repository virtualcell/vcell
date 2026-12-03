package org.vcell.restq.v2.data;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

import cbit.vcell.simdata.ParticleDataBlock;
import cbit.vcell.solver.VCSimulationDataIdentifier;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.vcell.api.dto.data.DatasetInfo;
import org.vcell.api.dto.data.DatasetOutputs;
import org.vcell.api.dto.data.ResultsFormat;
import org.vcell.api.dto.problem.ProblemType;
import org.vcell.restq.v2.arrow.BulkRepresentations;
import org.vcell.restq.v2.problems.ProblemException;
import org.vcell.util.DataAccessException;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.User;

/**
 * {@link ParticleReader}'s memory accounting (#2421 review; docs/api-v2-field-values-mesh-design.md §4.3, step 8): the
 * read never holds more particles than its reservation covers at {@link ParticleReader#READ_BYTES_PER_PARTICLE} bytes
 * each, a set no reservation could hold is refused at its first particle over the limit, not after the whole file is
 * read, and a read whose request gave up stops within a few lines. Each with a negative control: the accounting before
 * the review reads such a set whole while holding far more than it reserved.
 *
 * <p>Storage is a stand-in that delivers synthetic particles to the reader's sink one at a time, as a file of any size
 * would, and records how many it delivered and whether each was covered by the reservation when it was kept.
 */
@Tag("Fast")
@ResourceLock("arrowAllocator")
public class ParticleReaderTest {

    static final User OWNER = new User("schaff", new KeyValue("17"));
    static final ResolvedDataset DATASET = new ResolvedDataset(new KeyValue("1000"), 0, new KeyValue("1000"), OWNER, 1, true);
    static final DatasetInfo INFO = new DatasetInfo("1000", 0, "1000", "v", true, ResultsFormat.FINITE_VOLUME,
            List.of(0.0, 1.0), List.of(), new DatasetOutputs(true, false), null, null, null, null, null);

    /** 8 MB: a budget a 10 M particle set (840 MB while read) is far over. */
    static final long CAPACITY = 8L << 20;

    private final DataStorageWorkers workers = new DataStorageWorkers(2, 1, Duration.ofSeconds(30), 30);
    private final ByteReservations reservations = new ByteReservations(CAPACITY, Duration.ofMinutes(5), 10);

    @AfterEach
    public void close() {
        workers.close();
    }

    /**
     * Delivers {@code particles} particles of species "A" (a file of {@code particles} lines of 40 bytes), checking at
     * each that the reservation covers the particles delivered so far.
     */
    final class SyntheticStorage implements DatasetStorage {
        final long particles;
        final AtomicLong delivered = new AtomicLong();
        final AtomicLong uncovered = new AtomicLong();
        final AtomicLong mostReserved = new AtomicLong();
        volatile CountDownLatch slow;              // when set, each particle waits a little (a slow storage)
        final CountDownLatch finished = new CountDownLatch(1);
        final AtomicReference<Throwable> stoppedBy = new AtomicReference<>();

        SyntheticStorage(long particles) {
            this.particles = particles;
        }

        @Override
        public boolean onPrimary(VCSimulationDataIdentifier id) {
            return true;
        }

        @Override
        public String fingerprint(VCSimulationDataIdentifier id) {
            return "f";
        }

        @Override
        public StoredMetadata read(VCSimulationDataIdentifier id) {
            throw new AssertionError("info comes from the test");
        }

        @Override
        public ParticleFile particleFile(VCSimulationDataIdentifier id, double time) {
            return new ParticleFile("p:" + particles, 40 * particles);
        }

        @Override
        public void readParticles(VCSimulationDataIdentifier id, double time, ParticleDataBlock.ParticleSink sink)
                throws DataAccessException {
            try {
                for (long i = 0; i < particles; i++) {
                    if (slow != null && i % 64 == 0) {
                        try {
                            Thread.sleep(1);
                        } catch (InterruptedException ignored) {
                            // as a hard mount: not interruptible
                        }
                    }
                    sink.accept("A", i, i, i);
                    long n = delivered.incrementAndGet();
                    long reserved = reservations.reservedBytes();
                    mostReserved.accumulateAndGet(reserved, Math::max);
                    if (ParticleReader.READ_BYTES_PER_PARTICLE * Math.max(n, 1024) > reserved) {
                        uncovered.incrementAndGet();
                    }
                }
            } catch (RuntimeException | DataAccessException e) {
                stoppedBy.set(e);
                throw e;
            } finally {
                finished.countDown();
            }
        }
    }

    private ParticleReader reader(DatasetStorage storage, long maxParticles, long jsonMax) {
        return new ParticleReader(() -> storage, () -> workers, () -> reservations, d -> INFO, maxParticles, jsonMax,
                1 << 20);
    }

    @Test
    public void aSetFittingTheBudgetIsReadWithEveryParticleCovered() throws Exception {
        SyntheticStorage s = new SyntheticStorage(20_000);
        try (ParticleRead read = reader(s, 1L << 24, 100_000).read(DATASET, 0, null, BulkRepresentations.Form.ARROW)) {
            assertEquals(20_000, read.count());
            assertTrue(read.reservedBytes() > 0);
        }
        assertEquals(0, s.uncovered.get(), "every particle kept was covered by the reservation");
        assertEquals(0, reservations.reservedBytes());
    }

    /**
     * A 10 M particle set over an 8 MB budget: 413 at its first particle over what the budget can hold, after reading
     * under a hundred thousand of its lines, never holding more than reserved, and never reserving more than the budget.
     */
    @Test
    public void aSetNoReservationCouldHoldIsRefusedEarly() {
        SyntheticStorage s = new SyntheticStorage(10_000_000);
        ParticleReader reader = reader(s, 1L << 24, 100_000);
        long limit = reader.particleLimit(BulkRepresentations.Form.ARROW, CAPACITY);
        assertTrue(limit < 100_000, "the budget's own limit: " + limit);
        ProblemException e = assertThrows(ProblemException.class,
                () -> reader.read(DATASET, 0, null, BulkRepresentations.Form.ARROW));
        assertEquals(ProblemType.TOO_LARGE, e.type());
        assertEquals(limit, s.delivered.get(), "refused at the first particle over the limit");
        assertEquals(0, s.uncovered.get(), "every particle kept was covered by the reservation");
        assertTrue(s.mostReserved.get() <= CAPACITY);
        assertEquals(0, reservations.reservedBytes(), "released");
    }

    /** The JSON cap is a limit too: refused at its first particle over it. */
    @Test
    public void theJsonCapRefusesEarly() {
        SyntheticStorage s = new SyntheticStorage(1_000_000);
        ProblemException e = assertThrows(ProblemException.class,
                () -> reader(s, 1L << 24, 3_000).read(DATASET, 0, null, BulkRepresentations.Form.JSON));
        assertEquals(ProblemType.TOO_LARGE, e.type());
        assertEquals(1_000, s.delivered.get());
        assertTrue(e.detail().contains("JSON"), e.detail());
    }

    /**
     * Negative control: the accounting before the review reserves at most a quarter of the budget once and checks only
     * {@code field-max-values}, so the same kind of set is read far past what is reserved before its 413. (Smaller than
     * the 10 M of the review's example, so the test stays light: 400,000 particles, 34 MB while read, 2 MB reserved.)
     */
    @Test
    public void theOldAccountingHoldsFarMoreThanItReserved() {
        SyntheticStorage s = new SyntheticStorage(400_000);
        ParticleReader reader = reader(s, 300_000, 100_000);
        reader.oldAccountingForTesting = true;
        ProblemException e = assertThrows(ProblemException.class,
                () -> reader.read(DATASET, 0, null, BulkRepresentations.Form.ARROW));
        assertEquals(ProblemType.TOO_LARGE, e.type());
        assertEquals(300_000, s.delivered.get(), "read to field-max-values, far past the budget's limit");
        assertTrue(s.uncovered.get() > 200_000, "particles kept beyond the reservation: " + s.uncovered.get());
        // the fixed accounting on the same set: refused at the budget's limit, nothing uncovered
        SyntheticStorage fixed = new SyntheticStorage(400_000);
        ParticleReader r = reader(fixed, 300_000, 100_000);
        assertThrows(ProblemException.class, () -> r.read(DATASET, 0, null, BulkRepresentations.Form.ARROW));
        assertEquals(r.particleLimit(BulkRepresentations.Form.ARROW, CAPACITY), fixed.delivered.get());
        assertEquals(0, fixed.uncovered.get());
    }

    /**
     * A read whose request gave up (the worker timeout) cannot be interrupted, but it stops within a few lines once its
     * reservation is closed, instead of reading the rest of the file uncounted.
     */
    @Test
    public void aTimedOutReadStopsPromptly() throws Exception {
        DataStorageWorkers quick = new DataStorageWorkers(1, 1, Duration.ofMillis(200), 30);
        try {
            SyntheticStorage s = new SyntheticStorage(50_000_000);   // about 13 minutes at this pace
            s.slow = new CountDownLatch(1);
            ParticleReader reader = new ParticleReader(() -> s, () -> quick, () -> reservations, d -> INFO, 1L << 24,
                    100_000, 1 << 20);
            ProblemException e = assertThrows(ProblemException.class,
                    () -> reader.read(DATASET, 0, "A", BulkRepresentations.Form.ARROW));
            assertEquals(ProblemType.SERVICE_UNAVAILABLE, e.type());
            assertTrue(s.finished.await(2, TimeUnit.SECONDS), "the read stopped after its request gave up");
            assertTrue(s.stoppedBy.get() instanceof ProblemException, String.valueOf(s.stoppedBy.get()));
            assertTrue(s.delivered.get() < 1_000_000, "delivered " + s.delivered.get());
            assertEquals(0, reservations.reservedBytes());
        } finally {
            quick.close();
        }
    }
}
