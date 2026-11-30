package org.vcell.restq.services;

import io.quarkus.scheduler.Scheduled;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.eclipse.microprofile.config.inject.ConfigProperty;

import java.time.Duration;

/**
 * Deletes decided {@code vc_simrunrequest} rows (ACCEPTED or REJECTED) older than
 * {@code vcell.simrunrequest.cleanup.retention}, every {@code vcell.simrunrequest.cleanup.every} ({@code off}
 * disables it). PENDING rows are never deleted: a start waiting for sched must survive a long sched outage
 * (docs/sched-run-request-proposal.md §3.1).
 *
 * <p>Safe with several replicas: each runs the same conditional DELETE, so a second run in the same interval
 * deletes nothing more, and no row a replica deletes is one another still needs.
 */
@ApplicationScoped
public class SimRunRequestCleanup {
    private final static Logger lg = LogManager.getLogger(SimRunRequestCleanup.class);

    @Inject
    SimulationRestService simulationRestService;

    @ConfigProperty(name = "vcell.simrunrequest.cleanup.retention", defaultValue = "24h")
    Duration retention;

    @Scheduled(identity = "simrunrequest-cleanup", every = "${vcell.simrunrequest.cleanup.every:1h}",
            delayed = "5m", concurrentExecution = Scheduled.ConcurrentExecution.SKIP)
    void scheduledCleanup() {
        try {
            int deleted = simulationRestService.deleteFinishedRunRequests(retention);
            if (deleted > 0) {
                lg.info("deleted {} decided run requests older than {}", deleted, retention);
            }
        } catch (Exception e) {
            // the next run tries again; a failure here never affects requests that are still pending
            lg.warn("run request cleanup failed: {}", e.getMessage(), e);
        }
    }
}
