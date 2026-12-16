package org.vcell.solver.fenics;

import cbit.vcell.solver.server.SolverEvent;
import cbit.vcell.solver.server.SolverListener;
import cbit.vcell.solver.server.SolverStatus;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import cbit.vcell.biomodel.BioModel;
import cbit.vcell.mapping.MathMappingCallbackTaskAdapter;
import cbit.vcell.mapping.SimulationContext;
import cbit.vcell.messaging.server.SimulationTask;
import cbit.vcell.solver.Simulation;
import cbit.vcell.solver.SimulationJob;
import cbit.vcell.solver.SimulationOwner;
import cbit.vcell.solver.SolverDescription;
import cbit.vcell.solver.TempSimulation;
import cbit.vcell.solver.server.SolverFactory;
import cbit.vcell.xml.XMLSource;
import cbit.vcell.xml.XmlHelper;
import org.vcell.util.ISize;

import java.io.File;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Runs a real FEniCSx quick run: {@link FenicsSolver} in the local Docker image, as
 * {@code ClientSimManager.createQuickRunSolver} configures it. Needs a running Docker daemon with the
 * solver image already pulled ({@code docker pull} {@link FenicsDocker#image()}); skipped otherwise.
 * Not in the Fast group - run with {@code mvn test -pl vcell-core -Dgroups=FEniCSx_IT}.
 */
@Tag("FEniCSx_IT")
public class FenicsDockerRunTest {

	@TempDir
	File userDir;

	/** the local Docker and the pulled solver image's platform, or the test is skipped */
	private record LocalImage(FenicsDocker docker, String image, String platform) {
	}

	private static LocalImage localImage() {
		FenicsDocker docker;
		try {
			docker = FenicsDocker.find();
		} catch (Exception e) {
			assumeTrue(false, "docker not installed: " + e.getMessage());
			return null;
		}
		assumeTrue(docker.isDaemonRunning(), "docker daemon not running");
		String image = FenicsDocker.image();
		Optional<String> platform = docker.localImagePlatform(image);
		assumeTrue(platform.isPresent(), image + " not pulled");
		return new LocalImage(docker, image, platform.get());
	}

	/** runs {@code fenics} in the local image to its end and checks it finished with progress and data markers */
	private static void runToTheEnd(FenicsSolver fenics, LocalImage local) throws Exception {
		fenics.configureDocker(local.docker(), local.image(), local.platform());
		List<Double> progress = new ArrayList<>();
		List<Double> dataTimes = new ArrayList<>();
		CountDownLatch done = new CountDownLatch(1);
		fenics.addSolverListener(new SolverListener() {
			public void solverStarting(SolverEvent event) { }
			public void solverProgress(SolverEvent event) { progress.add(event.getProgress()); }
			public void solverPrinted(SolverEvent event) { dataTimes.add(event.getTimePoint()); }
			public void solverFinished(SolverEvent event) { done.countDown(); }
			public void solverAborted(SolverEvent event) { done.countDown(); }
			public void solverStopped(SolverEvent event) { done.countDown(); }
		});
		fenics.startSolver();
		assertTrue(done.await(10, TimeUnit.MINUTES), "solver did not finish");

		SolverStatus status = fenics.getSolverStatus();
		assertEquals(SolverStatus.SOLVER_FINISHED, status.getStatus(),
				status.getSimulationMessage().getDisplayMessage() + "\n" + fenics.getMathExecutable().getStderrString());
		assertFalse(progress.isEmpty(), "no progress markers");
		assertEquals(1.0, progress.get(progress.size() - 1), 1e-9);
		assertFalse(dataTimes.isEmpty(), "no data markers");
	}

	@Test
	public void testQuickRunInDocker() throws Exception {
		LocalImage local = localImage();
		// a small 3D reaction-diffusion model the solver handles (a vcell-fenics fixture)
		FenicsSolver fenics = FenicsSolverTest.createSolver(userDir, "SimID_1585623750_0__0.simtask.xml", false);
		runToTheEnd(fenics, local);

		File bundle = fenics.getBundleDirectory();
		assertTrue(new File(bundle, ".zattrs").isFile(), "no results bundle at " + bundle);
		assertTrue(new File(bundle, "mesh").isDirectory());
	}

	/**
	 * A moving boundary on a 2D image geometry (vcell-fenics 0.3.0 on, ADR 025), as a quick run of a new simulation:
	 * BioModel 294599465 ("moving_bleb"), a segmented cell whose membrane bulges and retracts, with a species
	 * outside the cell ('A' in 'EC') and two on its moving membrane ('X', 'B' on 'PM'), so the whole partition
	 * moves. Its results bundle must open and read: a moving mesh, every output time, finite values.
	 */
	@Test
	public void testImageMovingBoundaryQuickRunInDocker() throws Exception {
		LocalImage local = localImage();
		String resource = "/cbit/vcell/math/moving_bleb_biomodel_294599465.vcml";
		String vcml;
		try (InputStream in = FenicsDockerRunTest.class.getResourceAsStream(resource)) {
			assertNotNull(in, resource);
			vcml = new String(in.readAllBytes(), StandardCharsets.UTF_8);
		}
		BioModel bioModel = XmlHelper.XMLToBioModel(new XMLSource(vcml));
		SimulationContext application = bioModel.getSimulationContext("moving_bleb");
		// its stored math predates Dilution; regenerated, it states it, and a new simulation defaults to FEniCSx
		application.setMathDescription(application.createNewMathMapping().getMathDescription());
		Simulation added = application.addNewSimulation(SimulationOwner.DEFAULT_SIM_NAME_PREFIX,
				new MathMappingCallbackTaskAdapter(null), SimulationContext.NetworkGenerationRequirements.ComputeFullNoTimeout);
		assertSame(SolverDescription.FEniCSx, added.getSolverTaskDescription().getSolverDescription());
		assertEquals(2, added.getMathDescription().getGeometry().getDimension());
		assertTrue(added.getMathDescription().getGeometry().getGeometrySpec().hasImage());
		// short and coarse, to keep the run to a minute or so
		added.getSolverTaskDescription().setTimeBounds(new cbit.vcell.solver.TimeBounds(0.0, 1.0));
		added.getSolverTaskDescription().setOutputTimeSpec(new cbit.vcell.solver.UniformOutputTimeSpec(0.25));
		added.getMeshSpecification().setSamplingSize(new ISize(50, 50, 1));

		Simulation simulation = new TempSimulation(added, false);
		SimulationTask simTask = new SimulationTask(new SimulationJob(simulation, 0, null), 0);
		FenicsSolver fenics = (FenicsSolver) SolverFactory.createSolver(userDir, simTask, false);
		runToTheEnd(fenics, local);

		FenicsBundle bundle = FenicsBundle.open(fenics.getBundleDirectory());
		assertTrue(bundle.isMoving(), "the mesh moves with the membrane");
		List<Double> times = bundle.getTimes();
		assertEquals(0.0, times.get(0), 1e-12);
		assertEquals(1.0, times.get(times.size() - 1), 1e-9);
		int last = times.size() - 1;
		java.util.Set<String> species = new java.util.TreeSet<>();
		for (FenicsBundle.Variable v : bundle.getVariables()) {
			species.add(v.name());
			double[] first = bundle.field(v.domain(), v.name(), 0);
			double[] end = bundle.field(v.domain(), v.name(), last);
			assertTrue(first.length > 0 && end.length > 0, v.toString());
			assertTrue(java.util.Arrays.stream(end).allMatch(Double::isFinite), v + " has values that are not finite");
			System.out.printf("e2e %s on %s: %d -> %d values, min/max %.4g/%.4g -> %.4g/%.4g; stats %s %s -> %s%n",
					v.name(), v.domain(), first.length, end.length,
					java.util.Arrays.stream(first).min().orElseThrow(), java.util.Arrays.stream(first).max().orElseThrow(),
					java.util.Arrays.stream(end).min().orElseThrow(), java.util.Arrays.stream(end).max().orElseThrow(),
					bundle.getStatsColumns(), java.util.Arrays.toString(bundle.stats(v.domain(), v.name(), 0)),
					java.util.Arrays.toString(bundle.stats(v.domain(), v.name(), last)));
		}
		System.out.printf("e2e times %s, segments %s, domains %s%n", times, bundle.getSegments(), bundle.getDomains().values());
		assertTrue(species.containsAll(List.of("A", "X", "B")), species.toString());
		FenicsBundle.Domain membrane = bundle.getDomains().values().stream().filter(FenicsBundle.Domain::isMembrane)
				.findFirst().orElseThrow(() -> new AssertionError("no membrane in " + bundle.getDomains().keySet()));
		assertFalse(java.util.Arrays.equals(bundle.coords(membrane.name(), 0), bundle.coords(membrane.name(), last)),
				"the membrane moved");

		// conservation through the moving mesh: X + B on the membrane is constant (molecules/um2 x um2), and what A
		// loses in EC (uM x um2, 2D) is what B gains, once converted to molecules (1/KMOLE)
		double membrane0 = totalOf(bundle, "X", 0) + totalOf(bundle, "B", 0);
		double membraneEnd = totalOf(bundle, "X", last) + totalOf(bundle, "B", last);
		double kmole = added.getMathDescription().getVariable("KMOLE").getExpression().evaluateConstant();
		double aLost = (totalOf(bundle, "A", 0) - totalOf(bundle, "A", last)) / kmole;
		double bGained = totalOf(bundle, "B", last) - totalOf(bundle, "B", 0);
		System.out.printf("e2e conservation: X + B %.9g -> %.9g; A lost %.9g molecules, B gained %.9g%n",
				membrane0, membraneEnd, aLost, bGained);
		assertEquals(membrane0, membraneEnd, 1e-9 * membrane0, "X + B on the moving membrane");
		assertTrue(bGained > 0.1 * membrane0, "the reaction ran: B gained " + bGained);
		assertEquals(bGained, aLost, 1e-5 * bGained, "A's loss is B's gain");
	}

	/**
	 * A 3D sphere growing along its own normal (vcell#2598): the 3D moving fixture (a sphere of radius sqrt(30) with a
	 * diffusing species inside) with its front's velocity {@code c * (normalX(), normalY(), normalZ())}, so every
	 * point of the surface moves outward at speed c and the radius is exactly r(t) = r0 + c t. The front's points
	 * (the compartment's mesh points on the sphere at the start, followed through the moving mesh) must lie on that
	 * sphere at the end; with normalZ() dropped (0) the points off the equator lag, and this fails.
	 */
	@Test
	public void testA3DSphereGrowingAlongItsNormalInDocker() throws Exception {
		LocalImage local = localImage();
		double c = 0.5;
		double end = 2.0;
		String xml = cbit.vcell.math.MembraneNormalZTest.sphereOnItsNormal(c)
				.replace("<TimeBound StartTime=\"0.0\" EndTime=\"12.0\" />", "<TimeBound StartTime=\"0.0\" EndTime=\"" + end + "\" />");
		assertTrue(xml.contains("EndTime=\"" + end + "\""));
		SimulationTask simTask = XmlHelper.XMLToSimTask(xml);
		simTask.getSimulation().getSolverTaskDescription().setSolverDescription(SolverDescription.FEniCSx);
		FenicsSolver fenics = (FenicsSolver) SolverFactory.createSolver(userDir, simTask, false);
		runToTheEnd(fenics, local);

		FenicsBundle bundle = FenicsBundle.open(fenics.getBundleDirectory());
		assertTrue(bundle.isMoving(), "the mesh moves with the membrane");
		List<Double> times = bundle.getTimes();
		int last = times.size() - 1;
		assertEquals(end, times.get(last), 1e-9);
		System.out.printf("normalZ e2e times %s, segments %s, domains %s%n", times, bundle.getSegments(), bundle.getDomains().values());
		double r0 = Math.sqrt(30.0);
		// the front: the compartment's mesh points on the sphere at t = 0, followed through the moving (ALE) segment
		assertEquals(1, bundle.getSegments().size(), "one moving segment (no remesh), so a point keeps its index");
		double[] r0s = radii(bundle.coords("Cyt", 0));
		int[] front = java.util.stream.IntStream.range(0, r0s.length).filter(i -> Math.abs(r0s[i] - r0) < 1e-6 * r0).toArray();
		assertTrue(front.length > 100, "front points at t = 0: " + front.length);
		double[] xyzEnd = bundle.coords("Cyt", last);
		double[] rEnd = radii(xyzEnd);
		double[] atEnd = java.util.Arrays.stream(front).mapToDouble(i -> rEnd[i]).toArray();
		double exact = r0 + c * times.get(last);
		double mean = java.util.Arrays.stream(atEnd).average().orElseThrow();
		double min = java.util.Arrays.stream(atEnd).min().orElseThrow();
		double max = java.util.Arrays.stream(atEnd).max().orElseThrow();
		double[] zEnd = java.util.Arrays.stream(front).mapToDouble(i -> Math.abs(xyzEnd[3 * i + 2])).toArray();
		System.out.printf("normalZ e2e: %d front points (of %d); r at t=%.3f mean %.7f min %.7f max %.7f, exact %.7f; "
						+ "mean error %.3g %%, spread (max-min)/mean %.3g %%; max |z| %.4f%n",
				front.length, r0s.length, times.get(last), mean, min, max, exact, 100 * (mean - exact) / exact,
				100 * (max - min) / mean, java.util.Arrays.stream(zEnd).max().orElseThrow());
		// every point of the front moved outward by c t, the points near the poles too: Z of the normal reached the solver
		assertEquals(exact, mean, 1e-4 * exact, "the front's mean radius");
		assertEquals(exact, min, 1e-3 * exact, "the front's nearest point");
		assertEquals(exact, max, 1e-3 * exact, "the front's farthest point");
	}

	/** the distance from the origin of each point of x,y,z triples */
	private static double[] radii(double[] xyz) {
		assertNotNull(xyz, "no moving coordinates");
		double[] r = new double[xyz.length / 3];
		for (int i = 0; i < r.length; i++) {
			r[i] = Math.sqrt(xyz[3 * i] * xyz[3 * i] + xyz[3 * i + 1] * xyz[3 * i + 1] + xyz[3 * i + 2] * xyz[3 * i + 2]);
		}
		return r;
	}

	/** a variable's total (its "total" statistic) at output row {@code row} */
	private static double totalOf(FenicsBundle bundle, String name, int row) throws java.io.IOException {
		int total = bundle.getStatsColumns().indexOf("total");
		assertTrue(total >= 0, bundle.getStatsColumns().toString());
		FenicsBundle.Variable variable = bundle.getVariables().stream().filter(v -> v.name().equals(name)).findFirst()
				.orElseThrow(() -> new AssertionError(name + " not in " + bundle.getVariables()));
		return bundle.stats(variable.domain(), name, row)[total];
	}
}
