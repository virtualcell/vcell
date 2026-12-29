package org.vcell.restq.v2.meta;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.nullValue;

import java.nio.file.Path;

import com.atlassian.oai.validator.OpenApiInteractionValidator;
import com.atlassian.oai.validator.restassured.OpenApiValidationFilter;
import io.quarkus.test.junit.QuarkusTest;
import io.restassured.http.ContentType;
import org.junit.jupiter.api.Test;
import org.vcell.api.dto.problem.Problem;
import org.vcell.api.dto.problem.ProblemType;

/**
 * HTTP-level tests of {@code GET /api/v2/version} with the site settings unset (migration plan D-16, decision C):
 * anonymous, the defaults (no minimum, the server's version as current, vcell.org), briefly cacheable, and no desktop
 * refused while no minimum is set. Requests and responses are validated against tools/openapi.yaml. The settings set
 * are tested in {@link ClientVersionGateTest}.
 */
@QuarkusTest
public class VersionResourceTest {

    static final String PATH = "/api/v2/version";

    static final OpenApiValidationFilter MATCHES_THE_SPEC = new OpenApiValidationFilter(
            OpenApiInteractionValidator.createForSpecificationUrl(Path.of("../tools/openapi.yaml").toAbsolutePath().toString())
                    .build());

    @Test
    public void anonymousCallersGetTheDefaults() {
        given().filter(MATCHES_THE_SPEC).get(PATH).then().statusCode(200).contentType(ContentType.JSON)
                .body("serverVersion", equalTo("8.0.0"))            // %test.vcell.softwareVersion
                .body("minimumClientVersion", nullValue())          // unset: no minimum
                .body("minimumRecommendedClientVersion", nullValue())      // unset: no recommendation
                .body("currentClientVersion", equalTo("8.0.0"))     // unset: the server's version
                .body("downloadUrl", equalTo("https://vcell.org"));
    }

    @Test
    public void anInvalidTokenIsRefusedAsEverywhereOnV2() {
        given().filter(MATCHES_THE_SPEC).auth().oauth2("not-a-valid-token").get(PATH).then().statusCode(401)
                .contentType(Problem.MEDIA_TYPE).body("type", equalTo(ProblemType.NOT_AUTHENTICATED.type()));
    }

    @Test
    public void theAnswerIsCacheableBriefly() {
        given().get(PATH).then().statusCode(200).header("Cache-Control", equalTo("max-age=60"));
    }

    @Test
    public void withNoMinimumAnOldDesktopIsNotRefused() {
        // the negative control of ClientVersionGateTest's refusal: the same old desktop, on a site with no minimum
        given().filter(MATCHES_THE_SPEC).header("VCell-Client", "vcell-desktop").header("VCell-Client-Version", "Rel_Version_1.0.0_build_01")
                .get("/api/v2/capabilities").then().statusCode(200);
    }
}
