package cbit.vcell.clientdb;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.User;

import cbit.vcell.client.server.AsyncMessageManagerInterface;
import cbit.vcell.server.SessionManager;
import cbit.vcell.server.SimulationController;
import cbit.vcell.server.SimulationStatus;
import cbit.vcell.server.UserMetaDbServer;
import cbit.vcell.simdata.VCDataManager;
import cbit.vcell.solver.VCSimulationIdentifier;

/**
 * The desktop's simulation status cache is used by several threads at once (the Swing thread, the event poll, the
 * /api/v2 run-status poll, a {@code 410} resync): every operation must be atomic per key, and "never ran" (a null
 * status) must stay apart from "not cached" (round 7 of the API v2 reviews).
 */
@Tag("Fast")
public class SimulationStatusCacheTest {

    private static final KeyValue KEY = new KeyValue("101");
    private static final User OWNER = new User("owner", new KeyValue("17"));

    /** A status that carries a number, so concurrent updates can be counted. */
    private static SimulationStatus counter(int n) {
        return SimulationStatus.newStartRequestFailure(Integer.toString(n), 1);
    }

    private static int count(SimulationStatus status) {
        return status == null ? 0 : Integer.parseInt(status.getDetails());
    }

    @Test
    public void aNeverRanStatusIsCachedApartFromNotCached() {
        SimulationStatusCache cache = new SimulationStatusCache();
        assertNull(cache.get(KEY), "not cached");
        cache.put(KEY, null);
        assertNotNull(cache.get(KEY), "cached, as never ran");
        assertNull(cache.get(KEY).status());
        assertTrue(cache.contains(KEY));
    }

    @Test
    public void aReadDoesNotReplaceWhatWasCachedMeanwhile() {
        SimulationStatusCache cache = new SimulationStatusCache();
        SimulationStatus fromEvent = counter(2);
        cache.put(KEY, fromEvent);
        assertSame(fromEvent, cache.putIfAbsent(KEY, counter(1)), "the newer status, from the event, stays");
        assertSame(fromEvent, cache.get(KEY).status());
        KeyValue other = new KeyValue("102");
        assertNull(cache.putIfAbsent(other, null), "an empty key takes the read, never ran included");
        assertTrue(cache.contains(other));
    }

    @Test
    public void concurrentUpdatesOfOneSimulationAreNeverLost() throws Exception {
        SimulationStatusCache cache = new SimulationStatusCache();
        int threads = 8;
        int updates = 2000;
        runConcurrently(threads, () -> {
            for (int i = 0; i < updates; i++) {
                cache.update(KEY, old -> counter(count(old) + 1));
            }
        });
        assertEquals(threads * updates, count(cache.get(KEY).status()));
    }

    @Test
    public void theDocumentManagersCacheKeepsEveryWriteFromManyThreads() throws Exception {
        ClientDocumentManager dm = new ClientDocumentManager(sessionManager(), 0L);
        int threads = 8;
        int keysPerThread = 5000;
        runConcurrently(threads, new Runnable() {
            private final java.util.concurrent.atomic.AtomicInteger next = new java.util.concurrent.atomic.AtomicInteger();

            @Override
            public void run() {
                int t = next.getAndIncrement();
                for (int i = 0; i < keysPerThread; i++) {
                    KeyValue key = new KeyValue(Integer.toString(t * keysPerThread + i + 1));
                    dm.setServerSimulationStatus(new VCSimulationIdentifier(key, OWNER), counter(1));
                    dm.getCachedServerSimulationStatusKeys();   // a resync's snapshot, while others write
                }
            }
        });
        assertEquals(threads * keysPerThread, dm.getCachedServerSimulationStatusKeys().size(), "no write lost");
    }

    private static void runConcurrently(int threads, Runnable task) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        try {
            CountDownLatch start = new CountDownLatch(1);
            List<Future<?>> futures = new ArrayList<>();
            for (int t = 0; t < threads; t++) {
                futures.add(pool.submit(() -> {
                    start.await();
                    task.run();
                    return null;
                }));
            }
            start.countDown();
            for (Future<?> f : futures) {
                f.get(60, TimeUnit.SECONDS);
            }
        } finally {
            pool.shutdownNow();
        }
    }

    private static SessionManager sessionManager() {
        return new SessionManager() {
            @Override
            public VCDataManager getVCDataManager() {
                return null;
            }

            @Override
            public User getUser() {
                return OWNER;
            }

            @Override
            public UserMetaDbServer getUserMetaDbServer() {
                return null;
            }

            @Override
            public SimulationController getSimulationController() {
                return null;
            }

            @Override
            public AsyncMessageManagerInterface getAsynchMessageManager() {
                return null;
            }
        };
    }
}
