package org.vcell.restq.v2.data;

/**
 * Which share of the data area's budgets a read is taken from, and where its size is charged
 * (docs/api-v2-anonymous-limits-design.md §3.2, §3.3; D20-2, D20-5, D20-6). One per request, from
 * {@link DataShareCallers#forCaller}, carried by the {@link ResolvedDataset} the request resolved.
 *
 * <ul>
 *   <li>An <b>anonymous</b> read (no token, or a login with no linked VCell account) takes a permit of the anonymous
 *       storage-worker share ({@code vcell.api.data.anonymous-workers}) and its bytes from the anonymous in-flight share
 *       ({@code vcell.api.data.anonymous-inflight-bytes}), each <b>in addition to</b> the pod-wide one.</li>
 *   <li>A signed-in read ({@link #SIGNED_IN}) takes only the pod-wide permits, as before D-20.</li>
 * </ul>
 */
public interface DataShare {

    /**
     * {@code Retry-After} of a {@code 503} for a full anonymous share, of workers or of bytes (§3.3, D20-6): 5 s, at or
     * below the 10 s the desktop and the hosted viewer wait. The pod-wide budgets keep theirs (30 s and 10 s). The default
     * of {@code vcell.api.data.anonymous-retry-after}, a setting since 2026-12-04.
     */
    int ANONYMOUS_RETRY_AFTER_SECONDS = 5;

    /** The {@code detail} of that {@code 503} (§3.3). */
    String ANONYMOUS_BUSY_DETAIL = "The server is busy reading data for visitors who are not signed in. "
            + "Try again shortly, or sign in.";

    /** Added to the {@code 413} description of every data endpoint whose reads reserve memory (the spec). */
    String ANONYMOUS_TOO_LARGE_DESCRIPTION = " Also when a caller who is not signed in (no token, or a login with no "
            + "linked VCell account) asks for more than this server reads for such callers at once: sign in.";

    /** Whether the read counts against the anonymous shares (D20-2). */
    boolean anonymous();

    /**
     * The size debit (§3.2, D20-5): called once per byte reservation, after the read was admitted, with the most bytes
     * the reservation held. The caller's limiter turns it into tokens ({@code vcell.api.anonymous.bytes-per-token}) and
     * takes them from the request's buckets, which may go negative. Never throws, never refuses: the read has already
     * been done. Called from any thread (a storage worker, or the thread that ends the response).
     */
    void debitReservedBytes(long bytes);

    /**
     * Whether the request's client has gone (its connection closed): a read waiting for the anonymous share then gives
     * up its place without taking a permit (amended 2026-12-04, design §4.2). Called from the request's thread while it
     * waits. False when it cannot be told.
     */
    default boolean clientGone() {
        return false;
    }

    /**
     * The request's hold on a permit of the anonymous worker share, so that its reads wait for the share at most once
     * (review of #2450, item 1); null when reads are not tied to a request (each then takes and gives back its own).
     */
    default AnonymousLease lease() {
        return null;
    }

    /** A linked VCell user: the pod-wide budgets only, and no size debit (D20-14: no per-identity limits). */
    DataShare SIGNED_IN = new DataShare() {
        @Override
        public boolean anonymous() {
            return false;
        }

        @Override
        public void debitReservedBytes(long bytes) {
        }

        @Override
        public String toString() {
            return "signed-in";
        }
    };
}
