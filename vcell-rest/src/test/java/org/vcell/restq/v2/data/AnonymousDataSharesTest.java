package org.vcell.restq.v2.data;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.vcell.api.dto.problem.ProblemType;
import org.vcell.restq.v2.problems.ProblemException;
import org.vcell.restq.v2.problems.ServiceUnavailableException;

/**
 * The anonymous shares of the data area and the size debit (docs/api-v2-anonymous-limits-design.md §3.2, §3.3, §4.2;
 * D20-5, D20-6; build step 2): {@link DataStorageWorkers}' {@code anonymous-workers}, {@link ByteReservations}'
 * {@code anonymous-inflight-bytes}, the debit of a reservation's size, the seam's answer, and the startup check. Each
 * fairness test has its control: with the share set to the whole budget, the same signed-in read is refused.
 */
@Tag("Fast")
public class AnonymousDataSharesTest {

    static final Duration TIMEOUT = Duration.ofMillis(300);
    static final Duration GUARD = Duration.ofSeconds(10);

    private final CountDownLatch storageAnswers = new CountDownLatch(1);
    private final List<AutoCloseable> closeables = new ArrayList<>();

    @AfterEach
    public void release() throws Exception {
        storageAnswers.countDown();
        for (AutoCloseable c : closeables) {
            c.close();
        }
    }

    /** An anonymous share that records its size debits. */
    static final class RecordingShare implements DataShare {
        final boolean anonymous;
        final List<Long> debits = new ArrayList<>();

        RecordingShare(boolean anonymous) {
            this.anonymous = anonymous;
        }

        @Override
        public boolean anonymous() {
            return anonymous;
        }

        @Override
        public synchronized void debitReservedBytes(long bytes) {
            debits.add(bytes);
        }
    }

    private static final DataShare ANONYMOUS = new RecordingShare(true);

    private DataStorageWorkers workers(int n, int anonymous) {
        DataStorageWorkers w = new DataStorageWorkers(n, 1, anonymous, TIMEOUT, SimulationDataStore.RETRY_AFTER_SECONDS);
        closeables.add(w);
        return w;
    }

    private String stalledRead() {
        while (true) {
            try {
                storageAnswers.await();
                return "late answer";
            } catch (InterruptedException ignored) {
                // a hard mount cannot be interrupted
            }
        }
    }

    private static ByteReservations budget(long bytes, long anonymousBytes) {
        return new ByteReservations(bytes, anonymousBytes, Duration.ofMinutes(5), ByteReservations.DEFAULT_UNWRITTEN_TIMEOUT, 10);
    }

    // ------------------------------------------------------------------ storage workers

    @Test
    public void aFullAnonymousWorkerShareIs503WithRetryAfter5AndSignedInReadsStillGetWorkers() {
        DataStorageWorkers w = workers(3, 1);
        assertTimeoutPreemptively(GUARD, () -> {
            // an anonymous read stalls: the whole anonymous share is held
            assertThrows(ServiceUnavailableException.class, () -> w.call(ANONYMOUS, "anonymous stall", this::stalledRead));
            assertEquals(1, w.anonymousBusy());
            ServiceUnavailableException refused = assertThrows(ServiceUnavailableException.class,
                    () -> w.call(ANONYMOUS, "anonymous", () -> "never"));
            assertEquals(ProblemType.SERVICE_UNAVAILABLE, refused.type());
            assertEquals(DataShare.ANONYMOUS_RETRY_AFTER_SECONDS, refused.retryAfterSeconds());
            assertEquals(5, refused.retryAfterSeconds());
            assertEquals(DataShare.ANONYMOUS_BUSY_DETAIL, refused.detail());
            assertEquals(1, w.busy(), "the refused anonymous read took no pod-wide worker");
            // fairness: a signed-in read still gets one of the workers the share leaves
            assertEquals("signed in", w.call(DataShare.SIGNED_IN, "signed in", () -> "signed in"));
            assertEquals("signed in", w.call("signed in", () -> "signed in"), "the share-less call is a signed-in read");
        });
    }

    /** Control: with the anonymous share set to every worker, anonymous stalls leave a signed-in read nothing. */
    @Test
    public void controlAShareOfEveryWorkerLeavesSignedInReadsNone() {
        DataStorageWorkers w = workers(2, 2);
        assertTimeoutPreemptively(GUARD, () -> {
            for (int i = 0; i < 2; i++) {
                assertThrows(ServiceUnavailableException.class, () -> w.call(ANONYMOUS, "anonymous stall", this::stalledRead));
            }
            ServiceUnavailableException refused = assertThrows(ServiceUnavailableException.class,
                    () -> w.call(DataShare.SIGNED_IN, "signed in", () -> "never"));
            assertEquals(30, refused.retryAfterSeconds(), "the pod-wide pool's 503");
        });
    }

    @Test
    public void anAnonymousReadRefusedByAFullPoolGivesItsSharePermitBack() {
        DataStorageWorkers w = workers(2, 1);
        assertTimeoutPreemptively(GUARD, () -> {
            for (int i = 0; i < 2; i++) {
                assertThrows(ServiceUnavailableException.class, () -> w.call(DataShare.SIGNED_IN, "signed-in stall", this::stalledRead));
            }
            ServiceUnavailableException refused = assertThrows(ServiceUnavailableException.class,
                    () -> w.call(ANONYMOUS, "anonymous", () -> "never"));
            assertEquals(30, refused.retryAfterSeconds(), "refused by the pod-wide pool, not by the share");
            assertEquals(0, w.anonymousBusy(), "the share's permit was given back");
        });
        storageAnswers.countDown();
        assertTimeoutPreemptively(GUARD, () -> {
            while (w.busy() > 0) {
                Thread.onSpinWait();
            }
            assertEquals("ok", w.call(ANONYMOUS, "anonymous", () -> "ok"));
            assertEquals(0, w.anonymousBusy(), "an ended anonymous read returns its share's permit");
        });
    }

    @Test
    public void anonymousWorkerSettingsAreChecked() {
        assertThrows(IllegalArgumentException.class, () -> new DataStorageWorkers(2, 1, 0, TIMEOUT, 30));
        assertThrows(IllegalArgumentException.class, () -> new DataStorageWorkers(2, 1, 3, TIMEOUT, 30));
        try (DataStorageWorkers w = new DataStorageWorkers(2, 1, TIMEOUT, 30)) {
            assertEquals(2, w.anonymousSize(), "without a share of its own, anonymous reads may take every worker");
        }
    }

    /**
     * Secondary storage (pre-merge review of #2435, item 1): anonymous reads stalled on a slow secondary server hold at
     * most {@code min(anonymous-workers, secondary-workers - 1)} secondary permits; the next anonymous secondary read is
     * {@code 503} with {@code Retry-After: 5}, and a signed-in secondary read still gets a permit.
     */
    @Test
    public void anonymousSecondaryReadsLeaveSignedInReadsASecondaryPermit() {
        DataStorageWorkers w = new DataStorageWorkers(8, 4, 4, TIMEOUT, SimulationDataStore.RETRY_AFTER_SECONDS);
        closeables.add(w);
        assertEquals(3, w.anonymousSecondarySize(), "min(anonymous-workers 4, secondary-workers 4 - 1)");
        assertTimeoutPreemptively(GUARD, () -> {
            for (int i = 0; i < 3; i++) {
                assertThrows(ServiceUnavailableException.class,
                        () -> w.call(ANONYMOUS, "anonymous secondary stall", () -> w.onSecondary("s", this::stalledRead)));
            }
            assertEquals(3, w.busyOnSecondary());
            ServiceUnavailableException refused = assertThrows(ServiceUnavailableException.class,
                    () -> w.call(ANONYMOUS, "anonymous secondary", () -> w.onSecondary("s", () -> "never")));
            assertEquals(5, refused.retryAfterSeconds());
            assertEquals(DataShare.ANONYMOUS_BUSY_DETAIL, refused.detail());
            assertEquals("signed in", w.call(DataShare.SIGNED_IN, "signed-in secondary",
                    () -> w.onSecondary("s", () -> "signed in")), "a signed-in secondary read still gets a permit");
        });
    }

    /** Control: without an anonymous share, anonymous stalls on secondary storage take every secondary permit. */
    @Test
    public void controlWithoutAShareAnonymousSecondaryStallsLeaveSignedInReadsNone() {
        DataStorageWorkers w = new DataStorageWorkers(8, 4, TIMEOUT, SimulationDataStore.RETRY_AFTER_SECONDS);
        closeables.add(w);
        assertTimeoutPreemptively(GUARD, () -> {
            for (int i = 0; i < 4; i++) {
                assertThrows(ServiceUnavailableException.class,
                        () -> w.call(ANONYMOUS, "anonymous secondary stall", () -> w.onSecondary("s", this::stalledRead)));
            }
            ServiceUnavailableException refused = assertThrows(ServiceUnavailableException.class,
                    () -> w.call(DataShare.SIGNED_IN, "signed-in secondary", () -> w.onSecondary("s", () -> "never")));
            assertEquals(30, refused.retryAfterSeconds(), "the secondary pool's 503");
        });
    }

    // ------------------------------------------------------------------ particles within the anonymous share

    /** Particles of species "A", one 40-byte line each. */
    static final class ParticleStorage implements DatasetStorage {
        final long particles;

        ParticleStorage(long particles) {
            this.particles = particles;
        }

        @Override
        public boolean onPrimary(org.vcell.util.document.SimResampleInfoProvider id) {
            return true;
        }

        @Override
        public String fingerprint(org.vcell.util.document.SimResampleInfoProvider id) {
            return "f";
        }

        @Override
        public StoredMetadata read(org.vcell.util.document.SimResampleInfoProvider id) {
            throw new AssertionError("info comes from the test");
        }

        @Override
        public ParticleFile particleFile(org.vcell.util.document.SimResampleInfoProvider id, double time) {
            return new ParticleFile("p:" + particles, 40 * particles);
        }

        @Override
        public void readParticles(org.vcell.util.document.SimResampleInfoProvider id, double time,
                                  cbit.vcell.simdata.ParticleDataBlock.ParticleSink sink) throws org.vcell.util.DataAccessException {
            for (long i = 0; i < particles; i++) {
                sink.accept("A", i, i, i);
            }
        }
    }

    /**
     * Pre-merge review of #2435, item 2: an anonymous particle read grows its reservation within the anonymous share, not
     * the pod's budget. A set of 131,073 particles fits a share sized for 140,000; growing it by doubling toward the
     * pod's limit would ask for 262,144 particles' worth, over the share, and refuse it {@code 413}.
     * <b>Control:</b> a set over the share is still {@code 413}, with "sign in".
     */
    @Test
    public void anAnonymousParticleSetThatFitsItsShareIsRead() throws Exception {
        org.vcell.restq.v2.arrow.BulkRepresentations.Form arrow = org.vcell.restq.v2.arrow.BulkRepresentations.Form.ARROW;
        DataStorageWorkers w = workers(2, 2);
        ByteReservations pod = budget(256L << 20, 256L << 20);   // only to size the share below
        ParticleReader sizer = new ParticleReader(() -> null, () -> w, () -> pod, d -> ParticleReaderTest.INFO,
                1L << 24, 100_000, 1 << 20);
        long share = sizer.heldWhileReading(140_000, arrow) + (1 << 16);
        ByteReservations b = budget(256L << 20, share);
        ResolvedDataset anonymousDataset = new ResolvedDataset(new org.vcell.util.document.KeyValue("1000"), 0,
                new org.vcell.util.document.KeyValue("1000"), ParticleReaderTest.OWNER, 1, true, ANONYMOUS);
        for (long particles : new long[]{131_073, 300_000}) {
            ParticleStorage storage = new ParticleStorage(particles);
            ParticleReader reader = new ParticleReader(() -> storage, () -> w, () -> b, d -> ParticleReaderTest.INFO,
                    1L << 24, 100_000, 1 << 20);
            if (particles < 140_000) {
                try (ParticleRead read = reader.read(anonymousDataset, 0, null, arrow)) {
                    assertEquals(particles, read.count());
                }
            } else {
                ProblemException e = assertThrows(ProblemException.class, () -> reader.read(anonymousDataset, 0, null, arrow));
                assertEquals(ProblemType.TOO_LARGE, e.type());
                assertTrue(e.detail().contains("Sign in"), e.detail());
            }
            assertEquals(0, b.reservedBytes());
        }
    }

    // ------------------------------------------------------------------ in-flight bytes

    @Test
    public void anAnonymousReadOverItsShareIs413WithSignInAndASignedInOneIsNot() {
        ByteReservations b = budget(1000, 400);
        ProblemException e = assertThrows(ProblemException.class, () -> b.open("anonymous", ANONYMOUS).resize(401));
        assertEquals(ProblemType.TOO_LARGE, e.type());
        assertFalse(e instanceof ServiceUnavailableException);
        assertTrue(e.detail().contains("Sign in"), e.detail());
        assertEquals(0, b.reservedBytes());
        assertEquals(0, b.anonymousReservedBytes());
        // control: the same size, signed in
        ByteReservations.Reservation signedIn = b.open("signed in");
        signedIn.resize(401);
        assertEquals(401, b.reservedBytes());
        // over the whole budget is the pod-wide 413 for everyone, without "sign in"
        ProblemException whole = assertThrows(ProblemException.class, () -> b.open("anonymous", ANONYMOUS).resize(1001));
        assertFalse(whole.detail().contains("Sign in"));
    }

    @Test
    public void aFullAnonymousByteShareIs503WithRetryAfter5AndSignedInReadsStillGetBytes() {
        ByteReservations b = budget(1000, 400);
        ByteReservations.Reservation held = b.open("anonymous held", ANONYMOUS);
        held.resize(400);
        assertEquals(400, b.anonymousReservedBytes());
        ServiceUnavailableException refused = assertThrows(ServiceUnavailableException.class,
                () -> b.open("anonymous", ANONYMOUS).resize(1));
        assertEquals(5, refused.retryAfterSeconds());
        assertEquals(DataShare.ANONYMOUS_BUSY_DETAIL, refused.detail());
        assertEquals(400, b.reservedBytes(), "the refused read holds nothing");
        // fairness: signed-in reads get the rest of the budget
        b.open("signed in").resize(600);
        assertEquals(1000, b.reservedBytes());
        // released: both counts go down, and the share serves again
        held.close();
        assertEquals(0, b.anonymousReservedBytes());
        assertEquals(600, b.reservedBytes());
        b.open("anonymous again", ANONYMOUS).resize(400);
    }

    /** Control: with the anonymous share set to the whole budget, anonymous reads can leave a signed-in read nothing. */
    @Test
    public void controlAShareOfTheWholeBudgetLeavesSignedInReadsNone() {
        ByteReservations b = budget(1000, 1000);
        b.open("anonymous held", ANONYMOUS).resize(1000);
        ServiceUnavailableException refused = assertThrows(ServiceUnavailableException.class, () -> b.open("signed in").resize(1));
        assertEquals(10, refused.retryAfterSeconds(), "the pod-wide budget's 503");
    }

    @Test
    public void anAnonymousReadRefusedByAFullBudgetGivesItsShareBack() {
        ByteReservations b = budget(1000, 400);
        b.open("signed in").resize(900);
        ServiceUnavailableException refused = assertThrows(ServiceUnavailableException.class,
                () -> b.open("anonymous", ANONYMOUS).resize(200));
        assertEquals(10, refused.retryAfterSeconds(), "refused by the pod-wide budget");
        assertEquals(0, b.anonymousReservedBytes(), "the share's bytes were given back");
    }

    @Test
    public void shrinkingAnAnonymousReservationReturnsShareBytes() {
        ByteReservations b = budget(1000, 400);
        ByteReservations.Reservation r = b.open("anonymous", ANONYMOUS);
        r.resize(400);
        r.resize(100);   // a function's arguments are gone
        assertEquals(100, b.anonymousReservedBytes());
        assertEquals(100, b.reservedBytes());
        b.open("another anonymous", ANONYMOUS).resize(300);
    }

    @Test
    public void aReservationsBudgetIsItsSharesCapacity() {
        ByteReservations b = budget(1000, 400);
        assertEquals(400, b.open("anonymous", ANONYMOUS).capacity());
        assertEquals(1000, b.open("signed in").capacity());
        assertSame(DataShare.SIGNED_IN, b.open("signed in").share());
    }

    @Test
    public void anonymousByteSettingsAreChecked() {
        assertThrows(IllegalArgumentException.class, () -> budget(1000, 0));
        assertThrows(IllegalArgumentException.class, () -> budget(1000, 1001));
        assertEquals(1000, new ByteReservations(1000, Duration.ofMinutes(5), 10).anonymousCapacity(),
                "without a share of its own, anonymous reads may take the whole budget");
    }

    // ------------------------------------------------------------------ the size debit (§3.2, D20-5)

    @Test
    public void theDebitIsTheMostBytesHeldChargedOnceWhenTheResponseStarts() {
        ByteReservations b = budget(1000, 1000);
        RecordingShare share = new RecordingShare(true);
        ByteReservations.Reservation r = b.open("field", share);
        r.resize(300);
        r.resize(800);   // a function's arguments while it is evaluated
        r.resize(200);   // the response's own arrays
        assertTrue(share.debits.isEmpty(), "nothing is charged before the read is done");
        assertTrue(r.start());
        assertEquals(List.of(800L), share.debits, "charged after admission, at the most the read held");
        r.close();
        assertEquals(List.of(800L), share.debits, "once");
    }

    @Test
    public void aReadWhoseResponseNeverStartsIsChargedWhenReleased() {
        ByteReservations b = budget(1000, 1000);
        RecordingShare share = new RecordingShare(true);
        ByteReservations.Reservation r = b.open("field", share);
        r.resize(500);
        r.close();   // the request gave up, or the response was abandoned
        assertEquals(List.of(500L), share.debits);
    }

    @Test
    public void aRefusedReadIsNotCharged() {
        ByteReservations b = budget(1000, 400);
        RecordingShare share = new RecordingShare(true);
        ByteReservations.Reservation r = b.open("field", share);
        assertThrows(ProblemException.class, () -> r.resize(401));
        r.close();
        assertTrue(share.debits.isEmpty(), "nothing was held, nothing is charged (the request's own token was)");
    }

    @Test
    public void aSignedInShareIsChargedThroughItsShareToo() {
        // the reservation charges whatever share it has; SIGNED_IN's debit is a no-op (D20-14). Recorded here with a
        // signed-in recording share, so that a change that skipped non-anonymous shares would be seen as a change.
        ByteReservations b = budget(1000, 400);
        RecordingShare share = new RecordingShare(false);
        ByteReservations.Reservation r = b.open("field", share);
        r.resize(900);
        r.start();
        assertEquals(List.of(900L), share.debits);
        assertEquals(0, b.anonymousReservedBytes(), "a signed-in reservation takes nothing of the anonymous share");
    }

    // ------------------------------------------------------------------ the seam

    @Test
    public void theAnonymousShareChargesItsCapturedDebitAndNeverThrows() {
        List<Long> charged = new ArrayList<>();
        DataShare anonymous = LimiterDataShareCallers.anonymous(bytes -> {
            charged.add(bytes);
            return bytes / (8L << 20);
        });
        assertTrue(anonymous.anonymous());
        anonymous.debitReservedBytes(24L << 20);
        assertEquals(List.of(24L << 20), charged, "the bytes reach the captured debit");
        DataShare failing = LimiterDataShareCallers.anonymous(bytes -> {
            throw new IllegalStateException("no request");
        });
        assertDoesNotThrow(() -> failing.debitReservedBytes(1L << 30), "a read already answered is never failed by its debit");
        assertDoesNotThrow(() -> LimiterDataShareCallers.anonymous(
                org.vcell.restq.limits.AnonymousLimits.NO_DEBIT).debitReservedBytes(1L << 30));
    }

    // ------------------------------------------------------------------ the startup check (§4.2)

    @Test
    public void theDefaultSharesPassTheStartupCheck() {
        assertDoesNotThrow(() -> AnonymousDataSharesCheck.check(16, 4, 4, 268_435_456L, 100_663_296L));
        assertEquals(100_663_296L, AnonymousDataSharesCheck.DEFAULT_ANONYMOUS_INFLIGHT_BYTES);
        assertDoesNotThrow(() -> AnonymousDataSharesCheck.check(16, 4, 15, 268_435_456L, 268_435_456L - (64L << 20)),
                "exactly one worker and 64 MB left");
    }

    @Test
    public void sharesThatLeaveSignedInReadsTooLittleAreRefused() {
        assertThrows(IllegalStateException.class, () -> AnonymousDataSharesCheck.check(16, 4, 16, 268_435_456L, 100_663_296L));
        assertThrows(IllegalStateException.class, () -> AnonymousDataSharesCheck.check(16, 4, 0, 268_435_456L, 100_663_296L));
        IllegalStateException bytes = assertThrows(IllegalStateException.class,
                () -> AnonymousDataSharesCheck.check(16, 4, 4, 268_435_456L, 268_435_456L - (64L << 20) + 1));
        assertTrue(bytes.getMessage().contains("vcell.api.data.anonymous-inflight-bytes"));
        assertThrows(IllegalStateException.class, () -> AnonymousDataSharesCheck.check(16, 4, 4, 268_435_456L, 0));
        IllegalStateException secondary = assertThrows(IllegalStateException.class,
                () -> AnonymousDataSharesCheck.check(16, 1, 4, 268_435_456L, 100_663_296L));
        assertTrue(secondary.getMessage().contains("vcell.api.data.secondary-workers"));
        assertDoesNotThrow(() -> AnonymousDataSharesCheck.check(16, 2, 4, 268_435_456L, 100_663_296L),
                "2 secondary permits: one for anonymous reads, one kept for signed-in reads");
    }
}
