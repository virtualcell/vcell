package org.vcell.restq.v2;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.equalTo;

import java.util.List;
import java.util.Map;

import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.QuarkusTestProfile;
import io.quarkus.test.junit.TestProfile;
import jakarta.inject.Inject;
import org.eclipse.microprofile.metrics.MetricRegistry;
import org.junit.jupiter.api.Test;

/**
 * Startup test of the production configuration of a core pod, {@code VCELL_API_AREAS=core} (D-22 condition 1;
 * design §3.2, §3.5 stage B): the pod starts, serves the core area, and refuses the data area with the gate's
 * {@code 404 about:blank}, a {@code WARN} line and the counter.
 */
@QuarkusTest
@TestProfile(CoreAreaOnlyTest.CoreAreaOnly.class)
public class CoreAreaOnlyTest {

    public static class CoreAreaOnly implements QuarkusTestProfile {
        @Override
        public Map<String, String> getConfigOverrides() {
            return Map.of(ApiAreas.SETTING, "core");
        }
    }

    @Inject
    MetricRegistry metrics;

    @Test
    public void servesTheCoreArea() {
        AreaSwitchSupport.assertAllowed("/api/v2/capabilities", "core", "core", metrics).statusCode(200);
    }

    @Test
    public void refusesTheDataArea() {
        AreaSwitchSupport.assertRefused("/api/v2/data/simulations/1/jobs/0/info", "data", "core", metrics);
        AreaSwitchSupport.assertRefused("/api/v2/data", "data", "core", metrics);
    }

    @Test
    public void capabilitiesListTheCoreAreaOnly() {
        given().get("/api/v2/capabilities").then().statusCode(200).body("areas", equalTo(List.of("core")));
    }

    @Test
    public void v1IsNotGated() {
        given().get("/api/v1/helloworld").then().statusCode(200);
    }

    @Test
    public void healthReadinessIsTheDatabaseAndLivenessIsTheProcess() {
        AreaSwitchSupport.assertHealth(false);
    }
}
