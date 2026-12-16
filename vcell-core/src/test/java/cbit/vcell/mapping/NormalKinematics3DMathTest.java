package cbit.vcell.mapping;

import cbit.vcell.biomodel.BioModel;
import cbit.vcell.math.Function;
import cbit.vcell.math.MathDescription;
import cbit.vcell.math.MembraneSubDomain;
import cbit.vcell.solver.SimulationJob;
import cbit.vcell.messaging.server.SimulationTask;
import cbit.vcell.solver.Simulation;
import cbit.vcell.solver.SolverDescription;
import cbit.vcell.solver.SolverException;
import cbit.vcell.solver.server.SolverFactory;
import cbit.vcell.xml.XMLSource;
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
 * A BioModel whose membrane moves along its own normal generates math that calls the normal's components (vcell#2598):
 * {@code normalX()}, {@code normalY()} and, in 3D, {@code normalZ()} (formerly the placeholder
 * {@code normalZ_not_implemented()}, which no solver could run). A solver with no membrane normal refuses that math
 * before it starts.
 */
@Tag("Fast")
public class NormalKinematics3DMathTest {

	/** BioModel 165181964: a 2D disk moving along its normal at a speed of its species, velocity (normalX*C, normalY*C) */
	private static final String DISK_2D = "/org/vcell/sbml/vcml_testmodels/biomodel_165181964.vcml";
	private static final String SURFACE = "sobj_subdomain11_subdomain00";

	@TempDir
	File userDir;

	private static String resourceText(String resource) throws Exception {
		try (InputStream in = NormalKinematics3DMathTest.class.getResourceAsStream(resource)) {
			assertNotNull(in, resource);
			return new String(in.readAllBytes(), StandardCharsets.UTF_8).replace("\r\n", "\n");
		}
	}

	private static String replaceOnce(String text, String target, String replacement) {
		assertEquals(1, text.split(java.util.regex.Pattern.quote(target), -1).length - 1, target);
		return text.replace(target, replacement);
	}

	/** the 2D disk made a 3D sphere moving along its normal: velocity (normalX*C, normalY*C, normalZ*C) */
	private static BioModel sphere3D() throws Exception {
		String vcml = resourceText(DISK_2D);
		vcml = replaceOnce(vcml, "<Geometry Name=\"Geometry555722181\" Dimension=\"2\">",
				"<Geometry Name=\"Geometry555722181\" Dimension=\"3\">");
		vcml = replaceOnce(vcml, "<Extent X=\"3.0\" Y=\"3.0\" Z=\"10.0\" /><Origin X=\"-1.5\" Y=\"-1.5\" Z=\"0.0\" />",
				"<Extent X=\"3.0\" Y=\"3.0\" Z=\"3.0\" /><Origin X=\"-1.5\" Y=\"-1.5\" Z=\"-1.5\" />");
		vcml = replaceOnce(vcml, "<AnalyticExpression>(((x ^ 2.0) + (y ^ 2.0)) &lt; (1.0 ^ 2.0))</AnalyticExpression>",
				"<AnalyticExpression>(((x ^ 2.0) + (y ^ 2.0) + (z ^ 2.0)) &lt; (1.0 ^ 2.0))</AnalyticExpression>");
		// the 2D surface description's regions are recomputed for the 3D geometry
		vcml = vcml.replaceAll("<SurfaceDescription [^>]*>(?s:.*?)</SurfaceDescription>",
				"<SurfaceDescription NumSamplesX=\"31\" NumSamplesY=\"31\" NumSamplesZ=\"31\" CutoffFrequency=\"0.3\" />");
		vcml = replaceOnce(vcml, "<Parameter Name=\"velocityZ\" Role=\"SurfaceVelocityZ\" Unit=\"um.s-1\">0.0</Parameter>",
				"<Parameter Name=\"velocityZ\" Role=\"SurfaceVelocityZ\" Unit=\"um.s-1\">(" + SURFACE + "_normalZ * C)</Parameter>");
		vcml = vcml.replaceAll("<Size X=\"(\\d+)\" Y=\"(\\d+)\" Z=\"1\" />", "<Size X=\"$1\" Y=\"$2\" Z=\"$1\" />");
		BioModel bioModel = XmlHelper.XMLToBioModel(new XMLSource(vcml));
		bioModel.getSimulationContext("Application0").getGeometry().precomputeAll(new cbit.vcell.geometry.GeometryThumbnailImageFactoryAWT(), true, false);
		return bioModel;
	}

	private static MathDescription generateMath(BioModel bioModel) throws Exception {
		SimulationContext application = bioModel.getSimulationContext("Application0");
		return application.createNewMathMapping().getMathDescription();
	}

	@Test
	public void testA3DNormalLawGeneratesNormalZ() throws Exception {
		BioModel bioModel = sphere3D();
		assertEquals(3, bioModel.getSimulationContext("Application0").getGeometry().getDimension());
		MathDescription math = generateMath(bioModel);
		String vcml = math.getVCML_database();
		assertFalse(vcml.contains("normalZ_not_implemented"), vcml);
		assertTrue(math.isValid(), math.getWarning());

		assertEquals("normalX()", ((Function) math.getVariable(SURFACE + "_normalX")).getExpression().infix());
		assertEquals("normalY()", ((Function) math.getVariable(SURFACE + "_normalY")).getExpression().infix());
		assertEquals("normalZ()", ((Function) math.getVariable(SURFACE + "_normalZ")).getExpression().infix());
		assertEquals("(" + SURFACE + "_normalZ * C)", math.getVariable("sproc_0.velocityZ").getExpression().infix());
		MembraneSubDomain membrane = java.util.Collections.list(math.getSubDomains()).stream()
				.filter(MembraneSubDomain.class::isInstance).map(MembraneSubDomain.class::cast).findFirst().orElseThrow();
		assertTrue(membrane.isMoving());
		assertEquals(SURFACE + "_velZ", membrane.getVelocityZ().infix());

		// the math reads back from its VCML and its XML as written
		MathDescription fromVcml = MathDescription.fromEditor(math, vcml);
		assertEquals(vcml, fromVcml.getVCML_database());
	}

	@Test
	public void testA2DNormalLawHasNoNormalZ() throws Exception {
		// the same model in 2D: X and Y only, as before
		MathDescription math = generateMath(XmlHelper.XMLToBioModel(new XMLSource(resourceText(DISK_2D))));
		String vcml = math.getVCML_database();
		assertTrue(vcml.contains("normalX()") && vcml.contains("normalY()"), vcml);
		assertFalse(vcml.contains("normalZ"), vcml);
		assertTrue(math.isValid(), math.getWarning());
	}

	@Test
	public void testASolverWithNoNormalRefusesIt() throws Exception {
		BioModel bioModel = sphere3D();
		SimulationContext application = bioModel.getSimulationContext("Application0");
		MathDescription math = generateMath(bioModel);
		Simulation simulation = new Simulation(math, application);
		simulation.getSolverTaskDescription().setSolverDescription(SolverDescription.SundialsPDE);
		assertSame(SolverDescription.SundialsPDE, simulation.getSolverTaskDescription().getSolverDescription());

		// before the run, as an issue with a remedy
		List<Issue> issues = new ArrayList<>();
		simulation.gatherIssues(new IssueContext(), issues);
		issues.removeIf(i -> !i.getCategory().name().equals("MembraneNormal_NotSupported"));
		assertEquals(1, issues.size(), issues.toString());
		assertEquals("The solver '" + SolverDescription.SundialsPDE.getDisplayLabel() + "' cannot evaluate the membrane "
				+ "normal that this model's math uses (normalX(), normalY(), normalZ() in a membrane's velocity): it has no "
				+ "membrane normal.", issues.get(0).getMessage());
		assertEquals(Issue.Severity.ERROR, issues.get(0).getSeverity());

		// and when a solver is started from it (desktop, batch worker or CLI), before its input is written
		SimulationTask simTask = new SimulationTask(new SimulationJob(simulation, 0, null), 0);
		SolverException refused = assertThrows(SolverException.class,
				() -> SolverFactory.createSolver(userDir, simTask, false));
		assertTrue(refused.getMessage().startsWith(issues.get(0).getMessage()), refused.getMessage());
	}
}
