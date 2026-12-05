package org.vcell.admin.cli.sim.reclaim;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/** An in-memory {@link LiveKeySource}. No test ever touches a real database. */
final class FakeLiveKeySource implements LiveKeySource {

    DatabaseIdentity identity = new DatabaseIdentity("jdbc:fake://test", "fake");
    long simulationRows = 1_000_000;
    long externalDataRows = 10;
    final Set<Long> globalKeys = new HashSet<>();
    final Map<String, Set<Long>> owned = new HashMap<>();
    final Set<String> users = new HashSet<>();
    int globalSnapshots = 0;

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
        return LiveKeys.of(globalKeys);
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
        return globalKeys.contains(key);
    }
}
