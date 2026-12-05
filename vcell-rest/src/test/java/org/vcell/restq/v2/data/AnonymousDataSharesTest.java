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

    // ------------------------------------------------------------------ waiting for the worker share (2026-12-04)

    /** {@code n} workers, an anonymous share of {@code anonymous}, its queue: wait and size; the read timeout 10 s. */
    private DataStorageWorkers queued(int n, int anonymous, Duration wait, int queueMax) {
        DataStorageWorkers w = new DataStorageWorkers(n, 2, anonymous, wait, queueMax, Duration.ofSeconds(10),
                SimulationDataStore.RETRY_AFTER_SECONDS);
        closeables.add(w);
        return w;
    }

    /** Holds one anonymous permit of {@code w} with a read that waits for {@code until}, on its own thread. */
    private static Thread holdOne(DataStorageWorkers w, DataShare share, CountDownLatch until) {
        int before = w.anonymousBusy();
        Thread t = new Thread(() -> {
            try {
                w.call(share, "held", () -> {
                    until.await();
                    return null;
                });
            } catch (Exception ignored) {
                // released
            }
        }, "held-anonymous-read");
        t.setDaemon(true);
        t.start();
        while (w.anonymousBusy() <= before) {
            Thread.onSpinWait();
        }
        return t;
    }

    /** Runs an anonymous read of {@code share} on its own thread; its answer, or the exception it threw. */
    private static java.util.concurrent.CompletableFuture<Object> readOnItsOwnThread(DataStorageWorkers w, DataShare share) {
        java.util.concurrent.CompletableFuture<Object> answer = new java.util.concurrent.CompletableFuture<>();
        Thread t = new Thread(() -> {
            try {
                answer.complete(w.call(share, "queued anonymous read", () -> "read"));
            } catch (Exception e) {
                answer.complete(e);
            }
        }, "queued-anonymous-read");
        t.setDaemon(true);
        t.start();
        return answer;
    }

    private static void awaitWaiting(DataStorageWorkers w, int n) {
        while (w.anonymousWaiting() != n) {
            Thread.onSpinWait();
        }
    }

    @Test
    public void aReadThatFindsTheShareFullWaitsAndIsServedWhenAPermitFrees() {
        DataStorageWorkers w = queued(8, 4, Duration.ofSeconds(5), 50);
        List<CountDownLatch> holds = new ArrayList<>();
        assertTimeoutPreemptively(GUARD, () -> {
            for (int i = 0; i < 4; i++) {
                CountDownLatch l = new CountDownLatch(1);
                holds.add(l);
                holdOne(w, ANONYMOUS, l);
            }
            java.util.concurrent.CompletableFuture<Object> fifth = readOnItsOwnThread(w, ANONYMOUS);
            awaitWaiting(w, 1);
            assertFalse(fifth.isDone(), "it waits");
            assertEquals(4, w.busy(), "waiting takes no storage worker");
            holds.get(0).countDown();
            assertEquals("read", fifth.get());
            assertEquals(0, w.anonymousWaiting());
        });
        holds.forEach(CountDownLatch::countDown);
    }

    /** Control: with the wait at 0, the same fifth read is the share's 503 at once. */
    @Test
    public void controlWithNoWaitTheFifthReadIs503AtOnce() {
        DataStorageWorkers w = queued(8, 4, Duration.ZERO, 50);
        CountDownLatch held = new CountDownLatch(1);
        assertTimeoutPreemptively(GUARD, () -> {
            for (int i = 0; i < 4; i++) {
                holdOne(w, ANONYMOUS, held);
            }
            ServiceUnavailableException refused = assertThrows(ServiceUnavailableException.class,
                    () -> w.call(ANONYMOUS, "fifth", () -> "never"));
            assertEquals(5, refused.retryAfterSeconds());
            assertEquals(0, w.anonymousWaiting());
        });
        held.countDown();
    }

    @Test
    public void aFullQueueIs503AtOnceAndAWaitThatTimesOutIs503WithRetryAfter() {
        DataStorageWorkers w = queued(4, 1, Duration.ofMillis(600), 1);
        CountDownLatch held = new CountDownLatch(1);
        assertTimeoutPreemptively(GUARD, () -> {
            holdOne(w, ANONYMOUS, held);
            java.util.concurrent.CompletableFuture<Object> waiting = readOnItsOwnThread(w, ANONYMOUS);
            awaitWaiting(w, 1);
            long start = System.nanoTime();
            ServiceUnavailableException full = assertThrows(ServiceUnavailableException.class,
                    () -> w.call(ANONYMOUS, "the queue is full", () -> "never"));
            assertTrue(System.nanoTime() - start < java.util.concurrent.TimeUnit.MILLISECONDS.toNanos(300), "at once");
            assertEquals(5, full.retryAfterSeconds());
            Object timedOut = waiting.get();
            assertTrue(timedOut instanceof ServiceUnavailableException, String.valueOf(timedOut));
            assertEquals(5, ((ServiceUnavailableException) timedOut).retryAfterSeconds());
            assertEquals(DataShare.ANONYMOUS_BUSY_DETAIL, ((ServiceUnavailableException) timedOut).detail());
            assertEquals(0, w.anonymousWaiting());
            assertEquals(1, w.anonymousBusy(), "the timed-out read never took a permit");
        });
        held.countDown();
    }

    @Test
    public void aReadWhoseClientLeftGivesUpItsPlaceWithoutAPermit() {
        DataStorageWorkers w = queued(4, 1, Duration.ofSeconds(8), 50);
        CountDownLatch held = new CountDownLatch(1);
        java.util.concurrent.atomic.AtomicBoolean gone = new java.util.concurrent.atomic.AtomicBoolean();
        DataShare leaving = new DataShare() {
            @Override
            public boolean anonymous() {
                return true;
            }

            @Override
            public void debitReservedBytes(long bytes) {
            }

            @Override
            public boolean clientGone() {
                return gone.get();
            }
        };
        assertTimeoutPreemptively(GUARD, () -> {
            holdOne(w, ANONYMOUS, held);
            java.util.concurrent.CompletableFuture<Object> waiting = readOnItsOwnThread(w, leaving);
            awaitWaiting(w, 1);
            long start = System.nanoTime();
            gone.set(true);
            Object answer = waiting.get();
            assertTrue(answer instanceof ServiceUnavailableException, String.valueOf(answer));
            assertTrue(System.nanoTime() - start < java.util.concurrent.TimeUnit.SECONDS.toNanos(2), "well before the wait ends");
            assertEquals(0, w.anonymousWaiting(), "the gauge is back to 0");
            assertEquals(1, w.anonymousBusy(), "no permit was taken or leaked");
        });
        held.countDown();
        assertTimeoutPreemptively(GUARD, () -> {
            while (w.anonymousBusy() > 0) {
                Thread.onSpinWait();
            }
            assertEquals("ok", w.call(ANONYMOUS, "after", () -> "ok"));
        });
    }

    @Test
    public void signedInReadsNeverQueueBehindAnonymousOnes() {
        DataStorageWorkers w = queued(3, 1, Duration.ofSeconds(5), 50);
        CountDownLatch held = new CountDownLatch(1);
        assertTimeoutPreemptively(GUARD, () -> {
            holdOne(w, ANONYMOUS, held);
            java.util.concurrent.CompletableFuture<Object> waiting = readOnItsOwnThread(w, ANONYMOUS);
            awaitWaiting(w, 1);
            assertEquals("signed in", w.call(DataShare.SIGNED_IN, "signed in", () -> "signed in"), "served at once");
            held.countDown();
            assertEquals("read", waiting.get());
        });
    }

    @Test
    public void aReadOnAStorageWorkerNeverWaitsForTheShare() {
        // a read already on a storage worker holds a worker: it must not wait (it is refused at once, as before)
        DataStorageWorkers w = queued(4, 1, Duration.ofSeconds(5), 50);
        assertTimeoutPreemptively(GUARD, () -> {
            Object nested = w.call(ANONYMOUS, "outer", () -> {
                try {
                    return w.call(ANONYMOUS, "nested", () -> "never");
                } catch (ServiceUnavailableException e) {
                    return e;
                }
            });
            assertTrue(nested instanceof ServiceUnavailableException, String.valueOf(nested));
        });
    }

    @Test
    public void queueSettingsAreChecked() {
        assertDoesNotThrow(() -> AnonymousDataSharesCheck.checkQueue(Duration.ofSeconds(10), 50));
        assertDoesNotThrow(() -> AnonymousDataSharesCheck.checkQueue(Duration.ZERO, 0));
        assertThrows(IllegalStateException.class, () -> AnonymousDataSharesCheck.checkQueue(Duration.ofSeconds(21), 50));
        assertThrows(IllegalStateException.class, () -> AnonymousDataSharesCheck.checkQueue(Duration.ofSeconds(-1), 50));
        assertThrows(IllegalStateException.class, () -> AnonymousDataSharesCheck.checkQueue(Duration.ofSeconds(10), -1));
    }

    // ------------------------------------------------------------------ arrival order (lead architect, 2026-12-04)

    /**
     * Waiting reads are served in arrival order: with the share full, 6 readers queue one after another (each joins
     * only once the one before it waits), the held read ends, and each queued read, when served, ends at once and so
     * frees the permit for the next. They run in the order they arrived. That half alone would pass with a timed
     * {@code Semaphore.tryAcquire} too (AQS queues timed waiters in order); what shows arrival order is the second half,
     * the newcomer: one that does not wait never takes a permit freed while others wait (it is handed to the first
     * waiter), where a {@code Semaphore}'s plain {@code tryAcquire()} barges (the control below).
     */
    @Test
    public void waitingReadsAreServedInArrivalOrderAndANewcomerNeverJumpsTheQueue() {
        DataStorageWorkers w = queued(8, 1, Duration.ofSeconds(8), 50);
        CountDownLatch held = new CountDownLatch(1);
        List<Integer> served = java.util.Collections.synchronizedList(new ArrayList<>());
        assertTimeoutPreemptively(GUARD, () -> {
            holdOne(w, ANONYMOUS, held);
            List<Thread> readers = new ArrayList<>();
            for (int i = 0; i < 6; i++) {
                int n = i;
                Thread t = new Thread(() -> {
                    try {
                        w.call(ANONYMOUS, "reader " + n, () -> served.add(n));
                    } catch (Exception e) {
                        served.add(-1 - n);
                    }
                }, "ordered-reader-" + n);
                t.setDaemon(true);
                t.start();
                readers.add(t);
                awaitWaiting(w, i + 1);   // the next reader joins only once this one waits: a known order
            }
            held.countDown();
            for (Thread t : readers) {
                t.join();
            }
            assertEquals(List.of(0, 1, 2, 3, 4, 5), served, "first come, first served");
        });
        // a newcomer that may not wait, at the moment a permit is freed while someone waits, gets nothing
        org.vcell.restq.limits.QueuedPermits permits = new org.vcell.restq.limits.QueuedPermits(1, 10);
        for (int round = 0; round < 1000; round++) {
            org.vcell.restq.limits.QueuedPermits.Ticket holder = permits.acquire(true);
            org.vcell.restq.limits.QueuedPermits.Ticket waiter = permits.acquire(true);
            assertTrue(waiter.queued());
            permits.release();   // the holder's permit, freed with a waiter queued
            assertEquals(org.vcell.restq.limits.QueuedPermits.State.REFUSED, permits.acquire(false).state(),
                    "round " + round + ": the newcomer barged");
            assertEquals(org.vcell.restq.limits.QueuedPermits.State.GRANTED, waiter.state(), "handed to the waiter");
            permits.release();
            assertEquals(0, permits.inUse());
            assertFalse(holder.queued());
        }
    }

    /**
     * The negative control: a {@link java.util.concurrent.Semaphore} with a waiter queued lets a newcomer's plain
     * {@code tryAcquire()} take a permit the moment it is released, ahead of the waiter: unfair, and even fair (the
     * barging {@code tryAcquire()} ignores fairness). The releasing thread asks at once; the waiter must first be woken.
     * Repeated until it happens (it does on the first round in practice), so the test that the queue above prevents it
     * is one that could fail.
     */
    @Test
    public void controlASemaphoreLetsANewcomerTakeAPermitAheadOfAWaiter() throws Exception {
        for (boolean fair : new boolean[]{false, true}) {
            boolean barged = false;
            for (int round = 0; round < 200 && !barged; round++) {
                java.util.concurrent.Semaphore s = new java.util.concurrent.Semaphore(1, fair);
                s.acquire();
                java.util.concurrent.CountDownLatch waiting = new java.util.concurrent.CountDownLatch(1);
                Thread waiter = new Thread(() -> {
                    try {
                        waiting.countDown();
                        if (s.tryAcquire(5, java.util.concurrent.TimeUnit.SECONDS)) {
                            s.release();
                        }
                    } catch (InterruptedException ignored) {
                        // done
                    }
                });
                waiter.setDaemon(true);
                waiter.start();
                waiting.await();
                while (!s.hasQueuedThreads()) {
                    Thread.onSpinWait();
                }
                s.release();
                if (s.tryAcquire()) {   // the newcomer, at the moment the permit is freed
                    barged = true;
                    s.release();
                }
                waiter.join();
            }
            assertTrue(barged, "a newcomer took the permit ahead of the waiter (fair=" + fair + ")");
        }
    }

    @Test
    public void theSharesRetryAfterAndSecondaryCapAreSettings() {
        // amended 2026-12-04: tunable per site; a timed-out or full share answers the configured Retry-After
        DataStorageWorkers w = new DataStorageWorkers(4, 3, 1, 1, Duration.ZERO, 0, 7, Duration.ofSeconds(10),
                SimulationDataStore.RETRY_AFTER_SECONDS);
        closeables.add(w);
        CountDownLatch held = new CountDownLatch(1);
        assertTimeoutPreemptively(GUARD, () -> {
            holdOne(w, ANONYMOUS, held);
            ServiceUnavailableException refused = assertThrows(ServiceUnavailableException.class,
                    () -> w.call(ANONYMOUS, "full", () -> "never"));
            assertEquals(7, refused.retryAfterSeconds());
        });
        held.countDown();
        assertEquals(1, w.anonymousSecondarySize(), "set, not min(1, 3 - 1)");
        // the control: the defaults
        assertEquals(2, new DataStorageWorkers(4, 3, 2, 0, Duration.ZERO, 0, 5, Duration.ofSeconds(10), 30).anonymousSecondarySize(),
                "0 is the default: min(anonymous-workers 2, secondary-workers 3 - 1)");
        ByteReservations bytes = new ByteReservations(1000, 100, Duration.ofMinutes(5), ByteReservations.DEFAULT_UNWRITTEN_TIMEOUT, 10, 6);
        ByteReservations.Reservation first = bytes.open("first", ANONYMOUS);
        first.resize(90);
        ServiceUnavailableException full = assertThrows(ServiceUnavailableException.class,
                () -> bytes.open("second", ANONYMOUS).resize(20));
        assertEquals(6, full.retryAfterSeconds());
        first.close();
        assertDoesNotThrow(() -> AnonymousDataSharesCheck.checkTunables(4, 0, 5));
        assertDoesNotThrow(() -> AnonymousDataSharesCheck.checkTunables(4, 3, 10));
        assertThrows(IllegalStateException.class, () -> AnonymousDataSharesCheck.checkTunables(4, 4, 5));
        assertThrows(IllegalStateException.class, () -> AnonymousDataSharesCheck.checkTunables(4, 0, 11));
        assertThrows(IllegalStateException.class, () -> AnonymousDataSharesCheck.checkTunables(4, 0, 0));
    }

    /** An anonymous share of one request, with its lease. */
    private static DataShare leased(AnonymousLease lease) {
        return new DataShare() {
            @Override
            public boolean anonymous() {
                return true;
            }

            @Override
            public void debitReservedBytes(long bytes) {
            }

            @Override
            public AnonymousLease lease() {
                return lease;
            }
        };
    }

    @Test
    public void aRequestsLaterReadsReuseItsPermitAndItIsGivenBackWhenTheRequestEnds() {
        // review of #2450, item 1: one wait per request; the permit is held from the first read to the request's end
        DataStorageWorkers w = queued(4, 1, Duration.ofSeconds(8), 50);
        AnonymousLease lease = new AnonymousLease();
        DataShare request = leased(lease);
        CountDownLatch held = new CountDownLatch(1);
        assertTimeoutPreemptively(GUARD, () -> {
            assertEquals("first", w.call(request, "first read", () -> "first"));
            assertTrue(lease.holds(), "held between the request's reads");
            assertEquals(1, w.anonymousBusy());
            // another request now waits for the share; this request's second read does not queue behind it
            java.util.concurrent.CompletableFuture<Object> other = readOnItsOwnThread(w, ANONYMOUS);
            awaitWaiting(w, 1);
            assertEquals("second", w.call(request, "second read", () -> "second"));
            assertEquals(1, w.anonymousWaits(), "only the other request waited");
            assertFalse(other.isDone());
            lease.end();   // the request's work is done: its permit goes to the waiter
            assertEquals("read", other.get());
            assertFalse(lease.holds());
            // a read still on a worker when the request ends keeps the permit until it finishes
            AnonymousLease stalled = new AnonymousLease();
            java.util.concurrent.CompletableFuture<Object> slow = new java.util.concurrent.CompletableFuture<>();
            Thread t = new Thread(() -> {
                try {
                    slow.complete(w.call(leased(stalled), "slow", () -> {
                        held.await();
                        return "slow";
                    }));
                } catch (Exception e) {
                    slow.complete(e);
                }
            });
            t.setDaemon(true);
            t.start();
            while (!stalled.holds()) {
                Thread.onSpinWait();
            }
            stalled.end();
            assertTrue(stalled.holds(), "the read is still on its worker");
            assertEquals(1, w.anonymousBusy());
            held.countDown();
            assertEquals("slow", slow.get());
            while (w.anonymousBusy() > 0) {
                Thread.onSpinWait();
            }
            assertFalse(stalled.holds());
        });
        held.countDown();
    }

    @Test
    public void theTwoWaitsTogetherStayUnderTheDesktopsTimeout() {
        // review of #2450, item 1: the limiter's wait and the share's wait add up; the desktop gives up after 30 s
        assertDoesNotThrow(() -> AnonymousDataSharesCheck.checkCombinedWait(Duration.ofSeconds(10), Duration.ofSeconds(10)));
        assertDoesNotThrow(() -> AnonymousDataSharesCheck.checkCombinedWait(Duration.ofSeconds(20), Duration.ZERO));
        assertThrows(IllegalStateException.class,
                () -> AnonymousDataSharesCheck.checkCombinedWait(Duration.ofSeconds(10), Duration.ofSeconds(11)));
        assertThrows(IllegalStateException.class,
                () -> AnonymousDataSharesCheck.checkCombinedWait(Duration.ofSeconds(20), Duration.ofSeconds(20)));
    }

    // ------------------------------------------------------------------ the secondary share's wait (D-20 trial, 8.3.7.13)

    /** 8 workers, 4 secondary, an anonymous share of 4 (so 3 anonymous secondary permits), a wait of {@code wait}. */
    private DataStorageWorkers secondaryQueued(Duration wait) {
        DataStorageWorkers w = new DataStorageWorkers(8, 4, 4, 0, wait, 50, 5, Duration.ofSeconds(10),
                SimulationDataStore.RETRY_AFTER_SECONDS);
        closeables.add(w);
        return w;
    }

    /** A read of {@code share} of a dataset on secondary storage, as the readers make it, that waits for {@code until}. */
    private static java.util.concurrent.CompletableFuture<Object> secondaryRead(DataStorageWorkers w, DataShare share,
                                                                               CountDownLatch until, String answer) {
        java.util.concurrent.CompletableFuture<Object> f = new java.util.concurrent.CompletableFuture<>();
        Thread t = new Thread(() -> {
            try {
                f.complete(w.call(share, "secondary " + answer, () -> w.onSecondary("secondary " + answer, () -> {
                    until.await();
                    return answer;
                })));
            } catch (Exception e) {
                f.complete(e);
            }
        }, "secondary-read-" + answer);
        t.setDaemon(true);
        t.start();
        return f;
    }

    private static void awaitAnonymousOnSecondary(DataStorageWorkers w, int n) {
        while (w.busyOnSecondary() < n) {
            Thread.onSpinWait();
        }
    }

    @Test
    public void anAnonymousSecondaryReadWaitsForTheSecondaryShareAndIsServedWhenOneFrees() {
        // the trial on 8.3.7.13: its datasets are on secondary storage, whose anonymous permits refused at once
        DataStorageWorkers w = secondaryQueued(Duration.ofSeconds(5));
        assertEquals(3, w.anonymousSecondarySize());
        List<CountDownLatch> holds = new ArrayList<>();
        assertTimeoutPreemptively(GUARD, () -> {
            for (int i = 0; i < 3; i++) {
                CountDownLatch l = new CountDownLatch(1);
                holds.add(l);
                secondaryRead(w, ANONYMOUS, l, "held " + i);
                awaitAnonymousOnSecondary(w, i + 1);
            }
            CountDownLatch open = new CountDownLatch(0);
            java.util.concurrent.CompletableFuture<Object> fourth = secondaryRead(w, ANONYMOUS, open, "fourth");
            Thread.sleep(300);
            assertFalse(fourth.isDone(), "it waits: " + fourth.getNow(null));
            assertEquals(3, w.busyOnSecondary(), "waiting holds no secondary permit");
            // fairness: a signed-in secondary read never waits (signed-in reads keep a secondary permit)
            assertEquals("signed in", secondaryRead(w, DataShare.SIGNED_IN, open, "signed in").get());
            holds.get(0).countDown();
            assertEquals("fourth", fourth.get());
        });
        holds.forEach(CountDownLatch::countDown);
    }

    /** Control: with the wait at 0, the same fourth anonymous secondary read is the share's 503 at once. */
    @Test
    public void controlWithNoWaitTheFourthAnonymousSecondaryReadIs503AtOnce() {
        DataStorageWorkers w = secondaryQueued(Duration.ZERO);
        CountDownLatch held = new CountDownLatch(1);
        assertTimeoutPreemptively(GUARD, () -> {
            for (int i = 0; i < 3; i++) {
                secondaryRead(w, ANONYMOUS, held, "held " + i);
                awaitAnonymousOnSecondary(w, i + 1);
            }
            Object fourth = secondaryRead(w, ANONYMOUS, new CountDownLatch(0), "fourth").get();
            assertTrue(fourth instanceof ServiceUnavailableException, String.valueOf(fourth));
            assertEquals(5, ((ServiceUnavailableException) fourth).retryAfterSeconds());
        });
        held.countDown();
    }

    @Test
    public void waitingSecondaryReadsAreServedInArrivalOrder() {
        // the secondary share is a QueuedPermits too: 4 readers queue in a known order and, as one permit frees, are
        // served in that order, each ending at once and handing the permit to the next (the newcomer half of the order test is
        // waitingReadsAreServedInArrivalOrderAndANewcomerNeverJumpsTheQueue: the same class)
        // an anonymous share of 7 workers, so 4 readers can wait at the secondary share's 3 (a reader waits there while
        // it holds its worker-share permit)
        DataStorageWorkers w = new DataStorageWorkers(8, 4, 7, 0, Duration.ofSeconds(8), 50, 5, Duration.ofSeconds(10),
                SimulationDataStore.RETRY_AFTER_SECONDS);
        closeables.add(w);
        assertEquals(3, w.anonymousSecondarySize());
        List<CountDownLatch> holds = new ArrayList<>();
        List<Integer> served = java.util.Collections.synchronizedList(new ArrayList<>());
        assertTimeoutPreemptively(GUARD, () -> {
            for (int i = 0; i < 3; i++) {
                CountDownLatch l = new CountDownLatch(1);
                holds.add(l);
                secondaryRead(w, ANONYMOUS, l, "held " + i);
                awaitAnonymousOnSecondary(w, i + 1);
            }
            List<Thread> readers = new ArrayList<>();
            for (int i = 0; i < 4; i++) {
                int n = i;
                Thread t = new Thread(() -> {
                    try {
                        w.call(ANONYMOUS, "reader " + n, () -> w.onSecondary("reader " + n, () -> served.add(n)));
                    } catch (Exception e) {
                        served.add(-1 - n);
                    }
                });
                t.setDaemon(true);
                t.start();
                readers.add(t);
                while (w.anonymousSecondaryWaiting() != i + 1) {
                    Thread.onSpinWait();
                }
            }
            // one permit frees; each reader served ends at once and hands it to the next waiter
            holds.get(0).countDown();
            for (Thread t : readers) {
                t.join();
            }
            assertEquals(List.of(0, 1, 2, 3), served);
        });
        holds.forEach(CountDownLatch::countDown);
    }

    @Test
    public void anAnonymousSecondaryReadWhoseClientLeftLeaksNothing() {
        DataStorageWorkers w = secondaryQueued(Duration.ofSeconds(8));
        CountDownLatch held = new CountDownLatch(1);
        java.util.concurrent.atomic.AtomicBoolean gone = new java.util.concurrent.atomic.AtomicBoolean();
        DataShare leaving = new DataShare() {
            @Override
            public boolean anonymous() {
                return true;
            }

            @Override
            public void debitReservedBytes(long bytes) {
            }

            @Override
            public boolean clientGone() {
                return gone.get();
            }
        };
        assertTimeoutPreemptively(GUARD, () -> {
            for (int i = 0; i < 3; i++) {
                secondaryRead(w, ANONYMOUS, held, "held " + i);
                awaitAnonymousOnSecondary(w, i + 1);
            }
            java.util.concurrent.CompletableFuture<Object> waiting = secondaryRead(w, leaving, new CountDownLatch(0), "leaving");
            while (w.anonymousSecondaryWaiting() != 1) {
                Thread.onSpinWait();
            }
            gone.set(true);
            assertTrue(waiting.get() instanceof ServiceUnavailableException);
            assertEquals(0, w.anonymousSecondaryWaiting());
            assertEquals(3, w.anonymousSecondaryBusy(), "no secondary permit taken");
            while (w.anonymousBusy() != 3) {
                Thread.onSpinWait();   // its worker-share permit went back when its call ended
            }
        });
        held.countDown();
        assertTimeoutPreemptively(GUARD, () -> {
            while (w.anonymousBusy() > 0 || w.anonymousSecondaryBusy() > 0) {
                Thread.onSpinWait();
            }
            assertEquals("ok", secondaryRead(w, ANONYMOUS, new CountDownLatch(0), "ok").get(), "every permit came back");
        });
    }

    @Test
    public void aRequestsWaitsForBothSharesDrawOnOneBudget() {
        // a request waits for data at most anonymous-queue-wait in all, primary share and secondary share together
        AnonymousLease lease = new AnonymousLease();
        assertEquals(Duration.ofSeconds(2).toNanos(), lease.remainingWait(Duration.ofSeconds(2)), 50_000_000.0);
        long before = System.nanoTime();
        while (System.nanoTime() - before < 300_000_000L) {
            Thread.onSpinWait();
        }
        long left = lease.remainingWait(Duration.ofSeconds(2));
        assertTrue(left <= Duration.ofMillis(1700).toNanos() && left > 0, "the second wait gets what is left: " + left);
        // the control: a new request has the whole budget
        assertTrue(new AnonymousLease().remainingWait(Duration.ofSeconds(2)) > Duration.ofMillis(1900).toNanos());
    }

    // ------------------------------------------------------------------ review of #2454

    /** An anonymous share of one request with {@code lease}, whose client is gone once {@code gone} is set. */
    private static DataShare request(AnonymousLease lease, java.util.concurrent.atomic.AtomicBoolean gone) {
        return new DataShare() {
            @Override
            public boolean anonymous() {
                return true;
            }

            @Override
            public void debitReservedBytes(long bytes) {
            }

            @Override
            public AnonymousLease lease() {
                return lease;
            }

            @Override
            public boolean clientGone() {
                return gone.get();
            }
        };
    }

    /** Runs {@code body} on its own thread; its answer or the exception it threw. */
    private static java.util.concurrent.CompletableFuture<Object> onItsOwnThread(java.util.concurrent.Callable<Object> body) {
        java.util.concurrent.CompletableFuture<Object> f = new java.util.concurrent.CompletableFuture<>();
        Thread t = new Thread(() -> {
            try {
                f.complete(body.call());
            } catch (Throwable e) {
                f.complete(e);
            }
        });
        t.setDaemon(true);
        t.start();
        return f;
    }

    @Test
    public void aPrimaryReadIsNotBlockedBySecondaryBoundRequestsWaitingForTheSecondaryShare() {
        // review of #2454, item 2: never hold one share while waiting for another. Secondary storage stalls: its 3
        // anonymous permits are held by blocked reads (and so 3 of the 4 worker-share permits). A secondary-bound request
        // waits for a secondary permit without holding the 4th worker-share permit, so an anonymous primary read still
        // gets it at once.
        DataStorageWorkers w = secondaryQueued(Duration.ofSeconds(8));
        CountDownLatch stalled = new CountDownLatch(1);
        assertTimeoutPreemptively(GUARD, () -> {
            for (int i = 0; i < 3; i++) {
                secondaryRead(w, ANONYMOUS, stalled, "stalled " + i);
                awaitAnonymousOnSecondary(w, i + 1);
            }
            java.util.concurrent.CompletableFuture<Object> secondaryBound =
                    secondaryRead(w, ANONYMOUS, new CountDownLatch(0), "secondary-bound");
            while (w.anonymousSecondaryWaiting() != 1) {
                Thread.onSpinWait();
            }
            long start = System.nanoTime();
            java.util.concurrent.CompletableFuture<Object> primary = onItsOwnThread(() -> w.call(ANONYMOUS, "primary", () -> "primary"));
            Object answer = primary.get(1, java.util.concurrent.TimeUnit.SECONDS);
            assertEquals("primary", answer, "the primary read was served at once");
            assertTrue(java.util.concurrent.TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start) < 1000);
            assertFalse(secondaryBound.isDone());
            stalled.countDown();
            assertEquals("secondary-bound", secondaryBound.get(), "and the secondary-bound one once a permit freed");
        });
        stalled.countDown();
    }

    @Test
    public void aRequestsWaitsAtBothSharesStayWithinOneBudget() {
        // review of #2454, item 3: wired through acquire, not only AnonymousLease.remainingWait. 2 worker-share permits,
        // 1 anonymous secondary permit, a budget of 1.5 s. A holds the secondary permit (and a worker-share permit), B
        // the other worker-share permit. X (secondary-bound) waits at the worker share until B ends at 0.8 s, then for the
        // secondary permit, which never frees: it is refused when its 1.5 s budget is spent, not at 0.8 + 1.5 s.
        DataStorageWorkers w = new DataStorageWorkers(8, 4, 2, 1, Duration.ofMillis(1500), 50, 5, Duration.ofSeconds(10),
                SimulationDataStore.RETRY_AFTER_SECONDS);
        closeables.add(w);
        CountDownLatch a = new CountDownLatch(1);
        CountDownLatch b = new CountDownLatch(1);
        assertTimeoutPreemptively(GUARD, () -> {
            secondaryRead(w, ANONYMOUS, a, "A");
            awaitAnonymousOnSecondary(w, 1);
            onItsOwnThread(() -> w.call(ANONYMOUS, "B", () -> {
                b.await();
                return "B";
            }));
            while (w.anonymousBusy() != 2) {
                Thread.onSpinWait();
            }
            long start = System.nanoTime();
            java.util.concurrent.CompletableFuture<Object> x = secondaryRead(w, ANONYMOUS, new CountDownLatch(0), "X");
            while (w.anonymousWaiting() != 1) {
                Thread.onSpinWait();
            }
            Thread.sleep(800);
            b.countDown();
            Object answer = x.get();
            long millis = java.util.concurrent.TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
            assertTrue(answer instanceof ServiceUnavailableException, String.valueOf(answer));
            assertEquals(2, w.anonymousWaits(), "it waited at both shares");
            assertTrue(millis >= 1400 && millis < 2000, "within its one budget of 1.5 s: " + millis + " ms");
        });
        a.countDown();
        b.countDown();
    }

    @Test
    public void aRequestLeaseEndedWhileItsReadIsOnAWorkerThenRetriedOnSecondaryKeepsItsAccounting() {
        // review of #2454, item 1: the request ends (its response filter, or a disconnect) while its first read is on a
        // worker and finds its dataset on secondary storage; the retry, once a secondary permit frees, must run holding
        // a worker-share permit (not none, with reads going to -1)
        DataStorageWorkers w = secondaryQueued(Duration.ofSeconds(8));
        CountDownLatch held = new CountDownLatch(1);
        AnonymousLease lease = new AnonymousLease();
        DataShare share = request(lease, new java.util.concurrent.atomic.AtomicBoolean());
        java.util.concurrent.atomic.AtomicInteger attempts = new java.util.concurrent.atomic.AtomicInteger();
        java.util.concurrent.atomic.AtomicInteger busyDuringTheRead = new java.util.concurrent.atomic.AtomicInteger(-1);
        assertTimeoutPreemptively(GUARD, () -> {
            for (int i = 0; i < 3; i++) {
                secondaryRead(w, ANONYMOUS, held, "held " + i);
                awaitAnonymousOnSecondary(w, i + 1);
            }
            java.util.concurrent.CompletableFuture<Object> r = onItsOwnThread(() -> w.call(share, "ended", () -> {
                if (attempts.incrementAndGet() == 1) {
                    lease.end();   // the request's end, while its read is on the worker
                }
                return w.onSecondary("ended", () -> {
                    busyDuringTheRead.set(w.anonymousBusy());
                    return "read";
                });
            }));
            while (w.anonymousSecondaryWaiting() != 1) {
                Thread.onSpinWait();
            }
            held.countDown();   // the stalled reads end: a secondary permit frees for the retry
            assertEquals("read", r.get());
            assertEquals(2, attempts.get());
            assertTrue(busyDuringTheRead.get() >= 1, "the retried read held a worker-share permit: " + busyDuringTheRead.get());
            while (w.anonymousBusy() > 0 || w.anonymousSecondaryBusy() > 0) {
                Thread.onSpinWait();
            }
            assertFalse(lease.holds());
            assertFalse(lease.holdsSecondary());
        });
        held.countDown();
    }

    @Test
    public void aClientGoneWhileItsReadIsOnAWorkerIsRefusedWithoutWaitingAndHoldsNothing() {
        // review of #2454, item 1: the client leaves while the first read is on a worker; the retry checks it before it
        // waits or takes anything, and NeedsSecondaryPermit never escapes as a 500
        DataStorageWorkers w = secondaryQueued(Duration.ofSeconds(8));
        CountDownLatch held = new CountDownLatch(1);
        AnonymousLease lease = new AnonymousLease();
        java.util.concurrent.atomic.AtomicBoolean gone = new java.util.concurrent.atomic.AtomicBoolean();
        DataShare share = request(lease, gone);
        assertTimeoutPreemptively(GUARD, () -> {
            for (int i = 0; i < 3; i++) {
                secondaryRead(w, ANONYMOUS, held, "held " + i);
                awaitAnonymousOnSecondary(w, i + 1);
            }
            long start = System.nanoTime();
            Object answer = onItsOwnThread(() -> w.call(share, "gone", () -> {
                lease.end();
                gone.set(true);
                return w.onSecondary("gone", () -> "never");
            })).get();
            assertTrue(answer instanceof ServiceUnavailableException, String.valueOf(answer));
            assertTrue(java.util.concurrent.TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start) < 1000, "no wait");
            assertEquals(0, w.anonymousSecondaryWaiting());
            assertEquals(3, w.anonymousSecondaryBusy());
            while (w.anonymousBusy() != 3) {
                Thread.onSpinWait();
            }
            assertFalse(lease.holds());
            assertFalse(lease.holdsSecondary());
        });
        held.countDown();
    }

    @Test
    public void aRequestLeaseEndedWhileItWaitsAtTheWorkerShareGivesBackWhatItIsGranted() {
        // review of #2454, item 3: end() while the request waits; once granted, its read runs and everything goes back
        DataStorageWorkers w = queued(4, 1, Duration.ofSeconds(8), 50);
        CountDownLatch held = new CountDownLatch(1);
        AnonymousLease lease = new AnonymousLease();
        DataShare share = request(lease, new java.util.concurrent.atomic.AtomicBoolean());
        assertTimeoutPreemptively(GUARD, () -> {
            holdOne(w, ANONYMOUS, held);
            java.util.concurrent.CompletableFuture<Object> r = onItsOwnThread(() -> w.call(share, "waits", () -> "read"));
            awaitWaiting(w, 1);
            lease.end();
            held.countDown();
            assertEquals("read", r.get());
            while (w.anonymousBusy() > 0) {
                Thread.onSpinWait();
            }
            assertFalse(lease.holds());
            assertEquals("again", w.call(ANONYMOUS, "again", () -> "again"), "the share serves again");
        });
        held.countDown();
    }
}
