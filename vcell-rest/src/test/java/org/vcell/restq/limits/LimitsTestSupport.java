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

    /** Small per-pod numbers, so a test reaches each limit in a few requests. */
    static final int BURST = 10;
    static final int RATE = 1;
    static final int HOURLY = 15;
    static final int PER_CLIENT = 2;
    static final int POD = 4;

    static Map<String, String> numbers(String mode) {
        return Map.of(AnonymousLimitSettings.MODE, mode,
                AnonymousLimitSettings.BURST, Integer.toString(BURST),
                AnonymousLimitSettings.RATE, Integer.toString(RATE),
                AnonymousLimitSettings.HOURLY, Integer.toString(HOURLY),
                AnonymousLimitSettings.CONCURRENT_PER_CLIENT, Integer.toString(PER_CLIENT),
                AnonymousLimitSettings.CONCURRENT, Integer.toString(POD));
    }

    public static class Enforce implements QuarkusTestProfile {
        @Override
        public Map<String, String> getConfigOverrides() {
            return numbers("enforce");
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

    /** A client address no other test uses (TEST-NET-3, 203.0.113.0/24, then 198.51.100.0/24). */
    static String newAddress() {
        int n = NEXT.getAndIncrement();
        return (n < 255 ? "203.0.113." : "198.51.100.") + (n % 255 + 1);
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

    private LimitsTestSupport() {
    }
}
