package org.vcell.restq.limits;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.vcell.restq.limits.LimitsTestSupport.CAPACITY_WAIT_SECONDS;
import static org.vcell.restq.limits.LimitsTestSupport.HOLD;
import static org.vcell.restq.limits.LimitsTestSupport.POD;
import static org.vcell.restq.limits.LimitsTestSupport.V2;
import static org.vcell.restq.limits.LimitsTestSupport.from;
import static org.vcell.restq.limits.LimitsTestSupport.limited;
import static org.vcell.restq.limits.LimitsTestSupport.newAddress;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.TestProfile;
import jakarta.inject.Inject;
import org.eclipse.microprofile.metrics.MetricRegistry;
import org.eclipse.microprofile.metrics.Tag;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * {@code observe} with a wait for the pod's capacity (docs/api-v2-anonymous-limits-design.md §4.1, amended 2026-12-04):
 * nothing waits and nothing is refused, and a would-be {@code capacity} refusal is counted only when its simulated wait
 * ends without a slot within {@value LimitsTestSupport#CAPACITY_WAIT_SECONDS} s (a lower bound of {@code enforce}'s
 * refusals under sustained load, design §4.1.2). The control: with the wait at 0 ({@link AnonymousLimitObserveTest},
 * profile {@link LimitsTestSupport.Observe}) every request over the capacity is counted at once.
 */
@QuarkusTest
@TestProfile(LimitsTestSupport.ObserveQueue.class)
public class AnonymousLimitObserveQueueTest {

    @Inject
    AnonymousLimits limits;

    @Inject
    MetricRegistry metrics;

    @BeforeEach
    public void reset() {
        LimiterTestResource.resetHold();
    }

    @AfterEach
    public void releaseHolds() {
        LimiterTestResource.release();
    }

    private List<CompletableFuture<Integer>> fillThePod() throws InterruptedException {
        List<CompletableFuture<Integer>> held = new ArrayList<>();
        for (int i = 0; i < POD; i++) {
            String address = newAddress();
            held.add(LimitsTestSupport.async(() -> from(address).get(HOLD).statusCode()));
        }
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(20);
        while (LimiterTestResource.holding.get() < POD && System.nanoTime() < deadline) {
            Thread.sleep(20);
        }
        assertEquals(POD, LimiterTestResource.holding.get());
        return held;
    }

    private long waits(String outcome) {
        return LimitsTestSupport.counter(metrics, AnonymousLimits.WAITS_METRIC, new Tag("mode", "observe"),
                new Tag("outcome", outcome));
    }

    private void await(java.util.function.BooleanSupplier condition, String what) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(CAPACITY_WAIT_SECONDS + 10);
        while (!condition.getAsBoolean() && System.nanoTime() < deadline) {
            Thread.sleep(20);
        }
        assertTrue(condition.getAsBoolean(), what);
    }

    @Test
    public void aWouldBeWaitThatASlotEndsInTimeIsServedAndNotCountedAsARefusal() throws Exception {
        List<CompletableFuture<Integer>> held = fillThePod();
        long refused = limited(metrics, "capacity", "observe");
        long admitted = waits("admitted");
        from(newAddress()).get(V2).then().statusCode(200);   // served at once, though the pod is full
        assertEquals(1, limits.limiter().waiting(), "its would-be wait goes on beside it");
        LimiterTestResource.release();   // a slot frees within the wait
        for (CompletableFuture<Integer> f : held) {
            assertEquals(200, f.get(20, TimeUnit.SECONDS));
        }
        // the wait leaves the queue before it is counted (whenGranted's callback): wait for the count, not the queue
        await(() -> limits.limiter().waiting() == 0 && limits.limiter().inProgress() == 0
                && waits("admitted") == admitted + 1, "the would-be wait ended and was counted as a wait");
        assertEquals(refused, limited(metrics, "capacity", "observe"), "enforce would have served it: no refusal");
    }

    @Test
    public void aWouldBeWaitWithNoSlotInTimeIsCountedAsARefusalWhenTheWaitEnds() throws Exception {
        List<CompletableFuture<Integer>> held = fillThePod();
        long refused = limited(metrics, "capacity", "observe");
        long timedOut = waits("refused");
        from(newAddress()).get(V2).then().statusCode(200);   // observe refuses nothing
        assertEquals(refused, limited(metrics, "capacity", "observe"), "not counted yet: a slot may still free");
        // the timeout takes the wait out of the queue (abandon) and only then counts it, on the timer's thread: wait for
        // the counts, not for the queue to empty (vcell#2602's CI failed here twice on a slower runner)
        await(() -> limits.limiter().waiting() == 0 && limited(metrics, "capacity", "observe") == refused + 1
                && waits("refused") == timedOut + 1, "the would-be wait timed out and was counted as a refusal");
        LimiterTestResource.release();
        for (CompletableFuture<Integer> f : held) {
            assertEquals(200, f.get(20, TimeUnit.SECONDS));
        }
        await(() -> limits.limiter().inProgress() == 0, "no leaked slot");
    }
}
