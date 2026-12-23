package org.vcell.restq.v2.meta;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.equalTo;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.nio.file.Path;
import java.sql.SQLException;
import java.util.List;
import java.util.stream.Stream;

import cbit.vcell.resource.PropertyLoader;
import com.atlassian.oai.validator.OpenApiInteractionValidator;
import com.atlassian.oai.validator.restassured.OpenApiValidationFilter;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.keycloak.client.KeycloakTestClient;
import io.restassured.http.ContentType;
import io.restassured.response.Response;
import io.restassured.specification.RequestSpecification;
import jakarta.inject.Inject;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.vcell.api.dto.problem.Problem;
import org.vcell.api.dto.problem.ProblemType;
import org.vcell.restclient.ApiException;
import org.vcell.restq.TestEndpointUtils;
import org.vcell.restq.TestEndpointUtils.TestOIDCUsers;
import org.vcell.restq.config.CDIVCellConfigProvider;
import org.vcell.restq.db.AgroalConnectionFactory;
import org.vcell.util.DataAccessException;

/**
 * HTTP-level tests of {@code GET /api/v2/capabilities} (docs/api-style-guide.md §3.1): the access matrix and
 * the answer, with every request and response validated against the committed spec, tools/openapi.yaml
 * (§3.1.4). The endpoint takes no input, so there is no 400 or 404 case.
 */
@QuarkusTest
public class CapabilitiesResourceTest {

    static final String PATH = "/api/v2/capabilities";

    static final OpenApiValidationFilter MATCHES_THE_SPEC = new OpenApiValidationFilter(
            OpenApiInteractionValidator.createForSpecificationUrl(Path.of("../tools/openapi.yaml").toAbsolutePath().toString())
                    .build());

    @ConfigProperty(name = "quarkus.http.test-port")
    Integer testPort;

    @Inject
    AgroalConnectionFactory agroalConnectionFactory;

    final KeycloakTestClient keycloakClient = new KeycloakTestClient();

    @BeforeAll
    public static void setupConfig() {
        PropertyLoader.setConfigProvider(new CDIVCellConfigProvider());
    }

    /** Also before: a mapping left by another test class would make mapUser refuse to remap alice. */
    @BeforeEach
    @AfterEach
    public void cleanup() throws SQLException, DataAccessException {
        TestEndpointUtils.removeAllMappings(agroalConnectionFactory);
    }

    // ------------------------------------------------------------------ callers

    enum Caller { ANONYMOUS, INVALID_TOKEN, UNLINKED_LOGIN, LINKED_USER }

    private RequestSpecification as(Caller caller) throws ApiException {
        RequestSpecification spec = given().filter(MATCHES_THE_SPEC);
        return switch (caller) {
            case ANONYMOUS -> spec;
            case INVALID_TOKEN -> spec.auth().oauth2("not-a-valid-token");
            case UNLINKED_LOGIN -> spec.auth().oauth2(keycloakClient.getAccessToken(TestOIDCUsers.bob.name()));
            case LINKED_USER -> {
                TestEndpointUtils.mapApiClientToNagios(TestEndpointUtils.createAuthenticatedAPIClient(keycloakClient, testPort, TestOIDCUsers.alice));
                yield spec.auth().oauth2(keycloakClient.getAccessToken(TestOIDCUsers.alice.name()));
            }
        };
    }

    // ------------------------------------------------------------------ the access matrix (§3.1.2, §10.3)

    static Stream<Arguments> accessMatrix() {
        return Stream.of(
                Arguments.of(Caller.ANONYMOUS, 200, null),
                Arguments.of(Caller.INVALID_TOKEN, 401, ProblemType.NOT_AUTHENTICATED),
                Arguments.of(Caller.UNLINKED_LOGIN, 200, null),
                Arguments.of(Caller.LINKED_USER, 200, null));
        // "another user", "owner": the endpoint names no object. "admin": no role is consulted, and alice's
        // token carries Keycloak's admin role, so LINKED_USER covers it.
    }

    @ParameterizedTest(name = "{0} -> {1}")
    @MethodSource("accessMatrix")
    public void accessMatrix(Caller caller, int status, ProblemType problem) throws ApiException {
        Response response = as(caller).get(PATH);
        response.then().statusCode(status);
        if (problem != null) {
            response.then().contentType(Problem.MEDIA_TYPE).body("type", equalTo(problem.type())).body("status", equalTo(status));
        }
    }

    // ------------------------------------------------------------------ the answer

    @Test
    public void reportsTheConfiguredVersionTheCoreAreaAndItsFeatureGroups() throws ApiException {
        as(Caller.ANONYMOUS).get(PATH).then().statusCode(200).contentType(ContentType.JSON)
                .body("serverVersion", equalTo("8.0.0"))    // %test.vcell.softwareVersion
                .body("areas", equalTo(List.of("core", "data")))    // vcell.api.areas default
                .body("featureGroups", equalTo(List.of("data.dataset-info", "data.exports", "data.fenics-bundle", "data.field-data", "data.field-values", "data.mesh", "data.nonspatial", "data.particles", "data.post-processing", "data.time-series", "data.vtu", "dictionary.reactions", "dictionary.species", "documents.access", "documents.curation",
                        "documents.geometries", "documents.references", "documents.version-names", "simulations.runs", "support.error-reports", "users.me", "users.preferences")));
    }

    @Test
    public void theAnswerDoesNotDependOnTheCaller() throws ApiException {
        String anonymous = as(Caller.ANONYMOUS).get(PATH).then().statusCode(200).extract().asString();
        String user = as(Caller.LINKED_USER).get(PATH).then().statusCode(200).extract().asString();
        assertEquals(anonymous, user);
    }

    @Test
    public void theAnswerIsNotCached() throws ApiException {
        as(Caller.ANONYMOUS).get(PATH).then().statusCode(200).header("Cache-Control", containsString("no-cache"));
    }
}
