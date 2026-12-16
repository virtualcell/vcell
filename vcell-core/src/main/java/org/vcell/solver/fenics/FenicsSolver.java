/*
 * Copyright (C) 1999-2011 University of Connecticut Health Center
 *
 * Licensed under the MIT License (the "License").
 * You may not use this file except in compliance with the License.
 * You may obtain a copy of the License at:
 *
 *  http://www.opensource.org/licenses/mit-license.php
 */

package org.vcell.solver.fenics;

import cbit.util.xml.XmlUtil;
import cbit.vcell.messaging.server.SimulationTask;
import cbit.vcell.resource.PropertyLoader;
import cbit.vcell.solver.Simulation;
import cbit.vcell.solver.SolverException;
import cbit.vcell.solver.server.SimulationMessage;
import cbit.vcell.solver.server.SolverStatus;
import cbit.vcell.solvers.ApplicationMessage;
import cbit.vcell.solvers.MathExecutable;
import cbit.vcell.solvers.SimpleCompiledSolver;
import cbit.vcell.xml.XmlHelper;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.vcell.util.OperatingSystemInfo;
import org.vcell.util.exe.ExecutableStatus;

import java.io.File;
import java.io.PrintWriter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * FEniCSx finite-element solver (<a href="https://github.com/virtualcell/vcell-fenics">vcell-fenics</a>).
 * <p>
 * Unlike the other compiled solvers there is no Java-side input writer: the solver reads the
 * SimulationTask XML that {@link cbit.vcell.solver.server.SolverFactory} writes for every solver, and
 * writes its own results bundle, {@code <SimID_..._>.fenics/} (VTU meshes + zarr fields), into the
 * save directory. Status is reported the Langevin way: {@code [[[progress/data]]]} markers on stdout
 * ({@code --vc-print-status}) for a local run, or REST WorkerEvents driven by a messaging-config file
 * ({@code --vc-send-status-config}) on the cluster. The contract is vcell-fenics ADR 011; the VCell
 * side is planned in docs/plan-fenics.md.
 * <p>
 * The executable is {@code vcell-fenics} on the container's PATH. On the cluster SlurmProxy supplies
 * the container prefix; for a local run {@link #configureDocker} installs a {@code docker run} prefix.
 */
public class FenicsSolver extends SimpleCompiledSolver {

	private static final Logger lg = LogManager.getLogger(FenicsSolver.class);

	public static final String EXECUTABLE_NAME = "vcell-fenics";

	private List<String> commandPrefix = List.of();
	/** where the save directory appears to the solver process (differs inside a Windows container) */
	private String solverSideDirectory = null;
	private Map<String, String> environment = Map.of();
	private FenicsDocker docker = null;
	private String containerName = null;

	public FenicsSolver(SimulationTask simTask, File directory, boolean bMsging) throws SolverException {
		super(simTask, directory, bMsging);
	}

	/**
	 * @param commandPrefix tokens placed before {@code vcell-fenics} in the command, e.g. a
	 * {@code docker run} invocation; empty (the default) runs {@code vcell-fenics} directly.
	 */
	public void setCommandPrefix(List<String> commandPrefix) {
		this.commandPrefix = List.copyOf(commandPrefix);
	}

	/**
	 * Runs the solver in the local Docker image: {@code docker run ... <image> vcell-fenics ...}, with
	 * the save directory bind-mounted (same path on Unix, {@code /simdata} on Windows).
	 *
	 * @param platform the {@code os/arch} to run (that of the pulled image), or null for the default
	 */
	public void configureDocker(FenicsDocker docker, String image, String platform) {
		OperatingSystemInfo osi = OperatingSystemInfo.getInstance();
		File saveDir = getSaveDirectory().getAbsoluteFile();
		String containerDir = FenicsDocker.containerDirectory(saveDir, osi);
		this.docker = docker;
		this.containerName = "vcell-fenics-" + simTask.getSimulationJobID().replaceAll("[^A-Za-z0-9_.-]", "") + "-" + UUID.randomUUID().toString().substring(0, 8);
		this.solverSideDirectory = containerDir;
		this.environment = docker.environment();
		setCommandPrefix(docker.runPrefix(image, platform, containerName, saveDir, containerDir, FenicsDocker.ownerOf(saveDir)));
	}

	String getContainerName() {
		return containerName;
	}

	/**
	 * After the run: if it did not complete (stopped by the user, or failed) make sure its container is
	 * gone. Stopping kills the docker CLI, which forwards the signal on Unix but not on Windows.
	 */
	@Override
	public void cleanup() {
		if (docker != null && containerName != null) {
			MathExecutable me = getMathExecutable();
			if (me == null || me.getStatus() != ExecutableStatus.COMPLETE) {
				docker.removeContainer(containerName);
			}
		}
	}

	/**
	 * Parses the solver's stdout markers: {@code data:<t>} (value after the last ':') and
	 * {@code progress:NN.N%} or {@code progress:<phase>:NN.N%} (value between the last ':' and '%').
	 */
	@Override
	protected ApplicationMessage getApplicationMessage(String message) {
		if (message.startsWith(DATA_PREFIX)) {
			double timepoint = Double.parseDouble(message.substring(message.lastIndexOf(SEPARATOR) + 1));
			setCurrentTime(timepoint);
			return new ApplicationMessage(ApplicationMessage.DATA_MESSAGE, getProgress(), timepoint, null, message);
		} else if (message.startsWith(PROGRESS_PREFIX)) {
			String progressString = message.substring(message.lastIndexOf(SEPARATOR) + 1, message.indexOf("%"));
			double progress = Double.parseDouble(progressString) / 100.0;
			return new ApplicationMessage(ApplicationMessage.PROGRESS_MESSAGE, progress, -1, null, message);
		} else {
			throw new RuntimeException("unrecognized message from " + EXECUTABLE_NAME + ": " + message);
		}
	}

	/**
	 * A progress marker that names the run's phase ({@code progress:meshing:0.0%}, vcell-fenics ADR 011
	 * §4) becomes a status message with that phase; a bare {@code progress:NN.N%} (an older solver
	 * image) the usual number.
	 */
	@Override
	protected SimulationMessage getProgressMessage(ApplicationMessage progressMessage) {
		String phase = progressPhase(progressMessage.getMessage());
		return phase != null ? SimulationMessage.solverProgressPhase(phase) : super.getProgressMessage(progressMessage);
	}

	/** the phase in {@code progress:<phase>:NN.N%}, or null for {@code progress:NN.N%} (or anything else) */
	static String progressPhase(String marker) {
		if (marker == null || !marker.startsWith(PROGRESS_PREFIX)) {
			return null;
		}
		int last = marker.lastIndexOf(SEPARATOR);
		if (last < PROGRESS_PREFIX.length()) {
			return null;
		}
		String phase = marker.substring(PROGRESS_PREFIX.length(), last).trim();
		return phase.isEmpty() ? null : phase;
	}

	@Override
	protected void initialize() throws SolverException {
		lg.trace("FenicsSolver.initialize()");
		fireSolverStarting(SimulationMessage.MESSAGE_SOLVEREVENT_STARTING_INIT);

		// SolverFactory writes the task file only when the directory already exists; make sure it is there.
		File simTaskFile = getSimTaskFile();
		if (!simTaskFile.exists()) {
			try {
				XmlUtil.writeXMLStringToFile(XmlHelper.simTaskToXML(simTask), simTaskFile.getPath(), true);
			} catch (Exception e) {
				abort("Could not write SimulationTask file: " + e.getMessage(), e);
			}
		}

		if (bMessaging) {
			try (PrintWriter pw = new PrintWriter(getMessagingConfigFilename())) {
				writeMessagingConfig(pw, simTask);
			} catch (Exception e) {
				abort("Could not generate messaging config file: " + e.getMessage(), e);
			}
		}

		setSolverStatus(new SolverStatus(SolverStatus.SOLVER_RUNNING, SimulationMessage.MESSAGE_SOLVER_RUNNING_START));
		MathExecutable me = new MathExecutable(getMathExecutableCommand(), getSaveDirectory());
		environment.forEach(me::addEnvironmentVariable);
		setMathExecutable(me);
	}

	private void abort(String message, Exception e) throws SolverException {
		setSolverStatus(new SolverStatus(SolverStatus.SOLVER_ABORTED, SimulationMessage.solverAborted(message)));
		lg.error(message, e);
		throw new SolverException(message, e);
	}

	/**
	 * The broker coordinates, in the properties format vcell-fenics shares with the Langevin solver
	 * (see {@code LangevinSolver.writeLangevinMessagingConfig}).
	 */
	static void writeMessagingConfig(PrintWriter pw, SimulationTask simTask) {
		Simulation simulation = simTask.getSimulationJob().getSimulation();
		String jmshost = PropertyLoader.getRequiredProperty(PropertyLoader.jmsSimHostExternal);
		String jmsrestport = PropertyLoader.getRequiredProperty(PropertyLoader.jmsSimRestPortExternal);
		pw.println("broker_host=" + jmshost);
		pw.println("broker_port=" + jmsrestport);
		// the same fixed REST credentials LangevinSolver writes
		pw.println("broker_username=" + "admin");
		pw.println("broker_password=" + "admin");
		pw.println("vc_username=" + simulation.getVersion().getOwner().getName());
		pw.println("simKey=" + simulation.getVersion().getVersionKey());
		pw.println("taskID=" + simTask.getTaskID());
		pw.println("jobIndex=" + simTask.getSimulationJob().getJobIndex());
	}

	/** {@code <saveDir>/SimID_<key>_<job>__<taskID>.simtask.xml}, the name SolverFactory writes. */
	File getSimTaskFile() {
		return new File(getSaveDirectory(), simTask.getSimulationJobID() + "_" + simTask.getTaskID() + ".simtask.xml");
	}

	String getMessagingConfigFilename() {
		return getBaseName() + FENICS_MESSAGINGCONFIG_FILE_EXTENSION;
	}

	/** the results bundle directory the solver writes, {@code <saveDir>/SimID_<key>_<job>_.fenics} */
	public File getBundleDirectory() {
		return new File(getBaseName() + FENICS_BUNDLE_EXTENSION);
	}

	/**
	 * {@code [prefix...] vcell-fenics --simtask <file> --out <saveDir> (--vc-send-status-config=<cfg> | --vc-print-status)},
	 * with the paths as the solver process sees them. On the cluster HtcSimulationWorker appends
	 * {@code -tid <taskID>}, which the CLI accepts.
	 */
	@Override
	protected String[] getMathExecutableCommand() {
		ArrayList<String> cmds = new ArrayList<>(commandPrefix);
		cmds.add(EXECUTABLE_NAME);
		cmds.add("--simtask");
		cmds.add(solverSidePath(getSimTaskFile().getName()));
		cmds.add("--out");
		cmds.add(solverSideDirectory != null ? solverSideDirectory : getSaveDirectory().getAbsolutePath());
		if (bMessaging) {
			cmds.add("--vc-send-status-config=" + solverSidePath(new File(getMessagingConfigFilename()).getName()));
		} else {
			cmds.add("--vc-print-status");
		}
		return cmds.toArray(new String[0]);
	}

	/** a file in the save directory, as the solver process sees it */
	private String solverSidePath(String fileName) {
		if (solverSideDirectory == null) {
			return new File(getSaveDirectory(), fileName).getAbsolutePath();
		}
		return solverSideDirectory.endsWith("/") ? solverSideDirectory + fileName : solverSideDirectory + "/" + fileName;
	}

	/**
	 * One thing in a simulation the FEniCSx solver cannot solve yet: {@code reason} says what and where,
	 * {@code remedy} what the user can do about this particular case (shown as the issue's tip).
	 */
	public record Refusal(String reason, String remedy) {
	}

	static final String REMEDY_OTHER_SOLVER = "Choose another spatial solver: FEniCSx runs 2D and 3D geometries only.";
	static final String REMEDY_CSG = "Convert the geometry to an image geometry (Edit Image in the application's Geometry view) "
			+ "or describe it with analytic expressions, or choose another spatial solver.";
	static final String REMEDY_3D_IMAGE_MOVING = "Keep only species inside the moving compartment: remove those outside it "
			+ "and on its membrane, or clamp them to a fixed concentration. A 2D image geometry runs species there too.";
	static final String REMEDY_ONE_MOVING_MEMBRANE = "Give only one membrane a velocity in the geometry's Kinematics.";
	static final String REMEDY_LONE_NORMAL_LAW = "Add a diffusing species in a compartment next to the moving membrane, or "
			+ "write the membrane's velocity in the geometry's Kinematics as a function of position (x, y, z) instead of the "
			+ "membrane's normal (normalX(), normalY(), normalZ()).";
	static final String REMEDY_DIFFUSE = "Give each of these species a diffusion coefficient greater than zero.";
	static final String REMEDY_DILUTION = "In a BioModel, regenerate the application's math with this version of VCell; "
			+ "in a MathModel, add 'Dilution true' to the moving membrane's subdomain.";

	/**
	 * What in {@code simulation} the FEniCSx solver cannot solve yet, as user-facing sentences; empty if
	 * it can. See {@link #refusals}.
	 */
	public static java.util.List<String> unsupportedReasons(cbit.vcell.solver.Simulation simulation) {
		return refusals(simulation).stream().map(Refusal::reason).toList();
	}

	/**
	 * What in {@code simulation} the FEniCSx solver cannot solve yet, each with its own remedy; empty if it
	 * can. Mirrors the solver's own refusals (vcell-fenics {@code backend/realize.py},
	 * {@code simtask.check_moving_boundary}, {@code runner._refuse_a_3d_image_partition} and
	 * {@code runner._refuse_a_normal_law_on_a_lone_moving_membrane}): a 2D or 3D geometry
	 * with no CSG subvolume, and in a moving-boundary simulation what {@link #movingBoundaryRefusals} checks. Checked
	 * before a run (see {@link cbit.vcell.solver.Simulation#gatherIssues}) so the user is told without starting
	 * a container. Region variables in a one-subdomain model are refused by the solver itself, at its start.
	 * <p>
	 * Image geometries run in moving-boundary simulations too (vcell-fenics ADR 025). The moving membrane's
	 * shape (one closed curve or surface: no pockets of the outside inside the cell, the cell in one piece, clear
	 * of the image edge and of other compartments) and, in 3D, the region's thickness are checked by the solver
	 * on the mesh it builds, not here: it smooths the segmented image at its mesh size, so a pixel-level island
	 * or pocket that VCell's own regions show may vanish from the solver's geometry, and the reverse.
	 */
	public static java.util.List<Refusal> refusals(cbit.vcell.solver.Simulation simulation) {
		java.util.List<Refusal> refusals = new ArrayList<>();
		cbit.vcell.math.MathDescription math = simulation.getMathDescription();
		cbit.vcell.geometry.Geometry geometry = math == null ? null : math.getGeometry();
		if (geometry == null) {
			return refusals;
		}
		int dim = geometry.getDimension();
		if (dim != 2 && dim != 3) {
			refusals.add(new Refusal("The FEniCSx solver supports 2D and 3D geometries; this one is " + dim + "D.",
					REMEDY_OTHER_SOLVER));
			return refusals;
		}
		if (math.isMovingMembrane()) {
			refusals.addAll(movingBoundaryRefusals(math, geometry, dim));
		}
		// the membrane's normal is read in the moving membrane's velocity only, normalZ() in 3D only (vcell#2598)
		cbit.vcell.solver.SolverUtilities.MembraneNormalRefusal normal =
				cbit.vcell.solver.SolverUtilities.membraneNormalRefusal(math, cbit.vcell.solver.SolverDescription.FEniCSx);
		if (normal != null) {
			refusals.add(new Refusal(normal.reason(), normal.remedy()));
		}
		// Analytic and image subvolumes are realized (image geometries body-fitted from their smoothed label
		// field: vcell-fenics ADR 012), with or without a moving boundary (ADR 025); CSG is not yet.
		for (cbit.vcell.geometry.SubVolume subVolume : geometry.getGeometrySpec().getSubVolumes()) {
			if (!(subVolume instanceof cbit.vcell.geometry.AnalyticSubVolume)
					&& !(subVolume instanceof cbit.vcell.geometry.ImageSubVolume)) {
				String kind = subVolume instanceof cbit.vcell.geometry.CSGObject ? "CSG" : "non-analytic";
				refusals.add(new Refusal("The FEniCSx solver supports analytic and image-based geometries; subvolume '"
						+ subVolume.getName() + "' of geometry '" + geometry.getName() + "' is " + kind + ".", REMEDY_CSG));
			}
		}
		return refusals;
	}

	/**
	 * What the FEniCSx moving-boundary path solves (vcell-fenics' simtask checks, mirrored here so the user
	 * is told before a run): a 2D or 3D geometry and one moving membrane. Species may live on the moving
	 * membrane, carried by it and diluting as it stretches (its math states {@code Dilution}: vcell-fenics
	 * ADR 014), and in any compartment, each compartment's material at rest; every species must diffuse
	 * (pure advection needs stabilization). On a 3D image geometry the species must all live inside the moving
	 * front (see {@link #threeDImageRefusal}); a membrane whose species are the model's only ones cannot move along its
	 * own normal (see {@link #loneNormalLawRefusal}).
	 * <p>
	 * On a 3D analytic geometry the moving partition (species outside the front or on its membrane) remeshes from
	 * vcell-fenics 0.4.0 on (ADR 028 increment 1), and a front moving along its normal carries membrane species with a
	 * fitted normal (ADR 029). Neither was refused here before: on 0.3.0 such runs started and stopped, if at all,
	 * when the mesh tangled. So nothing here depends on which solver version a site runs.
	 */
	private static java.util.List<Refusal> movingBoundaryRefusals(cbit.vcell.math.MathDescription math,
			cbit.vcell.geometry.Geometry geometry, int dim) {
		java.util.List<Refusal> refusals = new ArrayList<>();
		if (dim != 2 && dim != 3) {
			refusals.add(new Refusal("The FEniCSx solver runs moving-boundary simulations in 2D and 3D; this geometry is " + dim + "D.",
					REMEDY_OTHER_SOLVER));
		}
		java.util.List<cbit.vcell.math.MembraneSubDomain> moving = new ArrayList<>();
		for (cbit.vcell.math.SubDomain subDomain : java.util.Collections.list(math.getSubDomains())) {
			if (subDomain instanceof cbit.vcell.math.MembraneSubDomain membrane && membrane.isMoving()) {
				moving.add(membrane);
			}
		}
		if (moving.size() != 1) {
			refusals.add(new Refusal("The FEniCSx solver moves one membrane; this model moves " + moving.size() + ".",
					REMEDY_ONE_MOVING_MEMBRANE));
			return refusals;
		}
		cbit.vcell.math.MembraneSubDomain front = moving.get(0);
		Refusal threeDImage = threeDImageRefusal(math, geometry, dim, front);
		if (threeDImage != null) {
			refusals.add(threeDImage);
		}
		Refusal loneNormalLaw = loneNormalLawRefusal(math, front);
		if (loneNormalLaw != null) {
			refusals.add(loneNormalLaw);
		}
		java.util.List<String> frontOdes = odeVariables(front);
		if (!frontOdes.isEmpty()) {
			refusals.add(new Refusal("The FEniCSx solver solves diffusing species only on a moving membrane (pure advection needs "
					+ "stabilization); '" + front.getName() + "' has non-diffusing " + String.join(", ", frontOdes) + ".",
					REMEDY_DIFFUSE));
		}
		boolean frontPdes = front.getEquationCollection().stream().anyMatch(e -> e instanceof cbit.vcell.math.PdeEquation);
		if (frontPdes && !front.isDilution()) {
			refusals.add(new Refusal("The species on the moving membrane '" + front.getName() + "' dilute with it, but its math does "
					+ "not state Dilution: the math predates it; regenerate it with this VCell.", REMEDY_DILUTION));
		}
		for (cbit.vcell.math.SubDomain subDomain : java.util.Collections.list(math.getSubDomains())) {
			if (subDomain instanceof cbit.vcell.math.CompartmentSubDomain compartment) {
				java.util.List<String> odes = odeVariables(compartment);
				if (!odes.isEmpty()) {
					refusals.add(new Refusal("The FEniCSx solver solves diffusing species only in a moving-boundary simulation (pure "
							+ "advection needs stabilization); '" + compartment.getName() + "' has non-diffusing "
							+ String.join(", ", odes) + ".", REMEDY_DIFFUSE));
				}
			}
		}
		return refusals;
	}

	/**
	 * On a 3D image geometry FEniCSx runs a moving front only with every species inside it, on its single-domain
	 * path; species outside the front or on its membrane need the moving partition. From vcell-fenics 0.4.0 the 3D
	 * partition remeshes its tetrahedra (ADR 028 increment 1) but never renews the moving membrane's own triangles,
	 * which an image membrane (built from SurfaceNets triangles) needs, so vcell-fenics still refuses it on an image
	 * before meshing ({@code runner._refuse_a_3d_image_partition}, until ADR 028 increment 2; before 0.4.0 the 3D
	 * partition did not remesh at all, ADR 025 decision 3). The solver takes the moving partition when the equations live on more
	 * than one subdomain; with one moving membrane that means any equation off the front's inside compartment.
	 * (Species outside the front alone are refused by the solver on any geometry, the single-domain path solving
	 * only the volume the front encloses; on a 3D image this refusal names them first.)
	 * <p>
	 * Two cases where this is stricter than vcell-fenics' code (0.3.0 and 0.4.0), and deliberately so: species on the moving
	 * membrane alone (one subdomain, so the solver's single-domain path, which its runner does not refuse, though ADR
	 * 025 decision 3 lists membrane species as refused), and a MathModel whose {@code MembraneSubDomain} names the
	 * enclosed volume as its outside compartment ("inside" here is the math's naming; the solver finds the volume
	 * the front encloses). Refusing them before the run costs nothing that runs today: every image moving-boundary
	 * simulation was refused before vcell-fenics 0.3.0.
	 *
	 * @return the refusal, or null when the geometry is not a 3D image or every species is inside the front
	 */
	private static Refusal threeDImageRefusal(cbit.vcell.math.MathDescription math, cbit.vcell.geometry.Geometry geometry,
			int dim, cbit.vcell.math.MembraneSubDomain front) {
		if (dim != 3 || java.util.Arrays.stream(geometry.getGeometrySpec().getSubVolumes())
				.noneMatch(sv -> sv instanceof cbit.vcell.geometry.ImageSubVolume)) {
			return null;
		}
		String inside = front.getInsideCompartment().getName();
		java.util.List<String> elsewhere = new ArrayList<>();
		for (cbit.vcell.math.SubDomain subDomain : java.util.Collections.list(math.getSubDomains())) {
			if (!subDomain.getName().equals(inside) && !subDomain.getEquationCollection().isEmpty()) {
				java.util.List<String> names = subDomain.getEquationCollection().stream().map(e -> e.getVariable().getName()).toList();
				elsewhere.add((subDomain == front ? "on the moving membrane '" : "in '") + subDomain.getName() + "' ("
						+ String.join(", ", names) + ")");
			}
		}
		if (elsewhere.isEmpty()) {
			return null;
		}
		return new Refusal("On a 3D image geometry the FEniCSx solver runs a moving boundary only with every species inside "
				+ "the moving compartment '" + inside + "' (it cannot yet rebuild the moving membrane's own surface mesh, which a "
				+ "3D image needs to run species on both sides of it); "
				+ "this application has species " + String.join(" and ", elsewhere) + ".", REMEDY_3D_IMAGE_MOVING);
	}

	/**
	 * A moving membrane that carries every equation of the model (species on the membrane, none in a compartment) and
	 * whose velocity reads the membrane's normal ({@code normalX()}, {@code normalY()}, {@code normalZ()}) is refused by vcell-fenics at the
	 * start of the run, in 2D and 3D: such a model runs on the single-domain moving path as a membrane alone, a surface
	 * mesh with no volume mesh beside it to take the normal from (vcell-fenics ADR 029 review, {@code
	 * runner._refuse_a_normal_law_on_a_lone_moving_membrane} in 0.4.0; vcell-fenics 0.3.0 failed on it too, with a
	 * {@code CompileError} about {@code geom.normal}). Refused here so the user is told before a container starts, on
	 * whichever solver version a site runs. The same membrane moving by a velocity of position runs.
	 *
	 * @return the refusal, or null when another subdomain has equations or the velocity does not read the normal
	 */
	static Refusal loneNormalLawRefusal(cbit.vcell.math.MathDescription math, cbit.vcell.math.MembraneSubDomain front) {
		if (front.getEquationCollection().isEmpty()) {
			return null;
		}
		for (cbit.vcell.math.SubDomain subDomain : java.util.Collections.list(math.getSubDomains())) {
			if (subDomain != front && !subDomain.getEquationCollection().isEmpty()) {
				return null;
			}
		}
		if (!readsTheNormal(math, front.getVelocityX()) && !readsTheNormal(math, front.getVelocityY())
				&& !(math.getGeometry().getDimension() == 3 && readsTheNormal(math, front.getVelocityZ()))) {
			return null;
		}
		java.util.List<String> names = front.getEquationCollection().stream().map(e -> e.getVariable().getName()).toList();
		return new Refusal("The FEniCSx solver cannot move the membrane '" + front.getName() + "' along its own normal when "
				+ "its species (" + String.join(", ", names) + ") are the model's only ones: with no species in a compartment "
				+ "next to it, the solver has no volume mesh beside the membrane to take the normal from.", REMEDY_LONE_NORMAL_LAW);
	}

	/** whether {@code velocity}, its functions substituted, calls {@code normalX()}, {@code normalY()} or {@code normalZ()} */
	private static boolean readsTheNormal(cbit.vcell.math.MathDescription math, cbit.vcell.parser.Expression velocity) {
		if (velocity == null) {
			return false;
		}
		cbit.vcell.parser.Expression flattened;
		try {
			flattened = cbit.vcell.math.MathUtilities.substituteFunctions(velocity, math).flattenSafe();
		} catch (cbit.vcell.parser.ExpressionException e) {
			lg.debug("could not flatten the velocity " + velocity.infix() + ": " + e.getMessage(), e);
			flattened = velocity;
		}
		cbit.vcell.parser.FunctionInvocation[] calls = flattened.getFunctionInvocations(null);
		return calls != null && java.util.Arrays.stream(calls)
				.anyMatch(call -> call.getFunctionName().matches("normal[XYZ]"));
	}

	private static java.util.List<String> odeVariables(cbit.vcell.math.SubDomain subDomain) {
		return subDomain.getEquationCollection().stream()
				.filter(e -> e instanceof cbit.vcell.math.OdeEquation)
				.map(e -> e.getVariable().getName())
				.toList();
	}

	/**
	 * The solver's stderr carries its logging and, on failure, one {@code error: <Type>: <message>} line
	 * (vcell-fenics ADR 011 §4). Show just that line; fall back to the whole text if there is none.
	 */
	@Override
	public String translateSimulationMessage(String simulationMessage) {
		return errorLineOf(simulationMessage);
	}

	static String errorLineOf(String message) {
		if (message == null) {
			return null;
		}
		for (String line : message.split("\\R")) {
			String trimmed = line.trim();
			if (trimmed.startsWith("error:")) {
				return "FEniCSx solver " + trimmed;
			}
		}
		return message;
	}
}
