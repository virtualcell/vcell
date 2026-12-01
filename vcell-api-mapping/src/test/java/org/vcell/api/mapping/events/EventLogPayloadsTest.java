package org.vcell.api.mapping.events;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.vcell.api.mapping.simulations.JobFixtures.OWNER;
import static org.vcell.api.mapping.simulations.JobFixtures.SIM_KEY;
import static org.vcell.api.mapping.simulations.JobFixtures.job;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.ZoneOffset;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.vcell.api.dto.events.AnnouncementEvent;
import org.vcell.api.dto.events.Event;
import org.vcell.api.dto.events.ExportJobEvent;
import org.vcell.api.dto.events.ExportJobState;
import org.vcell.api.dto.events.SimulationJobEvent;
import org.vcell.api.dto.simulations.SimulationJob;
import org.vcell.api.mapping.simulations.SimulationJobMapper;

import com.fasterxml.jackson.databind.JsonNode;

import cbit.rmi.event.ExportEvent;
import cbit.vcell.export.server.ExportEnums.ExportProgressType;
import cbit.vcell.server.SimulationJobStatus.SchedulerStatus;
import cbit.vcell.solver.server.SimulationMessage;

/**
 * The stored bodies of event-log rows and the wire events the reader rebuilds from them (design §3.3; proposal §3.4):
 * the envelope comes from the row, the body round-trips, every writer here stays within 4,000 bytes, and a row of a
 * type this server does not know is left out.
 */
@Tag("Fast")
public class EventLogPayloadsTest {

    private static final Instant INSERTED = Instant.parse("2026-12-01T06:00:05Z");

    @Test
    public void aSimulationJobBodyIsTheJobRecordAndTheEnvelopeComesFromTheRow() throws Exception {
        SimulationJob job = SimulationJobMapper.toDto(
                job(0, 48, SchedulerStatus.RUNNING, SimulationMessage.solverProgressPhase("solving"), true), 3, 0.37, null, true);
        String payload = WireJson.MAPPER.writeValueAsString(job);   // what sched (3b) stores

        Event event = EventLogPayloads.toEvent(SimulationJobEvent.TYPE, "1001", INSERTED, payload);
        SimulationJobEvent e = assertInstanceOf(SimulationJobEvent.class, event);
        assertEquals("simulation-job", e.type());
        assertEquals("1001", e.eventId());
        assertEquals(INSERTED.atOffset(ZoneOffset.UTC), e.occurredAt());
        assertEquals(job, e.job());
    }

    @Test
    public void anExportJobBodyRoundTripsWithoutItsEnvelope() throws Exception {
        for (ExportProgressType type : ExportProgressType.values()) {
            ExportEvent original = new ExportEvent(this, 1732900000123L, OWNER, "SimID_301234567_0_", SIM_KEY, type, "CSV",
                    type == ExportProgressType.EXPORT_COMPLETE ? "https://example.org/1732900000123.zip" : null,
                    type == ExportProgressType.EXPORT_PROGRESS ? 0.5 : null);
            String payload = EventLogPayloads.exportJob(original);
            JsonNode stored = WireJson.MAPPER.readTree(payload);
            assertFalse(stored.has("type") || stored.has("eventId") || stored.has("occurredAt"), "body only: " + payload);

            ExportJobEvent e = assertInstanceOf(ExportJobEvent.class,
                    EventLogPayloads.toEvent(ExportJobEvent.TYPE, "1002", INSERTED, payload));
            assertEquals(EventMapper.toDto(original, "1002", INSERTED.atOffset(ZoneOffset.UTC)), e, type.name());
        }
    }

    @Test
    public void anExportJobBodyIsBoundedToFourThousandBytes() throws Exception {
        // a failure's message travels as location; a long multi-byte one must not make the event unwritable
        String longMessage = "é".repeat(5000);
        ExportEvent failed = new ExportEvent(this, 7L, OWNER, "SimID_301234567_0_", SIM_KEY, ExportProgressType.EXPORT_FAILURE,
                "CSV", longMessage, null);
        String payload = EventLogPayloads.exportJob(failed);
        assertNotNull(payload);
        assertTrue(payload.getBytes(StandardCharsets.UTF_8).length <= EventLogPayloads.MAX_BYTES, payload.length() + " chars");
        ExportJobEvent e = (ExportJobEvent) EventLogPayloads.toEvent(ExportJobEvent.TYPE, "9", INSERTED, payload);
        assertEquals(ExportJobState.FAILED, e.state());
        assertEquals(longMessage.substring(0, EventLogPayloads.LOCATION_FALLBACK_CHARS), e.location(), "cut, not dropped");
        assertEquals("7", e.exportJobId());

        // too long even when cut (a 3,000-byte data id beside 1,000 characters of 4-byte emoji): the location is left
        // out, the rest kept
        String huge = "😀".repeat(2000);
        ExportEvent failed2 = new ExportEvent(this, 8L, OWNER, "x".repeat(3000), SIM_KEY, ExportProgressType.EXPORT_FAILURE,
                "CSV", huge, null);
        String payload2 = EventLogPayloads.exportJob(failed2);
        assertNotNull(payload2);
        assertTrue(EventLogPayloads.fits(payload2));
        ExportJobEvent e2 = (ExportJobEvent) EventLogPayloads.toEvent(ExportJobEvent.TYPE, "10", INSERTED, payload2);
        assertNull(e2.location(), "left out when cutting is not enough");
        assertEquals(ExportJobState.FAILED, e2.state());
        assertEquals("x".repeat(3000), e2.dataId());

        // a cut never splits a surrogate pair
        assertEquals("a", EventLogPayloads.cut("a😀", 2));
    }

    @Test
    public void anAnnouncementBodyAndAClearedOne() {
        AnnouncementEvent set = (AnnouncementEvent) EventLogPayloads.toEvent(AnnouncementEvent.TYPE, "11", INSERTED,
                EventLogPayloads.announcement("Maintenance \"tonight\"\nat 5"));
        assertEquals("Maintenance \"tonight\"\nat 5", set.message());
        assertEquals("{}", EventLogPayloads.announcement(null));
        AnnouncementEvent cleared = (AnnouncementEvent) EventLogPayloads.toEvent(AnnouncementEvent.TYPE, "12", INSERTED, "{}");
        assertNull(cleared.message(), "null message = cleared");
    }

    @Test
    public void theLongestAllowedAnnouncementFitsItsEvent() {
        // the worst case per character under AnnouncementMapper's rules: 3 bytes (a BMP character above U+07FF), and a
        // quote or a line break escaped to 2
        for (String c : new String[]{"€", "\"", "\n", "\\", "😀"}) {
            String message = "a" + c.repeat((AnnouncementMapper.MAX_MESSAGE_CHARS - 1) / c.length());   // not blank
            assertTrue(AnnouncementMapper.validate(new org.vcell.api.dto.events.Announcement(message, null)).isEmpty(), c);
            String payload = EventLogPayloads.announcement(message);
            assertTrue(EventLogPayloads.fits(payload), c + ": " + payload.getBytes(StandardCharsets.UTF_8).length + " bytes");
            assertTrue(message.getBytes(StandardCharsets.UTF_8).length <= 4000, c + ": fits vc_announcement.message");
        }
    }

    @Test
    public void aRowOfATypeThisServerDoesNotKnowIsLeftOut() {
        assertNull(EventLogPayloads.toEvent("data-job", "13", INSERTED, "{\"anything\":1}"));
    }

    @Test
    public void anUnreadablePayloadIsRefused() {
        assertThrows(IllegalArgumentException.class, () -> EventLogPayloads.toEvent(SimulationJobEvent.TYPE, "14", INSERTED, "not json"));
        assertThrows(IllegalArgumentException.class, () -> EventLogPayloads.toEvent(ExportJobEvent.TYPE, "15", INSERTED, "{}"));
    }

    @Test
    public void unknownFieldsOfANewerWriterAreIgnored() {
        AnnouncementEvent e = (AnnouncementEvent) EventLogPayloads.toEvent(AnnouncementEvent.TYPE, "16", INSERTED,
                "{\"message\":\"hi\",\"severity\":\"info\"}");
        assertEquals("hi", e.message());
    }
}
