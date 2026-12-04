package org.vcell.restq.v2.data;

/**
 * One request's hold on a permit of the anonymous worker share (docs/api-v2-anonymous-limits-design.md §4.1.2 item 2;
 * review of #2450, item 1). A request may read storage several times (a conditional {@code info} reads the results
 * version, then the metadata; a field read the version, the metadata, then the field). Without a lease each read would
 * take, and might wait for, a permit of its own, so one request could wait for the share twice or more, and queue again
 * behind requests that arrived after it. With one, the request's first read takes the permit (waiting at most once),
 * its later reads reuse it, and the permit is given back once the request's work is done (its response filter, or its
 * end, whichever comes first) <b>and</b> no read of it is still on a storage worker (a stalled read keeps holding it, as
 * before). So the share still bounds the anonymous requests reading storage at once to {@code anonymous-workers}.
 *
 * <p>Thread-safe: the request's thread, a storage worker and the event loop all call it.
 */
public final class AnonymousLease {

    private DataStorageWorkers holder;   // guarded by this: the pool whose permit is held; null when none
    private int reads;                   // guarded by this: reads of this request on a storage worker now
    private boolean ended;               // guarded by this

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
     * pool (a test that swapped pools): the read then gives its permit back itself.
     */
    synchronized boolean adopt(DataStorageWorkers workers) {
        if (holder != null) {
            return false;
        }
        holder = workers;
        reads = 1;
        return true;
    }

    /** A read of this request has finished (or was refused before it ran). */
    void readDone() {
        DataStorageWorkers release;
        synchronized (this) {
            reads--;
            if (reads > 0 || !ended || holder == null) {
                return;
            }
            release = holder;
            holder = null;
        }
        release.releaseAnonymousPermit();
    }

    /** The request's work is done: the permit goes back once its last read has finished. Idempotent. */
    public void end() {
        DataStorageWorkers release;
        synchronized (this) {
            if (ended) {
                return;
            }
            ended = true;
            if (reads > 0 || holder == null) {
                return;
            }
            release = holder;
            holder = null;
        }
        release.releaseAnonymousPermit();
    }

    /** Whether it holds a permit now; for tests. */
    public synchronized boolean holds() {
        return holder != null;
    }
}
