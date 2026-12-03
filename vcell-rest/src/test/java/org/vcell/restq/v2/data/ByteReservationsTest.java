package org.vcell.restq.v2.data;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.vcell.api.dto.problem.ProblemType;
import org.vcell.restq.v2.problems.ProblemException;
import org.vcell.restq.v2.problems.ServiceUnavailableException;

/** {@link ByteReservations}: the {@code inflight-bytes} budget of field reads (docs/api-v2-field-values-mesh-design.md §4.3). */
@Tag("Fast")
public class ByteReservationsTest {

    private static ByteReservations budget(long bytes) {
        return new ByteReservations(bytes, Duration.ofMinutes(5), 10);
    }

    @Test
    public void reservationsAddUpAndAreReleasedOnce() {
        ByteReservations b = budget(1000);
        ByteReservations.Reservation r1 = b.open("one");
        ByteReservations.Reservation r2 = b.open("two");
        r1.resize(600);
        r2.resize(400);
        assertEquals(1000, b.reservedBytes());
        r1.resize(100);   // a function's arguments are gone
        assertEquals(500, b.reservedBytes());
        r1.close();
        r1.close();
        assertEquals(400, b.reservedBytes(), "closing twice releases once");
        r2.close();
        assertEquals(0, b.reservedBytes());
        assertEquals(0, b.openCount());
    }

    @Test
    public void aSpentBudgetIs503AtOnceWithRetryAfterAndHoldsNothing() {
        ByteReservations b = budget(1000);
        ByteReservations.Reservation held = b.open("held");
        held.resize(900);
        ByteReservations.Reservation refused = b.open("refused");
        ServiceUnavailableException e = assertThrows(ServiceUnavailableException.class, () -> refused.resize(101));
        assertEquals(10, e.retryAfterSeconds());
        assertEquals(900, b.reservedBytes());
        refused.resize(100);   // control: what is free can be taken
        assertEquals(1000, b.reservedBytes());
    }

    @Test
    public void moreThanTheWholeBudgetIsTooLarge() {
        ByteReservations b = budget(1000);
        ProblemException e = assertThrows(ProblemException.class, () -> b.open("huge").resize(1001));
        assertEquals(ProblemType.TOO_LARGE, e.type());
        assertFalse(e instanceof ServiceUnavailableException);
        assertEquals(0, b.reservedBytes());
    }

    @Test
    public void aClosedReservationCannotGrowAgain() {
        ByteReservations b = budget(1000);
        ByteReservations.Reservation r = b.open("abandoned");
        r.close();   // the request gave up while its worker still reads
        assertThrows(ServiceUnavailableException.class, () -> r.resize(10));
        assertEquals(0, b.reservedBytes());
    }

    @Test
    public void theWriteDeadlineExpiresOnlyOverdueReservationsAndRunsTheirHooks() {
        ByteReservations b = new ByteReservations(1000, Duration.ofMinutes(5), 10);
        ByteReservations.Reservation r = b.open("slow client");
        r.resize(500);
        AtomicInteger hooks = new AtomicInteger();
        r.onExpiry(hooks::incrementAndGet);
        assertEquals(0, b.expireOverdue(), "control: not before the deadline");
        assertFalse(r.expired());
        assertEquals(1, b.expireOverdue(System.nanoTime() + Duration.ofMinutes(5).toNanos() + 1));
        assertTrue(r.expired());
        assertEquals(1, hooks.get());
        assertEquals(0, b.reservedBytes());
        assertEquals(0, b.expireOverdue(System.nanoTime() + Duration.ofMinutes(10).toNanos()), "expired once");
        r.onExpiry(hooks::incrementAndGet);
        assertEquals(2, hooks.get(), "a hook added after the expiry runs at once");
    }

    @Test
    public void anUnstartedResponseExpiresAtTheUnwrittenTimeoutAStartedOneAtTheWriteDeadline() {
        ByteReservations b = new ByteReservations(1000, Duration.ofMinutes(5), Duration.ofSeconds(60), 10);
        ByteReservations.Reservation unstarted = b.open("never written");
        ByteReservations.Reservation started = b.open("being written");
        unstarted.resize(100);
        started.resize(100);
        assertTrue(started.start());
        assertFalse(started.start(), "a second write is refused");
        long now = System.nanoTime();
        assertEquals(0, b.expireOverdue(now + Duration.ofSeconds(59).toNanos()), "control: before either deadline");
        assertEquals(1, b.expireOverdue(now + Duration.ofSeconds(61).toNanos()));
        assertTrue(unstarted.isClosed());
        assertFalse(started.isClosed(), "a started response keeps its reservation until the write deadline");
        assertFalse(unstarted.start(), "a released reservation cannot start writing");
        assertEquals(1, b.expireOverdue(now + Duration.ofMinutes(5).toNanos() + 1));
        assertEquals(0, b.reservedBytes());
    }

    /**
     * The sweep decides under the reservation's lock: a response that started writing after the sweep looked at it, but
     * before it expired it, is judged by its write deadline (the race: overdue read, then start, then expire).
     */
    @Test
    public void aResponseThatHasJustStartedIsNeverExpiredByTheUnwrittenTimeout() {
        ByteReservations b = new ByteReservations(1000, Duration.ofMinutes(5), Duration.ofSeconds(60), 10);
        ByteReservations.Reservation r = b.open("starting");
        r.resize(100);
        long pastUnwritten = System.nanoTime() + Duration.ofSeconds(61).toNanos();
        assertTrue(r.start());   // the writer starts between the sweep's look and its expiry
        assertFalse(r.expire(pastUnwritten), "started: only the write deadline applies");
        assertFalse(r.isClosed());
        assertTrue(r.expire(System.nanoTime() + Duration.ofMinutes(5).toNanos() + 1), "control: the write deadline does");
        assertEquals(0, b.reservedBytes());
    }

    @Test
    public void theUnwrittenTimeoutIsAtMostTheWriteDeadline() {
        assertThrows(IllegalArgumentException.class,
                () -> new ByteReservations(1000, Duration.ofSeconds(30), Duration.ofSeconds(60), 10));
    }

    @Test
    public void concurrentReservationsNeverExceedTheBudget() throws Exception {
        ByteReservations b = budget(10_000);
        ExecutorService pool = Executors.newFixedThreadPool(8);
        AtomicInteger granted = new AtomicInteger();
        try {
            List<Future<?>> tasks = new ArrayList<>();
            for (int t = 0; t < 8; t++) {
                tasks.add(pool.submit(() -> {
                    for (int i = 0; i < 2_000; i++) {
                        ByteReservations.Reservation r = b.open("r");
                        try {
                            r.resize(3_000);
                            granted.incrementAndGet();
                            assertTrue(b.reservedBytes() <= 10_000);
                        } catch (ServiceUnavailableException e) {
                            // spent
                        } finally {
                            r.close();
                        }
                    }
                }));
            }
            for (Future<?> f : tasks) f.get(60, TimeUnit.SECONDS);
        } finally {
            pool.shutdownNow();
        }
        assertTrue(granted.get() > 0);
        assertEquals(0, b.reservedBytes());
    }
}
