package org.vcell.restq.v2.data;

/**
 * One request's hold on the anonymous share's permits (docs/api-v2-anonymous-limits-design.md §4.1.2 item 2; review of
 * #2450, item 1; the secondary share since the D-20 trial on 8.3.7.13). A request may read storage several times (a
 * conditional {@code info} reads the results version, then the metadata; a field read the version, the metadata, then
 * the field). Without a lease each read would take, and might wait for, permits of its own, so one request could wait
 * for the share several times, and queue again behind requests that arrived after it. With one:
 * <ul>
 *   <li>the request's first read takes the anonymous worker permit, its later reads reuse it;</li>
 *   <li>a request whose dataset is on secondary storage also takes an anonymous <b>secondary</b> permit, once, and its
 *       later reads reuse that too;</li>
 *   <li>its waits for either share draw on <b>one budget</b> of {@code anonymous-queue-wait}, started by its first
 *       wait ({@link #remainingWait}), so a request waits for data at most that long in all, primary or secondary;</li>
 *   <li>both permits are given back once the request's work is done (its response filter, or its end, whichever comes
 *       first) <b>and</b> no read of it is still on a storage worker (a stalled read keeps holding them, as before).</li>
 * </ul>
 * So the shares still bound the anonymous requests reading storage at once to {@code anonymous-workers}, and those on
 * secondary storage to the anonymous secondary permits.
 *
 * <p>A lease is also made for a read that is not tied to a request ({@link DataStorageWorkers#call(DataShare, String,
 * java.util.concurrent.Callable)}: one per call), so every anonymous read follows the same rules.
 *
 * <p>Thread-safe: the request's thread, a storage worker and the event loop all call it.
 */
public final class AnonymousLease {

    private DataStorageWorkers holder;            // guarded by this: the pool whose worker permit is held; null when none
    private DataStorageWorkers secondaryHolder;   // guarded by this: the pool whose secondary permit is held
    private int reads;                            // guarded by this: reads of this request on a storage worker now
    private boolean ended;                        // guarded by this
    private long waitDeadline;                    // guarded by this: System.nanoTime() the waits must end by; 0 unset

    /** Reuses the permit held on {@code workers} for one more read, if there is one. */
    synchronized boolean reuse(DataStorageWorkers workers) {
        if (holder == workers) {
            reads++;
            return true;
        }
        return false;
    }

    /**
     * Takes over a permit just acquired on {@code workers} for one read. False if the lease holds a permit of another
     * pool (a test that swapped pools).
     */
    synchronized boolean adopt(DataStorageWorkers workers) {
        if (holder != null) {
            return false;
        }
        holder = workers;
        reads = 1;
        return true;
    }

    /** Whether it holds an anonymous secondary permit of {@code workers}. */
    synchronized boolean holdsSecondary(DataStorageWorkers workers) {
        return secondaryHolder == workers;
    }

    /**
     * Takes over an anonymous secondary permit just acquired on {@code workers}; it is given back with the worker
     * permit. False if it holds one already (of this pool or another): the caller then gives the new one back.
     */
    synchronized boolean adoptSecondary(DataStorageWorkers workers) {
        if (secondaryHolder != null) {
            return false;
        }
        secondaryHolder = workers;
        return true;
    }

    /**
     * The nanoseconds this request may still wait for a share: {@code wait} from its first wait, less the time since
     * (one budget for every wait of the request).
     */
    synchronized long remainingWait(java.time.Duration wait) {
        long now = System.nanoTime();
        if (waitDeadline == 0) {
            waitDeadline = now + wait.toNanos();
            if (waitDeadline == 0) {
                waitDeadline = 1;
            }
        }
        return Math.max(0, waitDeadline - now);
    }

    /**
     * Gives back the worker-share permit held on {@code workers} before the request waits for a secondary permit (review
     * of #2454, item 2: never hold one share while waiting for another). Only when no read of the request is on a
     * worker; the data endpoints read one at a time, so there is none.
     *
     * @return true if it held one and gave it back
     */
    boolean releaseWorkerPermit(DataStorageWorkers workers) {
        synchronized (this) {
            if (holder != workers || reads > 0) {
                return false;
            }
            holder = null;
        }
        workers.releaseAnonymousPermit();
        return true;
    }

    /**
     * Gives back what the lease holds if the request has ended and no read of it is on a worker: a call that took a
     * permit after the request's end and then failed before its read ran must not leave it held (nothing else would
     * give it back).
     */
    void releaseIfEndedAndIdle() {
        DataStorageWorkers release;
        DataStorageWorkers releaseSecondary;
        synchronized (this) {
            if (!ended || reads > 0) {
                return;
            }
            release = holder;
            releaseSecondary = secondaryHolder;
            holder = null;
            secondaryHolder = null;
        }
        giveBack(release, releaseSecondary);
    }

    /** A read of this request has finished (or was refused before it ran). */
    void readDone() {
        DataStorageWorkers release;
        DataStorageWorkers releaseSecondary;
        synchronized (this) {
            reads--;
            if (reads > 0 || !ended) {
                return;
            }
            release = holder;
            releaseSecondary = secondaryHolder;
            holder = null;
            secondaryHolder = null;
        }
        giveBack(release, releaseSecondary);
    }

    /** The request's work is done: the permits go back once its last read has finished. Idempotent. */
    public void end() {
        DataStorageWorkers release;
        DataStorageWorkers releaseSecondary;
        synchronized (this) {
            if (ended) {
                return;
            }
            ended = true;
            if (reads > 0) {
                return;
            }
            release = holder;
            releaseSecondary = secondaryHolder;
            holder = null;
            secondaryHolder = null;
        }
        giveBack(release, releaseSecondary);
    }

    private static void giveBack(DataStorageWorkers release, DataStorageWorkers releaseSecondary) {
        if (releaseSecondary != null) {
            releaseSecondary.releaseAnonymousSecondaryPermit();
        }
        if (release != null) {
            release.releaseAnonymousPermit();
        }
    }

    /** Whether it holds a worker permit now; for tests. */
    public synchronized boolean holds() {
        return holder != null;
    }

    /** Whether it holds a secondary permit now; for tests. */
    public synchronized boolean holdsSecondary() {
        return secondaryHolder != null;
    }
}
