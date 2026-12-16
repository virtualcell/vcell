package cbit.vcell.solver;

import cbit.vcell.math.MembraneNormalZTest;
import cbit.vcell.messaging.server.SimulationTask;
import cbit.vcell.solver.server.SolverFactory;
import cbit.vcell.xml.XmlHelper;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.vcell.util.Issue;
import org.vcell.util.IssueContext;

import java.io.File;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * A solver given math that calls the membrane's normal ({@code normalX()}, {@code normalY()}, {@code normalZ()}) it
 * has no value for refuses it before it starts (vcell#2598): as an issue before a run, and in
 * {@link SolverFactory#createSolver} on every path that starts one. Only FEniCSx (in a moving membrane's velocity;
 * Z in 3D) and Moving Boundary (X and Y) have a membrane normal.
 */
@Tag("Fast")
public class MembraneNormalRefusalTest {

	private static final String MOVING_2D = "/org/vcell/solver/fenics/moving_SimID_274641196_0__0.simtask.xml";

	@TempDir
	File userDir;

	private static SimulationTask task(String xml, SolverDescription solver) throws Exception {
		SimulationTask simTask = XmlHelper.XMLToSimTask(xml);
		simTask.getSimulation().getSolverTaskDescription().setSolverDescription(solver);
		assertSame(solver, simTask.getSimulation().getSolverTaskDescription().getSolverDescription());
		return simTask;
	}

	private static List<Issue> normalIssues(SimulationTask simTask) {
		List<Issue> issues = new ArrayList<>();
		simTask.getSimulation().gatherIssues(new IssueContext(), issues);
		// by name, so that this test compiles (and fails) where the category does not exist yet
		issues.removeIf(i -> !i.getCategory().name().equals("MembraneNormal_NotSupported"));
		return issues;
	}

	private static String moving2DOnItsNormal(String velocityY) throws Exception {
		String xml;
		try (InputStream in = MembraneNormalRefusalTest.class.getResourceAsStream(MOVING_2D)) {
			assertNotNull(in, MOVING_2D);
			xml = new String(in.readAllBytes(), StandardCharsets.UTF_8).replace("\r\n", "\n");
		}
		String edited = xml
				.replace("<Function Name=\"sproc_0.velocityX\" Domain=\"cell_ec_membrane\">sin(t)</Function>",
						"<Function Name=\"sproc_0.velocityX\" Domain=\"cell_ec_membrane\">(0.5 * normalX())</Function>")
				.replace("<Function Name=\"sproc_0.velocityY\" Domain=\"cell_ec_membrane\">cos(t)</Function>",
						"<Function Name=\"sproc_0.velocityY\" Domain=\"cell_ec_membrane\">" + velocityY + "</Function>");
		assertTrue(edited.contains("(0.5 * normalX())") && edited.contains(velocityY));
		return edited;
	}

	@Test
	public void testSolversWithNoNormalRefuseIt() throws Exception {
		String sphere = MembraneNormalZTest.sphereOnItsNormal(0.5);
		for (SolverDescription solver : List.of(SolverDescription.SundialsPDE, SolverDescription.FiniteVolumeStandalone,
				SolverDescription.Chombo, SolverDescription.Smoldyn)) {
			SimulationTask simTask = task(sphere, solver);
			List<Issue> issues = normalIssues(simTask);
			assertEquals(1, issues.size(), solver + ": " + issues);
			assertEquals("The solver '" + solver.getDisplayLabel() + "' cannot evaluate the membrane normal that this "
					+ "model's math uses (normalX(), normalY(), normalZ() in a membrane's velocity): it has no membrane normal.",
					issues.get(0).getMessage());
			SolverException refused = assertThrows(SolverException.class,
					() -> SolverFactory.createSolver(userDir, simTask, false), solver.toString());
			assertTrue(refused.getMessage().startsWith(issues.get(0).getMessage()), refused.getMessage());
		}
	}

	@Test
	public void testMovingBoundaryRefusesNormalZ() throws Exception {
		// 3D: the dimension issue says it already (no second issue); starting it is refused for normalZ()
		SimulationTask sphere = task(MembraneNormalZTest.sphereOnItsNormal(0.5), SolverDescription.MovingBoundary);
		assertEquals(List.of(), normalIssues(sphere));
		List<Issue> all = new ArrayList<>();
		sphere.getSimulation().gatherIssues(new IssueContext(), all);
		assertTrue(all.stream().anyMatch(i -> i.getCategory() == Issue.IssueCategory.MovingBoundary_Dimension_NotSupported));
		SolverException refused = assertThrows(SolverException.class,
				() -> SolverFactory.createSolver(userDir, sphere, false));
		assertTrue(refused.getMessage().contains("(normalZ() in a membrane's velocity)"), refused.getMessage());

		// 2D: normalX() and normalY() run as before; normalZ() is refused
		assertEquals(List.of(), normalIssues(task(moving2DOnItsNormal("(0.5 * normalY())"), SolverDescription.MovingBoundary)));
		List<Issue> issues = normalIssues(task(moving2DOnItsNormal("(0.5 * normalY() + 0.1 * normalZ())"),
				SolverDescription.MovingBoundary));
		assertEquals(1, issues.size(), issues.toString());
		assertEquals("The solver 'Moving Boundary' cannot evaluate the membrane normal that this model's math uses "
				+ "(normalZ() in a membrane's velocity): it has normalX() and normalY() only (it runs 2D geometries).",
				issues.get(0).getMessage());
	}

	@Test
	public void testANormalOutsideTheVelocityIsRefusedWithoutSendingTheUserToFenics() throws Exception {
		// in a rate: FEniCSx would refuse it too, so the remedy is to move it into the velocity
		String inARate = moving2DOnItsNormal("(0.5 * normalY())").replaceFirst("<Rate>0.0</Rate>", "<Rate>(0.1 * normalX())</Rate>");
		List<Issue> issues = normalIssues(task(inARate, SolverDescription.SundialsPDE));
		assertEquals(1, issues.size(), issues.toString());
		assertTrue(issues.get(0).getMessage().contains("(normalX(), normalY() in a membrane's velocity; normalX() elsewhere in "
				+ "its equations)"), issues.get(0).getMessage());
		assertTrue(issues.get(0).getTooltip().startsWith("Use the membrane's normal only in its velocity"),
				issues.get(0).getTooltip());

		// in an event: scanned too
		String inAnEvent = moving2DOnItsNormal("cos(t)").replace("  </MathDescription>",
				"    <Event Name=\"event0\"><Trigger>(t &gt; (1.0 + normalZ()))</Trigger>"
						+ "<EventAssignment Variable=\"C_cyt\">0.0</EventAssignment></Event>\n  </MathDescription>");
		assertTrue(inAnEvent.contains("<Event Name"));
		SimulationTask simTask = task(inAnEvent, SolverDescription.SundialsPDE);
		issues = normalIssues(simTask);
		assertEquals(1, issues.size(), issues.toString());
		assertTrue(issues.get(0).getMessage().contains("normalZ() elsewhere in its equations"), issues.get(0).getMessage());
		assertThrows(SolverException.class, () -> SolverFactory.createSolver(userDir, simTask, false));
	}

	@Test
	public void testFenicsEvaluatesTheNormalInTheVelocity() throws Exception {
		// 3D: X, Y and Z; 2D: X and Y. The solver is created (its own checks, FenicsSolverTest, are not this test's)
		for (String xml : List.of(MembraneNormalZTest.sphereOnItsNormal(0.5), moving2DOnItsNormal("(0.5 * normalY())"))) {
			SimulationTask simTask = task(xml, SolverDescription.FEniCSx);
			assertEquals(List.of(), normalIssues(simTask));
			assertNotNull(SolverFactory.createSolver(userDir, simTask, false));
		}
	}

	@Test
	public void testANormalNoEquationReachesIsNotRefused() throws Exception {
		// a function that reads the normal but that no equation or velocity uses is never evaluated by a solver
		String xml = MembraneNormalZTest.sphereOnItsNormal(0.5)
				.replace("<Velocity>\n        <X>sobj_Cyt1_EC0_velX</X>\n        <Y>sobj_Cyt1_EC0_velY</Y>\n        <Z>sobj_Cyt1_EC0_velZ</Z>\n      </Velocity>\n", "");
		assertFalse(xml.contains("<Velocity>"));
		SimulationTask simTask = task(xml, SolverDescription.SundialsPDE);
		assertFalse(simTask.getSimulation().getMathDescription().isMovingMembrane());
		assertEquals(List.of(), normalIssues(simTask));
		assertNotNull(SolverFactory.createSolver(userDir, simTask, false));
	}
}
