package cbit.vcell.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.vcell.util.DataAccessException;
import org.vcell.util.ResultsNotAvailableYetException;
import org.vcell.util.document.Version;

import cbit.vcell.geometry.Geometry;
import cbit.vcell.math.MathDescription;
import cbit.vcell.mathmodel.MathModel;
import cbit.vcell.solver.Simulation;

/**
 * Showing the results of a simulation whose running solver is still writing its results file (dev 2026-12-10, a moving
 * boundary run; the server answers {@code 404 no-results}, "still being written, try again shortly"): the desktop says
 * the results are not available yet, with the server's words, as a notice, instead of "Error, 1 of 1 sim results failed
 * to display". Any other failure among them keeps the error dialog.
 */
@Tag("Fast")
public class ResultsNotAvailableYetNoticeTest {

    private static Simulation simulation(String name) throws Exception {
        MathModel mathModel = new MathModel(null);
        MathDescription mathDescription = new MathDescription("dummy");
        mathDescription.setGeometry(new Geometry((Version) null, 0));
        mathModel.setMathDescription(mathDescription);
        Simulation sim = new Simulation(mathDescription, mathModel);
        sim.setName(name);
        return sim;
    }

    private static final String DETAIL = "The results of simulation 257838202 job 0 are still being written and cannot be "
            + "read yet. Try again shortly.";

    @Test
    public void resultsStillBeingWrittenAreANoticeWithTheServersWords() throws Exception {
        Map<Simulation, Throwable> failures = new LinkedHashMap<>();
        // as the viewer controller's construction reports it: possibly wrapped
        failures.put(simulation("FRAP"), new RuntimeException(new ResultsNotAvailableYetException(DETAIL, null)));
        assertTrue(ClientSimManager.notAvailableYet(failures.values()));
        String message = ClientSimManager.notAvailableYetMessage(failures);
        assertEquals("The results of 'FRAP' are not available yet.\n" + DETAIL, message);
        assertFalse(message.toLowerCase().contains("error") || message.contains("failed"), message);
    }

    @Test
    public void anyOtherFailureKeepsTheErrorDialog() throws Exception {
        Map<Simulation, Throwable> failures = new LinkedHashMap<>();
        failures.put(simulation("FRAP"), new ResultsNotAvailableYetException(DETAIL, null));
        failures.put(simulation("Other"), new DataAccessException("Reading the description of simulation 1 job 0 failed: "
                + "Unexpected server error"));
        assertFalse(ClientSimManager.notAvailableYet(failures.values()));
        assertFalse(ClientSimManager.notAvailableYet(List.of()));
    }
}
