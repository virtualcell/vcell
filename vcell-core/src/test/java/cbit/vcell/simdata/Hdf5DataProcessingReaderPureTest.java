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
}
