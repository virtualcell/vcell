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

import cbit.vcell.math.RowColumnResultSet;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.vcell.restq.v2.problems.ServiceUnavailableException;
import org.vcell.util.DataAccessException;

/**
 * The per-pod cache of parsed non-spatial tables (docs/api-v2-nonspatial-results-design.md §5.2, NS-7): the dev soak
 * found v2 re-parsing a 173 MB {@code .ida} on every read, 21× RPC's p50, because the shared {@code Cachetable} is
 * bypassed on purpose. This cache is v2's own; RPC and the {@code Cachetable} are untouched.
 *
 * <ul>
 *   <li><b>Key</b>: the table's version without its representation ({@link NonSpatialReader#tableCacheKey}): the data
 *       simulation, the job, the latest task id, the table, and the {@code stat}s (length, modification time) of the
 *       table's file, of {@code .functions} and of the data file. That is the {@code ETag}'s basis, so a dataset that
 *       changes, or a re-run, is a new key: a changed dataset is never answered from here. Old keys age out.</li>
 *   <li><b>Bound</b>: {@code vcell.api.data.table-cache-bytes} (0 turns the cache off), least recently used evicted
 *       first; an entry over a quarter of it is not kept. Entries are weighed as the read's reservation counts the parsed
 *       table ({@link NonSpatialReader#tableBytes}).</li>
 *   <li><b>Accounting</b> (D-20): every entry's bytes are {@linkplain ByteReservations#retain retained} from the same
 *       {@code inflight-bytes} budget the reads reserve from, so reads and the cache together never pass it; an entry the
 *       budget cannot take now is not kept. The cache gives way to reads: a reservation that cannot grow asks it to
 *       {@linkplain #reclaim evict} first ({@link ByteReservations.Reclaimer}).</li>
 *   <li><b>Single flight</b>: concurrent misses of one key wait for the one parse ({@link #getOrLoad}). A waiter whose
 *       loader failed with a {@code 503} (its own reservation or worker share, not the table) loads once itself.</li>
 * </ul>
 *
 * <p>A cached table is shared by every response that reads it and is never changed: the non-spatial mappers only read
 * it. Its one lazily built field, {@code RowColumnResultSet}'s column array, is built before the table is published.
 */
final class TableCache implements ByteReservations.Reclaimer {

    private static final Logger lg = LogManager.getLogger(TableCache.class);

    /** What {@link #getOrLoad} answered. */
    static final class Lookup {
        final RowColumnResultSet data;
        /** True when this caller parsed the table (a miss); false for a hit, or a wait on another caller's parse. */
        final boolean parsedHere;

        Lookup(RowColumnResultSet data, boolean parsedHere) {
            this.data = data;
            this.parsedHere = parsedHere;
        }
    }

    /** Parses the table on the calling storage worker. */
    @FunctionalInterface
    interface Loader {
        /** @return the table, or null when the dataset has no file for it (not cached) */
        RowColumnResultSet load() throws DataAccessException;
    }

    private static final class Entry {
        final RowColumnResultSet data;
        final long bytes;
        final ByteReservations budget;

        Entry(RowColumnResultSet data, long bytes, ByteReservations budget) {
            this.data = data;
            this.bytes = bytes;
            this.budget = budget;
        }
    }

    private final long maxBytes;
    private final ToLongFunction<RowColumnResultSet> weigher;
    /** Least recently used first. Guarded by {@code this}. */
    private final LinkedHashMap<String, Entry> entries = new LinkedHashMap<>(16, 0.75f, true);
    /** Bytes of {@link #entries}. Guarded by {@code this}. */
    private long bytes;
    private final ConcurrentHashMap<String, CompletableFuture<RowColumnResultSet>> loads = new ConcurrentHashMap<>();
    private final AtomicLong hits = new AtomicLong();
    private final AtomicLong parses = new AtomicLong();
    private final AtomicLong evictions = new AtomicLong();
    private final AtomicLong notKept = new AtomicLong();
    /** Callers waiting on another caller's parse now (tests). */
    private final AtomicLong waiting = new AtomicLong();

    /**
     * @param maxBytes {@code vcell.api.data.table-cache-bytes}; 0: nothing is kept (every read parses, single flight
     *                 still applies to concurrent reads of one table)
     * @param weigher  the bytes a parsed table holds
     */
    TableCache(long maxBytes, ToLongFunction<RowColumnResultSet> weigher) {
        if (maxBytes < 0) {
            throw new IllegalArgumentException("vcell.api.data.table-cache-bytes must be at least 0: " + maxBytes);
        }
        this.maxBytes = maxBytes;
        this.weigher = weigher;
    }

    /**
     * The table of {@code key}: from the cache, or from the parse another caller is running, or parsed here by
     * {@code loader} and then kept if it fits the cache and {@code budget} can retain it now.
     *
     * @throws DataAccessException the parse failed (for every caller waiting on it)
     */
    Lookup getOrLoad(String key, Loader loader, ByteReservations budget) throws DataAccessException {
        return getOrLoad(key, loader, budget, true);
    }

    private Lookup getOrLoad(String key, Loader loader, ByteReservations budget, boolean mayRetry)
            throws DataAccessException {
        RowColumnResultSet cached = lookup(key);
        if (cached != null) {
            hits.incrementAndGet();
            return new Lookup(cached, false);
        }
        CompletableFuture<RowColumnResultSet> mine = new CompletableFuture<>();
        CompletableFuture<RowColumnResultSet> theirs = loads.putIfAbsent(key, mine);
        if (theirs != null) {
            waiting.incrementAndGet();
            try {
                RowColumnResultSet data = await(theirs);
                hits.incrementAndGet();
                return new Lookup(data, false);
            } catch (ServiceUnavailableException e) {
                // the loader's own reservation or share was refused, not the table: try once as a loader
                if (mayRetry) {
                    return getOrLoad(key, loader, budget, false);
                }
                throw e;
            } finally {
                waiting.decrementAndGet();
            }
        }
        RowColumnResultSet data;
        boolean parsedHere;
        try {
            // a parse that finished between the lookup and putIfAbsent has kept its table
            data = lookup(key);
            parsedHere = data == null;
            if (parsedHere) {
                parses.incrementAndGet();
                data = loader.load();
                if (data != null) {
                    data.getColumnDescriptions();   // builds the lazily built column array before others read it
                    keep(key, data, budget);
                }
            } else {
                hits.incrementAndGet();
            }
        } catch (Throwable e) {
            // every failure, even a checked one thrown sneakily, settles the future: none is left in flight
            settle(key, mine, null, e);
            throw e;
        }
        settle(key, mine, data, null);
        return new Lookup(data, parsedHere);
    }

    /**
     * Ends this caller's parse: takes its future out of {@link #loads} first, then completes it. In that order a waiter
     * that wakes on a failure and tries again as a loader never finds the failed future still there (it would wait on
     * it, get the other caller's {@code 503} and, having no retry left, answer it as its own). A success has been
     * {@linkplain #keep kept} before this, so a caller that arrives between the two steps finds it by {@link #lookup}.
     */
    private void settle(String key, CompletableFuture<RowColumnResultSet> mine, RowColumnResultSet data, Throwable failure) {
        loads.remove(key, mine);
        if (failure == null) {
            mine.complete(data);
        } else {
            mine.completeExceptionally(failure);
        }
        Runnable hook = afterSettle;
        if (hook != null) {
            hook.run();
        }
    }

    /** Tests: run on the loader's thread once its parse is settled, before it returns. */
    volatile Runnable afterSettle;

    private static RowColumnResultSet await(CompletableFuture<RowColumnResultSet> load) throws DataAccessException {
        try {
            return load.get();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new DataAccessException("interrupted while waiting for the table's parse", e);
        } catch (ExecutionException e) {
            Throwable cause = e.getCause();
            if (cause instanceof DataAccessException dae) {
                throw dae;
            }
            if (cause instanceof RuntimeException re) {
                throw re;
            }
            if (cause instanceof Error err) {
                throw err;
            }
            throw new DataAccessException("the table's parse failed: " + cause, cause);
        }
    }

    /** The cached table of {@code key}, now most recently used; null if none. */
    private synchronized RowColumnResultSet lookup(String key) {
        Entry e = entries.get(key);
        return e == null ? null : e.data;
    }

    /** Keeps {@code data} if it fits: at most a quarter of the cache, and retained from {@code budget} now. */
    private void keep(String key, RowColumnResultSet data, ByteReservations budget) {
        long weight = weigher.applyAsLong(data);
        if (weight > maxBytes / 4) {
            notKept.incrementAndGet();
            return;
        }
        budget.setReclaimer(this);
        List<Entry> evicted = new ArrayList<>();
        boolean kept;
        synchronized (this) {
            Entry old = entries.remove(key);
            if (old != null) {
                bytes -= old.bytes;
                evicted.add(old);
            }
            evictUntil(maxBytes - weight, evicted);
            // the evicted entries' bytes go back before the retain (release touches only the budget's counters), so a
            // nearly full budget does not drop old entries and then refuse the new one for their bytes
            release(evicted);
            kept = budget.retain(weight);
            if (kept) {
                entries.put(key, new Entry(data, weight, budget));
                bytes += weight;
            }
        }
        if (!kept) {
            notKept.incrementAndGet();
            lg.debug("table cache: {} bytes not kept for {}, the read budget is full", weight, key);
        }
    }

    /** Removes least recently used entries until at most {@code target} bytes are held. Holds {@code this}. */
    private void evictUntil(long target, List<Entry> evicted) {
        Iterator<Map.Entry<String, Entry>> it = entries.entrySet().iterator();
        while (bytes > target && it.hasNext()) {
            Entry e = it.next().getValue();
            it.remove();
            bytes -= e.bytes;
            evicted.add(e);
        }
    }

    private void release(List<Entry> evicted) {
        for (Entry e : evicted) {
            e.budget.release(e.bytes);
            evictions.incrementAndGet();
        }
    }

    /** Reads need the budget: evicts least recently used entries until {@code needed} bytes are released, or none is left. */
    @Override
    public void reclaim(long needed) {
        List<Entry> evicted = new ArrayList<>();
        synchronized (this) {
            evictUntil(Math.max(0, bytes - needed), evicted);
        }
        release(evicted);
        if (!evicted.isEmpty()) {
            lg.debug("table cache: {} entries evicted for reads needing {} bytes", evicted.size(), needed);
        }
    }

    /** Empties the cache, releasing what it retains. */
    void clear() {
        List<Entry> evicted = new ArrayList<>();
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

    /** Reads answered without parsing: cached, or by another caller's parse. */
    long hits() {
        return hits.get();
    }

    /** Parses run. */
    long parses() {
        return parses.get();
    }

    /** Callers waiting on another caller's parse now. */
    long waiting() {
        return waiting.get();
    }

    long evictions() {
        return evictions.get();
    }

    /** Parsed tables not kept: over a quarter of the cache, or the read budget full. */
    long notKept() {
        return notKept.get();
    }
}
