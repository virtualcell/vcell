package org.vcell.restq.services.Exports;

import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Duration;
import java.util.Optional;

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
 * started, progress, completed (with its file's name and size, and the expiry {@value #RETENTION_SETTING} later) or
 * failed. Called by {@link ExportEventLogWriter} on its writer thread, so the export never waits for the database
 * (run-control §3.8); a final row is never moved again ({@code ExportJobDbDriver}'s guarded updates).
 */
@ApplicationScoped
public class ExportJobRowUpdater {

    /** How long a completed v2 export's file is kept (EX-9: 30 days); the row's {@code expireDate}. */
    public static final String RETENTION_SETTING = "vcell.export.retention";

    @Inject
    AgroalConnectionFactory connectionFactory;

    @ConfigProperty(name = RETENTION_SETTING, defaultValue = "P30D")
    Duration retention;

    @ConfigProperty(name = "vcell.export.v2-dir")
    Optional<String> v2Dir;

    private volatile ExportJobDBTopLevel db;
    private volatile Path v2DirForTesting;

    /** For tests: the v2 directory the completed file's size is read from (null restores the setting). */
    public void setV2DirForTesting(Path dir) {
        this.v2DirForTesting = dir;
    }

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
                db().complete(id, fileName, size(id, fileName), retention);
            }
            case EXPORT_FAILURE -> db().fail(id, event.getLocation() == null || event.getLocation().isBlank()
                    ? "The export failed." : event.getLocation());
            default -> { }
        }
    }

    /** The file name the completion's location ends in: one ASCII path segment, or null. */
    static String fileName(String location) {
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

    private long size(long id, String fileName) {
        try {
            Path root = v2DirForTesting != null ? v2DirForTesting : Paths.get(v2Dir.orElseThrow());
            Path file = root.resolve(Long.toString(id)).resolve(fileName);
            return Files.size(file);
        } catch (Exception e) {
            return 0;
        }
    }
}
