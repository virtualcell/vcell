package org.vcell.restq.v2;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.equalTo;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;

import io.restassured.response.ValidatableResponse;
import org.eclipse.microprofile.metrics.Counter;
import org.eclipse.microprofile.metrics.MetricID;
import org.eclipse.microprofile.metrics.MetricRegistry;
import org.eclipse.microprofile.metrics.Tag;
import org.vcell.api.dto.problem.Problem;
import org.vcell.api.dto.problem.ProblemType;

/**
 * Shared checks of the area-switch tests (design §6.3): the gate's {@code WARN} lines, its counter, the refusal,
 * and the health endpoints, the same in every configuration.
 */
final class AreaSwitchSupport {

    private AreaSwitchSupport() {
    }

    /** Captures the gate's {@code WARN} lines while attached. */
    static final class GateLog extends Handler {
        private final List<String> warnings = new CopyOnWriteArrayList<>();
        private final java.util.logging.Logger logger = java.util.logging.Logger.getLogger(ApiAreaGate.class.getName());

        GateLog attach() {
            logger.addHandler(this);
            return this;
        }

        void detach() {
            logger.removeHandler(this);
        }

        @Override
        public void publish(LogRecord r) {
            if (r.getLevel().intValue() >= Level.WARNING.intValue()) {
                warnings.add(r.getMessage());
            }
        }

        @Override
        public void flush() {
        }

        @Override
        public void close() {
        }

        List<String> warnings() {
            return List.copyOf(warnings);
        }
    }

    /** The gate's refusal count for an area so far (0 before the first). */
    static long refused(MetricRegistry metrics, String area) {
        Counter c = metrics.getCounter(new MetricID(ApiAreaGate.REFUSED_METRIC, new Tag("area", area)));
        return c == null ? 0 : c.getCount();
    }

    /**
     * Requests a path of an area the pod does not serve and checks the whole refusal: {@code 404 about:blank}
     * with the pod's areas in the header, one {@code WARN} line naming the area, and the counter up by one.
     */
    static void assertRefused(String path, String area, String podAreas, MetricRegistry metrics) {
        long before = refused(metrics, area);
        GateLog log = new GateLog().attach();
        try {
            given().get(path).then()
                    .statusCode(404)
                    .contentType(Problem.MEDIA_TYPE)
                    .header(ApiAreas.HEADER, podAreas)
                    .body("type", equalTo(ProblemType.ABOUT_BLANK))
                    .body("status", equalTo(404))
                    .body("instance", equalTo(path));
        } finally {
            log.detach();
        }
        List<String> warnings = log.warnings();
        assertEquals(1, warnings.size(), "one WARN line: " + warnings);
        assertEquals(true, warnings.get(0).contains("area " + area + " is not served here"), warnings.get(0));
        assertEquals(before + 1, refused(metrics, area), "the refusal counter");
    }

    /** Requests a path of an area the pod serves: it passes the gate (no WARN, no count) and gets the header. */
    static ValidatableResponse assertAllowed(String path, String area, String podAreas, MetricRegistry metrics) {
        long before = refused(metrics, area);
        GateLog log = new GateLog().attach();
        ValidatableResponse response;
        try {
            response = given().get(path).then().header(ApiAreas.HEADER, podAreas);
        } finally {
            log.detach();
        }
        assertEquals(List.of(), log.warnings());
        assertEquals(before, refused(metrics, area), "the refusal counter");
        return response;
    }

    /**
     * Readiness is the database and primary simulation storage, both UP, storage probed only where the data area is
     * served ({@code dataServed}); liveness has no check but the process and is UP (DM-23).
     */
    static void assertHealth(boolean dataServed) {
        given().get("/q/health/ready").then().statusCode(200)
                .body("status", equalTo("UP"))
                .body("checks.name", containsInAnyOrder("database", "simulation-storage"))
                .body("checks.find { it.name == 'database' }.status", equalTo("UP"))
                .body("checks.find { it.name == 'database' }.data.kind", equalTo("postgres"))
                .body("checks.find { it.name == 'simulation-storage' }.status", equalTo("UP"))
                .body("checks.find { it.name == 'simulation-storage' }.data.served", equalTo(dataServed));
        // the readiness probe's group: the database alone, whatever areas the pod serves
        given().get("/q/health/group/database").then().statusCode(200)
                .body("status", equalTo("UP"))
                .body("checks.name", equalTo(List.of("database")));
        given().get("/q/health/live").then().statusCode(200)
                .body("status", equalTo("UP"))
                .body("checks", equalTo(List.of()));
    }
}
