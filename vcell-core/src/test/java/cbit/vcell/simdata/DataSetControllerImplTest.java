package cbit.vcell.simdata;

import cbit.vcell.resource.PropertyLoader;
import org.junit.jupiter.api.parallel.ResourceLock;
import cbit.vcell.simdata.DataOperationResults.DataProcessingOutputInfo;
import cbit.vcell.solver.AnnotatedFunction;
import cbit.vcell.solver.VCSimulationDataIdentifier;
import cbit.vcell.solver.VCSimulationIdentifier;
import org.junit.jupiter.api.*;
import org.vcell.util.DataAccessException;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.User;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Arrays;
import java.util.Comparator;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;

@Tag("Fast")
@ResourceLock("vcellGlobalConfig") // sets vcell.installDir, which other Fast tests set and clear
public class DataSetControllerImplTest {
	DataSetControllerImpl dsc = null;
	VCSimulationDataIdentifier vcDataIdentifier = null;
	OutputContext outputContext = new OutputContext(new AnnotatedFunction[] {});

	@BeforeEach
	public void setUp() throws Exception {
		PropertyLoader.setProperty(PropertyLoader.installationRoot, new File("../").getAbsolutePath());
		String message = "installation directory is "+PropertyLoader.getRequiredProperty(PropertyLoader.installationRoot);

		Cachetable cachetable = new Cachetable(2000,1000000L);
		File resourcesDirectory = new File("src/test/resources/simdata");
		File primarydir = resourcesDirectory;
		File secondarydir = resourcesDirectory;
		KeyValue simKey = new KeyValue("1771409053");
		VCSimulationIdentifier vcSimId = new VCSimulationIdentifier(simKey, User.tempUser);
		vcDataIdentifier = new VCSimulationDataIdentifier(vcSimId, 0);
		dsc = new DataSetControllerImpl(cachetable, primarydir, secondarydir);
	}

	@AfterEach
	public void tearDown() {
	}

	@Test
	public void testDoDataOperation() throws DataAccessException {
		boolean bIncludeStartValuesInfo = true;
		DataOperation dataOperation = new DataOperation.DataProcessingOutputInfoOP(vcDataIdentifier,bIncludeStartValuesInfo, outputContext);
		DataProcessingOutputInfo results = (DataProcessingOutputInfo)dsc.doDataOperation(dataOperation);
		String[] varNames = results.getVariableNames();
		String[] expectedVarNames = {
				"C_cyt_average", "C_cyt_total", "C_cyt_min", "C_cyt_max", "Ran_cyt_average", 
				"Ran_cyt_total", "Ran_cyt_min", "Ran_cyt_max", "RanC_cyt_average", "RanC_cyt_total", 
				"RanC_cyt_min", "RanC_cyt_max", "RanC_nuc_average", "RanC_nuc_total", "RanC_nuc_min", 
				"RanC_nuc_max", "s2_average", "s2_total", "s2_min", "s2_max"};
		String[] expectedUnits = { 
				"uM", "molecules", "uM", "uM", "uM", 
				"molecules", "uM", "uM", "uM", "molecules", 
				"uM", "uM", "uM", "molecules", "uM", "uM", 
				"molecules.um-2", "molecules", "uM", "uM"};
		double[] expectedTimePoints = {0.0, 0.5, 1.0};
		double[] expectedStatistics_RanC_cyt_max = {8.9, 3.5890337679723476, 3.057119332620108};

		assertArrayEquals(varNames,expectedVarNames);
		assertArrayEquals(expectedTimePoints, results.getVariableTimePoints(), 1e-8);
		for (int i = 0; i<expectedVarNames.length; i++){
            Assertions.assertEquals(results.getVariableUnits(expectedVarNames[i]), expectedUnits[i]);
		}
		assertArrayEquals(expectedStatistics_RanC_cyt_max, results.getVariableStatValues().get("RanC_cyt_max"), 1e-8);
	}
	
	@Test
	public void testGetDataIdentifiers() throws DataAccessException, IOException {
		DataIdentifier[] dataIdentifiers = dsc.getDataIdentifiers(outputContext, vcDataIdentifier);
		String[] varNames = Arrays.stream(dataIdentifiers)
				.map(DataIdentifier::getName)
				.toList().toArray(new String[0]);
		String[] expectedVarNames = { 
				"C_cyt","Ran_cyt","RanC_cyt","RanC_nuc","s2",
				"vcRegionVolume","vcRegionArea","vcRegionVolume_subdomain1","vcRegionVolume_subdomain0","J_flux0",
				"J_r0","KFlux_nm_cyt","KFlux_nm_nuc","RanC_cyt_init_uM","Size_cyt",
				"Size_EC","Size_nm","Size_nuc","Size_pm","sobj_subdomain11_subdomain00_size",
				"vobj_subdomain00_size","vobj_subdomain11_size" };
		assertArrayEquals(expectedVarNames, varNames);
	}

	/**
	 * A copy of the finite volume fixture in its own data directory, so a test can remove or replace its
	 * post-processing file ({@code SimID_1771409053_0_.hdf5}).
	 */
	private Path copyFixture() throws IOException {
		Path root = Files.createTempDirectory("DataSetControllerImplTest_");
		Path userDir = Files.createDirectories(root.resolve(User.tempUser.getName()));
		try (Stream<Path> files = Files.list(new File("src/test/resources/simdata/temp").toPath())) {
			for (Path f : files.filter(f -> f.getFileName().toString().startsWith("SimID_1771409053_0_")).toList()) {
				Files.copy(f, userDir.resolve(f.getFileName()), StandardCopyOption.REPLACE_EXISTING);
			}
		}
		return root;
	}

	private static void delete(Path root) throws IOException {
		try (Stream<Path> walk = Files.walk(root)) {
			walk.sorted(Comparator.reverseOrder()).map(Path::toFile).forEach(File::delete);
		}
	}

	@Test
	public void noPostProcessingFile_infoIsNull_valuesAreAClearError() throws Exception {
		// MovingBoundary, FEniCSx and spatial Smoldyn runs write no post-processing file. The info request
		// answers null ("none"), which the desktop's 'all times' range and post-processing tabs expect;
		// since 7.5.0.109 it failed with jhdf's "Failed to open file ... Is it a HDF5 file?".
		Path root = copyFixture();
		try {
			Path pp = root.resolve(User.tempUser.getName()).resolve("SimID_1771409053_0_.hdf5");
			Files.delete(pp);
			DataSetControllerImpl controller = new DataSetControllerImpl(new Cachetable(2000, 1000000L), root.toFile(), root.toFile());
			Assertions.assertNull(controller.doDataOperation(new DataOperation.DataProcessingOutputInfoOP(vcDataIdentifier, true, outputContext)));

			DataOperation valuesOp = new DataOperation.DataProcessingOutputDataValuesOP(vcDataIdentifier, "RanC_cyt_max",
					DataOperation.DataProcessingOutputDataValuesOP.TimePointHelper.createAllTimeTimePointHelper(),
					DataOperation.DataProcessingOutputDataValuesOP.DataIndexHelper.createAllDataIndexesDataIndexHelper(),
					outputContext, null);
			DataAccessException e = Assertions.assertThrows(DataAccessException.class, () -> controller.doDataOperation(valuesOp));
			Assertions.assertTrue(e.getMessage().contains("has no post-processing output"), e.getMessage());
			Assertions.assertFalse(e.getMessage().contains("Is it a HDF5 file"), e.getMessage());
		} finally {
			delete(root);
		}
	}

	@Test
	public void unreadablePostProcessingFile_isStillAnError() throws Exception {
		// negative control: only a missing file means "no post-processing output"; a damaged one is still reported
		Path root = copyFixture();
		try {
			Path pp = root.resolve(User.tempUser.getName()).resolve("SimID_1771409053_0_.hdf5");
			Files.writeString(pp, "not an HDF5 file");
			DataSetControllerImpl controller = new DataSetControllerImpl(new Cachetable(2000, 1000000L), root.toFile(), root.toFile());
			Assertions.assertThrows(DataAccessException.class,
					() -> controller.doDataOperation(new DataOperation.DataProcessingOutputInfoOP(vcDataIdentifier, true, outputContext)));
		} finally {
			delete(root);
		}
	}

	/**
	 * The finite volume run fv3d_1003 (two post-processing images, fluor and projectionZ, and 20 statistics over 3
	 * times) in its own data directory, its post-processing file replaced, when {@code withoutStatisticValues}, by a copy
	 * whose {@code /PostProcessing/VariableStatistics/timeNNNNNN} datasets are removed (the group and its attributes, the
	 * statistics' names and units, are kept; the times and images are identical): a read of any statistic's values fails.
	 */
	private static Path copyFv3d(boolean withoutStatisticValues) throws IOException {
		Path root = Files.createTempDirectory("DataSetControllerImplTest_fv3d_");
		Path userDir = Files.createDirectories(root.resolve(User.tempUser.getName()));
		try (Stream<Path> files = Files.list(new File("src/test/resources/cbit/vcell/simdata/fields/fv3d_1003").toPath())) {
			for (Path f : files.toList()) {
				Files.copy(f, userDir.resolve(f.getFileName()), StandardCopyOption.REPLACE_EXISTING);
			}
		}
		if (withoutStatisticValues) {
			Files.copy(new File("src/test/resources/cbit/vcell/simdata/fv3d_1003_postprocessing_without_statistic_values.hdf5").toPath(),
					userDir.resolve("SimID_1003_0_.hdf5"), StandardCopyOption.REPLACE_EXISTING);
		}
		return root;
	}

	/**
	 * A dataset's variables (RPC D1 {@code getDataIdentifiers}, also API v2's dataset info) list its post-processing
	 * images from the post-processing file's catalogue, without reading a statistic's values: reading them opened one
	 * dataset per post-processing time, minutes and most of the heap for a run of ~16k times. Negative control: RPC's
	 * post-processing info, which carries the values, fails on the same file.
	 */
	@Test
	public void dataIdentifiersReadNoStatisticValues() throws Exception {
		Path intact = copyFv3d(false);
		Path stripped = copyFv3d(true);
		try {
			VCSimulationDataIdentifier id = new VCSimulationDataIdentifier(
					new VCSimulationIdentifier(new KeyValue("1003"), User.tempUser), 0);
			DataSetControllerImpl withValues = new DataSetControllerImpl(new Cachetable(2000, 1000000L), intact.toFile(), intact.toFile());
			DataSetControllerImpl withoutValues = new DataSetControllerImpl(new Cachetable(2000, 1000000L), stripped.toFile(), stripped.toFile());

			DataIdentifier[] expected = withValues.getDataIdentifiers(outputContext, id);
			DataIdentifier[] actual = withoutValues.getDataIdentifiers(outputContext, id);
			assertArrayEquals(Arrays.stream(expected).map(d -> d.getName() + ":" + d.getVariableType()).toArray(),
					Arrays.stream(actual).map(d -> d.getName() + ":" + d.getVariableType()).toArray());
			Assertions.assertEquals(java.util.Set.of("fluor", "projectionZ"), Arrays.stream(actual)
					.filter(d -> d.getVariableType().equals(cbit.vcell.math.VariableType.POSTPROCESSING))
					.map(DataIdentifier::getName).collect(java.util.stream.Collectors.toSet()));

			// the catalogue without values is RPC's info, values aside
			DataProcessingOutputInfo full = (DataProcessingOutputInfo) withValues.doDataOperation(
					new DataOperation.DataProcessingOutputInfoOP(id, true, outputContext));
			DataProcessingOutputInfo catalogue = withoutValues.getDataProcessingOutputInfo(
					new DataOperation.DataProcessingOutputInfoOP(id, false, outputContext), false);
			Assertions.assertNull(catalogue.getVariableStatValues());
			Assertions.assertEquals(20, full.getVariableStatValues().size());
			assertArrayEquals(full.getVariableNames(), catalogue.getVariableNames());
			assertArrayEquals(full.getVariableUnitsAsStored(), catalogue.getVariableUnitsAsStored());
			assertArrayEquals(full.getVariableTimePoints(), catalogue.getVariableTimePoints(), 0);
			for (String name : full.getVariableNames()) {
				Assertions.assertEquals(full.getPostProcessDataType(name), catalogue.getPostProcessDataType(name), name);
				Assertions.assertEquals(String.valueOf(full.getVariableISize(name)), String.valueOf(catalogue.getVariableISize(name)), name);
				Assertions.assertEquals(String.valueOf(full.getVariableOrigin(name)), String.valueOf(catalogue.getVariableOrigin(name)), name);
				Assertions.assertEquals(String.valueOf(full.getVariableExtent(name)), String.valueOf(catalogue.getVariableExtent(name)), name);
			}

			// an image's values and time series read no statistic either
			double last = full.getVariableTimePoints()[2];
			DataOperation values = new DataOperation.DataProcessingOutputDataValuesOP(id, "fluor",
					DataOperation.DataProcessingOutputDataValuesOP.TimePointHelper.createSingleTimeTimePointHelper(last),
					DataOperation.DataProcessingOutputDataValuesOP.DataIndexHelper.createAllDataIndexesDataIndexHelper(), outputContext, null);
			assertArrayEquals(((DataOperationResults.DataProcessingOutputDataValues) withValues.doDataOperation(values)).getDataValues()[0],
					((DataOperationResults.DataProcessingOutputDataValues) withoutValues.doDataOperation(values)).getDataValues()[0], 0);
			org.vcell.util.document.TimeSeriesJobSpec spec = new org.vcell.util.document.TimeSeriesJobSpec(new String[] {"fluor"},
					new int[][] {{0, 17, 1234}}, null, 0.0, 1, last, null);
			DataOperation series = new DataOperation.DataProcessingOutputTimeSeriesOP(id, spec, outputContext, full.getVariableTimePoints());
			assertArrayEquals(fluorSeries(withValues.doDataOperation(series)), fluorSeries(withoutValues.doDataOperation(series)));

			// negative control: RPC's info reads every statistic's values whatever the flag, and they are not there
			for (boolean flag : new boolean[] {true, false}) {
				Assertions.assertThrows(DataAccessException.class, () -> withoutValues.doDataOperation(
						new DataOperation.DataProcessingOutputInfoOP(id, flag, outputContext)), "flag " + flag);
			}
		} finally {
			delete(intact);
			delete(stripped);
		}
	}

	/**
	 * Soak 2026-12-18: a time series of no variables (the Time Plot window with every Y-axis variable deselected) is
	 * refused with a clear message, not an ArrayIndexOutOfBoundsException from getVariableNames()[0]. Negative control:
	 * the same series of one variable is read.
	 */
	@Test
	public void aTimeSeriesOfNoVariablesIsRefusedClearly() throws DataAccessException {
		org.vcell.util.document.TimeSeriesJobSpec none = new org.vcell.util.document.TimeSeriesJobSpec(new String[0],
				new int[0][], null, 0.0, 1, 1.0, null);
		DataAccessException e = Assertions.assertThrows(DataAccessException.class,
				() -> dsc.getTimeSeriesValues(outputContext, vcDataIdentifier, none));
		Assertions.assertEquals(DataSetControllerImpl.NO_TIME_SERIES_VARIABLES, e.getMessage());

		org.vcell.util.document.TimeSeriesJobSpec one = new org.vcell.util.document.TimeSeriesJobSpec(new String[] {"C_cyt"},
				new int[][] {{0}}, null, 0.0, 1, 1.0, null);
		Assertions.assertNotNull(dsc.getTimeSeriesValues(outputContext, vcDataIdentifier, one), "control: one variable is read");
	}

	private static double[][] fluorSeries(DataOperationResults r) {
		return ((org.vcell.util.document.TSJobResultsNoStats) ((DataOperationResults.DataProcessingOutputTimeSeriesValues) r)
				.getTimeSeriesJobResults()).getTimesAndValuesForVariable("fluor");
	}
}
