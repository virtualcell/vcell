package cbit.vcell.client;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.vcell.util.DataAccessException;
import org.vcell.util.document.KeyValue;

import cbit.vcell.server.SimulationStatus;

/**
 * Review of #2390, 2: a status read that failed is never shown as "never ran", and never makes Stop a silent no-op.
 * The windows show "status unavailable" (with the status shown before as its last known one), and Stop asks the
 * server, which knows whether a run is active.
 */
@Tag("Fast")
public class FailedStatusReadTest {

    private static final KeyValue SIM = new KeyValue("1001");

    @Test
    public void aFailedReadIsUnavailableNotNull() {
        SimulationStatus read = ClientRequestManager.readOrUnavailable(SIM, () -> {
            throw new DataAccessException("Reading the status failed: HTTP 503");
        });
        assertTrue(read.isStatusUnavailable(), "not null, which the windows show as never ran");
        assertTrue(read.getDetails().contains("HTTP 503"), read.getDetails());
        assertTrue(read.getVCSimulationIdentifier().getSimulationKey().equals(SIM));
    }

    @Test
    public void aSuccessfulReadIsPassedOnAsIs() {
        SimulationStatus completed = SimulationStatus.newNeverRan(1);
        assertSame(completed, ClientRequestManager.readOrUnavailable(SIM, () -> completed));
        assertNull(ClientRequestManager.readOrUnavailable(SIM, () -> null), "never ran stays null");
    }

    @Test
    public void theWindowsShowUnavailableWithTheLastStatusShownNotNeverRan() {
        SimulationStatus lastShown = SimulationStatus.newStartRequest(1);
        SimulationStatus unavailable = SimulationStatus.newStatusUnavailable(SIM, null, "no answer");
        SimulationStatus shown = ClientSimManager.shownStatus(unavailable, lastShown, 1);
        assertTrue(shown.isStatusUnavailable());
        assertFalse(shown.isNeverRan());
        assertTrue(shown.getDetails().contains("last known (may be out of date): submitted..."), shown.getDetails());
        assertTrue(ClientSimManager.shownStatus(null, lastShown, 1).isNeverRan(), "no status at all: never ran");
    }

    @Test
    public void stopAfterAFailedReadSendsTheStopInsteadOfDoingNothing() {
        SimulationStatus read = ClientRequestManager.readOrUnavailable(SIM, () -> {
            throw new DataAccessException("no answer from the server");
        });
        assertTrue(ClientRequestManager.stopAsksTheServer(read, 1), "a failed read is no reason to skip the stop");
    }

    @Test
    public void stopAsksTheServerWhenTheStatusIsUnavailable() {
        assertTrue(ClientRequestManager.stopAsksTheServer(SimulationStatus.newStatusUnavailable(SIM, null, "no answer"), 1),
                "Stop is sent (the server answers or refuses it), not skipped");
        assertFalse(ClientRequestManager.stopAsksTheServer(null, 1), "never ran: nothing to stop");
        assertTrue(ClientRequestManager.stopAsksTheServer(SimulationStatus.newStartRequest(1), 1), "jobs not done: stopped");
    }
}
