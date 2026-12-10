package cbit.vcell.message.rpcwire;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import org.vcell.api.types.rpc.VCellApiRpcBody;
import org.vcell.api.types.rpc.VCellApiRpcRequest;
import org.vcell.util.BigString;
import org.vcell.util.CommentStringTokenizer;
import org.vcell.util.Coordinate;
import org.vcell.util.Extent;
import org.vcell.util.ISize;
import org.vcell.util.Origin;
import org.vcell.util.Range;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.TSJobResultsNoStats;
import org.vcell.util.document.TSJobResultsSpaceStats;
import org.vcell.util.document.TSJobResultsTimeStats;
import org.vcell.util.document.TimeSeriesJobSpec;
import org.vcell.util.document.User;
import org.vcell.util.document.VCellServerID;
import org.vcell.util.document.VCDataJobID;

import cbit.image.DisplayPreferences;
import cbit.vcell.export.server.ASCIISpecs;
import cbit.vcell.export.server.ExportEnums;
import cbit.vcell.export.server.ExportFormat;
import cbit.vcell.export.server.ExportParamScanInfo;
import cbit.vcell.export.server.ExportSpecs;
import cbit.vcell.export.server.FormatSpecificSpecs;
import cbit.vcell.export.server.GeometrySpecs;
import cbit.vcell.export.server.HumanReadableExportData;
import cbit.vcell.export.server.ImageSpecs;
import cbit.vcell.export.server.MovieSpecs;
import cbit.vcell.export.server.N5Specs;
import cbit.vcell.export.server.PLYSpecs;
import cbit.vcell.export.server.RasterSpecs;
import cbit.vcell.export.server.SimNameSimDataID;
import cbit.vcell.export.server.TimeSpecs;
import cbit.vcell.export.server.VariableSpecs;
import cbit.vcell.geometry.CurveSelectionInfo;
import cbit.vcell.geometry.Line;
import cbit.vcell.geometry.SinglePoint;
import cbit.vcell.math.FunctionColumnDescription;
import cbit.vcell.math.ODESolverResultSetColumnDescription;
import cbit.vcell.math.Variable;
import cbit.vcell.math.VariableType;
import cbit.vcell.parser.Expression;
import cbit.vcell.server.BioModelLink;
import cbit.vcell.server.HtcJobID;
import cbit.vcell.server.RunningStateInfo;
import cbit.vcell.server.SimpleJobStatus;
import cbit.vcell.server.SimulationExecutionStatus;
import cbit.vcell.server.SimulationJobStatus;
import cbit.vcell.server.SimulationQueueEntryStatus;
import cbit.vcell.simdata.DataOperation;
import cbit.vcell.simdata.DataOperation.DataProcessingOutputDataValuesOP.DataIndexHelper;
import cbit.vcell.simdata.DataOperation.DataProcessingOutputDataValuesOP.TimePointHelper;
import cbit.vcell.simdata.Hdf5DataProcessingReaderPure;
import cbit.vcell.simdata.LangevinBatchResultSet;
import cbit.vcell.simdata.ODEDataInfo;
import cbit.vcell.simdata.OutputContext;
import cbit.vcell.simdata.PDEDataInfo;
import cbit.vcell.simdata.ParticleDataBlock;
import cbit.vcell.simdata.SimDataBlock;
import cbit.vcell.simdata.SpatialSelection;
import cbit.vcell.simdata.SpatialSelectionVolume;
import cbit.vcell.simdata.SpringSaladTrajectory;
import cbit.vcell.solver.AnnotatedFunction;
import cbit.vcell.solver.SimulationMetadata;
import cbit.vcell.solver.SolverTaskDescription;
import cbit.vcell.solver.VCSimulationDataIdentifier;
import cbit.vcell.solver.VCSimulationIdentifier;
import cbit.vcell.solver.ode.ODESimData;
import cbit.vcell.solver.server.SimulationMessage;
import cbit.vcell.solver.ode.ODESolverResultSet;
import cbit.vcell.solvers.CartesianMesh;
import cbit.vcell.solvers.CartesianMeshChombo;
import cbit.vcell.solvers.CartesianMeshMovingBoundary;

/**
 * The golden-sample cases of the RPC wire-compatibility strong tier (docs/rpc-wire-compatibility.md): realistic,
 * deterministic instances of the classes whose compatibility the core tier's pins and field lists cannot see (custom
 * stream formats, values that only mean something once decoded or evaluated). Fixed values only: no clocks, no
 * random numbers, no environment.
 * <p>
 * A case, once its fixture is committed, is never edited: the fixture was written by the baseline code and its
 * description records what the baseline read back. To cover something new, add a case.
 */
final class RpcWireSamples {

	private RpcWireSamples() { }

	interface Builder {
		Object build() throws Exception;
	}

	/** One sample: its file name stem ({@code <Class>-<case>}), what it stands for, and how to build it. */
	record Case(String name, String description, Builder builder) { }

	static final User USER = new User("rpcwire-sample", new KeyValue("1001"));
	static final VCSimulationDataIdentifier VCDATA_ID =
			new VCSimulationDataIdentifier(new VCSimulationIdentifier(new KeyValue("2026120601"), USER), 0);
	static final long TIMESTAMP = 1767600000000L; // 2026-01-05, fixed
	static final String SIM_ID = VCDATA_ID.getID();

	static List<Case> cases() {
		List<Case> c = new ArrayList<>();
		// ------------------------------------------------ custom stream formats
		c.add(new Case("BigString-multiline", "BigString (custom writeObject: compressed UTF bytes) holding multi-line text with non-ASCII characters",
				() -> new BigString("VCell BioModel summary\nline 2: tab\there\nunicode: µM → α\n" + "x".repeat(300))));
		c.add(new Case("SimDataBlock-volume", "getSimDataBlock reply: a volume variable on the 15x15 mesh (custom writeObject: compressed {VariableType, PDEDataInfo, double[]})",
				() -> new SimDataBlock(new PDEDataInfo(USER, SIM_ID, "Ca", 2.5, TIMESTAMP), ramp(225, 0.125, 0.01), VariableType.VOLUME)));
		c.add(new Case("SimDataBlock-membrane", "getSimDataBlock reply: a membrane variable, 52 membrane elements, with NaN and negative values",
				() -> {
					double[] d = ramp(52, -1.0, 0.25);
					d[7] = Double.NaN;
					return new SimDataBlock(new PDEDataInfo(USER, SIM_ID, "Cyt_EC_membrane::flux", 10.0, TIMESTAMP), d, VariableType.MEMBRANE);
				}));
		c.add(new Case("CartesianMesh-2d", "getMesh reply: a 2D 15x15 finite-volume mesh with 2 volume regions, 1 membrane region, 52 membrane elements and subdomains, read from mesh files",
				() -> CartesianMesh.readFromFiles(input("mesh2d.mesh"), input("mesh2d.meshmetrics"), input("mesh2d.subdomains"))));
		c.add(new Case("CartesianMeshChombo-2d", "getMesh reply: a 2D Chombo (embedded boundary) mesh read from a .mesh.hdf5 file (the dimension==2 branch of its stream format)",
				() -> CartesianMeshChombo.readMeshFile(input("chombo-a.mesh.hdf5"))));
		c.add(new Case("CartesianMeshChombo-3d", "getMesh reply: a 3D Chombo mesh of a sphere (the dimension==3 branch: surface triangle map and slice views)",
				() -> CartesianMeshChombo.readMeshFile(input("chombo-c.mesh.hdf5"))));
		c.add(new Case("CartesianMeshMovingBoundary-2d", "getMesh reply: a moving-boundary mesh (its own stream format: dimension, size, origin, extent)",
				() -> CartesianMeshMovingBoundary.create(2, new ISize(32, 16, 1), new Origin(-1.0, -0.5, 0.5), new Extent(2.0, 1.0, 0.5))));
		// ------------------------------------------------ non-spatial results
		c.add(new Case("ODESimData-functions", "getODEData reply: 4 data columns and 3 function columns (one user-defined, one built on another), evaluated by the reader",
				RpcWireSamples::odeSimData));
		c.add(new Case("ODESimData-domain-errors", "getODEData reply: function columns that divide by zero and leave a function's domain in some rows, which the reader evaluates to NaN",
				RpcWireSamples::odeSimDataDomainErrors));
		c.add(new Case("LangevinBatchResultSet-batch", "getLangevinBatchResultSet reply: SpringSaLaD batch statistics (avg/min/max/std) and cluster tables, each an ODESimData",
				RpcWireSamples::langevinBatch));
		c.add(new Case("SpringSaladTrajectory-frames", "getLangevinTrajectory reply: two frames of SpringSaLaD sites and links, with site identities",
				RpcWireSamples::trajectory));
		// ------------------------------------------------ time series
		c.add(new Case("TimeSeriesJobSpec-roi-stats", "getTimeSeriesValues argument: ROI bitsets, space statistics, a VCDataJobID",
				() -> new TimeSeriesJobSpec(new String[] {"Ca", "IP3"}, new BitSet[] {bits(225, 3, 17, 40, 41, 42), bits(225, 100, 101)},
						0.0, 2, 10.0, true, false, new VCDataJobID(42, USER, false))));
		c.add(new Case("TimeSeriesJobSpec-indices", "getTimeSeriesValues argument: point indices with crossing-membrane indices, no statistics",
				RpcWireSamples::timeSeriesSpecIndices));
		c.add(new Case("TSJobResultsNoStats-points", "getTimeSeriesValues reply: values per variable, index and time (no statistics)",
				() -> new TSJobResultsNoStats(new String[] {"Ca", "IP3"}, new int[][] {{3, 17}, {40}}, new double[] {0.0, 2.0, 4.0},
						new double[][][] {{{0.0, 2.0, 4.0}, {1.0, 1.5, 1.75}, {0.5, 0.25, 0.125}}, {{0.0, 2.0, 4.0}, {7.0, 6.0, 5.0}}})));
		c.add(new Case("TSJobResultsSpaceStats-roi", "getTimeSeriesValues reply: space statistics (min, max, means, sums, total space) per variable and time",
				() -> new TSJobResultsSpaceStats(new String[] {"Ca", "IP3"}, new int[][] {{3, 17, 40}, {100, 101}}, new double[] {0.0, 2.0, 4.0},
						grid(2, 3, 0.0), grid(2, 3, 10.0), grid(2, 3, 5.0), grid(2, 3, 5.5), grid(2, 3, 15.0), grid(2, 3, 16.5),
						new double[] {12.5, 4.25})));
		c.add(new Case("TSJobResultsTimeStats-roi", "getTimeSeriesValues reply: time statistics (min, max, mean) per variable and index",
				() -> new TSJobResultsTimeStats(new String[] {"Ca", "IP3"}, new int[][] {{3, 17}, {40}}, new double[] {0.0, 2.0, 4.0},
						new double[][] {{0.1, 0.2}, {0.3}}, new double[][] {{1.1, 1.2}, {1.3}}, new double[][] {{0.6, 0.7}, {0.8}})));
		// ------------------------------------------------ particles
		c.add(new Case("ParticleDataBlock-positions", "getParticleDataBlock reply: particle positions for two species",
				RpcWireSamples::particles));
		// ------------------------------------------------ output functions
		c.add(new Case("OutputContext-functions", "the OutputContext argument of the data calls: annotated output functions whose expressions use function calls, relational and logical operators, powers, unary minus and division",
				RpcWireSamples::outputContext));
		// ------------------------------------------------ export (one per FormatSpecificSpecs subclass)
		c.add(new Case("ExportSpecs-ascii", "makeRemoteFile argument: CSV export (ASCIISpecs) of two spatial selections (a point and a line, Java-serialized inside GeometrySpecs) with parameter-scan info",
				RpcWireSamples::exportAscii));
		c.add(new Case("ExportSpecs-image", "makeRemoteFile argument: GIF image export (ImageSpecs) of one slice with display preferences",
				() -> export(ExportFormat.GIF, new ImageSpecs(new DisplayPreferences[] {prefs()}, ExportFormat.GIF,
						ExportEnums.CompressionFormats.COMPRESSED_GIF_DEFAULT, ExportEnums.MirroringMethod.NO_MIRRORING, 0.0, 0, 1, 2, 1, 0, 1.0f, false, 0),
						new GeometrySpecs(null, 2, 0, ExportEnums.GeometryMode.GEOMETRY_SLICE), null)));
		c.add(new Case("ExportSpecs-movie", "makeRemoteFile argument: QuickTime movie export (MovieSpecs) with mirroring",
				() -> export(ExportFormat.QUICKTIME, new MovieSpecs(10.0, true, new DisplayPreferences[] {prefs()}, ExportFormat.QUICKTIME,
						ExportEnums.MirroringMethod.MIRROR_LEFT, 1, 1, 1, 0, 0, 0.8f, false, 0),
						new GeometrySpecs(null, 2, 0, ExportEnums.GeometryMode.GEOMETRY_SLICE), null)));
		c.add(new Case("ExportSpecs-n5", "makeRemoteFile argument: N5 export (N5Specs) of the full geometry, with HumanReadableExportData",
				() -> export(ExportFormat.N5, new N5Specs(ExportEnums.ExportableDataType.PDE_VARIABLE_DATA, ExportFormat.N5, N5Specs.CompressionLevel.GZIP, "rpcwire-dataset"),
						new GeometrySpecs(null, 2, 0, ExportEnums.GeometryMode.GEOMETRY_FULL),
						new HumanReadableExportData("sim one", "app one", "model one", new ArrayList<>(List.of("k1=2.0", "k2=0.5")),
								"rpcwire-dataset", "Spatial", false, new TreeMap<>(Map.of(0, "EC", 1, "Cyt"))))));
		c.add(new Case("ExportSpecs-ply", "makeRemoteFile argument: PLY export (PLYSpecs) with textures",
				() -> export(ExportFormat.PLY, new PLYSpecs(true, new DisplayPreferences[] {prefs()}),
						new GeometrySpecs(null, 2, 0, ExportEnums.GeometryMode.GEOMETRY_FULL), null)));
		c.add(new Case("ExportSpecs-raster", "makeRemoteFile argument: NRRD raster export (RasterSpecs), one file per variable",
				() -> export(ExportFormat.NRRD, new RasterSpecs(ExportEnums.RasterFormats.NRRD_BY_VARIABLE, true),
						new GeometrySpecs(null, 2, 0, ExportEnums.GeometryMode.GEOMETRY_FULL), null)));
		// ------------------------------------------------ post-processing (doDataOperation, PP-5 of docs/api-v2-exports-postprocessing-design.md)
		c.add(new Case("DataProcessingOutputInfoOP-info", "doDataOperation argument: DataProcessingOutputInfoOP with statistics and an OutputContext holding a post-processing function",
				() -> new DataOperation.DataProcessingOutputInfoOP(VCDATA_ID, true, postProcessingOutputContext())));
		c.add(new Case("DataProcessingOutputDataValuesOP-values", "doDataOperation argument: DataProcessingOutputDataValuesOP, one image variable at two times, one slice",
				() -> new DataOperation.DataProcessingOutputDataValuesOP(VCDATA_ID, "fluor", TimePointHelper.createSpecificTimePointHelper(new double[] {0.0, 0.2}),
						DataIndexHelper.createSliceDataIndexHelper(0), postProcessingOutputContext(), new VCDataJobID(44, USER, false))));
		c.add(new Case("DataProcessingOutputTimeSeriesOP-time-series", "doDataOperation argument: DataProcessingOutputTimeSeriesOP, two image variables at chosen pixel indices, with the dataset times",
				() -> new DataOperation.DataProcessingOutputTimeSeriesOP(VCDATA_ID, postProcessingTimeSeriesSpec(), postProcessingOutputContext(), new double[] {0.0, 0.1, 0.2})));
		c.add(new Case("DataProcessingOutputInfo-fv3d", "doDataOperation reply: post-processing info of fv3d_1003 (20 statistic channels with values, 2 images of 71x71, 3 times) with the function-to-image map",
				() -> new Hdf5DataProcessingReaderPure().getDataProcessingOutput(
						new DataOperation.DataProcessingOutputInfoOP(VCDATA_ID, true, postProcessingOutputContext()), input("postprocessing-fv3d.hdf5"))));
		c.add(new Case("DataProcessingOutputDataValues-fv3d", "doDataOperation reply: the fluor image of fv3d_1003 at two post-processing times (5041 values each)",
				() -> new Hdf5DataProcessingReaderPure().getDataProcessingOutput(
						new DataOperation.DataProcessingOutputDataValuesOP(VCDATA_ID, "fluor", TimePointHelper.createSpecificTimePointHelper(new double[] {0.0, 0.2}),
								DataIndexHelper.createAllDataIndexesDataIndexHelper(), null, null), input("postprocessing-fv3d.hdf5"))));
		c.add(new Case("DataProcessingOutputTimeSeriesValues-fv3d", "doDataOperation reply: fv3d_1003 image values at chosen pixels over every post-processing time (a TSJobResultsNoStats)",
				() -> new Hdf5DataProcessingReaderPure().getDataProcessingOutput(
						new DataOperation.DataProcessingOutputTimeSeriesOP(VCDATA_ID, postProcessingTimeSeriesSpec(), null, new double[] {0.0, 0.1, 0.2}),
						input("postprocessing-fv3d.hdf5"))));
		// ------------------------------------------------ job queries (sched's SimReqQueue)
		c.add(new Case("SimpleJobStatus-running", "getSimpleJobStatus reply element: a running job, with the RunningStateInfo sched keeps in its cache, its"
				+ " SolverTaskDescription parsed from VCML (as the database query does) and a BioModel link",
				RpcWireSamples::runningJob));
		// ------------------------------------------------ the request envelope
		c.add(new Case("VCellApiRpcBody-getTimeSeriesValues", "the request the desktop posts for getTimeSeriesValues: Object[] args {OutputContext, User, VCSimulationDataIdentifier, TimeSeriesJobSpec}",
				() -> envelope("getTimeSeriesValues", new Object[] {outputContext(), USER, VCDATA_ID, timeSeriesSpecIndices()})));
		c.add(new Case("VCellApiRpcBody-getSimDataBlock", "the request the desktop posts for getSimDataBlock: Object[] args {OutputContext, User, VCSimulationDataIdentifier, String, Double}",
				() -> envelope("getSimDataBlock", new Object[] {outputContext(), USER, VCDATA_ID, "Ca", Double.valueOf(2.5)})));
		return c;
	}

	// ---------------------------------------------------------------- builders

	/** The VCML a SimpleJobStatus's SolverTaskDescription is read from (no Simulation attached, as in the job query). */
	static final String SOLVER_TASK_VCML = String.join("\n",
			"SolverTaskDescription {",
			"TaskType Unsteady",
			"SolverDescription \"Combined Stiff Solver (IDA/CVODE)\"",
			"UseSymbolicJacobian false",
			"TimeBounds {",
			"   StartingTime 0.0",
			"   EndingTime 20.0",
			"}",
			"TimeStep {",
			"   DefaultTimeStep 0.1",
			"   MinimumTimeStep 0.0",
			"   MaximumTimeStep 0.5",
			"}",
			"ErrorTolerance {",
			"   AbsoluteErrorTol 1.0E-9",
			"   RelativeErrorTol 1.0E-7",
			"}",
			"OutputOptions {",
			"    OutputTimeStep 0.25",
			"}",
			"}");

	static SimpleJobStatus runningJob() throws Exception {
		VCSimulationIdentifier simId = VCDATA_ID.getVcSimID();
		SolverTaskDescription taskDesc = new SolverTaskDescription(new CommentStringTokenizer(SOLVER_TASK_VCML));
		SimulationMetadata metadata = new SimulationMetadata(simId, "Simulation0", USER, taskDesc, null, null, null, 1);
		BioModelLink link = new BioModelLink("2026120610", "2026120611", "rpcwire-model", "2026120612", "2026120613", "Application0");
		Date submit = new Date(TIMESTAMP);
		SimulationJobStatus jobStatus = new SimulationJobStatus(VCellServerID.getServerID("REL"), simId, 0, submit,
				SimulationJobStatus.SchedulerStatus.RUNNING, 7, SimulationMessage.solverProgress(0.42),
				new SimulationQueueEntryStatus(new Date(TIMESTAMP + 1000), 2, SimulationJobStatus.SimulationQueueID.QUEUE_ID_NULL),
				new SimulationExecutionStatus(new Date(TIMESTAMP + 5000), "compute-node-1", new Date(TIMESTAMP + 60000), null, true,
						new HtcJobID("123456", HtcJobID.BatchSystemType.SLURM)));
		return new SimpleJobStatus(metadata, link, jobStatus, new RunningStateInfo(0.42, 8.4));
	}

	static ODESimData odeSimData() throws Exception {
		ODESolverResultSet rs = new ODESolverResultSet();
		for (String col : new String[] {"t", "A", "B", "C"}) rs.addDataColumn(new ODESolverResultSetColumnDescription(col));
		for (int r = 0; r < 6; r++) {
			double t = 0.5 * r;
			rs.addRow(new double[] {t, 1.0 + 0.25 * r, 3.0 - 0.5 * r, (r % 2 == 0) ? 0.0 : 1.5});
		}
		rs.addFunctionColumn(new FunctionColumnDescription(new Expression("2.0 * A - B ^ 2"), "J_net", null, "J_net", false));
		rs.addFunctionColumn(new FunctionColumnDescription(new Expression("(A > B) * J_net + exp(-t / 2.0) * ((C <= 1.0) || (A >= 2.0))"),
				"J_switch", null, "J_switch", false));
		rs.addFunctionColumn(new FunctionColumnDescription(new Expression("pow(A, 1.5) / (1.0 + abs(B - C)) - !(C == 0.0)"),
				"user_ratio", null, "user ratio", true));
		return new ODESimData(VCDATA_ID, rs);
	}

	static ODESimData odeSimDataDomainErrors() throws Exception {
		ODESolverResultSet rs = new ODESolverResultSet();
		for (String col : new String[] {"t", "A", "B"}) rs.addDataColumn(new ODESolverResultSetColumnDescription(col));
		for (int r = 0; r < 4; r++) rs.addRow(new double[] {r, (r % 2 == 0) ? 0.0 : 2.0, 3.0 - 2.0 * r});
		rs.addFunctionColumn(new FunctionColumnDescription(new Expression("1.0 / A"), "inv_A", null, "inv_A", false));
		rs.addFunctionColumn(new FunctionColumnDescription(new Expression("log(B) + sqrt(B)"), "logsqrt_B", null, "logsqrt_B", false));
		return new ODESimData(VCDATA_ID, rs);
	}

	static ODESimData smallOde(String[] columns, double scale) throws Exception {

		ODESolverResultSet rs = new ODESolverResultSet();
		for (String col : columns) rs.addDataColumn(new ODESolverResultSetColumnDescription(col));
		for (int r = 0; r < 3; r++) {
			double[] row = new double[columns.length];
			for (int i = 0; i < row.length; i++) row[i] = (i == 0) ? r * 0.01 : scale * (r + 1) * i;
			rs.addRow(row);
		}
		return new ODESimData(VCDATA_ID, rs);
	}

	static LangevinBatchResultSet langevinBatch() throws Exception {
		LangevinBatchResultSet b = new LangevinBatchResultSet(new ODEDataInfo(USER, SIM_ID, TIMESTAMP));
		String[] species = {"t", "MOLECULE_A_Free", "MOLECULE_A_Bound"};
		b.setOdeSimDataAvg(smallOde(species, 1.0));
		b.setOdeSimDataMax(smallOde(species, 2.0));
		b.setOdeSimDataMin(smallOde(species, 0.5));
		b.setOdeSimDataStd(smallOde(species, 0.1));
		b.setOdeSimDataClusterCounts(smallOde(new String[] {"t", "TotalCount"}, 3.0));
		b.setOdeSimDataClusterMean(smallOde(new String[] {"t", "AVERAGE", "STD"}, 1.25));
		b.setOdeSimDataClusterOverall(smallOde(new String[] {"t", "Size_1", "Size_2"}, 0.75));
		return b;
	}

	static SpringSaladTrajectory trajectory() {
		List<SpringSaladTrajectory.Frame> frames = new ArrayList<>();
		for (int f = 0; f < 2; f++) {
			List<SpringSaladTrajectory.Site> sites = new ArrayList<>();
			for (int s = 0; s < 3; s++) {
				sites.add(new SpringSaladTrajectory.Site(s, 1.0 + s * 0.5, s == 0 ? "RED" : "GREEN", 10.0 * f + s, 20.0 - s, 5.0 + f));
			}
			frames.add(new SpringSaladTrajectory.Frame(f, f * 0.01, sites, List.of(new int[] {0, 1}, new int[] {1, 2})));
		}
		Map<Integer, SpringSaladTrajectory.SiteIdentity> ids = new LinkedHashMap<>();
		ids.put(0, new SpringSaladTrajectory.SiteIdentity("MOLECULE_A", 0, "Anchor"));
		ids.put(1, new SpringSaladTrajectory.SiteIdentity("MOLECULE_A", 1, "Linker"));
		ids.put(2, new SpringSaladTrajectory.SiteIdentity("MOLECULE_A", 2, "Binder"));
		return new SpringSaladTrajectory(0.02, 0.01, 100.0, 100.0, 10.0, 90.0, frames, ids);
	}

	static TimeSeriesJobSpec timeSeriesSpecIndices() {
		return new TimeSeriesJobSpec(new String[] {"Ca", "flux"}, new int[][] {{3, 17}, {5}}, new int[][] {{-1, 4}, {2}},
				0.0, 1, 4.0, new VCDataJobID(43, USER, true));
	}

	/** An OutputContext with a post-processing function over the fv3d_1003 image {@code fluor}, and an ordinary one. */
	static OutputContext postProcessingOutputContext() throws Exception {
		return new OutputContext(new AnnotatedFunction[] {
				new AnnotatedFunction("fluor_scaled", new Expression("2.0 * fluor + 1.0"), null, "scaled fluor", null,
						VariableType.POSTPROCESSING, AnnotatedFunction.FunctionCategory.OUTPUTFUNCTION),
				new AnnotatedFunction("fn_rate", new Expression("kf * Ca"), null, null, null,
						VariableType.VOLUME, AnnotatedFunction.FunctionCategory.OUTPUTFUNCTION)});
	}

	/** Pixel indices of the two fv3d_1003 images over the whole post-processing time window, step 1. */
	static TimeSeriesJobSpec postProcessingTimeSeriesSpec() {
		return new TimeSeriesJobSpec(new String[] {"fluor", "projectionZ"}, new int[][] {{0, 2520, 5040}, {71, 2600, 4000}}, null,
				0.0, 1, 0.2, new VCDataJobID(45, USER, false));
	}

	static ParticleDataBlock particles() {
		Map<String, List<Coordinate>> positions = new LinkedHashMap<>();
		positions.put("A_Cyt", List.of(new Coordinate(0.5, 1.5, 0.0), new Coordinate(-2.25, 3.0, 0.0)));
		positions.put("B_EC", List.of(new Coordinate(7.0, -7.0, 0.0)));
		return new ParticleDataBlock(USER, SIM_ID, 1.25, TIMESTAMP, positions);
	}

	static OutputContext outputContext() throws Exception {
		return new OutputContext(new AnnotatedFunction[] {
				new AnnotatedFunction("fn_switch", new Expression("((Ca > 0.5) && (IP3 <= 2.0)) || !(flux == 0.0)"), null, "switch", null,
						VariableType.VOLUME, AnnotatedFunction.FunctionCategory.OUTPUTFUNCTION),
				new AnnotatedFunction("fn_rate", new Expression("kf * Ca ^ 2 / (1.0 + pow(IP3, 1.5)) - exp(-t / 10.0)"), null, null, null,
						VariableType.VOLUME, AnnotatedFunction.FunctionCategory.OUTPUTFUNCTION),
				new AnnotatedFunction("fn_membrane", new Expression("max(abs(Ca - IP3), sqrt(flux)) * (t >= 1.0) + log(1.0 + Ca) * (IP3 != 3.0)"),
						new Variable.Domain("Cyt_EC_membrane"), "membrane fn", null, VariableType.MEMBRANE, AnnotatedFunction.FunctionCategory.OUTPUTFUNCTION),
				new AnnotatedFunction("fn_trig", new Expression("-Ca * sin(2.0 * 3.14159 * t) + floor(IP3) - ceil(flux) + (Ca < IP3)"), null, null,
						"an error string", VariableType.VOLUME, AnnotatedFunction.FunctionCategory.OLDUSERDEFINED)});
	}

	static CartesianMesh mesh2d() throws Exception {
		return CartesianMesh.readFromFiles(input("mesh2d.mesh"), input("mesh2d.meshmetrics"), input("mesh2d.subdomains"));
	}

	static ExportSpecs exportAscii() throws Exception {
		CartesianMesh mesh = mesh2d();
		SpatialSelection point = new SpatialSelectionVolume(new CurveSelectionInfo(new SinglePoint(new Coordinate(1.0, 2.0, 0.0))), VariableType.VOLUME, mesh);
		SpatialSelection line = new SpatialSelectionVolume(new CurveSelectionInfo(new Line(new Coordinate(-5.0, -5.0, 0.0), new Coordinate(5.0, 4.0, 0.0))),
				VariableType.VOLUME, mesh);
		SimNameSimDataID simNameSimDataID = new SimNameSimDataID("sim one", VCDATA_ID.getVcSimID(),
				new ExportParamScanInfo(new int[] {0, 1}, 0, new String[] {"k1"}, new String[][] {{"1.0"}, {"2.0"}}));
		return export(ExportFormat.CSV, new ASCIISpecs(new SimNameSimDataID[] {simNameSimDataID}, ExportEnums.ExportableDataType.PDE_VARIABLE_DATA,
						ExportFormat.CSV, new int[] {0, 1}, ASCIISpecs.CsvRoiLayout.var_time_val, false, false),
				new GeometrySpecs(new SpatialSelection[] {point, line}, 2, 0, ExportEnums.GeometryMode.GEOMETRY_SELECTIONS), null);
	}

	static ExportSpecs export(ExportFormat format, FormatSpecificSpecs specs, GeometrySpecs geometry, HumanReadableExportData human) {
		return new ExportSpecs(VCDATA_ID, format, new VariableSpecs(new String[] {"Ca", "IP3"}, ExportEnums.VariableMode.VARIABLE_MULTI),
				new TimeSpecs(1, 3, new double[] {0.0, 2.5, 5.0, 7.5, 10.0}, ExportEnums.TimeMode.TIME_RANGE), geometry, specs,
				"sim one", "app one", human);
	}

	static DisplayPreferences prefs() {
		return new DisplayPreferences("Blue-Green-Red", new Range(0.0, 12.5), new int[] {0xff0000, 0x00ff00}, false, true);
	}

	static VCellApiRpcBody envelope(String method, Object[] args) throws Exception {
		VCellApiRpcRequest request = new VCellApiRpcRequest(USER.getName(), VCellApiRpcBody.RpcDestination.DataRequestQueue, method, args);
		Field ts = VCellApiRpcRequest.class.getDeclaredField("requestTimestampMS"); // set from the clock; fix it
		ts.setAccessible(true);
		ts.set(request, TIMESTAMP);
		return new VCellApiRpcBody(VCellApiRpcBody.RpcDestination.DataRequestQueue, request, true, 120000, null, null);
	}

	// ---------------------------------------------------------------- helpers

	static double[] ramp(int n, double start, double step) {
		double[] d = new double[n];
		for (int i = 0; i < n; i++) d[i] = start + step * i;
		return d;
	}

	static double[][] grid(int rows, int cols, double base) {
		double[][] g = new double[rows][cols];
		for (int r = 0; r < rows; r++) for (int c = 0; c < cols; c++) g[r][c] = base + r + 0.25 * c;
		return g;
	}

	static BitSet bits(int size, int... set) {
		BitSet b = new BitSet(size);
		for (int i : set) b.set(i);
		return b;
	}

	/** An input file of the builders (mesh files), copied from the test classpath to a temporary file. */
	static File input(String name) throws IOException {
		String resource = RpcWireSamplesTest.DIR + "sample-inputs/" + name;
		try (InputStream in = RpcWireSamples.class.getClassLoader().getResourceAsStream(resource)) {
			if (in == null) throw new IllegalStateException("missing test resource " + resource);
			Path dir = Files.createTempDirectory("rpcwire-input");
			Path f = dir.resolve(name);
			Files.copy(in, f, StandardCopyOption.REPLACE_EXISTING);
			f.toFile().deleteOnExit();
			dir.toFile().deleteOnExit();
			return f.toFile();
		}
	}
}
