package cbit.vcell.clientdb;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.UnaryOperator;

import org.vcell.util.document.KeyValue;

import cbit.vcell.server.SimulationStatus;

/**
 * The desktop's cache of server simulation statuses, by simulation key. Several threads use it at once: the Swing
 * thread (reads, cache misses, document preloads, {@link #clear()}), the v0 or v2 event poll (status events), the
 * /api/v2 run-status poll (docs/api-v2-run-control-design.md §4.1) and a {@code 410} resync. So every operation is
 * atomic on its key.
 *
 * <p>A cached {@code null} status is a real entry (the simulation never ran, or the caller cannot see it): it is
 * kept apart from "not cached", which {@link java.util.concurrent.ConcurrentHashMap} could not hold as a value.
 */
final class SimulationStatusCache {

    /** One cached status; {@code status} null means "never ran". */
    record Entry(SimulationStatus status) {
    }

    private final ConcurrentHashMap<KeyValue, Entry> map = new ConcurrentHashMap<>();

    /** The cached entry, or null when the key is not cached. */
    Entry get(KeyValue key) {
        return map.get(key);
    }

    boolean contains(KeyValue key) {
        return map.containsKey(key);
    }

    /** Caches a status, replacing what was cached. */
    void put(KeyValue key, SimulationStatus status) {
        map.put(key, new Entry(status));
    }

    /**
     * Caches a status read from the server unless the key was cached meanwhile, and answers the status the cache holds
     * afterwards. The read is usually the newer of the two (an event reaches the desktop only after the server's settle
     * window), but whatever another thread cached rests on a server read of its own: a status event reads the server
     * first on a miss, then applies the event ({@link #update}). Replacing it would drop that event; keeping it loses
     * nothing the next event or read does not bring back.
     */
    SimulationStatus putIfAbsent(KeyValue key, SimulationStatus status) {
        Entry entry = new Entry(status);
        Entry previous = map.putIfAbsent(key, entry);
        return (previous == null ? entry : previous).status();
    }

    /**
     * Applies {@code update} to the cached status (null when not cached or never ran) and caches its result, atomically
     * for this key, so two updates of one simulation never lose each other. {@code update} must be quick and must not
     * call back into this cache.
     */
    SimulationStatus update(KeyValue key, UnaryOperator<SimulationStatus> update) {
        return map.compute(key, (k, old) -> new Entry(update.apply(old == null ? null : old.status()))).status();
    }

    void remove(KeyValue key) {
        map.remove(key);
    }

    /** The cached keys, a snapshot. */
    Set<KeyValue> keys() {
        return Set.copyOf(map.keySet());
    }

    void clear() {
        map.clear();
    }
}
