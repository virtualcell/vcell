package org.vcell.api.mapping.simulations;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.vcell.api.dto.problem.ProblemType;
import org.vcell.api.dto.simulations.DocumentLink;
import org.vcell.api.dto.simulations.JobState;
import org.vcell.api.dto.simulations.RunRequestKind;
import org.vcell.api.dto.simulations.RunRequestState;
import org.vcell.api.dto.simulations.SimulationJob;
import org.vcell.api.dto.simulations.SimulationJobPage;
import org.vcell.api.dto.simulations.SimulationJobSummary;
import org.vcell.api.dto.simulations.SimulationRun;
import org.vcell.api.dto.simulations.SimulationRunRequest;
import org.vcell.api.dto.simulations.SimulationRunStatus;
import org.vcell.api.dto.simulations.SimulationRunStatuses;
import org.vcell.api.dto.simulations.SimulationState;
import org.vcell.api.mapping.events.WireJson;
import org.vcell.api.mapping.problem.ProblemMapper;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/** The simulations records as JSON: wire values, and enum values added later (style §2.2 rule 1). */
@Tag("Fast")
public class SimulationsJsonTest {

    private static final ObjectMapper JSON = WireJson.MAPPER;
    private static final OffsetDateTime T = OffsetDateTime.of(2026, 11, 30, 12, 0, 0, 0, ZoneOffset.UTC);

    private static <T> T roundTrip(T value, Class<T> type) throws Exception {
        return JSON.readValue(JSON.writeValueAsString(value), type);
    }

    @Test
    public void enumWireValuesAreLowercaseAndKebabCase() throws Exception {
        for (JobState s : JobState.values()) {
            assertEquals(s.name().toLowerCase(), s.value());
            assertEquals('"' + s.value() + '"', JSON.writeValueAsString(s));
        }
        for (SimulationState s : SimulationState.values()) {
            assertEquals(s.name().toLowerCase().replace('_', '-'), s.value());
        }
        assertEquals("\"never-ran\"", JSON.writeValueAsString(SimulationState.NEVER_RAN));
        assertEquals("\"cancelled\"", JSON.writeValueAsString(RunRequestState.CANCELLED));
    }

    @Test
    public void valuesAddedLaterReadAsUnknown() throws Exception {
        assertEquals(JobState.UNKNOWN, JSON.readValue("\"suspended\"", JobState.class));
        assertEquals(SimulationState.UNKNOWN, JSON.readValue("\"paused\"", SimulationState.class));
        assertEquals(RunRequestKind.UNKNOWN, JSON.readValue("\"restart\"", RunRequestKind.class));
        assertEquals(RunRequestState.UNKNOWN, JSON.readValue("\"expired\"", RunRequestState.class));
        // a wire value is never matched by constant name or case
        assertEquals(JobState.UNKNOWN, JSON.readValue("\"RUNNING\"", JobState.class));
        assertEquals(JobState.UNKNOWN, JSON.readValue("\"unknown\"", JobState.class));
    }

    @Test
    public void runStatusRunsAndPagesRoundTrip() throws Exception {
        SimulationJob job = new SimulationJob("301234567", "3", 0, "48", JobState.RUNNING, "solving", "solving", 0.5,
                null, T, T, T, null, true, "REL", null, null);
        SimulationRunStatus status = new SimulationRunStatus("301234567", "301234567", SimulationState.RUNNING, "solving", true,
                new SimulationRun("301234567", "301234567", "3", "4567", "jdoe", SimulationState.RUNNING, 1, false, T, true, List.of(job)));
        assertEquals(status, roundTrip(status, SimulationRunStatus.class));
        SimulationRunStatuses statuses = new SimulationRunStatuses(List.of(status,
                new SimulationRunStatus("301234568", "301234568", SimulationState.NEVER_RAN, null, false, null)));
        assertEquals(statuses, roundTrip(statuses, SimulationRunStatuses.class));
        SimulationJobPage page = new SimulationJobPage(List.of(new SimulationJobSummary("301234567", "Sim", "3", 0, "48",
                JobState.COMPLETED, "completed", "Combined Stiff Solver (IDA/CVODE)", T, true, "REL",
                new DocumentLink("201234567", "Model", "App", null, null), null)), null);
        assertEquals(page, roundTrip(page, SimulationJobPage.class));
        JsonNode node = JSON.readTree(JSON.writeValueAsString(status));
        assertEquals("never-ran", JSON.readTree(JSON.writeValueAsString(statuses)).get("statuses").get(1).get("state").asText());
        assertEquals(0.5, node.get("latestRun").get("jobs").get(0).get("progress").asDouble());
    }

    @Test
    public void runRequestsCarryTheirOutcome() throws Exception {
        SimulationRunRequest pending = new SimulationRunRequest("401", "301234567", "301234567", RunRequestKind.START,
                RunRequestState.PENDING, null, null, T, null);
        assertEquals(pending, roundTrip(pending, SimulationRunRequest.class));
        SimulationRunRequest accepted = new SimulationRunRequest("401", "301234567", "301234567", RunRequestKind.START,
                RunRequestState.ACCEPTED, "4", null, T, T.plusSeconds(3));
        assertEquals(accepted, roundTrip(accepted, SimulationRunRequest.class));
        SimulationRunRequest rejected = new SimulationRunRequest("402", "301234567", "301234567", RunRequestKind.STOP,
                RunRequestState.REJECTED, "3", ProblemMapper.problem(ProblemType.WRONG_SITE,
                "The run is on another VCell site.", null, null, null), T, T.plusSeconds(4));
        SimulationRunRequest read = roundTrip(rejected, SimulationRunRequest.class);
        assertEquals(rejected, read);
        assertEquals(ProblemType.WRONG_SITE, ProblemType.fromType(read.problem().type()));
        SimulationRunRequest cancelled = new SimulationRunRequest("403", "301234567", "301234567", RunRequestKind.START,
                RunRequestState.CANCELLED, null, null, T, T.plusSeconds(1));
        assertEquals(cancelled, roundTrip(cancelled, SimulationRunRequest.class));
        assertNull(roundTrip(cancelled, SimulationRunRequest.class).problem(), "a cancelled start is not a failure");
    }
}
