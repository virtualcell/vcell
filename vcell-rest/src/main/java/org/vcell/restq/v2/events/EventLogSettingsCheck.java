package org.vcell.restq.v2.events;

import java.time.Duration;

import io.quarkus.runtime.StartupEvent;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;
import org.eclipse.microprofile.config.inject.ConfigProperty;

/**
 * Refuses to start vcell-rest when the event log's read retention could outlive its cleanup (review of #2340, finding 1;
 * docs/api-v2-run-control-design.md §3.8).
 *
 * <p>A cursor is honoured until {@code vcell.eventlog.retention} (minus the settle window) after it was issued, and the
 * cleanup deletes events {@code vcell.eventlog.cleanup.retention} after they were inserted. If the first were not
 * shorter, a cursor the reader still accepts could point past events the cleanup has deleted, and the client would miss
 * them silently instead of getting {@code 410} and resynchronising. Both are measured on the database clock. The margin,
 * {@link #MARGIN}, covers the cleanup running a little early within its interval and the poll's own duration.
 */
@ApplicationScoped
public class EventLogSettingsCheck {

    /** The read retention must be at least this much shorter than the cleanup's. */
    static final Duration MARGIN = Duration.ofMinutes(1);

    @ConfigProperty(name = "vcell.eventlog.retention", defaultValue = "PT23H59M")
    Duration readRetention;

    @ConfigProperty(name = "vcell.eventlog.cleanup.retention", defaultValue = "24h")
    Duration cleanupRetention;

    void onStart(@Observes StartupEvent event) {
        check(readRetention, cleanupRetention);
    }

    /**
     * @throws IllegalStateException unless {@code readRetention} &le; {@code cleanupRetention} &minus; {@link #MARGIN}
     */
    static void check(Duration readRetention, Duration cleanupRetention) {
        if (readRetention.compareTo(cleanupRetention.minus(MARGIN)) > 0) {
            throw new IllegalStateException("vcell.eventlog.retention (" + readRetention + ") must be at most "
                    + "vcell.eventlog.cleanup.retention (" + cleanupRetention + ") minus " + MARGIN + ": otherwise a cursor "
                    + "the events endpoint still accepts can point past events the cleanup has already deleted, and "
                    + "clients miss them without a 410. Lower vcell.eventlog.retention or raise the cleanup's retention.");
        }
    }

    /** For tests: run the startup check with these settings. */
    void checkForTesting(Duration read, Duration cleanup) {
        this.readRetention = read;
        this.cleanupRetention = cleanup;
        onStart(null);
    }
}
