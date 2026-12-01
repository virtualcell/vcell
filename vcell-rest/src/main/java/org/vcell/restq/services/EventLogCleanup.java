package org.vcell.restq.services;

import cbit.vcell.modeldb.AdminDBTopLevel;
import io.quarkus.scheduler.Scheduled;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.vcell.restq.db.AgroalConnectionFactory;
import org.vcell.util.DataAccessException;
import org.vcell.util.document.VCellServerID;

import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;

/**
 * Deletes this site's {@code vc_eventlog} rows older than {@code vcell.eventlog.cleanup.retention}, every
 * {@code vcell.eventlog.cleanup.every} ({@code off} disables it), in batches of
 * {@code vcell.eventlog.cleanup.batchSize} rows (docs/sched-event-log-proposal.md §3.6, docs/api-v2-run-control-design.md
 * §3.4). Only this site's rows ({@link VCellServerID#getSystemServerID()}): dev and prod share one database, and one
 * site's retention never deletes another site's events.
 *
 * <p>The cutoff is the database clock minus the retention ({@link #cutoff}), bound as a wall-clock time in this JVM's
 * time zone, as sched writes {@code insertDate} in its own; both run in America/New_York (docs/database-design-patterns.md,
 * "Event log").
 *
 * <p>Safe with several replicas: each runs the same conditional deletes, so a second run in the same interval deletes
 * nothing more.
 */
@ApplicationScoped
public class EventLogCleanup {
    private final static Logger lg = LogManager.getLogger(EventLogCleanup.class);

    private final AdminDBTopLevel adminDBTopLevel;

    @ConfigProperty(name = "vcell.eventlog.cleanup.retention", defaultValue = "24h")
    Duration retention;

    @ConfigProperty(name = "vcell.eventlog.cleanup.batchSize", defaultValue = "10000")
    int batchSize;

    @Inject
    public EventLogCleanup(AgroalConnectionFactory agroalConnectionFactory) throws DataAccessException {
        try {
            adminDBTopLevel = new AdminDBTopLevel(agroalConnectionFactory);
        } catch (SQLException e) {
            throw new DataAccessException("database error during initialization", e);
        }
    }

    @Scheduled(identity = "eventlog-cleanup", every = "${vcell.eventlog.cleanup.every:15m}",
            delayed = "${vcell.eventlog.cleanup.delayed:5m}", concurrentExecution = Scheduled.ConcurrentExecution.SKIP)
    void scheduledCleanup() {
        try {
            int deleted = deleteExpiredEvents(retention, batchSize);
            if (deleted > 0) {
                lg.info("deleted {} events of site {} older than {}", deleted, VCellServerID.getSystemServerID(), retention);
            }
        } catch (Exception e) {
            // the next run tries again; events are notifications, and a late cleanup only keeps them longer
            lg.warn("event log cleanup failed: {}", e.getMessage(), e);
        }
    }

    /**
     * Deletes this site's events inserted more than {@code retention} ago, {@code batchSize} rows per transaction, until
     * none remain.
     *
     * @return the number of events deleted
     */
    public int deleteExpiredEvents(Duration retention, int batchSize) throws DataAccessException, SQLException {
        if (retention.isNegative() || retention.isZero()) {
            throw new IllegalArgumentException("retention must be positive, was " + retention);
        }
        return adminDBTopLevel.deleteEventsBefore(VCellServerID.getSystemServerID(), cutoff(retention), batchSize, true);
    }

    /**
     * The cutoff: the database clock minus {@code retention}. The database clock is what {@code insertDate} is written
     * with and what the events endpoint measures cursors and its settle window on, so the reader's retention (kept at
     * least a minute shorter by {@code EventLogSettingsCheck}) and this cutoff cannot drift apart with the pods' own
     * clocks (review of #2340, finding 1).
     */
    public Instant cutoff(Duration retention) throws DataAccessException, SQLException {
        return adminDBTopLevel.databaseNow(true).minus(retention);
    }
}
