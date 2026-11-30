package org.vcell.api.mapping.events;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.vcell.api.mapping.simulations.JobFixtures.OWNER;
import static org.vcell.api.mapping.simulations.JobFixtures.SIM_KEY;
import static org.vcell.api.mapping.simulations.JobFixtures.assertSameOnTheWire;
import static org.vcell.api.mapping.simulations.JobFixtures.job;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.vcell.api.dto.events.AnnouncementEvent;
import org.vcell.api.dto.events.Event;
import org.vcell.api.dto.events.EventPage;
import org.vcell.api.dto.events.ExportJobEvent;
import org.vcell.api.dto.events.ExportJobState;
import org.vcell.api.dto.events.SimulationJobEvent;
import org.vcell.api.dto.events.UnknownEvent;
import org.vcell.api.dto.simulations.JobState;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import cbit.rmi.event.ExportEvent;
import cbit.rmi.event.MessageEvent;
import cbit.rmi.event.SimulationJobStatusEvent;
import cbit.rmi.event.VCellMessageEvent;
import cbit.vcell.export.server.ExportEnums.ExportProgressType;
import cbit.vcell.server.SimulationJobStatus.SchedulerStatus;
import cbit.vcell.solver.Simulation;
import cbit.vcell.solver.server.SimulationMessage;

/**
 * DB-free round trips of {@link EventMapper}: each event, domain → wire → JSON payload → wire → domain, and an
 * event type or state added later arriving at an old client (design §5.1).
 */
@Tag("Fast")
public class EventMapperTest {

    private static final ObjectMapper JSON = WireJson.MAPPER;
    private static final OffsetDateTime AT = OffsetDateTime.of(2026, 11, 30, 12, 0, 5, 0, ZoneOffset.UTC);

    private static Event throughJson(Event event) throws Exception {
        return JSON.readValue(JSON.writeValueAsString(event), Event.class);
    }

    @Test
    public void aSimulationJobEventRoundTripsThroughItsPayload() throws Exception {
        SimulationJobStatusEvent original = new SimulationJobStatusEvent(this, Simulation.createSimulationID(SIM_KEY),
                job(0, 48, SchedulerStatus.RUNNING, SimulationMessage.solverProgressPhase("solving"), true),
                0.37, 86400, 12.5, OWNER.getName());
        SimulationJobEvent dto = EventMapper.toDto(original, 3, "1001", AT);
        assertEquals("3", dto.job().runId());
        JsonNode payload = JSON.readTree(JSON.writeValueAsString(dto));
        assertEquals("simulation-job", payload.get("type").asText());
        assertEquals("running", payload.get("job").get("state").asText());
        assertEquals("2026-11-30T12:00:05Z", payload.get("occurredAt").asText());

        Event read = throughJson(dto);
        assertEquals(dto, read);
        SimulationJobStatusEvent back = assertInstanceOf(SimulationJobStatusEvent.class, EventMapper.toDomain(read, OWNER));
        assertSameOnTheWire(original.getJobStatus(), back.getJobStatus());
        assertEquals(original.getProgress(), back.getProgress());
        assertEquals(original.getEstimatedTime(), back.getEstimatedTime());
        assertEquals(original.getUsername(), back.getUsername());
        assertEquals(original.getVCSimulationIdentifier(), back.getVCSimulationIdentifier());
    }

    @Test
    public void anExportJobEventRoundTripsThroughItsPayload() throws Exception {
        for (ExportProgressType type : ExportProgressType.values()) {
            ExportEvent original = new ExportEvent(this, 1732900000123L, OWNER, "SimID_301234567_0_", SIM_KEY, type,
                    "CSV", type == ExportProgressType.EXPORT_COMPLETE ? "https://example.org/1732900000123.zip" : null,
                    type == ExportProgressType.EXPORT_PROGRESS ? 0.5 : null);
            ExportJobEvent dto = EventMapper.toDto(original, "1002", AT);
            assertEquals("export-job", JSON.readTree(JSON.writeValueAsString(dto)).get("type").asText());
            Event read = throughJson(dto);
            assertEquals(dto, read);
            ExportEvent back = assertInstanceOf(ExportEvent.class, EventMapper.toDomain(read, OWNER));
            assertEquals(original.getJobID(), back.getJobID());
            assertEquals(original.getEventType(), back.getEventType());
            assertEquals(original.getDataKey(), back.getDataKey());
            assertEquals(original.getDataIdString(), back.getDataIdString());
            assertEquals(original.getFormat(), back.getFormat());
            assertEquals(original.getLocation(), back.getLocation());
            assertEquals(original.getProgress(), back.getProgress());
            assertEquals(original.getUser(), back.getUser());
        }
    }

    @Test
    public void anAnnouncementRoundTripsAndAClearedOneIsIgnored() throws Exception {
        AnnouncementEvent dto = EventMapper.announcement("Maintenance on Saturday", "1003", AT);
        Event read = throughJson(dto);
        assertEquals(dto, read);
        VCellMessageEvent back = assertInstanceOf(VCellMessageEvent.class, EventMapper.toDomain(read, OWNER));
        assertEquals(VCellMessageEvent.VCELL_MESSAGEEVENT_TYPE_BROADCAST, back.getEventTypeID());
        assertEquals("Maintenance on Saturday", back.getMessageData().getData());

        AnnouncementEvent cleared = EventMapper.announcement(null, "1004", AT);
        assertEquals(cleared, throughJson(cleared));
        assertNull(EventMapper.toDomain(cleared, OWNER));
    }

    @Test
    public void anUnknownEventTypeReachingAnOldClientIsUnknownAndIgnored() throws Exception {
        String json = "{\"type\":\"data-job\",\"eventId\":\"1005\",\"occurredAt\":\"2026-11-30T12:00:05Z\","
                + "\"dataJobId\":\"77\",\"state\":\"completed\"}";
        Event read = JSON.readValue(json, Event.class);
        UnknownEvent unknown = assertInstanceOf(UnknownEvent.class, read);
        assertEquals("data-job", unknown.type());
        assertEquals("1005", unknown.eventId());
        assertEquals(AT, unknown.occurredAt());
        assertNull(EventMapper.toDomain(read, OWNER));
    }

    @Test
    public void aPageWithAnUnknownEventKeepsTheOthers() throws Exception {
        ObjectNode page = (ObjectNode) JSON.readTree(JSON.writeValueAsString(new EventPage(List.of(
                EventMapper.announcement("hello", "1", AT)), "cursor-1", false)));
        page.withArray("items").addObject().put("type", "added-later").put("eventId", "2").put("occurredAt", AT.toString());
        EventPage read = JSON.treeToValue(page, EventPage.class);
        assertEquals(2, read.items().size());
        assertInstanceOf(AnnouncementEvent.class, read.items().get(0));
        assertInstanceOf(UnknownEvent.class, read.items().get(1));
        List<MessageEvent> delivered = read.items().stream().map(e -> EventMapper.toDomain(e, OWNER))
                .filter(java.util.Objects::nonNull).toList();
        assertEquals(1, delivered.size());
        assertEquals("cursor-1", read.nextCursor());
    }

    @Test
    public void aStateAddedLaterIsUnknownAndTheEventIgnored() throws Exception {
        ObjectNode job = (ObjectNode) JSON.readTree(JSON.writeValueAsString(EventMapper.toDto(new SimulationJobStatusEvent(
                this, Simulation.createSimulationID(SIM_KEY), job(0, SchedulerStatus.RUNNING, "r", false), null, null,
                OWNER.getName()), 3, "1006", AT)));
        ((ObjectNode) job.get("job")).put("state", "suspended");
        SimulationJobEvent read = assertInstanceOf(SimulationJobEvent.class, JSON.treeToValue(job, Event.class));
        assertEquals(JobState.UNKNOWN, read.job().state());
        assertNull(EventMapper.toDomain(read, OWNER));

        ObjectNode export = (ObjectNode) JSON.readTree(JSON.writeValueAsString(new ExportJobEvent("1007", AT, "5", null,
                null, ExportJobState.STARTED, null, "CSV", null)));
        export.put("state", "queued");
        ExportJobEvent readExport = assertInstanceOf(ExportJobEvent.class, JSON.treeToValue(export, Event.class));
        assertEquals(ExportJobState.UNKNOWN, readExport.state());
        assertNull(EventMapper.toDomain(readExport, OWNER));
    }

    @Test
    public void unknownFieldsAreIgnored() throws Exception {
        ObjectNode node = (ObjectNode) JSON.readTree(JSON.writeValueAsString(EventMapper.announcement("hi", "1008", AT)));
        node.put("addedLater", true);
        assertTrue(JSON.treeToValue(node, Event.class) instanceof AnnouncementEvent);
    }
}
