package org.vcell.restq.limits;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/**
 * The bucket arithmetic of the anonymous limiter on a fake clock (docs/api-v2-anonymous-limits-design.md §3.2, §3.5,
 * §6.1 row 1): refill, "both or neither", a negative balance after a debit, and the rounding of {@code Retry-After}.
 */
@Tag("Fast")
public class TokenBucketsTest {

    private static final long S = TimeUnit.SECONDS.toNanos(1);

    /** The design's defaults: burst 120 at 3/s, hourly 3,000. */
    private static TokenBuckets defaults(long now) {
        return new TokenBuckets(120, 3, 3000, now);
    }

    @Test
    public void aFullBurstIsAdmittedAndTheNextRequestWaitsForOneToken() {
        TokenBuckets b = defaults(0);
        for (int i = 0; i < 120; i++) {
            assertNull(b.take(1, 0), "request " + i);
        }
        TokenBuckets.Refused refused = b.take(1, 0);
        assertNotNull(refused);
        assertEquals(TokenBuckets.Refusal.RATE, refused.reason());
        // one token at 3/s is a third of a second: rounded up to 1 s, never 0
        assertEquals(1, refused.retryAfterSeconds());
    }

    @Test
    public void tokensRefillAtTheRateAndNeverAboveTheCapacity() {
        TokenBuckets b = defaults(0);
        for (int i = 0; i < 120; i++) {
            b.take(1, 0);
        }
        assertEquals(3.0, b.burst(S), 1e-9);
        assertEquals(120.0, b.burst(1000 * S), 1e-9, "capped at the capacity");
        // the hourly bucket refills at 3,000 an hour: 120 taken, back in 144 s
        TokenBuckets h = defaults(0);
        h.take(100, 0);
        assertEquals(2900 + 3000.0 / 3600, h.hourly(S), 1e-6);
    }

    @Test
    public void aRequestTakesFromBothBucketsOrFromNeither() {
        // the hourly bucket binds: 5 tokens in it, 120 in the burst bucket
        TokenBuckets b = new TokenBuckets(120, 3, 5, 0);
        assertNull(b.take(5, 0));
        assertEquals(115.0, b.burst(0), 1e-9);
        assertEquals(0.0, b.hourly(0), 1e-9);
        TokenBuckets.Refused refused = b.take(1, 0);
        assertNotNull(refused);
        assertEquals(TokenBuckets.Refusal.HOURLY, refused.reason());
        // the refused request took nothing from the burst bucket
        assertEquals(115.0, b.burst(0), 1e-9);
        // and the burst bucket binds the other way round, leaving the hourly one untouched
        TokenBuckets c = new TokenBuckets(2, 3, 3000, 0);
        c.take(2, 0);
        double hourlyBefore = c.hourly(0);
        assertNotNull(c.take(1, 0));
        assertEquals(hourlyBefore, c.hourly(0), 1e-9);
    }

    @Test
    public void theHourlyRefusalWaitsForTheHourlyRefill() {
        // a burst bucket so large that only the hourly one can bind
        TokenBuckets b = new TokenBuckets(10_000, 1000, 3000, 0);
        assertNull(b.take(3000, 0));
        TokenBuckets.Refused refused = b.take(1, 0);
        assertEquals(TokenBuckets.Refusal.HOURLY, refused.reason());
        // 1 token at 3,000/h = 1.2 s
        assertEquals(2, refused.retryAfterSeconds());
    }

    @Test
    public void aDebitAfterAdmissionMayGoNegativeAndTheNextRequestWaits() {
        TokenBuckets b = defaults(0);
        assertNull(b.take(1, 0));
        // a 10^7-value field: 80 MB at 8 MB a token, 10 more tokens (design §3.2)
        b.debit(130, 0);
        assertEquals(-11.0, b.burst(0), 1e-9);
        TokenBuckets.Refused refused = b.take(1, 0);
        assertNotNull(refused);
        // 12 tokens to refill at 3/s: 4 s
        assertEquals(4, refused.retryAfterSeconds());
        assertNotNull(b.take(1, 3 * S), "still short after 3 s");
        assertNull(b.take(1, 4 * S), "admitted once refilled");
    }

    @Test
    public void retryAfterIsTheWaitRoundedUpAndAtLeastOne() {
        assertEquals(1, TokenBuckets.retryAfter(0));
        assertEquals(1, TokenBuckets.retryAfter(0.01));
        assertEquals(1, TokenBuckets.retryAfter(1.0));
        assertEquals(2, TokenBuckets.retryAfter(1.0001));
        assertEquals(3, TokenBuckets.retryAfter(2.5));
        assertEquals(Integer.MAX_VALUE, TokenBuckets.retryAfter(1e12));
    }

    @Test
    public void aWeightedRequestWaitsForAllItsTokens() {
        TokenBuckets b = defaults(0);
        b.take(115, 0);
        // 10 tokens wanted, 5 there: 5 more at 3/s = 1.67 s, rounded up to 2
        TokenBuckets.Refused refused = b.take(10, 0);
        assertEquals(2, refused.retryAfterSeconds());
        assertEquals(5.0, b.burst(0), 1e-9, "a refused weighted request takes nothing");
    }

    @Test
    public void aFreeRequestIsNeverRefusedAndTakesNothingEvenBelowZero() {
        // the announcement's weight is 0 (D20-5 as amended 2026-12-04): admitted with both buckets spent, even below zero
        TokenBuckets b = new TokenBuckets(10, 3, 15, 0);
        for (int i = 0; i < 10; i++) {
            assertNull(b.take(1, 0));
        }
        b.debit(100, 0);
        assertEquals(-100.0, b.burst(0), 1e-9);
        assertEquals(-95.0, b.hourly(0), 1e-9);
        for (int i = 0; i < 1000; i++) {
            assertNull(b.check(0, 0));
            assertNull(b.take(0, 0));
        }
        assertEquals(-100.0, b.burst(0), 1e-9, "nothing taken");
        assertEquals(-95.0, b.hourly(0), 1e-9);
        // the control: a 1-token request is refused, and its Retry-After is finite
        TokenBuckets.Refused refused = b.take(1, 0);
        assertNotNull(refused);
        assertEquals(TokenBuckets.Refusal.HOURLY, refused.reason());
        assertTrue(Math.abs(refused.retryAfterSeconds() - 96 * 240) <= 1, "96 tokens at 15/h, 240 s each: " + refused.retryAfterSeconds());
    }

    @Test
    public void aRequestCostingMoreThanTheCapacityIsAdmittedOnceTheBucketIsFull() {
        TokenBuckets b = new TokenBuckets(5, 1, 3000, 0);
        assertNull(b.take(10, 0));
        assertEquals(-5.0, b.burst(0), 1e-9);
    }
}
