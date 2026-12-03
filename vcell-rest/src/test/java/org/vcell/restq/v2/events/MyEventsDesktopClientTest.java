package org.vcell.restq.v2.events;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.sql.Connection;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;

import cbit.rmi.event.ExportEvent;
import cbit.rmi.event.MessageEvent;
import cbit.rmi.event.SimulationJobStatusEvent;
import cbit.rmi.event.VCellMessageEvent;
import cbit.vcell.modeldb.AdminDBTopLevel;
import cbit.vcell.resource.PropertyLoader;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.keycloak.client.KeycloakTestClient;
import jakarta.inject.Inject;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.vcell.api.dto.events.Event;
import org.vcell.api.dto.events.EventPage;
import org.vcell.api.dto.problem.Problem;
import org.vcell.api.dto.problem.ProblemType;
import org.vcell.api.dto.simulations.JobState;
import org.vcell.api.dto.simulations.SimulationJob;
import org.vcell.api.mapping.events.EventLogPayloads;
import org.vcell.api.mapping.events.EventMapper;
import org.vcell.api.mapping.events.WireJson;
import org.vcell.restclient.ApiClient;
import org.vcell.restclient.ApiException;
import org.vcell.restclient.CustomObjectMapper;
import org.vcell.restclient.api.UsersAccountsApi;
import org.vcell.restq.TestEndpointUtils;
import org.vcell.restq.TestEndpointUtils.TestOIDCUsers;
import org.vcell.restq.config.CDIVCellConfigProvider;
import org.vcell.restq.db.AgroalConnectionFactory;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.User;
import org.vcell.util.document.VCellServerID;

/**
 * The desktop's reading of its event log (docs/api-v2-run-control-design.md §4.1 point 4; step 8b) against this
 * server: the generated Java client the desktop uses ({@code UsersAccountsApi.listMyEvents}) and the desktop's mapper
 * ({@link EventMapper#toDomain(Event, User)}), over what the server really writes. The desktop's feed logic itself
 * (vcell-apiclient's {@code V2EventFeed}) is tested there against a fake and a stub server; this test pins the wire:
 * the head start, the polymorphic events as the client deserializes them, and the {@code 410} problem's
 * {@code cursor} as the desktop parses it.
 *
 * <p>Caller: alice linked to vcellNagios (key 3). Events are written straight to {@code vc_eventlog}, back-dated past
 * the settle window, as {@link MyEventsResourceTest} does.
 */
@QuarkusTest
public class MyEventsDesktopClientTest {

    static final KeyValue NAGIOS = TestEndpointUtils.vcellNagiosUser.getID();
    static final User NAGIOS_USER = TestEndpointUtils.vcellNagiosUser;

    @ConfigProperty(name = "quarkus.http.test-port")
    Integer testPort;

    @ConfigProperty(name = "vcell.eventlog.retention")
    Duration retention;

    @Inject
    AgroalConnectionFactory agroalConnectionFactory;

    @Inject
    EventsService eventsService;

    final KeycloakTestClient keycloakClient = new KeycloakTestClient();

    AdminDBTopLevel adminDb;

    static String previousServerID;

    @BeforeAll
    public static void setupConfig() {
        PropertyLoader.setConfigProvider(new CDIVCellConfigProvider());
        previousServerID = PropertyLoader.getProperty(PropertyLoader.vcellServerIDProperty, null);
        PropertyLoader.setProperty(PropertyLoader.vcellServerIDProperty, "TEST2");
    }

    @AfterAll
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

    private void sql(String statement) throws Exception {
        Connection con = agroalConnectionFactory.getConnection(new Object());
        try {
            con.prepareStatement(statement).executeUpdate();
            con.commit();
        } finally {
            con.close();
        }
    }

    /** An event, back-dated a minute so it is settled. */
    private long event(KeyValue owner, String type, String subject, String payload) throws Exception {
        long id = Long.parseLong(adminDb.insertEvent(owner, VCellServerID.getSystemServerID(), type, subject, payload).toString());
        sql("UPDATE vc_eventlog SET insertDate = insertDate - interval '1 minute' WHERE id = " + id);
        return id;
    }

    private UsersAccountsApi alice() throws ApiException {
        ApiClient client = TestEndpointUtils.createAuthenticatedAPIClient(keycloakClient, testPort, TestOIDCUsers.alice);
        TestEndpointUtils.mapApiClientToNagios(client);
        return new UsersAccountsApi(client);
    }

    /** The payload sched writes for a job (JobEventWriter: the SimulationJob record, WireJson). */
    private static String jobPayload(JobState state) throws Exception {
        OffsetDateTime t = OffsetDateTime.parse("2026-12-01T10:00:00-05:00");
        return WireJson.MAPPER.writeValueAsString(new SimulationJob("1001", "2", 0, "32", state, state.value(), null,
                state == JobState.RUNNING ? 0.5 : null, null, t, t, t, null, false, "TEST2", "node1", "123"));
    }

    @Test
    public void theDesktopStartsAtTheHeadAndMapsWhatFollows() throws Exception {
        UsersAccountsApi api = alice();
        event(NAGIOS, "simulation-job", "simulations/1001/jobs/0", jobPayload(JobState.QUEUED));   // before the head

        EventPage head = api.listMyEvents(null, 500);
        assertTrue(head.items().isEmpty(), "the head has no events");
        assertNotNull(head.nextCursor());
        assertFalse(head.hasMore());

        event(NAGIOS, "simulation-job", "simulations/1001/jobs/0", jobPayload(JobState.RUNNING));
        event(NAGIOS, "export-job", "exports/77", "{\"exportJobId\":\"77\",\"simulationId\":\"1001\",\"dataId\":\"SimID_1001_0_\","
                + "\"state\":\"completed\",\"progress\":1.0,\"format\":\"CSV\",\"location\":\"https://x/y.zip\"}");
        event(null, "announcement", "announcement", EventLogPayloads.announcement("maintenance at noon"));
        event(null, "announcement", "announcement", EventLogPayloads.announcement(null));

        EventPage page = api.listMyEvents(head.nextCursor(), 500);
        assertEquals(4, page.items().size(), "only what came after the head");
        List<MessageEvent> domain = page.items().stream().map(e -> EventMapper.toDomain(e, NAGIOS_USER)).toList();

        SimulationJobStatusEvent job = assertInstanceOf(SimulationJobStatusEvent.class, domain.get(0));
        assertEquals(new KeyValue("1001"), job.getVCSimulationIdentifier().getSimulationKey());
        assertTrue(job.getJobStatus().getSchedulerStatus().isRunning());
        assertEquals(0.5, job.getProgress());
        ExportEvent export = assertInstanceOf(ExportEvent.class, domain.get(1));
        assertEquals(77L, export.getJobID());
        assertEquals("https://x/y.zip", export.getLocation());
        VCellMessageEvent broadcast = assertInstanceOf(VCellMessageEvent.class, domain.get(2));
        assertEquals("maintenance at noon", broadcast.getMessageData().getData());
        assertEquals(null, domain.get(3), "a cleared announcement shows nothing, as v0");

        EventPage empty = api.listMyEvents(page.nextCursor(), 500);
        assertTrue(empty.items().isEmpty());
        assertNotNull(empty.nextCursor(), "every answer carries a cursor");
    }

    @Test
    public void anExpiredCursorCarriesAHeadCursorTheDesktopCanRead() throws Exception {
        long before = event(NAGIOS, "simulation-job", "simulations/1001/jobs/0", jobPayload(JobState.COMPLETED));
        UsersAccountsApi api = alice();
        String expired = eventsService.sealCursor(NAGIOS, 0, Instant.now().minus(retention).minusSeconds(60));

        ApiException gone = assertThrows(ApiException.class, () -> api.listMyEvents(expired, 500));
        assertEquals(410, gone.getCode());
        // as the desktop reads it (SimulationControllerV2Facade.problemOf)
        Problem problem = new CustomObjectMapper().readValue(gone.getResponseBody(), Problem.class);
        assertEquals(ProblemType.CURSOR_EXPIRED, ProblemType.fromType(problem.type()));
        assertNotNull(problem.cursor());
        assertEquals(before, eventsService.openCursor(NAGIOS, problem.cursor()).lastId());

        long after = event(NAGIOS, "simulation-job", "simulations/1001/jobs/0", jobPayload(JobState.WAITING));
        EventPage resumed = api.listMyEvents(problem.cursor(), 500);
        assertEquals(List.of(String.valueOf(after)), resumed.items().stream().map(Event::eventId).toList(),
                "the desktop continues from the problem's cursor");
    }

    /**
     * #2367: a cursor of the right form that this server cannot open for this caller (sealed for another user here; in
     * practice one issued before a server change) is 410 with a head cursor, not 400, so the desktop takes its expiry
     * path: it resyncs and continues from the problem's cursor instead of retrying a cursor that never opens.
     */
    @Test
    public void aCursorThatDoesNotOpenIs410WithAHeadCursorTheDesktopContinuesFrom() throws Exception {
        long before = event(NAGIOS, "simulation-job", "simulations/1001/jobs/0", jobPayload(JobState.COMPLETED));
        UsersAccountsApi api = alice();
        String someoneElses = eventsService.sealCursor(TestEndpointUtils.administratorUser.getID(), 0, Instant.now());

        ApiException gone = assertThrows(ApiException.class, () -> api.listMyEvents(someoneElses, 500));
        assertEquals(410, gone.getCode(), "not 400: the desktop must resync, not retry");
        Problem problem = new CustomObjectMapper().readValue(gone.getResponseBody(), Problem.class);
        assertEquals(ProblemType.CURSOR_EXPIRED, ProblemType.fromType(problem.type()));
        assertNotNull(problem.cursor());
        assertEquals(before, eventsService.openCursor(NAGIOS, problem.cursor()).lastId(), "a head cursor for this caller");

        long after = event(NAGIOS, "simulation-job", "simulations/1001/jobs/0", jobPayload(JobState.WAITING));
        EventPage resumed = api.listMyEvents(problem.cursor(), 500);
        assertEquals(List.of(String.valueOf(after)), resumed.items().stream().map(Event::eventId).toList());
    }

    @Test
    public void aMalformedCursorIsStill400InvalidCursor() throws Exception {
        UsersAccountsApi api = alice();
        ApiException refused = assertThrows(ApiException.class, () -> api.listMyEvents("not a cursor", 500));
        assertEquals(400, refused.getCode(), "the desktop's invalid-cursor path: resync, then the head");
        Problem problem = new CustomObjectMapper().readValue(refused.getResponseBody(), Problem.class);
        assertTrue(problem.errors().stream().anyMatch(e -> "invalid-cursor".equals(e.code())));
    }
}
