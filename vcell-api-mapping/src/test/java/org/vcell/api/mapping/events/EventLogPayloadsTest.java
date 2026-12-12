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
        // a failure's message travels as location; a long one must not make the event unwritable
        String longMessage = "x".repeat(5000);
        ExportEvent failed = new ExportEvent(this, 7L, OWNER, "SimID_301234567_0_", SIM_KEY, ExportProgressType.EXPORT_FAILURE,
                "CSV", longMessage, null);
        String payload = EventLogPayloads.exportJob(failed);
        assertNotNull(payload);
        assertTrue(EventLogPayloads.storedLength(payload) <= EventLogPayloads.MAX_BYTES, payload.length() + " chars");
        ExportJobEvent e = (ExportJobEvent) EventLogPayloads.toEvent(ExportJobEvent.TYPE, "9", INSERTED, payload);
        assertEquals(ExportJobState.FAILED, e.state());
        assertEquals(longMessage.substring(0, EventLogPayloads.LOCATION_FALLBACK_CHARS), e.location(), "cut, not dropped");
        assertEquals("7", e.exportJobId());

        // the bound is on the stored (ASCII-escaped) form: 1,000 characters of "é" are 2,000 bytes of UTF-8 but 6,000
        // as stored, so the location is cut further (halved to 500 characters, 3,000 bytes). Control: by UTF-8 bytes
        // the 1,000-character cut would "fit".
        String accented = "é".repeat(5000);
        String payload3 = EventLogPayloads.exportJob(new ExportEvent(this, 9L, OWNER, "SimID_301234567_0_", SIM_KEY,
                ExportProgressType.EXPORT_FAILURE, "CSV", accented, null));
        assertNotNull(payload3);
        assertTrue(EventLogPayloads.storedLength(payload3) <= EventLogPayloads.MAX_BYTES);
        assertEquals(accented.substring(0, EventLogPayloads.LOCATION_FALLBACK_CHARS / 2),
                ((ExportJobEvent) EventLogPayloads.toEvent(ExportJobEvent.TYPE, "10", INSERTED, payload3)).location());
        String cutBody = WireJson.MAPPER.writeValueAsString(java.util.Map.of("location", accented.substring(0, EventLogPayloads.LOCATION_FALLBACK_CHARS)));
        assertTrue(cutBody.getBytes(StandardCharsets.UTF_8).length <= EventLogPayloads.MAX_BYTES, "control: fits by UTF-8 bytes");
        assertFalse(EventLogPayloads.fits(cutBody), "but not as stored");

        // too long even when cut (a 3,000-byte data id beside 1,000 characters of 4-byte emoji): the location is left
        // out, the rest kept
        String huge = "😀".repeat(2000);
        ExportEvent failed2 = new ExportEvent(this, 8L, OWNER, "x".repeat(3000), SIM_KEY, ExportProgressType.EXPORT_FAILURE,
                "CSV", huge, null);
        String payload2 = EventLogPayloads.exportJob(failed2);
        assertNotNull(payload2);
        assertTrue(EventLogPayloads.fits(payload2));
        ExportJobEvent e2 = (ExportJobEvent) EventLogPayloads.toEvent(ExportJobEvent.TYPE, "10", INSERTED, payload2);
        assertNotNull(e2.location(), "halved until it fits, not left out");
        assertTrue(huge.startsWith(e2.location()) && e2.location().length() > 16 && e2.location().length() < EventLogPayloads.LOCATION_FALLBACK_CHARS, e2.location().length() + " chars");
        assertEquals(ExportJobState.FAILED, e2.state());
        assertEquals("x".repeat(3000), e2.dataId());

        // left out when no cut longer than 16 characters fits: a data id that leaves room for fewer than 17 emoji
        int room = EventLogPayloads.MAX_BYTES - EventLogPayloads.storedLength(EventLogPayloads.exportJob(new ExportEvent(this, 8L,
                OWNER, "", SIM_KEY, ExportProgressType.EXPORT_FAILURE, "CSV", null, null)));
        ExportEvent failed3 = new ExportEvent(this, 8L, OWNER, "x".repeat(room - 100), SIM_KEY,
                ExportProgressType.EXPORT_FAILURE, "CSV", huge, null);
        String payload4 = EventLogPayloads.exportJob(failed3);
        assertTrue(EventLogPayloads.fits(payload4));
        assertNull(((ExportJobEvent) EventLogPayloads.toEvent(ExportJobEvent.TYPE, "11", INSERTED, payload4)).location(),
                "left out when cutting is not enough");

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
    public void everyAcceptedAnnouncementFitsBothColumnsAsStored() {
        // vc_announcement.message and the event payload are stored ASCII-escaped (database-design-patterns.md,
        // "Character set"): every message the validator accepts fits both; an ASCII one of the full length always does
        for (String c : new String[]{"x", "\"", "\n", "\\", "é", "€", "→", "😀"}) {
            for (int n = 1; n <= AnnouncementMapper.MAX_MESSAGE_CHARS; n += 37) {
                String message = "a" + c.repeat((n - 1) / c.length());   // not blank
                boolean accepted = AnnouncementMapper.validate(new org.vcell.api.dto.events.Announcement(message, null)).isEmpty();
                if (accepted) {
                    assertTrue(AnnouncementMapper.storedLength(message) <= 4000, c + " x" + n);
                    assertTrue(EventLogPayloads.fits(EventLogPayloads.announcement(message)), c + " x" + n);
                } else {
                    assertTrue(c.charAt(0) > 0x7F, c + " x" + n + ": an ASCII message within the length limit is accepted");
                }
            }
            String longest = "a" + c.repeat((AnnouncementMapper.MAX_MESSAGE_CHARS - 1) / c.length());
            if (c.charAt(0) <= 0x7F) {
                assertTrue(AnnouncementMapper.validate(new org.vcell.api.dto.events.Announcement(longest, null)).isEmpty(), c);
            }
        }
    }

    @Test
    public void anAnnouncementTooLongAsStoredIsTooLong() {
        // 700 arrows: within 1,000 characters and 2,100 bytes of UTF-8 (the old measure, the control), but 4,200 bytes
        // stored as escapes
        String message = "→".repeat(700);
        assertTrue(message.getBytes(StandardCharsets.UTF_8).length <= 4000, "control: fits by UTF-8 bytes");
        assertEquals(4200, AnnouncementMapper.storedLength(message));
        var errors = AnnouncementMapper.validate(new org.vcell.api.dto.events.Announcement(message, null));
        assertEquals(1, errors.size());
        assertEquals(org.vcell.api.dto.problem.FieldError.TOO_LONG, errors.get(0).code());
        // stored lengths: a backslash doubled, a control character escaped, a surrogate pair two escapes
        assertEquals(2, AnnouncementMapper.storedLength("\\"));
        assertEquals(12, AnnouncementMapper.storedLength("😀"));
        assertEquals(1, AnnouncementMapper.storedLength("\t"));
        assertEquals(12 + 2, EventLogPayloads.storedLength("\"😀\""));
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
