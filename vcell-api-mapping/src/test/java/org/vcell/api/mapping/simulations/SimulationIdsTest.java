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
}
