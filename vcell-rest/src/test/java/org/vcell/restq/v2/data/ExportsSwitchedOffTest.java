package org.vcell.restq.v2.data;

import static org.junit.jupiter.api.Assertions.assertEquals;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;

import java.util.Map;

import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.QuarkusTestProfile;
import io.quarkus.test.junit.TestProfile;
import io.quarkus.test.keycloak.client.KeycloakTestClient;
import org.junit.jupiter.api.Test;
import org.vcell.api.dto.meta.Capabilities;
import org.vcell.api.dto.problem.ProblemType;
import org.vcell.api.mapping.exports.ExportFormats;
import org.vcell.restq.TestEndpointUtils.TestOIDCUsers;

/**
 * {@code vcell.api.data.exports.enabled=false} (the deployed default): every export endpoint answers {@code 404}
 * (X1 before its body is read, whoever sends it), and the capabilities do not list {@code data.exports}. The control is
 * {@link ExportsResourceTest}, where the same requests are answered.
 */
@QuarkusTest
@TestProfile(ExportsSwitchedOffTest.Off.class)
public class ExportsSwitchedOffTest {

    public static class Off implements QuarkusTestProfile {
        @Override
        public Map<String, String> getConfigOverrides() {
            return Map.of(ExportJobsService.SERVED_SETTING, "false");
        }
    }

    final KeycloakTestClient keycloakClient = new KeycloakTestClient();

    @Test
    public void theEndpointsAre404AndTheCapabilityIsNotListed() {
        String token = keycloakClient.getAccessToken(TestOIDCUsers.bob.name());
        for (String path : ExportFormats.paths()) {
            // anonymous, signed in, malformed or over the body limit: 404, the body never read
            DatasetInfoResourceTest.assertProblem(given().contentType("application/json").body("{not json")
                    .post("/api/v2/data/exports/" + path), 404, ProblemType.NOT_FOUND);
            DatasetInfoResourceTest.assertProblem(given().auth().oauth2(token).contentType("application/json")
                    .body("x".repeat(300_000)).post("/api/v2/data/exports/" + path), 404, ProblemType.NOT_FOUND);
        }
        // NOT_SERVED, not the not-found any unknown job gets with the switch on
        io.restassured.response.Response status = given().auth().oauth2(token).get("/api/v2/data/exports/123");
        DatasetInfoResourceTest.assertProblem(status, 404, ProblemType.NOT_FOUND);
        assertEquals(ExportsResource.NOT_SERVED, status.jsonPath().getString("detail"));
        io.restassured.response.Response file = given().auth().oauth2(token).get("/api/v2/data/exports/123/file/a.zip");
        DatasetInfoResourceTest.assertProblem(file, 404, ProblemType.NOT_FOUND);
        assertEquals(ExportsResource.NOT_SERVED, file.jsonPath().getString("detail"));
        given().get("/api/v2/capabilities").then().statusCode(200)
                .body("featureGroups", not(hasItem(Capabilities.FEATURE_DATA_EXPORTS)))
                .body("featureGroups", hasItem(Capabilities.FEATURE_DATA_TIME_SERIES));
    }
}
