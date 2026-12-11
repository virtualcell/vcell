package org.vcell.restq.v2.data;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;

import java.util.Map;

import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.QuarkusTestProfile;
import io.quarkus.test.junit.TestProfile;
import org.junit.jupiter.api.Test;
import org.vcell.api.dto.meta.Capabilities;
import org.vcell.api.dto.problem.ProblemType;

/**
 * {@code vcell.api.data.post-processing=false}: every post-processing endpoint answers {@code 404}, before any
 * resolution or storage read, and the capabilities do not list {@code data.post-processing}. The control is
 * {@link PostProcessingResourceTest}, where the same requests answer.
 */
@QuarkusTest
@TestProfile(PostProcessingSwitchedOffTest.Off.class)
public class PostProcessingSwitchedOffTest {

    public static class Off implements QuarkusTestProfile {
        @Override
        public Map<String, String> getConfigOverrides() {
            return Map.of(PostProcessingResource.SERVED_SETTING, "false");
        }
    }

    @Test
    public void theEndpointsAre404AndTheCapabilityIsNotListed() {
        String job = "/api/v2/data/simulations/301234567/jobs/0/post-processing";
        DatasetInfoResourceTest.assertProblem(given().get(job), 404, ProblemType.NOT_FOUND);
        DatasetInfoResourceTest.assertProblem(given().accept("application/json").get(job + "/images/fluor?timeIndex=0"),
                404, ProblemType.NOT_FOUND);
        DatasetInfoResourceTest.assertProblem(given().contentType("application/json").accept("application/json")
                .body("{\"variables\":[\"fluor\"],\"indices\":[[0]],\"fromTimeIndex\":0,\"toTimeIndex\":0}")
                .post(job + "/time-series/query"), 404, ProblemType.NOT_FOUND);
        // the body limit filter answers it before reading the body: over 64 KB, malformed or chunked, still 404
        DatasetInfoResourceTest.assertProblem(given().contentType("application/json").accept("application/json")
                .body("{not json").post(job + "/time-series/query"), 404, ProblemType.NOT_FOUND);
        String big = "{\"variables\":[\"fluor\"],\"indices\":[[" + "1,".repeat(40_000) + "1]],\"fromTimeIndex\":0,"
                + "\"toTimeIndex\":0}";
        DatasetInfoResourceTest.assertProblem(given().contentType("application/json").accept("application/json")
                .body(big).post(job + "/time-series/query"), 404, ProblemType.NOT_FOUND);
        given().get("/api/v2/capabilities").then().statusCode(200)
                .body("featureGroups", not(hasItem(Capabilities.FEATURE_DATA_POST_PROCESSING)))
                .body("featureGroups", hasItem(Capabilities.FEATURE_DATA_TIME_SERIES));
    }
}
