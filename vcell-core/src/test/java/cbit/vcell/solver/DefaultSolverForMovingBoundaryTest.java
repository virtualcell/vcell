package cbit.vcell.solver;

import cbit.vcell.biomodel.BioModel;
import cbit.vcell.mapping.SimulationContext;
import cbit.vcell.math.MathDescription;
import cbit.vcell.mathmodel.MathModel;
import cbit.vcell.messaging.server.SimulationTask;
import cbit.vcell.resource.PropertyLoader;
import cbit.vcell.xml.XMLSource;
import cbit.vcell.xml.XmlHelper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.vcell.solver.fenics.FenicsSolver;
import org.vcell.util.CommentStringTokenizer;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/**
 * A new simulation of moving-boundary math defaults to FEniCSx when FEniCSx is offered and solves it, else to the
 * Moving Boundary solver; saved simulations keep their solver; every other math keeps its default.
 */
@Tag("Fast")
@ResourceLock("vcellGlobalConfig") // sets vcell.fenics.enabled, which FenicsSolverTest sets and clears
public class DefaultSolverForMovingBoundaryTest {

	private static final String FENICS = "/org/vcell/solver/fenics/";
	/** a saved simulation (solver MovingB) of a 2D analytic disk swept by a front at (sin t, cos t) */
	private static final String MOVING = FENICS + "moving_SimID_274641196_0__0.simtask.xml";
	/** a 3D analytic sphere pinched by a ring: the Moving Boundary solver runs 2D only */
	private static final String MOVING_3D = FENICS + "moving3d_furrow_SimID_516481304_0__0.simtask.xml";

	private final String savedFenicsEnabled = System.getProperty(PropertyLoader.fenicsEnabled);

	@BeforeEach
	public void fenicsEnabledByDefault() {
		System.clearProperty(PropertyLoader.fenicsEnabled); // on by default, whatever an earlier test class left
	}

	@AfterEach
	public void restoreFenicsEnabled() {
		if (savedFenicsEnabled == null) System.clearProperty(PropertyLoader.fenicsEnabled);
		else System.setProperty(PropertyLoader.fenicsEnabled, savedFenicsEnabled);
	}

	private static String resourceText(String resource) throws Exception {
		try (InputStream in = DefaultSolverForMovingBoundaryTest.class.getResourceAsStream(resource)) {
			assertNotNull(in, resource);
			return new String(in.readAllBytes(), StandardCharsets.UTF_8).replace("\r\n", "\n");
		}
	}

	private static MathDescription mathOf(String simTaskXml) throws Exception {
		return XmlHelper.XMLToSimTask(simTaskXml).getSimulation().getMathDescription();
	}

	/** the solver a new simulation of {@code math} starts with */
	private static SolverDescription newSimulationSolver(MathDescription math) {
		return new Simulation(math, (SimulationOwner) null).getSolverTaskDescription().getSolverDescription();
	}

	private static String replaceOnce(String text, String target, String replacement) {
		assertEquals(1, text.split(java.util.regex.Pattern.quote(target), -1).length - 1, "expected once: " + target);
		return text.replace(target, replacement);
	}

	// ---------------------------------------------------------------- FEniCSx where it solves the math

	@Test
	public void aNewMovingBoundarySimulationOfA2DAnalyticModelDefaultsToFenicsx() throws Exception {
		MathDescription math = mathOf(resourceText(MOVING));
		assertTrue(math.isMovingMembrane());
		assertSame(SolverDescription.MovingBoundary, SolverDescription.getDefaultSolverDescription(math),
				"the math alone still says MovingBoundary: the rule needs the simulation");
		assertSame(SolverDescription.FEniCSx, newSimulationSolver(math));
	}

	@Test
	public void aNew3DMovingBoundarySimulationDefaultsToFenicsx() throws Exception {
		assertSame(SolverDescription.FEniCSx, newSimulationSolver(mathOf(resourceText(MOVING_3D))));
	}

	@Test
	public void aNewSimulationInAMovingBoundaryApplicationDefaultsToFenicsx() throws Exception {
		// BioModel 165181964: a 2D analytic moving-boundary application whose two saved simulations use MovingB
		BioModel bioModel = XmlHelper.XMLToBioModel(new XMLSource(resourceText("/org/vcell/sbml/vcml_testmodels/biomodel_165181964.vcml")));
		SimulationContext application = bioModel.getSimulationContext(0);
		assertTrue(application.getMathDescription().isMovingMembrane());
		for (Simulation saved : application.getSimulations()) {
			assertSame(SolverDescription.MovingBoundary, saved.getSolverTaskDescription().getSolverDescription(),
					"a saved simulation keeps its solver: " + saved.getName());
		}
		Simulation added = application.addNewSimulation(SimulationOwner.DEFAULT_SIM_NAME_PREFIX,
				new cbit.vcell.mapping.MathMappingCallbackTaskAdapter(null), cbit.vcell.mapping.SimulationContext.NetworkGenerationRequirements.ComputeFullNoTimeout);
		assertEquals(List.of(), FenicsSolver.unsupportedReasons(added));
		assertSame(SolverDescription.FEniCSx, added.getSolverTaskDescription().getSolverDescription());
		for (Simulation saved : application.getSimulations()) {
			if (saved != added) assertSame(SolverDescription.MovingBoundary, saved.getSolverTaskDescription().getSolverDescription());
		}
	}

	@Test
	public void aNewSimulationInAMathModelDefaultsToFenicsx() throws Exception {
		MathModel mathModel = new MathModel(null);
		mathModel.setMathDescription(mathOf(resourceText(MOVING)));
		Simulation added = mathModel.addNewSimulation(SimulationOwner.DEFAULT_SIM_NAME_PREFIX);
		assertSame(SolverDescription.FEniCSx, added.getSolverTaskDescription().getSolverDescription());
	}

	// ---------------------------------------------------------------- the settings are those the solver list sets

	@Test
	public void aDefaultFenicsxSimulationHasTheSettingsOfOneSwitchedToFenicsxInTheSolverList() throws Exception {
		MathDescription math = mathOf(resourceText(MOVING));
		Simulation byDefault = new Simulation(math, (SimulationOwner) null);
		assertSame(SolverDescription.FEniCSx, byDefault.getSolverTaskDescription().getSolverDescription());

		// as before this change: a MovingBoundary default, then the user picks FEniCSx in the solver list, which sets
		// it on the panel's copy of the task description (SolverTaskDescriptionAdvancedPanel) that the editor applies
		System.setProperty(PropertyLoader.fenicsEnabled, "false");
		Simulation switched = new Simulation(math, (SimulationOwner) null);
		System.setProperty(PropertyLoader.fenicsEnabled, "true");
		assertSame(SolverDescription.MovingBoundary, switched.getSolverTaskDescription().getSolverDescription());
		assertNotNull(switched.getSolverTaskDescription().getMovingBoundarySolverOptions());
		SolverTaskDescription tornOff = new SolverTaskDescription(switched, switched.getSolverTaskDescription());
		tornOff.setSolverDescription(SolverDescription.FEniCSx);
		switched.setSolverTaskDescription(tornOff);

		SolverTaskDescription a = byDefault.getSolverTaskDescription();
		SolverTaskDescription b = switched.getSolverTaskDescription();
		assertTrue(a.compareEqual(b), "\n" + a.getVCML() + "\n" + b.getVCML());
		assertEquals(b.getVCML(), a.getVCML());
		assertTrue(a.getTimeStep().compareEqual(b.getTimeStep()));
		assertTrue(a.getOutputTimeSpec().compareEqual(b.getOutputTimeSpec()));
		assertTrue(a.getTimeBounds().compareEqual(b.getTimeBounds()));
		assertNull(a.getMovingBoundarySolverOptions());
		assertNull(b.getMovingBoundarySolverOptions());
		assertTrue(byDefault.getMeshSpecification().compareEqual(switched.getMeshSpecification()));
		assertFalse(byDefault.hasCellCenteredMesh());
	}

	// ---------------------------------------------------------------- MovingBoundary where FEniCSx refuses

	private static void assertRefusedAndMovingBoundary(MathDescription math, String reasonFragment) {
		Simulation simulation = new Simulation(math, (SimulationOwner) null);
		List<String> reasons = FenicsSolver.unsupportedReasons(simulation);
		assertTrue(reasons.stream().anyMatch(r -> r.contains(reasonFragment)), reasons.toString());
		assertSame(SolverDescription.MovingBoundary, simulation.getSolverTaskDescription().getSolverDescription(), reasons.toString());
	}

	@Test
	public void a2DImageGeometryDefaultsToFenicsxAndMovingBoundarySaysWhy() throws Exception {
		// BioModel 294599465 ("moving_bleb"): moving boundary on a 2D image geometry, which FEniCSx runs (vcell-fenics
		// ADR 025) and the Moving Boundary solver does not
		BioModel bioModel = XmlHelper.XMLToBioModel(new XMLSource(resourceText("/cbit/vcell/math/moving_bleb_biomodel_294599465.vcml")));
		SimulationContext application = bioModel.getSimulationContext("moving_bleb");
		// its stored math predates Dilution, the one thing FEniCSx refuses it for; regenerated, it states it
		List<String> stored = FenicsSolver.unsupportedReasons(new Simulation(application.getMathDescription(), application));
		assertEquals(1, stored.size(), stored.toString());
		assertTrue(stored.get(0).contains("does not state Dilution"), stored.get(0));
		// on the Moving Boundary solver, which the stored math falls back to, a tip must not send the user to FEniCSx,
		// which refuses it too: it says why FEniCSx cannot run it either
		Simulation onStored = new Simulation(application.getMathDescription(), application);
		onStored.getSolverTaskDescription().setSolverDescription(SolverDescription.MovingBoundary);
		List<org.vcell.util.Issue> storedIssues = new java.util.ArrayList<>();
		onStored.gatherIssues(new org.vcell.util.IssueContext(), storedIssues);
		List<org.vcell.util.Issue> mbIssues = storedIssues.stream()
				.filter(i -> i.getCategory().name().startsWith("MovingBoundary_")).toList();
		assertFalse(mbIssues.isEmpty(), storedIssues.toString());
		for (org.vcell.util.Issue issue : mbIssues) {
			assertTrue(issue.getTooltip().startsWith("The FEniCSx solver cannot run it either: ")
					&& issue.getTooltip().contains("does not state Dilution"), issue.getTooltip());
		}
		application.setMathDescription(application.createNewMathMapping().getMathDescription());
		Simulation added = application.addNewSimulation(SimulationOwner.DEFAULT_SIM_NAME_PREFIX,
				new cbit.vcell.mapping.MathMappingCallbackTaskAdapter(null), cbit.vcell.mapping.SimulationContext.NetworkGenerationRequirements.ComputeFullNoTimeout);
		assertTrue(added.getMathDescription().isMovingMembrane());
		assertEquals(List.of(), FenicsSolver.unsupportedReasons(added));
		assertSame(SolverDescription.FEniCSx, added.getSolverTaskDescription().getSolverDescription());

		// switched to the Moving Boundary solver: its refusals send the user to FEniCSx, which runs this (vcell#2262)
		added.getSolverTaskDescription().setSolverDescription(SolverDescription.MovingBoundary);
		List<org.vcell.util.Issue> issues = new java.util.ArrayList<>();
		added.gatherIssues(new org.vcell.util.IssueContext(), issues);
		org.vcell.util.Issue image = issues.stream()
				.filter(i -> i.getCategory() == org.vcell.util.Issue.IssueCategory.MovingBoundary_Geometry_NotSupported
						&& i.getMessage().contains("does not run image-based geometries"))
				.findFirst().orElseThrow(() -> new AssertionError(issues.toString()));
		assertEquals(Simulation.MOVING_BOUNDARY_TIP_IMAGE, image.getTooltip());
		assertTrue(image.getTooltip().startsWith("Use the FEniCSx solver, which runs moving boundaries on image-based geometries"));
		org.vcell.util.Issue membraneSpecies = issues.stream()
				.filter(i -> i.getCategory() == org.vcell.util.Issue.IssueCategory.MovingBoundary_MembraneSpecies_NotSupported)
				.findFirst().orElseThrow(() -> new AssertionError(issues.toString()));
		assertEquals(Simulation.MOVING_BOUNDARY_TIP_MEMBRANE_SPECIES, membraneSpecies.getTooltip());

		// the error dialog shows each refusal's tip under it, so the remedy reaches the user
		RuntimeException dialog = assertThrows(RuntimeException.class,
				() -> org.vcell.util.document.DocumentValidUtil.checkIssuesForErrors(new java.util.Vector<>(issues)));
		assertTrue(dialog.getMessage().contains(image.getMessage() + "\n  " + Simulation.MOVING_BOUNDARY_TIP_IMAGE), dialog.getMessage());
		assertTrue(dialog.getMessage().contains(membraneSpecies.getMessage() + "\n  " + Simulation.MOVING_BOUNDARY_TIP_MEMBRANE_SPECIES),
				dialog.getMessage());
	}

	@Test
	public void a3DImageWithSpeciesOutsideTheFrontDefaultsToFenicsx() throws Exception {
		// FEniCSx runs a 3D image moving boundary with species outside the front too (vcell-fenics 0.4.1, ADR 028 increment 2)
		String xml = resourceText(MOVING_3D);
		xml = replaceOnce(xml, "<VolumeVariable Name=\"Dex\" Domain=\"Cyt\" />",
				"<VolumeVariable Name=\"Dex\" Domain=\"Cyt\" /><VolumeVariable Name=\"E_ec\" Domain=\"EC\" />");
		xml = replaceOnce(xml, "      <BoundaryType Boundary=\"Zp\" Type=\"Flux\" />\n    </CompartmentSubDomain>\n    <MembraneSubDomain",
				"      <BoundaryType Boundary=\"Zp\" Type=\"Flux\" />\n"
						+ "      <PdeEquation Name=\"E_ec\" SolutionType=\"Unknown\"><Rate>0.0</Rate><Diffusion>1.0</Diffusion><Initial>1.0</Initial></PdeEquation>\n"
						+ "    </CompartmentSubDomain>\n    <MembraneSubDomain");
		xml = replaceOnce(xml, "<JumpCondition Name=\"Dex\">",
				"<JumpCondition Name=\"E_ec\"><InFlux>0.0</InFlux><OutFlux>0.0</OutFlux></JumpCondition><JumpCondition Name=\"Dex\">");
		MathDescription math = mathOf(xml);
		assertSame(SolverDescription.FEniCSx, newSimulationSolver(math), "on the analytic furrow FEniCSx runs it");
		org.vcell.solver.fenics.FenicsSolverTest.makeImageBased(math.getGeometry());
		assertTrue(math.getGeometry().getGeometrySpec().hasImage());
		assertSame(SolverDescription.FEniCSx, newSimulationSolver(math), "on the 3D image too");
	}

	@Test
	public void twoMovingMembranesDefaultToMovingBoundary() throws Exception {
		// a nucleus inside the cell, its membrane moving too
		String xml = resourceText(MOVING);
		xml = replaceOnce(xml, "    <CompartmentSubDomain Name=\"ec\">",
				"    <CompartmentSubDomain Name=\"nuc\" />\n    <CompartmentSubDomain Name=\"ec\">");
		xml = replaceOnce(xml, "    <Version Name=\"moving boundary_generated\"",
				"    <MembraneSubDomain Name=\"nuc_cell_membrane\" InsideCompartment=\"nuc\" OutsideCompartment=\"cell\">\n"
						+ "      <Velocity>\n        <X>1.0</X>\n        <Y>0.0</Y>\n      </Velocity>\n    </MembraneSubDomain>\n"
						+ "    <Version Name=\"moving boundary_generated\"");
		xml = replaceOnce(xml, "    <SubVolume Name=\"cell\" Handle=\"1\"",
				"    <SubVolume Name=\"nuc\" Handle=\"2\" Type=\"Analytical\">\n"
						+ "      <AnalyticExpression>((((x - 5.0) ^ 2.0) + ((y - 5.0) ^ 2.0)) &lt; (1.0 ^ 2.0))</AnalyticExpression>\n"
						+ "    </SubVolume>\n    <SubVolume Name=\"cell\" Handle=\"1\"");
		xml = replaceOnce(xml, "    <SurfaceClass Name=\"cell_ec_membrane\"",
				"    <SurfaceClass Name=\"nuc_cell_membrane\" SubVolume1Ref=\"nuc\" SubVolume2Ref=\"cell\" />\n"
						+ "    <SurfaceClass Name=\"cell_ec_membrane\"");
		xml = replaceOnce(xml, "      <MembraneRegion Name=\"membrane_ec0_cell1\"",
				"      <VolumeRegion Name=\"nuc2\" RegionID=\"2\" SubVolume=\"nuc\" Size=\"3.14\" Unit=\"um2\" />\n"
						+ "      <MembraneRegion Name=\"membrane_cell1_nuc2\" VolumeRegion1=\"nuc2\" VolumeRegion2=\"cell1\" Size=\"6.28\" Unit=\"um\" />\n"
						+ "      <MembraneRegion Name=\"membrane_ec0_cell1\"");
		assertRefusedAndMovingBoundary(mathOf(xml), "this model moves 2");
	}

	@Test
	public void aNonDiffusingSpeciesDefaultsToMovingBoundary() throws Exception {
		String xml = resourceText(MOVING);
		xml = replaceOnce(xml, "<VolumeVariable Name=\"C_cyt\" Domain=\"cell\" />",
				"<VolumeVariable Name=\"C_cyt\" Domain=\"cell\" /><VolumeVariable Name=\"E_ec\" Domain=\"ec\" />");
		xml = replaceOnce(xml, "    </CompartmentSubDomain>\n    <MembraneSubDomain",
				"      <OdeEquation Name=\"E_ec\" SolutionType=\"Unknown\"><Rate>0.0</Rate><Initial>1.0</Initial></OdeEquation>\n"
						+ "    </CompartmentSubDomain>\n    <MembraneSubDomain");
		assertRefusedAndMovingBoundary(mathOf(xml), "has non-diffusing E_ec");
	}

	/** the moving fixture with a diffusing species on the moving membrane, its math stating Dilution or not */
	private static String withMembraneSpecies(boolean dilution) throws Exception {
		String xml = resourceText(MOVING);
		xml = replaceOnce(xml, "<VolumeVariable Name=\"C_cyt\" Domain=\"cell\" />",
				"<VolumeVariable Name=\"C_cyt\" Domain=\"cell\" /><MembraneVariable Name=\"S_pm\" Domain=\"cell_ec_membrane\" />");
		xml = replaceOnce(xml, "OutsideCompartment=\"ec\">",
				"OutsideCompartment=\"ec\"" + (dilution ? " Dilution=\"true\"" : "") + ">\n"
						+ "      <PdeEquation Name=\"S_pm\" SolutionType=\"Unknown\"><Rate>0.0</Rate><Diffusion>1.0</Diffusion><Initial>1.0</Initial></PdeEquation>");
		return xml;
	}

	@Test
	public void mathWithoutDilutionDefaultsToMovingBoundary() throws Exception {
		assertRefusedAndMovingBoundary(mathOf(withMembraneSpecies(false)), "does not state Dilution");
		// the control: the same math stating Dilution is solved by FEniCSx
		assertSame(SolverDescription.FEniCSx, newSimulationSolver(mathOf(withMembraneSpecies(true))));
	}

	@Test
	public void aLoneMembraneMovingAlongItsNormalDefaultsToMovingBoundary() throws Exception {
		// species on the moving membrane only, the front moving along its normal: vcell-fenics refuses it at its start
		assertRefusedAndMovingBoundary(mathOf(org.vcell.solver.fenics.FenicsSolverTest.loneMovingMembrane(resourceText(MOVING), true)),
				"along its own normal");
		// the control: the same membrane moving by a velocity of position is solved by FEniCSx
		assertSame(SolverDescription.FEniCSx, newSimulationSolver(mathOf(org.vcell.solver.fenics.FenicsSolverTest.loneMovingMembrane(resourceText(MOVING), false))));
	}

	@Test
	public void a1DMovingBoundaryDefaultsToMovingBoundary() throws Exception {
		String xml = resourceText(MOVING);
		xml = replaceOnce(xml, "Dimension=\"2\"", "Dimension=\"1\"");
		xml = replaceOnce(xml, "<AnalyticExpression>((((x - 5.0) ^ 2.0) + ((y - 5.0) ^ 2.0)) &lt; (3.0 ^ 2.0))</AnalyticExpression>",
				"<AnalyticExpression>(x &lt; 5.0)</AnalyticExpression>");
		xml = replaceOnce(xml, "<Size X=\"31\" Y=\"31\" Z=\"1\" />", "<Size X=\"31\" Y=\"1\" Z=\"1\" />");
		assertRefusedAndMovingBoundary(mathOf(xml), "this one is 1D");
	}

	// ---------------------------------------------------------------- the kill switch

	@Test
	public void withFenicsSwitchedOffTheDefaultStaysMovingBoundary() throws Exception {
		System.setProperty(PropertyLoader.fenicsEnabled, "false");
		assertFalse(SolverDescription.FEniCSx.isOffered());
		assertSame(SolverDescription.MovingBoundary, newSimulationSolver(mathOf(resourceText(MOVING))));
		assertSame(SolverDescription.MovingBoundary, newSimulationSolver(mathOf(resourceText(MOVING_3D))));
	}

	// ---------------------------------------------------------------- saved simulations keep their solver

	@Test
	public void aSavedMovingBoundarySimulationReloadsAsMovingBoundary() throws Exception {
		String xml = resourceText(MOVING);
		SimulationTask loaded = XmlHelper.XMLToSimTask(xml);
		Simulation simulation = loaded.getSimulation();
		assertSame(SolverDescription.MovingBoundary, simulation.getSolverTaskDescription().getSolverDescription());
		assertEquals(List.of(), FenicsSolver.unsupportedReasons(simulation), "FEniCSx could solve it: still not switched");

		// read exactly as with FEniCSx switched off, i.e. as before this change (XmlReader starts from a default)
		System.setProperty(PropertyLoader.fenicsEnabled, "false");
		SimulationTask before = XmlHelper.XMLToSimTask(xml);
		System.setProperty(PropertyLoader.fenicsEnabled, "true");
		assertTrue(simulation.getSolverTaskDescription().compareEqual(before.getSimulation().getSolverTaskDescription()));
		assertEquals(XmlHelper.simTaskToXML(before), XmlHelper.simTaskToXML(loaded));

		// the database form (SimulationTable): its VCML read back keeps MovingBoundary too
		Simulation fromDatabase = new Simulation(simulation.getSimulationVersion(), simulation.getMathDescription(),
				new CommentStringTokenizer(simulation.getMathOverrides().getVCML()),
				new CommentStringTokenizer(simulation.getSolverTaskDescription().getVCML()));
		assertSame(SolverDescription.MovingBoundary, fromDatabase.getSolverTaskDescription().getSolverDescription());
		assertTrue(fromDatabase.getSolverTaskDescription().compareEqual(simulation.getSolverTaskDescription()));

		// a copy keeps it as well
		assertSame(SolverDescription.MovingBoundary, new Simulation(simulation).getSolverTaskDescription().getSolverDescription());
	}

	@Test
	public void aSavedSimulationWhoseSolverDoesNotFitItsMathIsResetAsBeforeNeverToFenicsx() throws Exception {
		// a moving-boundary simulation saved with a solver that cannot run it (its math regenerated with kinematics
		// after the solver was chosen): loading it from the database resets it to MovingBoundary, as it always has
		Simulation simulation = XmlHelper.XMLToSimTask(resourceText(MOVING)).getSimulation();
		String vcml = simulation.getSolverTaskDescription().getVCML();
		String stale = vcml.replace("\"" + SolverDescription.MovingBoundary.getDatabaseName() + "\"",
				"\"" + SolverDescription.SundialsPDE.getDatabaseName() + "\"");
		assertNotEquals(vcml, stale);
		Simulation fromDatabase = new Simulation(simulation.getSimulationVersion(), simulation.getMathDescription(),
				new CommentStringTokenizer(simulation.getMathOverrides().getVCML()), new CommentStringTokenizer(stale));
		assertSame(SolverDescription.MovingBoundary, fromDatabase.getSolverTaskDescription().getSolverDescription());
	}

	@Test
	public void savedMovingBoundarySimulationsInABioModelKeepTheirSolverThroughARoundTrip() throws Exception {
		BioModel bioModel = XmlHelper.XMLToBioModel(new XMLSource(resourceText("/org/vcell/sbml/vcml_testmodels/biomodel_165181964.vcml")));
		BioModel reread = XmlHelper.XMLToBioModel(new XMLSource(XmlHelper.bioModelToXML(bioModel)));
		assertTrue(reread.getSimulations().length > 0);
		for (Simulation simulation : reread.getSimulations()) {
			assertSame(SolverDescription.MovingBoundary, simulation.getSolverTaskDescription().getSolverDescription(), simulation.getName());
		}
	}

	// ---------------------------------------------------------------- every other math keeps its default

	private static void assertDefaultUnchanged(BioModel bioModel, Set<SolverDescription> seen) {
		for (SimulationContext application : bioModel.getSimulationContexts()) {
			MathDescription math = application.getMathDescription();
			if (math == null || math.isMovingMembrane()) continue;
			SolverDescription byMath = SolverDescription.getDefaultSolverDescription(math);
			SolverDescription forNewSimulation = new Simulation(math, application).getSolverTaskDescription().getSolverDescription();
			assertSame(byMath, forNewSimulation, bioModel.getName() + " / " + application.getName());
			assertNotSame(SolverDescription.FEniCSx, forNewSimulation);
			seen.add(forNewSimulation);
		}
	}

	@Test
	public void otherMathKeepsItsDefault() throws Exception {
		Set<SolverDescription> seen = EnumSet.noneOf(SolverDescription.class);
		for (String resource : List.of(
				"/org/vcell/sbml/Solver_Suite_6_2.vcml",                              // ODE, PDE, stochastic, Smoldyn, moving
				"/org/vcell/sbml/vcml_testmodels/biomodel_97786619.vcml",             // rule-based
				"/org/vcell/sbml/vcml_published/biomodel_274672138.vcml",             // SpringSaLaD (Langevin)
				"/sbmlspatial/hybrid_two_way_exchange.vcml")) {                        // spatial hybrid
			assertDefaultUnchanged(XmlHelper.XMLToBioModel(new XMLSource(resourceText(resource))), seen);
		}
		// the moving fixture without its velocity is plain PDE math; with a Dirichlet condition at its membrane, Chombo's
		String still = replaceOnce(resourceText(MOVING), "      <Velocity>\n        <X>sobj_cell1_ec0_velX</X>\n        <Y>sobj_cell1_ec0_velY</Y>\n      </Velocity>\n", "");
		for (boolean dirichlet : new boolean[] { false, true }) {
			MathDescription math = mathOf(still);
			assertFalse(math.isMovingMembrane());
			if (dirichlet) {
				((cbit.vcell.math.CompartmentSubDomain) math.getSubDomain("cell")).addBoundaryConditionSpec(new cbit.vcell.math.SubDomain.BoundaryConditionSpec(
						"cell_ec_membrane", cbit.vcell.math.BoundaryConditionType.DIRICHLET));
			}
			SolverDescription forNewSimulation = newSimulationSolver(math);
			assertSame(SolverDescription.getDefaultSolverDescription(math), forNewSimulation);
			assertSame(dirichlet ? SolverDescription.Chombo : SolverDescription.SundialsPDE, forNewSimulation);
			seen.add(forNewSimulation);
		}
		assertTrue(seen.containsAll(EnumSet.of(SolverDescription.CombinedSundials, SolverDescription.SundialsPDE,
				SolverDescription.StochGibson, SolverDescription.Smoldyn, SolverDescription.NFSim, SolverDescription.Langevin, SolverDescription.Chombo, SolverDescription.FiniteVolumeStandalone)),
				seen.toString());
	}
}
