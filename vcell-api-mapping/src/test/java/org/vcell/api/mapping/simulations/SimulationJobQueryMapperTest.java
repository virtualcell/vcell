package org.vcell.api.mapping.simulations;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.vcell.api.mapping.simulations.JobFixtures.OWNER;
import static org.vcell.api.mapping.simulations.JobFixtures.job;

import java.time.LocalDateTime;
import java.time.ZoneId;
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
                                                              String hasData, String limit) {
        return new SimulationJobQueryMapper.Parameters(state, from, to, simulationId, hasData, null, null, null, null, limit);
    }

    private static SimulationJobQueryMapper.Parameters none() {
        return params(null, null, null, null, null, null);
    }

    private static FieldError onlyError(SimulationJobQueryMapper.Parameters p) {
        List<FieldError> errors = SimulationJobQueryMapper.validate(p);
        assertEquals(1, errors.size(), errors.toString());
        return errors.get(0);
    }

    // ------------------------------------------------------------------ the cursor's text (sealed by the server)

    @Test
    public void aCursorsTextRoundTripsItsPositionAndHasOneWidth() {
        String first = null;
        for (LocalDateTime t : List.of(LocalDateTime.of(2026, 11, 30, 0, 0), LocalDateTime.of(2026, 11, 30, 14, 5, 6),
                LocalDateTime.of(2026, 11, 30, 14, 5, 6, 123_456_000), LocalDateTime.of(1970, 1, 1, 0, 0),
                LocalDateTime.of(9999, 12, 31, 23, 59, 59))) {
            for (String key : List.of("1", "987654321", "999999999999999999")) {
                SimulationJobQuery.Position p = new SimulationJobQuery.Position(t, new KeyValue(key));
                String text = SimulationJobQueryMapper.encodeCursor(p);
                assertEquals(p, SimulationJobQueryMapper.decodeCursor(text));
                if (first == null) {
                    first = text;
                }
                assertEquals(first.length(), text.length(), "fixed width, so every sealed cursor has the same length: " + text);
            }
        }
        assertEquals("j2|2026-11-30T14:05:06.123456|0000000000987654321", SimulationJobQueryMapper.encodeCursor(
                new SimulationJobQuery.Position(LocalDateTime.of(2026, 11, 30, 14, 5, 6, 123_456_000), new KeyValue("987654321"))));
    }

    @Test
    public void aPositionACursorCannotHoldIsRefused() {
        for (LocalDateTime t : List.of(LocalDateTime.of(2026, 11, 30, 14, 5, 6, 123_456_789), LocalDateTime.of(1969, 12, 31, 23, 59, 59),
                LocalDateTime.of(10000, 1, 1, 0, 0), LocalDateTime.MIN, LocalDateTime.MAX, LocalDateTime.MAX.minusNanos(999))) {
            assertThrows(IllegalArgumentException.class,
                    () -> SimulationJobQueryMapper.encodeCursor(new SimulationJobQuery.Position(t, new KeyValue("5"))), t.toString());
        }
        assertThrows(IllegalArgumentException.class, () -> SimulationJobQueryMapper.encodeCursor(
                new SimulationJobQuery.Position(LocalDateTime.of(2026, 1, 1, 0, 0), new KeyValue("0"))));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "not a cursor", "%%%", "ajF8MjAyNi0xMS0zMFQwMDowMHw", "j1|2026-11-30T00:00|123",
            "j2|2026-11-30T00:00:00.000000|123", "j2|2026-11-30T00:00:00|0000000000000000123",
            "j2|2026-13-30T00:00:00.000000|0000000000000000123", "j2|2026-02-30T00:00:00.000000|0000000000000000123",
            "j2|2026-11-30T24:00:00.000000|0000000000000000123", "j2|2026-11-30T00:00:00.000000|0000000000000000000",
            "j2|2026-11-30T00:00:00.000000|-000000000000000123", "j2|2026-11-30T00:00:00.000000|0000000000000000123|x",
            "j3|2026-11-30T00:00:00.000000|0000000000000000123", "j2|1969-12-31T23:59:59.000000|0000000000000000123",
            "j2|2026-11-30T00:00:00.000000|0000000000000000123\n"})
    public void anythingElseIsNotACursorsText(String text) {
        assertThrows(IllegalArgumentException.class, () -> SimulationJobQueryMapper.decodeCursor(text));
    }

    @Test
    public void theInvalidCursorErrorNamesTheCursor() {
        FieldError e = SimulationJobQueryMapper.invalidCursor();
        assertEquals("cursor", e.field());
        assertEquals(FieldError.INVALID_CURSOR, e.code());
    }

    // ------------------------------------------------------------------ the listing a cursor is bound to

    private static String context(SimulationJobQueryMapper.Parameters p, KeyValue owner) {
        return SimulationJobQueryMapper.cursorContext(SimulationJobQueryMapper.toDomain(p, owner, NEW_YORK, null), owner == null);
    }

    private static SimulationJobQueryMapper.Parameters admin(List<String> state, String userId, String site, String host, String taskId,
                                                             String limit) {
        return new SimulationJobQueryMapper.Parameters(state, "2026-11-01T00:00:00Z", "2026-11-30T00:00:00Z", "301", "true",
                userId, site, host, taskId, limit);
    }

    @Test
    public void theContextIsTheEndpointTheOwnerAndEveryFilter() {
        KeyValue alice = new KeyValue("3");
        String base = context(admin(List.of("running"), "2", "REL", "nodeA", "48", null), null);
        assertEquals("simulation-jobs|admin|owner=2|states=" + SchedulerStatus.RUNNING.getDatabaseNumber()
                + "|from=2026-10-31T20:00|to=2026-11-29T19:00|simulation=301|hasData=true|site=3:REL|host=5:nodea|task=48", base);
        List<String> others = List.of(
                context(admin(List.of("running"), "2", "REL", "nodeA", "48", null), alice),     // the own-jobs endpoint
                context(admin(List.of("queued"), "2", "REL", "nodeA", "48", null), null),
                context(admin(List.of("running", "queued"), "2", "REL", "nodeA", "48", null), null),
                context(admin(null, "2", "REL", "nodeA", "48", null), null),
                context(admin(List.of("running"), "4", "REL", "nodeA", "48", null), null),
                context(admin(List.of("running"), null, "REL", "nodeA", "48", null), null),
                context(admin(List.of("running"), "2", "ALPHA", "nodeA", "48", null), null),
                context(admin(List.of("running"), "2", null, "nodeA", "48", null), null),
                context(admin(List.of("running"), "2", "REL", "nodeB", "48", null), null),
                context(admin(List.of("running"), "2", "REL", null, "48", null), null),
                context(admin(List.of("running"), "2", "REL", "nodeA", "49", null), null),
                context(admin(List.of("running"), "2", "REL", "nodeA", null, null), null),
                context(new SimulationJobQueryMapper.Parameters(List.of("running"), "2026-11-02T00:00:00Z", "2026-11-30T00:00:00Z",
                        "301", "true", "2", "REL", "nodeA", "48", null), null),
                context(new SimulationJobQueryMapper.Parameters(List.of("running"), "2026-11-01T00:00:00Z", null,
                        "301", "true", "2", "REL", "nodeA", "48", null), null),
                context(new SimulationJobQueryMapper.Parameters(List.of("running"), "2026-11-01T00:00:00Z", "2026-11-30T00:00:00Z",
                        "302", "true", "2", "REL", "nodeA", "48", null), null),
                context(new SimulationJobQueryMapper.Parameters(List.of("running"), "2026-11-01T00:00:00Z", "2026-11-30T00:00:00Z",
                        "301", "false", "2", "REL", "nodeA", "48", null), null),
                // a value that looks like the next field is still one value
                context(admin(List.of("running"), "2", "REL|host=5:nodea", null, "48", null), null));
        for (String other : others) {
            assertNotEquals(base, other);
        }
        assertEquals(others.size(), new java.util.HashSet<>(others).size(), "all different: " + others);
    }

    @Test
    public void theContextIgnoresTheLimitAndHowTheSameFiltersAreWritten() {
        String base = context(admin(List.of("running", "queued"), "2", "REL", "nodeA", "48", null), null);
        assertEquals(base, context(admin(List.of("running", "queued"), "2", "REL", "nodeA", "48", "7"), null), "limit");
        assertEquals(base, context(admin(List.of("QUEUED", "Running"), "2", "rel", "NODEA", "48", "500"), null),
                "state order and case, and the case of site and compute host, which are compared without case");
        assertEquals(base, context(new SimulationJobQueryMapper.Parameters(List.of("running", "queued"), "2026-10-31T20:00:00-04:00",
                "2026-11-29T19:00:00-05:00", "301", "TRUE", "2", "REL", "nodeA", "48", null), null), "the same instants");
    }

    @Test
    public void theOwnJobsContextIsTheCaller() {
        SimulationJobQueryMapper.Parameters p = params(null, null, null, null, null, null);
        assertEquals("simulation-jobs|own|owner=3|states=|from=-|to=-|simulation=-|hasData=-|site=-|host=-|task=-",
                context(p, new KeyValue("3")));
        assertNotEquals(context(p, new KeyValue("3")), context(p, new KeyValue("4")));
    }

    // ------------------------------------------------------------------ validation: one stable code per parameter

    @Test
    public void noParametersAreValid() {
        assertTrue(SimulationJobQueryMapper.validate(none()).isEmpty());
    }

    @Test
    public void anUnknownStateIsInvalid() {
        for (String bad : List.of("finished", "unknown", "")) {
            FieldError e = onlyError(params(List.of("running", bad), null, null, null, null, null));
            assertEquals("state", e.field());
            assertEquals(FieldError.INVALID_VALUE, e.code());
        }
    }

    @Test
    public void statesAreAcceptedInAnyCase() {
        // the generated Java client writes an enum query parameter as the constant's name
        assertTrue(SimulationJobQueryMapper.validate(params(List.of("RUNNING", "Queued"), null, null, null, null, null)).isEmpty());
        assertEquals(Set.of(SchedulerStatus.RUNNING, SchedulerStatus.QUEUED),
                SimulationJobQueryMapper.toDomain(params(List.of("RUNNING", "Queued"), null, null, null, null, null), null, null).states());
    }

    @ParameterizedTest
    @ValueSource(strings = {"0", "501", "-1"})
    public void aLimitOutOfRangeIsOutOfRange(String limit) {
        FieldError e = onlyError(params(null, null, null, null, null, limit));
        assertEquals("limit", e.field());
        assertEquals(FieldError.OUT_OF_RANGE, e.code());
    }

    @ParameterizedTest
    @ValueSource(strings = {"ten", "1.5", " 5", "99999999999"})
    public void aLimitThatIsNotAWholeNumberIsInvalid(String limit) {
        assertEquals(FieldError.INVALID_VALUE, onlyError(params(null, null, null, null, null, limit)).code());
    }

    @Test
    public void theLimitBoundsAreAccepted() {
        assertEquals(1, SimulationJobQueryMapper.toDomain(params(null, null, null, null, null, "1"), null, null).limit());
        assertEquals(500, SimulationJobQueryMapper.toDomain(params(null, null, null, null, null, "500"), null, null).limit());
        assertEquals(100, SimulationJobQueryMapper.toDomain(none(), null, null).limit());
    }

    @Test
    public void otherBadValuesNameTheirParameter() {
        assertEquals("submittedFrom", onlyError(params(null, "yesterday", null, null, null, null)).field());
        assertEquals("submittedTo", onlyError(params(null, null, "2026-11-30T12:00:00", null, null, null)).field()); // no offset
        assertEquals("simulationId", onlyError(params(null, null, null, "12; DROP TABLE vc_simulationjob", null, null)).field());
        assertEquals("hasData", onlyError(params(null, null, null, null, "yes", null)).field());
        SimulationJobQueryMapper.Parameters admin = new SimulationJobQueryMapper.Parameters(null, null, null, null, null,
                "alice", " ", "", "x", null);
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
                    ? params(null, date, null, null, null, null)
                    : params(null, null, date, null, null, null);
            FieldError e = onlyError(p);
            assertEquals(field, e.field());
            assertEquals(FieldError.OUT_OF_RANGE, e.code());
        }
    }

    @Test
    public void theRangeIsCheckedInTheDatabasesZoneToo() {
        // in UTC this is the last second of 9999; in Tokyo (UTC+9) it is already the year 10000
        SimulationJobQueryMapper.Parameters p = params(null, "9999-12-31T23:59:59Z", null, null, null, null);
        assertTrue(SimulationJobQueryMapper.validate(p, ZoneId.of("UTC")).isEmpty());
        assertEquals(FieldError.OUT_OF_RANGE, SimulationJobQueryMapper.validate(p, ZoneId.of("Asia/Tokyo")).get(0).code());
        assertTrue(SimulationJobQueryMapper.validate(params(null, "1970-01-01T00:00:00Z", null, null, null, null),
                ZoneId.of("UTC")).isEmpty());
    }

    @Test
    public void aTextFilterLongerThanTheLimitIsTooLong() {
        String tooLong = "x".repeat(SimulationJobQueryMapper.MAX_TEXT_FILTER + 1);
        String atLimit = "x".repeat(SimulationJobQueryMapper.MAX_TEXT_FILTER);
        List<FieldError> errors = SimulationJobQueryMapper.validate(new SimulationJobQueryMapper.Parameters(null, null, null, null,
                null, null, tooLong, tooLong, null, null));
        assertEquals(List.of("site", "computeHost"), errors.stream().map(FieldError::field).toList());
        assertTrue(errors.stream().allMatch(e -> e.code().equals(FieldError.TOO_LONG)));
        assertTrue(SimulationJobQueryMapper.validate(new SimulationJobQueryMapper.Parameters(null, null, null, null,
                null, null, atLimit, atLimit, null, null)).isEmpty());
    }

    @Test
    public void toDomainRefusesInvalidParameters() {
        assertThrows(IllegalArgumentException.class,
                () -> SimulationJobQueryMapper.toDomain(params(null, null, null, null, null, "0"), null, null));
    }

    // ------------------------------------------------------------------ parameters to the domain query

    @Test
    public void timesAreConvertedToTheDatabasesLocalTime() {
        SimulationJobQuery q = SimulationJobQueryMapper.toDomain(
                params(null, "2026-11-30T17:00:00Z", "2026-12-01T00:00:00.5-05:00", null, null, null), null, NEW_YORK, null);
        assertEquals(LocalDateTime.of(2026, 11, 30, 12, 0), q.submittedFrom());
        assertEquals(LocalDateTime.of(2026, 12, 1, 0, 0, 0, 500_000_000), q.submittedTo());
    }

    @Test
    public void theOwnersQueryFiltersOnTheCallerAndTheAdministratorsOnUserId() {
        KeyValue caller = new KeyValue("3");
        SimulationJobQueryMapper.Parameters withUserId = new SimulationJobQueryMapper.Parameters(null, null, null, "301", "TRUE",
                "2", "rel", "node7", "48", "20");
        SimulationJobQuery own = SimulationJobQueryMapper.toDomain(withUserId, caller, null);
        assertEquals(caller, own.ownerKey(), "the caller wins over any userId");
        SimulationJobQuery admin = SimulationJobQueryMapper.toDomain(withUserId, null, null);
        assertEquals(new KeyValue("2"), admin.ownerKey());
        assertEquals(new KeyValue("301"), admin.simulationKey());
        assertEquals(Boolean.TRUE, admin.hasData());
        assertEquals("rel", admin.site());
        assertEquals("node7", admin.computeHost());
        assertEquals(48, admin.taskId());
        assertEquals(20, admin.limit());
        assertTrue(admin.states().isEmpty(), "no state parameter means every state");
        assertNull(SimulationJobQueryMapper.toDomain(none(), null, null).ownerKey());
    }

    @Test
    public void aCursorBecomesThePositionToStartAfter() {
        SimulationJobQuery.Position p = new SimulationJobQuery.Position(LocalDateTime.of(2026, 11, 29, 0, 0), new KeyValue("77"));
        SimulationJobQuery q = SimulationJobQueryMapper.toDomain(none(), null, p);
        assertEquals(p, q.after());
        assertNull(SimulationJobQueryMapper.toDomain(none(), null, null).after());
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
        assertEquals("7", SimulationJobQueryMapper.toDto(new SimulationJobQuery.Page(List.of(r), null), false, null).items().get(0).runId());
    }

    @Test
    public void aRowWithoutItsRunIsRefused() {
        SimulationJobQuery.Row r = row(1, 12);
        SimulationJobQuery.Row noRun = new SimulationJobQuery.Row(r.position(), r.status());
        assertThrows(IllegalArgumentException.class,
                () -> SimulationJobQueryMapper.toDto(new SimulationJobQuery.Page(List.of(noRun), null), false, null));
    }

    @Test
    public void aFullPageCarriesTheSealedCursorOfItsLastRow() {
        SimulationJobQuery.Page page = new SimulationJobQuery.Page(List.of(row(0, 12), row(1, 11)), row(1, 11).position());
        SimulationJobPage dto = SimulationJobQueryMapper.toDto(page, false, "sealed");
        assertEquals(2, dto.items().size());
        assertEquals("sealed", dto.nextCursor());
        assertThrows(IllegalArgumentException.class, () -> SimulationJobQueryMapper.toDto(page, false, null),
                "a page with a next position needs its cursor");
    }

    @Test
    public void aPageWhoseRowsWereAllUnreadableStillCarriesTheCursor() {
        // the driver leaves out rows it cannot read but still moves past them
        SimulationJobQuery.Position skipped = new SimulationJobQuery.Position(LocalDateTime.of(2026, 11, 30, 0, 0), new KeyValue("12"));
        SimulationJobPage dto = SimulationJobQueryMapper.toDto(new SimulationJobQuery.Page(List.of(), skipped), false, "sealed");
        assertEquals(List.of(), dto.items());
        assertEquals("sealed", dto.nextCursor());
    }

    @Test
    public void theLastPageHasNoCursor() {
        assertNull(SimulationJobQueryMapper.toDto(new SimulationJobQuery.Page(List.of(row(0, 12)), null), false, null).nextCursor());
        SimulationJobPage empty = SimulationJobQueryMapper.toDto(new SimulationJobQuery.Page(List.of(), null), false, null);
        assertEquals(List.of(), empty.items());
        assertNull(empty.nextCursor());
        assertThrows(IllegalArgumentException.class,
                () -> SimulationJobQueryMapper.toDto(new SimulationJobQuery.Page(List.of(), null), false, "sealed"));
    }

    @Test
    public void pageItemsRoundTripThroughTheSummaryMapper() {
        SimulationJobQuery.Row r = row(1, 12);
        SimulationJobPage dto = SimulationJobQueryMapper.toDto(new SimulationJobQuery.Page(List.of(r), null), true, null);
        assertEquals(OWNER.getName(), dto.items().get(0).ownerName(), "the administrators' page names the owner");
        assertNull(SimulationJobQueryMapper.toDto(new SimulationJobQuery.Page(List.of(r), null), false, null).items().get(0).ownerName());
        SimpleJobStatus back = SimulationJobSummaryMapper.toDomain(dto.items().get(0), OWNER);
        assertEquals(r.status().jobStatus.getVCSimulationIdentifier(), back.jobStatus.getVCSimulationIdentifier());
        assertEquals(r.status().jobStatus.getJobIndex(), back.jobStatus.getJobIndex());
        assertEquals(r.status().jobStatus.getSchedulerStatus(), back.jobStatus.getSchedulerStatus());
        assertEquals(r.status().jobStatus.getSubmitDate(), back.jobStatus.getSubmitDate());
        assertEquals(((BioModelLink) r.status().simulationDocumentLink).bioModelKey, ((BioModelLink) back.simulationDocumentLink).bioModelKey);
    }
}
