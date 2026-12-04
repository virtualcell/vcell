package org.vcell.restq.limits;

import java.util.concurrent.TimeUnit;

/**
 * The two token buckets of one anonymous client address (docs/api-v2-anonymous-limits-design.md §3.2, D20-4): a
 * <em>burst</em> bucket (capacity {@code burst}, refilled at {@code rate} tokens a second) and an <em>hourly</em> bucket
 * (capacity {@code hourly}, refilled continuously at {@code hourly} tokens an hour). A request takes its tokens from both
 * buckets, or from neither. A debit after admission (a large data read, §3.2) may take a balance below zero; the next
 * request then waits until it has refilled.
 *
 * <p>Time is the caller's {@code nanoTime}-style clock, passed to every call, so tests drive it. Not thread-safe: the
 * limiter holds the client's lock around every call.
 */
final class TokenBuckets {

    /** Which bucket refused a request. */
    enum Refusal { RATE, HOURLY }

    /** A refused take: the bucket that binds and the whole seconds until enough tokens have refilled (at least 1). */
    record Refused(Refusal reason, int retryAfterSeconds) { }

    private static final double NANOS_PER_SECOND = TimeUnit.SECONDS.toNanos(1);
    /** Below this many tokens a shortfall is rounding, not a wait (so 1 token at 3/s waits 1 s, not 2). */
    private static final double EPSILON = 1e-9;

    private final double burstCapacity;
    private final double burstPerNano;
    private final double hourlyCapacity;
    private final double hourlyPerNano;
    private double burst;
    private double hourly;
    private long lastNanos;

    TokenBuckets(double burstCapacity, double ratePerSecond, double hourlyCapacity, long nowNanos) {
        this.burstCapacity = burstCapacity;
        this.burstPerNano = ratePerSecond / NANOS_PER_SECOND;
        this.hourlyCapacity = hourlyCapacity;
        this.hourlyPerNano = hourlyCapacity / (3600 * NANOS_PER_SECOND);
        this.burst = burstCapacity;
        this.hourly = hourlyCapacity;
        this.lastNanos = nowNanos;
    }

    TokenBuckets(AnonymousLimitSettings.Numbers n, long nowNanos) {
        this(n.burst(), n.ratePerSecond(), n.hourly(), nowNanos);
    }

    /**
     * Takes {@code tokens} from both buckets if both hold them; otherwise takes nothing and says which bucket binds and
     * for how long. A request costing more than a bucket's capacity is admitted once that bucket is full (it could never
     * be otherwise), and takes the bucket below zero.
     *
     * @return null if taken
     */
    Refused take(double tokens, long nowNanos) {
        Refused refused = check(tokens, nowNanos);
        if (refused == null) {
            burst -= tokens;
            hourly -= tokens;
        }
        return refused;
    }

    /**
     * What {@link #take} would answer now, taking nothing. A request of no tokens (a free route, {@link RouteWeights}) is
     * never refused, even with a balance below zero after a debit.
     */
    Refused check(double tokens, long nowNanos) {
        refill(nowNanos);
        if (tokens <= 0) {
            return null;
        }
        double needBurst = Math.min(tokens, burstCapacity);
        double needHourly = Math.min(tokens, hourlyCapacity);
        double burstWait = waitSeconds(needBurst - burst, burstPerNano);
        double hourlyWait = waitSeconds(needHourly - hourly, hourlyPerNano);
        if (burstWait == 0 && hourlyWait == 0) {
            return null;
        }
        Refusal reason = hourlyWait > burstWait ? Refusal.HOURLY : Refusal.RATE;
        return new Refused(reason, retryAfter(Math.max(burstWait, hourlyWait)));
    }

    /** Takes {@code tokens} from both buckets after admission, even below zero (a request is never refused half-way). */
    void debit(double tokens, long nowNanos) {
        refill(nowNanos);
        burst -= tokens;
        hourly -= tokens;
    }

    /**
     * Gives back {@code tokens} a request took and was then refused after all (it waited for the pod's capacity and
     * timed out, or its client left): a refused request takes no tokens. Never above either bucket's capacity.
     */
    void credit(double tokens, long nowNanos) {
        refill(nowNanos);
        burst = Math.min(burstCapacity, burst + tokens);
        hourly = Math.min(hourlyCapacity, hourly + tokens);
    }

    double burst(long nowNanos) {
        refill(nowNanos);
        return burst;
    }

    double hourly(long nowNanos) {
        refill(nowNanos);
        return hourly;
    }

    private void refill(long nowNanos) {
        long elapsed = nowNanos - lastNanos;
        if (elapsed > 0) {
            burst = Math.min(burstCapacity, burst + elapsed * burstPerNano);
            hourly = Math.min(hourlyCapacity, hourly + elapsed * hourlyPerNano);
            lastNanos = nowNanos;
        }
    }

    /** Seconds until {@code shortfall} tokens have refilled; 0 if there is none. */
    private static double waitSeconds(double shortfall, double perNano) {
        return shortfall <= EPSILON ? 0 : shortfall / (perNano * NANOS_PER_SECOND);
    }

    /** {@code Retry-After}: the wait rounded up to whole seconds, at least 1 (design §3.5). */
    static int retryAfter(double seconds) {
        double s = Math.ceil(seconds - EPSILON);
        return s < 1 ? 1 : (s > Integer.MAX_VALUE ? Integer.MAX_VALUE : (int) s);
    }
}
