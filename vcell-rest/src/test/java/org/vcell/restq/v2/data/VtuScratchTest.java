package org.vcell.restq.v2.data;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.vcell.util.DataAccessException;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.User;

/**
 * The VTU scratch directory (docs/api-v2-3d-viewer-data-design.md §6, VD-1): keyed per dataset version and time,
 * written once for concurrent requests into a temporary directory renamed into place, other versions of a dataset
 * removed, kept under its budget least recently used first, abandoned writes swept.
 */
@Tag("Fast")
public class VtuScratchTest {

    @TempDir
    Path root;

    static final User OWNER = new User("schaff", new KeyValue("17"));

    static ResolvedDataset dataset(String key) {
        return new ResolvedDataset(new KeyValue(key), 0, new KeyValue(key), OWNER, 1, true);
    }

    private static Object writeBytes(java.io.File dir, int bytes) throws DataAccessException {
        try {
            Files.write(dir.toPath().resolve("mesh.vtu"), new byte[bytes]);
            Files.write(dir.toPath().resolve("mesh.index"), new byte[16]);
            return "written";
        } catch (java.io.IOException e) {
            throw new DataAccessException(e.getMessage(), e);
        }
    }

    @Test
    public void aDirectoryIsWrittenOnceAndKeyedByVersionAndTime() throws Exception {
        VtuScratch scratch = new VtuScratch(root, 1 << 20);
        ResolvedDataset d = dataset("123");
        VtuScratch.Generated<Object> first = scratch.ensure(d, "v1", 0, dir -> writeBytes(dir, 100));
        assertTrue(first.generated());
        assertEquals("written", first.written());
        assertEquals(root.resolve("schaff").resolve("123_0").resolve("v1").resolve("t0"), first.directory().toPath());
        VtuScratch.Generated<Object> again = scratch.ensure(d, "v1", 0, dir -> {
            throw new AssertionError("written twice");
        });
        assertFalse(again.generated());
        assertNull(again.written());
        assertEquals(100, VtuReader.vtuBytes(again.directory().toPath()), "only .vtu files count");
        // another time is another directory
        assertTrue(scratch.ensure(d, "v1", 3, dir -> writeBytes(dir, 1)).generated());
        // a version still in use (a live run's previous version) is left to the sweeper
        scratch.ensure(d, "v2", 0, dir -> writeBytes(dir, 1));
        assertTrue(Files.exists(root.resolve("schaff").resolve("123_0").resolve("v1")), "a version in use stays");
        // a new version replaces the dataset's versions nothing has used for a while (a re-run's stale meshes)
        Path v1 = root.resolve("schaff").resolve("123_0").resolve("v1");
        long old = System.currentTimeMillis() - VtuScratch.ABANDONED_MILLIS - 60_000;
        try (Stream<Path> times = Files.list(v1)) {
            for (Path t : (Iterable<Path>) times::iterator) {
                Files.setLastModifiedTime(t, FileTime.fromMillis(old));
            }
        }
        Files.setLastModifiedTime(v1, FileTime.fromMillis(old));
        scratch.ensure(d, "v2", 1, dir -> writeBytes(dir, 1));
        assertFalse(Files.exists(v1), "the old version is gone");
        assertTrue(Files.isDirectory(scratch.timeDirectory(d, "v2", 0)));
        // names never escape the root
        ResolvedDataset odd = new ResolvedDataset(new KeyValue("9"), 0, new KeyValue("9"), new User("../..", new KeyValue("1")), 1, true);
        assertTrue(scratch.timeDirectory(odd, "../x", 0).normalize().startsWith(root));
    }

    @Test
    public void concurrentRequestsWriteOnce() throws Exception {
        VtuScratch scratch = new VtuScratch(root, 1 << 20);
        ResolvedDataset d = dataset("5");
        AtomicInteger writes = new AtomicInteger();
        CountDownLatch go = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(8);
        try {
            List<Future<VtuScratch.Generated<Object>>> results = new ArrayList<>();
            for (int i = 0; i < 8; i++) {
                results.add(pool.submit(() -> {
                    go.await();
                    return scratch.ensure(d, "v", 0, dir -> {
                        writes.incrementAndGet();
                        try {
                            Thread.sleep(50);
                        } catch (InterruptedException e) {
                            Thread.currentThread().interrupt();
                        }
                        return writeBytes(dir, 10);
                    });
                }));
            }
            go.countDown();
            int generated = 0;
            for (Future<VtuScratch.Generated<Object>> f : results) {
                VtuScratch.Generated<Object> g = f.get(10, TimeUnit.SECONDS);
                generated += g.generated() ? 1 : 0;
                assertEquals(10, VtuReader.vtuBytes(g.directory().toPath()), "every request sees the whole directory");
            }
            assertEquals(1, writes.get(), "one write");
            assertEquals(1, generated);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    public void aFailedWriteLeavesNothing() throws Exception {
        VtuScratch scratch = new VtuScratch(root, 1 << 20);
        ResolvedDataset d = dataset("6");
        assertThrows(DataAccessException.class, () -> scratch.ensure(d, "v", 0, dir -> {
            writeBytes(dir, 10);
            throw new DataAccessException("the writer failed");
        }));
        try (Stream<Path> files = Files.walk(root)) {
            assertEquals(0, files.filter(Files::isRegularFile).count(), "no file left behind");
        }
        assertTrue(scratch.ensure(d, "v", 0, dir -> writeBytes(dir, 10)).generated(), "the retry writes it");
    }

    @Test
    public void theSweepKeepsTheBudgetLeastRecentlyUsedFirst() throws Exception {
        VtuScratch scratch = new VtuScratch(root, 250);
        ResolvedDataset a = dataset("1"), b = dataset("2"), c = dataset("3");
        scratch.ensure(a, "v", 0, dir -> writeBytes(dir, 100));
        scratch.ensure(b, "v", 0, dir -> writeBytes(dir, 100));
        scratch.ensure(c, "v", 0, dir -> writeBytes(dir, 100));
        long now = System.currentTimeMillis();
        Files.setLastModifiedTime(scratch.timeDirectory(a, "v", 0), FileTime.fromMillis(now - 30_000));
        Files.setLastModifiedTime(scratch.timeDirectory(b, "v", 0), FileTime.fromMillis(now - 20_000));
        Files.setLastModifiedTime(scratch.timeDirectory(c, "v", 0), FileTime.fromMillis(now - 10_000));
        // a read touches its directory: a becomes the most recently used
        scratch.ensure(a, "v", 0, dir -> {
            throw new AssertionError("exists");
        });
        assertTrue(scratch.sizeBytes() > 250);
        assertTrue(scratch.sweep() > 0);
        assertTrue(Files.isDirectory(scratch.timeDirectory(a, "v", 0)), "the one just read is kept");
        assertFalse(Files.exists(scratch.timeDirectory(b, "v", 0)), "the least recently used goes first");
        assertTrue(Files.isDirectory(scratch.timeDirectory(c, "v", 0)));
        assertTrue(scratch.sizeBytes() <= 250 + 64, "under the budget (index files aside)");
        assertFalse(Files.exists(root.resolve("schaff").resolve("2_0")), "empty parents are removed");
    }

    @Test
    public void theSweepDeletesAbandonedWritesOnly() throws Exception {
        VtuScratch scratch = new VtuScratch(root, 1 << 20);
        Path old = Files.createDirectories(root.resolve("schaff/7_0/v/t0.tmp-old"));
        Files.write(old.resolve("mesh.vtu"), new byte[10]);
        Files.setLastModifiedTime(old, FileTime.fromMillis(System.currentTimeMillis() - VtuScratch.ABANDONED_MILLIS - 60_000));
        Path fresh = Files.createDirectories(root.resolve("schaff/8_0/v/t0.tmp-fresh"));
        scratch.sweep();
        assertFalse(Files.exists(old), "an abandoned write is deleted");
        assertTrue(Files.exists(fresh), "a write in progress is not");
    }
}
