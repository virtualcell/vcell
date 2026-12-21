package org.vcell.solver.fenics;

import cbit.vcell.messaging.server.SimulationTask;
import cbit.vcell.resource.PropertyLoader;
import cbit.vcell.solver.SolverDescription;
import cbit.vcell.solver.server.SimulationMessage;
import cbit.vcell.solver.server.Solver;
import cbit.vcell.solver.server.SolverFactory;
import cbit.vcell.solvers.ApplicationMessage;
import cbit.vcell.xml.XmlHelper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

@Tag("Fast")
@ResourceLock("vcellGlobalConfig") // sets vcell.fenics.enabled, which DefaultSolverForMovingBoundaryTest sets and clears
public class FenicsSolverTest {

	private static final String SIMTASK_RESOURCE = "SimID_274514696_0__0.simtask.xml";

	private final Map<String, String> savedProperties = new HashMap<>();

	@TempDir
	File userDir;

	private void setProperty(String key, String value) {
		saveProperty(key);
		System.setProperty(key, value);
	}

	// not putIfAbsent: a saved null (the property was unset) counts as absent there, and would be overwritten by
	// the next call's value, leaving that value set for the test classes after this one
	private void saveProperty(String key) {
		if (!savedProperties.containsKey(key)) savedProperties.put(key, System.getProperty(key));
	}

	@BeforeEach
	public void setup() {
		setProperty(PropertyLoader.jmsSimHostExternal, "broker.example.org");
		setProperty(PropertyLoader.jmsSimRestPortExternal, "30163");
	}

	@AfterEach
	public void teardown() {
		savedProperties.forEach((key, value) -> {
			if (value == null) System.clearProperty(key); else System.setProperty(key, value);
		});
		savedProperties.clear();
	}

	/** the finite-volume fixture, switched to FEniCSx */
	private static SimulationTask fenicsSimTask() throws Exception {
		return fenicsSimTask(SIMTASK_RESOURCE);
	}

	/** a simtask fixture (a finite-volume sim), switched to FEniCSx */
	static SimulationTask fenicsSimTask(String resource) throws Exception {
		try (InputStream in = FenicsSolverTest.class.getResourceAsStream(resource)) {
			assertNotNull(in, resource);
			SimulationTask simTask = XmlHelper.XMLToSimTask(new String(in.readAllBytes(), StandardCharsets.UTF_8));
			simTask.getSimulation().getSolverTaskDescription().setSolverDescription(SolverDescription.FEniCSx);
			return simTask;
		}
	}

	static FenicsSolver createSolver(File userDir, String resource, boolean messaging) throws Exception {
		return (FenicsSolver) SolverFactory.createSolver(userDir, fenicsSimTask(resource), messaging);
	}

	@Test
	public void testSolverDescription() {
		SolverDescription sd = SolverDescription.FEniCSx;
		assertSame(sd, SolverDescription.fromDatabaseName("FEniCSx"));
		assertTrue(sd.isFenicsSolver());
		assertTrue(sd.isSpatial());
		assertNull(sd.getSolverExecutable(), "runs in a container, no native executable");
		assertTrue(sd.supports(SolverDescription.SolverFeature.Feature_Moving), "2D and 3D moving boundaries");
		assertFalse(sd.supports(SolverDescription.SolverFeature.Feature_FastSystem));
		assertFalse(sd.supports(SolverDescription.SolverFeature.Feature_PeriodicBoundaryCondition));
	}

	@Test
	public void testOnByDefault() {
		// the gate is flipped on: with no property set, FEniCSx is offered and the field viewer enabled
		saveProperty(PropertyLoader.fenicsEnabled);
		saveProperty(PropertyLoader.fieldViewerEnabled);
		System.clearProperty(PropertyLoader.fenicsEnabled);
		System.clearProperty(PropertyLoader.fieldViewerEnabled);
		assertTrue(SolverDescription.isFenicsEnabled());
		assertTrue(SolverDescription.FEniCSx.isOffered());
		assertTrue(PropertyLoader.getBooleanProperty(PropertyLoader.fieldViewerEnabled, PropertyLoader.fieldViewerEnabled_default_value));
	}

	@Test
	public void testOfferedOnlyWhenEnabled() {
		setProperty(PropertyLoader.fenicsEnabled, "false");
		assertFalse(SolverDescription.FEniCSx.isOffered());
		assertTrue(SolverDescription.SundialsPDE.isOffered());
		setProperty(PropertyLoader.fenicsEnabled, "true");
		assertTrue(SolverDescription.FEniCSx.isOffered());
		assertFalse(SolverDescription.Comsol.isOffered(), "deprecated solvers stay hidden");
	}

	@Test
	public void testSimTaskXmlRoundTrip() throws Exception {
		SimulationTask simTask = fenicsSimTask();
		SimulationTask reread = XmlHelper.XMLToSimTask(XmlHelper.simTaskToXML(simTask));
		assertSame(SolverDescription.FEniCSx, reread.getSimulation().getSolverTaskDescription().getSolverDescription());
	}

	@Test
	public void testFactoryAndLocalCommand() throws Exception {
		Solver solver = SolverFactory.createSolver(userDir, fenicsSimTask(), false);
		assertInstanceOf(FenicsSolver.class, solver);
		FenicsSolver fenics = (FenicsSolver) solver;

		File simTaskFile = new File(userDir, "SimID_274514696_0__0.simtask.xml");
		assertTrue(simTaskFile.exists(), "SolverFactory writes the task file the solver reads");
		assertEquals(simTaskFile.getAbsoluteFile(), fenics.getSimTaskFile().getAbsoluteFile());
		assertEquals(new File(userDir, "SimID_274514696_0_.fenics").getAbsoluteFile(), fenics.getBundleDirectory().getAbsoluteFile());

		assertEquals(List.of("vcell-fenics", "--simtask", simTaskFile.getAbsolutePath(),
				"--out", userDir.getAbsolutePath(), "--vc-print-status"),
				Arrays.asList(fenics.getMathExecutableCommand()));

		fenics.setCommandPrefix(List.of("docker", "run", "--rm", "img"));
		assertEquals(List.of("docker", "run", "--rm", "img", "vcell-fenics"),
				Arrays.asList(fenics.getMathExecutableCommand()).subList(0, 5));
	}

	@Test
	public void testMessagingCommandAndConfig() throws Exception {
		FenicsSolver fenics = (FenicsSolver) SolverFactory.createSolver(userDir, fenicsSimTask(), true);
		String[] cmd = fenics.getMathExecutableCommand();
		assertEquals("--vc-send-status-config=" + fenics.getMessagingConfigFilename(), cmd[cmd.length - 1]);

		fenics.initialize();
		List<String> config = Files.readAllLines(new File(fenics.getMessagingConfigFilename()).toPath());
		assertTrue(fenics.getMessagingConfigFilename().endsWith("SimID_274514696_0_.fenicsMessagingConfig"));
		assertEquals(List.of(
				"broker_host=broker.example.org",
				"broker_port=30163",
				"broker_username=admin",
				"broker_password=admin",
				"vc_username=schaff",
				"simKey=274514696",
				"taskID=0",
				"jobIndex=0"), config);
	}

	@Test
	public void testInitializeWritesMissingSimTask() throws Exception {
		FenicsSolver fenics = (FenicsSolver) SolverFactory.createSolver(userDir, fenicsSimTask(), false);
		assertTrue(fenics.getSimTaskFile().delete());
		fenics.initialize();
		assertTrue(fenics.getSimTaskFile().exists());
		assertNotNull(fenics.getMathExecutable());
	}

	@Test
	public void testUnsupportedGeometryIsAnIssueBeforeTheRun() throws Exception {
		// an analytic 2D geometry is fine
		SimulationTask analytic = fenicsSimTask();
		assertEquals(List.of(), FenicsSolver.unsupportedReasons(analytic.getSimulation()));
		assertTrue(fenicsIssues(analytic).isEmpty());

		// a 3D image geometry (ec / cytosol / Nucleus) is realized too — body-fitted from its smoothed label
		// field (vcell-fenics ADR 012) — so it raises no issue (the ERROR-issue path that stops a quick run
		// is covered by the moving-boundary refusals below)
		SimulationTask image = fenicsSimTask("image3d_SimID_274630052_0__0.simtask.xml");
		assertEquals(List.of(), FenicsSolver.unsupportedReasons(image.getSimulation()));
		assertTrue(fenicsIssues(image).isEmpty());
	}

	@Test
	public void testACsgGeometryIsRefusedWithItsOwnRemedy() throws Exception {
		// a CSG subvolume is refused; the tip says to convert it, not that image geometries are refused
		SimulationTask simTask = fenicsSimTask();
		cbit.vcell.geometry.Geometry geometry = simTask.getSimulation().getMathDescription().getGeometry();
		int handle = java.util.Arrays.stream(geometry.getGeometrySpec().getSubVolumes()).mapToInt(cbit.vcell.geometry.SubVolume::getHandle).max().orElse(0) + 1;
		geometry.getGeometrySpec().addSubVolume(new cbit.vcell.geometry.CSGObject(null, "csg", handle), false);
		List<FenicsSolver.Refusal> refusals = FenicsSolver.refusals(simTask.getSimulation());
		assertEquals(1, refusals.size(), refusals.toString());
		assertTrue(refusals.get(0).reason().contains("'csg' of geometry"), refusals.get(0).reason());
		assertTrue(refusals.get(0).reason().endsWith("is CSG."), refusals.get(0).reason());
		assertEquals(FenicsSolver.REMEDY_CSG, refusals.get(0).remedy());
		List<org.vcell.util.Issue> issues = fenicsIssues(simTask);
		assertEquals(1, issues.size(), issues.toString());
		assertEquals(FenicsSolver.REMEDY_CSG, issues.get(0).getTooltip());
	}

	private static final String MOVING = "moving_SimID_274641196_0__0.simtask.xml";

	@Test
	public void testMovingBoundaryIsOffered() throws Exception {
		// VCell's moving-boundary fixture: a 2D disk swept by a front at (sin t, cos t), species inside it only
		SimulationTask moving = fenicsSimTask(MOVING);
		assertTrue(moving.getSimulation().getMathDescription().isMovingMembrane());
		assertEquals(List.of(), FenicsSolver.unsupportedReasons(moving.getSimulation()));

		// the native Moving Boundary solver's input writer accepts it too: no pre-run refusal
		moving.getSimulation().getSolverTaskDescription().setSolverDescription(SolverDescription.MovingBoundary);
		List<org.vcell.util.Issue> issues = new java.util.ArrayList<>();
		moving.getSimulation().gatherIssues(new org.vcell.util.IssueContext(), issues);
		assertTrue(issues.stream().noneMatch(i -> i.getCategory() == org.vcell.util.Issue.IssueCategory.MovingBoundary_Geometry_NotSupported),
				issues.toString());
	}

	private static String withExteriorSpecies(String equation) throws Exception {
		// the moving fixture with a species in the exterior compartment, which the front sweeps
		return resourceText(MOVING)
				.replace("<VolumeVariable Name=\"C_cyt\" Domain=\"cell\" />",
						"<VolumeVariable Name=\"C_cyt\" Domain=\"cell\" /><VolumeVariable Name=\"E_ec\" Domain=\"ec\" />")
				.replace("    </CompartmentSubDomain>\n    <MembraneSubDomain",
						"      " + equation + "\n    </CompartmentSubDomain>\n    <MembraneSubDomain")
				.replace("<JumpCondition Name=\"C_cyt\">", (equation.startsWith("<PdeEquation")
						? "<JumpCondition Name=\"E_ec\"><InFlux>0.0</InFlux><OutFlux>0.0</OutFlux></JumpCondition>" : "")
						+ "<JumpCondition Name=\"C_cyt\">");
	}

	private static SimulationTask fenicsSimTaskFromXml(String xml) throws Exception {
		SimulationTask simTask = XmlHelper.XMLToSimTask(xml);
		simTask.getSimulation().getSolverTaskDescription().setSolverDescription(SolverDescription.FEniCSx);
		return simTask;
	}

	@Test
	public void testMovingBoundarySpeciesOutsideTheFrontAreOffered() throws Exception {
		// vcell-fenics 0.2.0 moves the whole partition with the membrane (ADR 014): a diffusing exterior species runs
		SimulationTask simTask = fenicsSimTaskFromXml(withExteriorSpecies(
				"<PdeEquation Name=\"E_ec\" SolutionType=\"Unknown\"><Rate>0.0</Rate><Diffusion>1.0</Diffusion><Initial>1.0</Initial></PdeEquation>"));
		assertEquals(List.of(), FenicsSolver.unsupportedReasons(simTask.getSimulation()));
		assertTrue(fenicsIssues(simTask).isEmpty());
	}

	@Test
	public void testMovingBoundaryNonDiffusingSpeciesAreAnIssue() throws Exception {
		// pure advection by the front needs stabilization, which the moving path does not have (vcell-fenics' own refusal)
		SimulationTask simTask = fenicsSimTaskFromXml(withExteriorSpecies(
				"<OdeEquation Name=\"E_ec\" SolutionType=\"Unknown\"><Rate>0.0</Rate><Initial>1.0</Initial></OdeEquation>"));
		List<String> reasons = FenicsSolver.unsupportedReasons(simTask.getSimulation());
		assertEquals(1, reasons.size(), reasons.toString());
		assertTrue(reasons.get(0).contains("'ec' has non-diffusing E_ec"), reasons.get(0));
		List<org.vcell.util.Issue> issues = fenicsIssues(simTask);
		assertEquals(1, issues.size());
		assertEquals(FenicsSolver.REMEDY_DIFFUSE, issues.get(0).getTooltip(), "the tip is about diffusion, not the geometry");
	}

	/** BioModel 294599465 ("moving_bleb"): a 2D image geometry, species in the cell and on its moving membrane */
	private static cbit.vcell.solver.Simulation movingBleb() throws Exception {
		String vcml = resourceText("/cbit/vcell/math/moving_bleb_biomodel_294599465.vcml");
		cbit.vcell.biomodel.BioModel bioModel = XmlHelper.XMLToBioModel(new cbit.vcell.xml.XMLSource(vcml));
		cbit.vcell.mapping.SimulationContext application = bioModel.getSimulationContext("moving_bleb");
		cbit.vcell.math.MathDescription math = application.createNewMathMapping().getMathDescription();
		cbit.vcell.solver.Simulation simulation = new cbit.vcell.solver.Simulation(math, application);
		simulation.getSolverTaskDescription().setSolverDescription(SolverDescription.FEniCSx);
		return simulation;
	}

	@Test
	public void testA2DImageMovingBoundaryIsOffered() throws Exception {
		// vcell-fenics ADR 025: a 2D image runs wherever an analytic geometry of the same shape does, here with
		// species on the moving membrane; the membrane's shape is checked by the solver on its mesh
		cbit.vcell.solver.Simulation simulation = movingBleb();
		assertTrue(simulation.getMathDescription().isMovingMembrane());
		assertTrue(simulation.getMathDescription().getGeometry().getGeometrySpec().hasImage());
		assertEquals(2, simulation.getMathDescription().getGeometry().getDimension());
		assertEquals(List.of(), FenicsSolver.unsupportedReasons(simulation));
	}

	@Test
	public void testMovingMembraneSpeciesNeedTheirMathToStateDilution() throws Exception {
		// moving_bleb's species on the moving membrane dilute with it (vcell-fenics ADR 014); math that predates the
		// construct (the stored math, or a math model without it) is refused, not run undiluted
		cbit.vcell.solver.Simulation simulation = movingBleb();
		java.util.Collections.list(simulation.getMathDescription().getSubDomains()).stream()
				.filter(sd -> sd instanceof cbit.vcell.math.MembraneSubDomain m && m.isDilution())
				.forEach(sd -> ((cbit.vcell.math.MembraneSubDomain) sd).setDilution(false));
		List<String> reasons = FenicsSolver.unsupportedReasons(simulation);
		assertEquals(1, reasons.size(), reasons.toString());
		assertTrue(reasons.get(0).contains("does not state Dilution"), reasons.get(0));
		assertTrue(FenicsSolver.refusals(simulation).stream().anyMatch(r -> r.reason().contains("does not state Dilution")
				&& r.remedy().equals(FenicsSolver.REMEDY_DILUTION)));
	}

	private static final String MOVING_3D = "moving3d_furrow_SimID_516481304_0__0.simtask.xml";

	@Test
	public void testA3DMovingBoundaryIsOfferedToFenicsOnly() throws Exception {
		// the cleavage furrow in 3D: a sphere pinched by an axisymmetric ring, its front velocity with a Z component
		SimulationTask moving = fenicsSimTask(MOVING_3D);
		cbit.vcell.math.MathDescription math = moving.getSimulation().getMathDescription();
		assertTrue(math.isMovingMembrane());
		cbit.vcell.math.MembraneSubDomain front = (cbit.vcell.math.MembraneSubDomain) java.util.Collections.list(math.getSubDomains())
				.stream().filter(s -> s instanceof cbit.vcell.math.MembraneSubDomain).findFirst().orElseThrow();
		assertNotNull(front.getVelocityZ(), "the <Velocity><Z> is read");
		assertEquals(List.of(), FenicsSolver.unsupportedReasons(moving.getSimulation()));
		assertTrue(fenicsIssues(moving).isEmpty());

		// the Z component survives the SimulationTask XML round trip
		String xml = XmlHelper.simTaskToXML(moving);
		assertTrue(xml.contains("<Z>sobj_Cyt1_EC0_velZ</Z>"), "the writer emits <Velocity><Z>");
		cbit.vcell.math.MembraneSubDomain reread = (cbit.vcell.math.MembraneSubDomain) java.util.Collections
				.list(XmlHelper.XMLToSimTask(xml).getSimulation().getMathDescription().getSubDomains()).stream()
				.filter(s -> s instanceof cbit.vcell.math.MembraneSubDomain).findFirst().orElseThrow();
		assertEquals(front.getVelocityZ().infix(), reread.getVelocityZ().infix());

		// the native Moving Boundary solver writes a 2D (x/y) input only: 3D is refused for it
		moving.getSimulation().getSolverTaskDescription().setSolverDescription(SolverDescription.MovingBoundary);
		List<org.vcell.util.Issue> issues = new java.util.ArrayList<>();
		moving.getSimulation().gatherIssues(new org.vcell.util.IssueContext(), issues);
		assertTrue(issues.stream().anyMatch(i -> i.getCategory() == org.vcell.util.Issue.IssueCategory.MovingBoundary_Dimension_NotSupported
				&& i.getSeverity() == org.vcell.util.Issue.Severity.ERROR), issues.toString());
	}

	/**
	 * Makes {@code geometry} image-based: an image (half one subvolume's pixels, half the other's) with one pixel
	 * class per subvolume, named for it, in place of its analytic subvolumes. Only the subvolumes' kind matters to
	 * the refusals.
	 */
	public static void makeImageBased(cbit.vcell.geometry.Geometry geometry) throws Exception {
		cbit.vcell.geometry.GeometrySpec spec = geometry.getGeometrySpec();
		cbit.vcell.geometry.SubVolume[] analytic = spec.getSubVolumes();
		assertEquals(2, analytic.length);
		int nz = geometry.getDimension() == 3 ? 4 : 1;
		byte[] pixels = new byte[4 * 4 * nz];
		for (int i = pixels.length / 2; i < pixels.length; i++) pixels[i] = 1;
		cbit.image.VCImageUncompressed image = new cbit.image.VCImageUncompressed(null, pixels, geometry.getExtent(), 4, 4, nz);
		image.setPixelClasses(new cbit.image.VCPixelClass[] {
				new cbit.image.VCPixelClass(null, analytic[0].getName(), 0),
				new cbit.image.VCPixelClass(null, analytic[1].getName(), 1) });
		spec.setSubVolumes(new cbit.vcell.geometry.SubVolume[0]);
		spec.setImage(image);
		assertTrue(java.util.Arrays.stream(spec.getSubVolumes()).allMatch(sv -> sv instanceof cbit.vcell.geometry.ImageSubVolume));
		assertEquals(java.util.Arrays.stream(analytic).map(cbit.vcell.geometry.SubVolume::getName).sorted().toList(),
				java.util.Arrays.stream(spec.getSubVolumes()).map(cbit.vcell.geometry.SubVolume::getName).sorted().toList());
	}

	/** the 3D furrow (species Dex inside the moving compartment 'Cyt'), its XML edited by {@code edit}, on an image */
	private static SimulationTask furrowOnA3DImage(java.util.function.UnaryOperator<String> edit) throws Exception {
		SimulationTask simTask = fenicsSimTaskFromXml(edit.apply(resourceText(MOVING_3D)));
		cbit.vcell.geometry.Geometry geometry = simTask.getSimulation().getMathDescription().getGeometry();
		makeImageBased(geometry);
		assertEquals(3, geometry.getDimension());
		assertTrue(simTask.getSimulation().getMathDescription().isMovingMembrane());
		return simTask;
	}

	@Test
	public void testA3DImageMovingBoundaryWithSpeciesInsideIsOffered() throws Exception {
		// vcell-fenics ADR 025 decision 3 (b): a 3D image runs on the single-domain path, species inside the front only
		SimulationTask simTask = furrowOnA3DImage(xml -> xml);
		assertEquals(List.of(), FenicsSolver.unsupportedReasons(simTask.getSimulation()));
		assertTrue(fenicsIssues(simTask).isEmpty());
	}

	/** the 3D furrow with a diffusing species in the exterior 'EC', which the front sweeps */
	private static final java.util.function.UnaryOperator<String> EXTERIOR_SPECIES_3D = xml -> xml
			.replace("<VolumeVariable Name=\"Dex\" Domain=\"Cyt\" />",
					"<VolumeVariable Name=\"Dex\" Domain=\"Cyt\" /><VolumeVariable Name=\"E_ec\" Domain=\"EC\" />")
			.replace("      <BoundaryType Boundary=\"Zp\" Type=\"Flux\" />\n    </CompartmentSubDomain>\n    <MembraneSubDomain",
					"      <BoundaryType Boundary=\"Zp\" Type=\"Flux\" />\n"
							+ "      <PdeEquation Name=\"E_ec\" SolutionType=\"Unknown\"><Rate>0.0</Rate><Diffusion>1.0</Diffusion><Initial>1.0</Initial></PdeEquation>\n"
							+ "    </CompartmentSubDomain>\n    <MembraneSubDomain")
			.replace("<JumpCondition Name=\"Dex\">",
					"<JumpCondition Name=\"E_ec\"><InFlux>0.0</InFlux><OutFlux>0.0</OutFlux></JumpCondition><JumpCondition Name=\"Dex\">");

	@Test
	public void testA3DImageMovingBoundaryWithSpeciesOutsideIsOffered() throws Exception {
		// the analytic furrow with a species outside it runs on the moving partition (vcell-fenics ADR 014)
		SimulationTask analytic = fenicsSimTaskFromXml(EXTERIOR_SPECIES_3D.apply(resourceText(MOVING_3D)));
		assertNotNull(analytic.getSimulation().getMathDescription().getSubDomain("EC").getEquation(
				analytic.getSimulation().getMathDescription().getVariable("E_ec")), "the edit adds E_ec's equation");
		assertEquals(List.of(), FenicsSolver.unsupportedReasons(analytic.getSimulation()));

		// on a 3D image too, from vcell-fenics 0.4.1: the 3D partition renews its moving membrane (ADR 028 increment 2)
		SimulationTask simTask = furrowOnA3DImage(EXTERIOR_SPECIES_3D);
		assertEquals(List.of(), FenicsSolver.unsupportedReasons(simTask.getSimulation()));
		assertTrue(fenicsIssues(simTask).isEmpty());
	}

	/** the 3D furrow with a diffusing species, S_pm, on its moving membrane, its math stating Dilution */
	private static final java.util.function.UnaryOperator<String> MEMBRANE_SPECIES_3D = xml -> xml
			.replace("<VolumeVariable Name=\"Dex\" Domain=\"Cyt\" />",
					"<VolumeVariable Name=\"Dex\" Domain=\"Cyt\" /><MembraneVariable Name=\"S_pm\" Domain=\"Cyt_EC_membrane\" />")
			.replace("OutsideCompartment=\"EC\">",
					"OutsideCompartment=\"EC\" Dilution=\"true\">\n"
							+ "      <PdeEquation Name=\"S_pm\" SolutionType=\"Unknown\"><Rate>0.0</Rate><Diffusion>1.0</Diffusion><Initial>1.0</Initial></PdeEquation>");

	/** {@link #MEMBRANE_SPECIES_3D} with Dex removed: the moving membrane carries the model's only species */
	private static final java.util.function.UnaryOperator<String> LONE_MEMBRANE_SPECIES_3D = xml -> MEMBRANE_SPECIES_3D.apply(xml)
			.replaceAll("      <PdeEquation Name=\"Dex\" SolutionType=\"Unknown\">(?s:.*?)</PdeEquation>\n", "")
			.replaceAll("      <JumpCondition Name=\"Dex\">(?s:.*?)</JumpCondition>\n?", "")
			.replace("<VolumeVariable Name=\"Dex\" Domain=\"Cyt\" />", "");

	private static void assertTheMembraneCarriesS_pm(SimulationTask simTask) {
		cbit.vcell.math.MathDescription math = simTask.getSimulation().getMathDescription();
		assertNotNull(math.getSubDomain("Cyt_EC_membrane").getEquation(math.getVariable("S_pm")), "the edit adds S_pm's equation");
	}

	@Test
	public void testA3DImageMovingBoundaryWithSpeciesOnTheMembraneIsOffered() throws Exception {
		// S_pm beside Dex: equations on two subdomains, the moving partition, which renews the image membrane (0.4.1)
		SimulationTask simTask = furrowOnA3DImage(MEMBRANE_SPECIES_3D);
		assertTheMembraneCarriesS_pm(simTask);
		assertEquals(List.of(), FenicsSolver.unsupportedReasons(simTask.getSimulation()));
	}

	@Test
	public void testA3DImageWithSpeciesOnTheMembraneAloneIsRefused() throws Exception {
		// the control: on the analytic furrow the membrane alone is offered, as it always was
		SimulationTask analytic = fenicsSimTaskFromXml(LONE_MEMBRANE_SPECIES_3D.apply(resourceText(MOVING_3D)));
		assertTheMembraneCarriesS_pm(analytic);
		assertNull(analytic.getSimulation().getMathDescription().getVariable("Dex"), "the edit removes Dex");
		assertEquals(List.of(), FenicsSolver.unsupportedReasons(analytic.getSimulation()));

		// on a 3D image the single-domain path cannot rebuild the membrane's surface mesh
		SimulationTask simTask = furrowOnA3DImage(LONE_MEMBRANE_SPECIES_3D);
		List<FenicsSolver.Refusal> refusals = FenicsSolver.refusals(simTask.getSimulation());
		assertEquals(1, refusals.size(), refusals.toString());
		assertEquals("On a 3D image geometry the FEniCSx solver cannot move the membrane 'Cyt_EC_membrane' when its species "
				+ "(S_pm) are the model's only ones: it would have to rebuild the membrane's surface mesh with no volume mesh "
				+ "beside it, which it cannot do yet.", refusals.get(0).reason());
		assertEquals(FenicsSolver.REMEDY_LONE_3D_IMAGE_MEMBRANE, refusals.get(0).remedy());
		List<org.vcell.util.Issue> issues = fenicsIssues(simTask);
		assertEquals(1, issues.size(), issues.toString());
		assertEquals(org.vcell.util.Issue.Severity.ERROR, issues.get(0).getSeverity());
	}

	/**
	 * The 2D moving fixture with its three species in 'cell' removed and one diffusing species, S_pm, on the moving
	 * membrane, its math stating Dilution: the membrane carries the model's only species. With {@code onItsNormal} the
	 * front moves along its own normal, {@code 0.5 * normalX(), 0.5 * normalY()}; otherwise at (sin t, cos t).
	 */
	public static String loneMovingMembrane(String movingFixtureXml, boolean onItsNormal) {
		String xml = movingFixtureXml
				.replaceAll("      <PdeEquation Name=\"\\w+\" SolutionType=\"Unknown\">(?s:.*?)</PdeEquation>\n", "")
				.replaceAll("      <JumpCondition Name=\"\\w+\">(?s:.*?)</JumpCondition>\n", "")
				.replaceAll("    <VolumeVariable Name=\"\\w+\" Domain=\"cell\" />\n", "")
				.replace("    <Function Name=\"C_cyt_init_uM\"",
						"    <MembraneVariable Name=\"S_pm\" Domain=\"cell_ec_membrane\" />\n    <Function Name=\"C_cyt_init_uM\"")
				.replace("OutsideCompartment=\"ec\">", "OutsideCompartment=\"ec\" Dilution=\"true\">\n"
						+ "      <PdeEquation Name=\"S_pm\" SolutionType=\"Unknown\"><Rate>0.0</Rate><Diffusion>1.0</Diffusion><Initial>1.0</Initial></PdeEquation>");
		assertFalse(xml.contains("<VolumeVariable"), "every species in 'cell' is removed");
		return onItsNormal ? onItsNormal(xml) : xml;
	}

	/** the 2D moving fixture's front velocity, (sin t, cos t), replaced by {@code 0.5 * normal} */
	private static String onItsNormal(String xml) {
		String edited = xml
				.replace("<Function Name=\"sproc_0.velocityX\" Domain=\"cell_ec_membrane\">sin(t)</Function>",
						"<Function Name=\"sproc_0.velocityX\" Domain=\"cell_ec_membrane\">(0.5 * normalX())</Function>")
				.replace("<Function Name=\"sproc_0.velocityY\" Domain=\"cell_ec_membrane\">cos(t)</Function>",
						"<Function Name=\"sproc_0.velocityY\" Domain=\"cell_ec_membrane\">(0.5 * normalY())</Function>");
		assertEquals(2, edited.split("normal[XY]\\(\\)", -1).length - 1, "both velocity components edited");
		return edited;
	}

	@Test
	public void testALoneMembraneMovingAlongItsNormalIsRefused() throws Exception {
		// vcell-fenics refuses it at the start of the run, in 2D and 3D: 0.4.0 by name (runner.
		// _refuse_a_normal_law_on_a_lone_moving_membrane), 0.3.0 with a CompileError about geom.normal; measured on both
		SimulationTask simTask = fenicsSimTaskFromXml(loneMovingMembrane(resourceText(MOVING), true));
		List<FenicsSolver.Refusal> refusals = FenicsSolver.refusals(simTask.getSimulation());
		assertEquals(1, refusals.size(), refusals.toString());
		assertEquals("The FEniCSx solver cannot move the membrane 'cell_ec_membrane' along its own normal when its species "
				+ "(S_pm) are the model's only ones: with no species in a compartment next to it, the solver has no volume mesh "
				+ "beside the membrane to take the normal from.", refusals.get(0).reason());
		assertEquals(FenicsSolver.REMEDY_LONE_NORMAL_LAW, refusals.get(0).remedy());
		List<org.vcell.util.Issue> issues = fenicsIssues(simTask);
		assertEquals(1, issues.size(), issues.toString());
		assertEquals(org.vcell.util.Issue.Severity.ERROR, issues.get(0).getSeverity());
		assertEquals(FenicsSolver.REMEDY_LONE_NORMAL_LAW, issues.get(0).getTooltip());
	}

	@Test
	public void testALoneMembraneMovingByPositionOrBesideASpeciesIsOffered() throws Exception {
		// the same membrane moving at (sin t, cos t) runs on the single-domain moving path (vcell-fenics ADR 013)
		SimulationTask byPosition = fenicsSimTaskFromXml(loneMovingMembrane(resourceText(MOVING), false));
		assertEquals(List.of(), FenicsSolver.unsupportedReasons(byPosition.getSimulation()));
		// moving along its normal beside a species inside the cell: the moving partition reads the normal
		SimulationTask besideASpecies = fenicsSimTaskFromXml(onItsNormal(resourceText(MOVING)));
		assertEquals(List.of(), FenicsSolver.unsupportedReasons(besideASpecies.getSimulation()));
	}

	/** the 3D furrow with species S_pm on its moving membrane (Dilution) and its front moving along its normal */
	private static String furrowWithMembraneSpeciesOnItsNormal(String xml) {
		String edited = xml
				.replace("<VolumeVariable Name=\"Dex\" Domain=\"Cyt\" />",
						"<VolumeVariable Name=\"Dex\" Domain=\"Cyt\" /><MembraneVariable Name=\"S_pm\" Domain=\"Cyt_EC_membrane\" />")
				.replace("OutsideCompartment=\"EC\">", "OutsideCompartment=\"EC\" Dilution=\"true\">\n"
						+ "      <PdeEquation Name=\"S_pm\" SolutionType=\"Unknown\"><Rate>0.0</Rate><Diffusion>1.0</Diffusion><Initial>1.0</Initial></PdeEquation>")
				.replace("<Function Name=\"sobj_Cyt1_EC0_velX\" Domain=\"Cyt_EC_membrane\">sproc_0.velocityX</Function>",
						"<Function Name=\"sobj_Cyt1_EC0_velX\" Domain=\"Cyt_EC_membrane\">(0.2 * normalX())</Function>")
				.replace("<Function Name=\"sobj_Cyt1_EC0_velY\" Domain=\"Cyt_EC_membrane\">sproc_0.velocityY</Function>",
						"<Function Name=\"sobj_Cyt1_EC0_velY\" Domain=\"Cyt_EC_membrane\">(0.2 * normalY())</Function>")
				.replace("<Function Name=\"sobj_Cyt1_EC0_velZ\" Domain=\"Cyt_EC_membrane\">sproc_0.velocityZ</Function>",
						"<Function Name=\"sobj_Cyt1_EC0_velZ\" Domain=\"Cyt_EC_membrane\">(0.2 * normalZ())</Function>");
		assertEquals(3, edited.split("normal[XYZ]\\(\\)", -1).length - 1, "the three velocity components edited");
		return edited;
	}

	@Test
	public void testA3DNormalLawWithMembraneSpeciesIsOffered() throws Exception {
		// vcell-fenics 0.4.0 carries membrane species on a 3D front that reads the normal with a fitted normal (ADR 029);
		// 0.3.0 ran it too, with a local dilution error (measured: 0.4 % spread of a uniform species, 0.002 % on 0.4.0).
		// Its Z component reads normalZ() (vcell#2598), which vcell-fenics turns into geom.normal[2].
		String xml = furrowWithMembraneSpeciesOnItsNormal(resourceText(MOVING_3D));
		SimulationTask simTask = fenicsSimTaskFromXml(xml);
		assertEquals(List.of(), FenicsSolver.unsupportedReasons(simTask.getSimulation()));
		assertTrue(fenicsIssues(simTask).isEmpty());

		// the same front with its species inside removed: the membrane alone cannot read the normal, in 3D too
		String lone = xml
				.replace("<VolumeVariable Name=\"Dex\" Domain=\"Cyt\" />", "")
				.replaceAll("      <PdeEquation Name=\"Dex\" SolutionType=\"Unknown\">(?s:.*?)</PdeEquation>\n", "")
				.replaceAll("      <JumpCondition Name=\"Dex\">(?s:.*?)</JumpCondition>\n", "");
		List<FenicsSolver.Refusal> refusals = FenicsSolver.refusals(fenicsSimTaskFromXml(lone).getSimulation());
		assertEquals(1, refusals.size(), refusals.toString());
		assertEquals(FenicsSolver.REMEDY_LONE_NORMAL_LAW, refusals.get(0).remedy());
	}

	@Test
	public void testA3DFrontOnItsNormalIncludingZIsOffered() throws Exception {
		// velocity 0.5 * (normalX(), normalY(), normalZ()) beside a diffusing species inside: the sphere grows along its
		// normal (vcell#2598); offered, and the solver is created and writes the task as it is
		SimulationTask simTask = fenicsSimTaskFromXml(cbit.vcell.math.MembraneNormalZTest.sphereOnItsNormal(0.5));
		assertEquals(List.of(), FenicsSolver.unsupportedReasons(simTask.getSimulation()));
		assertTrue(fenicsIssues(simTask).isEmpty());
		FenicsSolver fenics = (FenicsSolver) SolverFactory.createSolver(userDir, simTask, false);
		assertNotNull(fenics);
		String written = XmlHelper.simTaskToXML(simTask);
		assertTrue(written.contains("(0.5 * normalZ())"), "normalZ() is passed to vcell-fenics as written");
	}

	@Test
	public void testNormalZIn2DIsRefused() throws Exception {
		// a 2D membrane's normal has no Z component: vcell-fenics reads normalZ() as geom.normal[2], which a 2D mesh lacks
		String xml = onItsNormal(resourceText(MOVING))
				.replace("(0.5 * normalY())", "(0.5 * normalY() + 0.1 * normalZ())");
		SimulationTask simTask = fenicsSimTaskFromXml(xml);
		List<FenicsSolver.Refusal> refusals = FenicsSolver.refusals(simTask.getSimulation());
		assertEquals(1, refusals.size(), refusals.toString());
		assertEquals("The solver 'FEniCSx Finite Element' cannot evaluate the membrane normal that this model's math uses "
				+ "(normalZ() in a membrane's velocity): it reads the normal only in the moving membrane's velocity, and "
				+ "normalZ() only in 3D.", refusals.get(0).reason());
		assertTrue(refusals.get(0).remedy().contains("normalZ() only in a 3D geometry"), refusals.get(0).remedy());
		assertEquals(1, fenicsIssues(simTask).size());
		assertThrows(cbit.vcell.solver.SolverException.class, () -> SolverFactory.createSolver(userDir, simTask, false));
	}

	@Test
	public void testTheNormalOutsideTheVelocityIsRefused() throws Exception {
		// vcell-fenics reads the normal in the front's velocity only; elsewhere it would reach its compiler unresolved
		String xml = onItsNormal(resourceText(MOVING));
		int rate = xml.indexOf("<Rate>");
		assertTrue(rate > 0);
		xml = xml.substring(0, rate) + "<Rate>(0.1 * normalX() + " + xml.substring(rate + "<Rate>".length()).replaceFirst("</Rate>", ")</Rate>");
		List<FenicsSolver.Refusal> refusals = FenicsSolver.refusals(fenicsSimTaskFromXml(xml).getSimulation());
		assertEquals(1, refusals.size(), refusals.toString());
		assertTrue(refusals.get(0).reason().contains("(normalX() in its equations)"), refusals.get(0).reason());
	}

	@Test
	public void testMicroscopeConvolutionsAndProjectionsAreRefused() throws Exception {
		// the finite-volume solvers compute post-processing as they run; FEniCSx does not, so it refuses it (vcell#2650)
		SimulationTask simTask = fenicsSimTask();
		assertEquals(List.of(), FenicsSolver.refusals(simTask.getSimulation()), "the fixture alone is offered");
		cbit.vcell.math.PostProcessingBlock block = simTask.getSimulation().getMathDescription().getPostProcessingBlock();
		block.addDataGenerator(new cbit.vcell.math.ConvolutionDataGenerator("blurred",
				new cbit.vcell.math.ConvolutionDataGenerator.GaussianConvolutionDataGeneratorKernel(
						new cbit.vcell.parser.Expression(0.3), new cbit.vcell.parser.Expression(0.5)),
				new cbit.vcell.parser.Expression("C_cyt"), new cbit.vcell.parser.Expression(0.0)));
		block.addDataGenerator(new cbit.vcell.math.ProjectionDataGenerator("projected", null,
				cbit.vcell.math.ProjectionDataGenerator.Axis.z, cbit.vcell.math.ProjectionDataGenerator.Operation.sum,
				new cbit.vcell.parser.Expression("C_cyt")));

		List<FenicsSolver.Refusal> refusals = FenicsSolver.refusals(simTask.getSimulation());
		assertEquals(1, refusals.size(), refusals.toString());
		assertEquals("The FEniCSx solver does not compute post-processing yet: 'blurred' (a convolution), 'projected' "
				+ "(a projection) are computed only by the finite-volume solvers.", refusals.get(0).reason());
		assertEquals(FenicsSolver.REMEDY_POST_PROCESSING, refusals.get(0).remedy());
		assertEquals(1, fenicsIssues(simTask).size(), "an ERROR issue before the run");
		cbit.vcell.solver.SolverException refused = assertThrows(cbit.vcell.solver.SolverException.class,
				() -> SolverFactory.createSolver(userDir, simTask, false), "refused on every run path");
		assertTrue(refused.getMessage().contains("'blurred' (a convolution)"), refused.getMessage());
	}

	@Test
	public void testAMeasuredPointSpreadFunctionIsRefused() throws Exception {
		// a measured PSF is a vcConv() function in the math, not a data generator
		SimulationTask simTask = fenicsSimTask();
		simTask.getSimulation().getMathDescription().addVariable(new cbit.vcell.math.Function("measured",
				cbit.vcell.parser.Expression.function(cbit.vcell.math.ConvFunctionDefinition.FUNCTION_name,
						new cbit.vcell.parser.Expression("C_cyt"), new cbit.vcell.parser.Expression("C_cyt")), null));
		List<FenicsSolver.Refusal> refusals = FenicsSolver.refusals(simTask.getSimulation());
		assertEquals(1, refusals.size(), refusals.toString());
		assertEquals("The FEniCSx solver does not compute post-processing yet: 'measured' (a convolution with a measured "
				+ "point spread function) is computed only by the finite-volume solvers.", refusals.get(0).reason());
		assertThrows(cbit.vcell.solver.SolverException.class, () -> SolverFactory.createSolver(userDir, simTask, false));
	}

	private static String resourceText(String resource) throws Exception {
		try (InputStream in = FenicsSolverTest.class.getResourceAsStream(resource)) {
			assertNotNull(in, resource);
			return new String(in.readAllBytes(), StandardCharsets.UTF_8).replace("\r\n", "\n");
		}
	}

	private static List<org.vcell.util.Issue> fenicsIssues(SimulationTask simTask) {
		List<org.vcell.util.Issue> issues = new java.util.ArrayList<>();
		simTask.getSimulation().gatherIssues(new org.vcell.util.IssueContext(), issues);
		issues.removeIf(i -> i.getCategory() != org.vcell.util.Issue.IssueCategory.FEniCSx_Geometry_NotSupported);
		return issues;
	}

	@Test
	public void testFailureShowsTheSolversErrorLine() {
		String stderr = "[vcell-fenics] loaded simtask model: {...}\n"
				+ "[vcell-fenics] realizing interface-coupled geometry 'g' at h = 1.04\n"
				+ "error: RealizationError: 3D geometry 'g' subvolume 'ec' must be 'analytic' with an expression to be realized (got type 'image')\n\n\n"
				+ "(/usr/local/bin/docker run --rm ... vcell-fenics --simtask ...)";
		assertEquals("FEniCSx solver error: RealizationError: 3D geometry 'g' subvolume 'ec' must be 'analytic' with an expression to be realized (got type 'image')",
				FenicsSolver.errorLineOf("Could not execute code: " + stderr));
		assertEquals("something else", FenicsSolver.errorLineOf("something else"), "no error line: unchanged");
	}

	@Test
	public void testStatusMarkers() throws Exception {
		FenicsSolver fenics = (FenicsSolver) SolverFactory.createSolver(userDir, fenicsSimTask(), false);
		ApplicationMessage progress = fenics.getApplicationMessage("progress:42.5%");
		assertEquals(ApplicationMessage.PROGRESS_MESSAGE, progress.getMessageType());
		assertEquals(0.425, progress.getProgress(), 1e-12);

		ApplicationMessage data = fenics.getApplicationMessage("data:1.25");
		assertEquals(ApplicationMessage.DATA_MESSAGE, data.getMessageType());
		assertEquals(1.25, data.getTimepoint(), 0.0);
		assertEquals(1.25, fenics.getCurrentTime(), 0.0);

		assertThrows(RuntimeException.class, () -> fenics.getApplicationMessage("hello"));
	}

	@Test
	public void testPhaseMarkers() throws Exception {
		FenicsSolver fenics = (FenicsSolver) SolverFactory.createSolver(userDir, fenicsSimTask(), false);
		ApplicationMessage meshing = fenics.getApplicationMessage("progress:meshing:0.0%");
		assertEquals(ApplicationMessage.PROGRESS_MESSAGE, meshing.getMessageType());
		assertEquals(0.0, meshing.getProgress(), 0.0);
		assertEquals("meshing", fenics.getProgressMessage(meshing).progressPhase());

		ApplicationMessage solving = fenics.getApplicationMessage("progress:solving:37.4%");
		assertEquals(0.374, solving.getProgress(), 1e-12);
		SimulationMessage solvingMessage = fenics.getProgressMessage(solving);
		assertEquals(SimulationMessage.DetailedState.SOLVEREVENT_PROGRESS, solvingMessage.getDetailedState());
		assertEquals("solving 37%", SimulationMessage.describeSolverProgress(solvingMessage, solving.getProgress(), "Running..."));

		ApplicationMessage writing = fenics.getApplicationMessage("progress:writing results:100.0%");
		assertEquals(1.0, writing.getProgress(), 0.0);
		assertEquals("writing results", fenics.getProgressMessage(writing).progressPhase());

		// an older solver image: just the number
		ApplicationMessage bare = fenics.getApplicationMessage("progress:42.5%");
		assertNull(fenics.getProgressMessage(bare).progressPhase());
		assertEquals("Running...", SimulationMessage.describeSolverProgress(fenics.getProgressMessage(bare), 0.425, "Running..."));
		assertNull(FenicsSolver.progressPhase("progress:42.5%"));
		assertNull(FenicsSolver.progressPhase("data:1.0"));
	}

	/**
	 * The stdout of a real local run (vcell-fenics {@code --simtask SimID_1585623750_0__0.simtask.xml
	 * --vc-print-status}), replayed through the solver: what the quick-run dialog says at each event.
	 */
	@Test
	public void testCapturedRunShowsItsPhases() throws Exception {
		String stdout = "[[[progress:0.0%]]]\n"
				+ "[[[progress:loading model:0.0%]]]\n"
				+ "[[[progress:meshing:0.0%]]]\n"
				+ "[[[progress:compiling:0.0%]]]\n"
				+ "[[[data:0]]]\n"
				+ "[[[progress:solving:0.0%]]]\n"
				+ "[[[data:0.0050000000000000001]]]\n"
				+ "[[[data:0.01]]]\n"
				+ "[[[progress:writing results:100.0%]]]\n"
				+ "[[[progress:100.0%]]]\n";
		FenicsSolver fenics = (FenicsSolver) SolverFactory.createSolver(userDir, fenicsSimTask(), false);
		fenics.initialize();
		List<String> shown = new java.util.ArrayList<>();
		fenics.addSolverListener(new cbit.vcell.solver.server.SolverListener() {
			String running = "Running..."; // as ClientSimManager's quick-run listener
			public void solverProgress(cbit.vcell.solver.server.SolverEvent event) {
				running = SimulationMessage.describeSolverProgress(event.getSimulationMessage(), event.getProgress(), running);
				shown.add(running);
			}
			public void solverPrinted(cbit.vcell.solver.server.SolverEvent event) {
				shown.add(running + " (data t=" + event.getTimePoint() + ")");
			}
			public void solverStarting(cbit.vcell.solver.server.SolverEvent event) {}
			public void solverStopped(cbit.vcell.solver.server.SolverEvent event) {}
			public void solverFinished(cbit.vcell.solver.server.SolverEvent event) {}
			public void solverAborted(cbit.vcell.solver.server.SolverEvent event) {}
		});
		// MathExecutable.checkForNewApplicationMessages hands each [[[...]]] to the solver like this
		for (String marker : stdout.split("\n")) {
			fenics.getMathExecutable().setApplicationMessage(marker.substring(3, marker.length() - 3));
		}
		assertEquals(List.of(
				"Running...",
				"loading model",
				"meshing",
				"compiling",
				"compiling (data t=0.0)",
				"solving",
				"solving (data t=0.005)",
				"solving (data t=0.01)",
				"writing results",
				"writing results"), shown); // the final bare 100% keeps the last phase until "completed"
	}
}
