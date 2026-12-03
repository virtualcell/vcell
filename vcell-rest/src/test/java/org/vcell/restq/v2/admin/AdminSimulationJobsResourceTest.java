package org.vcell.restq.v2.admin;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.equalTo;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.nio.file.Path;
import java.sql.Connection;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import cbit.vcell.resource.PropertyLoader;
import cbit.vcell.server.SimulationJobStatus.SchedulerStatus;
import com.atlassian.oai.validator.OpenApiInteractionValidator;
import com.atlassian.oai.validator.report.LevelResolver;
import com.atlassian.oai.validator.report.ValidationReport;
import com.atlassian.oai.validator.restassured.OpenApiValidationFilter;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.keycloak.client.KeycloakTestClient;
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
import org.vcell.restq.v2.simulations.SimulationJobRows;

/**
 * HTTP-level tests of {@code GET /api/v2/admin/simulation-jobs} (docs/api-style-guide.md §3.1;
 * docs/api-v2-run-control-design.md §2.4 row 8, §2.6): administrators only, decided from the database's special users
 * and never from the token; every user's jobs with the owner's name; the admin-only filters; paging; validation.
 * Responses are validated against tools/openapi.yaml. Test data: {@link SimulationJobRows} (whole-day submit dates,
 * from when PostgreSQL dropped the job table's time of day; it keeps it since #2409, the other tables still lose it,
 * #2310).
 */
@QuarkusTest
public class AdminSimulationJobsResourceTest {

    static final String PATH = "/api/v2/admin/simulation-jobs";
    /** A special-users row this test adds and removes: makes vcellNagios an administrator. */
    static final long TEMPORARY_ADMIN_ROW = 990001L;
    /** Keys of the VCell users this test creates and deletes (above the seeded users, below the key sequence). */
    static final long TEMPORARY_USER_BASE = 980000L;

    static final OpenApiValidationFilter RESPONSES_MATCH_THE_SPEC = new OpenApiValidationFilter(
            OpenApiInteractionValidator.createForSpecificationUrl(Path.of("../tools/openapi.yaml").toAbsolutePath().toString())
                    .withLevelResolver(LevelResolver.create().withLevel("validation.request", ValidationReport.Level.IGNORE).build())
                    .build());

    @ConfigProperty(name = "quarkus.http.test-port")
    Integer testPort;

    @Inject
    AgroalConnectionFactory agroalConnectionFactory;

    final KeycloakTestClient keycloakClient = new KeycloakTestClient();

    SimulationJobRows rows;

    @BeforeAll
    public static void setupConfig() {
        PropertyLoader.setConfigProvider(new CDIVCellConfigProvider());
    }

    @BeforeEach
    public void createJobs() throws Exception {
        TestEndpointUtils.removeAllMappings(agroalConnectionFactory);
        SimulationJobRows.clear(agroalConnectionFactory);
        removeTemporaryAdmin();
        rows = new SimulationJobRows(agroalConnectionFactory).create();
    }

    @AfterEach
    public void cleanup() throws Exception {
        TestEndpointUtils.removeAllMappings(agroalConnectionFactory);
        SimulationJobRows.clear(agroalConnectionFactory);
        removeTemporaryAdmin();
    }

    /**
     * ADMIN is bob linked to Administrator, an administrator in the database, whose token has only Keycloak's user
     * role. NON_ADMIN is alice linked to vcellNagios, not an administrator, whose token carries Keycloak's admin role.
     */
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

    static List<String> jobs(Response response) {
        List<String> ids = new ArrayList<>();
        List<Map<String, Object>> items = response.jsonPath().getList("items");
        for (Map<String, Object> item : items) {
            ids.add(item.get("simulationId") + "/" + item.get("taskId") + "/" + item.get("jobIndex"));
        }
        return ids;
    }

    /** Every job, newest first: DAY3 (in reverse insert order), DAY2, DAY1. */
    List<String> allJobsNewestFirst() {
        String n = rows.nagiosSim.toString();
        return List.of(rows.randomSim + "/16/0", n + "/48/2", n + "/48/1", n + "/48/0", rows.adminSim + "/16/0", n + "/32/0", n + "/16/0");
    }

    // ------------------------------------------------------------------ the access matrix (§3.1.2; design §2.4 row 8)

    static Stream<Arguments> accessMatrix() {
        return Stream.of(
                Arguments.of(Caller.ANONYMOUS, 401, ProblemType.NOT_AUTHENTICATED),
                Arguments.of(Caller.INVALID_TOKEN, 401, ProblemType.NOT_AUTHENTICATED),
                Arguments.of(Caller.UNLINKED_LOGIN, 403, ProblemType.ACCOUNT_NOT_LINKED),
                Arguments.of(Caller.NON_ADMIN, 403, ProblemType.FORBIDDEN),
                Arguments.of(Caller.ADMIN, 200, null));
        // the design's other columns (owner, group member, other user) are all a non-administrator: NON_ADMIN owns
        // five of the jobs and is still refused.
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

    @Test
    public void theAdministratorRoleComesFromTheDatabaseNotTheToken() throws Exception {
        // alice's token carries Keycloak's admin role; linked to vcellNagios, who is not an admin in the database: 403
        as(Caller.NON_ADMIN).get(PATH).then().statusCode(403).body("type", equalTo(ProblemType.FORBIDDEN.type()));

        // the same token, linked to a new VCell user who is listed in admins: 200. The admin check is
        // AccessPolicy.isAdmin, cached per user for its TTL (60 s), so a user no request has checked yet is used: the
        // answer can only have come from this test's database row.
        long key = TEMPORARY_USER_BASE + (System.nanoTime() & 0xffff);
        String userid = "jobq_admin_" + key;
        Connection con = agroalConnectionFactory.getConnection(new Object());
        try {
            con.prepareStatement("INSERT INTO vc_userinfo (id, userid, password, email, firstname, notify, insertDate, digestpw)"
                    + " SELECT " + key + ", '" + userid + "', password, email, firstname, notify, insertDate, digestpw"
                    + " FROM vc_userinfo WHERE id = 5").executeUpdate();
            con.commit();
        } finally {
            con.close();
        }
        try {
            TestEndpointUtils.removeAllMappings(agroalConnectionFactory);
            String token = keycloakClient.getAccessToken(TestOIDCUsers.alice.name());
            com.fasterxml.jackson.databind.JsonNode claims = new com.fasterxml.jackson.databind.ObjectMapper().readTree(
                    java.util.Base64.getUrlDecoder().decode(token.split("\\.")[1]));
            new cbit.vcell.modeldb.AdminDBTopLevel(agroalConnectionFactory).setUserIdentityFromIdentityProvider(
                    new org.vcell.util.document.User(userid, new org.vcell.util.document.KeyValue(Long.toString(key))),
                    claims.get("sub").asText(), claims.get("iss").asText(), true);
            addTemporaryAdmin(Long.toString(key));
            given().filter(RESPONSES_MATCH_THE_SPEC).auth().oauth2(token).get(PATH).then().statusCode(200);
        } finally {
            removeTemporaryAdmin();
            TestEndpointUtils.removeAllMappings(agroalConnectionFactory);
            Connection c = agroalConnectionFactory.getConnection(new Object());
            try {
                c.prepareStatement("DELETE FROM vc_userinfo WHERE id = " + key).executeUpdate();
                c.commit();
            } finally {
                c.close();
            }
        }
    }

    // ------------------------------------------------------------------ what administrators see

    @Test
    public void anAdministratorSeesEveryUsersJobsWithTheOwnersName() throws ApiException {
        Response response = as(Caller.ADMIN).get(PATH);
        response.then().statusCode(200).body("nextCursor", equalTo(null));
        assertEquals(allJobsNewestFirst(), jobs(response));
        List<String> owners = response.jsonPath().getList("items.ownerName");
        assertEquals(List.of("randomUser", "vcellNagios", "vcellNagios", "vcellNagios", "Administrator", "vcellNagios", "vcellNagios"), owners);
        response.then().body("items[0].document.mathModelName", equalTo(rows.randomMathModelName))
                .body("items[0].document.bioModelId", equalTo(null));
    }

    @Test
    public void adminFiltersAreCombined() throws ApiException {
        String token;
        as(Caller.ADMIN);
        token = keycloakClient.getAccessToken(TestOIDCUsers.bob.name());
        assertEquals(List.of(rows.randomSim + "/16/0"),
                jobs(given().filter(RESPONSES_MATCH_THE_SPEC).auth().oauth2(token).queryParam("userId", TestEndpointUtils.randomUser.getID().toString()).get(PATH)),
                "owner");
        assertEquals(List.of(rows.adminSim + "/16/0"),
                jobs(given().filter(RESPONSES_MATCH_THE_SPEC).auth().oauth2(token).queryParam("site", "alpha").get(PATH)), "site, any case");
        assertEquals(List.of(rows.nagiosSim + "/48/0"),
                jobs(given().filter(RESPONSES_MATCH_THE_SPEC).auth().oauth2(token).queryParam("computeHost", "NODEB").get(PATH)), "host, any case");
        assertEquals(List.of(rows.nagiosSim + "/32/0"),
                jobs(given().filter(RESPONSES_MATCH_THE_SPEC).auth().oauth2(token).queryParam("taskId", "32").get(PATH)), "task id");
        assertEquals(List.of(rows.adminSim + "/16/0", rows.nagiosSim + "/16/0"),
                jobs(given().filter(RESPONSES_MATCH_THE_SPEC).auth().oauth2(token).queryParam("taskId", "16")
                        .queryParam("state", "completed").get(PATH)), "task id and state");
        assertEquals(List.of(),
                jobs(given().filter(RESPONSES_MATCH_THE_SPEC).auth().oauth2(token).queryParam("site", "REL' OR '1'='1").get(PATH)),
                "a hostile value is a value");
    }

    @Test
    public void pagesNeitherSkipNorRepeatJobsWhileJobsChangeState() throws Exception {
        as(Caller.ADMIN);
        String token = keycloakClient.getAccessToken(TestOIDCUsers.bob.name());
        List<String> seen = new ArrayList<>();
        String cursor = null;
        int page = 0;
        do {
            RequestSpecification request = given().filter(RESPONSES_MATCH_THE_SPEC).auth().oauth2(token).queryParam("limit", 3);
            if (cursor != null) {
                request.queryParam("cursor", cursor);
            }
            Response response = request.get(PATH);
            response.then().statusCode(200);
            seen.addAll(jobs(response));
            cursor = response.jsonPath().getString("nextCursor");
            if (++page == 1) {
                rows.setState(rows.nagiosSim, 2, 48, SchedulerStatus.DISPATCHED);   // read on page 1
                rows.setState(rows.adminSim, 0, 16, SchedulerStatus.FAILED);        // not read yet
                rows.insert(TestEndpointUtils.randomUser, rows.randomSim, 0, 32, SimulationJobRows.DAY4, SchedulerStatus.WAITING,
                        SimulationJobRows.SITE, null, false);
            }
        } while (cursor != null);
        assertEquals(allJobsNewestFirst(), seen);
        assertEquals(3, page);
    }

    // ------------------------------------------------------------------ error cases (§3.1.3)

    static Stream<Arguments> invalidParameters() {
        return Stream.of(
                Arguments.of("userId", "vcellNagios", FieldError.INVALID_VALUE),
                Arguments.of("taskId", "-1", FieldError.INVALID_VALUE),
                Arguments.of("site", "", FieldError.INVALID_VALUE),
                Arguments.of("limit", "1000", FieldError.OUT_OF_RANGE),
                Arguments.of("cursor", "AAAA", FieldError.INVALID_CURSOR),
                Arguments.of("site", "x".repeat(101), FieldError.TOO_LONG),
                Arguments.of("computeHost", "x".repeat(101), FieldError.TOO_LONG),
                Arguments.of("submittedFrom", "9999-12-31T23:59:59.5Z", FieldError.OUT_OF_RANGE));
    }

    @ParameterizedTest(name = "{0}={1} -> {2}")
    @MethodSource("invalidParameters")
    public void anInvalidParameterIsAValidationFailureNamingIt(String parameter, String value, String code) throws ApiException {
        as(Caller.ADMIN).queryParam(parameter, value).get(PATH).then()
                .statusCode(400).contentType(Problem.MEDIA_TYPE)
                .body("type", equalTo(ProblemType.VALIDATION_FAILED.type()))
                .body("errors[0].field", equalTo(parameter)).body("errors[0].code", equalTo(code));
    }

    @Test
    public void aNonAdministratorIsRefusedBeforeTheParametersAreChecked() throws ApiException {
        as(Caller.NON_ADMIN).queryParam("limit", "0").get(PATH).then().statusCode(403)
                .body("type", equalTo(ProblemType.FORBIDDEN.type()));
    }

    // ------------------------------------------------------------------ helpers

    private void addTemporaryAdmin(String userKey) throws Exception {
        Connection con = agroalConnectionFactory.getConnection(new Object());
        try {
            con.prepareStatement("INSERT INTO vc_specialusers (id, special, userref, userdetail) VALUES ("
                    + TEMPORARY_ADMIN_ROW + ", 'admins', " + Long.parseLong(userKey) + ", NULL)").executeUpdate();
            con.commit();
        } finally {
            con.close();
        }
    }

    private void removeTemporaryAdmin() throws Exception {
        Connection con = agroalConnectionFactory.getConnection(new Object());
        try {
            con.prepareStatement("DELETE FROM vc_specialusers WHERE id = " + TEMPORARY_ADMIN_ROW).executeUpdate();
            con.commit();
        } finally {
            con.close();
        }
    }
}
