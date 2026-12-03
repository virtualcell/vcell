package org.vcell.api.mapping.simulations;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.vcell.api.dto.problem.FieldError;

/** DB-free tests of {@link SimulationIds}: which path ids are of their form. */
@Tag("Fast")
public class SimulationIdsTest {

    @Test
    public void keysArePositiveNumbersThatFitALong() {
        assertTrue(SimulationIds.isKey("1"));
        assertTrue(SimulationIds.isKey("301234567"));
        assertTrue(SimulationIds.isKey("999999999999999999"));
        for (String bad : new String[]{null, "", "0", "-1", "01", "1.5", "1e3", "abc", " 1", "9999999999999999999"}) {
            assertFalse(SimulationIds.isKey(bad), "'" + bad + "'");
        }
    }

    @Test
    public void runIdsAreNonNegativeNumbersThatFitAnInt() {
        assertTrue(SimulationIds.isRunId("0"));
        assertTrue(SimulationIds.isRunId("3"));
        assertTrue(SimulationIds.isRunId("999999999"));
        for (String bad : new String[]{null, "", "-1", "00", "07", "x", "1000000000"}) {
            assertFalse(SimulationIds.isRunId(bad), "'" + bad + "'");
        }
    }

    @Test
    public void validateNamesEachInvalidIdOnce() {
        assertEquals(List.of(), SimulationIds.validate("simulationId", "301234567", "runId", "0"));
        List<FieldError> errors = SimulationIds.validate("simulationId", "abc", "runId", "-1", "requestId", "7");
        assertEquals(List.of("simulationId", "runId"), errors.stream().map(FieldError::field).toList());
        errors.forEach(e -> assertEquals(FieldError.INVALID_ID, e.code()));
    }

    @Test
    public void aJobIndexIsOfARunIdsForm() {
        assertEquals(List.of(), SimulationIds.validate("simulationId", "301234567", SimulationIds.JOB_INDEX, "0"));
        assertEquals(List.of(), SimulationIds.validate(SimulationIds.JOB_INDEX, "999999999"));
        for (String bad : new String[]{null, "-1", "01", "x", "1000000000"}) {
            List<FieldError> errors = SimulationIds.validate(SimulationIds.JOB_INDEX, bad);
            assertEquals(1, errors.size(), "'" + bad + "'");
            assertEquals(SimulationIds.JOB_INDEX, errors.get(0).field());
            assertEquals(FieldError.INVALID_ID, errors.get(0).code());
        }
    }
}
