package org.vcell.restq.v2.data;

import org.vcell.util.document.User;

/**
 * The seam between the data area's shares (D-20 step 2) and the anonymous limiter (D-20 step 1,
 * docs/api-v2-anonymous-limits-design.md §3.2, §6.1): "does this request count as anonymous for the data shares, and
 * where is its size charged?" One method, called once per request on the request's thread, by
 * {@link SimulationDataStore#resolve}.
 *
 * <p>{@link LimiterDataShareCallers} answers it on step 1's {@code CallerKinds} and {@code AnonymousLimits}.
 */
public interface DataShareCallers {

    /**
     * The share of the request that resolved {@code linkedCaller}.
     *
     * @param linkedCaller {@code Callers.optionalLinkedUser} of the request's identity: the linked VCell user, or null
     *                     for a request with no token and for a login with no linked VCell account (DM-15), which the
     *                     data endpoints read as anonymous and D20-2 limits as anonymous
     */
    DataShare forCaller(User linkedCaller);
}
