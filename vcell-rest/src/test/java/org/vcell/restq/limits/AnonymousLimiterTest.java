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
        assertEquals(AnonymousLimiter.DEFAULT_CONCURRENCY_RETRY_AFTER, refused.retryAfterSeconds());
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

    // ------------------------------------------------------------------ waiting for the pod's capacity (2026-12-04)

    private AnonymousLimiter queued(int perClient, int pod, int queueMax) {
        return new AnonymousLimiter(new AnonymousLimitSettings.Numbers(100, 3, 3000, perClient, pod, 100, 8 << 20), queueMax, now::get);
    }

    @Test
    public void aRequestWithinItsShareWaitsForTheFreedSlotAndGetsIt() {
        AnonymousLimiter l = queued(16, 2, 5);
        AnonymousLimiter.Admission a = l.admit("a", 1, true);
        AnonymousLimiter.Admission b = l.admit("b", 1, true);
        AnonymousLimiter.Admission c = l.admit("c", 1, true);
        assertTrue(a.admitted() && b.admitted());
        assertTrue(c.waiting(), "the pod is full: c waits");
        assertFalse(c.whenGranted().isDone());
        assertEquals(1, l.waiting());
        assertEquals(99.0, l.burstBalance("c"), 1e-9, "a waiting request holds its tokens");
        a.release();
        assertTrue(c.whenGranted().getNow(false), "the freed slot went to c");
        assertEquals(2, l.inProgress(), "handed over, not freed and taken again");
        assertEquals(0, l.waiting());
        b.release();
        c.release();
        assertEquals(0, l.inProgress());
    }

    @Test
    public void theControlWithoutWaitingTheSameRequestIsRefusedAtOnce() {
        AnonymousLimiter l = queued(16, 2, 5);
        AnonymousLimiter.Admission a = l.admit("a", 1, true);
        AnonymousLimiter.Admission b = l.admit("b", 1, true);
        assertEquals(AnonymousLimiter.Reason.CAPACITY, l.admit("c", 1, false).refused());
        assertEquals(0, l.waiting());
        a.release();
        b.release();
    }

    @Test
    public void aFullQueueRefusesAtOnceAndTakesNothing() {
        AnonymousLimiter l = queued(16, 1, 2);
        AnonymousLimiter.Admission a = l.admit("a", 1, true);
        AnonymousLimiter.Admission w1 = l.admit("w1", 1, true);
        AnonymousLimiter.Admission w2 = l.admit("w2", 1, true);
        assertTrue(w1.waiting() && w2.waiting());
        AnonymousLimiter.Admission full = l.admit("full", 1, true);
        assertEquals(AnonymousLimiter.Reason.CAPACITY, full.refused());
        assertEquals(100.0, l.burstBalance("full"), 1e-9, "a refused request takes no tokens");
        assertEquals(2, l.waiting());
        assertTrue(w1.abandon());
        assertTrue(w2.abandon());
        a.release();
        assertEquals(0, l.inProgress());
    }

    @Test
    public void anAbandonedWaitNeverTakesTheSlotAndGivesBackItsTokensAndAddressSlot() {
        AnonymousLimiter l = queued(2, 1, 5);
        AnonymousLimiter.Admission a = l.admit("a", 1, true);
        AnonymousLimiter.Admission w = l.admit("w", 1, true);
        AnonymousLimiter.Admission w2 = l.admit("w", 1, true);
        assertTrue(w.waiting() && w2.waiting());
        // the address's two slots are held by its two waiting requests
        assertEquals(AnonymousLimiter.Reason.CONCURRENCY, l.admit("w", 1, true).refused());
        assertTrue(w.abandon(), "it was waiting");
        assertFalse(w.whenGranted().getNow(true), "never granted");
        assertFalse(w.abandon(), "once");
        assertEquals(99.0, l.burstBalance("w"), 1e-9, "its tokens are back; the other waiter still holds 1");
        w.release();   // the request's end: nothing to give back
        a.release();
        assertTrue(w2.whenGranted().getNow(false), "the slot skipped the abandoned wait");
        assertEquals(1, l.inProgress());
        w2.release();
        assertEquals(0, l.inProgress());
        assertEquals(0, l.waiting());
        // the address's slots are all back
        AnonymousLimiter.Admission x = l.admit("w", 1, true);
        AnonymousLimiter.Admission y = l.admit("w", 1, true);
        assertTrue(x.admitted() && y.waiting());
        assertTrue(y.abandon());
        x.release();
    }

    @Test
    public void aWaitGrantedJustBeforeItIsAbandonedKeepsItsSlotUntilReleased() {
        AnonymousLimiter l = queued(16, 1, 5);
        AnonymousLimiter.Admission a = l.admit("a", 1, true);
        AnonymousLimiter.Admission w = l.admit("w", 1, true);
        a.release();
        assertFalse(w.abandon(), "granted first: the timeout lost the race");
        assertEquals(1, l.inProgress());
        w.release();
        assertEquals(0, l.inProgress());
    }

    @Test
    public void aNewcomerNeverOvertakesAWaitingRequest() {
        AnonymousLimiter l = queued(16, 1, 5);
        AnonymousLimiter.Admission a = l.admit("a", 1, true);
        AnonymousLimiter.Admission first = l.admit("first", 1, true);
        AnonymousLimiter.Admission second = l.admit("second", 1, true);
        a.release();
        assertTrue(first.whenGranted().getNow(false));
        assertFalse(second.whenGranted().isDone(), "first come, first served");
        // a newcomer finds the pod full while someone waits, even right after a release
        AnonymousLimiter.Admission late = l.admit("late", 1, false);
        assertEquals(AnonymousLimiter.Reason.CAPACITY, late.refused());
        first.release();
        assertTrue(second.whenGranted().getNow(false));
        second.release();
        assertEquals(0, l.inProgress());
    }

    @Test
    public void aServedWaitReleasedBeforeItIsGrantedGivesTheSlotBackOnceGranted() {
        // observe: the request was served while its would-be wait goes on; the slot it would have held is given back
        // as soon as the wait is granted (so the simulated pod is no busier than enforce's: a lower bound)
        AnonymousLimiter l = queued(16, 1, 5);
        AnonymousLimiter.Admission a = l.admit("a", 1, true);
        AnonymousLimiter.Admission w = l.admit("w", 1, true);
        AnonymousLimiter.Admission w2 = l.admit("w2", 1, true);
        w.release();   // the served request ended
        assertEquals(1, l.inProgress());
        a.release();   // w is granted, and gives the slot straight on to w2
        assertTrue(w.whenGranted().getNow(false));
        assertTrue(w2.whenGranted().getNow(false));
        assertEquals(1, l.inProgress());
        w2.release();
        assertEquals(0, l.inProgress());
    }

    @Test
    public void queuedPermitsHandOverInOrderAndCountWaiters() {
        QueuedPermits p = new QueuedPermits(1, 2);
        QueuedPermits.Ticket a = p.acquire(true);
        QueuedPermits.Ticket b = p.acquire(true);
        QueuedPermits.Ticket c = p.acquire(true);
        QueuedPermits.Ticket d = p.acquire(true);
        assertEquals(QueuedPermits.State.GRANTED, a.state());
        assertEquals(QueuedPermits.State.WAITING, b.state());
        assertEquals(QueuedPermits.State.WAITING, c.state());
        assertEquals(QueuedPermits.State.REFUSED, d.state(), "the queue holds 2");
        assertEquals(2, p.waiting());
        assertTrue(c.cancel());
        p.release();
        assertEquals(QueuedPermits.State.GRANTED, b.state());
        assertEquals(QueuedPermits.State.CANCELLED, c.state());
        p.release();
        assertEquals(0, p.inUse());
        assertEquals(0, p.waiting());
        // the control: a queue of 0 never waits
        QueuedPermits none = new QueuedPermits(1, 0);
        none.acquire(true);
        assertEquals(QueuedPermits.State.REFUSED, none.acquire(true).state());
    }

    @Test
    public void cancellingTheStageAWaiterListensOnLeaksNoSlot() {
        // review of #2450, item 2: Mutiny cancels the CompletionStage it was given (cancel(false)); if that were the
        // ticket's own future, a later release would grant the ticket into a completed future and the slot would leak
        AnonymousLimiter l = queued(16, 1, 5);
        AnonymousLimiter.Admission a = l.admit("a", 1, true);
        AnonymousLimiter.Admission w = l.admit("w", 1, true);
        assertTrue(w.waiting());
        w.whenGranted().toCompletableFuture().cancel(false);
        a.release();                 // the slot is handed to w, whose request still ends normally
        assertEquals(1, l.inProgress());
        w.release();
        assertEquals(0, l.inProgress(), "the slot came back");
        assertEquals(0, l.waiting());
        // the control: a fresh admission is served at once
        AnonymousLimiter.Admission x = l.admit("x", 1, true);
        assertTrue(x.admitted());
        x.release();
    }

    @Test
    public void aTicketLeavesTheQueueOrHoldsItsPermitNeverBoth() {
        // review of #2450, item 3: a wait that ends must know whether it holds the permit by the ticket's state,
        // never by "could not cancel" (a ticket cancelled already could not be cancelled again, and holds nothing)
        QueuedPermits p = new QueuedPermits(1, 5);
        QueuedPermits.Ticket a = p.acquire(true);
        QueuedPermits.Ticket cancelled = p.acquire(true);
        assertTrue(cancelled.cancel());
        assertFalse(cancelled.leaveOrHold(), "cancelled: it holds nothing");
        QueuedPermits.Ticket waiting = p.acquire(true);
        assertFalse(waiting.leaveOrHold(), "still waiting: it leaves, holding nothing");
        assertEquals(QueuedPermits.State.CANCELLED, waiting.state());
        QueuedPermits.Ticket granted = p.acquire(true);
        p.release();                 // a's permit goes to the one waiter left
        assertTrue(granted.leaveOrHold(), "granted: it holds the permit");
        p.release();
        assertEquals(0, p.inUse(), "exactly the permits granted were released");
        assertFalse(a.queued());
    }
}
