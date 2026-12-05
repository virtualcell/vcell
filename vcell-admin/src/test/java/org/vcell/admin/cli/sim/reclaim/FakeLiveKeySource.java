package org.vcell.admin.cli.sim.reclaim;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.function.LongPredicate;

/**
 * An in-memory {@link LiveKeySource}. No test ever touches a real database.
 * <p>
 * Like a real snapshot, {@link #globalLiveKeys()} holds at least one key per {@code vc_simulation} row: the named
 * test keys plus filler keys {@code 10^15 + i}, whose 16-digit spelling is no prefix of any name in the fixtures.
 */
final class FakeLiveKeySource implements LiveKeySource {

    static final long FILLER_BASE = 1_000_000_000_000_000L;

    DatabaseIdentity identity = new DatabaseIdentity("jdbc:fake://test", "fake");
    long simulationRows = 600_000;
    long externalDataRows = 10;
    /** filler keys in the snapshot; by default enough to match {@link #simulationRows} */
    Long fillerKeys = null;
    final Set<Long> globalKeys = new HashSet<>();
    final Map<String, Set<Long>> owned = new HashMap<>();
    final Set<String> users = new HashSet<>();
    int globalSnapshots = 0;
    /** if set, consulted by {@link #isLiveKey} instead of the snapshot keys (a key saved after the snapshot) */
    LongPredicate isLiveOverride = null;
    /** runs inside {@link #isLiveKey}, i.e. between the reclassification and the final lstat */
    Runnable onIsLiveKey = null;
    /** if set, {@link #isLiveKey} throws it (a transient database error) */
    RuntimeException isLiveKeyFailure = null;

    FakeLiveKeySource own(String user, long... keys) {
        users.add(user);
        Set<Long> set = owned.computeIfAbsent(user, k -> new HashSet<>());
        for (long key : keys) {
            set.add(key);
            globalKeys.add(key);
        }
        return this;
    }

    /** A key live elsewhere: another owner's simulation, a parentSimRef, or field data. */
    FakeLiveKeySource global(long... keys) {
        for (long key : keys) {
            globalKeys.add(key);
        }
        return this;
    }

    @Override
    public DatabaseIdentity identity() {
        return identity;
    }

    @Override
    public long simulationRowCount() {
        return simulationRows;
    }

    @Override
    public long externalDataRowCount() {
        return externalDataRows;
    }

    @Override
    public LiveKeys globalLiveKeys() {
        globalSnapshots++;
        LiveKeys.Builder b = new LiveKeys.Builder();
        for (long key : globalKeys) {
            b.add(key);
        }
        long filler = fillerKeys != null ? fillerKeys : simulationRows;
        for (long i = 0; i < filler; i++) {
            b.add(FILLER_BASE + i);
        }
        return b.build();
    }

    @Override
    public LiveKeys userOwnedKeys(String userid) {
        return LiveKeys.of(owned.getOrDefault(userid, Set.of()));
    }

    @Override
    public Set<String> knownUserids() {
        return users;
    }

    @Override
    public boolean isLiveKey(long key) {
        if (onIsLiveKey != null) {
            onIsLiveKey.run();
        }
        if (isLiveKeyFailure != null) {
            throw isLiveKeyFailure;
        }
        if (isLiveOverride != null) {
            return isLiveOverride.test(key);
        }
        return globalKeys.contains(key) || (key >= FILLER_BASE && key < FILLER_BASE + simulationRows);
    }
}
