package org.vcell.restq.limits;

import static io.restassured.RestAssured.given;

import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import com.atlassian.oai.validator.OpenApiInteractionValidator;
import com.atlassian.oai.validator.report.LevelResolver;
import com.atlassian.oai.validator.report.ValidationReport;
import com.atlassian.oai.validator.restassured.OpenApiValidationFilter;
import io.quarkus.test.junit.QuarkusTestProfile;
import io.restassured.specification.RequestSpecification;
import org.eclipse.microprofile.metrics.Counter;
import org.eclipse.microprofile.metrics.MetricID;
import org.eclipse.microprofile.metrics.MetricRegistry;
import org.eclipse.microprofile.metrics.Tag;

/** Shared by the anonymous limiter's {@code @QuarkusTest}s: small numbers, addresses, the spec, the metrics. */
final class LimitsTestSupport {

    /**
     * Small per-pod numbers, so a test reaches each limit in a few requests. The rate is so slow (1 token per 100 s)
     * that no test depends on how fast its requests run: a spent burst stays spent (review of #2436, item 3).
     */
    static final int BURST = 10;
    static final double RATE = 0.01;
    /** {@code Retry-After} of a rate refusal right after the burst was spent: 1 token at {@link #RATE}, less any refill. */
    static final org.hamcrest.Matcher<String> RATE_RETRY_AFTER = org.hamcrest.Matchers.matchesPattern("9[0-9]|100");
    static final int HOURLY = 15;
    static final int PER_CLIENT = 2;
    static final int POD = 4;

    /** The small numbers, with no wait for the pod's capacity (refused at once, as before 2026-12-04). */
    static Map<String, String> numbers(String mode) {
        return numbers(mode, "0s", 0);
    }

    static Map<String, String> numbers(String mode, String capacityWait, int queueMax) {
        return Map.of(AnonymousLimitSettings.MODE, mode,
                AnonymousLimitSettings.BURST, Integer.toString(BURST),
                AnonymousLimitSettings.RATE, Double.toString(RATE),
                AnonymousLimitSettings.HOURLY, Integer.toString(HOURLY),
                AnonymousLimitSettings.CONCURRENT_PER_CLIENT, Integer.toString(PER_CLIENT),
                AnonymousLimitSettings.CONCURRENT, Integer.toString(POD),
                AnonymousLimitSettings.CAPACITY_WAIT, capacityWait,
                AnonymousLimitSettings.CAPACITY_QUEUE_MAX, Integer.toString(queueMax));
    }

    /**
     * {@code enforce} with no wait for the pod's capacity: a request that finds it full is refused at once. The control
     * of {@link Queue}'s waits (the same request, with the wait at 0, is {@code 503}).
     */
    public static class Enforce implements QuarkusTestProfile {
        @Override
        public Map<String, String> getConfigOverrides() {
            return numbers("enforce");
        }
    }

    /** The wait for the pod's capacity in {@link Queue} and {@link ObserveQueue}. */
    static final int CAPACITY_WAIT_SECONDS = 4;
    /** The queue of {@link Queue} and {@link ObserveQueue}. */
    static final int QUEUE_MAX = 2;
    /** {@code capacity-retry-after} in {@link Queue}: 3, not the default 2. */
    static final String CAPACITY_RETRY_AFTER = "3";

    /**
     * {@code enforce} with a wait for the pod's capacity (amended 2026-12-04): {@value #CAPACITY_WAIT_SECONDS} s, at most
     * {@value #QUEUE_MAX} waiting; and one event loop, so a request that blocked it would stop every other request.
     */
    public static class Queue implements QuarkusTestProfile {
        @Override
        public Map<String, String> getConfigOverrides() {
            Map<String, String> m = new java.util.HashMap<>(numbers("enforce", CAPACITY_WAIT_SECONDS + "s", QUEUE_MAX));
            m.put("quarkus.vertx.event-loops-pool-size", "1");
            // settings a site tunes in rest.env, overridden at runtime here; their code defaults are the control
            // (AnonymousLimitSettingsDefaultsTest)
            m.put(AnonymousLimitSettings.CAPACITY_RETRY_AFTER, CAPACITY_RETRY_AFTER);
            m.put("vcell.api.data.anonymous-queue-wait", "3s");
            m.put("vcell.api.data.anonymous-queue-max", "7");
            m.put("vcell.api.data.anonymous-retry-after", "4");
            return m;
        }
    }

    /** {@code observe} with the same wait: nothing waits, a would-be wait is simulated. */
    public static class ObserveQueue implements QuarkusTestProfile {
        @Override
        public Map<String, String> getConfigOverrides() {
            return numbers("observe", CAPACITY_WAIT_SECONDS + "s", QUEUE_MAX);
        }
    }

    public static class Observe implements QuarkusTestProfile {
        @Override
        public Map<String, String> getConfigOverrides() {
            return numbers("observe");
        }
    }

    public static class Off implements QuarkusTestProfile {
        @Override
        public Map<String, String> getConfigOverrides() {
            return numbers("off");
        }
    }

    /** Responses validated against tools/openapi.yaml (requests are not: X-Real-IP is the ingress's, not the spec's). */
    static final OpenApiValidationFilter MATCHES_THE_SPEC = new OpenApiValidationFilter(
            OpenApiInteractionValidator.createForSpecificationUrl(Path.of("../tools/openapi.yaml").toAbsolutePath().toString())
                    .withLevelResolver(LevelResolver.create().withLevel("validation.request", ValidationReport.Level.IGNORE).build())
                    .build());

    /** An anonymous-capable /api/v2 operation documented with 429 and 503. */
    static final String V2 = "/api/v2/capabilities";
    static final String V1 = "/api/v1/helloworld";
    static final String HOLD = "/api/v1/test-only/limits/hold";
    static final String MARKED_REFUSAL = "/api/v1/test-only/limits/marked-refusal";
    static final String VERSION = "/api/v2/version";

    private static final AtomicInteger NEXT = new AtomicInteger(1);

    /** A client address no other test uses: the next one of 100.64.0.0/10 (about 4 million, never reused). */
    static String newAddress() {
        int n = NEXT.getAndIncrement();
        if (n >= (1 << 22)) {
            throw new IllegalStateException("out of test addresses");
        }
        return "100." + (64 + (n >> 16)) + "." + ((n >> 8) & 0xff) + "." + (n & 0xff);
    }

    static RequestSpecification from(String address) {
        return given().header("X-Real-IP", address);
    }

    static long counter(MetricRegistry metrics, String name, Tag... tags) {
        Counter c = metrics.getCounter(new MetricID(name, tags));
        return c == null ? 0 : c.getCount();
    }

    static long limited(MetricRegistry metrics, String reason, String mode) {
        return counter(metrics, AnonymousLimits.LIMITED_METRIC, new Tag("reason", reason), new Tag("mode", mode));
    }

    /**
     * The test's own client threads, one per concurrent request, however few cores the machine has. Not
     * {@code ForkJoinPool.commonPool()} (the default of {@code CompletableFuture.supplyAsync}): its parallelism is the core
     * count less one, 3 on a 4-core CI runner, so a fourth blocking request would wait in its queue instead of being sent
     * (CI run 47269574663), and would then be sent during a later test.
     */
    static final java.util.concurrent.ExecutorService CLIENTS = java.util.concurrent.Executors.newCachedThreadPool(r -> {
        Thread t = new Thread(r, "limits-test-client");
        t.setDaemon(true);
        return t;
    });

    static <T> java.util.concurrent.CompletableFuture<T> async(java.util.function.Supplier<T> request) {
        return java.util.concurrent.CompletableFuture.supplyAsync(request, CLIENTS);
    }

    private LimitsTestSupport() {
    }
}
