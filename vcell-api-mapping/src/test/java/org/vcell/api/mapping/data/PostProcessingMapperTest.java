package org.vcell.api.mapping.data;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.ObjectOutputStream;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.vcell.api.dto.data.PostProcessingImage;
import org.vcell.api.dto.data.PostProcessingImageValues;
import org.vcell.api.dto.data.PostProcessingInfo;
import org.vcell.api.dto.data.PostProcessingTimeSeries;
import org.vcell.api.dto.data.PostProcessingTimeSeriesColumn;
import org.vcell.api.dto.data.PostProcessingTimeSeriesQuery;
import org.vcell.api.dto.problem.FieldError;
import org.vcell.api.mapping.arrow.ArrowStream;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.TSJobResultsNoStats;
import org.vcell.util.document.TimeSeriesJobSpec;
import org.vcell.util.document.User;

import cbit.vcell.math.VariableType;
import cbit.vcell.parser.Expression;
import cbit.vcell.simdata.DataOperation;
import cbit.vcell.simdata.DataOperationResults.DataProcessingOutputInfo;
import cbit.vcell.simdata.DataOperationResults.DataProcessingOutputTimeSeriesValues;
import cbit.vcell.simdata.Hdf5DataProcessingReaderPure;
import cbit.vcell.simdata.OutputContext;
import cbit.vcell.solver.AnnotatedFunction;
import cbit.vcell.solver.VCSimulationDataIdentifier;
import cbit.vcell.solver.VCSimulationIdentifier;

/**
 * The post-processing mappers (docs/api-v2-exports-postprocessing-design.md §5, §8 step 6): the catalogue to the wire
 * and back to the object RPC answers, with and without post-processing functions, against the reader on fv3d_1003; the
 * P3 body's checks with their codes; windows to time indexes; RPC's time series to the wire and back; both Arrow forms
 * read back (NaN and infinities). Each rule has a negative control.
 */
@Tag("Fast")
@ResourceLock("arrowAllocator")
public class PostProcessingMapperTest {

    static final File FV3D = Paths.get("../vcell-core/src/test/resources/cbit/vcell/simdata/fields/fv3d_1003/SimID_1003_0_.hdf5")
            .toFile();
    static final VCSimulationDataIdentifier ID = new VCSimulationDataIdentifier(
            new VCSimulationIdentifier(new KeyValue("1003"), new User("schaff", new KeyValue("17"))), 0);

    static byte[] serialized(Object o) throws Exception {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        try (ObjectOutputStream oos = new ObjectOutputStream(bos)) {
            oos.writeObject(o);
        }
        return bos.toByteArray();
    }

    static DataProcessingOutputInfo read(OutputContext outputContext) throws Exception {
        return new Hdf5DataProcessingReaderPure().getDataProcessingOutput(
                new DataOperation.DataProcessingOutputInfoOP(ID, true, outputContext), FV3D);
    }

    static OutputContext functions() throws Exception {
        return new OutputContext(new AnnotatedFunction[] {
                new AnnotatedFunction("fluor_scaled", new Expression("2.0 * fluor + 1.0"), null, "scaled fluor", null,
                        VariableType.POSTPROCESSING, AnnotatedFunction.FunctionCategory.OUTPUTFUNCTION),
                new AnnotatedFunction("fn_rate", new Expression("kf * Ca"), null, null, null,
                        VariableType.VOLUME, AnnotatedFunction.FunctionCategory.OUTPUTFUNCTION)});
    }

    // ------------------------------------------------------------------ P1

    @Test
    public void theCatalogueComesBackAsTheObjectRpcAnswers() throws Exception {
        DataProcessingOutputInfo rpc = read(null);
        PostProcessingInfo dto = PostProcessingMapper.toDto(rpc, "v1");
        assertEquals("v1", dto.postProcessingVersion());
        assertFalse(dto.images().isEmpty(), "fv3d_1003 has images");
        assertFalse(dto.statistics().isEmpty(), "fv3d_1003 has statistics");
        assertEquals(rpc.getVariableTimePoints().length, dto.times().size());
        assertArrayEquals(serialized(rpc), serialized(PostProcessingMapper.toInfo(dto, ID, null)));
        // with post-processing functions: the map the reader builds from the OutputContext (PP-2)
        assertArrayEquals(serialized(read(functions())), serialized(PostProcessingMapper.toInfo(dto, ID, functions())));
        // negative controls: a unit changed, the functions left out
        PostProcessingInfo otherUnit = new PostProcessingInfo(dto.postProcessingVersion(), dto.times(),
                List.of(new org.vcell.api.dto.data.PostProcessingStatistic(dto.statistics().get(0).name(), "other",
                        dto.statistics().get(0).values())), dto.images());
        assertFalse(Arrays.equals(serialized(rpc), serialized(PostProcessingMapper.toInfo(otherUnit, ID, null))));
        assertFalse(Arrays.equals(serialized(read(functions())), serialized(PostProcessingMapper.toInfo(dto, ID, null))));
        // the P1 cap's measure: statistic channels x times
        assertEquals(dto.statistics().stream().mapToLong(s -> s.values().size()).sum(),
                PostProcessingMapper.statisticValueCount(rpc));
    }

    @Test
    public void imagesAreFoundByNameAndCounted() throws Exception {
        PostProcessingInfo dto = PostProcessingMapper.toDto(read(null), "");
        PostProcessingImage im = dto.images().get(0);
        assertEquals(im, PostProcessingMapper.imageOf(dto, im.name()));
        assertEquals(null, PostProcessingMapper.imageOf(dto, dto.statistics().get(0).name()), "a statistic is not an image");
        assertEquals((long) im.sizeX() * im.sizeY() * im.sizeZ(), PostProcessingMapper.pixelCount(im));
        assertTrue(PostProcessingMapper.validateImage(dto, im.name(), 0).isEmpty());
        assertEquals(FieldError.OUT_OF_RANGE, PostProcessingMapper.validateImage(dto, im.name(), dto.times().size()).get(0).code());
        assertEquals(FieldError.OUT_OF_RANGE, PostProcessingMapper.validateImage(dto, im.name(), -1).get(0).code());
        assertEquals(FieldValuesMapper.UNKNOWN_NAME, PostProcessingMapper.validateImage(dto, "nope", 0).get(0).code());
    }

    // ------------------------------------------------------------------ P3's body

    static PostProcessingTimeSeriesQuery q(List<String> variables, List<List<Integer>> indices, Integer from, Integer to,
                                           Integer step) {
        return new PostProcessingTimeSeriesQuery(variables, indices, from, to, step);
    }

    static String code(List<FieldError> errors, String fieldPrefix) {
        return errors.stream().filter(e -> e.field().startsWith(fieldPrefix)).map(FieldError::code).findFirst().orElse(null);
    }

    @Test
    public void theQueryIsCheckedWithItsCodes() {
        List<String> one = List.of("fluor");
        List<List<Integer>> zero = List.of(List.of(0));
        assertTrue(PostProcessingMapper.validateQuery(q(one, zero, 0, 3, 2)).isEmpty(), "the control is valid");
        assertEquals(FieldError.REQUIRED, PostProcessingMapper.validateQuery(null).get(0).code());
        assertEquals(FieldError.REQUIRED, code(PostProcessingMapper.validateQuery(q(null, zero, 0, 0, null)), PostProcessingMapper.VARIABLES));
        assertEquals(FieldError.REQUIRED, code(PostProcessingMapper.validateQuery(q(List.of(), zero, 0, 0, null)), PostProcessingMapper.VARIABLES));
        assertEquals(FieldError.REQUIRED, code(PostProcessingMapper.validateQuery(q(one, null, 0, 0, null)), PostProcessingMapper.INDICES));
        assertEquals(FieldError.REQUIRED, code(PostProcessingMapper.validateQuery(q(one, List.of(List.of()), 0, 0, null)), PostProcessingMapper.INDICES));
        assertEquals(FieldError.INVALID_VALUE, code(PostProcessingMapper.validateQuery(q(one, List.of(List.of(0), List.of(0)), 0, 0, null)), PostProcessingMapper.INDICES));
        assertEquals(FieldError.INVALID_VALUE, code(PostProcessingMapper.validateQuery(q(one, List.of(List.of(-1)), 0, 0, null)), PostProcessingMapper.INDICES));
        assertEquals(FieldError.REQUIRED, code(PostProcessingMapper.validateQuery(q(one, zero, null, 0, null)), PostProcessingMapper.FROM_TIME_INDEX));
        assertEquals(FieldError.OUT_OF_RANGE, code(PostProcessingMapper.validateQuery(q(one, zero, -1, 0, null)), PostProcessingMapper.FROM_TIME_INDEX));
        assertEquals(FieldError.REQUIRED, code(PostProcessingMapper.validateQuery(q(one, zero, 0, null, null)), PostProcessingMapper.TO_TIME_INDEX));
        assertEquals(FieldError.OUT_OF_RANGE, code(PostProcessingMapper.validateQuery(q(one, zero, 2, 1, null)), PostProcessingMapper.TO_TIME_INDEX));
        assertEquals(FieldError.INVALID_VALUE, code(PostProcessingMapper.validateQuery(q(one, zero, 0, 0, 0)), PostProcessingMapper.STEP));
        // the counts: at the limits valid, one over refused
        List<String> sixteen = Collections.nCopies(PostProcessingMapper.MAX_VARIABLES, "fluor");
        assertTrue(PostProcessingMapper.validateQuery(q(sixteen, Collections.nCopies(16, List.of(0)), 0, 0, null)).isEmpty());
        assertEquals(ClientFunctions.TOO_MANY, code(PostProcessingMapper.validateQuery(q(Collections.nCopies(17, "fluor"),
                Collections.nCopies(17, List.of(0)), 0, 0, null)), PostProcessingMapper.VARIABLES));
        List<Integer> max = Collections.nCopies(PostProcessingMapper.MAX_INDICES, 0);
        assertTrue(PostProcessingMapper.validateQuery(q(one, List.of(max), 0, 0, null)).isEmpty());
        assertEquals(ClientFunctions.TOO_MANY, code(PostProcessingMapper.validateQuery(q(List.of("a", "b"),
                List.of(max, List.of(0)), 0, 0, null)), PostProcessingMapper.INDICES));
    }

    @Test
    public void theQueryIsCheckedAgainstTheCatalogue() throws Exception {
        PostProcessingInfo dto = PostProcessingMapper.toDto(read(null), "");
        PostProcessingImage im = dto.images().get(0);
        int pixels = (int) PostProcessingMapper.pixelCount(im);
        int last = dto.times().size() - 1;
        assertTrue(PostProcessingMapper.validate(dto, q(List.of(im.name()), List.of(List.of(0, pixels - 1)), 0, last, null)).isEmpty());
        assertEquals(FieldError.OUT_OF_RANGE, code(PostProcessingMapper.validate(dto,
                q(List.of(im.name()), List.of(List.of(pixels)), 0, last, null)), PostProcessingMapper.INDICES));
        assertEquals(FieldError.OUT_OF_RANGE, code(PostProcessingMapper.validate(dto,
                q(List.of(im.name()), List.of(List.of(0)), 0, last + 1, null)), PostProcessingMapper.TO_TIME_INDEX));
        assertEquals(FieldValuesMapper.UNKNOWN_NAME, code(PostProcessingMapper.validate(dto,
                q(List.of(dto.statistics().get(0).name()), List.of(List.of(0)), 0, 0, null)), PostProcessingMapper.VARIABLES));
    }

    @Test
    public void windowsAreTimeIndexes() {
        assertArrayEquals(new int[] {0, 1, 2, 3}, PostProcessingMapper.timeIndexes(q(List.of("a"), List.of(List.of(0)), 0, 3, null)));
        assertArrayEquals(new int[] {1, 3}, PostProcessingMapper.timeIndexes(q(List.of("a"), List.of(List.of(0)), 1, 4, 2)));
        assertArrayEquals(new int[] {1, 3, 5}, PostProcessingMapper.timeIndexes(q(List.of("a"), List.of(List.of(0)), 1, 5, 2)));
        assertArrayEquals(new int[] {2}, PostProcessingMapper.timeIndexes(q(List.of("a"), List.of(List.of(0)), 2, 2, 5)));
        assertEquals(3 * 2, PostProcessingMapper.valueCount(q(List.of("a", "b"), List.of(List.of(0, 1), List.of(7)), 1, 4, 2)));
    }

    // ------------------------------------------------------------------ P3's answer

    @Test
    public void theReadersTimeSeriesComesBackAsRpcsAnswer() throws Exception {
        PostProcessingInfo dto = PostProcessingMapper.toDto(read(null), "");
        int last = dto.times().size() - 1;
        List<String> vars = dto.images().stream().map(PostProcessingImage::name).toList();
        List<List<Integer>> indices = dto.images().stream().map(im -> List.of(0, (int) PostProcessingMapper.pixelCount(im) - 1)).toList();
        for (PostProcessingTimeSeriesQuery query : List.of(q(vars, indices, 0, last, null), q(vars, indices, 1, last, 2))) {
            TimeSeriesJobSpec spec = PostProcessingMapper.toJobSpec(query, dto.times());
            TSJobResultsNoStats rpc = (TSJobResultsNoStats) ((DataProcessingOutputTimeSeriesValues) new Hdf5DataProcessingReaderPure()
                    .getDataProcessingOutput(new DataOperation.DataProcessingOutputTimeSeriesOP(ID, spec, null,
                            PostProcessingMapper.unboxedTimes(dto)), FV3D)).getTimeSeriesJobResults();
            PostProcessingTimeSeries ts = PostProcessingMapper.toDto(rpc, query, dto.times());
            String[] v = vars.toArray(new String[0]);
            int[][] idx = indices.stream().map(l -> l.stream().mapToInt(Integer::intValue).toArray()).toArray(int[][]::new);
            assertArrayEquals(serialized(rpc), serialized(PostProcessingMapper.toResults(ts, v, idx)));
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            PostProcessingMapper.toArrow(ts, 3).writeTo(out);
            PostProcessingTimeSeries back = PostProcessingMapper.timeSeriesFromArrow(new ByteArrayInputStream(out.toByteArray()));
            assertEquals(ts, back, "Arrow in small batches");
            // negative control: the window the reader did not read
            PostProcessingTimeSeriesQuery other = q(vars, indices, 0, last, 2);
            if (PostProcessingMapper.timeIndexes(other).length != PostProcessingMapper.timeIndexes(query).length
                    || query.step() == null) {
                assertThrows(IllegalArgumentException.class, () -> PostProcessingMapper.toDto(rpc, other, dto.times()));
            }
        }
    }

    @Test
    public void theArrowFormsCarryEveryValue() throws Exception {
        List<Double> values = List.of(0.0, -0.0, 1.5, Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY, Double.MIN_VALUE);
        PostProcessingImageValues image = new PostProcessingImageValues("fluor", 3, 0.75, "abc", values);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        PostProcessingMapper.toArrow(image, 2).writeTo(out);
        PostProcessingImageValues back = PostProcessingMapper.imageValuesFromArrow(new ByteArrayInputStream(out.toByteArray()));
        assertEquals(image.variable(), back.variable());
        assertEquals(image.timeIndex(), back.timeIndex());
        assertEquals(Double.doubleToRawLongBits(image.time()), Double.doubleToRawLongBits(back.time()));
        assertEquals(image.valuesVersion(), back.valuesVersion());
        for (int i = 0; i < values.size(); i++) {
            assertEquals(Double.doubleToRawLongBits(values.get(i)), Double.doubleToRawLongBits(back.values().get(i)), "value " + i);
        }
        PostProcessingTimeSeries ts = new PostProcessingTimeSeries(List.of(0, 2), List.of(0.0, 0.5),
                List.of(new PostProcessingTimeSeriesColumn("fluor", 7, List.of(Double.NaN, 1.0)),
                        new PostProcessingTimeSeriesColumn("fluor", 8, List.of(Double.NEGATIVE_INFINITY, -0.0))));
        out = new ByteArrayOutputStream();
        PostProcessingMapper.toArrow(ts, ArrowStream.DEFAULT_BATCH_VALUES).writeTo(out);
        PostProcessingTimeSeries tsBack = PostProcessingMapper.timeSeriesFromArrow(new ByteArrayInputStream(out.toByteArray()));
        assertEquals(ts.timeIndexes(), tsBack.timeIndexes());
        assertEquals(ts.columns().get(1).index(), tsBack.columns().get(1).index());
        assertEquals(Double.doubleToRawLongBits(-0.0), Double.doubleToRawLongBits(tsBack.columns().get(1).values().get(1)));
        assertTrue(Double.isNaN(tsBack.columns().get(0).values().get(0)));
        // negative control: a P2 stream is not a time series
        ByteArrayOutputStream p2 = new ByteArrayOutputStream();
        PostProcessingMapper.toArrow(image, 2).writeTo(p2);
        assertThrows(java.io.IOException.class, () -> PostProcessingMapper.timeSeriesFromArrow(new ByteArrayInputStream(p2.toByteArray())));
    }

    @Test
    public void columnsThatAreNotTheQuerysAreRefused() {
        PostProcessingTimeSeries ts = new PostProcessingTimeSeries(List.of(0), List.of(0.0),
                List.of(new PostProcessingTimeSeriesColumn("fluor", 7, List.of(1.0))));
        assertThrows(IllegalArgumentException.class, () -> PostProcessingMapper.toResults(ts, new String[] {"fluor"}, new int[][] {{8}}));
        assertThrows(IllegalArgumentException.class, () -> PostProcessingMapper.toResults(ts, new String[] {"fluor"}, new int[][] {{7, 8}}));
        assertEquals(1, PostProcessingMapper.toResults(ts, new String[] {"fluor"}, new int[][] {{7}}).getIndices()[0].length);
    }

    @Test
    public void statisticsFromIsAWholeNumberFromZeroSentOnce() {
        assertEquals(List.of(), PostProcessingMapper.validateStatisticsFrom(null));
        assertEquals(List.of(), PostProcessingMapper.validateStatisticsFrom(List.of("0")));
        assertEquals(List.of(), PostProcessingMapper.validateStatisticsFrom(List.of("2147483647")));
        for (List<String> bad : List.of(List.of("-1"), List.of("x"), List.of("1.5"), List.of(""), List.of("2147483648"),
                List.of("1", "2"))) {
            List<FieldError> errors = PostProcessingMapper.validateStatisticsFrom(bad);
            assertEquals(1, errors.size(), bad.toString());
            assertEquals(FieldError.INVALID_VALUE, errors.get(0).code());
            assertEquals(PostProcessingMapper.STATISTICS_FROM_PARAM, errors.get(0).field());
        }
        assertEquals(3, PostProcessingMapper.statisticsFromOf("3"));
        assertEquals(1, PostProcessingMapper.statisticsFromOf("00000000001"), "leading zeros");
        assertEquals(0, PostProcessingMapper.statisticsFromOf("000"));
        assertEquals(null, PostProcessingMapper.statisticsFromOf("\uff13"), "ASCII digits only");
    }

    @Test
    public void aPageIsWholeTimesWithinTheLimit() {
        assertEquals(Integer.MAX_VALUE, PostProcessingMapper.statisticTimesPerPage(0, 100));
        assertEquals(25, PostProcessingMapper.statisticTimesPerPage(4, 100));
        assertEquals(33, PostProcessingMapper.statisticTimesPerPage(3, 100));
        assertEquals(1, PostProcessingMapper.statisticTimesPerPage(200, 100), "at least one time");
    }
}
