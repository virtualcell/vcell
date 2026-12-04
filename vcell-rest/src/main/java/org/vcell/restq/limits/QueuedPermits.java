package org.vcell.restq.limits;

import java.util.ArrayDeque;
import java.util.concurrent.CompletableFuture;

/**
 * A fixed number of permits with a short, bounded first-come-first-served queue in front of them
 * (docs/api-v2-anonymous-limits-design.md §3.2, §3.3, amended 2026-12-04): the anonymous capacity of a pod and the
 * anonymous share of the data area's storage workers. A request that finds every permit taken may wait for one in the
 * queue, if the queue has room; a released permit is handed straight to the first waiter, so a newcomer never takes a
 * permit ahead of a request that waits.
 *
 * <p>Nothing here blocks. A {@link Ticket} that waits completes its {@link Ticket#outcome()} when it is granted
 * ({@code true}) or {@linkplain Ticket#cancel() cancelled} ({@code false}); the caller decides how to wait for it (the
 * limiter asynchronously, off the event loop; a storage read on its own worker thread) and how long, and cancels it on
 * timeout or when its client has gone. A cancelled ticket never held the permit. The outcome is completed outside this
 * object's lock, on the thread that granted or cancelled it.
 */
public final class QueuedPermits {

    /** Where a ticket stands. */
    public enum State {
        /** Holds a permit: give it back with {@link #release()}. */
        GRANTED,
        /** In the queue. */
        WAITING,
        /** Every permit was taken and it could not wait (the queue was full, or it was not allowed to): holds nothing. */
        REFUSED,
        /** Left the queue without a permit (timeout, or its client went away): holds nothing. */
        CANCELLED
    }

    /** One request's claim on a permit. */
    public final class Ticket {
        private State state;   // guarded by QueuedPermits.this
        private final boolean queued;
        private final CompletableFuture<Boolean> outcome = new CompletableFuture<>();

        private Ticket(State state) {
            this.state = state;
            this.queued = state == State.WAITING;
            if (state == State.GRANTED) {
                outcome.complete(Boolean.TRUE);
            } else if (state == State.REFUSED) {
                outcome.complete(Boolean.FALSE);
            }
        }

        public State state() {
            synchronized (QueuedPermits.this) {
                return state;
            }
        }

        /**
         * Ends a wait: leaves the queue if it still waits, and says whether the ticket holds the permit, by its state
         * (review of #2450, item 3: a ticket cancelled already cannot be cancelled again, and holds nothing).
         *
         * @return true if it holds the permit (it was granted, at any time); false if it holds nothing
         */
        public boolean leaveOrHold() {
            synchronized (QueuedPermits.this) {
                if (state == State.WAITING) {
                    state = State.CANCELLED;
                    waiters.remove(this);
                } else {
                    return state == State.GRANTED;
                }
            }
            outcome.complete(Boolean.FALSE);
            return false;
        }

        /** Whether it had to wait in the queue when it was taken (whatever happened since). */
        public boolean queued() {
            return queued;
        }

        /**
         * Completes {@code true} once the ticket holds a permit, {@code false} if it never will. A copy each time: a
         * caller that cancels it (Mutiny cancels the stage it was given) cancels only its copy, never the ticket. A
         * grant is decided by the ticket's state under this object's lock, and the ticket's own future is completed
         * only from that state (review of #2450, item 2: cancelling the ticket's own future left it waiting in the
         * queue, a later release granted it into a completed future, and its slot leaked).
         */
        public CompletableFuture<Boolean> outcome() {
            return outcome.copy();
        }

        /**
         * Leaves the queue without the permit.
         *
         * @return true if it was waiting and has now left (it never held the permit); false if it had already been
         * granted (it holds the permit, and its holder must release it) or never waited
         */
        public boolean cancel() {
            synchronized (QueuedPermits.this) {
                if (state != State.WAITING) {
                    return false;
                }
                state = State.CANCELLED;
                waiters.remove(this);
            }
            outcome.complete(Boolean.FALSE);
            return true;
        }
    }

    private final int permits;
    private final int queueMax;
    private int inUse;                                       // guarded by this
    private final ArrayDeque<Ticket> waiters = new ArrayDeque<>();   // guarded by this

    /**
     * @param permits  at least 1
     * @param queueMax the most tickets that may wait at once (0: none ever waits)
     */
    public QueuedPermits(int permits, int queueMax) {
        if (permits < 1) {
            throw new IllegalArgumentException("permits must be at least 1: " + permits);
        }
        if (queueMax < 0) {
            throw new IllegalArgumentException("the queue cannot be negative: " + queueMax);
        }
        this.permits = permits;
        this.queueMax = queueMax;
    }

    /**
     * A permit now if one is free and nobody waits; else a place in the queue if {@code mayWait} and the queue has room;
     * else a refusal. Never blocks.
     */
    public Ticket acquire(boolean mayWait) {
        synchronized (this) {
            if (waiters.isEmpty() && inUse < permits) {
                inUse++;
                return new Ticket(State.GRANTED);
            }
            if (mayWait && waiters.size() < queueMax) {
                Ticket t = new Ticket(State.WAITING);
                waiters.addLast(t);
                return t;
            }
        }
        return new Ticket(State.REFUSED);
    }

    /** Gives back a granted permit: to the first waiter if there is one, else to the pool. */
    public void release() {
        Ticket next;
        synchronized (this) {
            next = waiters.pollFirst();
            if (next == null) {
                if (inUse <= 0) {
                    throw new IllegalStateException("a permit released more often than it was granted");
                }
                inUse--;
                return;
            }
            next.state = State.GRANTED;   // the permit passes from the releaser to the waiter: inUse is unchanged
        }
        next.outcome.complete(Boolean.TRUE);
    }

    public int permits() {
        return permits;
    }

    public int queueMax() {
        return queueMax;
    }

    /** Permits held now. */
    public synchronized int inUse() {
        return inUse;
    }

    /** Tickets waiting now. */
    public synchronized int waiting() {
        return waiters.size();
    }
}
