package org.vcell.restq.limits;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.util.Map;

import io.quarkus.test.junit.QuarkusTest;
import io.smallrye.config.EnvConfigSource;
import io.smallrye.config.SmallRyeConfig;
import io.smallrye.config.SmallRyeConfigBuilder;
import jakarta.inject.Inject;
import org.junit.jupiter.api.Test;
import org.vcell.restq.v2.data.AnonymousDataSharesCheck;

/**
 * Every D-20 limit is a runtime setting with the design's default (docs/api-v2-anonymous-limits-design.md §4.5,
 * amended 2026-12-04: tunable per site through vcell-fluxcd's {@code rest.env} / {@code rest-data.env}). In the default
 * test profile nothing overrides them, so the pod runs the code defaults: the control of
 * {@link AnonymousLimitQueueTest#theOverriddenSettingsAreTheOnesThePodRuns}. And each setting's documented environment
 * variable reaches it: MicroProfile Config's environment source maps the UPPER_SNAKE name to the property.
 */
@QuarkusTest
public class AnonymousLimitSettingsDefaultsTest {

    @Inject
    AnonymousLimitSettings settings;

    @Inject
    AnonymousDataSharesCheck dataShares;

    @Test
    public void withoutOverridesThePodRunsTheDefaults() {
        assertEquals(120, settings.numbers().burst(), 0);
        assertEquals(3, settings.numbers().ratePerSecond(), 0);
        assertEquals(3000, settings.numbers().hourly(), 0);
        assertEquals(16, settings.numbers().concurrentPerClient());
        assertEquals(10, settings.numbers().concurrent());
        assertEquals(50_000, settings.numbers().trackedClients());
        assertEquals(8_388_608, settings.numbers().bytesPerToken());
        assertEquals(Duration.ofSeconds(10), settings.capacityWait());
        assertEquals(50, settings.capacityQueueMax());
        assertEquals(2, settings.capacityRetryAfter());
        assertEquals(1, settings.concurrencyRetryAfter());
        assertEquals(10, settings.routeWeights().heavyWeight());
        assertEquals(RouteWeights.DEFAULTS.heavyRoutes(), settings.routeWeights().heavyRoutes());
        assertEquals(RouteWeights.DEFAULTS.freeRoutes(), settings.routeWeights().freeRoutes());
        String data = dataShares.describe();
        assertTrue(data.contains("vcell.api.data.anonymous-workers=4,"), data);
        assertTrue(data.contains("vcell.api.data.anonymous-inflight-bytes=100663296,"), data);
        assertTrue(data.contains("vcell.api.data.anonymous-queue-wait=10000ms"), data);
        assertTrue(data.contains("vcell.api.data.anonymous-queue-max=50,"), data);
        assertTrue(data.contains("vcell.api.data.anonymous-retry-after=5s"), data);
        assertTrue(data.contains("vcell.api.data.anonymous-secondary-workers=0 (min(anonymous-workers, secondary-workers - 1) = 3)"), data);
    }

    /** The environment variables of §4.5's table, each with the property it sets. */
    static final Map<String, String> ENVIRONMENT = Map.ofEntries(
            Map.entry("VCELL_API_ANONYMOUS_LIMITS", "vcell.api.anonymous.limits"),
            Map.entry("VCELL_API_ANONYMOUS_BURST", "vcell.api.anonymous.burst"),
            Map.entry("VCELL_API_ANONYMOUS_RATE", "vcell.api.anonymous.rate"),
            Map.entry("VCELL_API_ANONYMOUS_HOURLY", "vcell.api.anonymous.hourly"),
            Map.entry("VCELL_API_ANONYMOUS_CONCURRENT_PER_CLIENT", "vcell.api.anonymous.concurrent-per-client"),
            Map.entry("VCELL_API_ANONYMOUS_CONCURRENT", "vcell.api.anonymous.concurrent"),
            Map.entry("VCELL_API_ANONYMOUS_TRACKED_CLIENTS", "vcell.api.anonymous.tracked-clients"),
            Map.entry("VCELL_API_ANONYMOUS_BYTES_PER_TOKEN", "vcell.api.anonymous.bytes-per-token"),
            Map.entry("VCELL_API_ANONYMOUS_CAPACITY_WAIT", "vcell.api.anonymous.capacity-wait"),
            Map.entry("VCELL_API_ANONYMOUS_CAPACITY_QUEUE_MAX", "vcell.api.anonymous.capacity-queue-max"),
            Map.entry("VCELL_API_ANONYMOUS_CAPACITY_RETRY_AFTER", "vcell.api.anonymous.capacity-retry-after"),
            Map.entry("VCELL_API_ANONYMOUS_CONCURRENCY_RETRY_AFTER", "vcell.api.anonymous.concurrency-retry-after"),
            Map.entry("VCELL_API_ANONYMOUS_HEAVY_WEIGHT", "vcell.api.anonymous.heavy-weight"),
            Map.entry("VCELL_API_ANONYMOUS_HEAVY_ROUTES", "vcell.api.anonymous.heavy-routes"),
            Map.entry("VCELL_API_ANONYMOUS_FREE_ROUTES", "vcell.api.anonymous.free-routes"),
            Map.entry("VCELL_API_CLIENT_ADDRESS_HEADER", "vcell.api.client-address-header"),
            Map.entry("VCELL_API_DATA_ANONYMOUS_WORKERS", "vcell.api.data.anonymous-workers"),
            Map.entry("VCELL_API_DATA_ANONYMOUS_SECONDARY_WORKERS", "vcell.api.data.anonymous-secondary-workers"),
            Map.entry("VCELL_API_DATA_ANONYMOUS_INFLIGHT_BYTES", "vcell.api.data.anonymous-inflight-bytes"),
            Map.entry("VCELL_API_DATA_ANONYMOUS_QUEUE_WAIT", "vcell.api.data.anonymous-queue-wait"),
            Map.entry("VCELL_API_DATA_ANONYMOUS_QUEUE_MAX", "vcell.api.data.anonymous-queue-max"),
            Map.entry("VCELL_API_DATA_ANONYMOUS_RETRY_AFTER", "vcell.api.data.anonymous-retry-after"));

    @Test
    public void eachDocumentedEnvironmentVariableSetsItsProperty() {
        for (Map.Entry<String, String> e : ENVIRONMENT.entrySet()) {
            SmallRyeConfig config = new SmallRyeConfigBuilder()
                    .withSources(new EnvConfigSource(Map.of(e.getKey(), "from-the-environment"), 300)).build();
            assertEquals("from-the-environment", config.getOptionalValue(e.getValue(), String.class).orElse(null),
                    e.getKey() + " -> " + e.getValue());
        }
        // the control: a misspelt variable sets nothing
        SmallRyeConfig config = new SmallRyeConfigBuilder()
                .withSources(new EnvConfigSource(Map.of("VCELL_API_ANONYMOUS_CAPACITYWAIT", "1s"), 300)).build();
        assertTrue(config.getOptionalValue("vcell.api.anonymous.capacity-wait", String.class).isEmpty());
    }
}
