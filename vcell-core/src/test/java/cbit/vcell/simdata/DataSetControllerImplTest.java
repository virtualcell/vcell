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
}
