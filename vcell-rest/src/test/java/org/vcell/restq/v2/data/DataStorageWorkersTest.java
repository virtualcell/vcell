package org.vcell.restq.v2.data;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.vcell.api.dto.problem.ProblemType;
import org.vcell.restq.v2.problems.ProblemException;
import org.vcell.restq.v2.problems.ServiceUnavailableException;
import org.vcell.util.DataAccessException;

/**
 * The storage worker pool (docs/api-v2-dataset-metadata-design.md §3.3, DM-9): a stalled read answers {@code 503} with
 * {@code Retry-After} within the timeout, the pool stays bounded, and reads beyond its size are refused at once instead of
 * waiting behind the stall. A stall is a read blocked on a latch, as a {@code stat} on a hard NFS mount blocks: it ignores
 * the timeout and is released only by the test.
 *
 * <p>Every test runs inside a preemptive guard well above the timeout, so a pool that waits for a stalled read (no
 * timeout) fails the test instead of hanging the build.
 */
@Tag("Fast")
public class DataStorageWorkersTest {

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

    private DataStorageWorkers workers(int n) {
        DataStorageWorkers w = new DataStorageWorkers(n, Math.min(n, 2), TIMEOUT, SimulationDataStore.RETRY_AFTER_SECONDS);
        closeables.add(w);
        return w;
    }

    /** A read that blocks until storage answers, ignoring interrupts, as a thread in a hard-mounted NFS call does. */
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

    @Test
    public void aStalledReadAnswers503WithRetryAfterWithinTheTimeout() {
        DataStorageWorkers w = workers(2);
        assertTimeoutPreemptively(GUARD, () -> {
            long start = System.nanoTime();
            ServiceUnavailableException e = assertThrows(ServiceUnavailableException.class, () -> w.call("stalled", this::stalledRead));
            long elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
            assertEquals(ProblemType.SERVICE_UNAVAILABLE, e.type());
            assertEquals(30, e.retryAfterSeconds());
            assertTrue(elapsedMs >= TIMEOUT.toMillis() - 20 && elapsedMs < TIMEOUT.toMillis() + 1_000,
                    "answered after the timeout and not much later: " + elapsedMs + " ms");
        });
        assertEquals(1, w.busy(), "the stalled worker stays busy until storage answers");
    }

    @Test
    public void readsBeyondThePoolSizeAreRefusedAtOnceAndCostNoThread() throws Exception {
        DataStorageWorkers w = workers(2);
        assertTimeoutPreemptively(GUARD, () -> {
            // two stalls occupy the whole pool
            for (int i = 0; i < 2; i++) {
                assertThrows(ServiceUnavailableException.class, () -> w.call("stalled", this::stalledRead));
            }
            assertEquals(2, w.busy());
            // many more requests at once, all against a stalled storage: each is refused at once, none waits for the
            // timeout, and the pool creates no thread for them
            ExecutorService requests = Executors.newFixedThreadPool(20);
            try {
                List<Future<Long>> answers = new ArrayList<>();
                for (int i = 0; i < 20; i++) {
                    answers.add(requests.submit(() -> {
                        long start = System.nanoTime();
                        assertThrows(ServiceUnavailableException.class, () -> w.call("stalled", this::stalledRead));
                        return TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
                    }));
                }
                for (Future<Long> answer : answers) {
                    long ms = answer.get();
                    assertTrue(ms < TIMEOUT.toMillis(), "refused without waiting for the timeout: " + ms + " ms");
                }
            } finally {
                requests.shutdownNow();
            }
            assertEquals(2, w.busy(), "the pool is bounded: no read beyond its size is in progress");
            assertTrue(w.saturatedFor().compareTo(Duration.ZERO) > 0, "saturation is tracked");
        });

        // storage answers: the stalled workers return their permits when their reads end, and serve again. busy() counts
        // permits, so once it is 0 a read is never refused (no window between a worker finishing and taking work)
        storageAnswers.countDown();
        assertTimeoutPreemptively(GUARD, () -> {
            while (w.busy() > 0) {
                Thread.onSpinWait();
            }
            assertEquals("ok", w.call("normal", () -> "ok"));
            assertEquals("ok", w.call("normal", () -> "ok"));
        });
        assertEquals(Duration.ZERO, w.saturatedFor());
    }

    /**
     * A read submitted right after the previous one ended always gets a worker: with one worker, many reads in a row are
     * never refused (a {@code SynchronousQueue} pool refuses some in the moment before the worker takes the next task).
     */
    @Test
    public void aReadIsNeverRefusedWhileAWorkerIsIdle() throws Exception {
        DataStorageWorkers w = workers(1);
        assertTimeoutPreemptively(GUARD, () -> {
            for (int i = 0; i < 20_000; i++) {
                assertEquals(0, w.call("quick", () -> 0));
            }
        });
    }

    /** A read falling through to secondary storage holds a secondary permit; when all are held, it is refused at once. */
    @Test
    public void secondaryReadsAreCappedAndLeaveWorkersForPrimaryReads() throws Exception {
        DataStorageWorkers w = workers(4);   // 2 secondary permits
        assertTimeoutPreemptively(GUARD, () -> {
            for (int i = 0; i < 2; i++) {
                assertThrows(ServiceUnavailableException.class,
                        () -> w.call("secondary", () -> w.onSecondary("secondary", this::stalledRead)));
            }
            assertEquals(2, w.busyOnSecondary());
            long s = System.nanoTime();
            ServiceUnavailableException capped = assertThrows(ServiceUnavailableException.class,
                    () -> w.call("secondary", () -> w.onSecondary("secondary", this::stalledRead)));
            assertTrue(TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - s) < TIMEOUT.toMillis(), "refused at once");
            assertEquals(30, capped.retryAfterSeconds());
            assertEquals(2, w.busy(), "the refused read gave its worker back");
            assertEquals("primary", w.call("primary", () -> "primary"), "primary reads still get workers");
        });
    }

    @Test
    public void failuresOfTheReadReachTheCaller() throws Exception {
        DataStorageWorkers w = workers(1);
        DataAccessException dae = new DataAccessException("no such file");
        assertSame(dae, assertThrows(DataAccessException.class, () -> w.call("fails", () -> {
            throw dae;
        })));
        ProblemException noResults = new ProblemException(ProblemType.NO_RESULTS, "none");
        assertSame(noResults, assertThrows(ProblemException.class, () -> w.call("no results", () -> {
            throw noResults;
        })));
        DataAccessException wrapped = assertThrows(DataAccessException.class, () -> w.call("io", () -> {
            throw new IOException("disk");
        }));
        assertTrue(wrapped.getCause() instanceof IOException);
        assertEquals(0, w.busy());
    }

    @Test
    public void settingsAreChecked() {
        assertThrows(IllegalArgumentException.class, () -> new DataStorageWorkers(0, 1, TIMEOUT, 30));
        assertThrows(IllegalArgumentException.class, () -> new DataStorageWorkers(2, 3, TIMEOUT, 30));
        assertThrows(IllegalArgumentException.class, () -> new DataStorageWorkers(2, 0, TIMEOUT, 30));
        assertThrows(IllegalArgumentException.class, () -> new DataStorageWorkers(1, 1, Duration.ZERO, 30));
    }
}
