package org.vcell.restq.v2.users;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.hasKey;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.not;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.nio.file.Path;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import cbit.vcell.modeldb.DatabaseServerImpl;
import cbit.vcell.resource.PropertyLoader;
import com.atlassian.oai.validator.OpenApiInteractionValidator;
import com.atlassian.oai.validator.report.LevelResolver;
import com.atlassian.oai.validator.report.ValidationReport;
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
import org.vcell.restq.telemetry.RequestLogFilter;
import org.vcell.util.DataAccessException;
import org.vcell.util.Preference;

/**
 * HTTP-level tests of {@code GET} and {@code PUT /api/v2/users/me/preferences} (docs/api-style-guide.md §3.1):
 * the access matrix, the error cases with their stable problem types, and every response validated against
 * the committed spec, tools/openapi.yaml (§3.1.4).
 */
@QuarkusTest
public class PreferencesResourceTest {

    static final String PATH = "/api/v2/users/me/preferences";
    static final String SOME_PREFERENCES = "{\"preferences\":[{\"key\":\"WARN3\",\"value\":\"true\"},{\"key\":\"GEN_PREF1\",\"value\":\"it's\"}]}";

    /** Responses only: several tests send requests that are invalid on purpose. */
    static final OpenApiValidationFilter RESPONSES_MATCH_THE_SPEC = new OpenApiValidationFilter(
            OpenApiInteractionValidator.createForSpecificationUrl(Path.of("../tools/openapi.yaml").toAbsolutePath().toString())
                    .withLevelResolver(LevelResolver.create().withLevel("validation.request", ValidationReport.Level.IGNORE).build())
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
        Connection connection = agroalConnectionFactory.getConnection(new Object());
        connection.prepareStatement("DELETE FROM vc_userpref").execute();
        connection.commit();
        connection.close();
    }

    // ------------------------------------------------------------------ callers

    enum Caller { ANONYMOUS, INVALID_TOKEN, UNLINKED_LOGIN, LINKED_USER }

    private RequestSpecification as(Caller caller) throws ApiException {
        RequestSpecification spec = given().filter(RESPONSES_MATCH_THE_SPEC);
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

    private RequestSpecification asAlice() throws ApiException {
        return as(Caller.LINKED_USER);
    }

    // ------------------------------------------------------------------ the access matrix (§3.1.2, §10.3)

    static Stream<Arguments> accessMatrix() {
        return Stream.of(
                Arguments.of(Caller.ANONYMOUS, "GET", 401, ProblemType.NOT_AUTHENTICATED),
                Arguments.of(Caller.ANONYMOUS, "PUT", 401, ProblemType.NOT_AUTHENTICATED),
                Arguments.of(Caller.INVALID_TOKEN, "GET", 401, ProblemType.NOT_AUTHENTICATED),
                Arguments.of(Caller.INVALID_TOKEN, "PUT", 401, ProblemType.NOT_AUTHENTICATED),
                Arguments.of(Caller.UNLINKED_LOGIN, "GET", 403, ProblemType.ACCOUNT_NOT_LINKED),
                Arguments.of(Caller.UNLINKED_LOGIN, "PUT", 403, ProblemType.ACCOUNT_NOT_LINKED),
                Arguments.of(Caller.LINKED_USER, "GET", 200, null),
                Arguments.of(Caller.LINKED_USER, "PUT", 200, null));
        // "another user" has no row: the path names no user, so no caller can address someone else's
        // preferences; anotherUsersPreferencesAreNeverVisible checks the isolation instead. "admin": no role
        // is consulted (an admin reads only their own), and alice's token carries Keycloak's admin role.
    }

    @ParameterizedTest(name = "{0} {1} -> {2}")
    @MethodSource("accessMatrix")
    public void accessMatrix(Caller caller, String method, int status, ProblemType problem) throws ApiException {
        RequestSpecification request = as(caller);
        Response response = method.equals("GET")
                ? request.get(PATH)
                : request.contentType(ContentType.JSON).body(SOME_PREFERENCES).put(PATH);
        response.then().statusCode(status);
        if (problem != null) {
            response.then().contentType(Problem.MEDIA_TYPE).body("type", equalTo(problem.type())).body("status", equalTo(status));
        }
    }

    @Test
    public void anotherUsersPreferencesAreNeverVisible() throws ApiException {
        asAlice().contentType(ContentType.JSON).body(SOME_PREFERENCES).put(PATH).then().statusCode(200);
        TestEndpointUtils.mapApiClientToAdmin(TestEndpointUtils.createAuthenticatedAPIClient(keycloakClient, testPort, TestOIDCUsers.bob));
        String bob = keycloakClient.getAccessToken(TestOIDCUsers.bob.name());

        given().filter(RESPONSES_MATCH_THE_SPEC).auth().oauth2(bob).get(PATH).then().statusCode(200).body("preferences", hasSize(0));
        given().filter(RESPONSES_MATCH_THE_SPEC).auth().oauth2(bob).contentType(ContentType.JSON)
                .body("{\"preferences\":[{\"key\":\"WARN1\",\"value\":\"bob\"}]}").put(PATH).then().statusCode(200);

        asAlice().get(PATH).then().statusCode(200).body("preferences.key", equalTo(List.of("GEN_PREF1", "WARN3")));
    }

    // ------------------------------------------------------------------ normal behaviour

    @Test
    public void aUserWithNoPreferencesGetsAnEmptyList() throws ApiException {
        asAlice().get(PATH).then().statusCode(200).contentType(ContentType.JSON).body("preferences", hasSize(0));
    }

    @Test
    public void replaceStoresTheSetAndReturnsItSortedByKey() throws ApiException {
        asAlice().contentType(ContentType.JSON).body(SOME_PREFERENCES).put(PATH).then().statusCode(200)
                .body("preferences.key", equalTo(List.of("GEN_PREF1", "WARN3")))
                .body("preferences.value", equalTo(List.of("it's", "true")));
        asAlice().get(PATH).then().statusCode(200).body("preferences.key", equalTo(List.of("GEN_PREF1", "WARN3")));
    }

    @Test
    public void replaceRemovesPreferencesNotSent() throws ApiException {
        asAlice().contentType(ContentType.JSON).body(SOME_PREFERENCES).put(PATH).then().statusCode(200);
        asAlice().contentType(ContentType.JSON).body("{\"preferences\":[{\"key\":\"WARN3\",\"value\":\"false\"}]}").put(PATH)
                .then().statusCode(200);
        asAlice().get(PATH).then().statusCode(200)
                .body("preferences.key", equalTo(List.of("WARN3"))).body("preferences.value", equalTo(List.of("false")));
    }

    @Test
    public void anEmptyListRemovesAllPreferences() throws ApiException {
        asAlice().contentType(ContentType.JSON).body(SOME_PREFERENCES).put(PATH).then().statusCode(200);
        asAlice().contentType(ContentType.JSON).body("{\"preferences\":[]}").put(PATH).then().statusCode(200).body("preferences", hasSize(0));
    }

    @Test
    public void theV2EndpointAndTheLegacyRpcHandlerShareTheSameRows() throws ApiException, DataAccessException {
        // the desktop falls back to the RPC method; both paths must see the same preferences
        DatabaseServerImpl rpcHandler = new DatabaseServerImpl(agroalConnectionFactory, agroalConnectionFactory.getKeyFactory());
        asAlice().get(PATH).then().statusCode(200);   // maps alice to vcellNagios
        rpcHandler.replacePreferences(TestEndpointUtils.vcellNagiosUser, new Preference[]{new Preference("WARN7", "saved by rpc")});
        asAlice().get(PATH).then().statusCode(200).body("preferences.value", equalTo(List.of("saved by rpc")));

        asAlice().contentType(ContentType.JSON).body(SOME_PREFERENCES).put(PATH).then().statusCode(200);
        Preference[] read = rpcHandler.getPreferences(TestEndpointUtils.vcellNagiosUser);
        assertEquals(2, read.length);
    }

    @Test
    public void errorsCarryTheRequestIdOfTheResponse() {
        Response response = given().filter(RESPONSES_MATCH_THE_SPEC).header(RequestLogFilter.REQUEST_ID_HEADER, "pref-test-0001").get(PATH);
        response.then().statusCode(401).body("requestId", equalTo("pref-test-0001")).body("instance", equalTo(PATH));
        assertEquals("pref-test-0001", response.getHeader(RequestLogFilter.REQUEST_ID_HEADER));
    }

    // ------------------------------------------------------------------ error cases (§3.1.3): status and type, not text

    private Response putAsAlice(String body) throws ApiException {
        return asAlice().contentType(ContentType.JSON).body(body).put(PATH);
    }

    @Test
    public void duplicateKeysAreAValidationFailure() throws ApiException {
        putAsAlice("{\"preferences\":[{\"key\":\"a\",\"value\":\"1\"},{\"key\":\"a\",\"value\":\"2\"}]}").then()
                .statusCode(400).contentType(Problem.MEDIA_TYPE)
                .body("type", equalTo(ProblemType.VALIDATION_FAILED.type()))
                .body("errors[0].field", equalTo("preferences[1].key")).body("errors[0].code", equalTo("duplicate"));
    }

    @Test
    public void aValueTooLongAsStoredIsAValidationFailure() throws ApiException {
        String quotes = "'".repeat(700);   // 700 characters, 4200 once stored
        putAsAlice("{\"preferences\":[{\"key\":\"a\",\"value\":\"" + quotes + "\"}]}").then()
                .statusCode(400).body("type", equalTo(ProblemType.VALIDATION_FAILED.type()))
                .body("errors[0].field", equalTo("preferences[0].value")).body("errors[0].code", equalTo("too-long"));
    }

    @Test
    public void aMissingListIsAValidationFailure() throws ApiException {
        putAsAlice("{}").then().statusCode(400)
                .body("type", equalTo(ProblemType.VALIDATION_FAILED.type()))
                .body("errors[0].field", equalTo("preferences")).body("errors[0].code", equalTo("required"));
    }

    @Test
    public void anEmptyValueIsAValidationFailure() throws ApiException {
        putAsAlice("{\"preferences\":[{\"key\":\"a\",\"value\":\"\"}]}").then().statusCode(400)
                .body("errors[0].field", equalTo("preferences[0].value")).body("errors[0].code", equalTo("required"));
    }

    @Test
    public void anUnreadableBodyIsABadRequest() throws ApiException {
        putAsAlice("{\"preferences\":[").then().statusCode(400).contentType(Problem.MEDIA_TYPE)
                .body("type", equalTo(ProblemType.BAD_REQUEST.type()));
    }

    @Test
    public void moreThanFiveHundredPreferencesIsTooLarge() throws ApiException {
        List<String> entries = new ArrayList<>();
        for (int i = 0; i <= 500; i++) {
            entries.add("{\"key\":\"k" + i + "\",\"value\":\"v\"}");
        }
        putAsAlice("{\"preferences\":[" + String.join(",", entries) + "]}").then()
                .statusCode(413).contentType(Problem.MEDIA_TYPE).body("type", equalTo(ProblemType.REQUEST_TOO_LARGE.type()));
    }

    @Test
    public void aRefusedReplaceChangesNothing() throws ApiException {
        putAsAlice(SOME_PREFERENCES).then().statusCode(200);
        putAsAlice("{\"preferences\":[{\"key\":\"a\",\"value\":\"1\"},{\"key\":\"a\",\"value\":\"2\"}]}").then().statusCode(400);
        asAlice().get(PATH).then().statusCode(200).body("preferences.key", equalTo(List.of("GEN_PREF1", "WARN3")));
    }

    @Test
    public void aWrongMediaTypeIsAPlainHttpProblem() throws ApiException {
        asAlice().contentType(ContentType.TEXT).body("WARN3=true").put(PATH).then()
                .statusCode(415).contentType(Problem.MEDIA_TYPE)
                .body("type", equalTo(ProblemType.ABOUT_BLANK)).body("status", equalTo(415));
    }

    @Test
    public void v1ErrorsAreUnchanged() {
        // the v2 problem handling is scoped to /api/v2: a v1 error keeps v1's JSON body
        Response response = given().get("/api/v1/bioModel/999999999");
        assertEquals(false, String.valueOf(response.getContentType()).startsWith(Problem.MEDIA_TYPE), response.asString());
        response.then().body("$", not(hasKey("type")));
    }
}
