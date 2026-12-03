package org.vcell.restq.v2.simulations;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.everyItem;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import java.nio.file.Path;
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
import io.restassured.path.json.JsonPath;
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
 * HTTP-level tests of {@code GET /api/v2/users/me/simulation-jobs} (docs/api-style-guide.md §3.1;
 * docs/api-v2-run-control-design.md §2.4 row 7, §2.6, §5.1): the access matrix, isolation between users, keyset
 * paging while rows change, filters, and parameter validation with stable codes. Every response is validated against
 * the committed spec, tools/openapi.yaml (§3.1.4). Test data: {@link SimulationJobRows}, whose submit dates are
 * whole days, written when PostgreSQL dropped the time of day of dates sched writes; {@code vc_simulationjob} keeps
 * it since #2409 (the other five tables still lose it, #2310).
 */
@QuarkusTest
public class MySimulationJobsResourceTest {

    static final String PATH = "/api/v2/users/me/simulation-jobs";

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

    SimulationJobRows rows;

    @BeforeAll
    public static void setupConfig() {
        PropertyLoader.setConfigProvider(new CDIVCellConfigProvider());
    }

    @BeforeEach
    public void createJobs() throws Exception {
        TestEndpointUtils.removeAllMappings(agroalConnectionFactory);
        SimulationJobRows.clear(agroalConnectionFactory);
        rows = new SimulationJobRows(agroalConnectionFactory).create();
    }

    @AfterEach
    public void cleanup() throws Exception {
        TestEndpointUtils.removeAllMappings(agroalConnectionFactory);
        SimulationJobRows.clear(agroalConnectionFactory);
    }

    // ------------------------------------------------------------------ callers

    /**
     * ADMIN is bob linked to Administrator, an administrator in the database. LINKED_USER is alice linked to vcellNagios,
     * who is not, although alice's token carries Keycloak's admin role.
     */
    enum Caller { ANONYMOUS, INVALID_TOKEN, UNLINKED_LOGIN, LINKED_USER, ADMIN }

    RequestSpecification as(Caller caller) throws ApiException {
        RequestSpecification spec = given().filter(RESPONSES_MATCH_THE_SPEC);
        return switch (caller) {
            case ANONYMOUS -> spec;
            case INVALID_TOKEN -> spec.auth().oauth2("not-a-valid-token");
            case UNLINKED_LOGIN -> spec.auth().oauth2(keycloakClient.getAccessToken(TestOIDCUsers.bob.name()));
            case LINKED_USER -> {
                TestEndpointUtils.mapApiClientToNagios(TestEndpointUtils.createAuthenticatedAPIClient(keycloakClient, testPort, TestOIDCUsers.alice));
                yield spec.auth().oauth2(keycloakClient.getAccessToken(TestOIDCUsers.alice.name()));
            }
            case ADMIN -> {
                TestEndpointUtils.mapApiClientToAdmin(TestEndpointUtils.createAuthenticatedAPIClient(keycloakClient, testPort, TestOIDCUsers.bob));
                yield spec.auth().oauth2(keycloakClient.getAccessToken(TestOIDCUsers.bob.name()));
            }
        };
    }

    /** The jobs of a page as "simulationId/taskId/jobIndex", in page order. */
    static List<String> jobs(Response response) {
        JsonPath json = response.jsonPath();
        List<String> ids = new ArrayList<>();
        List<Map<String, Object>> items = json.getList("items");
        for (Map<String, Object> item : items) {
            ids.add(item.get("simulationId") + "/" + item.get("taskId") + "/" + item.get("jobIndex"));
        }
        return ids;
    }

    List<String> nagiosJobsNewestFirst() {
        String s = rows.nagiosSim.toString();
        return List.of(s + "/48/2", s + "/48/1", s + "/48/0", s + "/32/0", s + "/16/0");
    }

    // ------------------------------------------------------------------ the access matrix (§3.1.2; design §2.4 row 7)

    static Stream<Arguments> accessMatrix() {
        return Stream.of(
                Arguments.of(Caller.ANONYMOUS, 401, ProblemType.NOT_AUTHENTICATED),
                Arguments.of(Caller.INVALID_TOKEN, 401, ProblemType.NOT_AUTHENTICATED),
                Arguments.of(Caller.UNLINKED_LOGIN, 403, ProblemType.ACCOUNT_NOT_LINKED),
                Arguments.of(Caller.LINKED_USER, 200, null),
                Arguments.of(Caller.ADMIN, 200, null));
        // "another user" and "group member" have no row: the path names no user, so no caller can address another
        // user's jobs. theOwnerSeesOnlyTheirOwnJobs and anAdministratorSeesOnlyTheirOwnJobsHere check the isolation.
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
    public void theOwnerSeesOnlyTheirOwnJobs() throws ApiException {
        Response response = as(Caller.LINKED_USER).get(PATH);
        response.then().statusCode(200).body("nextCursor", nullValue()).body("items.ownerName", everyItem(nullValue()));
        assertEquals(nagiosJobsNewestFirst(), jobs(response));
    }

    @Test
    public void anAdministratorSeesOnlyTheirOwnJobsHere() throws ApiException {
        Response response = as(Caller.ADMIN).get(PATH);
        response.then().statusCode(200);
        assertEquals(List.of(rows.adminSim + "/16/0"), jobs(response));
    }

    @Test
    public void anotherUsersJobsStayInvisibleEvenWhenTheirSimulationIsNamed() throws ApiException {
        for (String other : List.of(rows.adminSim.toString(), rows.randomSim.toString())) {
            as(Caller.LINKED_USER).queryParam("simulationId", other).get(PATH)
                    .then().statusCode(200).body("items", hasSize(0)).body("nextCursor", nullValue());
        }
    }

    // ------------------------------------------------------------------ what an item carries

    @Test
    public void anItemCarriesTheJobItsRunAndTheLinkingDocument() throws ApiException {
        Response response = as(Caller.LINKED_USER).queryParam("state", "running").get(PATH);
        response.then().statusCode(200).body("items", hasSize(1))
                .body("items[0].simulationId", equalTo(rows.nagiosSim.toString()))
                .body("items[0].runId", equalTo("3"))
                .body("items[0].taskId", equalTo("48"))
                .body("items[0].jobIndex", equalTo(0))
                .body("items[0].state", equalTo("running"))
                .body("items[0].hasData", equalTo(false))
                .body("items[0].site", equalTo(SimulationJobRows.SITE))
                .body("items[0].document.bioModelName", equalTo(rows.nagiosBioModelName))
                .body("items[0].document.mathModelId", nullValue())
                .body("items[0].ownerName", nullValue());
        assertEquals(SimulationJobRows.date(SimulationJobRows.DAY3).toInstant(),
                java.time.OffsetDateTime.parse(response.jsonPath().getString("items[0].submittedAt")).toInstant());
    }

    @Test
    public void aJobsRunIsJob0sRunEvenWhenItsOwnTaskCounterLags() throws Exception {
        // P5-1a: a start on DAY4 gave job 0 task 64 (run 4) but job 1 task 32 (its own counter, which says run 2)
        rows.insert(TestEndpointUtils.vcellNagiosUser, rows.nagiosSim, 0, 64, SimulationJobRows.DAY4, SchedulerStatus.RUNNING,
                SimulationJobRows.SITE, "nodeA", false);
        rows.insert(TestEndpointUtils.vcellNagiosUser, rows.nagiosSim, 1, 32, SimulationJobRows.DAY4, SchedulerStatus.RUNNING,
                SimulationJobRows.SITE, "nodeA", false);
        Response response = as(Caller.LINKED_USER).get(PATH);
        response.then().statusCode(200);
        List<Map<String, Object>> items = response.jsonPath().getList("items");
        Map<String, String> runByJob = new java.util.LinkedHashMap<>();
        for (Map<String, Object> item : items) {
            runByJob.put(item.get("taskId") + "/" + item.get("jobIndex"), (String) item.get("runId"));
        }
        assertEquals("4", runByJob.get("32/1"), "job 1's task 32 belongs to job 0's run 4");
        assertEquals("4", runByJob.get("64/0"));
        assertEquals("3", runByJob.get("48/1"), "the earlier scan's job 1 stays in run 3");
        assertEquals("2", runByJob.get("32/0"), "job 0's task 32 is run 2");
    }

    // ------------------------------------------------------------------ keyset paging (design §2.6)

    @Test
    public void pagesNeitherSkipNorRepeatJobsWhileJobsChangeState() throws Exception {
        RequestSpecification alice = as(Caller.LINKED_USER);
        Response page1 = alice.queryParam("limit", 2).get(PATH);
        page1.then().statusCode(200);
        List<String> seen = new ArrayList<>(jobs(page1));
        String cursor = page1.jsonPath().getString("nextCursor");

        // between pages: a job already read and one not yet read change state, and a new run starts (newest of all)
        rows.setState(rows.nagiosSim, 1, 48, SchedulerStatus.RUNNING);
        rows.setState(rows.nagiosSim, 0, 48, SchedulerStatus.COMPLETED);
        rows.insert(TestEndpointUtils.vcellNagiosUser, rows.nagiosSim, 0, 64, SimulationJobRows.DAY4, SchedulerStatus.WAITING,
                SimulationJobRows.SITE, null, false);

        int pages = 1;
        while (cursor != null) {
            Response next = given().filter(RESPONSES_MATCH_THE_SPEC)
                    .auth().oauth2(keycloakClient.getAccessToken(TestOIDCUsers.alice.name()))
                    .queryParam("limit", 2).queryParam("cursor", cursor).get(PATH);
            next.then().statusCode(200);
            seen.addAll(jobs(next));
            cursor = next.jsonPath().getString("nextCursor");
            pages++;
        }
        assertEquals(nagiosJobsNewestFirst(), seen, "every job once, in order; the new run is not on a later page");
        assertEquals(3, pages);
    }

    @Test
    public void unreadableJobRowsAreLeftOutAndNeverStopPaging() throws Exception {
        // two jobs this software cannot read: an unknown scheduler status (DAY2) and a NULL queueID (DAY1, old data)
        rows.insert(TestEndpointUtils.vcellNagiosUser, rows.nagiosSim, 1, 32, SimulationJobRows.DAY2, SchedulerStatus.COMPLETED,
                SimulationJobRows.SITE, "nodeA", true);
        rows.corrupt(rows.nagiosSim, 1, 32, "schedulerStatus = 99");
        rows.insert(TestEndpointUtils.vcellNagiosUser, rows.nagiosSim, 1, 16, SimulationJobRows.DAY1, SchedulerStatus.COMPLETED,
                SimulationJobRows.SITE, "nodeA", true);
        rows.corrupt(rows.nagiosSim, 1, 16, "queueID = NULL");

        Response all = as(Caller.LINKED_USER).get(PATH);
        all.then().statusCode(200).body("nextCursor", nullValue());
        assertEquals(nagiosJobsNewestFirst(), jobs(all), "one page");

        String token = keycloakClient.getAccessToken(TestOIDCUsers.alice.name());
        List<String> seen = new ArrayList<>();
        String cursor = null;
        int pages = 0;
        boolean emptyPageWithMore = false;
        do {
            RequestSpecification request = given().filter(RESPONSES_MATCH_THE_SPEC).auth().oauth2(token).queryParam("limit", 1);
            if (cursor != null) {
                request.queryParam("cursor", cursor);
            }
            Response page = request.get(PATH);
            page.then().statusCode(200);
            List<String> items = jobs(page);
            seen.addAll(items);
            cursor = page.jsonPath().getString("nextCursor");
            emptyPageWithMore |= items.isEmpty() && cursor != null;
            pages++;
        } while (cursor != null && pages < 20);
        assertEquals(nagiosJobsNewestFirst(), seen, "pages of one: every readable job once");
        assertEquals(7, pages, "one page per row read, two of them empty");
        assertEquals(true, emptyPageWithMore);
    }

    /**
     * A page whose last row has a submit date no cursor can hold (before 1970; PostgreSQL also stores -infinity) is
     * served with nextCursor null and a WARN, not a 500. Negative control (recorded in the PR): with the cursor encoded
     * outside the handled path, this request answers 500 and this test fails.
     */
    @Test
    public void aLastRowNoCursorCanHoldEndsThePageInsteadOfFailingIt() throws Exception {
        rows.insert(TestEndpointUtils.vcellNagiosUser, rows.nagiosSim, 1, 8, SimulationJobRows.DAY1, SchedulerStatus.COMPLETED,
                SimulationJobRows.SITE, "nodeA", true);
        rows.corrupt(rows.nagiosSim, 1, 8, "submitDate = TIMESTAMP '1960-01-01 00:00:00'");
        rows.insert(TestEndpointUtils.vcellNagiosUser, rows.nagiosSim, 1, 4, SimulationJobRows.DAY1, SchedulerStatus.COMPLETED,
                SimulationJobRows.SITE, "nodeA", true);
        rows.corrupt(rows.nagiosSim, 1, 4, "submitDate = '-infinity'");
        String s = rows.nagiosSim.toString();
        // six rows fit, a seventh follows: the page ends at the 1960 job, whose date cannot be a cursor
        Response page = as(Caller.LINKED_USER).queryParam("limit", 6).get(PATH);
        page.then().statusCode(200).body("items", hasSize(6)).body("nextCursor", nullValue());
        List<String> expected = new ArrayList<>(nagiosJobsNewestFirst());
        expected.add(s + "/8/1");
        assertEquals(expected, jobs(page));
    }

    @Test
    public void aFullLastPageHasNoNextCursor() throws ApiException {
        Response response = as(Caller.LINKED_USER).queryParam("limit", 5).get(PATH);
        response.then().statusCode(200).body("items", hasSize(5)).body("nextCursor", nullValue());
    }

    // ------------------------------------------------------------------ filters

    @Test
    public void filtersAreCombined() throws ApiException {
        String s = rows.nagiosSim.toString();
        RequestSpecification alice = as(Caller.LINKED_USER);
        assertEquals(List.of(s + "/48/1", s + "/48/0"),
                jobs(alice.queryParam("state", "running").queryParam("state", "queued").get(PATH)), "states");
        String token = keycloakClient.getAccessToken(TestOIDCUsers.alice.name());
        assertEquals(List.of(s + "/32/0", s + "/16/0"),
                jobs(given().filter(RESPONSES_MATCH_THE_SPEC).auth().oauth2(token).queryParam("hasData", true).get(PATH)), "has data");
        assertEquals(List.of(s + "/32/0"),
                jobs(given().filter(RESPONSES_MATCH_THE_SPEC).auth().oauth2(token)
                        .queryParam("submittedFrom", SimulationJobRows.rfc3339(SimulationJobRows.DAY2))
                        .queryParam("submittedTo", SimulationJobRows.rfc3339(SimulationJobRows.DAY2)).get(PATH)), "submitted on DAY2");
        assertEquals(List.of(s + "/48/2"),
                jobs(given().filter(RESPONSES_MATCH_THE_SPEC).auth().oauth2(token)
                        .queryParam("state", "waiting").queryParam("simulationId", s).get(PATH)), "state and simulation");
    }

    // ------------------------------------------------------------------ error cases (§3.1.3): status, type, field and code

    static Stream<Arguments> invalidParameters() {
        return Stream.of(
                Arguments.of("limit", "0", FieldError.OUT_OF_RANGE),
                Arguments.of("limit", "501", FieldError.OUT_OF_RANGE),
                Arguments.of("limit", "ten", FieldError.INVALID_VALUE),
                Arguments.of("state", "finished", FieldError.INVALID_VALUE),
                Arguments.of("cursor", "not-a-cursor", FieldError.INVALID_CURSOR),
                Arguments.of("submittedFrom", "yesterday", FieldError.INVALID_VALUE),
                Arguments.of("simulationId", "12 OR 1=1", FieldError.INVALID_VALUE),
                Arguments.of("hasData", "maybe", FieldError.INVALID_VALUE),
                Arguments.of("submittedFrom", "+999999999-12-31T23:59:59-18:00", FieldError.OUT_OF_RANGE),
                Arguments.of("submittedTo", "9999-12-31T23:59:59.5Z", FieldError.OUT_OF_RANGE),
                Arguments.of("cursor", java.util.Base64.getUrlEncoder().withoutPadding()
                        .encodeToString("j1|+12000-01-01T00:00|123".getBytes(java.nio.charset.StandardCharsets.UTF_8)),
                        FieldError.INVALID_CURSOR),
                // a forged cursor: a valid position's text, not sealed by this server
                Arguments.of("cursor", java.util.Base64.getUrlEncoder().withoutPadding()
                        .encodeToString("j2|2026-11-30T00:00:00.000000|0000000000000000123".getBytes(java.nio.charset.StandardCharsets.UTF_8)),
                        FieldError.INVALID_CURSOR));
    }

    @ParameterizedTest(name = "{0}={1} -> {2}")
    @MethodSource("invalidParameters")
    public void anInvalidParameterIsAValidationFailureNamingIt(String parameter, String value, String code) throws ApiException {
        as(Caller.LINKED_USER).queryParam(parameter, value).get(PATH).then()
                .statusCode(400).contentType(Problem.MEDIA_TYPE)
                .body("type", equalTo(ProblemType.VALIDATION_FAILED.type()))
                .body("errors[0].field", equalTo(parameter)).body("errors[0].code", equalTo(code));
    }

    /**
     * Style §1.2: a cursor is sealed and bound to its listing: the endpoint, the owner (here the caller) and the filters,
     * not the limit. Another user's cursor, the same user's cursor with other filters, the administrators' listing's
     * cursor and an altered cursor are 400 invalid-cursor. Negative control (recorded in the PR): with the filters left
     * out of the cursor's context, alice's cursor opens with another state filter and this test fails.
     */
    @Test
    public void aCursorOpensOnlyInTheListingThatIssuedIt() throws ApiException {
        as(Caller.ADMIN);   // links bob
        String bobToken = keycloakClient.getAccessToken(TestOIDCUsers.bob.name());
        String aliceToken = keycloakClient.getAccessToken(TestOIDCUsers.alice.name());
        Response alicePage1 = as(Caller.LINKED_USER).queryParam("limit", 1).get(PATH);
        String alicesCursor = alicePage1.jsonPath().getString("nextCursor");
        Response filteredPage1 = given().filter(RESPONSES_MATCH_THE_SPEC).auth().oauth2(aliceToken)
                .queryParam("state", "running").queryParam("state", "queued").queryParam("limit", 1).get(PATH);
        String filteredCursor = filteredPage1.jsonPath().getString("nextCursor");
        assertNotNull(filteredCursor, "two running or queued jobs: a second page");
        String adminsCursor = given().filter(RESPONSES_MATCH_THE_SPEC).auth().oauth2(bobToken).queryParam("limit", 1)
                .get("/api/v2/admin/simulation-jobs").then().statusCode(200).extract().jsonPath().getString("nextCursor");
        char c = alicesCursor.charAt(10);
        String altered = alicesCursor.substring(0, 10) + (c == 'A' ? 'B' : 'A') + alicesCursor.substring(11);

        record Attempt(String what, String token, String cursor, String state) {
        }
        for (Attempt a : List.of(
                new Attempt("bob replays alice's cursor", bobToken, alicesCursor, null),
                new Attempt("alice's cursor with another filter", aliceToken, alicesCursor, "running"),
                new Attempt("alice's filtered cursor without the filter", aliceToken, filteredCursor, null),
                new Attempt("the administrators' listing's cursor", bobToken, adminsCursor, null),
                new Attempt("an altered cursor", aliceToken, altered, null))) {
            RequestSpecification request = given().filter(RESPONSES_MATCH_THE_SPEC).auth().oauth2(a.token()).queryParam("cursor", a.cursor());
            if (a.state() != null) {
                request.queryParam("state", a.state());
            }
            request.get(PATH).then().statusCode(400).contentType(Problem.MEDIA_TYPE)
                    .body("type", equalTo(ProblemType.VALIDATION_FAILED.type()))
                    .body("errors[0].field", equalTo("cursor")).body("errors[0].code", equalTo(FieldError.INVALID_CURSOR));
        }
        // the same listing with another page size: the limit is not part of it
        given().filter(RESPONSES_MATCH_THE_SPEC).auth().oauth2(aliceToken).queryParam("cursor", alicesCursor).queryParam("limit", 3)
                .get(PATH).then().statusCode(200);
        // the same filters written another way (order, case)
        given().filter(RESPONSES_MATCH_THE_SPEC).auth().oauth2(aliceToken).queryParam("cursor", filteredCursor)
                .queryParam("state", "QUEUED").queryParam("state", "Running").get(PATH).then().statusCode(200);
        // every cursor has the same length
        assertEquals(alicesCursor.length(), filteredCursor.length());
        assertEquals(alicesCursor.length(), adminsCursor.length());
    }

    @Test
    public void theCallerIsCheckedBeforeTheParameters() {
        given().filter(RESPONSES_MATCH_THE_SPEC).queryParam("limit", "0").get(PATH).then().statusCode(401)
                .body("type", equalTo(ProblemType.NOT_AUTHENTICATED.type()));
    }
}
