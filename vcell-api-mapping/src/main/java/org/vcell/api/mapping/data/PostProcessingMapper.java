package org.vcell.api.mapping.data;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import org.apache.arrow.vector.FieldVector;
import org.apache.arrow.vector.Float8Vector;
import org.apache.arrow.vector.types.pojo.Field;
import org.apache.arrow.vector.types.pojo.Schema;
import org.vcell.api.dto.data.PostProcessingImage;
import org.vcell.api.dto.data.PostProcessingImageValues;
import org.vcell.api.dto.data.PostProcessingInfo;
import org.vcell.api.dto.data.PostProcessingStatistic;
import org.vcell.api.dto.data.PostProcessingTimeSeries;
import org.vcell.api.dto.data.PostProcessingTimeSeriesColumn;
import org.vcell.api.dto.data.PostProcessingTimeSeriesQuery;
import org.vcell.api.dto.problem.FieldError;
import org.vcell.api.mapping.arrow.ArrowStream;
import org.vcell.api.mapping.events.WireJson;
import org.vcell.util.Extent;
import org.vcell.util.ISize;
import org.vcell.util.Origin;
import org.vcell.util.document.TSJobResultsNoStats;
import org.vcell.util.document.TimeSeriesJobSpec;
import org.vcell.util.document.VCDataIdentifier;

import cbit.vcell.parser.ExpressionException;
import cbit.vcell.simdata.DataOperationResults.DataProcessingOutputInfo;
import cbit.vcell.simdata.DataOperationResults.DataProcessingOutputInfo.PostProcessDataType;
import cbit.vcell.simdata.OutputContext;

/**
 * Post-processing results, thin v2 (docs/api-v2-exports-postprocessing-design.md §5; RPC D18 {@code doDataOperation}):
 * domain to wire for the server, wire to domain for the desktop's facade. The only code that knows both
 * {@code DataOperationResults} and the DTOs (§7.3).
 *
 * <ul>
 *   <li>P1 {@link PostProcessingInfo} ↔ {@code DataProcessingOutputInfo}: statistics first, then images, each in the
 *       stored order, as the reader builds it; the function-to-image map is built on the client
 *       ({@link DataProcessingOutputInfo#withFunctionMap}, PP-2).</li>
 *   <li>P2 {@link PostProcessingImageValues}: one image at one post-processing time; Arrow: one float64 column
 *       {@value #VALUE_COLUMN} with the metadata below.</li>
 *   <li>P3 {@link PostProcessingTimeSeriesQuery} → {@code TimeSeriesJobSpec}; {@code TSJobResultsNoStats} ↔
 *       {@link PostProcessingTimeSeries}; Arrow: a {@value #TIME_COLUMN} column, then one float64 column per (variable,
 *       index) named {@code <variable>[<index>]}, metadata {@value #META_COLUMNS} and {@value #META_TIME_INDEXES}.</li>
 * </ul>
 */
public final class PostProcessingMapper {

    private PostProcessingMapper() {
    }

    /** P2's path parameter. */
    public static final String VARIABLE_PARAM = "variable";

    /** P3's caps (§5.3): variables per query, and indices in all. */
    public static final int MAX_VARIABLES = 16;
    public static final int MAX_INDICES = 65_536;

    /** The P3 body's fields, as {@link FieldError#field()} names them. */
    public static final String VARIABLES = "variables";
    public static final String INDICES = "indices";
    public static final String FROM_TIME_INDEX = "fromTimeIndex";
    public static final String TO_TIME_INDEX = "toTimeIndex";
    public static final String STEP = "step";

    /** P2's column, and its schema metadata. */
    public static final String VALUE_COLUMN = "value";
    public static final String META_VARIABLE = "vcell.variable";
    public static final String META_TIME_INDEX = "vcell.timeIndex";
    public static final String META_TIME = "vcell.time";
    public static final String META_VALUES_VERSION = "vcell.valuesVersion";

    /** P3's first column, and its schema metadata. */
    public static final String TIME_COLUMN = "time";
    public static final String META_COLUMNS = "vcell.columns";
    public static final String META_TIME_INDEXES = "vcell.timeIndexes";

    // ------------------------------------------------------------------ P1: the catalogue

    /**
     * Domain to wire: the post-processing info RPC answers ({@code DataProcessingOutputInfoOP}, statistics always
     * included), with its version. A statistic's values are those of its name in {@code getVariableStatValues}; its unit
     * is the stored string, as RPC carries it.
     *
     * @throws IllegalArgumentException a statistic has no values, or a variable is neither a statistic nor an image
     */
    public static PostProcessingInfo toDto(DataProcessingOutputInfo info, String version) {
        return toDto(info, version, 0, Integer.MAX_VALUE);
    }

    /**
     * P1's query parameter: the statistics' values start at this post-processing time index and carry as many whole
     * times as fit within {@code json-max-values} with the times themselves (a page; every statistic has the same
     * number, n, the values of times [from, from + n)); at or past the last time, the statistics' names and units
     * without values. A client paging checks that every page has the same {@code postProcessingVersion}. Absent, every
     * value (or {@code 413} over the limit), as before.
     */
    public static final String STATISTICS_FROM_PARAM = "statisticsFromTimeIndex";

    /** {@value #STATISTICS_FROM_PARAM} as sent: absent is fine; else once, a whole number from 0 ({@code invalid-value}). */
    public static List<FieldError> validateStatisticsFrom(List<String> from) {
        if (from == null || from.isEmpty()) {
            return List.of();
        }
        if (from.size() > 1 || statisticsFromOf(from.get(0)) == null) {
            return List.of(new FieldError(STATISTICS_FROM_PARAM, FieldError.INVALID_VALUE, STATISTICS_FROM_PARAM
                    + " is sent at most once, as a whole number from 0: a post-processing time index."));
        }
        return List.of();
    }

    /** {@value #STATISTICS_FROM_PARAM}'s value, or null when it is not a whole number from 0. */
    public static Integer statisticsFromOf(String from) {
        if (from == null || from.isEmpty() || !from.chars().allMatch(c -> c >= '0' && c <= '9')) {
            return null;
        }
        String digits = from.replaceFirst("^0+(?=.)", "");
        if (digits.length() > 10) {
            return null;
        }
        long v = Long.parseLong(digits);
        return v > Integer.MAX_VALUE ? null : (int) v;
    }

    /** The number of statistic channels of {@code info}. */
    public static int statisticCount(DataProcessingOutputInfo info) {
        int n = 0;
        for (String name : info.getVariableNames()) {
            if (info.getPostProcessDataType(name) == PostProcessDataType.statistic) {
                n++;
            }
        }
        return n;
    }

    /** How many whole times of {@code channels} statistics one page carries within {@code jsonMaxValues} (at least 1). */
    public static int statisticTimesPerPage(int channels, long jsonMaxValues) {
        return channels == 0 ? Integer.MAX_VALUE : (int) Math.max(1, Math.min(Integer.MAX_VALUE, jsonMaxValues / channels));
    }

    /**
     * {@link #toDto(DataProcessingOutputInfo, String)} with each statistic's values cut to the post-processing times
     * {@code [from, to)} (clamped to the times; empty when {@code from} is at or past the last).
     */
    public static PostProcessingInfo toDto(DataProcessingOutputInfo info, String version, int from, int to) {
        return toDto(info, version, from, to, true);
    }

    /**
     * The catalogue of an info read without the statistics' values ({@code DataProcessingOutputInfoOP(id, false, …)}
     * as the v2 storage answers it): the times and images as {@link #toDto(DataProcessingOutputInfo, String)} maps them,
     * each statistic's name and unit with no values. What an image or a time series needs to check a query against.
     */
    public static PostProcessingInfo catalogueOf(DataProcessingOutputInfo info) {
        return toDto(info, "", 0, 0, false);
    }

    private static PostProcessingInfo toDto(DataProcessingOutputInfo info, String version, int from, int to,
                                            boolean withValues) {
        String[] names = info.getVariableNames();
        String[] units = units(info);
        Map<String, double[]> statValues = info.getVariableStatValues();
        List<PostProcessingStatistic> statistics = new ArrayList<>();
        List<PostProcessingImage> images = new ArrayList<>();
        for (int i = 0; i < names.length; i++) {
            String name = names[i];
            PostProcessDataType type = info.getPostProcessDataType(name);
            if (type == PostProcessDataType.statistic && !withValues) {
                statistics.add(new PostProcessingStatistic(name, units == null ? null : units[i], List.of()));
            } else if (type == PostProcessDataType.statistic) {
                double[] values = statValues == null ? null : statValues.get(name);
                if (values == null) {
                    throw new IllegalArgumentException("statistic " + name + " has no values");
                }
                int a = Math.min(Math.max(from, 0), values.length);
                int b = Math.max(a, Math.min(to, values.length));
                statistics.add(new PostProcessingStatistic(name, units == null ? null : units[i],
                        boxed(a == 0 && b == values.length ? values : java.util.Arrays.copyOfRange(values, a, b))));
            } else if (type == PostProcessDataType.image) {
                ISize size = info.getVariableISize(name);
                Origin o = info.getVariableOrigin(name);
                Extent e = info.getVariableExtent(name);
                images.add(new PostProcessingImage(name, size.getX(), size.getY(), size.getZ(), o.getX(), o.getY(),
                        o.getZ(), e.getX(), e.getY(), e.getZ()));
            } else {
                throw new IllegalArgumentException("post-processing variable " + name + " is of type " + type);
            }
        }
        return new PostProcessingInfo(version, boxed(info.getVariableTimePoints()), List.copyOf(statistics),
                List.copyOf(images));
    }

    /** The number of statistic values of {@code info} (channels × times), the P1 cap's measure (§5.3). */
    public static long statisticValueCount(DataProcessingOutputInfo info) {
        long n = 0;
        for (String name : info.getVariableNames()) {
            if (info.getPostProcessDataType(name) == PostProcessDataType.statistic && info.getVariableStatValues() != null) {
                double[] v = info.getVariableStatValues().get(name);
                n += v == null ? 0 : v.length;
            }
        }
        return n;
    }

    /**
     * Wire to domain: the {@code DataProcessingOutputInfo} RPC answers for {@code DataProcessingOutputInfoOP(id, …,
     * outputContext)}: the variables in RPC's order (statistics, then images), sizes, origins and extents null for a
     * statistic, units null for an image, the statistics' values by name, and the map from each post-processing function
     * of {@code outputContext} to the image it uses, built here as the reader builds it (PP-2).
     *
     * @throws ExpressionException a post-processing function's expression cannot be flattened (as RPC's reader would fail)
     */
    public static DataProcessingOutputInfo toInfo(PostProcessingInfo dto, VCDataIdentifier id, OutputContext outputContext)
            throws ExpressionException {
        int n = dto.statistics().size() + dto.images().size();
        String[] names = new String[n];
        ISize[] sizes = new ISize[n];
        Origin[] origins = new Origin[n];
        Extent[] extents = new Extent[n];
        String[] units = new String[n];
        PostProcessDataType[] types = new PostProcessDataType[n];
        HashMap<String, double[]> statValues = new HashMap<>();
        int i = 0;
        for (PostProcessingStatistic s : dto.statistics()) {
            names[i] = s.name();
            units[i] = s.unit();
            types[i] = PostProcessDataType.statistic;
            statValues.put(s.name(), unboxed(s.values()));
            i++;
        }
        for (PostProcessingImage im : dto.images()) {
            names[i] = im.name();
            types[i] = PostProcessDataType.image;
            sizes[i] = new ISize(im.sizeX(), im.sizeY(), im.sizeZ());
            origins[i] = new Origin(im.originX(), im.originY(), im.originZ());
            extents[i] = new Extent(im.extentX(), im.extentY(), im.extentZ());
            i++;
        }
        DataProcessingOutputInfo info = new DataProcessingOutputInfo(id, names, sizes, unboxed(dto.times()), units, types,
                origins, extents, statValues);
        return DataProcessingOutputInfo.withFunctionMap(info, outputContext);
    }

    /** The image of {@code info} named {@code name}, or null. */
    public static PostProcessingImage imageOf(PostProcessingInfo info, String name) {
        for (PostProcessingImage im : info.images()) {
            if (im.name().equals(name)) {
                return im;
            }
        }
        return null;
    }

    /** The catalogue's post-processing times as an array (RPC's {@code getVariableTimePoints}). */
    public static double[] unboxedTimes(PostProcessingInfo info) {
        return unboxed(info.times());
    }

    /** The pixels of an image. */
    public static long pixelCount(PostProcessingImage image) {
        return (long) image.sizeX() * image.sizeY() * image.sizeZ();
    }

    // ------------------------------------------------------------------ P2: image values

    /** P2's request against the catalogue: the variable is an image, the time index is one of its times. */
    public static List<FieldError> validateImage(PostProcessingInfo info, String variable, int timeIndex) {
        List<FieldError> errors = new ArrayList<>();
        if (imageOf(info, variable) == null) {
            errors.add(new FieldError(VARIABLE_PARAM, FieldValuesMapper.UNKNOWN_NAME, "'" + variable + "' is not an image "
                    + "variable of the post-processing results (…/post-processing lists their images)."));
        }
        if (timeIndex < 0 || timeIndex >= info.times().size()) {
            errors.add(new FieldError("timeIndex", FieldError.OUT_OF_RANGE, "timeIndex " + timeIndex + " is not an index "
                    + "into the " + info.times().size() + " post-processing times."));
        }
        return errors;
    }

    /** Domain to wire: one time's values of an image ({@code DataProcessingOutputDataValues.getDataValues()[0]}). */
    public static PostProcessingImageValues toDto(String variable, int timeIndex, double time, String valuesVersion,
                                                  double[] values) {
        return new PostProcessingImageValues(variable, timeIndex, time, valuesVersion, boxed(values));
    }

    /** P2's Arrow form: one float64 column {@value #VALUE_COLUMN}, the request's identity in the metadata. */
    public static ArrowStream toArrow(PostProcessingImageValues v, int batchValues) {
        Map<String, String> md = new HashMap<>();
        md.put(META_VARIABLE, v.variable());
        md.put(META_TIME_INDEX, Integer.toString(v.timeIndex()));
        md.put(META_TIME, Double.toString(v.time()));
        md.put(META_VALUES_VERSION, v.valuesVersion());
        return ArrowStream.float64Column(VALUE_COLUMN, unboxed(v.values()), null, md, batchValues);
    }

    /** Wire to wire: P2's Arrow form read back ({@link #toArrow(PostProcessingImageValues, int)}), row count checked. */
    public static PostProcessingImageValues imageValuesFromArrow(InputStream in) throws IOException {
        List<Double> all = new ArrayList<>();
        Schema schema = ArrowStream.read(in, batch -> {
            FieldVector fv = batch.getVector(VALUE_COLUMN);
            if (!(fv instanceof Float8Vector f)) {
                throw new IOException("the stream has no float64 " + VALUE_COLUMN + " column: not a post-processing image");
            }
            for (int i = 0; i < batch.getRowCount(); i++) {
                if (f.isNull(i)) {
                    throw new IOException("a post-processing image value is never missing");
                }
                all.add(f.get(i));
            }
        });
        Map<String, String> md = schema.getCustomMetadata();
        if (md == null) {
            throw new IOException("the stream has no metadata: not a post-processing image");
        }
        try {
            return new PostProcessingImageValues(required(md, META_VARIABLE), Integer.parseInt(required(md, META_TIME_INDEX)),
                    Double.parseDouble(required(md, META_TIME)), required(md, META_VALUES_VERSION),
                    Collections.unmodifiableList(all));
        } catch (NumberFormatException e) {
            throw new IOException("the stream's metadata is not a post-processing image's: " + e.getMessage(), e);
        }
    }

    /**
     * P2's {@code timeIndex} as sent, every occurrence (before anything is resolved): {@code required} when missing or
     * empty, {@code invalid-value} when repeated or not a whole number. Whether it is an index into the post-processing
     * times is {@link #validateImage}'s.
     */
    public static List<FieldError> validateImageQuery(List<String> timeIndex) {
        String param = FieldValuesMapper.TIME_INDEX_PARAM;
        if (timeIndex == null || timeIndex.isEmpty() || timeIndex.get(0) == null || timeIndex.get(0).isEmpty()) {
            return List.of(new FieldError(param, FieldError.REQUIRED,
                    "Send the post-processing time's index into …/post-processing's times."));
        }
        if (timeIndex.size() > 1) {
            return List.of(new FieldError(param, FieldError.INVALID_VALUE, "Send timeIndex once."));
        }
        if (FieldValuesMapper.timeIndexOf(timeIndex.get(0)) == null) {
            return List.of(new FieldError(param, FieldError.INVALID_VALUE,
                    "The time index is a whole number, an index into …/post-processing's times."));
        }
        return List.of();
    }

    /** P3's body over its 64 KB (§5.3): field {@code body}, code {@code too-many}; a negative size is unknown. */
    public static FieldError bodyTooLarge(long bytes) {
        return new FieldError("body", ClientFunctions.TOO_MANY, "The query body is " + (bytes < 0 ? "larger than "
                + ClientFunctions.MAX_BODY_BYTES : bytes) + " bytes; it may be at most " + ClientFunctions.MAX_BODY_BYTES
                + ". Ask for fewer indices per query.");
    }

    // ------------------------------------------------------------------ P3: time series at pixels

    /**
     * P3's body on its own (before resolution): required fields, 1 to {@value #MAX_VARIABLES} variables, one index list
     * per variable, at most {@value #MAX_INDICES} indices in all, none negative, the window ordered, step at least 1.
     */
    public static List<FieldError> validateQuery(PostProcessingTimeSeriesQuery q) {
        List<FieldError> errors = new ArrayList<>();
        if (q == null) {
            errors.add(new FieldError("body", FieldError.REQUIRED, "The query body is required."));
            return errors;
        }
        if (q.variables() == null || q.variables().isEmpty()) {
            errors.add(new FieldError(VARIABLES, FieldError.REQUIRED, "At least one image variable is required."));
        } else if (q.variables().size() > MAX_VARIABLES) {
            errors.add(new FieldError(VARIABLES, ClientFunctions.TOO_MANY, "A query reads at most " + MAX_VARIABLES
                    + " variables; it names " + q.variables().size() + "."));
        } else {
            for (int v = 0; v < q.variables().size(); v++) {
                if (q.variables().get(v) == null || q.variables().get(v).isEmpty()) {
                    errors.add(new FieldError(VARIABLES + "[" + v + "]", FieldError.REQUIRED, "A variable name is required."));
                }
            }
        }
        if (q.indices() == null) {
            errors.add(new FieldError(INDICES, FieldError.REQUIRED, "The pixel indices of each variable are required."));
        } else {
            if (q.variables() != null && q.indices().size() != q.variables().size()) {
                errors.add(new FieldError(INDICES, FieldError.INVALID_VALUE, "indices has " + q.indices().size()
                        + " lists; it needs one per variable (" + q.variables().size() + ")."));
            }
            long total = 0;
            for (int v = 0; v < q.indices().size(); v++) {
                List<Integer> list = q.indices().get(v);
                if (list == null || list.isEmpty()) {
                    errors.add(new FieldError(INDICES + "[" + v + "]", FieldError.REQUIRED, "Each variable needs at least "
                            + "one pixel index."));
                    continue;
                }
                total += list.size();
                for (int i = 0; i < list.size(); i++) {
                    if (list.get(i) == null || list.get(i) < 0) {
                        errors.add(new FieldError(INDICES + "[" + v + "][" + i + "]", FieldError.INVALID_VALUE,
                                "A pixel index is a number at least 0."));
                        break;
                    }
                }
            }
            if (total > MAX_INDICES) {
                errors.add(new FieldError(INDICES, ClientFunctions.TOO_MANY, "A query reads at most " + MAX_INDICES
                        + " pixel indices in all; it has " + total + "."));
            }
        }
        if (q.fromTimeIndex() == null) {
            errors.add(new FieldError(FROM_TIME_INDEX, FieldError.REQUIRED, "fromTimeIndex is required."));
        } else if (q.fromTimeIndex() < 0) {
            errors.add(new FieldError(FROM_TIME_INDEX, FieldError.OUT_OF_RANGE, "fromTimeIndex is at least 0."));
        }
        if (q.toTimeIndex() == null) {
            errors.add(new FieldError(TO_TIME_INDEX, FieldError.REQUIRED, "toTimeIndex is required."));
        } else if (q.fromTimeIndex() != null && q.toTimeIndex() < q.fromTimeIndex()) {
            errors.add(new FieldError(TO_TIME_INDEX, FieldError.OUT_OF_RANGE, "toTimeIndex is before fromTimeIndex."));
        }
        if (q.step() != null && q.step() < 1) {
            errors.add(new FieldError(STEP, FieldError.INVALID_VALUE, "step is at least 1."));
        }
        return errors;
    }

    /** P3's body against the catalogue: each variable an image, each index one of its pixels, the window in its times. */
    public static List<FieldError> validate(PostProcessingInfo info, PostProcessingTimeSeriesQuery q) {
        List<FieldError> errors = new ArrayList<>();
        for (int v = 0; v < q.variables().size(); v++) {
            PostProcessingImage im = imageOf(info, q.variables().get(v));
            if (im == null) {
                errors.add(new FieldError(VARIABLES + "[" + v + "]", FieldValuesMapper.UNKNOWN_NAME, "'" + q.variables().get(v)
                        + "' is not an image variable of the post-processing results (…/post-processing lists them)."));
                continue;
            }
            long pixels = pixelCount(im);
            List<Integer> list = q.indices().get(v);
            for (int i = 0; i < list.size(); i++) {
                if (list.get(i) >= pixels) {
                    errors.add(new FieldError(INDICES + "[" + v + "][" + i + "]", FieldError.OUT_OF_RANGE, "Pixel index "
                            + list.get(i) + " is outside '" + im.name() + "''s " + pixels + " pixels."));
                    break;
                }
            }
        }
        if (q.toTimeIndex() >= info.times().size()) {
            errors.add(new FieldError(TO_TIME_INDEX, FieldError.OUT_OF_RANGE, "toTimeIndex " + q.toTimeIndex()
                    + " is not an index into the " + info.times().size() + " post-processing times."));
        }
        return errors;
    }

    /** The post-processing time indexes P3 reads: {@code fromTimeIndex}, every {@code step}-th, up to {@code toTimeIndex}. */
    public static int[] timeIndexes(PostProcessingTimeSeriesQuery q) {
        int step = q.step() == null ? 1 : q.step();
        int n = (q.toTimeIndex() - q.fromTimeIndex()) / step + 1;
        int[] t = new int[n];
        for (int i = 0; i < n; i++) {
            t[i] = q.fromTimeIndex() + i * step;
        }
        return t;
    }

    /** The values P3 answers: one per column (variable and index) per time read. */
    public static long valueCount(PostProcessingTimeSeriesQuery q) {
        long columns = 0;
        for (List<Integer> list : q.indices()) {
            columns += list.size();
        }
        return columns * timeIndexes(q).length;
    }

    /**
     * The request RPC's reader answers for P3 ({@code DataProcessingOutputTimeSeriesOP}): the variables and indices, the
     * window as the post-processing times at its ends, the step; no statistics, no job (no data-job events).
     */
    public static TimeSeriesJobSpec toJobSpec(PostProcessingTimeSeriesQuery q, List<Double> times) {
        String[] variables = q.variables().toArray(new String[0]);
        int[][] indices = new int[q.indices().size()][];
        for (int v = 0; v < indices.length; v++) {
            indices[v] = q.indices().get(v).stream().mapToInt(Integer::intValue).toArray();
        }
        return new TimeSeriesJobSpec(variables, indices, null, times.get(q.fromTimeIndex()),
                q.step() == null ? 1 : q.step(), times.get(q.toTimeIndex()), null);
    }

    /**
     * Domain to wire: RPC's {@code TSJobResultsNoStats} ({@code values[var][1 + index][time]}) for the query's time
     * indexes.
     *
     * @throws IllegalArgumentException the results' times are not the window's (the reader selected other times)
     */
    public static PostProcessingTimeSeries toDto(TSJobResultsNoStats r, PostProcessingTimeSeriesQuery q, List<Double> times) {
        int[] timeIndexes = timeIndexes(q);
        double[] read = r.getTimes();
        if (read == null || read.length != timeIndexes.length) {
            throw new IllegalArgumentException("the post-processing time series read " + (read == null ? 0 : read.length)
                    + " times, not the window's " + timeIndexes.length);
        }
        List<Integer> ti = new ArrayList<>(timeIndexes.length);
        List<Double> t = new ArrayList<>(timeIndexes.length);
        for (int i = 0; i < timeIndexes.length; i++) {
            double expected = times.get(timeIndexes[i]);
            if (Double.doubleToLongBits(read[i]) != Double.doubleToLongBits(expected)) {
                throw new IllegalArgumentException("the post-processing time series read time " + read[i] + " where the "
                        + "window has " + expected);
            }
            ti.add(timeIndexes[i]);
            t.add(read[i]);
        }
        List<PostProcessingTimeSeriesColumn> columns = new ArrayList<>();
        for (int v = 0; v < q.variables().size(); v++) {
            double[][] values = r.getTimesAndValues(v);
            List<Integer> list = q.indices().get(v);
            if (values.length != list.size() + 1) {
                throw new IllegalArgumentException("the post-processing time series has " + (values.length - 1)
                        + " rows for " + q.variables().get(v) + ", not " + list.size());
            }
            for (int i = 0; i < list.size(); i++) {
                columns.add(new PostProcessingTimeSeriesColumn(q.variables().get(v), list.get(i), boxed(values[1 + i])));
            }
        }
        return new PostProcessingTimeSeries(List.copyOf(ti), Collections.unmodifiableList(t), List.copyOf(columns));
    }

    /**
     * Wire to domain: the {@code TSJobResultsNoStats} RPC answers for P3's query, {@code values[var][1 + index][time]}
     * with the times in row 0 of each variable, from the answer's columns in the query's order.
     *
     * @throws IllegalArgumentException the columns do not match the query's variables and indices
     */
    public static TSJobResultsNoStats toResults(PostProcessingTimeSeries ts, String[] variables, int[][] indices) {
        double[] times = unboxed(ts.times());
        double[][][] values = new double[variables.length][][];
        int c = 0;
        for (int v = 0; v < variables.length; v++) {
            values[v] = new double[indices[v].length + 1][];
            values[v][0] = times;
            for (int i = 0; i < indices[v].length; i++) {
                if (c >= ts.columns().size()) {
                    throw new IllegalArgumentException("the answer has fewer columns than the query");
                }
                PostProcessingTimeSeriesColumn col = ts.columns().get(c++);
                if (!col.variable().equals(variables[v]) || col.index() != indices[v][i] || col.values().size() != times.length) {
                    throw new IllegalArgumentException("column " + (c - 1) + " is " + col.variable() + "[" + col.index()
                            + "], not " + variables[v] + "[" + indices[v][i] + "] with " + times.length + " values");
                }
                values[v][1 + i] = unboxed(col.values());
            }
        }
        if (c != ts.columns().size()) {
            throw new IllegalArgumentException("the answer has more columns than the query");
        }
        return new TSJobResultsNoStats(variables, indices, times, values);
    }

    /** One entry of {@value #META_COLUMNS}. */
    record ColumnHeader(String variable, int index) {
    }

    /** P3's Arrow form: one row per time read; {@value #TIME_COLUMN}, then one float64 column per (variable, index). */
    public static ArrowStream toArrow(PostProcessingTimeSeries ts, int batchValues) {
        int rows = ts.times().size();
        int cols = ts.columns().size() + 1;
        int batchRows = Math.max(1, batchValues / cols);
        List<Field> fields = new ArrayList<>(cols);
        fields.add(ArrowStream.float64NonNullField(TIME_COLUMN));
        List<ColumnHeader> headers = new ArrayList<>();
        List<double[]> data = new ArrayList<>(cols);
        data.add(unboxed(ts.times()));
        for (PostProcessingTimeSeriesColumn c : ts.columns()) {
            fields.add(ArrowStream.float64NonNullField(c.variable() + "[" + c.index() + "]"));
            headers.add(new ColumnHeader(c.variable(), c.index()));
            data.add(unboxed(c.values()));
        }
        Map<String, String> md = new HashMap<>();
        md.put(META_COLUMNS, json(headers));
        md.put(META_TIME_INDEXES, json(ts.timeIndexes()));
        md.put(ArrowStream.BATCH_ROWS_KEY, Integer.toString(batchRows));
        return new ArrowStream(new Schema(fields, md), rows, (root, sink) -> {
            List<FieldVector> vectors = root.getFieldVectors();
            int n0 = Math.min(batchRows, rows);
            for (FieldVector v : vectors) {
                ((Float8Vector) v).allocateNew(n0);
            }
            int offset = 0;
            do {
                int n = Math.min(batchRows, rows - offset);
                for (int c = 0; c < vectors.size(); c++) {
                    Float8Vector v = (Float8Vector) vectors.get(c);
                    double[] column = data.get(c);
                    for (int i = 0; i < n; i++) {
                        v.set(i, column[offset + i]);
                    }
                    v.setValueCount(n);
                }
                root.setRowCount(n);
                sink.writeBatch(n);
                offset += n;
            } while (offset < rows);
        });
    }

    /** Wire to wire: P3's Arrow form read back ({@link #toArrow(PostProcessingTimeSeries, int)}), row count checked. */
    public static PostProcessingTimeSeries timeSeriesFromArrow(InputStream in) throws IOException {
        List<List<Double>> columns = new ArrayList<>();
        Schema schema = ArrowStream.read(in, batch -> {
            List<FieldVector> vectors = batch.getFieldVectors();
            if (columns.isEmpty()) {
                for (int c = 0; c < vectors.size(); c++) {
                    columns.add(new ArrayList<>());
                }
            }
            if (vectors.size() != columns.size()) {
                throw new IOException("a record batch has " + vectors.size() + " columns, not " + columns.size());
            }
            for (int c = 0; c < vectors.size(); c++) {
                if (!(vectors.get(c) instanceof Float8Vector v)) {
                    throw new IOException("column " + c + " is not float64: not a post-processing time series");
                }
                for (int i = 0; i < batch.getRowCount(); i++) {
                    if (v.isNull(i)) {
                        throw new IOException("a post-processing time series value is never missing");
                    }
                    columns.get(c).add(v.get(i));
                }
            }
        });
        Map<String, String> md = schema.getCustomMetadata();
        if (md == null) {
            throw new IOException("the stream has no metadata: not a post-processing time series");
        }
        List<ColumnHeader> headers;
        List<Integer> timeIndexes;
        try {
            headers = WireJson.MAPPER.readValue(required(md, META_COLUMNS), new TypeReference<List<ColumnHeader>>() { });
            timeIndexes = WireJson.MAPPER.readValue(required(md, META_TIME_INDEXES), new TypeReference<List<Integer>>() { });
        } catch (JsonProcessingException e) {
            throw new IOException("the stream's metadata is not a post-processing time series': " + e.getMessage(), e);
        }
        List<Field> fields = schema.getFields();
        if (fields.size() != headers.size() + 1 || !fields.get(0).getName().equals(TIME_COLUMN)) {
            throw new IOException("the stream's fields do not match its column list");
        }
        int rows = timeIndexes.size();
        List<Double> times = columns.isEmpty() ? List.of() : Collections.unmodifiableList(columns.get(0));
        if (times.size() != rows) {
            throw new IOException("the stream has " + times.size() + " rows for " + rows + " time indexes");
        }
        List<PostProcessingTimeSeriesColumn> out = new ArrayList<>(headers.size());
        for (int c = 0; c < headers.size(); c++) {
            ColumnHeader h = headers.get(c);
            if (!fields.get(c + 1).getName().equals(h.variable() + "[" + h.index() + "]")) {
                throw new IOException("field " + (c + 1) + " does not match its column list");
            }
            out.add(new PostProcessingTimeSeriesColumn(h.variable(), h.index(),
                    columns.isEmpty() ? List.of() : Collections.unmodifiableList(columns.get(c + 1))));
        }
        return new PostProcessingTimeSeries(List.copyOf(timeIndexes), times, List.copyOf(out));
    }

    // ------------------------------------------------------------------ helpers

    private static String[] units(DataProcessingOutputInfo info) {
        // the stored array, as RPC carries it: getVariableUnits turns "" into null and fails on a null unit
        return info.getVariableUnitsAsStored();
    }

    static List<Double> boxed(double[] values) {
        if (values == null) {
            return List.of();
        }
        List<Double> out = new ArrayList<>(values.length);
        for (double d : values) {
            out.add(d);
        }
        return Collections.unmodifiableList(out);
    }

    static double[] unboxed(List<Double> values) {
        double[] out = new double[values.size()];
        for (int i = 0; i < out.length; i++) {
            out[i] = values.get(i);
        }
        return out;
    }

    private static String json(Object o) {
        try {
            return WireJson.MAPPER.writeValueAsString(o);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }

    private static String required(Map<String, String> md, String key) throws IOException {
        String v = md.get(key);
        if (v == null) {
            throw new IOException("the stream's metadata lacks " + key);
        }
        return v;
    }
}
