package org.vcell.restq.limits;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.vcell.restq.limits.LimitsTestSupport.BURST;
import static org.vcell.restq.limits.LimitsTestSupport.V2;
import static org.vcell.restq.limits.LimitsTestSupport.counter;
import static org.vcell.restq.limits.LimitsTestSupport.from;
import static org.vcell.restq.limits.LimitsTestSupport.limited;
import static org.vcell.restq.limits.LimitsTestSupport.newAddress;

import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.TestProfile;
import jakarta.inject.Inject;
import org.eclipse.microprofile.metrics.MetricRegistry;
import org.eclipse.microprofile.metrics.Tag;
import org.junit.jupiter.api.Test;

/**
 * The limiter's {@code off} mode (docs/api-v2-anonymous-limits-design.md §4.1): nothing is charged, counted or refused.
 * The control is {@link AnonymousLimitFilterTest}: the same requests against the same numbers, enforced, are refused.
 */
@QuarkusTest
@TestProfile(LimitsTestSupport.Off.class)
public class AnonymousLimitOffTest {

    @Inject
    MetricRegistry metrics;

    @Test
    public void offChargesNothing() {
        String a = newAddress();
        long charged = counter(metrics, AnonymousLimits.REQUESTS_METRIC, new Tag("area", "core"));
        long tokens = counter(metrics, AnonymousLimits.TOKENS_METRIC, new Tag("area", "core"));
        long refused = limited(metrics, "rate", "off") + limited(metrics, "rate", "enforce") + limited(metrics, "rate", "observe");
        for (int i = 0; i < 3 * BURST; i++) {
            from(a).get(V2).then().statusCode(200);
        }
        assertEquals(charged, counter(metrics, AnonymousLimits.REQUESTS_METRIC, new Tag("area", "core")));
        assertEquals(tokens, counter(metrics, AnonymousLimits.TOKENS_METRIC, new Tag("area", "core")));
        assertEquals(refused, limited(metrics, "rate", "off") + limited(metrics, "rate", "enforce") + limited(metrics, "rate", "observe"));
    }
}
