package org.vcell.restq.services.Exports;

import java.net.URI;
import java.time.Duration;

import cbit.rmi.event.ExportEvent;
import cbit.vcell.export.server.ExportEnums.ExportProgressType;
import cbit.vcell.modeldb.ExportJobDBTopLevel;
import cbit.vcell.modeldb.ExportJobRecord;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.vcell.restq.db.AgroalConnectionFactory;

/**
 * Moves a v2 export's {@code vc_exportjob} row with its events (docs/api-v2-exports-postprocessing-design.md §4.3):
 * started, progress, completed (with its file's name, the size {@link #recordSize} was given, and the expiry
 * {@value #RETENTION_SETTING} later) or
 * failed. Called by {@link ExportEventLogWriter} on its writer thread, so the export never waits for the database
 * (run-control §3.8); a final row is never moved again ({@code ExportJobDbDriver}'s guarded updates).
 */
@ApplicationScoped
public class ExportJobRowUpdater {

    private static final org.apache.logging.log4j.Logger lg = org.apache.logging.log4j.LogManager.getLogger(ExportJobRowUpdater.class);

    /** How long a completed v2 export's file is kept (EX-9: 30 days); the row's {@code expireDate}. */
    public static final String RETENTION_SETTING = "vcell.export.retention";

    @Inject
    AgroalConnectionFactory connectionFactory;

    @ConfigProperty(name = RETENTION_SETTING, defaultValue = "P30D")
    Duration retention;

    private volatile ExportJobDBTopLevel db;

    ExportJobDBTopLevel db() {
        ExportJobDBTopLevel d = db;
        if (d == null) {
            synchronized (this) {
                if (db == null) {
                    db = new ExportJobDBTopLevel(connectionFactory);
                }
                d = db;
            }
        }
        return d;
    }

    /** Applies {@code event} to its job's row. */
    public void apply(ExportEvent event) throws Exception {
        long id = event.getJobID();
        ExportProgressType type = event.getEventType();
        if (type == null) {
            return;
        }
        switch (type) {
            case EXPORT_START -> db().updateProgress(id, ExportJobRecord.State.STARTED, null);
            case EXPORT_PROGRESS -> db().updateProgress(id, ExportJobRecord.State.PROGRESS, event.getProgress());
            case EXPORT_COMPLETE -> {
                String fileName = fileName(event.getLocation());
                if (fileName == null) {
                    db().fail(id, "The export finished without a file.");
                    return;
                }
                Long size = sizes.remove(id);
                if (size == null) {
                    lg.warn("export job {}: completed without its file's size; recorded as 0", id);
                }
                db().complete(id, fileName, size == null ? 0 : size, retention);
            }
            case EXPORT_FAILURE -> db().fail(id, event.getLocation() == null || event.getLocation().isBlank()
                    ? "The export failed." : event.getLocation());
            default -> { }
        }
    }

    /** The file name the completion's location ends in: one ASCII path segment, or null. */
    public static String fileName(String location) {
        if (location == null || location.isBlank()) {
            return null;
        }
        String path;
        try {
            path = URI.create(location.trim()).getPath();
        } catch (IllegalArgumentException e) {
            path = location.trim();
        }
        if (path == null) {
            return null;
        }
        String name = path.substring(path.lastIndexOf('/') + 1);
        if (name.isEmpty() || name.equals(".") || name.equals("..") || name.contains("\t") || name.contains("\\")) {
            return null;
        }
        for (int i = 0; i < name.length(); i++) {
            char c = name.charAt(i);
            if (c < 0x21 || c > 0x7E) {
                return null;
            }
        }
        return name;
    }

    /** For a completed export, the size of its file, measured on the export's thread before completion is fired. */
    private final java.util.Map<Long, Long> sizes = new java.util.concurrent.ConcurrentHashMap<>();

    /**
     * Records the size of a v2 export's file, read on the export's own thread (never on the event writer's, which a
     * hung storage mount would stall for every export); {@link #apply} takes it with the completion.
     */
    public void recordSize(long exportJobId, long bytes) {
        sizes.put(exportJobId, bytes);
    }

    /** For tests: whether a size is held for the job. */
    public boolean holdsSizeForTesting(long exportJobId) {
        return sizes.containsKey(exportJobId);
    }

    /** Forgets a job's recorded size (it failed, or timed out, after its file was measured). */
    public void forget(long exportJobId) {
        sizes.remove(exportJobId);
    }
}
