package org.vcell.restq.v2.data;

import io.quarkus.runtime.StartupEvent;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;
import org.eclipse.microprofile.config.inject.ConfigProperty;

/**
 * Refuses to start vcell-rest when the anonymous shares of the data area do not fit their budgets
 * (docs/api-v2-anonymous-limits-design.md §4.2, D20-6): each share is at least 1, and at least one storage worker, one
 * secondary-storage permit and {@link #SIGNED_IN_MIN_BYTES} of {@code inflight-bytes} are left to signed-in reads, so no
 * setting can let anonymous reads take the whole data area. The secondary permits anonymous reads may hold are
 * {@code min(anonymous-workers, secondary-workers - 1)} ({@link DataStorageWorkers}), so {@code secondary-workers} must
 * be at least 2.
 */
@ApplicationScoped
public class AnonymousDataSharesCheck {

    /** What {@code inflight-bytes} must keep for signed-in reads: 64 MB. */
    static final long SIGNED_IN_MIN_BYTES = 64L << 20;

    /** The default of {@code vcell.api.data.anonymous-inflight-bytes}: 96 MB. */
    static final long DEFAULT_ANONYMOUS_INFLIGHT_BYTES = 96L << 20;

    @ConfigProperty(name = "vcell.api.data.workers", defaultValue = "16")
    int workers;

    @ConfigProperty(name = "vcell.api.data.secondary-workers", defaultValue = "4")
    int secondaryWorkers;

    @ConfigProperty(name = "vcell.api.data.anonymous-workers", defaultValue = "4")
    int anonymousWorkers;

    @ConfigProperty(name = "vcell.api.data.inflight-bytes", defaultValue = "268435456")
    long inflightBytes;

    @ConfigProperty(name = "vcell.api.data.anonymous-inflight-bytes", defaultValue = "100663296")
    long anonymousInflightBytes;

    @ConfigProperty(name = "vcell.api.data.anonymous-queue-wait", defaultValue = "10s")
    java.time.Duration anonymousQueueWait;

    @ConfigProperty(name = "vcell.api.data.anonymous-queue-max", defaultValue = "50")
    int anonymousQueueMax;

    /** The longest {@code anonymous-queue-wait} may be: the desktop's metadata reads give up after 30 s. */
    static final java.time.Duration MAX_QUEUE_WAIT = java.time.Duration.ofSeconds(20);

    @ConfigProperty(name = "vcell.api.anonymous.capacity-wait", defaultValue = "10s")
    java.time.Duration capacityWait;

    /**
     * The most an anonymous request may wait in all, at the limiter and then at the worker share (review of #2450,
     * item 1): the desktop's metadata reads give up after 30 s, so the two waits together leave at least 10 s for the
     * read itself.
     */
    static final java.time.Duration MAX_COMBINED_WAIT = java.time.Duration.ofSeconds(20);

    /** @throws IllegalStateException unless capacity-wait + anonymous-queue-wait &le; {@link #MAX_COMBINED_WAIT} */
    static void checkCombinedWait(java.time.Duration capacityWait, java.time.Duration anonymousQueueWait) {
        if (capacityWait.plus(anonymousQueueWait).compareTo(MAX_COMBINED_WAIT) > 0) {
            throw new IllegalStateException("vcell.api.anonymous.capacity-wait (" + capacityWait + ") plus "
                    + "vcell.api.data.anonymous-queue-wait (" + anonymousQueueWait + ") must be at most " + MAX_COMBINED_WAIT
                    + ": an anonymous request may wait at both, and the desktop gives up on a metadata read after 30 s.");
        }
    }

    @ConfigProperty(name = "vcell.api.data.anonymous-retry-after", defaultValue = "5")
    int anonymousRetryAfter;

    @ConfigProperty(name = "vcell.api.data.anonymous-secondary-workers", defaultValue = "0")
    int anonymousSecondaryWorkers;

    private static final org.apache.logging.log4j.Logger lg =
            org.apache.logging.log4j.LogManager.getLogger(AnonymousDataSharesCheck.class);

    void onStart(@Observes StartupEvent event) {
        check(workers, secondaryWorkers, anonymousWorkers, inflightBytes, anonymousInflightBytes);
        checkQueue(anonymousQueueWait, anonymousQueueMax);
        checkTunables(secondaryWorkers, anonymousSecondaryWorkers, anonymousRetryAfter);
        checkCombinedWait(capacityWait, anonymousQueueWait);
        lg.info(describe());
    }

    /** The startup line: the data area's anonymous settings as this pod reads them (amended 2026-12-04). */
    public String describe() {
        return "anonymous data shares: vcell.api.data.workers=" + workers + ", vcell.api.data.secondary-workers="
                + secondaryWorkers + ", vcell.api.data.anonymous-workers=" + anonymousWorkers
                + ", vcell.api.data.anonymous-secondary-workers=" + (anonymousSecondaryWorkers > 0
                ? Integer.toString(anonymousSecondaryWorkers)
                : "0 (min(anonymous-workers, secondary-workers - 1) = " + Math.max(1, Math.min(anonymousWorkers, secondaryWorkers - 1)) + ")")
                + ", vcell.api.data.inflight-bytes=" + inflightBytes + ", vcell.api.data.anonymous-inflight-bytes="
                + anonymousInflightBytes + ", vcell.api.data.anonymous-queue-wait=" + anonymousQueueWait.toMillis()
                + "ms, vcell.api.data.anonymous-queue-max=" + anonymousQueueMax + ", vcell.api.data.anonymous-retry-after="
                + anonymousRetryAfter + "s";
    }

    /**
     * @throws IllegalStateException unless {@code anonymous-secondary-workers} is 0 (the default) or 1 to
     *                               {@code secondary-workers - 1}, and {@code anonymous-retry-after} is 1 to 10 s (the
     *                               desktop waits at most 10 s)
     */
    static void checkTunables(int secondaryWorkers, int anonymousSecondaryWorkers, int anonymousRetryAfter) {
        if (anonymousSecondaryWorkers < 0 || anonymousSecondaryWorkers > secondaryWorkers - 1) {
            throw new IllegalStateException("vcell.api.data.anonymous-secondary-workers (" + anonymousSecondaryWorkers
                    + ") must be 0 (the default) or leave at least one of vcell.api.data.secondary-workers ("
                    + secondaryWorkers + ") to signed-in reads.");
        }
        if (anonymousRetryAfter < 1 || anonymousRetryAfter > 10) {
            throw new IllegalStateException("vcell.api.data.anonymous-retry-after (" + anonymousRetryAfter + ") must be 1 "
                    + "to 10 s: the desktop waits for a Retry-After of at most 10 s.");
        }
    }

    /**
     * @throws IllegalStateException unless 0 &le; {@code anonymous-queue-wait} &le; {@link #MAX_QUEUE_WAIT} and
     *                               {@code anonymous-queue-max} &ge; 0 (amended 2026-12-04, design §4.2)
     */
    static void checkQueue(java.time.Duration wait, int queueMax) {
        if (wait == null || wait.isNegative() || wait.compareTo(MAX_QUEUE_WAIT) > 0) {
            throw new IllegalStateException("vcell.api.data.anonymous-queue-wait (" + wait + ") must be 0 to "
                    + MAX_QUEUE_WAIT.toSeconds() + " s: the desktop gives up on a metadata read after 30 s.");
        }
        if (queueMax < 0) {
            throw new IllegalStateException("vcell.api.data.anonymous-queue-max (" + queueMax + ") cannot be negative.");
        }
    }

    /**
     * @throws IllegalStateException unless 1 &le; anonymous workers &le; workers - 1, secondary workers &ge; 2, and
     *                               1 &le; anonymous bytes &le; inflight bytes - {@link #SIGNED_IN_MIN_BYTES}
     */
    static void check(int workers, int secondaryWorkers, int anonymousWorkers, long inflightBytes, long anonymousInflightBytes) {
        if (anonymousWorkers < 1 || anonymousWorkers > workers - 1) {
            throw new IllegalStateException("vcell.api.data.anonymous-workers (" + anonymousWorkers + ") must be at least 1 "
                    + "and leave at least one of vcell.api.data.workers (" + workers + ") to signed-in reads.");
        }
        if (secondaryWorkers < 2) {
            throw new IllegalStateException("vcell.api.data.secondary-workers (" + secondaryWorkers + ") must be at least 2: "
                    + "anonymous reads hold at most secondary-workers - 1 of them, and signed-in reads keep at least one.");
        }
        if (anonymousInflightBytes < 1 || anonymousInflightBytes > inflightBytes - SIGNED_IN_MIN_BYTES) {
            throw new IllegalStateException("vcell.api.data.anonymous-inflight-bytes (" + anonymousInflightBytes + ") must be "
                    + "at least 1 and leave at least " + SIGNED_IN_MIN_BYTES + " bytes of vcell.api.data.inflight-bytes ("
                    + inflightBytes + ") to signed-in reads.");
        }
    }
}
