package org.vcell.restq.v2.data;

import java.io.IOException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import cbit.vcell.export.server.ExportFormat;
import cbit.vcell.modeldb.ExportJobDBTopLevel;
import cbit.vcell.modeldb.ExportJobRecord;
import cbit.vcell.resource.PropertyLoader;
import io.quarkus.arc.properties.IfBuildProperty;
import io.quarkus.scheduler.Scheduled;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.vcell.api.mapping.exports.ExportFormats;
import org.vcell.restq.db.AgroalConnectionFactory;
import org.vcell.restq.services.Exports.ExportJobRowUpdater;

/**
 * Retention of v2 export files (docs/api-v2-exports-postprocessing-design.md §4.5, EX-9): removes a completed export's
 * directory, {@code <v2-dir>/<exportJobId>/}, once its row's {@code expireDate} has passed
 * ({@value ExportJobRowUpdater#RETENTION_SETTING}, 30 days, after completion), and records the removal in the row
 * ({@code fileName} cleared, {@code expireDate} kept), so X3 answers {@code 410 export-expired}.
 *
 * <p><b>The v2 directory is shared by every site</b> (dev, stage and prod mount one volume, and job ids come from one
 * database), so the sweep is driven by this site's rows only, never by the directory:
 * <ul>
 *   <li>it reads this site's ({@link ExportJobsService#site()}) completed rows whose expiry has passed and whose file
 *       is still recorded, at most {@value #MAX_REMOVALS_SETTING} (500) a run, oldest expiry first, N5 excepted (its
 *       container is not in this directory, and §4.7 gives it no retention);</li>
 *   <li>for each it removes exactly {@code <v2-dir>/<exportJobId>/} and what is in it, and nothing else: the path must
 *       be a direct child of the v2 directory named by the row's positive id, a real directory and not a link (checked
 *       on the resolved path too); a link inside it is removed as a link, never followed;</li>
 *   <li>it never lists the directory, never judges a file by its date, never touches a directory without such a row
 *       (another site's, or one whose row was deleted), and refuses to run when the v2 directory is not set, does not
 *       exist, or is, contains or is inside the legacy export directory or the N5 directory;</li>
 *   <li>a directory storage says is gone ({@link NoSuchFileException}) counts as removed; one whose presence cannot be
 *       read (a storage error), or whose removal fails, leaves the row as it is, so the next run tries again; an empty
 *       v2 directory (likely an unmounted volume) stops the run;</li>
 *   <li>the row update is {@code ExportJobDbDriver.markFileRemoved}, guarded on the state and the file name.</li>
 * </ul>
 *
 * <p><b>Off by default.</b> Unless {@value #ENABLED_SETTING} is {@code true} it only reports: it logs at INFO the
 * directories it would remove (count, ids, bytes) and removes nothing. On, it removes them and logs the same. The lead
 * architect turns it on per site.
 *
 * <p>It runs in the export pod (the directory's only writer; {@code vcell.exporter} builds only), every
 * {@value #EVERY_SETTING} (6 h), one run at a time, on a scheduler worker thread (the storage calls block it, as they
 * would any thread; a mount that stops answering stalls this sweep only).
 */
@ApplicationScoped
@IfBuildProperty(name = "vcell.exporter", stringValue = "true")
public class ExportV2RetentionSweeper {

    private static final Logger lg = LogManager.getLogger(ExportV2RetentionSweeper.class);

    /** Whether the sweep removes files ({@code true}) or only reports what it would remove (the default). */
    public static final String ENABLED_SETTING = "vcell.export.retention-sweep.enabled";

    /** How often the sweep runs (default 6 h). */
    public static final String EVERY_SETTING = "vcell.export.retention-sweep-every";

    /** The most directories one run removes (or reports), default 500. */
    public static final String MAX_REMOVALS_SETTING = "vcell.export.retention-sweep.max-removals";

    @Inject
    AgroalConnectionFactory connectionFactory;

    @ConfigProperty(name = ENABLED_SETTING, defaultValue = "false")
    boolean enabled;

    @ConfigProperty(name = MAX_REMOVALS_SETTING, defaultValue = "500")
    int maxRemovals;

    @ConfigProperty(name = ExportJobsService.V2_DIR_SETTING)
    Optional<String> v2Dir;

    private volatile ExportJobDBTopLevel db;
    private volatile Path v2DirForTesting;
    private volatile Boolean enabledForTesting;
    private volatile Integer maxRemovalsForTesting;

    void setV2DirForTesting(Path dir) {
        this.v2DirForTesting = dir;
    }

    /** For tests: null restores the configured values. */
    void setForTesting(Boolean enabled, Integer maxRemovals) {
        this.enabledForTesting = enabled;
        this.maxRemovalsForTesting = maxRemovals;
    }

    private ExportJobDBTopLevel db() {
        if (db == null) {
            synchronized (this) {
                if (db == null) {
                    db = new ExportJobDBTopLevel(connectionFactory);
                }
            }
        }
        return db;
    }

    private boolean removing() {
        Boolean testing = enabledForTesting;
        return testing != null ? testing : enabled;
    }

    private int cap() {
        Integer testing = maxRemovalsForTesting;
        return Math.max(1, testing != null ? testing : maxRemovals);
    }

    /**
     * What one run found and did.
     *
     * @param removing     whether it removed (false: report only)
     * @param ids          the expired rows it handled (at most the cap), in order
     * @param bytes        the bytes in their directories, before removal
     * @param removed      directories removed (or that would be, reporting)
     * @param alreadyGone  rows whose directory was already gone (recorded as removed when removing)
     * @param refused      rows left as they are: a path that is not a plain directory under the v2 directory, a
     *                     removal that failed, or a row that changed meanwhile
     */
    public static final class Result {
        private final boolean removing;
        private final List<Long> ids;
        private final long bytes;
        private final int removed;
        private final int alreadyGone;
        private final int refused;

        Result(boolean removing, List<Long> ids, long bytes, int removed, int alreadyGone, int refused) {
            this.removing = removing;
            this.ids = List.copyOf(ids);
            this.bytes = bytes;
            this.removed = removed;
            this.alreadyGone = alreadyGone;
            this.refused = refused;
        }

        public boolean removing() {
            return removing;
        }

        public List<Long> ids() {
            return ids;
        }

        public long bytes() {
            return bytes;
        }

        public int removed() {
            return removed;
        }

        public int alreadyGone() {
            return alreadyGone;
        }

        public int refused() {
            return refused;
        }

        @Override
        public String toString() {
            return "Result[removing=" + removing + ", ids=" + ids + ", bytes=" + bytes + ", removed=" + removed
                    + ", alreadyGone=" + alreadyGone + ", refused=" + refused + "]";
        }
    }

    @Scheduled(identity = "export-v2-retention", every = "${" + EVERY_SETTING + ":6h}", delayed = "5m",
            concurrentExecution = Scheduled.ConcurrentExecution.SKIP)
    void scheduledSweep() {
        try {
            sweep();
        } catch (Exception e) {
            lg.error("the v2 export retention sweep failed", e);
        }
    }

    /** One run; null when it refused to run (no usable v2 directory). */
    Result sweep() throws Exception {
        boolean removing = removing();
        String site = ExportJobsService.site();
        Path root = usableRoot();
        if (root == null) {
            return null;
        }
        String n5 = ExportFormats.path(ExportFormat.N5);
        List<ExportJobRecord> expired = db().getExpired(site, n5, cap());
        List<Long> ids = new ArrayList<>();
        long bytes = 0;
        int removed = 0;
        int gone = 0;
        int refused = 0;
        for (ExportJobRecord row : expired) {
            ids.add(row.id());
            if (!site.equals(row.serverID()) || row.state() != ExportJobRecord.State.COMPLETED || row.fileName() == null
                    || n5.equals(row.format())) {
                // getExpired lists none of these; checked again, since this deletes on a volume every site shares
                lg.warn("v2 export retention: export job {} is not this site's expired file, left", row.id());
                refused++;
                continue;
            }
            Path dir = jobDir(root, row.id());
            if (dir == null) {
                refused++;
                continue;
            }
            Boolean present = present(dir);
            if (present == null) {
                lg.warn("v2 export retention: cannot tell whether {} exists (export job {}), left", dir, row.id());
                refused++;
                continue;
            }
            if (!present) {
                if (removing && !recordRemoved(row)) {
                    refused++;
                } else {
                    gone++;
                }
                continue;
            }
            if (!isPlainChild(root, dir)) {
                lg.warn("v2 export retention: {} is not a plain directory in the v2 directory, left (export job {})",
                        dir, row.id());
                refused++;
                continue;
            }
            long size;
            try {
                size = size(dir);
            } catch (IOException e) {
                lg.warn("v2 export retention: cannot measure {} (export job {}), left", dir, row.id(), e);
                refused++;
                continue;
            }
            bytes += size;
            if (!removing) {
                removed++;
                continue;
            }
            try {
                delete(dir);
            } catch (IOException e) {
                lg.warn("v2 export retention: cannot remove {} (export job {}); tried again next run", dir, row.id(), e);
                refused++;
                continue;
            }
            if (recordRemoved(row)) {
                removed++;
            } else {
                refused++;
            }
        }
        Result result = new Result(removing, ids, bytes, removed, gone, refused);
        log(site, root, result);
        return result;
    }

    private void log(String site, Path root, Result r) {
        if (r.removing()) {
            lg.info("v2 export retention (removing), site {}, {}: {} expired export(s) (cap {}), ids {}, {} bytes; "
                            + "removed {}, already gone {}, left {}",
                    site, root, r.ids().size(), cap(), r.ids(), r.bytes(), r.removed(), r.alreadyGone(), r.refused());
        } else {
            lg.info("v2 export retention (report only, {} is not true; nothing removed), site {}, {}: would remove {} "
                            + "expired export(s) (cap {}), ids {}, {} bytes; already gone {}, would leave {}",
                    ENABLED_SETTING, site, root, r.removed(), cap(), r.ids(), r.bytes(), r.alreadyGone(), r.refused());
        }
    }

    /** Records the removal in the row (guarded on its state and file name); false if the row changed meanwhile. */
    private boolean recordRemoved(ExportJobRecord row) {
        try {
            if (db().markFileRemoved(row.id(), row.fileName())) {
                return true;
            }
            lg.warn("v2 export retention: export job {} changed meanwhile; its row was not updated", row.id());
        } catch (Exception e) {
            lg.warn("v2 export retention: export job {}: its removal could not be recorded; tried again next run",
                    row.id(), e);
        }
        return false;
    }

    /**
     * The v2 directory, absolute and normalized, or null (logged) when it is not set, is not a directory, or overlaps
     * the legacy export directory or the N5 directory.
     */
    Path usableRoot() {
        Path root;
        Path testing = v2DirForTesting;
        if (testing != null) {
            root = testing;
        } else if (v2Dir.isPresent() && !v2Dir.get().isBlank()) {
            root = Paths.get(v2Dir.get());
        } else {
            lg.warn("v2 export retention: {} is not set; not run", ExportJobsService.V2_DIR_SETTING);
            return null;
        }
        root = root.toAbsolutePath().normalize();
        Path real;
        try {
            real = root.toRealPath();
        } catch (IOException e) {
            lg.warn("v2 export retention: the v2 directory {} cannot be read; not run", root, e);
            return null;
        }
        if (!Files.isDirectory(real) || real.getParent() == null) {
            lg.warn("v2 export retention: the v2 directory {} is not a directory; not run", root);
            return null;
        }
        // an empty v2 directory is most likely a volume that is not mounted (the bare mount point): every expired
        // row would look "already gone" and be recorded so, its files left on the volume for good. Reads one entry.
        try (java.nio.file.DirectoryStream<Path> entries = Files.newDirectoryStream(real)) {
            if (!entries.iterator().hasNext()) {
                lg.warn("v2 export retention: the v2 directory {} is empty (not mounted?); not run", root);
                return null;
            }
        } catch (IOException e) {
            lg.warn("v2 export retention: the v2 directory {} cannot be read; not run", root, e);
            return null;
        }
        for (String other : new String[]{PropertyLoader.exportBaseDirInternalProperty, PropertyLoader.n5DataDir}) {
            String value = PropertyLoader.getProperty(other, null);
            if (value == null || value.isBlank()) {
                continue;
            }
            Path otherPath = Paths.get(value).toAbsolutePath().normalize();
            Path otherReal = otherPath;
            try {
                otherReal = otherPath.toRealPath();
            } catch (IOException e) {
                // not there: compare the configured path
            }
            if (real.startsWith(otherReal) || otherReal.startsWith(real) || root.startsWith(otherPath)
                    || otherPath.startsWith(root)) {
                lg.error("v2 export retention: the v2 directory {} overlaps {} ({}); not run", root, otherPath, other);
                return null;
            }
        }
        return root;
    }

    /**
     * Whether {@code dir} exists (a link counts, not followed): false only when storage says it does not
     * ({@link NoSuchFileException}), null when it cannot tell (an NFS error, a timeout). {@link Files#exists} answers
     * false for both, and a row recorded as removed on a storage error would leave its files for good.
     */
    static Boolean present(Path dir) {
        try {
            Files.readAttributes(dir, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
            return true;
        } catch (NoSuchFileException e) {
            return false;
        } catch (IOException | SecurityException e) {
            return null;
        }
    }

    /** {@code <root>/<id>}, or null (logged) if the id does not name a direct child of the root. */
    static Path jobDir(Path root, long id) {
        String name = Long.toString(id);
        if (id <= 0) {
            lg.warn("v2 export retention: invalid export job id {}, left", id);
            return null;
        }
        Path dir = root.resolve(name).normalize();
        if (!root.equals(dir.getParent()) || !name.equals(dir.getFileName().toString())) {
            lg.warn("v2 export retention: export job {} does not name a directory directly in {}, left", id, root);
            return null;
        }
        return dir;
    }

    /** Whether {@code dir} is a directory, not a link, whose parent's real path is the root's real path. */
    static boolean isPlainChild(Path root, Path dir) {
        try {
            if (Files.isSymbolicLink(dir) || !Files.isDirectory(dir, LinkOption.NOFOLLOW_LINKS)) {
                return false;
            }
            // the directory itself is not a link (above), and its parent resolves to the v2 directory
            return dir.getParent() != null && dir.getParent().toRealPath().equals(root.toRealPath());
        } catch (IOException e) {
            return false;
        }
    }

    /** The bytes of the regular files under {@code dir}, links not followed. */
    static long size(Path dir) throws IOException {
        long[] total = {0};
        Files.walkFileTree(dir, new SimpleFileVisitor<>() {
            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) {
                if (attrs.isRegularFile()) {
                    total[0] += attrs.size();
                }
                return FileVisitResult.CONTINUE;
            }
        });
        return total[0];
    }

    /** Removes {@code dir} and what is in it; links are removed as links, never followed. */
    static void delete(Path dir) throws IOException {
        Files.walkFileTree(dir, new SimpleFileVisitor<>() {
            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
                deleteIfThere(file);
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult postVisitDirectory(Path d, IOException e) throws IOException {
                if (e != null) {
                    throw e;
                }
                deleteIfThere(d);
                return FileVisitResult.CONTINUE;
            }
        });
    }

    private static void deleteIfThere(Path p) throws IOException {
        try {
            Files.delete(p);
        } catch (NoSuchFileException e) {
            // removed meanwhile
        }
    }
}
