package org.vcell.restq.v2.data;

import java.time.Duration;

import io.quarkus.runtime.StartupEvent;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;
import org.eclipse.microprofile.config.inject.ConfigProperty;

/**
 * Refuses to start vcell-rest when the field reads' timeouts contradict each other (docs/api-v2-field-values-mesh-design.md
 * §4.3; step 4's second review).
 *
 * <p>A field read's reservation is opened before its storage read, and {@code vcell.api.data.unwritten-timeout} counts
 * from then. A read may take up to {@code vcell.api.data.timeout} on its worker before the response can start writing,
 * so an unwritten timeout not longer than that, with a {@link #MARGIN} for the response to reach its writer, would
 * release reservations of responses about to be written, which would then be refused. The unwritten timeout must also
 * be at most {@code vcell.api.data.write-timeout}, the longest any reservation is held.
 */
@ApplicationScoped
public class FieldReadSettingsCheck {

    /** What the unwritten timeout must exceed the worker timeout by: the time from a read's end to its writer's start. */
    static final Duration MARGIN = Duration.ofSeconds(10);

    @ConfigProperty(name = "vcell.api.data.timeout", defaultValue = "30s")
    Duration workerTimeout;

    @ConfigProperty(name = "vcell.api.data.unwritten-timeout", defaultValue = "60s")
    Duration unwrittenTimeout;

    @ConfigProperty(name = "vcell.api.data.write-timeout", defaultValue = "5m")
    Duration writeTimeout;

    @ConfigProperty(name = "vcell.api.data.anonymous-queue-wait", defaultValue = "10s")
    Duration anonymousQueueWait;

    void onStart(@Observes StartupEvent event) {
        check(workerTimeout, unwrittenTimeout, writeTimeout, anonymousQueueWait);
    }

    /** {@link #check(Duration, Duration, Duration, Duration)} with no wait for the anonymous share. */
    static void check(Duration workerTimeout, Duration unwrittenTimeout, Duration writeTimeout) {
        check(workerTimeout, unwrittenTimeout, writeTimeout, Duration.ZERO);
    }

    /**
     * @throws IllegalStateException unless anonymous queue wait + worker timeout + {@link #MARGIN} &le; unwritten timeout
     *                               &le; write timeout. A read's reservation is opened before it waits for the anonymous
     *                               worker share (review of #2450, item 4: the wait is counted here; the reservation still
     *                               opens before the read is handed on, so its deadline covers the whole request)
     */
    static void check(Duration workerTimeout, Duration unwrittenTimeout, Duration writeTimeout, Duration anonymousQueueWait) {
        Duration needed = anonymousQueueWait.plus(workerTimeout).plus(MARGIN);
        if (unwrittenTimeout.compareTo(needed) < 0) {
            throw new IllegalStateException("vcell.api.data.unwritten-timeout (" + unwrittenTimeout + ") must be at least "
                    + "vcell.api.data.anonymous-queue-wait (" + anonymousQueueWait + ") plus vcell.api.data.timeout ("
                    + workerTimeout + ") plus " + MARGIN + ": a field read may wait for the anonymous share and then take "
                    + "the whole worker timeout before its response starts writing, and its memory reservation must not be "
                    + "released before then. Raise vcell.api.data.unwritten-timeout or lower the others.");
        }
        if (unwrittenTimeout.compareTo(writeTimeout) > 0) {
            throw new IllegalStateException("vcell.api.data.unwritten-timeout (" + unwrittenTimeout + ") must be at most "
                    + "vcell.api.data.write-timeout (" + writeTimeout + "), the longest a field response holds its memory.");
        }
    }
}
