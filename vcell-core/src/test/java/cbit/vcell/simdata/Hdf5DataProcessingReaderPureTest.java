package cbit.vcell.simdata;

import cbit.vcell.simdata.DataOperation.DataProcessingOutputDataValuesOP.DataIndexHelper;
import cbit.vcell.simdata.DataOperation.DataProcessingOutputDataValuesOP.TimePointHelper;
import com.google.common.io.Files;
import com.google.common.io.Resources;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.vcell.util.document.TSJobResultsNoStats;
import org.vcell.util.document.TimeSeriesJobSpec;

import java.io.File;
import java.io.IOException;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The post-processing reader's time series (RPC {@code doDataOperation}'s {@code DataProcessingOutputTimeSeriesOP}) over a
 * window that does not start at the first post-processing time, or with a step other than 1
 * (docs/api-v2-exports-postprocessing-design.md §3.4). Before the fix, the values were stored at the index into all
 * post-processing times in an array sized to the window: wrong columns, or {@code ArrayIndexOutOfBoundsException}.
 * The expected values are each selected time's whole image, read with {@code DataProcessingOutputDataValuesOP}.
 */
@Tag("Fast")
public class Hdf5DataProcessingReaderPureTest {

    // SimID_946368938: post-processing times 0, 0.25, 0.5, 0.75, 1.0 and one image variable, "fluor"
    static File file;

    @BeforeAll
    public static void setUp() throws IOException {
        file = File.createTempFile("SimID_946368938_0_", ".hdf5");
        Resources.asByteSource(Resources.getResource("cbit/vcell/simdata/SimID_946368938_0_.hdf5")).copyTo(Files.asByteSink(file));
    }

    @AfterAll
    public static void tearDown() {
        //noinspection ResultOfMethodCallIgnored
        file.delete();
    }

    @ParameterizedTest(name = "[{0}, {1}] step {2}")
    @CsvSource({
            "0.0, 1.0, 1, '0,1,2,3,4'",    // the whole window: what the reader always answered correctly
            "0.25, 0.75, 1, '1,2,3'",      // a window not starting at the first time
            "0.0, 1.0, 2, '0,2,4'",        // step 2
            "0.25, 1.0, 2, '1,3'",         // both
            "0.5, 0.5, 1, '2'",            // one time
            "0.25, 1.0, 0, '1'",           // step 0: the start time only, as DataSetControllerImpl answers (looped forever)
    })
    public void timeSeriesOverAWindowHoldsEachSelectedTimesValues(double start, double end, int step, String expectedTimeIndices)
            throws Exception {
        Hdf5DataProcessingReaderPure reader = new Hdf5DataProcessingReaderPure();
        double[] allTimes = reader.getDataProcessingOutput(new DataOperation.DataProcessingOutputInfoOP(null, false, null), file)
                .getVariableTimePoints();
        int[] timeIndices = java.util.Arrays.stream(expectedTimeIndices.split(",")).mapToInt(Integer::parseInt).toArray();
        int[] pixels = {0, 17, 1234};

        TimeSeriesJobSpec spec = new TimeSeriesJobSpec(new String[] {"fluor"}, new int[][] {pixels}, null, start, step, end, null);
        TSJobResultsNoStats results = (TSJobResultsNoStats) reader.getDataProcessingOutput(
                new DataOperation.DataProcessingOutputTimeSeriesOP(null, spec, null, allTimes), file).getTimeSeriesJobResults();

        double[] expectedTimes = java.util.Arrays.stream(timeIndices).mapToDouble(i -> allTimes[i]).toArray();
        assertArrayEquals(expectedTimes, results.getTimes());
        double[][] values = results.getTimesAndValuesForVariable("fluor");
        assertEquals(1 + pixels.length, values.length);
        assertArrayEquals(expectedTimes, values[0]);
        for (int t = 0; t < timeIndices.length; t++) {
            double[] image = reader.getDataProcessingOutput(new DataOperation.DataProcessingOutputDataValuesOP(null, "fluor",
                    TimePointHelper.createSingleTimeTimePointHelper(allTimes[timeIndices[t]]),
                    DataIndexHelper.createAllDataIndexesDataIndexHelper(), null, null), file).getDataValues()[0];
            for (int p = 0; p < pixels.length; p++) {
                assertEquals(Double.doubleToRawLongBits(image[pixels[p]]), Double.doubleToRawLongBits(values[1 + p][t]),
                        "pixel " + pixels[p] + " at time " + allTimes[timeIndices[t]]);
            }
        }
        // the pixels must not all be zero at every selected time, or the comparison above proves nothing
        double sum = 0;
        for (int p = 0; p < pixels.length; p++) for (double v : values[1 + p]) sum += Math.abs(v);
        if (timeIndices[timeIndices.length - 1] > 0) org.junit.jupiter.api.Assertions.assertTrue(sum > 0, "all selected values are zero");
    }
    /**
     * Variables with different numbers of pixel indices (the reader sized every variable's rows by the first one's: a
     * later variable with more indices threw, one with fewer got trailing rows of zeros). fv3d_1003: images "fluor" and
     * "projectionZ", times 0, 0.1, 0.2.
     */
    @ParameterizedTest(name = "fluor {0} indices, projectionZ {1}")
    @CsvSource({"1, 3", "3, 1", "2, 2"})
    public void eachVariableHasRowsForItsOwnIndices(int fluorCount, int projectionCount) throws Exception {
        File fv3d = File.createTempFile("SimID_1003_0_", ".hdf5");
        try {
            Resources.asByteSource(Resources.getResource("cbit/vcell/simdata/fields/fv3d_1003/SimID_1003_0_.hdf5"))
                    .copyTo(Files.asByteSink(fv3d));
            int[] all = {2520, 2600, 4000};
            int[][] indices = {java.util.Arrays.copyOf(all, fluorCount), java.util.Arrays.copyOfRange(all, 3 - projectionCount, 3)};
            String[] names = {"fluor", "projectionZ"};
            Hdf5DataProcessingReaderPure reader = new Hdf5DataProcessingReaderPure();
            TimeSeriesJobSpec spec = new TimeSeriesJobSpec(names, indices, null, 0.0, 1, 0.2, null);
            TSJobResultsNoStats results = (TSJobResultsNoStats) reader.getDataProcessingOutput(
                    new DataOperation.DataProcessingOutputTimeSeriesOP(null, spec, null, new double[] {0.0, 0.1, 0.2}), fv3d)
                    .getTimeSeriesJobResults();
            double[] times = {0.0, 0.1, 0.2};
            for (int v = 0; v < names.length; v++) {
                double[][] values = results.getTimesAndValues(v);
                assertEquals(1 + indices[v].length, values.length, names[v] + " rows");
                for (int t = 0; t < times.length; t++) {
                    double[] image = reader.getDataProcessingOutput(new DataOperation.DataProcessingOutputDataValuesOP(null, names[v],
                            TimePointHelper.createSingleTimeTimePointHelper(times[t]),
                            DataIndexHelper.createAllDataIndexesDataIndexHelper(), null, null), fv3d).getDataValues()[0];
                    for (int i = 0; i < indices[v].length; i++) {
                        assertEquals(Double.doubleToRawLongBits(image[indices[v][i]]), Double.doubleToRawLongBits(values[1 + i][t]),
                                names[v] + "[" + indices[v][i] + "] at " + times[t]);
                    }
                }
            }
        } finally {
            //noinspection ResultOfMethodCallIgnored
            fv3d.delete();
        }
    }

    /**
     * LoadFRAPData (VirtualFRAP's import of a VCell simulation's post-processing) and FrapDataUtils ask for every time
     * with an all-times helper; the rewritten reader asked that helper for its time points and failed ("Call
     * isAllTimePoints or isSpecificTimePoints before using this method"). Every time is answered, in order, each the
     * image the same time asked for alone answers.
     */
    @Test
    public void anAllTimesRequestAnswersEveryTime() throws Exception {
        Hdf5DataProcessingReaderPure reader = new Hdf5DataProcessingReaderPure();
        double[][] all = reader.getDataProcessingOutput(new DataOperation.DataProcessingOutputDataValuesOP(null, "fluor",
                TimePointHelper.createAllTimeTimePointHelper(), DataIndexHelper.createAllDataIndexesDataIndexHelper(), null,
                null), file).getDataValues();
        double[] times = {0, 0.25, 0.5, 0.75, 1.0};
        assertEquals(times.length, all.length);
        for (int t = 0; t < times.length; t++) {
            assertArrayEquals(image(file, "fluor", times[t]), all[t], "t=" + times[t]);
        }
    }

    /**
     * The index helpers, as the reader answered before its rewrite (Hdf5DataProcessingReaderNative): one z slice (x
     * fastest, then y), or the values at the given indexes; LoadFRAPData asks for a slice and treats the answer as that
     * slice. A 3D image (SimID_868220316's "fluor", 5 x 5 x 5) so that a slice is not the whole image.
     */
    @Test
    public void aSliceOrSpecificIndexesAreThoseValuesOfTheImage() throws Exception {
        File fv3d = File.createTempFile("SimID_868220316_0_", ".hdf5");
        try {
            Resources.asByteSource(Resources.getResource("simdata/n5/ezequiel23/SimID_868220316_0_.hdf5"))
                    .copyTo(Files.asByteSink(fv3d));
            Hdf5DataProcessingReaderPure reader = new Hdf5DataProcessingReaderPure();
            DataOperationResults.DataProcessingOutputInfo info = reader.getDataProcessingOutput(
                    new DataOperation.DataProcessingOutputInfoOP(null, false, null), fv3d);
            org.vcell.util.ISize size = info.getVariableISize("fluor");
            int xy = size.getX() * size.getY();
            assertTrue(size.getZ() > 1, "a 3D image: " + size);
            double time = info.getVariableTimePoints()[info.getVariableTimePoints().length - 1];
            double[] whole = image(fv3d, "fluor", time);
            for (int z : new int[] {0, size.getZ() - 1}) {
                double[] slice = reader.getDataProcessingOutput(new DataOperation.DataProcessingOutputDataValuesOP(null,
                        "fluor", TimePointHelper.createSingleTimeTimePointHelper(time),
                        DataIndexHelper.createSliceDataIndexHelper(z), null, null), fv3d).getDataValues()[0];
                assertArrayEquals(java.util.Arrays.copyOfRange(whole, z * xy, (z + 1) * xy), slice, "slice " + z);
            }
            int[] indexes = {124, 0, 62};
            double[] specific = reader.getDataProcessingOutput(new DataOperation.DataProcessingOutputDataValuesOP(null,
                    "fluor", TimePointHelper.createSingleTimeTimePointHelper(time),
                    DataIndexHelper.createSpecificDataIndexHelper(indexes), null, null), fv3d).getDataValues()[0];
            assertArrayEquals(new double[] {whole[124], whole[0], whole[62]}, specific);
            // the negative control: slices differ, so a slice is not the whole image's first plane by accident
            assertTrue(!java.util.Arrays.equals(java.util.Arrays.copyOfRange(whole, 0, xy),
                    java.util.Arrays.copyOfRange(whole, (size.getZ() - 1) * xy, size.getZ() * xy)), "the slices differ");
        } finally {
            //noinspection ResultOfMethodCallIgnored
            fv3d.delete();
        }
    }

    /**
     * A 3D image whose sides all differ, written as the solver writes it (GaussianConvolutionDataGenerator: dimensions
     * (ny, nx, nz), the buffer x fastest, then y, then z): plane z is values [z nx ny, (z + 1) nx ny). Each value is its
     * own position in the buffer, so a plane cut from the wrong sides (nx nz) is caught; the info's size is (nx, ny, nz),
     * not with x and y swapped.
     */
    @Test
    public void aSliceOfAnImageWithUnequalSidesIsOneXYPlane() throws Exception {
        int nx = 4, ny = 3, nz = 2;
        File f = File.createTempFile("SimID_1_0_", ".hdf5");
        try {
            try (io.jhdf.WritableHdfFile out = io.jhdf.HdfFile.write(f.toPath())) {
                io.jhdf.api.WritableGroup pp = out.putGroup("PostProcessing");
                pp.putDataset("Times", new double[] {0.0});
                io.jhdf.api.WritableGroup stats = pp.putGroup("VariableStatistics");
                stats.putAttribute("comp_0_name", "fluor_average");
                stats.putAttribute("comp_0_unit", "uM");
                stats.putDataset("time000000", new double[] {1.0});
                double[][][] buffer = new double[ny][nx][nz];
                for (int a = 0, n = 0; a < ny; a++) {
                    for (int b = 0; b < nx; b++) {
                        for (int c = 0; c < nz; c++) {
                            buffer[a][b][c] = n++;
                        }
                    }
                }
                withExtentAndOrigin(pp.putGroup("fluor")).putDataset("time000000", buffer);
            }
            Hdf5DataProcessingReaderPure reader = new Hdf5DataProcessingReaderPure();
            // the info's size is (nx, ny, nz), as the size LoadFRAPData lays each plane out with
            org.vcell.util.ISize size = reader.getDataProcessingOutput(new DataOperation.DataProcessingOutputInfoOP(null,
                    false, null), f).getVariableISize("fluor");
            assertEquals(java.util.List.of(nx, ny, nz), java.util.List.of(size.getX(), size.getY(), size.getZ()));
            for (int z = 0; z < nz; z++) {
                double[] slice = reader.getDataProcessingOutput(new DataOperation.DataProcessingOutputDataValuesOP(null,
                        "fluor", TimePointHelper.createSingleTimeTimePointHelper(0.0),
                        DataIndexHelper.createSliceDataIndexHelper(z), null, null), f).getDataValues()[0];
                double[] expected = new double[nx * ny];
                for (int i = 0; i < expected.length; i++) {
                    expected[i] = z * nx * ny + i;
                }
                assertArrayEquals(expected, slice, "plane " + z);
            }
        } finally {
            //noinspection ResultOfMethodCallIgnored
            f.delete();
        }
    }

    /** A 2D image wider than tall, written as the solver writes it ((ny, nx), x fastest): its size is (nx, ny, 1). */
    @Test
    public void a2DImageWiderThanTallHasItsWidthAsX() throws Exception {
        int nx = 5, ny = 2;
        File f = File.createTempFile("SimID_1_0_", ".hdf5");
        try {
            try (io.jhdf.WritableHdfFile out = io.jhdf.HdfFile.write(f.toPath())) {
                io.jhdf.api.WritableGroup pp = out.putGroup("PostProcessing");
                pp.putDataset("Times", new double[] {0.0});
                io.jhdf.api.WritableGroup stats = pp.putGroup("VariableStatistics");
                stats.putAttribute("comp_0_name", "fluor_average");
                stats.putAttribute("comp_0_unit", "uM");
                stats.putDataset("time000000", new double[] {1.0});
                withExtentAndOrigin(pp.putGroup("fluor")).putDataset("time000000", new double[ny][nx]);
            }
            org.vcell.util.ISize size = new Hdf5DataProcessingReaderPure().getDataProcessingOutput(
                    new DataOperation.DataProcessingOutputInfoOP(null, false, null), f).getVariableISize("fluor");
            assertEquals(java.util.List.of(nx, ny, 1), java.util.List.of(size.getX(), size.getY(), size.getZ()));
        } finally {
            //noinspection ResultOfMethodCallIgnored
            f.delete();
        }
    }

    /** The attributes the solver writes on an image's group (as floats). */
    static io.jhdf.api.WritableGroup withExtentAndOrigin(io.jhdf.api.WritableGroup group) {
        for (String axis : new String[] {"X", "Y", "Z"}) {
            group.putAttribute("Extent" + axis, 1.0f);
            group.putAttribute("Origin" + axis, 0.0f);
        }
        return group;
    }

    static double[] image(File f, String variable, double time) throws Exception {
        return new Hdf5DataProcessingReaderPure().getDataProcessingOutput(new DataOperation.DataProcessingOutputDataValuesOP(
                null, variable, TimePointHelper.createSingleTimeTimePointHelper(time),
                DataIndexHelper.createAllDataIndexesDataIndexHelper(), null, null), f).getDataValues()[0];
    }
}
