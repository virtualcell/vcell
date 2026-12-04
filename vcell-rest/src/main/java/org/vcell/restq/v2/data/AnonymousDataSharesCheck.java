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

    void onStart(@Observes StartupEvent event) {
        check(workers, secondaryWorkers, anonymousWorkers, inflightBytes, anonymousInflightBytes);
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
