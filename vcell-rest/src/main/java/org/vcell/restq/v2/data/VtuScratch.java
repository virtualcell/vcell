package org.vcell.restq.v2.data;

import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.DirectoryNotEmptyException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.FileTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Stream;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.vcell.util.DataAccessException;

/**
 * The pod-local scratch directory the data area writes the VTU files of Chombo and moving boundary results into
 * (docs/api-v2-3d-viewer-data-design.md §6 "Storage writes", VD-1): {@code rest-data} mounts simulation storage
 * read-only, and RPC's VTU methods write the VTU and its index files before they read them, so the same methods are
 * pointed at this directory instead ({@code DataSetControllerImpl}'s VTU directory overloads). Nothing is ever written
 * into storage.
 *
 * <p><b>Layout and keying.</b> {@code <root>/<owner>/<dataSimulationKey>_<job>/<resultsVersion>/t<timeIndex>/}: one
 * directory per (dataset version, time index). A re-run changes the {@code resultsVersion}, so it never meets a stale
 * mesh; when a version's directory is made, the dataset's directories of other versions are deleted.
 *
 * <p><b>Generation</b> is single-flight per directory: one request writes it, concurrent ones wait for it. It is
 * written into a temporary sibling ({@code t<i>.tmp-<uuid>}) and renamed into place, so a reader never sees a half
 * written directory, and a write that failed (or was abandoned by a pod restart) leaves only a temporary directory,
 * which the sweeper deletes.
 *
 * <p><b>Size.</b> {@link #sweep} keeps the directory under its byte budget ({@code vcell.api.data.vtu-scratch-bytes}),
 * deleting the least recently used time directories first (a read touches its directory's modification time). The
 * Kubernetes {@code emptyDir}'s {@code sizeLimit} is the hard bound; the budget keeps the pod well under it.
 */
public final class VtuScratch {

    private static final Logger lg = LogManager.getLogger(VtuScratch.class);

    /** Temporary directories older than this are an abandoned write: the sweeper deletes them. */
    static final long ABANDONED_MILLIS = 10 * 60 * 1000L;

    private static final String TEMP_MARKER = ".tmp-";

    /** Writes a time directory's files into an empty directory. */
    @FunctionalInterface
    public interface Writer<T> {
        T write(File directory) throws DataAccessException;
    }

    private final Path root;
    private final long budgetBytes;
    private final ConcurrentHashMap<Path, Object> locks = new ConcurrentHashMap<>();

    /**
     * @param root        {@code vcell.api.data.vtu-scratch-dir}; created when missing
     * @param budgetBytes {@code vcell.api.data.vtu-scratch-bytes}
     */
    public VtuScratch(Path root, long budgetBytes) {
        if (budgetBytes < 1) {
            throw new IllegalArgumentException("the VTU scratch budget must be positive: " + budgetBytes);
        }
        this.root = root.toAbsolutePath().normalize();
        this.budgetBytes = budgetBytes;
    }

    public Path root() {
        return root;
    }

    public long budgetBytes() {
        return budgetBytes;
    }

    /** The dataset's directory: {@code <root>/<owner>/<dataSimulationKey>_<job>}. */
    Path datasetDirectory(ResolvedDataset dataset) {
        return root.resolve(safe(dataset.owner().getName())).resolve(dataset.dataSimulationKey() + "_" + dataset.jobIndex());
    }

    /** The directory of one saved time of one version of the dataset. */
    public Path timeDirectory(ResolvedDataset dataset, String resultsVersion, int timeIndex) {
        return datasetDirectory(dataset).resolve(safe(resultsVersion)).resolve("t" + timeIndex);
    }

    /** A path segment from a name: only letters, digits, '-', '_' and '.', never "." or "..". */
    static String safe(String name) {
        String s = name == null ? "_" : name.replaceAll("[^A-Za-z0-9._-]", "_");
        return s.isEmpty() || s.equals(".") || s.equals("..") ? "_" + s : s;
    }

    /**
     * The time directory of {@code (dataset, resultsVersion, timeIndex)}, written by {@code writer} first when it does
     * not exist (once for concurrent requests), and touched as used. Answers what {@code writer} answered when this call
     * wrote it, or null when it existed.
     *
     * @throws DataAccessException what the writer threw, or the scratch directory could not be written
     */
    public <T> Generated<T> ensure(ResolvedDataset dataset, String resultsVersion, int timeIndex, Writer<T> writer)
            throws DataAccessException {
        Path dir = timeDirectory(dataset, resultsVersion, timeIndex);
        if (Files.isDirectory(dir, LinkOption.NOFOLLOW_LINKS)) {
            touch(dir);
            return new Generated<>(dir.toFile(), null, false);
        }
        Object lock = locks.computeIfAbsent(dir, d -> new Object());
        try {
            synchronized (lock) {
                if (Files.isDirectory(dir, LinkOption.NOFOLLOW_LINKS)) {
                    touch(dir);
                    return new Generated<>(dir.toFile(), null, false);
                }
                Path versionDir = dir.getParent();
                Path temp = versionDir.resolve(dir.getFileName() + TEMP_MARKER + UUID.randomUUID());
                if (sizeBytes() > budgetBytes) {
                    sweep();   // keep the budget before writing more, not only every minute
                }
                try {
                    Files.createDirectories(versionDir);
                    removeOtherVersions(versionDir);
                    Files.createDirectories(temp);   // with its parents again, if the sweeper just removed them empty
                } catch (IOException e) {
                    throw new DataAccessException("could not make the VTU scratch directory " + temp + ": " + e.getMessage(), e);
                }
                T written;
                try {
                    written = writer.write(temp.toFile());
                    moveIntoPlace(temp, dir);
                } catch (DataAccessException | RuntimeException | Error e) {
                    deleteQuietly(temp);
                    throw e;
                }
                return new Generated<>(dir.toFile(), written, true);
            }
        } finally {
            locks.remove(dir, lock);
        }
    }

    /** What {@link #ensure} found or wrote. */
    public static final class Generated<T> {
        private final File directory;
        private final T written;
        private final boolean generated;

        Generated(File directory, T written, boolean generated) {
            this.directory = directory;
            this.written = written;
            this.generated = generated;
        }

        /** The time directory, complete. */
        public File directory() {
            return directory;
        }

        /** What the writer answered, when this call wrote the directory; else null. */
        public T written() {
            return written;
        }

        /** Whether this call wrote the directory (telemetry: generated or taken from scratch). */
        public boolean generated() {
            return generated;
        }
    }

    private static void moveIntoPlace(Path temp, Path dir) throws DataAccessException {
        try {
            try {
                Files.move(temp, dir, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(temp, dir);
            }
        } catch (FileAlreadyExistsException | DirectoryNotEmptyException e) {
            deleteQuietly(temp);   // another pod process wrote it first (not this one: the lock); theirs is as good
        } catch (IOException e) {
            throw new DataAccessException("could not move the VTU files into " + dir + ": " + e.getMessage(), e);
        }
    }

    /**
     * Deletes the dataset's directories of other versions (a re-run's stale meshes) that nothing has used for
     * {@link #ABANDONED_MILLIS}: a version still in use (a live run's version changes while viewers read the previous
     * one) is left to the sweeper, so a request reading or writing it is never pulled out from under.
     */
    private void removeOtherVersions(Path versionDir) {
        Path datasetDir = versionDir.getParent();
        long now = System.currentTimeMillis();
        try (Stream<Path> versions = Files.list(datasetDir)) {
            for (Path other : (Iterable<Path>) versions::iterator) {
                if (!other.equals(versionDir) && now - lastUsed(other) > ABANDONED_MILLIS) {
                    lg.debug("VTU scratch: removing {}, a version replaced by {}", other, versionDir.getFileName());
                    deleteQuietly(other);
                }
            }
        } catch (IOException e) {
            lg.warn("VTU scratch: could not list {}: {}", datasetDir, e.getMessage());
        }
    }

    /** The latest modification time of a version directory or any of its time directories. */
    private static long lastUsed(Path versionDir) {
        long latest = 0;
        try (Stream<Path> times = Files.list(versionDir)) {
            for (Path t : (Iterable<Path>) times::iterator) {
                latest = Math.max(latest, Files.getLastModifiedTime(t, LinkOption.NOFOLLOW_LINKS).toMillis());
            }
            latest = Math.max(latest, Files.getLastModifiedTime(versionDir, LinkOption.NOFOLLOW_LINKS).toMillis());
        } catch (IOException | UncheckedIOException e) {
            return Long.MAX_VALUE;   // being changed: in use
        }
        return latest;
    }

    private static void touch(Path dir) {
        try {
            Files.setLastModifiedTime(dir, FileTime.fromMillis(System.currentTimeMillis()));
        } catch (IOException e) {
            lg.debug("VTU scratch: could not touch {}: {}", dir, e.getMessage());
        }
    }

    /**
     * Keeps the scratch directory under its budget: deletes abandoned temporary directories, then the least recently
     * used time directories until the total is at most the budget, then empty parents. Safe beside readers: a reader
     * that loses its directory between {@link #ensure} and its read fails that read, and the client's retry writes it
     * again. Answers the bytes deleted.
     */
    public long sweep() {
        if (!Files.isDirectory(root)) {
            return 0;
        }
        List<Entry> entries = new ArrayList<>();
        long total = 0;
        long deleted = 0;
        long now = System.currentTimeMillis();
        for (Path timeDir : timeDirectories()) {
            long bytes = sizeOf(timeDir);
            long modified;
            try {
                modified = Files.getLastModifiedTime(timeDir, LinkOption.NOFOLLOW_LINKS).toMillis();
            } catch (IOException e) {
                continue;
            }
            if (timeDir.getFileName().toString().contains(TEMP_MARKER)) {
                if (now - modified > ABANDONED_MILLIS) {
                    deleteQuietly(timeDir);
                    deleted += bytes;
                } else {
                    total += bytes;   // a write in progress: counted against the budget, never deleted
                }
                continue;
            }
            entries.add(new Entry(timeDir, bytes, modified));
            total += bytes;
        }
        if (total > budgetBytes) {
            entries.sort(Comparator.comparingLong(e -> e.modified));
            for (Entry e : entries) {
                if (total <= budgetBytes) {
                    break;
                }
                deleteQuietly(e.dir);
                total -= e.bytes;
                deleted += e.bytes;
            }
            lg.info("VTU scratch: {} bytes deleted, {} bytes kept of the {} byte budget", deleted, total, budgetBytes);
        }
        removeEmptyDirectories();
        return deleted;
    }

    /** The bytes the scratch directory holds now (for tests and the sweeper's log). */
    public long sizeBytes() {
        return Files.isDirectory(root) ? sizeOf(root) : 0;
    }

    private static final class Entry {
        final Path dir;
        final long bytes;
        final long modified;

        Entry(Path dir, long bytes, long modified) {
            this.dir = dir;
            this.bytes = bytes;
            this.modified = modified;
        }
    }

    /** Every {@code <owner>/<dataset>/<version>/<time>} directory, complete or temporary. */
    private List<Path> timeDirectories() {
        List<Path> out = new ArrayList<>();
        try (Stream<Path> paths = Files.walk(root, 4)) {
            paths.filter(p -> root.relativize(p).getNameCount() == 4 && Files.isDirectory(p, LinkOption.NOFOLLOW_LINKS))
                    .forEach(out::add);
        } catch (IOException | UncheckedIOException e) {
            lg.warn("VTU scratch: could not list {}: {}", root, e.getMessage());
        }
        return out;
    }

    private void removeEmptyDirectories() {
        try (Stream<Path> paths = Files.walk(root)) {
            // owners, datasets and versions only: a time directory is deleted whole, and an empty temporary one is a
            // write about to start
            paths.sorted(Comparator.reverseOrder())
                    .filter(p -> !p.equals(root) && root.relativize(p).getNameCount() < 4
                            && Files.isDirectory(p, LinkOption.NOFOLLOW_LINKS))
                    .forEach(p -> {
                        try (Stream<Path> children = Files.list(p)) {
                            if (children.findAny().isEmpty()) {
                                Files.deleteIfExists(p);
                            }
                        } catch (IOException e) {
                            // a writer just made something here; the next sweep looks again
                        }
                    });
        } catch (IOException | UncheckedIOException e) {
            lg.debug("VTU scratch: could not tidy {}: {}", root, e.getMessage());
        }
    }

    private static long sizeOf(Path dir) {
        try (Stream<Path> files = Files.walk(dir)) {
            return files.filter(p -> Files.isRegularFile(p, LinkOption.NOFOLLOW_LINKS)).mapToLong(p -> {
                try {
                    return Files.size(p);
                } catch (IOException e) {
                    return 0;
                }
            }).sum();
        } catch (IOException | UncheckedIOException e) {
            return 0;
        }
    }

    static void deleteQuietly(Path dir) {
        try (Stream<Path> paths = Files.walk(dir)) {
            paths.sorted(Comparator.reverseOrder()).forEach(p -> {
                try {
                    Files.deleteIfExists(p);
                } catch (IOException e) {
                    lg.debug("VTU scratch: could not delete {}: {}", p, e.getMessage());
                }
            });
        } catch (IOException | UncheckedIOException e) {
            lg.debug("VTU scratch: could not delete {}: {}", dir, e.getMessage());
        }
    }
}
