package org.vcell.restq.v2;

import static io.restassured.RestAssured.given;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.util.Map;

import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.QuarkusTestProfile;
import io.quarkus.test.junit.TestProfile;
import io.smallrye.reactive.messaging.ChannelRegistry;
import jakarta.inject.Inject;
import org.eclipse.microprofile.metrics.MetricRegistry;
import org.junit.jupiter.api.Test;

/**
 * Startup test of the production configuration of a data pod (D-22 condition 1; design §3.2, §3.5 stage B):
 * {@code VCELL_API_AREAS=data} and the optimization status consumer off
 * ({@code mp.messaging.incoming.subscriber-opt-status.enabled=false}, SmallRye Reactive Messaging's channel
 * {@code enabled} attribute, verified here on vcell-rest's Quarkus version). The pod starts, lets the data area
 * through, and refuses the core area, {@code /api/v2/capabilities} included, with the gate's {@code 404}.
 */
@QuarkusTest
@TestProfile(DataAreaOnlyTest.DataAreaOnly.class)
public class DataAreaOnlyTest {

    public static class DataAreaOnly implements QuarkusTestProfile {
        @Override
        public Map<String, String> getConfigOverrides() {
            return Map.of(ApiAreas.SETTING, "data",
                    "mp.messaging.incoming.subscriber-opt-status.enabled", "false");
        }
    }

    @Inject
    MetricRegistry metrics;

    @Inject
    ChannelRegistry channels;

    @Test
    public void letsTheDataAreaThrough() {
        // the path passes the gate and reaches the endpoint, which answers that simulation 1 does not exist
        AreaSwitchSupport.assertAllowed("/api/v2/data/simulations/1/jobs/0/info", "data", "data", metrics).statusCode(404)
                .body("type", org.hamcrest.Matchers.equalTo(org.vcell.api.dto.problem.ProblemType.NOT_FOUND.type()));
    }

    @Test
    public void refusesTheCoreArea() {
        AreaSwitchSupport.assertRefused("/api/v2/capabilities", "core", "data", metrics);
        AreaSwitchSupport.assertRefused("/api/v2/users/me/preferences", "core", "data", metrics);
    }

    @Test
    public void v1IsNotGated() {
        given().get("/api/v1/helloworld").then().statusCode(200);
    }

    @Test
    public void healthReadinessIsTheDatabaseAndLivenessIsTheProcess() {
        AreaSwitchSupport.assertHealth(true);
    }

    @Test
    public void theOptimizationStatusConsumerIsOff() {
        assertFalse(channels.getIncomingNames().contains("subscriber-opt-status"), channels.getIncomingNames().toString());
    }
}
