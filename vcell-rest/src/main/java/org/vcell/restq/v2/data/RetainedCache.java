package org.vcell.restq.v2.data;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.ToLongFunction;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.vcell.restq.v2.problems.ServiceUnavailableException;

/**
 * A per-pod cache of values reads parsed, accounted in the data area's {@code inflight-bytes}: {@link TableCache}'s
 * design (docs/api-v2-nonspatial-results-design.md §5.2, NS-7) for any immutable value. It keeps the FEniCSx bundle
 * meshes B4 locates points in ({@link FenicsBundleReader}, docs/api-v2-3d-viewer-data-design.md §6).
 *
 * <ul>
 *   <li><b>Key</b>: the value's version, built by the caller from the {@code stat}s of the files it was parsed from, so
 *       a changed file is a new key and is never answered from here. Old keys age out.</li>
 *   <li><b>Bound</b>: {@code maxBytes} (0 keeps nothing), least recently used evicted first; an entry over a quarter of
 *       it is not kept.</li>
 *   <li><b>Accounting</b> (D-20): every entry's bytes are {@linkplain ByteReservations#retain retained} from the read
 *       budget, so reads and caches together never pass it; an entry the budget cannot take now is not kept. The cache
 *       gives way to reads: it is the budget's reclaimer under its {@code role}
 *       ({@link ByteReservations#setReclaimer(String, ByteReservations.Reclaimer)}).</li>
 *   <li><b>Single flight</b>: concurrent misses of one key wait for the one load. A waiter whose loader failed with a
 *       {@code 503} (its own reservation or worker share, not the value) loads once itself.</li>
 * </ul>
 *
 * <p>A cached value is shared by every reader and must never be changed.
 *
 * @param <V> the value; immutable once loaded
 * @param <E> what a load may throw
 */
final class RetainedCache<V, E extends Exception> implements ByteReservations.Reclaimer {

    private static final Logger lg = LogManager.getLogger(RetainedCache.class);

    /** What {@link #getOrLoad} answered. */
    static final class Lookup<V> {
        final V value;
        /** True when this caller loaded the value (a miss); false for a hit, or a wait on another caller's load. */
        final boolean loadedHere;

        Lookup(V value, boolean loadedHere) {
            this.value = value;
            this.loadedHere = loadedHere;
        }
    }

    /** Loads the value on the calling storage worker. */
    @FunctionalInterface
    interface Loader<V, E extends Exception> {
        /**
         * @return the value and whether it may be kept (false: its files changed while it was read, so the key may
         *         not be its version); a null value is answered and not kept
         */
        Loaded<V> load() throws E;
    }

    /** A {@link Loader}'s answer. */
    static final class Loaded<V> {
        final V value;
        final boolean keep;

        Loaded(V value, boolean keep) {
            this.value = value;
            this.keep = keep;
        }
    }

    private static final class Entry<V> {
        final V value;
        final long bytes;
        final ByteReservations budget;

        Entry(V value, long bytes, ByteReservations budget) {
            this.value = value;
            this.bytes = bytes;
            this.budget = budget;
        }
    }

    private final String role;
    private final Class<E> failure;
    private final long maxBytes;
    private final ToLongFunction<V> weigher;
    /** Least recently used first. Guarded by {@code this}. */
    private final LinkedHashMap<String, Entry<V>> entries = new LinkedHashMap<>(16, 0.75f, true);
    /** Bytes of {@link #entries}. Guarded by {@code this}. */
    private long bytes;
    private final ConcurrentHashMap<String, CompletableFuture<V>> loads = new ConcurrentHashMap<>();
    private final AtomicLong hits = new AtomicLong();
    private final AtomicLong loadsRun = new AtomicLong();
    private final AtomicLong evictions = new AtomicLong();
    private final AtomicLong notKept = new AtomicLong();

    /**
     * @param role     its reclaimer's role in the budget
     * @param failure  the checked exception a load throws, rethrown to every caller waiting on it
     * @param maxBytes the most bytes kept; 0: nothing is kept (single flight still applies)
     * @param weigher  the bytes a value holds
     */
    RetainedCache(String role, Class<E> failure, long maxBytes, ToLongFunction<V> weigher) {
        if (maxBytes < 0) {
            throw new IllegalArgumentException(role + " cache bytes must be at least 0: " + maxBytes);
        }
        this.role = role;
        this.failure = failure;
        this.maxBytes = maxBytes;
        this.weigher = weigher;
    }

    /**
     * The value of {@code key}: from the cache, or from the load another caller is running, or loaded here by
     * {@code loader} and then kept if it may be, fits the cache and {@code budget} can retain it now.
     *
     * @throws E the load failed (for every caller waiting on it)
     */
    Lookup<V> getOrLoad(String key, Loader<V, E> loader, ByteReservations budget) throws E {
        return getOrLoad(key, loader, budget, true);
    }

    private Lookup<V> getOrLoad(String key, Loader<V, E> loader, ByteReservations budget, boolean mayRetry) throws E {
        V cached = lookup(key);
        if (cached != null) {
            hits.incrementAndGet();
            return new Lookup<>(cached, false);
        }
        CompletableFuture<V> mine = new CompletableFuture<>();
        CompletableFuture<V> theirs = loads.putIfAbsent(key, mine);
        if (theirs != null) {
            try {
                V value = await(theirs);
                if (value == null) {
                    // the other load found nothing, or a value read while its files changed: load our own
                    Loaded<V> own = loadOnce(key, loader, budget);
                    return new Lookup<>(own.value, true);
                }
                hits.incrementAndGet();
                return new Lookup<>(value, false);
            } catch (ServiceUnavailableException e) {
                // the loader's own reservation or share was refused, not the value: try once as a loader
                if (mayRetry) {
                    return getOrLoad(key, loader, budget, false);
                }
                throw e;
            }
        }
        try {
            // a load that finished between the lookup and putIfAbsent has kept its value
            V value = lookup(key);
            if (value != null) {
                hits.incrementAndGet();
                mine.complete(value);
                return new Lookup<>(value, false);
            }
            Loaded<V> loaded = loadOnce(key, loader, budget);
            // waiters share a value of this key's version; one read while its files changed is this caller's only
            mine.complete(loaded.keep ? loaded.value : null);
            return new Lookup<>(loaded.value, true);
        } catch (Exception | Error e) {
            mine.completeExceptionally(e);
            throw e;
        } finally {
            loads.remove(key, mine);
        }
    }

    /** Loads the value here, keeping it if it may be kept. */
    private Loaded<V> loadOnce(String key, Loader<V, E> loader, ByteReservations budget) throws E {
        loadsRun.incrementAndGet();
        Loaded<V> loaded = loader.load();
        if (loaded.value != null && loaded.keep) {
            keep(key, loaded.value, budget);
        } else if (loaded.value != null) {
            notKept.incrementAndGet();
        }
        return loaded;
    }

    private V await(CompletableFuture<V> load) throws E {
        try {
            return load.get();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new ServiceUnavailableException("Interrupted while waiting for a read of the same data.", 1, null);
        } catch (ExecutionException e) {
            Throwable cause = e.getCause();
            if (failure.isInstance(cause)) {
                throw failure.cast(cause);
            }
            if (cause instanceof RuntimeException re) {
                throw re;
            }
            if (cause instanceof Error err) {
                throw err;
            }
            throw new IllegalStateException("the " + role + " load failed: " + cause, cause);
        }
    }

    /** The cached value of {@code key}, now most recently used; null if none. */
    private synchronized V lookup(String key) {
        Entry<V> e = entries.get(key);
        return e == null ? null : e.value;
    }

    /** Keeps {@code value} if it fits: at most a quarter of the cache, and retained from {@code budget} now. */
    private void keep(String key, V value, ByteReservations budget) {
        long weight = weigher.applyAsLong(value);
        if (weight > maxBytes / 4) {
            notKept.incrementAndGet();
            return;
        }
        budget.setReclaimer(role, this);
        List<Entry<V>> evicted = new ArrayList<>();
        boolean kept;
        synchronized (this) {
            Entry<V> old = entries.remove(key);
            if (old != null) {
                bytes -= old.bytes;
                evicted.add(old);
            }
            evictUntil(maxBytes - weight, evicted);
            // the evicted entries' bytes go back before the retain, so a nearly full budget does not drop old entries
            // and then refuse the new one for their bytes
            release(evicted);
            kept = budget.retain(weight);
            if (kept) {
                entries.put(key, new Entry<>(value, weight, budget));
                bytes += weight;
            }
        }
        if (!kept) {
            notKept.incrementAndGet();
            lg.debug("{} cache: {} bytes not kept for {}, the read budget is full", role, weight, key);
        }
    }

    /** Removes least recently used entries until at most {@code target} bytes are held. Holds {@code this}. */
    private void evictUntil(long target, List<Entry<V>> evicted) {
        Iterator<Map.Entry<String, Entry<V>>> it = entries.entrySet().iterator();
        while (bytes > target && it.hasNext()) {
            Entry<V> e = it.next().getValue();
            it.remove();
            bytes -= e.bytes;
            evicted.add(e);
        }
    }

    private void release(List<Entry<V>> evicted) {
        for (Entry<V> e : evicted) {
            e.budget.release(e.bytes);
            evictions.incrementAndGet();
        }
    }

    /** Reads need the budget: evicts least recently used entries until {@code needed} bytes are released, or none is left. */
    @Override
    public void reclaim(long needed) {
        List<Entry<V>> evicted = new ArrayList<>();
        synchronized (this) {
            evictUntil(Math.max(0, bytes - needed), evicted);
        }
        release(evicted);
        if (!evicted.isEmpty()) {
            lg.debug("{} cache: {} entries evicted for reads needing {} bytes", role, evicted.size(), needed);
        }
    }

    /** Empties the cache, releasing what it retains. */
    void clear() {
        List<Entry<V>> evicted = new ArrayList<>();
        synchronized (this) {
            evictUntil(0, evicted);
        }
        release(evicted);
    }

    /** Bytes held (and retained from the read budget). */
    synchronized long bytes() {
        return bytes;
    }

    synchronized int size() {
        return entries.size();
    }

    long maxBytes() {
        return maxBytes;
    }

    /** Reads answered without loading: cached, or by another caller's load. */
    long hits() {
        return hits.get();
    }

    /** Loads run. */
    long loads() {
        return loadsRun.get();
    }

    long evictions() {
        return evictions.get();
    }

    /** Loaded values not kept: changed while read, over a quarter of the cache, or the read budget full. */
    long notKept() {
        return notKept.get();
    }
}
