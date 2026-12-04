package org.vcell.restq.limits;

import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.LongSupplier;

import com.google.common.base.Ticker;
import com.google.common.cache.Cache;
import com.google.common.cache.CacheBuilder;

/**
 * The core of the anonymous limiter, per pod and in memory (docs/api-v2-anonymous-limits-design.md §3.2, D20-1, D20-4):
 * per client address, two {@link TokenBuckets} and a count of requests in progress; per pod, a count of anonymous
 * requests in progress. The addresses are a bounded map ({@code tracked-clients} entries, each forgotten 1 hour after
 * its last use); an address that is forgotten starts again with full buckets.
 *
 * <p>An admitted request holds one slot of its address's and one of the pod's concurrency until its {@link Admission}
 * is {@linkplain Admission#release() released}, once, when its response has ended. A refused request takes neither
 * tokens nor slots. In {@link LimitMode#OBSERVE} the caller admits a would-be refusal anyway, holding nothing, so the
 * state is what {@link LimitMode#ENFORCE} would have.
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
    static final int CONCURRENCY_RETRY_AFTER = 1;
    /** {@code Retry-After} of a refusal for the pod's anonymous capacity (design §3.5, D20-7). */
    static final int CAPACITY_RETRY_AFTER = 2;
    /** How long an address is remembered after its last request (design §3.2). */
    static final long FORGET_AFTER_NANOS = TimeUnit.HOURS.toNanos(1);

    /** The outcome of {@link #admit}: admitted (release it when the response ends), or refused. */
    static final class Admission {
        private final Reason refused;
        private final int retryAfterSeconds;
        private final Client client;
        private final AtomicInteger pod;
        private final AtomicBoolean released = new AtomicBoolean();

        private Admission(Reason refused, int retryAfterSeconds, Client client, AtomicInteger pod) {
            this.refused = refused;
            this.retryAfterSeconds = retryAfterSeconds;
            this.client = client;
            this.pod = pod;
        }

        boolean admitted() {
            return refused == null;
        }

        /** Why it was refused; null if admitted. */
        Reason refused() {
            return refused;
        }

        int retryAfterSeconds() {
            return retryAfterSeconds;
        }

        /** Gives back the address's and the pod's concurrency slots. Idempotent; nothing for a refusal. */
        void release() {
            if (refused == null && released.compareAndSet(false, true)) {
                synchronized (client) {
                    client.inProgress--;
                }
                pod.decrementAndGet();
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
    private final AtomicInteger inProgress = new AtomicInteger();

    AnonymousLimiter(AnonymousLimitSettings.Numbers numbers, LongSupplier clockNanos) {
        this.numbers = numbers;
        this.clockNanos = clockNanos;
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

    /**
     * Admits a request of {@code tokens} from the address {@code key}, or refuses it: first the address's concurrency and
     * buckets, then the pod's anonymous capacity, so an address over its own share never counts against the pod (not
     * even for a moment) and is always told {@code 429}, not {@code 503}. Only an admitted request takes tokens and slots.
     */
    Admission admit(String key, double tokens) {
        Client client = client(key);
        synchronized (client) {
            if (client.inProgress >= numbers.concurrentPerClient()) {
                return new Admission(Reason.CONCURRENCY, CONCURRENCY_RETRY_AFTER, null, inProgress);
            }
            long now = clockNanos.getAsLong();
            TokenBuckets.Refused refused = client.buckets.check(tokens, now);
            if (refused != null) {
                return new Admission(refused.reason() == TokenBuckets.Refusal.HOURLY ? Reason.HOURLY : Reason.RATE,
                        refused.retryAfterSeconds(), null, inProgress);
            }
            if (inProgress.incrementAndGet() > numbers.concurrent()) {
                inProgress.decrementAndGet();
                return new Admission(Reason.CAPACITY, CAPACITY_RETRY_AFTER, null, inProgress);
            }
            client.buckets.take(tokens, now);   // checked above, under the same lock: cannot be refused
            client.inProgress++;
        }
        return new Admission(null, 0, client, inProgress);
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

    /** Anonymous requests in progress on this pod. */
    int inProgress() {
        return inProgress.get();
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
