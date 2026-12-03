package org.vcell.solver.langevin;

import cbit.vcell.messaging.server.SimulationTask;
import cbit.vcell.solvers.ApplicationMessage;
import cbit.vcell.xml.XmlHelper;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The progress messages the Langevin solver prints during a local run (with --vc-print-status):
 * "progress:45.1%" before solver 1.4.18, and "progress:45.1%,estimatedTotalTime:120s" since then.
 */
@Tag("Fast")
public class LangevinSolverTest {

	// any simtask will do: the parser only needs a solver instance (the fixture is a finite-volume sim)
	private static final String SIMTASK_RESOURCE = "/org/vcell/solver/fenics/SimID_274514696_0__0.simtask.xml";

	@TempDir
	File userDir;

	private LangevinSolver createSolver() throws Exception {
		try (InputStream in = LangevinSolverTest.class.getResourceAsStream(SIMTASK_RESOURCE)) {
			assertNotNull(in, SIMTASK_RESOURCE);
			SimulationTask simTask = XmlHelper.XMLToSimTask(new String(in.readAllBytes(), StandardCharsets.UTF_8));
			return new LangevinSolver(simTask, userDir, false);
		}
	}

	@Test
	public void progressWithoutEstimate() throws Exception {
		LangevinSolver solver = createSolver();
		ApplicationMessage progress = solver.getApplicationMessage("progress:42.5%");
		assertEquals(ApplicationMessage.PROGRESS_MESSAGE, progress.getMessageType());
		assertEquals(0.425, progress.getProgress(), 1e-12);
		assertEquals(0, solver.getEstimatedTotalTimeSec(), "no estimate in the message");
	}

	@Test
	public void progressWithEstimate() throws Exception {
		LangevinSolver solver = createSolver();
		ApplicationMessage progress = solver.getApplicationMessage("progress:45.1%,estimatedTotalTime:120s");
		assertEquals(ApplicationMessage.PROGRESS_MESSAGE, progress.getMessageType());
		assertEquals(0.451, progress.getProgress(), 1e-12);
		assertEquals(120, solver.getEstimatedTotalTimeSec());

		// a later estimate replaces the earlier one; a message without one keeps the last known
		solver.getApplicationMessage("progress:60.0%,estimatedTotalTime:150s");
		assertEquals(150, solver.getEstimatedTotalTimeSec());
		solver.getApplicationMessage("progress:61.0%");
		assertEquals(150, solver.getEstimatedTotalTimeSec());
	}

	@Test
	public void anUnreadableEstimateNeverFailsTheRun() throws Exception {
		LangevinSolver solver = createSolver();
		// a fractional estimate is read and rounded
		ApplicationMessage progress = solver.getApplicationMessage("progress:45.1%,estimatedTotalTime:120.6s");
		assertEquals(0.451, progress.getProgress(), 1e-12);
		assertEquals(121, solver.getEstimatedTotalTimeSec());
		// an estimate we can't read is ignored: the progress still counts and the last known estimate stays
		progress = solver.getApplicationMessage("progress:50.0%,estimatedTotalTime:abcs");
		assertEquals(ApplicationMessage.PROGRESS_MESSAGE, progress.getMessageType());
		assertEquals(0.5, progress.getProgress(), 1e-12);
		assertEquals(121, solver.getEstimatedTotalTimeSec());
		progress = solver.getApplicationMessage("progress:55.0%,estimatedTotalTime:s");
		assertEquals(0.55, progress.getProgress(), 1e-12);
		assertEquals(121, solver.getEstimatedTotalTimeSec());
	}

	@Test
	public void dataMessage() throws Exception {
		LangevinSolver solver = createSolver();
		ApplicationMessage data = solver.getApplicationMessage("data:1.25");
		assertEquals(ApplicationMessage.DATA_MESSAGE, data.getMessageType());
		assertEquals(1.25, data.getTimepoint(), 0.0);
		assertEquals(1.25, solver.getCurrentTime(), 0.0);
	}

	@Test
	public void unrecognizedMessage() throws Exception {
		LangevinSolver solver = createSolver();
		assertThrows(RuntimeException.class, () -> solver.getApplicationMessage("hello"));
	}
}
