package org.vcell.restq.limits;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/**
 * The limiter's core on a fake clock (docs/api-v2-anonymous-limits-design.md §3.2): addresses are limited separately,
 * per-address and per-pod concurrency, release, the bounded map of addresses, and the size debit.
 */
@Tag("Fast")
public class AnonymousLimiterTest {

    private final AtomicLong now = new AtomicLong(1_000_000_000L);

    private AnonymousLimiter limiter(double burst, int perClient, int pod, int tracked) {
        return new AnonymousLimiter(new AnonymousLimitSettings.Numbers(burst, 3, 3000, perClient, pod, tracked, 8 << 20), now::get);
    }

    private static AnonymousLimiter.Admission admitted(AnonymousLimiter l, String key) {
        AnonymousLimiter.Admission a = l.admit(key, 1);
        assertTrue(a.admitted(), "expected admission of " + key + ", got " + a.refused());
        return a;
    }

    @Test
    public void addressesAreLimitedSeparately() {
        AnonymousLimiter l = limiter(3, 100, 100, 100);
        for (int i = 0; i < 3; i++) {
            admitted(l, "192.0.2.1").release();
        }
        assertEquals(AnonymousLimiter.Reason.RATE, l.admit("192.0.2.1", 1).refused());
        // the control: another address still has its whole burst
        for (int i = 0; i < 3; i++) {
            admitted(l, "192.0.2.2").release();
        }
    }

    @Test
    public void perAddressConcurrencyIsRefusedAndReleasedSlotsComeBack() {
        AnonymousLimiter l = limiter(100, 2, 100, 100);
        AnonymousLimiter.Admission a = admitted(l, "a");
        AnonymousLimiter.Admission b = admitted(l, "a");
        AnonymousLimiter.Admission refused = l.admit("a", 1);
        assertEquals(AnonymousLimiter.Reason.CONCURRENCY, refused.refused());
        assertEquals(AnonymousLimiter.CONCURRENCY_RETRY_AFTER, refused.retryAfterSeconds());
        admitted(l, "b");   // another address is not affected
        a.release();
        a.release();        // idempotent: gives back one slot, not two
        admitted(l, "a");
        assertEquals(AnonymousLimiter.Reason.CONCURRENCY, l.admit("a", 1).refused());
        b.release();
    }

    @Test
    public void thePodsAnonymousCapacityIsRefusedWithRetryAfterTwo() {
        AnonymousLimiter l = limiter(100, 100, 3, 100);
        List<AnonymousLimiter.Admission> held = new ArrayList<>();
        for (int i = 0; i < 3; i++) {
            held.add(admitted(l, "10.0.0." + i));
        }
        assertEquals(3, l.inProgress());
        AnonymousLimiter.Admission refused = l.admit("10.0.0.99", 1);
        assertEquals(AnonymousLimiter.Reason.CAPACITY, refused.refused());
        assertEquals(2, refused.retryAfterSeconds());
        assertEquals(3, l.inProgress(), "a refusal holds no slot");
        held.forEach(AnonymousLimiter.Admission::release);
        assertEquals(0, l.inProgress());
        admitted(l, "10.0.0.99").release();
    }

    @Test
    public void aRefusalTakesNoTokens() {
        AnonymousLimiter l = limiter(2, 1, 100, 100);
        AnonymousLimiter.Admission a = admitted(l, "a");
        // refused for concurrency: the bucket keeps its last token
        assertEquals(AnonymousLimiter.Reason.CONCURRENCY, l.admit("a", 1).refused());
        assertEquals(1.0, l.burstBalance("a"), 1e-9);
        a.release();
        admitted(l, "a").release();
    }

    @Test
    public void theMapOfAddressesIsBoundedAndForgetsAfterAnHour() {
        AnonymousLimiter l = limiter(1, 100, 100, 2);
        admitted(l, "a").release();
        assertEquals(AnonymousLimiter.Reason.RATE, l.admit("a", 1).refused());
        now.addAndGet(TimeUnit.MINUTES.toNanos(61));
        // forgotten an hour after its last use; it then starts again with a full bucket
        assertTrue(Double.isNaN(l.burstBalance("a")), "a is forgotten");
        admitted(l, "a").release();
        // more addresses than tracked-clients: the oldest is evicted and starts again full
        AnonymousLimiter m = limiter(1, 100, 100, 2);
        admitted(m, "x").release();
        assertEquals(AnonymousLimiter.Reason.RATE, m.admit("x", 1).refused());
        admitted(m, "y").release();
        admitted(m, "z").release();
        admitted(m, "w").release();
        assertTrue(m.trackedClients() <= 2, "tracked " + m.trackedClients());
        assertTrue(Double.isNaN(m.burstBalance("x")), "x was evicted");
        admitted(m, "x").release();
    }

    @Test
    public void aDebitChargesTheAddressBelowZero() {
        AnonymousLimiter l = limiter(10, 100, 100, 100);
        admitted(l, "a").release();
        l.debit("a", 20);
        assertEquals(-11.0, l.burstBalance("a"), 1e-9);
        AnonymousLimiter.Admission refused = l.admit("a", 1);
        assertEquals(AnonymousLimiter.Reason.RATE, refused.refused());
        assertEquals(4, refused.retryAfterSeconds());
        l.debit("unknown", 5);   // nothing tracked: nothing to charge
        assertFalse(l.admit("b", 1).refused() != null);
    }

    @Test
    public void aFreeRequestIsNeverRefusedForRateOrHourlyButStillForConcurrency() {
        // the announcement costs 0 tokens (D20-5 as amended 2026-12-04)
        AnonymousLimiter l = limiter(2, 2, 3, 100);
        admitted(l, "a").release();
        admitted(l, "a").release();
        l.debit("a", 5000);   // the hourly bucket too
        // the control: a 1-token request is refused
        assertEquals(AnonymousLimiter.Reason.HOURLY, l.admit("a", 1).refused());
        AnonymousLimiter.Admission first = l.admit("a", 0);
        AnonymousLimiter.Admission second = l.admit("a", 0);
        assertTrue(first.admitted());
        assertTrue(second.admitted());
        assertEquals(-5000.0, l.burstBalance("a"), 1e-6, "nothing taken");
        // it holds the address's slots: a third, free or not, is refused for concurrency
        assertEquals(AnonymousLimiter.Reason.CONCURRENCY, l.admit("a", 0).refused());
        assertEquals(2, l.inProgress(), "and the pod's");
        admitted(l, "b");   // the pod's third slot
        assertEquals(AnonymousLimiter.Reason.CAPACITY, l.admit("c", 0).refused());
        first.release();
        second.release();
        assertTrue(l.admit("a", 0).admitted());
    }

    @Test
    public void anAddressOverItsShareGets429EvenWhenThePodIsFull() {
        // the address is checked before the pod, so a flooding address never counts against the pod's capacity
        // (review of #2436, item 4)
        AnonymousLimiter l = limiter(1, 1, 2, 100);
        admitted(l, "flood").release();                          // its burst is spent
        AnonymousLimiter.Admission held = admitted(l, "busy");   // at its own concurrency
        AnonymousLimiter.Admission other = admitted(l, "other"); // the pod is now full
        assertEquals(AnonymousLimiter.Reason.RATE, l.admit("flood", 1).refused());
        assertEquals(AnonymousLimiter.Reason.CONCURRENCY, l.admit("busy", 1).refused());
        // the control: an address within its share is refused for the pod's capacity, and takes no tokens
        assertEquals(AnonymousLimiter.Reason.CAPACITY, l.admit("fresh", 1).refused());
        assertEquals(1.0, l.burstBalance("fresh"), 1e-9);
        held.release();
        other.release();
        admitted(l, "fresh").release();
    }
}
