package org.vcell.restq.v2.events;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.notNullValue;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.nio.file.Path;
import java.sql.Connection;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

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
import org.vcell.api.dto.problem.FieldError;
import org.vcell.api.dto.problem.Problem;
import org.vcell.api.dto.problem.ProblemType;
import org.vcell.restclient.ApiException;
import org.vcell.restq.TestEndpointUtils;
import org.vcell.restq.TestEndpointUtils.TestOIDCUsers;
import org.vcell.restq.config.CDIVCellConfigProvider;
import org.vcell.restq.db.AgroalConnectionFactory;

/**
 * HTTP-level tests of the announcement (docs/api-v2-run-control-design.md §2.1 #10, #11; §2.4 rows 10, 11):
 * {@code GET /api/v2/announcement} for everyone, anonymous callers included; {@code PUT} and {@code DELETE
 * /api/v2/admin/announcement} for administrators only, decided from the database and never from the token; create,
 * replace and delete, each with an {@code announcement} event every user receives; validation. Responses are validated
 * against tools/openapi.yaml.
 *
 * <p>Callers: bob linked to Administrator (an administrator in the database; his token has only Keycloak's user role),
 * alice linked to vcellNagios (not an administrator; her token carries Keycloak's admin role).
 */
@QuarkusTest
public class AnnouncementResourceTest {

    static final String PUBLIC = "/api/v2/announcement";
    static final String ADMIN_PATH = "/api/v2/admin/announcement";
    static final String EVENTS = "/api/v2/users/me/events";

    static final OpenApiValidationFilter RESPONSES_MATCH_THE_SPEC = new OpenApiValidationFilter(
            OpenApiInteractionValidator.createForSpecificationUrl(Path.of("../tools/openapi.yaml").toAbsolutePath().toString())
                    .withLevelResolver(LevelResolver.create().withLevel("validation.request", ValidationReport.Level.IGNORE).build())
                    .build());

    @ConfigProperty(name = "quarkus.http.test-port")
    Integer testPort;

    @Inject
    AgroalConnectionFactory agroalConnectionFactory;

    @Inject
    EventsService eventsService;

    final KeycloakTestClient keycloakClient = new KeycloakTestClient();

    /** This site's id (PropertyLoader's vcell.server.id), set as the other v2 tests set it, and restored. */
    static String previousServerID;

    @BeforeAll
    public static void setupConfig() {
        PropertyLoader.setConfigProvider(new CDIVCellConfigProvider());
        previousServerID = PropertyLoader.getProperty(PropertyLoader.vcellServerIDProperty, null);
        PropertyLoader.setProperty(PropertyLoader.vcellServerIDProperty, "TEST2");
    }

    @org.junit.jupiter.api.AfterAll
    public static void restoreConfig() {
        if (previousServerID != null) {
            PropertyLoader.setProperty(PropertyLoader.vcellServerIDProperty, previousServerID);
        }
    }

    @BeforeEach
    public void setup() throws Exception {
        TestEndpointUtils.removeAllMappings(agroalConnectionFactory);
        sql("DELETE FROM vc_announcement");
        sql("DELETE FROM vc_eventlog");
    }

    @AfterEach
    public void cleanup() throws Exception {
        setup();
    }

    void sql(String statement) throws Exception {
        Connection con = agroalConnectionFactory.getConnection(new Object());
        try {
            con.prepareStatement(statement).executeUpdate();
            con.commit();
        } finally {
            con.close();
        }
    }

    enum Caller { ANONYMOUS, INVALID_TOKEN, UNLINKED_LOGIN, NON_ADMIN, ADMIN }

    RequestSpecification as(Caller caller) throws ApiException {
        RequestSpecification spec = given().filter(RESPONSES_MATCH_THE_SPEC);
        return switch (caller) {
            case ANONYMOUS -> spec;
            case INVALID_TOKEN -> spec.auth().oauth2("not-a-valid-token");
            case UNLINKED_LOGIN -> spec.auth().oauth2(keycloakClient.getAccessToken(TestOIDCUsers.bob.name()));
            case NON_ADMIN -> {
                TestEndpointUtils.mapApiClientToNagios(TestEndpointUtils.createAuthenticatedAPIClient(keycloakClient, testPort, TestOIDCUsers.alice));
                yield spec.auth().oauth2(keycloakClient.getAccessToken(TestOIDCUsers.alice.name()));
            }
            case ADMIN -> {
                TestEndpointUtils.mapApiClientToAdmin(TestEndpointUtils.createAuthenticatedAPIClient(keycloakClient, testPort, TestOIDCUsers.bob));
                yield spec.auth().oauth2(keycloakClient.getAccessToken(TestOIDCUsers.bob.name()));
            }
        };
    }

    Response put(Caller caller, String message) throws ApiException {
        return as(caller).contentType(ContentType.JSON).body(message == null ? Map.of() : Map.of("message", message)).put(ADMIN_PATH);
    }

    static void assertProblem(Response r, int status, ProblemType type) {
        r.then().statusCode(status).contentType(Problem.MEDIA_TYPE).body("type", equalTo(type.type())).body("status", equalTo(status));
    }

    // ------------------------------------------------------------------ access matrix (design §2.4 rows 10, 11)

    static Stream<Arguments> changeMatrix() {
        return Stream.of(
                Arguments.of(Caller.ANONYMOUS, 401, ProblemType.NOT_AUTHENTICATED),
                Arguments.of(Caller.INVALID_TOKEN, 401, ProblemType.NOT_AUTHENTICATED),
                Arguments.of(Caller.UNLINKED_LOGIN, 403, ProblemType.ACCOUNT_NOT_LINKED),
                Arguments.of(Caller.NON_ADMIN, 403, ProblemType.FORBIDDEN),
                Arguments.of(Caller.ADMIN, 200, null));
    }

    /**
     * Only an administrator in VCell's database may change the announcement; alice's token carries Keycloak's admin role
     * and is still refused. Negative control (recorded in the PR): with the admin check removed, NON_ADMIN's PUT answers
     * 200 and this test fails.
     */
    @ParameterizedTest(name = "PUT {0} -> {1}")
    @MethodSource("changeMatrix")
    public void onlyAnAdministratorMayReplaceIt(Caller caller, int status, ProblemType problem) throws Exception {
        Response r = put(caller, "maintenance");
        if (problem != null) {
            assertProblem(r, status, problem);
            as(Caller.ANONYMOUS).get(PUBLIC).then().statusCode(404);   // nothing was stored
        } else {
            r.then().statusCode(200).body("message", equalTo("maintenance"));
        }
    }

    @ParameterizedTest(name = "DELETE {0} -> {1}")
    @MethodSource("changeMatrix")
    public void onlyAnAdministratorMayDeleteIt(Caller caller, int status, ProblemType problem) throws Exception {
        put(Caller.ADMIN, "stays unless an administrator deletes it").then().statusCode(200);
        TestEndpointUtils.removeAllMappings(agroalConnectionFactory);   // bob is the unlinked login again
        Response r = as(caller).delete(ADMIN_PATH);
        if (problem != null) {
            assertProblem(r, status, problem);
            as(Caller.ANONYMOUS).get(PUBLIC).then().statusCode(200);
        } else {
            r.then().statusCode(204);
            as(Caller.ANONYMOUS).get(PUBLIC).then().statusCode(404);
        }
    }

    static Stream<Arguments> readers() {
        return Stream.of(Arguments.of(Caller.ANONYMOUS), Arguments.of(Caller.UNLINKED_LOGIN), Arguments.of(Caller.NON_ADMIN),
                Arguments.of(Caller.ADMIN));
    }

    /** Everyone reads it, anonymous callers included (design §2.4 row 10). */
    @ParameterizedTest(name = "GET {0}")
    @MethodSource("readers")
    public void everyoneReadsIt(Caller caller) throws Exception {
        assertProblem(as(caller).get(PUBLIC), 404, ProblemType.NOT_FOUND);
        put(Caller.ADMIN, "hello everyone").then().statusCode(200);
        as(caller).get(PUBLIC).then().statusCode(200).body("message", equalTo("hello everyone")).body("updatedAt", notNullValue());
    }

    @Test
    public void anInvalidTokenOnThePublicReadIs401() throws Exception {
        assertProblem(as(Caller.INVALID_TOKEN).get(PUBLIC), 401, ProblemType.NOT_AUTHENTICATED);
    }

    // ------------------------------------------------------------------ create, replace, delete, with events

    @Test
    public void createReplaceDeleteEachWithAnEventForEveryUser() throws Exception {
        // each user starts at the head
        String nagiosCursor = as(Caller.NON_ADMIN).get(EVENTS).then().statusCode(200).extract().path("nextCursor");
        String adminCursor = as(Caller.ADMIN).get(EVENTS).then().statusCode(200).extract().path("nextCursor");

        put(Caller.ADMIN, "first").then().statusCode(200).body("message", equalTo("first"));
        put(Caller.ADMIN, "second, with \"quotes\"\nand a line").then().statusCode(200);
        as(Caller.ANONYMOUS).get(PUBLIC).then().statusCode(200).body("message", equalTo("second, with \"quotes\"\nand a line"));
        as(Caller.ADMIN).delete(ADMIN_PATH).then().statusCode(204);
        as(Caller.ANONYMOUS).get(PUBLIC).then().statusCode(404);
        as(Caller.ADMIN).delete(ADMIN_PATH).then().statusCode(204);   // nothing to delete: no change, no event

        sql("UPDATE vc_eventlog SET insertDate = insertDate - interval '1 minute'");   // past the settle window
        for (String cursor : List.of(nagiosCursor, adminCursor)) {
            Caller caller = cursor == nagiosCursor ? Caller.NON_ADMIN : Caller.ADMIN;
            Response r = as(caller).queryParam("after", cursor).get(EVENTS).then().statusCode(200).extract().response();
            List<Map<String, Object>> items = r.jsonPath().getList("items");
            assertEquals(3, items.size(), caller + ": " + items);
            for (Map<String, Object> item : items) {
                assertEquals("announcement", item.get("type"));
            }
            assertEquals("first", items.get(0).get("message"));
            assertEquals("second, with \"quotes\"\nand a line", items.get(1).get("message"));
            assertEquals(null, items.get(2).get("message"), "cleared");
        }
    }

    @Test
    public void aReplacingPutTakesWhatGetReturnsAndIgnoresUpdatedAt() throws Exception {
        Response r = as(Caller.ADMIN).contentType(ContentType.JSON)
                .body(Map.of("message", "x", "updatedAt", "1999-01-01T00:00:00Z")).put(ADMIN_PATH);
        r.then().statusCode(200);
        Instant stored = Instant.parse(r.path("updatedAt"));
        assertEquals(true, stored.isAfter(Instant.parse("2020-01-01T00:00:00Z")), "set by the server: " + stored);
    }

    // ------------------------------------------------------------------ validation

    @Test
    public void anInvalidMessageIs400AndNothingIsStored() throws Exception {
        for (Object[] c : new Object[][]{
                {null, FieldError.REQUIRED}, {"", FieldError.REQUIRED}, {"   ", FieldError.REQUIRED},
                {"x".repeat(1001), FieldError.TOO_LONG}, {"bell\u0007", FieldError.INVALID_VALUE},
                // within 1,000 characters but over 4,000 bytes as stored (ASCII-escaped for the Windows-1252
                // database): 700 arrows are 4,200; refused as too-long, not a server error
                {"→".repeat(700), FieldError.TOO_LONG}}) {
            Response r = put(Caller.ADMIN, (String) c[0]);
            assertProblem(r, 400, ProblemType.VALIDATION_FAILED);
            r.then().body("errors[0].field", equalTo("message")).body("errors[0].code", equalTo(c[1]));
        }
        as(Caller.ANONYMOUS).get(PUBLIC).then().statusCode(404);
        put(Caller.ADMIN, "x".repeat(1000)).then().statusCode(200);   // the longest ASCII message fits
        // characters outside Windows-1252 are stored escaped and come back as written
        String unicode = "maintenance → 5 ≥ 4 😀 C:\\path";
        put(Caller.ADMIN, unicode).then().statusCode(200).body("message", equalTo(unicode));
        as(Caller.ANONYMOUS).get(PUBLIC).then().statusCode(200).body("message", equalTo(unicode));
        // a non-administrator's invalid body is 403, not 400: the caller is checked first
        assertProblem(put(Caller.NON_ADMIN, ""), 403, ProblemType.FORBIDDEN);
        // the events they wrote are readable announcement events, with the message as written
        String cursor = eventsService.sealCursor(TestEndpointUtils.vcellNagiosUser.getID(), 0, Instant.now());
        sql("UPDATE vc_eventlog SET insertDate = insertDate - interval '1 minute'");
        as(Caller.NON_ADMIN).queryParam("after", cursor).get(EVENTS).then().statusCode(200)
                .body("items[0].message", equalTo("x".repeat(1000)))
                .body("items[1].message", equalTo(unicode));
    }
}
