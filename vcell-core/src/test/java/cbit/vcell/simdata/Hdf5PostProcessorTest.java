package cbit.vcell.simdata;

import com.google.common.io.Files;
import com.google.common.io.Resources;
import org.junit.jupiter.api.*;

import java.io.File;
import java.io.IOException;
import java.util.Arrays;

import static cbit.vcell.simdata.Hdf5PostProcessor.StatisticType.*;

@Tag("Fast")
public class Hdf5PostProcessorTest {

    static File tempHdf5File;

    @BeforeAll
    public static void setUp() throws IOException {
        tempHdf5File = File.createTempFile("SimID_946368938_0_", ".hdf5");
        Resources.asByteSource(Resources.getResource("cbit/vcell/simdata/SimID_946368938_0_.hdf5"))
                .copyTo(Files.asByteSink(tempHdf5File));
    }

    @AfterAll
    public static void tearDown() {
        //noinspection ResultOfMethodCallIgnored
        tempHdf5File.delete();
    }

    @Test
    public void testRead() {
        Hdf5PostProcessor.PostProcessing postProcessing = new Hdf5PostProcessor.PostProcessing(tempHdf5File.toPath());
        postProcessing.read();

        var expected_variable_infos = new Hdf5PostProcessor.VariableInfo[]{
                new Hdf5PostProcessor.VariableInfo(0, "C_cyt_average", average, "uM", 0, "C_cyt"),
                new Hdf5PostProcessor.VariableInfo(1, "C_cyt_total", total,"molecules", 0, "C_cyt"),
                new Hdf5PostProcessor.VariableInfo(2, "C_cyt_min", min,"uM", 0, "C_cyt"),
                new Hdf5PostProcessor.VariableInfo(3, "C_cyt_max", max,"uM", 0, "C_cyt"),
                new Hdf5PostProcessor.VariableInfo(4, "Ran_cyt_average", average,"uM", 1, "Ran_cyt"),
                new Hdf5PostProcessor.VariableInfo(5, "Ran_cyt_total", total, "molecules", 1, "Ran_cyt"),
                new Hdf5PostProcessor.VariableInfo(6, "Ran_cyt_min", min,"uM", 1, "Ran_cyt"),
                new Hdf5PostProcessor.VariableInfo(7, "Ran_cyt_max", max, "uM", 1, "Ran_cyt"),
                new Hdf5PostProcessor.VariableInfo(8, "RanC_cyt_average", average, "uM", 2, "RanC_cyt"),
                new Hdf5PostProcessor.VariableInfo(9, "RanC_cyt_total", total, "molecules", 2, "RanC_cyt"),
                new Hdf5PostProcessor.VariableInfo(10, "RanC_cyt_min", min,"uM", 2, "RanC_cyt"),
                new Hdf5PostProcessor.VariableInfo(11, "RanC_cyt_max", max,"uM", 2, "RanC_cyt"),
                new Hdf5PostProcessor.VariableInfo(12, "RanC_nuc_average", average,"uM", 3, "RanC_nuc"),
                new Hdf5PostProcessor.VariableInfo(13, "RanC_nuc_total", total, "molecules", 3, "RanC_nuc"),
                new Hdf5PostProcessor.VariableInfo(14, "RanC_nuc_min", min,"uM", 3, "RanC_nuc"),
                new Hdf5PostProcessor.VariableInfo(15, "RanC_nuc_max", max,"uM", 3, "RanC_nuc")
        };
        for (int i = 0; i < expected_variable_infos.length; i++) {
            var expected = expected_variable_infos[i];
            var actual = postProcessing.getVariables().get(i);
            Assertions.assertEquals(expected.channel_index(), actual.channel_index());
            Assertions.assertEquals(expected.stat_var_name(), actual.stat_var_name());
            Assertions.assertEquals(expected.statisticType(), actual.statisticType());
            Assertions.assertEquals(expected.unit(), actual.unit());
            Assertions.assertEquals(expected.var_index(), actual.var_index());
            Assertions.assertEquals(expected.var_name(), actual.var_name());
        }

        var stats_table_from_vcell_plot =
            """
            t	C_cyt_average	C_cyt_total	C_cyt_min	C_cyt_max	Ran_cyt_average	Ran_cyt_total	Ran_cyt_min	Ran_cyt_max	RanC_cyt_average	RanC_cyt_total	RanC_cyt_min	RanC_cyt_max	RanC_nuc_average	RanC_nuc_total	RanC_nuc_min	RanC_nuc_max
            0.0	0.0	0.0	0.0	2.2250738585072014E-308	0.0	0.0	0.0	2.2250738585072014E-308	0.0	0.0	0.0	2.2250738585072014E-308	4.500000000000469E-4	995.2639514331112	4.5E-4	4.5E-4
            0.25	1.7242715861760507E-6	15.424394116394046	0.0	1.6578610937269188E-5	1.7242715861760507E-6	15.424394116394046	0.0	1.6578610937269188E-5	1.207791769681895E-5	108.04247089303067	0.0	1.386595389472678E-4	3.941755233129602E-4	871.7970864237174	2.618557008421516E-4	4.4784349464175205E-4
            0.5	5.558151571952027E-6	49.720195525909354	0.0	3.688810690038264E-5	5.558151571952027E-6	49.720195525909354	0.0	3.688810690038264E-5	1.8059551583630324E-5	161.55090846739807	0.0	1.5070593618817915E-4	3.5447559498153353E-4	783.992847439835	2.1160422746379327E-4	4.325308047580796E-4
            0.75	1.047028801407123E-5	93.66149169073127	0.0	5.838639163921412E-5	1.047028801407123E-5	93.66149169073127	0.0	5.838639163921412E-5	2.1237498474550513E-5	189.9790898046723	0.0	1.518858395444779E-4	3.217543607511082E-4	711.6233699377424	1.8374881412946774E-4	4.084354763369491E-4
            1.0	1.5889249586954565E-5	142.1365693245928	0.0	7.973304853048764E-5	1.5889249586954565E-5	142.1365693245928	0.0	7.973304853048764E-5	2.277124484748409E-5	203.69914917373157	0.0	1.4872052622450286E-4	2.9363336670624725E-4	649.4282329348212	1.6516455078631075E-4	3.8171626169331387E-4
            """;

        // parse the table into an array of rows of type double, skipping the first column and the first row
        double[][] stats_table = stats_table_from_vcell_plot.lines()
                .skip(1)
                .map(row -> row.split("\t"))
                .map(row -> {
                    var row_doubles = new double[row.length - 1];
                    for (int i = 1; i < row.length; i++) {
                        row_doubles[i - 1] = Double.parseDouble(row[i]);
                    }
                    return row_doubles;
                })
                .toArray(double[][]::new);

        for (int channel_index = 0; channel_index < postProcessing.getVariables().size(); channel_index++) {
            var variable = postProcessing.getVariables().get(channel_index);
            double[] stats_from_postProcessing = postProcessing.readVariableData(variable);
            for (int time_index = 0; time_index < stats_table.length; time_index++) {
                assert stats_table[time_index][channel_index] == stats_from_postProcessing[time_index];
            }
        }
        var fluorescence = postProcessing.imageMetadata.get(0);
        Assertions.assertEquals("fluor", fluorescence.name);
        Assertions.assertArrayEquals(new int[]{1, 71, 71}, fluorescence.shape);
        Assertions.assertArrayEquals(new double[]{74.24, 74.24, 26.0}, fluorescence.extent, 1e-5);
        Assertions.assertArrayEquals(new double[]{0.0, 0.0, 0.0}, fluorescence.origin);
        Assertions.assertEquals("/PostProcessing/fluor/", fluorescence.groupPath);

        var fluorescence_data_0 = postProcessing.readImageData(fluorescence, 0);
        Assertions.assertEquals(1, fluorescence_data_0.length);
        Assertions.assertEquals(71, fluorescence_data_0[0].length);
        Assertions.assertEquals(71, fluorescence_data_0[0][0].length);
        Assertions.assertEquals(0.0, min_of_array(fluorescence_data_0));
        Assertions.assertEquals( 0.0, max_of_array(fluorescence_data_0));

        var fluorescence_data_4 = postProcessing.readImageData(fluorescence, 4);
        Assertions.assertEquals(1, fluorescence_data_4.length);
        Assertions.assertEquals(71, fluorescence_data_4[0].length);
        Assertions.assertEquals(71, fluorescence_data_4[0][0].length);
        Assertions.assertEquals(0.0, min_of_array(fluorescence_data_4));
        Assertions.assertEquals( 0.7147863306841433, max_of_array(fluorescence_data_4), 1e-5);
    }

    private static double min_of_array(double[][][] fluorescence_data_0) {
        //noinspection OptionalGetWithoutIsPresent
        return Arrays.stream(fluorescence_data_0).flatMap(Arrays::stream).flatMapToDouble(Arrays::stream).min().getAsDouble();
    }
    /**
     * The Chombo solver names each variable's average {@code <var>_mean} (its four channels are mean, total, min,
     * max). That name was rejected ("No Statistic with name mean"), and since the post-processing file is read
     * when a run's data is opened, every Chombo result failed to open (#1894).
     */
    @Test
    public void testReadChomboStatistics() throws IOException {
        File chomboHdf5File = File.createTempFile("SimID_104116603_0_", ".hdf5");
        try {
            Resources.asByteSource(Resources.getResource("org/vcell/vis/chombo/SimID_104116603_0_.hdf5"))
                    .copyTo(Files.asByteSink(chomboHdf5File));
            Hdf5PostProcessor.PostProcessing postProcessing = new Hdf5PostProcessor.PostProcessing(chomboHdf5File.toPath());
            postProcessing.read();
            Assertions.assertEquals(3, postProcessing.times.length);
            Hdf5PostProcessor.VariableInfo first = postProcessing.getVariables().get(0);
            Assertions.assertEquals("C_cyt_mean", first.stat_var_name());
            Assertions.assertEquals(average, first.statisticType());
            Assertions.assertEquals("C_cyt", first.var_name());
            int averages = 0;
            for (Hdf5PostProcessor.VariableInfo v : postProcessing.getVariables()) {
                if (v.stat_var_name().endsWith("_mean")) {
                    Assertions.assertEquals(average, v.statisticType(), v.stat_var_name());
                    averages++;
                }
            }
            Assertions.assertEquals(postProcessing.getVariables().size() / 4, averages);
        } finally {
            //noinspection ResultOfMethodCallIgnored
            chomboHdf5File.delete();
        }
    }

    /**
     * A Chombo run whose variable has an EXACT solution also writes the error against it. Before 2016-06 the solver
     * wrote {@code <var>_mean, _total, _l2Error, _maxError} (SimID_99759164, May 2016). Those names were rejected
     * ("No Statistic with name l2Error"), and since this file is read whenever a run's data is opened, none of the
     * run's data could be read.
     */
    @Test
    public void testReadChomboExactErrorStatistics_before2016() throws IOException {
        Hdf5PostProcessor.PostProcessing postProcessing = readResource("SimID_99759164_0_.hdf5");
        Assertions.assertEquals(20, postProcessing.times.length);
        assertVariables(postProcessing,
                new Hdf5PostProcessor.VariableInfo(0, "Cnew_mean", average, "uM", 0, "Cnew"),
                new Hdf5PostProcessor.VariableInfo(1, "Cnew_total", total, "molecules", 0, "Cnew"),
                new Hdf5PostProcessor.VariableInfo(2, "Cnew_l2Error", l2Error, "molecules", 0, "Cnew"),
                new Hdf5PostProcessor.VariableInfo(3, "Cnew_maxError", maxError, "molecules", 0, "Cnew"));
        // h5dump /PostProcessing/VariableStatistics/time000001
        double[] maxErrors = postProcessing.readVariableData(postProcessing.getVariables().get(3));
        Assertions.assertEquals(1.0599e-05, maxErrors[1], 1e-9);
    }

    /**
     * Since 2016-06 the Chombo solver writes min and max as well, and spells the L2 error {@code L2Error}: six
     * statistics for a variable with an EXACT solution (SimID_102875765, Sep 2016). That is more than the four the
     * reader assumed per variable, so the variable index has to come from the names, not from channel / 4.
     */
    @Test
    public void testReadChomboExactErrorStatistics_since2016() throws IOException {
        Hdf5PostProcessor.PostProcessing postProcessing = readResource("SimID_102875765_0_.hdf5");
        Assertions.assertEquals(6, postProcessing.times.length);
        assertVariables(postProcessing,
                new Hdf5PostProcessor.VariableInfo(0, "Cnew_mean", average, "uM", 0, "Cnew"),
                new Hdf5PostProcessor.VariableInfo(1, "Cnew_total", total, "molecules", 0, "Cnew"),
                new Hdf5PostProcessor.VariableInfo(2, "Cnew_min", min, "uM", 0, "Cnew"),
                new Hdf5PostProcessor.VariableInfo(3, "Cnew_max", max, "uM", 0, "Cnew"),
                new Hdf5PostProcessor.VariableInfo(4, "Cnew_L2Error", l2Error, "molecules", 0, "Cnew"),
                new Hdf5PostProcessor.VariableInfo(5, "Cnew_maxError", maxError, "molecules", 0, "Cnew"));
        // h5dump /PostProcessing/VariableStatistics/time000001
        double[] l2Errors = postProcessing.readVariableData(postProcessing.getVariables().get(4));
        Assertions.assertEquals(0.00225028, l2Errors[1], 1e-8);
    }

    @Test
    public void testUnknownStatisticIsStillRejected() {
        Assertions.assertThrows(IllegalArgumentException.class, () -> Hdf5PostProcessor.StatisticType.fromName("median"));
    }

    private static Hdf5PostProcessor.PostProcessing readResource(String name) throws IOException {
        File file = File.createTempFile(name, ".hdf5");
        try {
            Resources.asByteSource(Resources.getResource("cbit/vcell/simdata/" + name)).copyTo(Files.asByteSink(file));
            Hdf5PostProcessor.PostProcessing postProcessing = new Hdf5PostProcessor.PostProcessing(file.toPath());
            postProcessing.read();
            return postProcessing;
        } finally {
            //noinspection ResultOfMethodCallIgnored
            file.delete();
        }
    }

    private static void assertVariables(Hdf5PostProcessor.PostProcessing postProcessing, Hdf5PostProcessor.VariableInfo... expected) {
        Assertions.assertEquals(Arrays.asList(expected), postProcessing.getVariables());
        Assertions.assertEquals(expected.length, postProcessing.statistics_by_channel.size());
    }

    private static double max_of_array(double[][][] fluorescence_data_0) {
        //noinspection OptionalGetWithoutIsPresent
        return Arrays.stream(fluorescence_data_0).flatMap(Arrays::stream).flatMapToDouble(Arrays::stream).max().getAsDouble();
    }
}
