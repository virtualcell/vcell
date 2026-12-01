package org.vcell.restq.v2;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.nullValue;

import io.quarkus.test.junit.QuarkusTest;
import io.restassured.response.Response;
import org.junit.jupiter.api.Test;
import org.vcell.api.dto.problem.Problem;
import org.vcell.api.dto.problem.ProblemType;

/**
 * P5-10 (docs/api-v2-run-control-design.md §6.1; built with dataset-metadata design §8 step 6): a path under
 * {@code /api/v2} that no resource matches is {@code 404} with {@code type: about:blank}, the answer for "no such
 * endpoint", while an endpoint that exists answers a missing object with the catalogue's {@code not-found}. A client can
 * tell an absent endpoint (an older server) from an absent object.
 */
@QuarkusTest
public class NoRouteProblemTest {

    private static void assertAboutBlank404(Response response) {
        response.then().statusCode(404).contentType(Problem.MEDIA_TYPE)
                .body("type", equalTo(ProblemType.ABOUT_BLANK))
                .body("title", equalTo("Not Found"))
                .body("status", equalTo(404))
                .body("detail", nullValue())
                .header(ApiAreas.HEADER, equalTo("core,data"));
    }

    @Test
    public void anUnknownCorePathIsAboutBlank() {
        assertAboutBlank404(given().get("/api/v2/no-such-resource"));
        assertAboutBlank404(given().get("/api/v2"));
    }

    @Test
    public void anUnknownDataPathIsAboutBlank() {
        assertAboutBlank404(given().get("/api/v2/data/no-such-resource"));
    }

    @Test
    public void aPathBesideAnExistingEndpointIsAboutBlank() {
        // a resource class matches the prefix, no method matches the rest
        assertAboutBlank404(given().get("/api/v2/data/simulations/1/jobs/0/info/more"));
        assertAboutBlank404(given().get("/api/v2/simulations/1/no-such-thing"));
    }

    @Test
    public void aMissingSimulationIsStillNotFound() {
        for (String path : new String[]{"/api/v2/data/simulations/999999999/jobs/0/info",
                "/api/v2/simulations/999999999/run-status"}) {
            given().get(path).then().statusCode(404).contentType(Problem.MEDIA_TYPE)
                    .body("type", equalTo(ProblemType.NOT_FOUND.type()));
        }
    }
}
