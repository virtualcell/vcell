package org.vcell.restq.v2.events;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.notNullValue;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import cbit.vcell.modeldb.AdminDBTopLevel;
import cbit.vcell.resource.PropertyLoader;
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
import org.vcell.api.mapping.events.EventCursor;
import org.vcell.restclient.ApiException;
import org.vcell.restq.TestEndpointUtils;
import org.vcell.restq.TestEndpointUtils.TestOIDCUsers;
import org.vcell.restq.config.CDIVCellConfigProvider;
import org.vcell.restq.db.AgroalConnectionFactory;
import org.vcell.restq.v2.CursorCodec;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.VCellServerID;

/**
 * HTTP-level tests of {@code GET /api/v2/users/me/events} (docs/api-style-guide.md §3.1; docs/api-v2-run-control-design.md
 * §2.4 row 9, §3.3): who may poll, that a user never receives another user's events, the head cursor, paging with
 * {@code hasMore}, the settle window, the expiry with its {@code 410} and resynchronisation, and validation. Responses
 * are validated against tools/openapi.yaml. Events are written straight to {@code vc_eventlog} (the writers have their
 * own tests) and back-dated past the settle window where a test needs them settled.
 *
 * <p>Callers: alice linked to vcellNagios (key 3), bob linked to Administrator (key 2).
 */
@QuarkusTest
public class MyEventsResourceTest {

    static final String PATH = "/api/v2/users/me/events";
    static final KeyValue NAGIOS = TestEndpointUtils.vcellNagiosUser.getID();
    static final KeyValue ADMIN = TestEndpointUtils.administratorUser.getID();
    static final VCellServerID OTHER_SITE = VCellServerID.getServerID("OTHERSITE");

    static final OpenApiValidationFilter RESPONSES_MATCH_THE_SPEC = new OpenApiValidationFilter(
            OpenApiInteractionValidator.createForSpecificationUrl(Path.of("../tools/openapi.yaml").toAbsolutePath().toString())
                    .withLevelResolver(LevelResolver.create().withLevel("validation.request", ValidationReport.Level.IGNORE).build())
                    .build());

    @ConfigProperty(name = "quarkus.http.test-port")
    Integer testPort;

    @ConfigProperty(name = "vcell.eventlog.retention")
    Duration retention;

    @Inject
    AgroalConnectionFactory agroalConnectionFactory;

    @Inject
    EventsService eventsService;

    @Inject
    CursorCodec cursorCodec;

    final KeycloakTestClient keycloakClient = new KeycloakTestClient();

    AdminDBTopLevel adminDb;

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
        adminDb = new AdminDBTopLevel(agroalConnectionFactory);
        sql("DELETE FROM vc_eventlog");
    }

    @AfterEach
    public void cleanup() throws Exception {
        TestEndpointUtils.removeAllMappings(agroalConnectionFactory);
        sql("DELETE FROM vc_eventlog");
    }

    enum Caller { ANONYMOUS, INVALID_TOKEN, UNLINKED_LOGIN, NAGIOS, ADMIN }

    RequestSpecification as(Caller caller) throws ApiException {
        RequestSpecification spec = given().filter(RESPONSES_MATCH_THE_SPEC);
        return switch (caller) {
            case ANONYMOUS -> spec;
            case INVALID_TOKEN -> spec.auth().oauth2("not-a-valid-token");
            case UNLINKED_LOGIN -> spec.auth().oauth2(keycloakClient.getAccessToken(TestOIDCUsers.bob.name()));
            case NAGIOS -> {
                TestEndpointUtils.mapApiClientToNagios(TestEndpointUtils.createAuthenticatedAPIClient(keycloakClient, testPort, TestOIDCUsers.alice));
                yield spec.auth().oauth2(keycloakClient.getAccessToken(TestOIDCUsers.alice.name()));
            }
            case ADMIN -> {
                TestEndpointUtils.mapApiClientToAdmin(TestEndpointUtils.createAuthenticatedAPIClient(keycloakClient, testPort, TestOIDCUsers.bob));
                yield spec.auth().oauth2(keycloakClient.getAccessToken(TestOIDCUsers.bob.name()));
            }
        };
    }

    // ------------------------------------------------------------------ helpers

    void sql(String statement) throws Exception {
        Connection con = agroalConnectionFactory.getConnection(new Object());
        try {
            con.prepareStatement(statement).executeUpdate();
            con.commit();
        } finally {
            con.close();
        }
    }

    /** An event, back-dated a minute so it is settled. */
    long event(KeyValue owner, VCellServerID site, String type, String subject, String payload) throws Exception {
        long id = Long.parseLong(adminDb.insertEvent(owner, site, type, subject, payload).toString());
        sql("UPDATE vc_eventlog SET insertDate = insertDate - interval '1 minute' WHERE id = " + id);
        return id;
    }

    long exportEvent(KeyValue owner, long jobId) throws Exception {
        return event(owner, VCellServerID.getSystemServerID(), "export-job", "exports/" + jobId,
                "{\"exportJobId\":\"" + jobId + "\",\"simulationId\":\"301\",\"state\":\"started\",\"format\":\"CSV\"}");
    }

    long announcementEvent(String message) throws Exception {
        return event(null, VCellServerID.getSystemServerID(), "announcement", "announcement",
                message == null ? "{}" : "{\"message\":\"" + message + "\"}");
    }

    String headCursor(Caller caller) throws ApiException {
        return as(caller).get(PATH).then().statusCode(200).extract().path("nextCursor");
    }

    static List<String> ids(Response response) {
        List<String> ids = new ArrayList<>();
        List<Map<String, Object>> items = response.jsonPath().getList("items");
        for (Map<String, Object> item : items) {
            ids.add((String) item.get("eventId"));
        }
        return ids;
    }

    /** A cursor for nagios at the start of the log, issued now: what a client that polled a while ago holds. */
    String cursorAt(long lastId) {
        return cursorAt(NAGIOS, lastId);
    }

    /** A cursor this server issues to {@code user}, at {@code lastId}, issued now. */
    String cursorAt(KeyValue user, long lastId) {
        return eventsService.sealCursor(user, lastId, Instant.now());
    }

    /** The position in nagios's cursor. */
    EventCursor.Position open(String cursor) {
        return eventsService.openCursor(NAGIOS, cursor);
    }

    // ------------------------------------------------------------------ the access matrix (§3.1.2; design §2.4 row 9)

    static Stream<Arguments> accessMatrix() {
        return Stream.of(
                Arguments.of(Caller.ANONYMOUS, 401, ProblemType.NOT_AUTHENTICATED),
                Arguments.of(Caller.INVALID_TOKEN, 401, ProblemType.NOT_AUTHENTICATED),
                Arguments.of(Caller.UNLINKED_LOGIN, 403, ProblemType.ACCOUNT_NOT_LINKED),
                Arguments.of(Caller.NAGIOS, 200, null),
                Arguments.of(Caller.ADMIN, 200, null));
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

    // ------------------------------------------------------------------ ownership

    /**
     * Design §3.3 "Authorization": a user receives their own events and every user's (announcements), of this site, and
     * never another user's; an administrator is no exception. Negative control (recorded in the PR): with the owner
     * branch of the poll matching any owner, nagios receives the administrator's export event and this test fails.
     */
    @Test
    public void aUserNeverReceivesAnotherUsersEvents() throws Exception {
        long nagios1 = exportEvent(NAGIOS, 1001);
        long admin1 = exportEvent(ADMIN, 1002);
        long everyone = announcementEvent("hello");
        long nagios2 = exportEvent(NAGIOS, 1003);
        event(NAGIOS, OTHER_SITE, "export-job", "exports/1004",
                "{\"exportJobId\":\"1004\",\"state\":\"started\"}");   // nagios's, but another site's
        long admin2 = exportEvent(ADMIN, 1005);

        List<String> nagiosSees = ids(as(Caller.NAGIOS).queryParam("after", cursorAt(0)).get(PATH).then().statusCode(200).extract().response());
        assertEquals(List.of(nagios1, everyone, nagios2).stream().map(String::valueOf).toList(), nagiosSees,
                "own and every user's, of this site, in order");

        List<String> adminSees = ids(as(Caller.ADMIN).queryParam("after", cursorAt(ADMIN, 0)).get(PATH).then().statusCode(200).extract().response());
        assertEquals(List.of(admin1, everyone, admin2).stream().map(String::valueOf).toList(), adminSees,
                "an administrator receives only their own and every user's");
        assertFalse(adminSees.contains(String.valueOf(nagios1)));
    }

    @Test
    public void eventsHaveTheirTypeAndEnvelope() throws Exception {
        long export = exportEvent(NAGIOS, 2001);
        long announcement = announcementEvent("maintenance");
        long cleared = announcementEvent(null);
        Response r = as(Caller.NAGIOS).queryParam("after", cursorAt(0)).get(PATH).then().statusCode(200).extract().response();
        assertEquals(List.of(String.valueOf(export), String.valueOf(announcement), String.valueOf(cleared)), ids(r));
        r.then().body("items[0].type", equalTo("export-job"))
                .body("items[0].exportJobId", equalTo("2001"))
                .body("items[0].state", equalTo("started"))
                .body("items[0].occurredAt", notNullValue())
                .body("items[1].type", equalTo("announcement"))
                .body("items[1].message", equalTo("maintenance"))
                .body("items[2].type", equalTo("announcement"))
                .body("items[2].message", equalTo(null))
                .body("hasMore", equalTo(false));
    }

    @Test
    public void rowsOfATypeThisServerDoesNotKnowAreSkippedButPassed() throws Exception {
        long future = event(NAGIOS, VCellServerID.getSystemServerID(), "data-job", "data/1", "{\"x\":1}");
        long unreadable = event(NAGIOS, VCellServerID.getSystemServerID(), "export-job", "exports/x", "not json");
        Response r = as(Caller.NAGIOS).queryParam("after", cursorAt(0)).get(PATH).then().statusCode(200).extract().response();
        assertEquals(List.of(), ids(r));
        EventCursor.Position next = open(r.path("nextCursor"));
        assertEquals(Math.max(future, unreadable), next.lastId(), "the cursor moves past them");
    }

    // ------------------------------------------------------------------ the cursor

    @Test
    public void withoutACursorTheAnswerIsEmptyWithAHeadCursor() throws Exception {
        long old = exportEvent(NAGIOS, 3001);
        Response r = as(Caller.NAGIOS).get(PATH).then().statusCode(200).extract().response();
        assertEquals(List.of(), ids(r));
        assertEquals(false, r.path("hasMore"));
        assertEquals(old, open(r.path("nextCursor")).lastId(), "the head: the newest settled event");

        long newer = exportEvent(NAGIOS, 3002);
        Response next = as(Caller.NAGIOS).queryParam("after", (String) r.path("nextCursor")).get(PATH).then().statusCode(200).extract().response();
        assertEquals(List.of(String.valueOf(newer)), ids(next), "only what came after the head");
    }

    @Test
    public void aPageHoldsAtMostLimitAndHasMoreSaysWhetherMoreWait() throws Exception {
        List<String> all = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            all.add(String.valueOf(exportEvent(NAGIOS, 4000 + i)));
        }
        String cursor = cursorAt(0);
        Response p1 = as(Caller.NAGIOS).queryParam("after", cursor).queryParam("limit", 2).get(PATH).then().statusCode(200).extract().response();
        assertEquals(all.subList(0, 2), ids(p1));
        assertEquals(true, p1.path("hasMore"));
        Response p2 = as(Caller.NAGIOS).queryParam("after", (String) p1.path("nextCursor")).queryParam("limit", 2).get(PATH).then().statusCode(200).extract().response();
        assertEquals(all.subList(2, 4), ids(p2));
        Response p3 = as(Caller.NAGIOS).queryParam("after", (String) p2.path("nextCursor")).queryParam("limit", 2).get(PATH).then().statusCode(200).extract().response();
        assertEquals(all.subList(4, 5), ids(p3));
        assertEquals(false, p3.path("hasMore"));
        Response p4 = as(Caller.NAGIOS).queryParam("after", (String) p3.path("nextCursor")).get(PATH).then().statusCode(200).extract().response();
        assertEquals(List.of(), ids(p4), "every answer carries a cursor, also an empty one");
        assertEquals(open(p3.path("nextCursor")).lastId(), open(p4.path("nextCursor")).lastId());

        // while catching up, the next cursor keeps the old issue time (the unread events are as old as that); once caught
        // up it is issued now
        assertEquals(open(cursor).issuedAt(), open(p1.path("nextCursor")).issuedAt());
        assertTrue(open(p3.path("nextCursor")).issuedAt().isAfter(open(cursor).issuedAt()));
    }

    /** Design §3.3: an event younger than the settle window (5 s) is held back, and the cursor does not pass it. */
    @Test
    public void aFreshEventIsHeldForTheSettleWindow() throws Exception {
        long settled = exportEvent(NAGIOS, 5001);
        long fresh = Long.parseLong(adminDb.insertEvent(NAGIOS, VCellServerID.getSystemServerID(), "export-job", "exports/5002",
                "{\"exportJobId\":\"5002\",\"state\":\"started\"}").toString());
        Response r = as(Caller.NAGIOS).queryParam("after", cursorAt(0)).get(PATH).then().statusCode(200).extract().response();
        assertEquals(List.of(String.valueOf(settled)), ids(r), "the fresh event is not yet returned");
        assertEquals(settled, open(r.path("nextCursor")).lastId(), "and the cursor stops before it");

        sql("UPDATE vc_eventlog SET insertDate = insertDate - interval '1 minute' WHERE id = " + fresh);
        Response later = as(Caller.NAGIOS).queryParam("after", (String) r.path("nextCursor")).get(PATH).then().statusCode(200).extract().response();
        assertEquals(List.of(String.valueOf(fresh)), ids(later), "once settled, it arrives");
    }

    // ------------------------------------------------------------------ expiry and resync (design §3.3, §5.4)

    /**
     * A cursor older than the retention minus the settle window is 410 cursor-expired, whose {@code cursor} member is a
     * head cursor; the client re-reads its resources and polls on with it. Negative control (recorded in the PR): with
     * the age check removed, the expired cursor answers 200 and this test fails.
     */
    @Test
    public void anExpiredCursorIs410WithAHeadCursorToContinueFrom() throws Exception {
        long before = exportEvent(NAGIOS, 6001);
        String expired = eventsService.sealCursor(NAGIOS, 0, Instant.now().minus(retention).minusSeconds(60));
        Response gone = as(Caller.NAGIOS).queryParam("after", expired).get(PATH);
        gone.then().statusCode(410).contentType(Problem.MEDIA_TYPE)
                .body("type", equalTo(ProblemType.CURSOR_EXPIRED.type()))
                .body("status", equalTo(410))
                .body("cursor", notNullValue());
        String head = gone.path("cursor");
        assertEquals(before, open(head).lastId(), "a head cursor");

        long after = exportEvent(NAGIOS, 6002);
        Response resumed = as(Caller.NAGIOS).queryParam("after", head).get(PATH).then().statusCode(200).extract().response();
        assertEquals(List.of(String.valueOf(after)), ids(resumed), "the client continues from the head cursor");

        // just inside the window: still valid
        String almost = eventsService.sealCursor(NAGIOS, 0, Instant.now().minus(retention).plusSeconds(60));
        as(Caller.NAGIOS).queryParam("after", almost).get(PATH).then().statusCode(200);
    }

    // ------------------------------------------------------------------ validation

    @Test
    public void badParametersAre400() throws ApiException {
        // input without a cursor's form: another alphabet, padding, unused bits set, empty, too long
        for (String malformed : List.of("not a cursor", "%%%", "AAAA=", "AAB", "", "A".repeat(CursorCodec.MAX_CURSOR_LENGTH + 1))) {
            as(Caller.NAGIOS).queryParam("after", malformed).get(PATH).then().statusCode(400)
                    .body("type", equalTo(ProblemType.VALIDATION_FAILED.type()))
                    .body("errors[0].field", equalTo("after")).body("errors[0].code", equalTo(FieldError.INVALID_CURSOR));
        }
        as(Caller.NAGIOS).queryParam("limit", 0).get(PATH).then().statusCode(400)
                .body("errors[0].field", equalTo("limit")).body("errors[0].code", equalTo(FieldError.OUT_OF_RANGE));
        as(Caller.NAGIOS).queryParam("limit", 1001).get(PATH).then().statusCode(400)
                .body("errors[0].code", equalTo(FieldError.OUT_OF_RANGE));
        as(Caller.NAGIOS).queryParam("limit", "many").get(PATH).then().statusCode(400)
                .body("errors[0].code", equalTo(FieldError.INVALID_VALUE));
        // a cursor dated in the future was not made by this server
        as(Caller.NAGIOS).queryParam("after", eventsService.sealCursor(NAGIOS, 0, Instant.now().plus(Duration.ofHours(1)))).get(PATH)
                .then().statusCode(400).body("errors[0].code", equalTo(FieldError.INVALID_CURSOR));
        // anonymous with bad parameters: the caller is resolved first
        as(Caller.ANONYMOUS).queryParam("limit", 0).get(PATH).then().statusCode(401);
    }

    @Test
    public void aCursorIsAPositionNotAPermission() throws Exception {
        long admins = exportEvent(ADMIN, 7001);
        // nagios's own cursor placed just before the administrator's event: still only nagios's events
        Response r = as(Caller.NAGIOS).queryParam("after", cursorAt(admins - 1)).get(PATH).then().statusCode(200).extract().response();
        assertEquals(List.of(), ids(r));
    }

    /**
     * Style §1.2: a cursor is sealed and bound to its listing, here the caller. A cursor of the right form that does not
     * open for the caller is 410 cursor-expired with the caller's own head cursor (design §3.3): another user's, an
     * altered one, a forged one (the position text in plain base64url, as cursors were before they were sealed), one
     * sealed for another listing, and a pre-upgrade v1 cursor. The sender learns nothing and gains only their own head.
     * Negative control (recorded in the PR): with the cursor's context not bound to the caller, nagios opens bob's
     * cursor (200) and this test fails.
     */
    @Test
    public void aCursorOpensOnlyForTheUserItWasIssuedTo() throws Exception {
        long head = exportEvent(NAGIOS, 8001);
        String bobsCursor = as(Caller.ADMIN).queryParam("after", cursorAt(ADMIN, 0)).get(PATH).then().statusCode(200).extract().path("nextCursor");
        assertNotEquals(null, bobsCursor);
        String nagiosCursor = as(Caller.NAGIOS).queryParam("after", cursorAt(0)).get(PATH).then().statusCode(200).extract().path("nextCursor");
        char last = nagiosCursor.charAt(nagiosCursor.length() - 2);
        String altered = nagiosCursor.substring(0, nagiosCursor.length() - 2) + (last == 'A' ? 'B' : 'A') + nagiosCursor.substring(nagiosCursor.length() - 1);
        String forged = java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(
                EventCursor.encode(0, Instant.now()).getBytes(java.nio.charset.StandardCharsets.UTF_8));
        String otherListing = cursorCodec.seal(EventCursor.encode(0, Instant.now()), "referencing-documents|GEOMETRY|" + NAGIOS);
        String preUpgrade = java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(
                ("v1.0." + Instant.now().toEpochMilli()).getBytes(java.nio.charset.StandardCharsets.UTF_8));
        for (String bad : List.of(bobsCursor, altered, forged, otherListing, preUpgrade)) {
            assertExpiredWithAHeadCursor(bad, head);
        }
        // bob's cursor still opens for bob
        as(Caller.ADMIN).queryParam("after", bobsCursor).get(PATH).then().statusCode(200);
        // every cursor has the same length, whatever its position
        assertEquals(nagiosCursor.length(), cursorAt(Long.MAX_VALUE).length());
        assertEquals(nagiosCursor.length(), bobsCursor.length());
    }

    /**
     * A genuine cursor this server can no longer open (the site's key changed, or a pod ran without it) is 410
     * cursor-expired with a head cursor sealed under the current key, never 400: a client that restarted at the head on
     * 400 would silently lose the events in between. Negative control (recorded in the PR): with an unopenable cursor
     * answered 400 invalid-cursor, as malformed input is, this test fails.
     */
    @Test
    public void aCursorSealedUnderAnotherKeyIs410WithAHeadCursor() throws Exception {
        long head = exportEvent(NAGIOS, 8101);
        byte[] otherKey = new byte[32];
        java.util.Arrays.fill(otherKey, (byte) 7);
        CursorCodec previousKey = new CursorCodec(java.util.Optional.of(java.util.Base64.getEncoder().encodeToString(otherKey)));
        String genuineButOld = previousKey.seal(EventCursor.encode(0, Instant.now()), EventCursor.context(NAGIOS.toString()));
        assertEquals(cursorAt(0).length(), genuineButOld.length(), "the same form as a current cursor");
        assertExpiredWithAHeadCursor(genuineButOld, head);
    }

    /** 410 cursor-expired whose head cursor opens for nagios at {@code head} and continues the poll. */
    void assertExpiredWithAHeadCursor(String cursor, long head) throws Exception {
        Response gone = as(Caller.NAGIOS).queryParam("after", cursor).get(PATH);
        gone.then().statusCode(410).contentType(Problem.MEDIA_TYPE)
                .body("type", equalTo(ProblemType.CURSOR_EXPIRED.type()))
                .body("cursor", notNullValue());
        String headCursor = gone.path("cursor");
        assertEquals(head, open(headCursor).lastId(), "the caller's own head");
        as(Caller.NAGIOS).queryParam("after", headCursor).get(PATH).then().statusCode(200);
    }

    @Test
    public void anInvalidCursorAndAnInvalidLimitAreBothNamed() throws Exception {
        Response r = as(Caller.NAGIOS).queryParam("after", "not a cursor").queryParam("limit", 0).get(PATH);
        r.then().statusCode(400).body("errors.field", org.hamcrest.Matchers.containsInAnyOrder("limit", "after"));
    }
}
