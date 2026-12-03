package cbit.vcell.simdata;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Locale;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.parallel.Isolated;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.User;

import cbit.vcell.solver.AnnotatedFunction;
import cbit.vcell.solver.VCSimulationDataIdentifier;
import cbit.vcell.solver.VCSimulationIdentifier;

/**
 * Round 9, 6: the names of simulation data files and HDF5 datasets are built with {@code Locale.ROOT}. With the
 * default-locale {@code String.format}, a JVM whose locale writes digits other than ASCII (here Thai digits,
 * {@code th-TH-u-nu-thai}) looked for {@code time๐๐๐๐๐๐} instead of {@code time000000} and could not read its own
 * results. Isolated: it changes the JVM's default locale (restored in {@code finally}).
 */
@Tag("Fast")
@Isolated
public class LocaleIndependentFileNamesTest {

    private static final Locale THAI_DIGITS = Locale.forLanguageTag("th-TH-u-nu-thai");
    private static final User OWNER = new User("schaff", new KeyValue("17"));
    private static final String CHOMBO_SIM = "104116603";
    private static final String[] CHOMBO_SUFFIXES = {".functions", ".fvinput", ".hdf5", ".log", ".mesh.hdf5",
            "00.hdf5.zip", "000000_subdomain1_vol0.hdf5", "000050_subdomain1_vol0.hdf5", "000100_subdomain1_vol0.hdf5",
            "_0.simtask.xml"};

    @TempDir
    Path root;

    private interface Body {
        void run() throws Exception;
    }

    private static void inThaiDigits(Body body) throws Exception {
        Locale saved = Locale.getDefault();
        Locale savedFormat = Locale.getDefault(Locale.Category.FORMAT);
        try {
            Locale.setDefault(THAI_DIGITS);
            assertFalse(String.format("%06d", 7).matches("[0-9]+"),
                    "negative control: this locale's default formatting does not write ASCII digits");
            body.run();
        } finally {
            Locale.setDefault(saved);
            Locale.setDefault(Locale.Category.FORMAT, savedFormat);
        }
    }

    private static void copy(String resource, Path target) throws Exception {
        try (InputStream in = LocaleIndependentFileNamesTest.class.getResourceAsStream(resource)) {
            assertTrue(in != null, "test resource " + resource);
            Files.copy(in, target, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    @Test
    public void postProcessingIsReadInALocaleWithoutAsciiDigits() throws Exception {
        Path file = root.resolve("SimID_946368938_0_.hdf5");
        copy("/cbit/vcell/simdata/SimID_946368938_0_.hdf5", file);
        inThaiDigits(() -> {
            Hdf5PostProcessor.PostProcessing postProcessing = new Hdf5PostProcessor.PostProcessing(file);
            postProcessing.read();
            double[] stats = postProcessing.readVariableData(postProcessing.getVariables().get(0));
            assertEquals(postProcessing.times.length, stats.length);
            double[][][] image = postProcessing.readImageData(postProcessing.imageMetadata.get(0), 4);
            assertEquals(71, image[0].length);
        });
    }

    @Test
    public void aChomboDatasetIsReadInALocaleWithoutAsciiDigits() throws Exception {
        Path user = Files.createDirectories(root.resolve(OWNER.getName()));
        for (String suffix : CHOMBO_SUFFIXES) {
            String name = "SimID_" + CHOMBO_SIM + "_0_" + suffix;
            copy("/org/vcell/vis/chombo/" + name, user.resolve(name));
        }
        VCSimulationDataIdentifier id = new VCSimulationDataIdentifier(
                new VCSimulationIdentifier(new KeyValue(CHOMBO_SIM), OWNER), 0);
        inThaiDigits(() -> {
            DataSetControllerImpl controller = new DataSetControllerImpl(new Cachetable(Cachetable.minute, 1_000_000L),
                    root.toFile(), root.toFile(), false);
            OutputContext none = new OutputContext(new AnnotatedFunction[0]);
            VCData data = controller.getVCData(id);
            double time = data.getDataTimes()[0];
            double[] values = data.getSimDataBlock(none, "RanC_nuc", time).getData();
            assertTrue(values.length > 0, "the Chombo feature file of the first time was found and read");
        });
    }

    @Test
    public void dataFileNamesAreAscii() throws Exception {
        inThaiDigits(() -> {
            String smoldyn = SimulationData.createCanonicalSmoldynOutputFileName(new KeyValue("123"), 0, 7);
            assertTrue(smoldyn.endsWith("_007" + SimDataConstants.SMOLDYN_OUTPUT_FILE_EXTENSION), smoldyn);
            assertTrue(smoldyn.chars().allMatch(c -> c < 128), smoldyn);
        });
    }
}
