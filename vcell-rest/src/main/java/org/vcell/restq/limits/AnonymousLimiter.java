package org.vcell.restq.limits;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.LongSupplier;

import com.google.common.base.Ticker;
import com.google.common.cache.Cache;
import com.google.common.cache.CacheBuilder;

/**
 * The core of the anonymous limiter, per pod and in memory (docs/api-v2-anonymous-limits-design.md §3.2, D20-1, D20-4):
 * per client address, two {@link TokenBuckets} and a count of requests in progress; per pod, the anonymous capacity
 * ({@link QueuedPermits}: a number of requests in progress, with a short queue in front of it). The addresses are a
 * bounded map ({@code tracked-clients} entries, each forgotten 1 hour after its last use); an address that is forgotten
 * starts again with full buckets.
 *
 * <p>An admitted request holds one slot of its address's and one of the pod's concurrency until its {@link Admission}
 * is {@linkplain Admission#release() released}, once, when its response has ended. A refused request takes neither
 * tokens nor slots. In {@link LimitMode#OBSERVE} the caller admits a would-be refusal anyway, holding nothing, so the
 * state is what {@link LimitMode#ENFORCE} would have.
 *
 * <p><b>Waiting for the pod's capacity</b> (amended 2026-12-04, design §4.1): a request within its address's share that
 * finds the pod's capacity full may {@linkplain Admission#waiting() wait} for a slot in a bounded queue
 * ({@code capacity-queue-max}) instead of being refused at once. While it waits it holds its address's slot and its
 * tokens, so one address cannot fill the queue beyond its own concurrency, and a slot that frees goes straight to the
 * first waiter. A wait that ends without a slot ({@link Admission#abandon()}: timeout, or the client left) gives the
 * address's slot and the tokens back, as for any refusal. How long to wait, and on which thread, is the caller's
 * ({@link AnonymousLimits}, {@link AnonymousLimitFilter}): nothing here blocks.
 *
 * <p>No CDI here: {@link AnonymousLimits} wires it, and tests drive it on a fake clock.
 */
final class AnonymousLimiter {

    /** Why a request was refused: its address's buckets or concurrency ({@code 429}), or the pod's capacity ({@code 503}). */
    enum Reason {
        RATE("rate"), HOURLY("hourly"), CONCURRENCY("concurrency"), CAPACITY("capacity");

        private final String value;

        Reason(String value) {
            this.value = value;
        }

        /** The {@code reason} problem member and metric label. */
        String value() {
            return value;
        }
    }

    /** {@code Retry-After} of a refusal for the address's concurrency (design §3.5). */
    static final int DEFAULT_CONCURRENCY_RETRY_AFTER = 1;
    /** {@code Retry-After} of a refusal for the pod's anonymous capacity (design §3.5, D20-7). */
    static final int DEFAULT_CAPACITY_RETRY_AFTER = 2;
    /** How long an address is remembered after its last request (design §3.2). */
    static final long FORGET_AFTER_NANOS = TimeUnit.HOURS.toNanos(1);
    /** The default of {@code capacity-queue-max}, for the constructor without one. */
    static final int DEFAULT_QUEUE_MAX = 50;

    /**
     * The outcome of {@link #admit}: admitted (release it when the response ends), waiting for the pod's capacity, or
     * refused.
     */
    final class Admission {
        private final Reason refused;
        private final int retryAfterSeconds;
        private final Client client;
        private final double tokens;
        private final QueuedPermits.Ticket ticket;
        private final AtomicBoolean released = new AtomicBoolean();
        private boolean releaseRequested;   // guarded by this
        private boolean holdsPodSlot;       // guarded by this

        private Admission(Reason refused, int retryAfterSeconds) {
            this.refused = refused;
            this.retryAfterSeconds = retryAfterSeconds;
            this.client = null;
            this.tokens = 0;
            this.ticket = null;
        }

        private Admission(Client client, double tokens, QueuedPermits.Ticket ticket) {
            this.refused = null;
            this.retryAfterSeconds = 0;
            this.client = client;
            this.tokens = tokens;
            this.ticket = ticket;
            if (!ticket.queued()) {
                holdsPodSlot = true;
            } else {
                ticket.outcome().thenAccept(granted -> {
                    if (granted) {
                        onGranted();
                    }
                });
            }
        }

        /** Admitted at once, holding its slots. */
        boolean admitted() {
            return refused == null && !ticket.queued();
        }

        /** Within its address's share, but waiting for the pod's capacity: see {@link #whenGranted()}. */
        boolean waiting() {
            return refused == null && ticket.queued();
        }

        /**
         * For a {@linkplain #waiting() waiting} admission: completes {@code true} once it holds the pod's slot,
         * {@code false} once it has been {@linkplain #abandon() abandoned}. Completed on the thread that granted or
         * abandoned it. Already {@code true} for an admitted one, {@code false} for a refused one.
         */
        CompletableFuture<Boolean> whenGranted() {
            return ticket == null ? CompletableFuture.completedFuture(Boolean.FALSE) : ticket.outcome();
        }

        /** Why it was refused; null if admitted or waiting. */
        Reason refused() {
            return refused;
        }

        int retryAfterSeconds() {
            return retryAfterSeconds;
        }

        /**
         * Ends a wait without the pod's slot (its time ran out, or its client left), giving back the address's slot and
         * the tokens: the request is then refused, and a refused request takes nothing.
         *
         * @return true if it was waiting and has now left; false if it had already been granted (it then holds its
         * slots, which {@link #release()} gives back) or never waited
         */
        boolean abandon() {
            if (ticket == null || !ticket.cancel()) {
                return false;
            }
            synchronized (client) {
                client.inProgress--;
                client.buckets.credit(tokens, clockNanos.getAsLong());
            }
            return true;
        }

        /**
         * Gives back the address's and the pod's concurrency slots. Idempotent; nothing for a refusal or an abandoned
         * wait. On a wait that has not been granted yet (mode {@code observe}, where the request was served while its
         * would-be wait goes on), the slots are given back as soon as it is granted.
         */
        void release() {
            if (refused != null) {
                return;
            }
            synchronized (this) {
                releaseRequested = true;
                if (!holdsPodSlot) {
                    return;
                }
            }
            giveBack();
        }

        private void onGranted() {
            synchronized (this) {
                holdsPodSlot = true;
                if (!releaseRequested) {
                    return;
                }
            }
            giveBack();
        }

        private void giveBack() {
            if (released.compareAndSet(false, true)) {
                synchronized (client) {
                    client.inProgress--;
                }
                pod.release();
            }
        }
    }

    /** One address's state; every access holds its lock. */
    private static final class Client {
        final TokenBuckets buckets;
        int inProgress;

        Client(TokenBuckets buckets) {
            this.buckets = buckets;
        }
    }

    private final AnonymousLimitSettings.Numbers numbers;
    private final LongSupplier clockNanos;
    private final Cache<String, Client> clients;
    private final QueuedPermits pod;
    private final int concurrencyRetryAfter;
    private final int capacityRetryAfter;

    AnonymousLimiter(AnonymousLimitSettings.Numbers numbers, LongSupplier clockNanos) {
        this(numbers, DEFAULT_QUEUE_MAX, clockNanos);
    }

    /** @param queueMax {@code capacity-queue-max}: the most requests that wait for the pod's capacity at once */
    AnonymousLimiter(AnonymousLimitSettings.Numbers numbers, int queueMax, LongSupplier clockNanos) {
        this(numbers, queueMax, DEFAULT_CONCURRENCY_RETRY_AFTER, DEFAULT_CAPACITY_RETRY_AFTER, clockNanos);
    }

    /**
     * @param concurrencyRetryAfter {@code concurrency-retry-after}: the {@code Retry-After} of a per-address concurrency
     *                              refusal
     * @param capacityRetryAfter    {@code capacity-retry-after}: the {@code Retry-After} of a capacity refusal
     */
    AnonymousLimiter(AnonymousLimitSettings.Numbers numbers, int queueMax, int concurrencyRetryAfter, int capacityRetryAfter,
                     LongSupplier clockNanos) {
        this.concurrencyRetryAfter = concurrencyRetryAfter;
        this.capacityRetryAfter = capacityRetryAfter;
        this.numbers = numbers;
        this.clockNanos = clockNanos;
        this.pod = new QueuedPermits(numbers.concurrent(), queueMax);
        this.clients = CacheBuilder.newBuilder()
                .maximumSize(numbers.trackedClients())
                .expireAfterAccess(FORGET_AFTER_NANOS, TimeUnit.NANOSECONDS)
                .ticker(new Ticker() {
                    @Override
                    public long read() {
                        return clockNanos.getAsLong();
                    }
                })
                .build();
    }

    /** {@link #admit(String, double, boolean)} without waiting: the pod's capacity full is refused at once. */
    Admission admit(String key, double tokens) {
        return admit(key, tokens, false);
    }

    /**
     * Admits a request of {@code tokens} from the address {@code key}, or refuses it: first the address's concurrency and
     * buckets, then the pod's anonymous capacity, so an address over its own share never counts against the pod (not
     * even for a moment) and is always told {@code 429}, not {@code 503}. Only an admitted or waiting request takes
     * tokens and slots.
     *
     * @param mayWait whether a request within its address's share may wait for the pod's capacity (if the queue has
     *                room) instead of being refused at once
     */
    Admission admit(String key, double tokens, boolean mayWait) {
        Client client = client(key);
        synchronized (client) {
            if (client.inProgress >= numbers.concurrentPerClient()) {
                return new Admission(Reason.CONCURRENCY, concurrencyRetryAfter);
            }
            long now = clockNanos.getAsLong();
            TokenBuckets.Refused refused = client.buckets.check(tokens, now);
            if (refused != null) {
                return new Admission(refused.reason() == TokenBuckets.Refusal.HOURLY ? Reason.HOURLY : Reason.RATE,
                        refused.retryAfterSeconds());
            }
            QueuedPermits.Ticket ticket = pod.acquire(mayWait);
            if (ticket.state() == QueuedPermits.State.REFUSED) {
                return new Admission(Reason.CAPACITY, capacityRetryAfter);
            }
            client.buckets.take(tokens, now);   // checked above, under the same lock: cannot be refused
            client.inProgress++;
            return new Admission(client, tokens, ticket);
        }
    }

    /**
     * Charges the address {@code key} {@code tokens} more after its request was admitted (the size of a data read,
     * design §3.2), even below zero. Does nothing for an address no longer tracked.
     */
    void debit(String key, double tokens) {
        Client client = clients.getIfPresent(key);
        if (client != null && tokens > 0) {
            synchronized (client) {
                client.buckets.debit(tokens, clockNanos.getAsLong());
            }
        }
    }

    /** Anonymous requests in progress on this pod (holding the pod's slot). */
    int inProgress() {
        return pod.inUse();
    }

    /** Anonymous requests waiting for the pod's capacity now. */
    int waiting() {
        return pod.waiting();
    }

    /** Addresses tracked now (approximate: forgotten ones may still be counted until the map is next cleaned). */
    long trackedClients() {
        return clients.size();
    }

    /** The address's burst balance now; for tests. NaN if it is not tracked. */
    double burstBalance(String key) {
        Client client = clients.getIfPresent(key);
        if (client == null) {
            return Double.NaN;
        }
        synchronized (client) {
            return client.buckets.burst(clockNanos.getAsLong());
        }
    }

    private Client client(String key) {
        try {
            return clients.get(key, () -> new Client(new TokenBuckets(numbers, clockNanos.getAsLong())));
        } catch (ExecutionException e) {
            throw new IllegalStateException(e.getCause());   // the loader does not throw
        }
    }
}
