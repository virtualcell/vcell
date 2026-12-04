package org.vcell.restq.limits;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.vcell.restq.limits.LimitsTestSupport.BURST;
import static org.vcell.restq.limits.LimitsTestSupport.HOLD;
import static org.vcell.restq.limits.LimitsTestSupport.POD;
import static org.vcell.restq.limits.LimitsTestSupport.V2;
import static org.vcell.restq.limits.LimitsTestSupport.counter;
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
import org.junit.jupiter.api.Test;

/**
 * The limiter's {@code observe} mode (docs/api-v2-anonymous-limits-design.md §4.1, D20-12): would-be refusals are counted
 * and logged per window, and nothing is refused. The control is {@link AnonymousLimitFilterTest}: the same requests
 * against the same numbers, enforced, are refused.
 */
@QuarkusTest
@TestProfile(LimitsTestSupport.Observe.class)
public class AnonymousLimitObserveTest {

    @Inject
    MetricRegistry metrics;

    @Inject
    AnonymousLimits limits;

    @Test
    public void observeCountsWouldBeRefusalsAndRefusesNothing() {
        String a = newAddress();
        long charged = counter(metrics, AnonymousLimits.REQUESTS_METRIC, new Tag("area", "core"));
        long wouldBe = limited(metrics, "rate", "observe");
        long enforced = limited(metrics, "rate", "enforce");
        for (int i = 0; i < 3 * BURST; i++) {
            from(a).get(V2).then().statusCode(200);
        }
        long refusedNow = limited(metrics, "rate", "observe") - wouldBe;
        assertTrue(refusedNow >= BURST, "would-be refusals counted: " + refusedNow);
        // a would-be refusal is not charged, as an enforced refusal would not be
        assertEquals(3L * BURST - refusedNow, counter(metrics, AnonymousLimits.REQUESTS_METRIC, new Tag("area", "core")) - charged);
        assertEquals(enforced, limited(metrics, "rate", "enforce"));
        assertTrue(limits.refusalLog().openWindows() >= 1, "and logged per window");
    }

    @Test
    public void observeServesPastTheConcurrencyCaps() throws Exception {
        LimiterTestResource.resetHold();
        long before = limited(metrics, "concurrency", "observe") + limited(metrics, "capacity", "observe");
        List<CompletableFuture<Integer>> held = new ArrayList<>();
        String b = newAddress();
        for (int i = 0; i < POD + 2; i++) {
            held.add(CompletableFuture.supplyAsync(() -> from(b).get(HOLD).statusCode()));
        }
        try {
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(20);
            while (LimiterTestResource.holding.get() < POD + 2 && System.nanoTime() < deadline) {
                Thread.sleep(20);
            }
            assertEquals(POD + 2, LimiterTestResource.holding.get(), "all in progress at once");
            assertTrue(limited(metrics, "concurrency", "observe") + limited(metrics, "capacity", "observe") > before);
        } finally {
            LimiterTestResource.release();
        }
        for (CompletableFuture<Integer> f : held) {
            assertEquals(200, f.get(20, TimeUnit.SECONDS));
        }
    }
}
