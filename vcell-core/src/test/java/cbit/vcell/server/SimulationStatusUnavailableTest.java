package cbit.vcell.server;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.vcell.util.document.KeyValue;

/**
 * Review of #2390, 1c and 2: a status the desktop could not read is "status unavailable", never "never ran" nor the
 * stale "running": what it shows, what it keeps of the last known status, and that Stop may still ask the server.
 */
@Tag("Fast")
public class SimulationStatusUnavailableTest {

    private static final KeyValue SIM = new KeyValue("1001");

    @Test
    public void anUnavailableStatusSaysSoAndKeepsItsSimulation() {
        SimulationStatus s = SimulationStatus.newStatusUnavailable(SIM, null, "HTTP 503");
        assertTrue(s.isStatusUnavailable());
        assertTrue(s.isUnknown(), "the windows read an unknown status again");
        assertFalse(s.isNeverRan());
        assertFalse(s.isRunning());
        assertTrue(s.isStoppable(), "Stop asks the server, which knows");
        assertEquals(SimulationStatus.STATUS_UNAVAILABLE, s.getStatusString());
        assertTrue(s.getDetails().contains("HTTP 503"), s.getDetails());
        assertEquals(SIM, s.getVCSimulationIdentifier().getSimulationKey());
        assertNull(s.getJobStatus(0), "no job statuses: a later status or job event replaces it whole");
        assertEquals(0, s.numberOfJobsDone());
    }

    @Test
    public void theLastKnownStatusIsKeptAsSuchNotShown() {
        SimulationStatus running = SimulationStatus.newStartRequest(1);
        SimulationStatus s = SimulationStatus.newStatusUnavailable(SIM, running, "no answer");
        assertEquals(SimulationStatus.STATUS_UNAVAILABLE, s.getStatusString());
        assertTrue(s.getDetails().endsWith("last known (may be out of date): submitted..."), s.getDetails());
        SimulationStatus again = SimulationStatus.newStatusUnavailable(SIM, s, "still no answer");
        assertTrue(again.getDetails().contains("still no answer"), again.getDetails());
        assertTrue(again.getDetails().endsWith("last known (may be out of date): submitted..."), "the last known state is kept: " + again.getDetails());
    }

    @Test
    public void withLastKnownAddsTheStatusShownBefore() {
        SimulationStatus bare = SimulationStatus.newStatusUnavailable(SIM, null, "HTTP 502");
        SimulationStatus shownBefore = SimulationStatus.newStartRequest(1);
        SimulationStatus s = bare.withLastKnown(shownBefore);
        assertTrue(s.isStatusUnavailable());
        assertTrue(s.getDetails().contains("HTTP 502") && s.getDetails().contains("last known"), s.getDetails());
        assertSame(bare, bare.withLastKnown(null));
        SimulationStatus plain = SimulationStatus.newNeverRan(1);
        assertSame(plain, plain.withLastKnown(shownBefore), "only an unavailable status takes a last known one");
    }

    /** Re-review of #2390, 6: the testing framework asks job 0 of a status; an unavailable one has none. */
    @Test
    public void anUnavailableStatusHasNoCompletedJob0() {
        assertFalse(SimulationStatus.newStatusUnavailable(SIM, null, "no answer").isJob0Completed());
    }

    @Test
    public void anUnknownStatusWithJobSlotsHasNoIdentifierInsteadOfFailing() {
        assertNull(SimulationStatus.newUnknown(3).getVCSimulationIdentifier());
    }
}
