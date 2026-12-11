package cbit.vcell.client.data;

import cbit.vcell.client.ClientSimManager;
import cbit.vcell.simdata.Cachetable;
import cbit.vcell.simdata.ClientPDEDataContext;
import cbit.vcell.simdata.DataOperation;
import cbit.vcell.simdata.DataSetControllerImpl;
import cbit.vcell.simdata.LocalDataSetController;
import cbit.vcell.simdata.OutputContext;
import cbit.vcell.simdata.PDEDataManager;
import cbit.vcell.simdata.VCDataManager;
import cbit.vcell.solver.AnnotatedFunction;
import cbit.vcell.solver.VCSimulationIdentifier;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.vcell.util.DataAccessException;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.User;

import java.io.File;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Comparator;
import java.util.stream.Stream;

/**
 * The results viewer's 'all times' range over a MovingBoundary result, which has no post-processing output
 * ({@code SimID_*_.hdf5}). {@code PDEDataViewer.calcAutoAllTimes} asks for the post-processing info through
 * {@link DataProcessingResultsPanel#getDataProcessingOutputInfo}; a null answer takes it to {@code errorAutoAllTimes},
 * which turns 'all times' off with a "has no PostProcessing Data" warning. Since 7.5.0.109 the request failed instead
 * ("Failed to open file ... Is it a HDF5 file?"). The data is read through the desktop's own stack
 * ({@link ClientPDEDataContext} over {@link VCDataManager} over {@link DataSetControllerImpl}); only the RPC hop is
 * missing. The fixture is the one {@code FieldViewerServerMovingBoundaryLocalRunTest} uses.
 */
@Tag("Fast")
public class AllTimesNoPostProcessingTest {

	private static final String SIM = "1737498523";
	private static final String[] FILES = { "SimID_1737498523_0_.h5", "SimID_1737498523_0_.log", "SimID_1737498523_0_.functions" };

	private Path root;
	private ClientPDEDataContext context;

	@BeforeEach
	public void setup() throws Exception {
		root = Files.createTempDirectory("AllTimesNoPostProcessingTest_");
		Path simDir = Files.createDirectories(root.resolve(User.tempUser.getName()));
		for (String name : FILES) {
			try (InputStream in = getClass().getResourceAsStream("/org/vcell/client/viz/mb/" + name)) {
				Assertions.assertNotNull(in, name);
				Files.copy(in, simDir.resolve(name), StandardCopyOption.REPLACE_EXISTING);
			}
		}
		DataSetControllerImpl controller = new DataSetControllerImpl(
				new Cachetable(10 * Cachetable.minute, 100_000_000L), root.toFile(), null);
		LocalDataSetController local = new LocalDataSetController(null, controller, null, User.tempUser);
		VCDataManager dataManager = new VCDataManager(() -> local);
		ClientSimManager.LocalVCSimulationDataIdentifier vcdID = new ClientSimManager.LocalVCSimulationDataIdentifier(
				new VCSimulationIdentifier(new KeyValue(SIM), User.tempUser), 0, simDir.toFile());
		PDEDataManager pdeDataManager = new PDEDataManager(new OutputContext(new AnnotatedFunction[0]), dataManager, vcdID);
		context = new ClientPDEDataContext(pdeDataManager);
	}

	@AfterEach
	public void teardown() throws Exception {
		try (Stream<Path> walk = Files.walk(root)) {
			walk.sorted(Comparator.reverseOrder()).map(Path::toFile).forEach(File::delete);
		}
	}

	@Test
	public void movingBoundaryResult_hasNoPostProcessingInfo() throws Exception {
		Assertions.assertTrue(context.getTimePoints().length > 1, "the result itself is readable");
		Assertions.assertNull(DataProcessingResultsPanel.getDataProcessingOutputInfo(context),
				"no post-processing output: 'all times' falls back to the no-post-processing warning");
	}

	@Test
	public void movingBoundaryResult_postProcessingValuesAreAClearError() {
		DataOperation valuesOp = new DataOperation.DataProcessingOutputDataValuesOP(context.getVCDataIdentifier(), "C_max",
				DataOperation.DataProcessingOutputDataValuesOP.TimePointHelper.createAllTimeTimePointHelper(),
				DataOperation.DataProcessingOutputDataValuesOP.DataIndexHelper.createAllDataIndexesDataIndexHelper(),
				context.getDataManager().getOutputContext(), null);
		DataAccessException e = Assertions.assertThrows(DataAccessException.class, () -> context.doDataOperation(valuesOp));
		Assertions.assertTrue(e.getMessage().contains("has no post-processing output"), e.getMessage());
	}
}
