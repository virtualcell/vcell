package org.vcell.restq.v2;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.nullValue;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import io.quarkus.test.junit.QuarkusTest;
import io.smallrye.reactive.messaging.ChannelRegistry;
import jakarta.inject.Inject;
import org.eclipse.microprofile.metrics.MetricRegistry;
import org.junit.jupiter.api.Test;
import org.vcell.api.dto.problem.Problem;
import org.vcell.api.dto.problem.ProblemType;

/**
 * The area switch in the default configuration, {@code vcell.api.areas=core,data} (design §3.2, §6.3): one pod
 * serves every area, as in development, the test suite and production stage A (DM-18). The single-area
 * configurations are {@link CoreAreaOnlyTest} and {@link DataAreaOnlyTest}.
 */
@QuarkusTest
public class ApiAreaSwitchTest {

    static final String BOTH = "core,data";

    @Inject
    MetricRegistry metrics;

    @Inject
    ChannelRegistry channels;

    @Test
    public void bothAreasPassTheGate() {
        AreaSwitchSupport.assertAllowed("/api/v2/capabilities", "core", BOTH, metrics).statusCode(200);
        // the path passes the gate and reaches the endpoint, which answers that simulation 1 does not exist
        AreaSwitchSupport.assertAllowed("/api/v2/data/simulations/1/jobs/0/info", "data", BOTH, metrics).statusCode(404)
                .body("type", equalTo(ProblemType.NOT_FOUND.type()));
    }

    @Test
    public void capabilitiesListBothAreas() {
        given().get("/api/v2/capabilities").then().statusCode(200).body("areas", equalTo(List.of("core", "data")));
    }

    // ------------------------------------------------------------------ the header on every v2 response

    @Test
    public void theHeaderIsOnASuccess() {
        given().get("/api/v2/capabilities").then().statusCode(200).header(ApiAreas.HEADER, BOTH);
    }

    @Test
    public void theHeaderIsOnAProblemFromAnEndpoint() {
        // @Authenticated without a token: the 401 problem built by ProblemResponseFilter
        given().get("/api/v2/users/me/preferences").then().statusCode(401)
                .contentType(Problem.MEDIA_TYPE).header(ApiAreas.HEADER, BOTH);
    }

    @Test
    public void theHeaderIsOnAnInvalidTokenRefusedBeforeJaxRs() {
        // proactive authentication refuses it before routing (AuthenticationFailureProblems)
        given().auth().oauth2("not-a-valid-token").get("/api/v2/capabilities").then().statusCode(401)
                .body("type", equalTo(ProblemType.NOT_AUTHENTICATED.type())).header(ApiAreas.HEADER, BOTH);
    }

    @Test
    public void theHeaderIsOnAnUnknownRoute() {
        given().get("/api/v2/no-such-resource").then().statusCode(404).header(ApiAreas.HEADER, BOTH);
    }

    @Test
    public void theHeaderIsOnAWrongMethod() {
        given().delete("/api/v2/capabilities").then().statusCode(405).header(ApiAreas.HEADER, BOTH);
    }

    @Test
    public void v1AndOtherPathsDoNotGetTheHeader() {
        given().get("/api/v1/helloworld").then().header(ApiAreas.HEADER, nullValue());
        given().get("/q/health/live").then().statusCode(200).header(ApiAreas.HEADER, nullValue());
    }

    // ------------------------------------------------------------------ health and background work

    @Test
    public void healthReadinessIsTheDatabaseAndLivenessIsTheProcess() {
        AreaSwitchSupport.assertHealth(true);
    }

    @Test
    public void theOptimizationStatusConsumerRuns() {
        // the control for DataAreaOnlyTest, which turns it off
        assertTrue(channels.getIncomingNames().contains("subscriber-opt-status"), channels.getIncomingNames().toString());
    }
}
