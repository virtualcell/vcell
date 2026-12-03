package org.vcell.restq.services.Exports;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.ResultSet;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

import cbit.vcell.export.server.ExportFormat;
import cbit.vcell.resource.PropertyLoader;
import cbit.vcell.solver.VCSimulationDataIdentifier;
import cbit.vcell.solver.VCSimulationIdentifier;
import com.fasterxml.jackson.databind.JsonNode;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.vcell.api.mapping.events.WireJson;
import org.vcell.restq.TestEndpointUtils;
import org.vcell.restq.activemq.ExportRequestListenerMQ;
import org.vcell.restq.config.CDIVCellConfigProvider;
import org.vcell.restq.db.AgroalConnectionFactory;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.User;
import org.vcell.util.document.VCellServerID;

/**
 * The export pod's event-log writer (docs/api-v2-run-control-design.md §3.2, the {@code export-job} row), driven through
 * the real {@link ServerExportEventController} as the export pipeline drives it: the event goes to the requester, of
 * this site, with the {@code ExportJobEvent} body; progress at most once per 10 s per job, transitions always; every
 * payload within 4,000 bytes. The requester here is not the simulation's owner.
 */
@QuarkusTest
public class ExportEventLogWriterTest {

    /** The administrator's simulation, exported by vcellNagios: the event's owner must be the requester. */
    static final User OWNER = TestEndpointUtils.administratorUser;
    static final User REQUESTER = TestEndpointUtils.vcellNagiosUser;
    static final KeyValue SIM_KEY = new KeyValue("597714292");

    @Inject
    ServerExportEventController controller;

    @Inject
    ExportEventLogWriter writer;

    @Inject
    AgroalConnectionFactory agroalConnectionFactory;

    final AtomicLong clock = new AtomicLong(1_000_000L);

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
        sql("DELETE FROM vc_eventlog");
        writer.setClockForTesting(clock::get);
    }

    @AfterEach
    public void cleanup() throws Exception {
        sql("DELETE FROM vc_eventlog");
        writer.setClockForTesting(System::currentTimeMillis);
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

    record Row(long ownerRef, String serverID, String eventType, String subject, String payload) {
    }

    /** The rows written so far, once the writer thread has handled everything handed to it. */
    List<Row> rows() throws Exception {
        assertTrue(writer.awaitIdleForTesting(Duration.ofSeconds(30)), "the writer thread drained");
        List<Row> rows = new ArrayList<>();
        Connection con = agroalConnectionFactory.getConnection(new Object());
        try (ResultSet rs = con.prepareStatement("SELECT ownerRef, serverID, eventType, subject, payload FROM vc_eventlog ORDER BY id").executeQuery()) {
            while (rs.next()) {
                rows.add(new Row(rs.getLong(1), rs.getString(2), rs.getString(3), rs.getString(4), rs.getString(5)));
            }
        } finally {
            con.close();
        }
        return rows;
    }

    static ExportRequestListenerMQ.ExportJob job(long id) {
        return new ExportRequestListenerMQ.ExportJob(id, REQUESTER, null, new VCSimulationIdentifier(SIM_KEY, OWNER), 0,
                ExportFormat.CSV, null, null, null, null, "sim", "app");
    }

    /**
     * A whole export: assembling (when the job is accepted), started, progress, completed. The simulation's owner (2) is
     * not the requester (3), so an owner taken from the simulation fails it. Negative control (recorded in the PR): with
     * the progress interval removed, the coalesced progress events are written too and this test fails.
     */
    @Test
    public void anExportWritesItsEventsToTheRequesterWithProgressCoalesced() throws Exception {
        long jobId = 1732900000123L;
        VCSimulationDataIdentifier data = new VCSimulationDataIdentifier(new VCSimulationIdentifier(SIM_KEY, OWNER), 0);
        controller.addServerExportListener(job(jobId));          // assembling
        controller.fireExportStarted(jobId, data, "CSV");        // started
        controller.fireExportProgress(jobId, data, "CSV", 0.1);  // progress: written
        clock.addAndGet(4_000);
        controller.fireExportProgress(jobId, data, "CSV", 0.2);  // 4 s later: coalesced
        clock.addAndGet(5_000);
        controller.fireExportProgress(jobId, data, "CSV", 0.3);  // 9 s after the first: coalesced
        clock.addAndGet(2_000);
        controller.fireExportProgress(jobId, data, "CSV", 0.4);  // 11 s after the first: written
        controller.fireExportCompleted(jobId, data, "CSV", "https://example.org/x.csv", null);   // always

        List<Row> rows = rows();
        List<String> states = new ArrayList<>();
        for (Row row : rows) {
            assertEquals(Long.parseLong(REQUESTER.getID().toString()), row.ownerRef(), "the requester, not the simulation's owner");
            assertEquals(VCellServerID.getSystemServerID().toString(), row.serverID());
            assertEquals("export-job", row.eventType());
            assertEquals("exports/" + jobId, row.subject());
            assertTrue(row.payload().getBytes(StandardCharsets.UTF_8).length <= 4000);
            JsonNode body = WireJson.MAPPER.readTree(row.payload());
            assertEquals(String.valueOf(jobId), body.get("exportJobId").asText());
            assertEquals(SIM_KEY.toString(), body.get("simulationId").asText());
            assertTrue(!body.has("type") && !body.has("eventId") && !body.has("occurredAt"), "body only");
            states.add(body.get("state").asText() + (body.has("progress") ? ":" + body.get("progress").asText() : ""));
        }
        assertEquals(List.of("assembling", "started", "progress:0.1", "progress:0.4", "completed"), states);
        JsonNode completed = WireJson.MAPPER.readTree(rows.get(rows.size() - 1).payload());
        assertEquals("https://example.org/x.csv", completed.get("location").asText());
        assertEquals("CSV", completed.get("format").asText());
    }

    /** A failure whose message is longer than an event allows is still written, its message cut to fit. */
    @Test
    public void aLongFailureMessageIsCutToFit() throws Exception {
        long jobId = 42L;
        VCSimulationDataIdentifier data = new VCSimulationDataIdentifier(new VCSimulationIdentifier(SIM_KEY, OWNER), 0);
        controller.addServerExportListener(job(jobId));
        controller.fireExportFailed(jobId, data, "CSV", "ünïcödé failure ".repeat(500));
        List<Row> rows = rows();
        assertEquals(2, rows.size());
        Row failed = rows.get(1);
        assertTrue(failed.payload().getBytes(StandardCharsets.UTF_8).length <= 4000, failed.payload().length() + " chars");
        JsonNode body = WireJson.MAPPER.readTree(failed.payload());
        assertEquals("failed", body.get("state").asText());
        assertEquals(1000, body.get("location").asText().length());
    }

    /**
     * The database write is not under the controller's lock (review of #2340): with the writer's insert blocked, the
     * controller's callbacks for this and other exports, and accepting a new export, all return at once; once the insert
     * is released, each job's events are written in the order they happened. Negative control (recorded in the PR): with
     * the insert made inside {@code fireExportEvent}'s lock again, the second export's callbacks wait for the first's
     * insert and this test fails on its timeout.
     */
    @Test
    public void aBlockedInsertNeverHoldsTheControllerAndOrderIsKept() throws Exception {
        CountDownLatch release = new CountDownLatch(1);
        List<String> written = Collections.synchronizedList(new ArrayList<>());
        writer.setInserterForTesting((owner, site, type, subject, payload) -> {
            release.await(60, TimeUnit.SECONDS);
            written.add(subject + " " + WireJson.MAPPER.readTree(payload).get("state").asText());
        }, agroalConnectionFactory);
        try {
            VCSimulationDataIdentifier data = new VCSimulationDataIdentifier(new VCSimulationIdentifier(SIM_KEY, OWNER), 0);
            CompletableFuture<Void> callbacks = CompletableFuture.runAsync(() -> {
                controller.addServerExportListener(job(501L));        // the first insert blocks on the writer thread
                controller.fireExportStarted(501L, data, "CSV");
                controller.addServerExportListener(job(502L));        // another export is accepted meanwhile
                controller.fireExportStarted(502L, data, "CSV");
                controller.fireExportCompleted(502L, data, "CSV", "https://example.org/502.csv", null);
                controller.fireExportCompleted(501L, data, "CSV", "https://example.org/501.csv", null);
            });
            callbacks.get(5, TimeUnit.SECONDS);   // returns although no insert has finished
            assertEquals(List.of(), written, "nothing written yet: the insert is blocked");
        } finally {
            release.countDown();
            assertTrue(writer.awaitIdleForTesting(Duration.ofSeconds(30)));
            writer.setInserterForTesting(null, agroalConnectionFactory);
        }
        assertEquals(List.of("exports/501 assembling", "exports/501 started", "exports/502 assembling",
                "exports/502 started", "exports/502 completed", "exports/501 completed"), written, "in order");
    }

    /** The writer never fails the export: an event it cannot write is lost and logged. */
    @Test
    public void aWriteFailureNeverReachesTheExport() throws Exception {
        sql("ALTER TABLE vc_eventlog RENAME TO vc_eventlog_away");
        try {
            long jobId = 43L;
            VCSimulationDataIdentifier data = new VCSimulationDataIdentifier(new VCSimulationIdentifier(SIM_KEY, OWNER), 0);
            controller.addServerExportListener(job(jobId));
            controller.fireExportStarted(jobId, data, "CSV");
            controller.fireExportCompleted(jobId, data, "CSV", "https://example.org/y.csv", null);   // no exception
            assertTrue(writer.awaitIdleForTesting(Duration.ofSeconds(30)));   // the writes failed while the table was away
        } finally {
            sql("ALTER TABLE vc_eventlog_away RENAME TO vc_eventlog");
        }
        assertEquals(List.of(), rows());
        // an event without a requester key is never written as an every-user event
        assertEquals(false, writer.write(new cbit.rmi.event.ExportEvent(this, 44L, new User("nobody", null), "d", SIM_KEY,
                cbit.vcell.export.server.ExportEnums.ExportProgressType.EXPORT_START, "CSV", null, null), 0L));
        assertNull(rows().stream().findFirst().orElse(null));
    }
}
