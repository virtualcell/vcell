package org.vcell.api.mapping.simulations;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.vcell.api.dto.problem.ProblemType;
import org.vcell.api.dto.simulations.RunRequestKind;
import org.vcell.api.dto.simulations.RunRequestState;
import org.vcell.api.dto.simulations.SimulationRunRequest;
import org.vcell.api.mapping.events.WireJson;

/**
 * DB-free tests of {@link RunRequestMapper}: a stored run request on the wire, and the one place the two differ
 * (a cancelled start is stored as a rejection, and is its own state on the wire). One direction only: no client
 * maps the record back to a stored row.
 */
@Tag("Fast")
public class RunRequestMapperTest {

    private static final Instant REQUESTED = Instant.parse("2026-11-30T12:00:00Z");
    private static final Instant PROCESSED = Instant.parse("2026-11-30T12:00:05Z");
    private static final String PATH = "/api/v2/simulations/301234567/run-requests/401234567";

    private static SimulationRunRequest map(String kind, String state, Integer runId, String problem, String detail,
                                            Instant processedAt) {
        return RunRequestMapper.toDto("401234567", "301234567", "301234567", kind, state, runId, problem, detail, REQUESTED,
                processedAt, PATH);
    }

    @Test
    public void aPendingStartHasNoRunAndNoProblem() {
        SimulationRunRequest dto = map("START", "PENDING", null, null, null, null);
        assertEquals("401234567", dto.requestId());
        assertEquals("301234567", dto.simulationId());
        assertEquals("301234567", dto.dataSimulationId());
        assertEquals(RunRequestKind.START, dto.kind());
        assertEquals(RunRequestState.PENDING, dto.state());
        assertNull(dto.runId());
        assertNull(dto.problem());
        assertEquals(OffsetDateTime.of(2026, 11, 30, 12, 0, 0, 0, ZoneOffset.UTC), dto.requestedAt());
        assertNull(dto.processedAt());
    }

    @Test
    public void anAcceptedStartCarriesTheRunItCreated() {
        SimulationRunRequest dto = map("START", "ACCEPTED", 3, null, "accepted", PROCESSED);
        assertEquals(RunRequestState.ACCEPTED, dto.state());
        assertEquals("3", dto.runId());
        assertNull(dto.problem());
        assertEquals(PROCESSED, dto.processedAt().toInstant());
    }

    @Test
    public void aStopCarriesTheRunToStop() {
        SimulationRunRequest dto = map("STOP", "PENDING", 2, null, null, null);
        assertEquals(RunRequestKind.STOP, dto.kind());
        assertEquals("2", dto.runId());
    }

    @Test
    public void aStoredCancelledRejectionIsTheCancelledStateWithNoProblem() {
        SimulationRunRequest dto = map("START", "REJECTED", null, RunRequestMapper.STORED_CANCELLED,
                "cancelled by a stop request from jdoe", PROCESSED);
        assertEquals(RunRequestState.CANCELLED, dto.state());
        assertNull(dto.problem(), "nothing went wrong");
    }

    @Test
    public void aRejectionCarriesItsCataloguedProblemAndTheStoredDetail() {
        for (ProblemType type : new ProblemType[]{ProblemType.SIMULATION_RUNNING, ProblemType.TOO_MANY_JOBS,
                ProblemType.WRONG_SITE, ProblemType.NOT_FOUND}) {
            SimulationRunRequest dto = map("START", "REJECTED", null, type.slug(), "the reason", PROCESSED);
            assertEquals(RunRequestState.REJECTED, dto.state());
            assertEquals(type.type(), dto.problem().type());
            assertEquals(type.status(), dto.problem().status());
            assertEquals(type.title(), dto.problem().title());
            assertEquals("the reason", dto.problem().detail());
            assertEquals(PATH, dto.problem().instance());
        }
    }

    /** The scheduler's internal reasons are not written for users (style §9.1); an unknown slug is a server fault. */
    @Test
    public void anInternalErrorOrAnUnknownSlugIsInternalErrorWithoutTheStoredDetail() {
        for (String slug : new String[]{"internal-error", "something-newer", null}) {
            SimulationRunRequest dto = map("START", "REJECTED", null, slug, "START request without baseTaskID", PROCESSED);
            assertEquals(RunRequestState.REJECTED, dto.state());
            assertEquals(ProblemType.INTERNAL_ERROR.type(), dto.problem().type(), "slug " + slug);
            assertNull(dto.problem().detail(), "slug " + slug);
        }
    }

    /** A row a newer writer recorded must stay readable (style §2.2 rule 1): its kind or state is 'unknown'. */
    @Test
    public void aKindOrStateThisServerDoesNotKnowIsUnknown() {
        assertEquals(RunRequestKind.UNKNOWN, map("UNKNOWN", "PENDING", null, null, null, null).kind());
        SimulationRunRequest unknownState = map("START", "UNKNOWN", null, "something", "detail", PROCESSED);
        assertEquals(RunRequestState.UNKNOWN, unknownState.state());
        assertNull(unknownState.problem());
    }

    @Test
    public void theWireFormRoundTrips() throws Exception {
        SimulationRunRequest dto = map("START", "REJECTED", null, "too-many-jobs", "the reason", PROCESSED);
        String json = WireJson.MAPPER.writeValueAsString(dto);
        assertEquals(dto, WireJson.MAPPER.readValue(json, SimulationRunRequest.class));
        assertEquals("rejected", WireJson.MAPPER.readTree(json).get("state").asText());
    }
}
