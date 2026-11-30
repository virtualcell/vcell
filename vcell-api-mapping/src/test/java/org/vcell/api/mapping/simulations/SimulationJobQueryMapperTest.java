package org.vcell.api.mapping.simulations;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.vcell.api.mapping.simulations.JobFixtures.OWNER;
import static org.vcell.api.mapping.simulations.JobFixtures.job;

import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Base64;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.vcell.api.dto.problem.FieldError;
import org.vcell.api.dto.simulations.SimulationJobPage;
import org.vcell.util.document.KeyValue;

import cbit.vcell.server.BioModelLink;
import cbit.vcell.server.SimpleJobStatus;
import cbit.vcell.server.SimulationJobQuery;
import cbit.vcell.server.SimulationJobStatus;
import cbit.vcell.server.SimulationJobStatus.SchedulerStatus;
import cbit.vcell.solver.SimulationMetadata;

/**
 * DB-free tests of {@link SimulationJobQueryMapper} (docs/api-v2-run-control-design.md §2.6, §5.1): parameter
 * validation with stable codes, parameters to the domain query, the opaque cursor, and a page to the wire and back.
 */
@Tag("Fast")
public class SimulationJobQueryMapperTest {

    private static final ZoneId NEW_YORK = ZoneId.of("America/New_York");

    private static SimulationJobQueryMapper.Parameters params(List<String> state, String from, String to, String simulationId,
                                                              String hasData, String limit, String cursor) {
        return new SimulationJobQueryMapper.Parameters(state, from, to, simulationId, hasData, null, null, null, null, limit, cursor);
    }

    private static SimulationJobQueryMapper.Parameters none() {
        return params(null, null, null, null, null, null, null);
    }

    private static FieldError onlyError(SimulationJobQueryMapper.Parameters p) {
        List<FieldError> errors = SimulationJobQueryMapper.validate(p);
        assertEquals(1, errors.size(), errors.toString());
        return errors.get(0);
    }

    // ------------------------------------------------------------------ the cursor

    @Test
    public void aCursorRoundTripsItsPosition() {
        for (LocalDateTime t : List.of(LocalDateTime.of(2026, 11, 30, 0, 0), LocalDateTime.of(2026, 11, 30, 14, 5, 6),
                LocalDateTime.of(2026, 11, 30, 14, 5, 6, 123_456_789))) {
            SimulationJobQuery.Position p = new SimulationJobQuery.Position(t, new KeyValue("987654321"));
            String cursor = SimulationJobQueryMapper.encodeCursor(p);
            assertEquals(p, SimulationJobQueryMapper.decodeCursor(cursor));
            assertTrue(cursor.matches("[A-Za-z0-9_-]+"), "url-safe without escaping: " + cursor);
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "not a cursor", "%%%", "ajF8MjAyNi0xMS0zMFQwMDowMHw", "eDF8MjAyNi0xMS0zMFQwMDowMHwxMjM"})
    public void aCursorThisServerDidNotIssueIsInvalid(String cursor) {
        FieldError e = onlyError(params(null, null, null, null, null, null, cursor));
        assertEquals("cursor", e.field());
        assertEquals(FieldError.INVALID_CURSOR, e.code());
    }

    @Test
    public void anAlteredCursorIsInvalid() {
        String[] altered = {"j1|2026-13-30T00:00|123", "j1|2026-11-30T00:00|-5", "j1|2026-11-30T00:00|0", "j1|2026-11-30T00:00|12 OR 1=1",
                "j1|2026-11-30T00:00|123|x", "j2|2026-11-30T00:00|123"};
        for (String text : altered) {
            String cursor = Base64.getUrlEncoder().withoutPadding().encodeToString(text.getBytes(StandardCharsets.UTF_8));
            assertEquals(FieldError.INVALID_CURSOR, onlyError(params(null, null, null, null, null, null, cursor)).code(), text);
        }
    }

    // ------------------------------------------------------------------ validation: one stable code per parameter

    @Test
    public void noParametersAreValid() {
        assertTrue(SimulationJobQueryMapper.validate(none()).isEmpty());
    }

    @Test
    public void anUnknownStateIsInvalid() {
        for (String bad : List.of("finished", "unknown", "")) {
            FieldError e = onlyError(params(List.of("running", bad), null, null, null, null, null, null));
            assertEquals("state", e.field());
            assertEquals(FieldError.INVALID_VALUE, e.code());
        }
    }

    @Test
    public void statesAreAcceptedInAnyCase() {
        // the generated Java client writes an enum query parameter as the constant's name
        assertTrue(SimulationJobQueryMapper.validate(params(List.of("RUNNING", "Queued"), null, null, null, null, null, null)).isEmpty());
        assertEquals(Set.of(SchedulerStatus.RUNNING, SchedulerStatus.QUEUED),
                SimulationJobQueryMapper.toDomain(params(List.of("RUNNING", "Queued"), null, null, null, null, null, null), null).states());
    }

    @ParameterizedTest
    @ValueSource(strings = {"0", "501", "-1"})
    public void aLimitOutOfRangeIsOutOfRange(String limit) {
        FieldError e = onlyError(params(null, null, null, null, null, limit, null));
        assertEquals("limit", e.field());
        assertEquals(FieldError.OUT_OF_RANGE, e.code());
    }

    @ParameterizedTest
    @ValueSource(strings = {"ten", "1.5", " 5", "99999999999"})
    public void aLimitThatIsNotAWholeNumberIsInvalid(String limit) {
        assertEquals(FieldError.INVALID_VALUE, onlyError(params(null, null, null, null, null, limit, null)).code());
    }

    @Test
    public void theLimitBoundsAreAccepted() {
        assertEquals(1, SimulationJobQueryMapper.toDomain(params(null, null, null, null, null, "1", null), null).limit());
        assertEquals(500, SimulationJobQueryMapper.toDomain(params(null, null, null, null, null, "500", null), null).limit());
        assertEquals(100, SimulationJobQueryMapper.toDomain(none(), null).limit());
    }

    @Test
    public void otherBadValuesNameTheirParameter() {
        assertEquals("submittedFrom", onlyError(params(null, "yesterday", null, null, null, null, null)).field());
        assertEquals("submittedTo", onlyError(params(null, null, "2026-11-30T12:00:00", null, null, null, null)).field()); // no offset
        assertEquals("simulationId", onlyError(params(null, null, null, "12; DROP TABLE vc_simulationjob", null, null, null)).field());
        assertEquals("hasData", onlyError(params(null, null, null, null, "yes", null, null)).field());
        SimulationJobQueryMapper.Parameters admin = new SimulationJobQueryMapper.Parameters(null, null, null, null, null,
                "alice", " ", "", "x", null, null);
        List<FieldError> errors = SimulationJobQueryMapper.validate(admin);
        assertEquals(List.of("userId", "site", "computeHost", "taskId"), errors.stream().map(FieldError::field).toList());
        assertTrue(errors.stream().allMatch(e -> e.code().equals(FieldError.INVALID_VALUE)));
    }

    @ParameterizedTest
    @ValueSource(strings = {"+999999999-12-31T23:59:59-18:00", "-999999999-01-01T00:00:00+18:00", "9999-12-31T23:59:59.5Z",
            "+10000-01-01T00:00:00Z", "1969-12-31T23:59:59Z"})
    public void aDateOutsideTheSaneRangeIsOutOfRange(String date) {
        for (String field : List.of("submittedFrom", "submittedTo")) {
            SimulationJobQueryMapper.Parameters p = field.equals("submittedFrom")
                    ? params(null, date, null, null, null, null, null)
                    : params(null, null, date, null, null, null, null);
            FieldError e = onlyError(p);
            assertEquals(field, e.field());
            assertEquals(FieldError.OUT_OF_RANGE, e.code());
        }
    }

    @Test
    public void theRangeIsCheckedInTheDatabasesZoneToo() {
        // in UTC this is the last second of 9999; in Tokyo (UTC+9) it is already the year 10000
        SimulationJobQueryMapper.Parameters p = params(null, "9999-12-31T23:59:59Z", null, null, null, null, null);
        assertTrue(SimulationJobQueryMapper.validate(p, ZoneId.of("UTC")).isEmpty());
        assertEquals(FieldError.OUT_OF_RANGE, SimulationJobQueryMapper.validate(p, ZoneId.of("Asia/Tokyo")).get(0).code());
        assertTrue(SimulationJobQueryMapper.validate(params(null, "1970-01-01T00:00:00Z", null, null, null, null, null),
                ZoneId.of("UTC")).isEmpty());
    }

    @Test
    public void aCursorWithADateOutsideTheRangeIsInvalid() {
        for (String text : List.of("j1|+12000-01-01T00:00|123", "j1|1969-12-31T23:59:59|123")) {
            String cursor = Base64.getUrlEncoder().withoutPadding().encodeToString(text.getBytes(StandardCharsets.UTF_8));
            assertEquals(FieldError.INVALID_CURSOR, onlyError(params(null, null, null, null, null, null, cursor)).code(), text);
        }
    }

    @Test
    public void aTextFilterLongerThanTheLimitIsTooLong() {
        String tooLong = "x".repeat(SimulationJobQueryMapper.MAX_TEXT_FILTER + 1);
        String atLimit = "x".repeat(SimulationJobQueryMapper.MAX_TEXT_FILTER);
        List<FieldError> errors = SimulationJobQueryMapper.validate(new SimulationJobQueryMapper.Parameters(null, null, null, null,
                null, null, tooLong, tooLong, null, null, null));
        assertEquals(List.of("site", "computeHost"), errors.stream().map(FieldError::field).toList());
        assertTrue(errors.stream().allMatch(e -> e.code().equals(FieldError.TOO_LONG)));
        assertTrue(SimulationJobQueryMapper.validate(new SimulationJobQueryMapper.Parameters(null, null, null, null,
                null, null, atLimit, atLimit, null, null, null)).isEmpty());
    }

    @Test
    public void toDomainRefusesInvalidParameters() {
        assertThrows(IllegalArgumentException.class,
                () -> SimulationJobQueryMapper.toDomain(params(null, null, null, null, null, "0", null), null));
    }

    // ------------------------------------------------------------------ parameters to the domain query

    @Test
    public void timesAreConvertedToTheDatabasesLocalTime() {
        SimulationJobQuery q = SimulationJobQueryMapper.toDomain(
                params(null, "2026-11-30T17:00:00Z", "2026-12-01T00:00:00.5-05:00", null, null, null, null), null, NEW_YORK);
        assertEquals(LocalDateTime.of(2026, 11, 30, 12, 0), q.submittedFrom());
        assertEquals(LocalDateTime.of(2026, 12, 1, 0, 0, 0, 500_000_000), q.submittedTo());
    }

    @Test
    public void theOwnersQueryFiltersOnTheCallerAndTheAdministratorsOnUserId() {
        KeyValue caller = new KeyValue("3");
        SimulationJobQueryMapper.Parameters withUserId = new SimulationJobQueryMapper.Parameters(null, null, null, "301", "TRUE",
                "2", "rel", "node7", "48", "20", null);
        SimulationJobQuery own = SimulationJobQueryMapper.toDomain(withUserId, caller);
        assertEquals(caller, own.ownerKey(), "the caller wins over any userId");
        SimulationJobQuery admin = SimulationJobQueryMapper.toDomain(withUserId, null);
        assertEquals(new KeyValue("2"), admin.ownerKey());
        assertEquals(new KeyValue("301"), admin.simulationKey());
        assertEquals(Boolean.TRUE, admin.hasData());
        assertEquals("rel", admin.site());
        assertEquals("node7", admin.computeHost());
        assertEquals(48, admin.taskId());
        assertEquals(20, admin.limit());
        assertTrue(admin.states().isEmpty(), "no state parameter means every state");
        assertNull(SimulationJobQueryMapper.toDomain(none(), null).ownerKey());
    }

    @Test
    public void aCursorBecomesThePositionToStartAfter() {
        SimulationJobQuery.Position p = new SimulationJobQuery.Position(LocalDateTime.of(2026, 11, 29, 0, 0), new KeyValue("77"));
        SimulationJobQuery q = SimulationJobQueryMapper.toDomain(
                params(null, null, null, null, null, null, SimulationJobQueryMapper.encodeCursor(p)), null);
        assertEquals(p, q.after());
    }

    // ------------------------------------------------------------------ a page to the wire

    private static SimulationJobQuery.Row row(int jobIndex, long jobKey) {
        SimulationJobStatus js = job(jobIndex, SchedulerStatus.COMPLETED, "done", true);
        SimulationMetadata md = new SimulationMetadata(js.getVCSimulationIdentifier(), "Simulation 3", OWNER, null, null, null, null, null);
        BioModelLink link = new BioModelLink("201234567", "201000000", "My model", "211234567", "211000000", "Application 1");
        return new SimulationJobQuery.Row(new SimulationJobQuery.Position(LocalDateTime.of(2026, 11, 30, 0, 0), new KeyValue(Long.toString(jobKey))),
                new SimpleJobStatus(md, link, js, null), 3);
    }

    @Test
    public void aPageItemCarriesTheRowsRunNotTheTasksOwn() {
        SimulationJobQuery.Row r = row(1, 12).withRun(7);   // the task is 48 (run 3); job 0's run is 7
        assertEquals("7", SimulationJobQueryMapper.toDto(new SimulationJobQuery.Page(List.of(r), null), false).items().get(0).runId());
    }

    @Test
    public void aRowWithoutItsRunIsRefused() {
        SimulationJobQuery.Row r = row(1, 12);
        SimulationJobQuery.Row noRun = new SimulationJobQuery.Row(r.position(), r.status());
        assertThrows(IllegalArgumentException.class,
                () -> SimulationJobQueryMapper.toDto(new SimulationJobQuery.Page(List.of(noRun), null), false));
    }

    @Test
    public void aFullPageCarriesTheCursorOfItsLastRow() {
        SimulationJobQuery.Page page = new SimulationJobQuery.Page(List.of(row(0, 12), row(1, 11)), row(1, 11).position());
        SimulationJobPage dto = SimulationJobQueryMapper.toDto(page, false);
        assertEquals(2, dto.items().size());
        assertNotNull(dto.nextCursor());
        assertEquals(page.rows().get(1).position(), SimulationJobQueryMapper.decodeCursor(dto.nextCursor()));
    }

    @Test
    public void aPageWhoseRowsWereAllUnreadableStillCarriesTheCursor() {
        // the driver leaves out rows it cannot read but still moves past them
        SimulationJobQuery.Position skipped = new SimulationJobQuery.Position(LocalDateTime.of(2026, 11, 30, 0, 0), new KeyValue("12"));
        SimulationJobPage dto = SimulationJobQueryMapper.toDto(new SimulationJobQuery.Page(List.of(), skipped), false);
        assertEquals(List.of(), dto.items());
        assertEquals(skipped, SimulationJobQueryMapper.decodeCursor(dto.nextCursor()));
    }

    @Test
    public void theLastPageHasNoCursor() {
        assertNull(SimulationJobQueryMapper.toDto(new SimulationJobQuery.Page(List.of(row(0, 12)), null), false).nextCursor());
        SimulationJobPage empty = SimulationJobQueryMapper.toDto(new SimulationJobQuery.Page(List.of(), null), false);
        assertEquals(List.of(), empty.items());
        assertNull(empty.nextCursor());
    }

    @Test
    public void pageItemsRoundTripThroughTheSummaryMapper() {
        SimulationJobQuery.Row r = row(1, 12);
        SimulationJobPage dto = SimulationJobQueryMapper.toDto(new SimulationJobQuery.Page(List.of(r), null), true);
        assertEquals(OWNER.getName(), dto.items().get(0).ownerName(), "the administrators' page names the owner");
        assertNull(SimulationJobQueryMapper.toDto(new SimulationJobQuery.Page(List.of(r), null), false).items().get(0).ownerName());
        SimpleJobStatus back = SimulationJobSummaryMapper.toDomain(dto.items().get(0), OWNER);
        assertEquals(r.status().jobStatus.getVCSimulationIdentifier(), back.jobStatus.getVCSimulationIdentifier());
        assertEquals(r.status().jobStatus.getJobIndex(), back.jobStatus.getJobIndex());
        assertEquals(r.status().jobStatus.getSchedulerStatus(), back.jobStatus.getSchedulerStatus());
        assertEquals(r.status().jobStatus.getSubmitDate(), back.jobStatus.getSubmitDate());
        assertEquals(((BioModelLink) r.status().simulationDocumentLink).bioModelKey, ((BioModelLink) back.simulationDocumentLink).bioModelKey);
    }
}
