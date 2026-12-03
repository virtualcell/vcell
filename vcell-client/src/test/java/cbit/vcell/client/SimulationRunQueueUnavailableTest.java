package cbit.vcell.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.Version;

import cbit.vcell.geometry.Geometry;
import cbit.vcell.math.MathDescription;
import cbit.vcell.mathmodel.MathModel;
import cbit.vcell.server.SimulationStatus;
import cbit.vcell.solver.Simulation;

/**
 * Re-review of #2390, 2: a listed server run whose status becomes "status unavailable" is shown so in the run queue,
 * with the state it showed before, and is no longer listed as active ("Running" forever), as the simulation table
 * shows it.
 */
@Tag("Fast")
public class SimulationRunQueueUnavailableTest {

    private static Simulation simulation() throws Exception {
        MathModel mathModel = new MathModel(null);
        MathDescription mathDescription = new MathDescription("dummy");
        mathDescription.setGeometry(new Geometry((Version) null, 0));
        mathModel.setMathDescription(mathDescription);
        return new Simulation(mathDescription, mathModel);
    }

    @Test
    public void anUnavailableStatusIsShownNotLeftRunning() throws Exception {
        SimulationRunQueue queue = new SimulationRunQueue();
        Simulation sim = simulation();
        queue.serverStatus(sim, SimulationStatus.newStartRequest(1));
        SimulationRunQueue.Run run = queue.getRuns().get(0);
        assertTrue(run.isActive());

        queue.serverStatus(sim, SimulationStatus.newStatusUnavailable(new KeyValue("1001"), null, "HTTP 503"));
        assertEquals(List.of(run), queue.getRuns(), "the same run, still listed");
        assertFalse(run.isActive(), "not shown as running forever");
        assertEquals("Status unavailable (last known: Submitted...)", run.getStatus());

        queue.serverStatus(sim, SimulationStatus.newStatusUnavailable(new KeyValue("1001"), null, "HTTP 503"));
        assertEquals("Status unavailable (last known: Submitted...)", run.getStatus(), "the last known state is kept");
    }

    @Test
    public void anUnavailableStatusListsNothingNew() throws Exception {
        SimulationRunQueue queue = new SimulationRunQueue();
        queue.serverStatus(simulation(), SimulationStatus.newStatusUnavailable(new KeyValue("1001"), null, "no answer"));
        assertEquals(List.of(), queue.getRuns());
    }
}
