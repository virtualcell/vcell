package org.vcell.admin.cli.sim.reclaim;

import java.util.Set;

/**
 * Where the reclaim tool learns which keys are live. The production implementation is {@link JdbcLiveKeySource};
 * tests use an in-memory fake. Every method may throw: a thrown error aborts the run, and nothing is acted on.
 */
public interface LiveKeySource {

    /** The database the keys come from, printed before anything else and compared with the operator's expectation. */
    record DatabaseIdentity(String url, String user) {
        @Override
        public String toString() {
            return url + " (user " + user + ")";
        }
    }

    DatabaseIdentity identity() throws Exception;

    /** {@code count(*)} of {@code vc_simulation}: the global sanity floor is checked against it. */
    long simulationRowCount() throws Exception;

    /** {@code count(*)} of {@code vc_externaldata}: must be above zero. */
    long externalDataRowCount() throws Exception;

    /**
     * Every key that must never be treated as an orphan, in any directory (audit F3): every {@code vc_simulation.id}
     * under any owner, every non-null {@code vc_simulation.parentSimRef}, and every {@code vc_externaldata.id}.
     */
    LiveKeys globalLiveKeys() throws Exception;

    /** The keys of the {@code vc_simulation} and {@code vc_externaldata} rows the user owns. */
    LiveKeys userOwnedKeys(String userid) throws Exception;

    /** Every {@code vc_userinfo.userid}; a directory whose name is not one of these is never scanned. */
    Set<String> knownUserids() throws Exception;

    /** A targeted re-check, just before an entry is acted on, that its key is still not live anywhere. */
    boolean isLiveKey(long key) throws Exception;
}
