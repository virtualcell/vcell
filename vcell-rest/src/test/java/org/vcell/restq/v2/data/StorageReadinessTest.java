package org.vcell.restq.v2.data;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.nio.file.Path;
import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The readiness check of primary simulation storage (docs/api-v2-dataset-metadata-design.md §3.4, DM-23): UP for a
 * directory; DOWN for a missing root; DOWN within the timeout while storage stalls, holding one probe thread however
 * often it is asked; UP again once storage answers.
 */
@Tag("Fast")
public class StorageReadinessTest {

    static final Duration TIMEOUT = Duration.ofMillis(200);
    static final Duration GUARD = Duration.ofSeconds(10);

    @TempDir
    Path root;

    @Test
    public void upForADirectoryDownForAMissingRoot() {
        try (StorageReadiness ok = StorageReadiness.ofRoot(root.toFile(), TIMEOUT);
             StorageReadiness missing = StorageReadiness.ofRoot(new File(root.toFile(), "not-mounted"), TIMEOUT)) {
            assertTrue(ok.check().up());
            StorageReadiness.Result down = missing.check();
            assertFalse(down.up());
            assertTrue(down.reason().contains("not a readable directory"), down.reason());
        }
    }

    @Test
    public void aStalledStorageIsDownWithinTheTimeoutWithOneProbeThread() throws Exception {
        CountDownLatch storageAnswers = new CountDownLatch(1);
        AtomicInteger probes = new AtomicInteger();
        try (StorageReadiness readiness = new StorageReadiness(() -> {
            probes.incrementAndGet();
            while (true) {
                try {
                    storageAnswers.await();
                    return true;
                } catch (InterruptedException ignored) {
                    // a hard mount cannot be interrupted
                }
            }
        }, TIMEOUT)) {
            assertTimeoutPreemptively(GUARD, () -> {
                long start = System.nanoTime();
                StorageReadiness.Result first = readiness.check();
                long ms = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
                assertFalse(first.up());
                assertTrue(first.reason().contains("did not answer"), first.reason());
                assertTrue(ms < TIMEOUT.toMillis() + 1_000, "answered within the timeout: " + ms + " ms");

                // later checks while the probe is still stuck: DOWN at once, no new probe
                for (int i = 0; i < 5; i++) {
                    long s = System.nanoTime();
                    StorageReadiness.Result again = readiness.check();
                    assertFalse(again.up());
                    assertTrue(again.reason().contains("previous storage probe"), again.reason());
                    assertTrue(TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - s) < TIMEOUT.toMillis());
                }
                assertEquals(1, probes.get(), "one probe thread for the whole stall");
            });

            storageAnswers.countDown();
            assertTimeoutPreemptively(GUARD, () -> {
                StorageReadiness.Result r;
                do {
                    Thread.sleep(10);
                    r = readiness.check();
                } while (!r.up());
                assertTrue(r.up());
            });
            assertEquals(2, probes.get());
        }
    }
}
