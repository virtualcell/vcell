package org.vcell.api.mapping.data;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import com.fasterxml.jackson.core.type.TypeReference;
import org.apache.arrow.vector.FieldVector;
import org.apache.arrow.vector.Float8Vector;
import org.apache.arrow.vector.IntVector;
import org.apache.arrow.vector.types.pojo.Field;
import org.apache.arrow.vector.types.pojo.Schema;
import org.vcell.api.dto.data.DatasetInfo;
import org.vcell.api.dto.data.DatasetVariable;
import org.vcell.api.dto.data.ElementRanges;
import org.vcell.api.dto.data.IndexPoints;
import org.vcell.api.dto.data.PointSpec;
import org.vcell.api.dto.data.RegionSpec;
import org.vcell.api.dto.data.RegionStatistics;
import org.vcell.api.dto.data.RegionStatisticsQuery;
import org.vcell.api.dto.data.RegionStatisticsRequest;
import org.vcell.api.dto.data.RegionStatisticsValues;
import org.vcell.api.dto.data.ResultsFormat;
import org.vcell.api.dto.data.TimeSeries;
import org.vcell.api.dto.data.TimeSeriesQuery;
import org.vcell.api.dto.data.TimeSeriesRequest;
import org.vcell.api.dto.data.TimeSeriesValues;
import org.vcell.api.dto.data.TimeWindow;
import org.vcell.api.dto.data.VariableKind;
import org.vcell.api.dto.problem.FieldError;
import org.vcell.api.mapping.arrow.ArrowStream;
import org.vcell.api.mapping.events.WireJson;
import org.vcell.util.document.TSJobResultsNoStats;
import org.vcell.util.document.TSJobResultsSpaceStats;
import org.vcell.util.document.TimeSeriesJobSpec;
import org.vcell.util.document.VCDataJobID;

import cbit.vcell.solvers.CartesianMesh;

/**
 * Time series and region statistics (RPC D16, {@code getTimeSeriesValues}) between the wire and the domain
 * (docs/api-v2-time-series-design.md §3, §4; build step 3): the queries' checks, a query to the
 * {@link TimeSeriesJobSpec} {@code DataSetControllerImpl} answers, its {@code TSJobResults*} to the answers, the
 * answers' Arrow form, and, for the desktop, a {@code TimeSeriesJobSpec} to a query and an answer back to the
 * {@code TSJobResults*} RPC returned.
 *
 * <p><b>Windows</b> (FM-4: a time is an index): {@code fromTimeIndex}, {@code toTimeIndex} inclusive, {@code every};
 * the controller is asked for {@code startTime = times[from]}, {@code endTime = times[to]}, {@code step = every}, which
 * selects exactly the indexes {@code from, from + every, … ≤ to} (saved times strictly increase).
 *
 * <p><b>Statistics</b> are the contract P-4 as written (§0, TS-7): only the elements of a region in its variable's own
 * domain count ({@link #inDomain}); the controller computes them with {@code TimeSeriesRule.V2}.
 */
public final class TimeSeriesMapper {

    /** The most series or regions one query may have (§5.2). */
    public static final int MAX_SERIES = 64;

    /** The most points of one series (§5.2; the field data's index limit). */
    public static final int MAX_POINTS = 65_536;

    /** The field names of the errors. */
    public static final String MESH_ID = "meshId";
    public static final String WINDOW = "window";
    public static final String SERIES = "series";
    public static final String REGIONS = "regions";

    /** Schema metadata keys of the Arrow forms. */
    public static final String META_MESH_ID = "vcell.meshId";
    public static final String META_TIME_INDEXES = "vcell.timeIndexes";
    public static final String META_TIMES = "vcell.times";
    public static final String META_SERIES = "vcell.series";
    public static final String META_REGIONS = "vcell.regions";

    /** The value column of a time series' Arrow form, in {@code [series][point][time]} order. */
    public static final String VALUE_COLUMN = "value";

    /** The columns of region statistics' Arrow form: one row per (region, time). */
    public static final String REGION_COLUMN = "region";
    public static final List<String> STATISTIC_COLUMNS = List.of("min", "max", "mean", "sum", "weightedMean", "integral");

    private TimeSeriesMapper() {
    }

    // ------------------------------------------------------------------ before resolution: the body's shape

    /**
     * The {@code validation-failed} errors of a time-series query as sent, before anything is resolved or read:
     * {@code required}, {@code invalid-value} (an unknown point kind, crossings with several series or of the wrong
     * length, a negative index), {@code out-of-range} (a window going backwards), {@code too-many} (series, points) and
     * the functions' own ({@link ClientFunctions#validateFunctions}). Empty when valid.
     */
    public static List<FieldError> validateQuery(TimeSeriesQuery query) {
        List<FieldError> errors = new ArrayList<>();
        if (query == null) {
            errors.add(new FieldError(SERIES, FieldError.REQUIRED, "Send the query: meshId, window and series."));
            return errors;
        }
        requireMesh(query.meshId(), errors);
        validateWindow(query.window(), errors);
        List<TimeSeriesRequest> series = query.series();
        if (series == null || series.isEmpty()) {
            errors.add(new FieldError(SERIES, FieldError.REQUIRED, "Send at least one series: a variable and its points."));
        } else if (series.size() > MAX_SERIES) {
            errors.add(new FieldError(SERIES, ClientFunctions.TOO_MANY, "A query may have at most " + MAX_SERIES
                    + " series; it has " + series.size() + "."));
        } else {
            for (int i = 0; i < series.size(); i++) {
                String at = SERIES + "[" + i + "]";
                TimeSeriesRequest s = series.get(i);
                if (s == null) {
                    errors.add(new FieldError(at, FieldError.REQUIRED, "A series is an object with a variable and points."));
                    continue;
                }
                requireVariable(s.variable(), at, errors);
                validatePoints(s.points(), at + ".points", series.size(), errors);
            }
        }
        errors.addAll(ClientFunctions.validateFunctions(query.functions()));
        return errors;
    }

    /**
     * The {@code validation-failed} errors of a region-statistics query as sent: as {@link #validateQuery(TimeSeriesQuery)}
     * for the mesh, the window, the count and the functions; per region {@code required}, {@code invalid-value} (an
     * unknown region kind, a range that is not a pair or goes backwards, a negative index).
     */
    public static List<FieldError> validateQuery(RegionStatisticsQuery query) {
        List<FieldError> errors = new ArrayList<>();
        if (query == null) {
            errors.add(new FieldError(REGIONS, FieldError.REQUIRED, "Send the query: meshId, window and regions."));
            return errors;
        }
        requireMesh(query.meshId(), errors);
        validateWindow(query.window(), errors);
        List<RegionStatisticsRequest> regions = query.regions();
        if (regions == null || regions.isEmpty()) {
            errors.add(new FieldError(REGIONS, FieldError.REQUIRED, "Send at least one region: a variable and its elements."));
        } else if (regions.size() > MAX_SERIES) {
            errors.add(new FieldError(REGIONS, ClientFunctions.TOO_MANY, "A query may have at most " + MAX_SERIES
                    + " regions; it has " + regions.size() + "."));
        } else {
            for (int i = 0; i < regions.size(); i++) {
                String at = REGIONS + "[" + i + "]";
                RegionStatisticsRequest r = regions.get(i);
                if (r == null) {
                    errors.add(new FieldError(at, FieldError.REQUIRED, "A region is an object with a variable and a region."));
                    continue;
                }
                requireVariable(r.variable(), at, errors);
                validateRegion(r.region(), at + ".region", errors);
            }
        }
        errors.addAll(ClientFunctions.validateFunctions(query.functions()));
        return errors;
    }

    static void requireMesh(String meshId, List<FieldError> errors) {
        if (meshId == null || meshId.isEmpty()) {
            errors.add(new FieldError(MESH_ID, FieldError.REQUIRED, "Name the mesh the indexes refer to (info.meshes)."));
        }
    }

    static void requireVariable(String variable, String at, List<FieldError> errors) {
        if (variable == null || variable.isEmpty()) {
            errors.add(new FieldError(at + ".variable", FieldError.REQUIRED,
                    "Name the variable, stored function or one of the functions of the query."));
        }
    }

    static void validateWindow(TimeWindow window, List<FieldError> errors) {
        if (window == null) {
            errors.add(new FieldError(WINDOW, FieldError.REQUIRED, "Send the window: fromTimeIndex and toTimeIndex."));
            return;
        }
        if (window.fromTimeIndex() == null) {
            errors.add(new FieldError(WINDOW + ".fromTimeIndex", FieldError.REQUIRED, "Send the first saved time's index."));
        } else if (window.fromTimeIndex() < 0) {
            errors.add(new FieldError(WINDOW + ".fromTimeIndex", FieldError.OUT_OF_RANGE, "A time index is 0 or more."));
        }
        if (window.toTimeIndex() == null) {
            errors.add(new FieldError(WINDOW + ".toTimeIndex", FieldError.REQUIRED, "Send the last saved time's index."));
        } else if (window.fromTimeIndex() != null && window.toTimeIndex() < window.fromTimeIndex()) {
            errors.add(new FieldError(WINDOW + ".toTimeIndex", FieldError.OUT_OF_RANGE,
                    "toTimeIndex must be at or after fromTimeIndex."));
        }
        if (window.every() != null && window.every() < 1) {
            errors.add(new FieldError(WINDOW + ".every", FieldError.INVALID_VALUE, "every is 1 or more."));
        }
    }

    static void validatePoints(PointSpec points, String at, int seriesCount, List<FieldError> errors) {
        if (points == null) {
            errors.add(new FieldError(at, FieldError.REQUIRED, "Send the points."));
            return;
        }
        if (!(points instanceof IndexPoints p) || !IndexPoints.KIND.equals(points.kind())) {
            errors.add(new FieldError(at + ".kind", FieldError.INVALID_VALUE, "Points are of kind '" + IndexPoints.KIND
                    + "'; '" + points.kind() + "' is not known."));
            return;
        }
        validateIndexPoints(p, at, seriesCount, errors);
    }

    /** An {@link IndexPoints}' own errors: the indexes and, with {@code seriesCount} series, its crossings. */
    static void validateIndexPoints(IndexPoints p, String at, int seriesCount, List<FieldError> errors) {
        if (p.indices() == null || p.indices().isEmpty()) {
            errors.add(new FieldError(at + ".indices", FieldError.REQUIRED, "Send at least one element index."));
            return;
        }
        if (p.indices().size() > MAX_POINTS) {
            errors.add(new FieldError(at + ".indices", ClientFunctions.TOO_MANY, "At most " + MAX_POINTS
                    + " points a series; it has " + p.indices().size() + "."));
            return;
        }
        for (int i = 0; i < p.indices().size(); i++) {
            Integer index = p.indices().get(i);
            if (index == null || index < 0) {
                errors.add(new FieldError(at + ".indices[" + i + "]", FieldError.INVALID_VALUE,
                        "An element index is a whole number, 0 or more."));
                return;
            }
        }
        if (p.crossingMembraneIndices() != null) {
            if (seriesCount != 1) {
                // RPC applies crossings to variable 0 alone on one path and to every variable on the other (§3.1)
                errors.add(new FieldError(at + ".crossingMembraneIndices", FieldError.INVALID_VALUE,
                        "Crossings are allowed in a query with one series only."));
            } else if (p.crossingMembraneIndices().size() != p.indices().size()) {
                errors.add(new FieldError(at + ".crossingMembraneIndices", FieldError.INVALID_VALUE,
                        "Send one crossing (or -1) per index: " + p.indices().size() + "."));
            } else {
                for (int i = 0; i < p.crossingMembraneIndices().size(); i++) {
                    Integer c = p.crossingMembraneIndices().get(i);
                    if (c == null || c < -1) {
                        errors.add(new FieldError(at + ".crossingMembraneIndices[" + i + "]", FieldError.INVALID_VALUE,
                                "A crossing is a membrane element index, or -1 for none."));
                        return;
                    }
                }
            }
        }
    }

    static void validateRegion(RegionSpec region, String at, List<FieldError> errors) {
        if (region == null) {
            errors.add(new FieldError(at, FieldError.REQUIRED, "Send the region."));
            return;
        }
        if (!(region instanceof ElementRanges r) || !ElementRanges.KIND.equals(region.kind())) {
            errors.add(new FieldError(at + ".kind", FieldError.INVALID_VALUE, "Regions are of kind '" + ElementRanges.KIND
                    + "'; '" + region.kind() + "' is not known."));
            return;
        }
        if (r.ranges() == null || r.ranges().isEmpty()) {
            errors.add(new FieldError(at + ".ranges", FieldError.REQUIRED, "Send at least one range [start, end]."));
            return;
        }
        for (int i = 0; i < r.ranges().size(); i++) {
            List<Integer> range = r.ranges().get(i);
            String ri = at + ".ranges[" + i + "]";
            if (range == null || range.size() != 2 || range.get(0) == null || range.get(1) == null) {
                errors.add(new FieldError(ri, FieldError.INVALID_VALUE, "A range is a pair [start, end]."));
                return;
            }
            if (range.get(0) < 0 || range.get(1) < range.get(0)) {
                errors.add(new FieldError(ri, FieldError.INVALID_VALUE, "A range has 0 <= start <= end."));
                return;
            }
        }
    }

    // ------------------------------------------------------------------ the window

    /** The window's {@code every}: 1 when absent. */
    public static int every(TimeWindow window) {
        return window.every() == null ? 1 : window.every();
    }

    /** The time indexes a window selects: {@code from, from + every, … ≤ to}. */
    public static int[] timeIndexes(TimeWindow window) {
        int from = window.fromTimeIndex();
        int to = window.toTimeIndex();
        int every = every(window);
        int n = (to - from) / every + 1;
        int[] out = new int[n];
        for (int i = 0; i < n; i++) {
            out[i] = from + i * every;
        }
        return out;
    }

    // ------------------------------------------------------------------ against the dataset (before reading)

    /**
     * The number of values a variable of {@code kind} has on {@code mesh} (its array's length): one for a point variable
     * (FM-20); -1 for other kinds.
     */
    public static int arraySize(CartesianMesh mesh, VariableKind kind) {
        return switch (kind) {
            case VOLUME -> mesh.getNumVolumeElements();
            case MEMBRANE -> mesh.getNumMembraneElements();
            case VOLUME_REGION -> mesh.getNumVolumeRegions();
            case MEMBRANE_REGION -> mesh.getNumMembraneRegions();
            case POINT -> 1;
            default -> -1;
        };
    }

    /**
     * The values one series reads from storage per saved time on the controller's <b>indexed</b> path
     * ({@code SimulationData.getSimDataTimeSeries0}, which reads only the requested elements of each saved time's file),
     * as pages of {@link cbit.vcell.simdata.SimDataReader#PAGE_VALUES} (design §5.2, as amended 2026-12-17). Only for
     * results whose saved files are stored in their zips (simulation results): a compressed entry (field data's)
     * inflates everything before the element asked for, which only the whole-field measure bounds.
     * <ul>
     * <li>a stored variable: one pass over the file, its headers' pages and a page per index the previous page does
     * not hold ({@link cbit.vcell.simdata.SimDataReader#valuesRead(int[], int)});</li>
     * <li>a function: one pass reading every argument at each point (twice for a membrane function's volume arguments,
     * near and far), at most two pages per point per argument and never more than the argument's array and a page;</li>
     * <li>membrane crossings: two passes more (the inside and the outside values), each at most two pages per crossing
     * per argument (the variable itself for a stored one).</li>
     * </ul>
     * Elements close together share a page, so a series of a few points reads a few pages per time whatever the mesh's
     * size. The special path (whole fields) is {@code arraySize} and the arguments' sizes per time instead, and the
     * indexed measure is never more than that (on a small mesh a page is more than the file holds).
     *
     * @param points        the series' element indices
     * @param arraySize     the size of its variable's array
     * @param argumentSizes for a function, the size of each array it reads (as the special path counts them); empty
     *                      for a stored variable
     * @param crossings     the series' membrane crossings (0 for none)
     * @param blocks        the variables a saved time's file holds (its stored variables): each pass reads their
     *                      headers, a page per ~60
     */
    public static long indexedValuesReadPerTime(int[] points, long arraySize, long[] argumentSizes, int crossings,
                                                int blocks) {
        // the headers' pages of one pass
        long header = cbit.vcell.simdata.SimDataReader.valuesRead(new int[0], blocks);
        long read;
        long[] crossed;
        if (argumentSizes.length == 0) {
            read = cbit.vcell.simdata.SimDataReader.valuesRead(points, blocks);
            crossed = new long[]{arraySize};
        } else {
            read = header + pagesAtMost(2L * points.length, argumentSizes);
            crossed = argumentSizes;
        }
        if (crossings > 0) {
            long pass = saturatingAdd(header, pagesAtMost(2L * crossings, crossed));
            read = saturatingAdd(read, saturatingAdd(pass, pass));
        }
        // never more than the whole-field measure: on a small mesh a page holds more than the file has
        long whole = Math.max(arraySize, 0);
        for (long a : argumentSizes) {
            whole = saturatingAdd(whole, Math.max(a, 0));
        }
        return Math.min(read, Math.max(whole, 1));
    }

    /** At most {@code indexes} pages of each array, and never more than the array and one page. */
    private static long pagesAtMost(long indexes, long[] sizes) {
        long page = cbit.vcell.simdata.SimDataReader.PAGE_VALUES;
        long values = 0;
        for (long size : sizes) {
            values = saturatingAdd(values, Math.min(indexes > Long.MAX_VALUE / page ? Long.MAX_VALUE : indexes * page,
                    Math.max(size, 0) + page));
        }
        return values;
    }

    private static long saturatingAdd(long a, long b) {
        long r = a + b;
        return r < 0 ? Long.MAX_VALUE : r;
    }

    /** The crossings of a series ({@code -1} marks a point without one), as the controller counts them. */
    public static int crossingCount(int[] crossingMembraneIndices) {
        int n = 0;
        for (int i = 0; crossingMembraneIndices != null && i < crossingMembraneIndices.length; i++) {
            n += crossingMembraneIndices[i] != -1 ? 1 : 0;
        }
        return n;
    }

    /**
     * The errors of one variable of a query against the dataset's view {@code info} (with the query's functions added):
     * {@code not-spatial}, {@code unsupported-variable} (a format or a kind without element values here: contour,
     * post-processing), {@code unknown-name}. Null when the variable is served.
     */
    public static FieldError variableError(DatasetInfo info, String variable, String at) {
        if (info.format() == ResultsFormat.NONSPATIAL) {
            return new FieldError(at, FieldValuesMapper.NOT_SPATIAL, "These results are not spatial: they have no time "
                    + "series at points.");
        }
        DatasetVariable v = FieldValuesMapper.variableOf(info, variable);
        if (v == null) {
            return new FieldError(at, FieldValuesMapper.UNKNOWN_NAME, "The results have no variable or function named '"
                    + variable + "'.");
        }
        if (v.kind() == VariableKind.NONSPATIAL) {
            return new FieldError(at, FieldValuesMapper.NOT_SPATIAL, "'" + variable + "' is not spatial.");
        }
        if (!FieldValuesMapper.FIELD_KINDS.contains(v.kind())) {
            return new FieldError(at, FieldValuesMapper.UNSUPPORTED_VARIABLE, "Time series of a " + v.kind().value()
                    + " variable are not available here.");
        }
        return null;
    }

    /** The {@code out-of-range} errors of a window against {@code times} saved times. */
    public static List<FieldError> validateWindow(TimeWindow window, int times) {
        List<FieldError> errors = new ArrayList<>();
        if (window.toTimeIndex() >= times) {
            errors.add(new FieldError(WINDOW + ".toTimeIndex", FieldError.OUT_OF_RANGE, times == 0
                    ? "The results have no saved times." : "A time index is from 0 to " + (times - 1) + "."));
        }
        return errors;
    }

    /**
     * The errors of a time-series query against the dataset's view (with the query's functions) and its mesh:
     * per series the variable ({@link #variableError}; a stored point variable is served too, FM-20: its one value at
     * index 0), each index within the variable's array ({@code out-of-range}),
     * crossings on a volume or volume-region variable only ({@code wrong-domain}) and within the membrane elements; the
     * window within the saved times.
     */
    public static List<FieldError> validate(DatasetInfo info, CartesianMesh mesh, TimeSeriesQuery query) {
        List<FieldError> errors = validateWindow(query.window(), info.times() == null ? 0 : info.times().size());
        for (int i = 0; i < query.series().size(); i++) {
            TimeSeriesRequest s = query.series().get(i);
            String at = SERIES + "[" + i + "]";
            boolean point = FieldValuesMapper.isStoredPoint(FieldValuesMapper.variableOf(info, s.variable()))
                    && info.format() != ResultsFormat.NONSPATIAL;
            FieldError e = point ? null : variableError(info, s.variable(), at + ".variable");
            if (e != null) {
                errors.add(e);
                continue;
            }
            VariableKind kind = FieldValuesMapper.variableOf(info, s.variable()).kind();
            IndexPoints p = (IndexPoints) s.points();
            FieldError range = indexRange(p.indices(), arraySize(mesh, kind), kind, at + ".points.indices");
            if (range != null) {
                errors.add(range);
            }
            if (p.crossingMembraneIndices() != null && range == null) {
                FieldError c = crossingsError(mesh, kind, s.variable(), p.indices(), p.crossingMembraneIndices(),
                        at + ".points.crossingMembraneIndices");
                if (c != null) {
                    errors.add(c);
                }
            }
        }
        return errors;
    }

    /**
     * The error of a series' or line scan's crossings against the mesh, or null: crossings are for a volume variable
     * (not a volume-region one: the crossing adjustment compares element indexes); each is -1 or a membrane element
     * ({@code out-of-range}) beside its sample's volume element, inside or outside ({@code invalid-value}): what the
     * controller's crossing adjustment matches, which otherwise fails as a 500. The indexes are already in range.
     */
    public static FieldError crossingsError(CartesianMesh mesh, VariableKind kind, String variable, List<Integer> indices,
                                            List<Integer> crossings, String at) {
        if (kind != VariableKind.VOLUME) {
            return new FieldError(at, FieldValuesMapper.WRONG_DOMAIN, "Crossings are for a volume variable; '" + variable
                    + "' is " + kind.value() + ".");
        }
        int membranes = mesh.getNumMembraneElements();
        for (int j = 0; j < crossings.size(); j++) {
            int c = crossings.get(j);
            if (c >= membranes) {
                return new FieldError(at + "[" + j + "]", FieldError.OUT_OF_RANGE, "A membrane element index is from 0 to "
                        + (membranes - 1) + ", or -1.");
            }
            if (c >= 0) {
                cbit.vcell.solvers.MembraneElement m = mesh.getMembraneElements()[c];
                int index = indices.get(j);
                if (m.getInsideVolumeIndex() != index && m.getOutsideVolumeIndex() != index) {
                    return new FieldError(at + "[" + j + "]", FieldError.INVALID_VALUE, "Membrane element " + c
                            + " is not beside volume element " + index + ": a crossing is a membrane of its sample.");
                }
            }
        }
        return null;
    }

    /** {@code crossings} as the controller takes them: null when none is a membrane element (all -1, or none sent). */
    static int[] crossingsOrNull(List<Integer> crossings) {
        if (crossings == null) {
            return null;
        }
        for (Integer c : crossings) {
            if (c >= 0) {
                return ints(crossings);
            }
        }
        return null;
    }

    /** As {@link #validate(DatasetInfo, CartesianMesh, TimeSeriesQuery)}, for a region-statistics query's regions. */
    public static List<FieldError> validate(DatasetInfo info, CartesianMesh mesh, RegionStatisticsQuery query) {
        List<FieldError> errors = validateWindow(query.window(), info.times() == null ? 0 : info.times().size());
        for (int i = 0; i < query.regions().size(); i++) {
            RegionStatisticsRequest r = query.regions().get(i);
            String at = REGIONS + "[" + i + "]";
            FieldError e = variableError(info, r.variable(), at + ".variable");
            if (e != null) {
                errors.add(e);
                continue;
            }
            VariableKind kind = FieldValuesMapper.variableOf(info, r.variable()).kind();
            if (kind == VariableKind.VOLUME_REGION || kind == VariableKind.MEMBRANE_REGION) {
                // the controller weighs a region variable's values by the volumes or areas of the mesh elements of
                // the same index, not of the regions: not served until it weighs them by region (RPC answers them)
                errors.add(new FieldError(at + ".variable", FieldValuesMapper.UNSUPPORTED_VARIABLE, "Statistics of a "
                        + kind.value() + " variable are not available here; ask for its time series."));
                continue;
            }
            int size = arraySize(mesh, kind);
            long elements = elementCount((ElementRanges) r.region());
            if (elements > size) {
                // RPC's region is a set of the variable's elements; ranges may repeat one, but not past their number
                errors.add(new FieldError(at + ".region.ranges", ClientFunctions.TOO_MANY, "A region has at most "
                        + size + " elements, the variable's values; it has " + elements + "."));
                continue;
            }
            for (List<Integer> range : ((ElementRanges) r.region()).ranges()) {
                if (range.get(1) >= size) {
                    errors.add(new FieldError(at + ".region.ranges", FieldError.OUT_OF_RANGE, "A " + kind.value()
                            + " index is from 0 to " + (size - 1) + "."));
                    break;
                }
            }
        }
        return errors;
    }

    private static FieldError indexRange(List<Integer> indices, int size, VariableKind kind, String at) {
        for (int j = 0; j < indices.size(); j++) {
            if (indices.get(j) >= size) {
                return new FieldError(at + "[" + j + "]", FieldError.OUT_OF_RANGE, "A " + kind.value()
                        + " index is from 0 to " + (size - 1) + ".");
            }
        }
        return null;
    }

    /** The elements of a region's ranges, in order (a run-length decoding: repeats kept). */
    public static int[] indices(ElementRanges region) {
        long n = elementCount(region);
        if (n > Integer.MAX_VALUE - 8) {
            throw new IllegalArgumentException("a region of " + n + " elements");
        }
        int[] out = new int[(int) n];
        int k = 0;
        for (List<Integer> range : region.ranges()) {
            for (int e = range.get(0); e <= range.get(1); e++) {
                out[k++] = e;
            }
        }
        return out;
    }

    /** The number of elements of a region's ranges, without decoding them. */
    public static long elementCount(ElementRanges region) {
        long n = 0;
        for (List<Integer> range : region.ranges()) {
            n += (long) range.get(1) - range.get(0) + 1;
        }
        return n;
    }

    /** A validation error, built here: vcell-rest constructs no DTO (ApiV2ArchitectureTest). */
    public static FieldError fieldError(String field, String code, String message) {
        return new FieldError(field, code, message);
    }

    /** {@link ClientFunctions#validateDomains} of a time-series query's functions (its domain rule is #8's). */
    public static List<FieldError> validateFunctionDomains(CartesianMesh mesh, ClientFunctions.Resolved resolved,
                                                           List<org.vcell.api.dto.data.FunctionDefinition> functions) {
        return ClientFunctions.validateDomains(mesh, resolved,
                new org.vcell.api.dto.data.FieldValuesQuery(null, null, null, functions));
    }

    /**
     * The elements of a variable that hold no value, which region statistics leave out and count in {@code missingCount}:
     * those outside its domain (FM-5) and {@code noValue}, on Chombo results (FM-8) the elements where a stored variable
     * holds the solver's sentinel or a function evaluates to NaN (null for other formats). The sentinel marks elements
     * covered by the embedded boundary, which does not move, on a mesh that is one for all times, so one time tells them.
     */
    public static java.util.BitSet missingElements(CartesianMesh mesh, VariableKind kind, String domain,
                                                   java.util.BitSet noValue) {
        java.util.BitSet missing = FieldValuesMapper.outsideDomain(mesh, kind, domain);
        if (noValue != null) {
            missing.or(noValue);
        }
        return missing;
    }

    /**
     * P-4's domain rule (§0, TS-7): the elements of {@code indices} in the variable's own domain, in order ({@code outside}
     * is {@link FieldValuesMapper#outsideDomain}'s mask for the variable).
     */
    public static int[] inDomain(int[] indices, BitSet outside) {
        if (outside == null || outside.isEmpty()) {
            return indices;
        }
        int n = 0;
        for (int index : indices) {
            if (!outside.get(index)) {
                n++;
            }
        }
        int[] out = new int[n];
        int k = 0;
        for (int index : indices) {
            if (!outside.get(index)) {
                out[k++] = index;
            }
        }
        return out;
    }

    // ------------------------------------------------------------------ to the controller

    /** The job id of a v2 request: never a background task, so the controller fires no data-job events (TS-5). */
    public static VCDataJobID jobId(org.vcell.util.document.User owner) {
        return VCDataJobID.createVCDataJobID(owner, false);
    }

    /**
     * The request {@code DataSetControllerImpl.getTimeSeriesValues} answers for a time-series query (§4.1): its
     * variables, their indices and crossings (null when no series has any), the window as times.
     */
    public static TimeSeriesJobSpec toJobSpec(TimeSeriesQuery query, List<Double> times, VCDataJobID job) {
        int n = query.series().size();
        String[] names = new String[n];
        int[][] indices = new int[n][];
        int[][] crossings = null;
        for (int i = 0; i < n; i++) {
            TimeSeriesRequest s = query.series().get(i);
            IndexPoints p = (IndexPoints) s.points();
            names[i] = s.variable();
            indices[i] = ints(p.indices());
            int[] c = crossingsOrNull(p.crossingMembraneIndices());
            if (c != null) {
                if (crossings == null) {
                    crossings = new int[n][];
                }
                crossings[i] = c;
            }
        }
        TimeWindow w = query.window();
        return new TimeSeriesJobSpec(names, indices, crossings, times.get(w.fromTimeIndex()), every(w),
                times.get(w.toTimeIndex()), job);
    }

    /** The space-statistics request for {@code indices} per variable (already restricted to each one's domain). */
    public static TimeSeriesJobSpec toStatisticsJobSpec(String[] variables, int[][] indices, TimeWindow window,
                                                        List<Double> times, VCDataJobID job) {
        return new TimeSeriesJobSpec(variables, indices, times.get(window.fromTimeIndex()), every(window),
                times.get(window.toTimeIndex()), true, false, job);
    }

    // ------------------------------------------------------------------ from the controller

    /**
     * Domain to wire: the controller's values as a {@link TimeSeries}, one series per variable of the query, in order.
     *
     * @param kinds per series, its variable's kind
     */
    public static TimeSeries toDto(TSJobResultsNoStats results, String meshId, int[] timeIndexes, List<VariableKind> kinds) {
        requireTimes(results.getTimes(), timeIndexes);
        String[] names = results.getVariableNames();
        List<TimeSeriesValues> series = new ArrayList<>(names.length);
        for (int v = 0; v < names.length; v++) {
            double[][] rows = results.getTimesAndValues(v);   // by position: a query may name a variable twice
            int points = rows.length - 1;
            int times = rows[0].length;
            List<Double> values = new ArrayList<>(points * times);
            for (int p = 0; p < points; p++) {
                for (int t = 0; t < times; t++) {
                    values.add(rows[1 + p][t]);
                }
            }
            series.add(new TimeSeriesValues(names[v], kinds.get(v), points, Collections.unmodifiableList(values)));
        }
        return new TimeSeries(meshId, boxed(timeIndexes), boxed(results.getTimes()), Collections.unmodifiableList(series));
    }

    /**
     * Domain to wire: the controller's space statistics as {@link RegionStatistics}, one per region of the query, in
     * order; {@code counts} and {@code missing} are each region's elements in and outside its variable's domain.
     */
    public static RegionStatistics toDto(TSJobResultsSpaceStats results, String meshId, int[] timeIndexes,
                                         List<VariableKind> kinds, int[] counts, int[] missing) {
        requireTimes(results.getTimes(), timeIndexes);
        String[] names = results.getVariableNames();
        boolean weighted = results.getWeightedMean() != null;
        List<RegionStatisticsValues> regions = new ArrayList<>(names.length);
        for (int v = 0; v < names.length; v++) {
            regions.add(new RegionStatisticsValues(names[v], kinds.get(v), counts[v], missing[v],
                    weighted && results.getTotalSpace() != null ? results.getTotalSpace()[v] : null,
                    boxed(results.getMinimums()[v]), boxed(results.getMaximums()[v]),
                    boxed(results.getUnweightedMean()[v]),
                    weighted ? boxed(results.getWeightedMean()[v]) : null,
                    boxed(results.getUnweightedSum()[v]),
                    weighted && results.getWeightedSum() != null ? boxed(results.getWeightedSum()[v]) : null));
        }
        return new RegionStatistics(meshId, boxed(timeIndexes), boxed(results.getTimes()),
                Collections.unmodifiableList(regions));
    }

    // ------------------------------------------------------------------ Arrow

    /** A time series' values in a stream: {@code [series][point][time]}. */
    /**
     * The controller selected as many times as the window's indexes (its selection compares times, the window counts
     * indexes: they differ only if saved times repeat); otherwise the answer would label values with the wrong times.
     */
    private static void requireTimes(double[] times, int[] timeIndexes) {
        if (times == null || times.length != timeIndexes.length) {
            throw new IllegalStateException("the controller read " + (times == null ? 0 : times.length)
                    + " times for a window of " + timeIndexes.length);
        }
    }

    public static long valueCount(TimeSeries ts) {
        long n = 0;
        for (TimeSeriesValues s : ts.series()) {
            n += s.values().size();
        }
        return n;
    }

    /** One entry of {@value #META_SERIES}. */
    record SeriesHeader(String variable, String kind, int pointCount) {
    }

    /** One entry of {@value #META_REGIONS}. */
    record RegionHeader(String variable, String kind, int count, int missingCount, Double regionSize) {
    }

    /**
     * The Arrow form of a time series (§3.2): one float64 column {@value #VALUE_COLUMN} in {@code [series][point][time]}
     * order, {@code batchValues} a batch; the schema metadata {@value #META_MESH_ID}, {@value #META_TIME_INDEXES} and
     * {@value #META_TIMES} (JSON arrays; Java's {@code Double.toString} round-trips), {@value #META_SERIES} (JSON array
     * of {@code {variable, kind, pointCount}}), and the row count.
     */
    public static ArrowStream toArrow(TimeSeries ts, int batchValues) {
        double[] values = new double[Math.toIntExact(valueCount(ts))];
        int k = 0;
        List<SeriesHeader> headers = new ArrayList<>();
        for (TimeSeriesValues s : ts.series()) {
            for (Double d : s.values()) {
                values[k++] = d;
            }
            headers.add(new SeriesHeader(s.variable(), s.kind().value(), s.pointCount()));
        }
        Map<String, String> md = new HashMap<>();
        md.put(META_MESH_ID, ts.meshId());
        md.put(META_TIME_INDEXES, json(ts.timeIndexes()));
        md.put(META_TIMES, doublesJson(ts.times()));
        md.put(META_SERIES, json(headers));
        return ArrowStream.float64Column(VALUE_COLUMN, values, null, md, batchValues);
    }

    /** Wire to wire: a time series read from its Arrow form ({@link #toArrow(TimeSeries, int)}), row count checked. */
    public static TimeSeries timeSeriesFromArrow(InputStream in) throws IOException {
        List<Double> all = new ArrayList<>();
        Schema schema = ArrowStream.read(in, batch -> {
            FieldVector v = batch.getVector(VALUE_COLUMN);
            if (!(v instanceof Float8Vector f)) {
                throw new IOException("the stream has no float64 " + VALUE_COLUMN + " column: not a time series");
            }
            for (int i = 0; i < batch.getRowCount(); i++) {
                if (f.isNull(i)) {
                    throw new IOException("a time series' value is never missing");
                }
                all.add(f.get(i));
            }
        });
        Map<String, String> md = schema.getCustomMetadata();
        if (md == null || md.get(META_SERIES) == null) {
            throw new IOException("the stream has no " + META_SERIES + ": not a time series");
        }
        List<Integer> timeIndexes = WireJson.MAPPER.readValue(required(md, META_TIME_INDEXES), new TypeReference<>() { });
        List<Double> times = parseDoubles(required(md, META_TIMES));
        List<SeriesHeader> headers = WireJson.MAPPER.readValue(required(md, META_SERIES), new TypeReference<>() { });
        List<TimeSeriesValues> series = new ArrayList<>();
        int k = 0;
        for (SeriesHeader h : headers) {
            int n = h.pointCount() * times.size();
            if (k + n > all.size()) {
                throw new IOException("the stream has fewer values than its series declare");
            }
            series.add(new TimeSeriesValues(h.variable(), VariableKind.fromValue(h.kind()), h.pointCount(),
                    Collections.unmodifiableList(new ArrayList<>(all.subList(k, k + n)))));
            k += n;
        }
        if (k != all.size()) {
            throw new IOException("the stream has more values than its series declare");
        }
        return new TimeSeries(required(md, META_MESH_ID), timeIndexes, times, Collections.unmodifiableList(series));
    }

    /**
     * The Arrow form of region statistics (§3.3): one row per (region, time), region-major; columns {@value #REGION_COLUMN}
     * (int32, the region's index in the query), {@code min}, {@code max}, {@code mean}, {@code sum} and the nullable
     * {@code weightedMean}, {@code integral}; metadata as the time series' plus {@value #META_REGIONS} (JSON array of
     * {@code {variable, kind, count, missingCount, regionSize}}).
     */
    public static ArrowStream toArrow(RegionStatistics rs, int batchRows) {
        int times = rs.times().size();
        int rows = rs.regions().size() * times;
        List<Field> fields = new ArrayList<>();
        fields.add(ArrowStream.int32Field(REGION_COLUMN));
        for (String c : STATISTIC_COLUMNS) {
            fields.add(c.equals("weightedMean") || c.equals("integral") ? ArrowStream.float64Field(c)
                    : ArrowStream.float64NonNullField(c));
        }
        List<RegionHeader> headers = new ArrayList<>();
        for (RegionStatisticsValues r : rs.regions()) {
            headers.add(new RegionHeader(r.variable(), r.kind().value(), r.count(), r.missingCount(), r.regionSize()));
        }
        Map<String, String> md = new HashMap<>();
        md.put(META_MESH_ID, rs.meshId());
        md.put(META_TIME_INDEXES, json(rs.timeIndexes()));
        md.put(META_TIMES, doublesJson(rs.times()));
        md.put(META_REGIONS, json(headers));
        md.put(ArrowStream.BATCH_ROWS_KEY, Integer.toString(batchRows));
        Schema schema = new Schema(fields, md);
        return new ArrowStream(schema, rows, (root, sink) -> {
            IntVector region = (IntVector) root.getVector(REGION_COLUMN);
            Float8Vector[] stats = new Float8Vector[STATISTIC_COLUMNS.size()];
            for (int c = 0; c < stats.length; c++) {
                stats[c] = (Float8Vector) root.getVector(STATISTIC_COLUMNS.get(c));
            }
            int capacity = Math.max(1, Math.min(batchRows, rows));
            region.allocateNew(capacity);
            for (Float8Vector s : stats) {
                s.allocateNew(capacity);
            }
            int row = 0;
            do {
                int n = Math.min(batchRows, rows - row);
                for (int i = 0; i < n; i++) {
                    int r = (row + i) / times;
                    int t = (row + i) % times;
                    RegionStatisticsValues v = rs.regions().get(r);
                    region.set(i, r);
                    stats[0].set(i, v.min().get(t));
                    stats[1].set(i, v.max().get(t));
                    stats[2].set(i, v.mean().get(t));
                    stats[3].set(i, v.sum().get(t));
                    setOrNull(stats[4], i, v.weightedMean() == null ? null : v.weightedMean().get(t));
                    setOrNull(stats[5], i, v.integral() == null ? null : v.integral().get(t));
                }
                region.setValueCount(n);
                for (Float8Vector s : stats) {
                    s.setValueCount(n);
                }
                sink.writeBatch(n);
                row += n;
            } while (row < rows);
        });
    }

    private static void setOrNull(Float8Vector v, int i, Double d) {
        if (d == null) {
            v.set(i, 0.0);
            v.setNull(i);
        } else {
            v.set(i, d);
        }
    }

    /** Wire to wire: region statistics read from their Arrow form, row count checked. */
    public static RegionStatistics regionStatisticsFromArrow(InputStream in) throws IOException {
        List<double[]> rows = new ArrayList<>();
        List<boolean[]> nulls = new ArrayList<>();
        List<Integer> regionOfRow = new ArrayList<>();
        Schema schema = ArrowStream.read(in, batch -> {
            FieldVector rv = batch.getVector(REGION_COLUMN);
            if (!(rv instanceof IntVector region)) {
                throw new IOException("the stream has no int32 " + REGION_COLUMN + " column: not region statistics");
            }
            Float8Vector[] stats = new Float8Vector[STATISTIC_COLUMNS.size()];
            for (int c = 0; c < stats.length; c++) {
                if (!(batch.getVector(STATISTIC_COLUMNS.get(c)) instanceof Float8Vector f)) {
                    throw new IOException("the stream has no float64 " + STATISTIC_COLUMNS.get(c) + " column");
                }
                stats[c] = f;
            }
            for (int i = 0; i < batch.getRowCount(); i++) {
                double[] row = new double[stats.length];
                boolean[] isNull = new boolean[stats.length];
                for (int c = 0; c < stats.length; c++) {
                    isNull[c] = stats[c].isNull(i);
                    row[c] = isNull[c] ? 0 : stats[c].get(i);
                }
                rows.add(row);
                nulls.add(isNull);
                regionOfRow.add(region.get(i));
            }
        });
        Map<String, String> md = schema.getCustomMetadata();
        if (md == null || md.get(META_REGIONS) == null) {
            throw new IOException("the stream has no " + META_REGIONS + ": not region statistics");
        }
        List<Integer> timeIndexes = WireJson.MAPPER.readValue(required(md, META_TIME_INDEXES), new TypeReference<>() { });
        List<Double> times = parseDoubles(required(md, META_TIMES));
        List<RegionHeader> headers = WireJson.MAPPER.readValue(required(md, META_REGIONS), new TypeReference<>() { });
        int t = times.size();
        if (rows.size() != headers.size() * t) {
            throw new IOException("the stream has " + rows.size() + " rows, not one per region and time");
        }
        List<RegionStatisticsValues> regions = new ArrayList<>();
        for (int r = 0; r < headers.size(); r++) {
            List<List<Double>> columns = new ArrayList<>();
            boolean[] allNull = new boolean[STATISTIC_COLUMNS.size()];
            java.util.Arrays.fill(allNull, true);
            for (int c = 0; c < STATISTIC_COLUMNS.size(); c++) {
                List<Double> col = new ArrayList<>(t);
                for (int k = 0; k < t; k++) {
                    int row = r * t + k;
                    if (regionOfRow.get(row) != r) {
                        throw new IOException("row " + row + " is of region " + regionOfRow.get(row) + ", not " + r);
                    }
                    boolean isNull = nulls.get(row)[c];
                    allNull[c] &= isNull;
                    col.add(isNull ? null : rows.get(row)[c]);
                }
                columns.add(Collections.unmodifiableList(col));
            }
            RegionHeader h = headers.get(r);
            regions.add(new RegionStatisticsValues(h.variable(), VariableKind.fromValue(h.kind()), h.count(),
                    h.missingCount(), h.regionSize(), columns.get(0), columns.get(1), columns.get(2),
                    t > 0 && allNull[4] ? null : columns.get(4), columns.get(3), t > 0 && allNull[5] ? null : columns.get(5)));
        }
        return new RegionStatistics(required(md, META_MESH_ID), timeIndexes, times, Collections.unmodifiableList(regions));
    }

    // ------------------------------------------------------------------ the desktop (facade)

    /**
     * A sequence of element indexes as ranges {@code [start, end]}: a run-length encoding that keeps the order and any
     * repeats, so {@link #indices} gives the same sequence back (§3.1: sums depend on the order).
     */
    public static List<List<Integer>> ranges(int[] indices) {
        List<List<Integer>> out = new ArrayList<>();
        int i = 0;
        while (i < indices.length) {
            int start = indices[i];
            int end = start;
            while (i + 1 < indices.length && indices[i + 1] == end + 1) {
                end++;
                i++;
            }
            out.add(List.of(start, end));
            i++;
        }
        return out;
    }

    /**
     * The window of an RPC request over {@code times} (§4.1): {@code startTime} found by {@code Double.equals} (RPC's
     * "Couldn't find startTime" when absent), the last saved time at or before {@code endTime}, {@code step} as
     * {@code every} ({@code step} 0: the start time alone).
     *
     * @throws IllegalArgumentException RPC's message for a start time that is not a saved time
     */
    public static TimeWindow windowOf(TimeSeriesJobSpec spec, double[] times) {
        int from = -1;
        for (int i = 0; i < times.length; i++) {
            if (times[i] == spec.getStartTime()) {   // RPC's comparison (TimeInfo)
                from = i;
                break;
            }
        }
        if (from < 0 || times[from] > spec.getEndTime()) {
            throw new IllegalArgumentException("Couldn't find startTime " + spec.getStartTime());
        }
        if (spec.getStep() == 0) {
            return new TimeWindow(from, from, 1);
        }
        int to = from;
        while (to + 1 < times.length && times[to + 1] <= spec.getEndTime()) {
            to++;
        }
        // the last selected index, so the window's own bound is one it reads
        to = from + ((to - from) / spec.getStep()) * spec.getStep();
        return new TimeWindow(from, to, spec.getStep());
    }

    /**
     * The element indexes of an RPC request, per variable: its {@code indices}, or its {@code roi} sets' bits ascending,
     * computed on a copy ({@code initIndices} on the caller's own request would change it, which RPC never did).
     */
    public static int[][] indicesOf(TimeSeriesJobSpec spec) {
        try {
            java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
            try (java.io.ObjectOutputStream oos = new java.io.ObjectOutputStream(bos)) {
                oos.writeObject(spec);
            }
            TimeSeriesJobSpec copy;
            try (java.io.ObjectInputStream ois = new java.io.ObjectInputStream(new java.io.ByteArrayInputStream(bos.toByteArray()))) {
                copy = (TimeSeriesJobSpec) ois.readObject();
            }
            copy.initIndices();
            return copy.getIndices();
        } catch (IOException | ClassNotFoundException e) {
            throw new IllegalStateException("could not copy a time-series request", e);
        }
    }

    /** The functions of the desktop's {@code OutputContext} as a query sends them (FM-10, {@link FieldValuesMapper#queryOf}). */
    public static List<org.vcell.api.dto.data.FunctionDefinition> functionsOf(cbit.vcell.simdata.OutputContext context) {
        List<org.vcell.api.dto.data.FunctionDefinition> functions = FieldValuesMapper.queryOf(null, 0, null, context).functions();
        return functions == null || functions.isEmpty() ? null : functions;
    }

    /** The time-series query of an RPC request's values ({@code calcSpaceStats} false) over {@code window}. */
    public static TimeSeriesQuery timeSeriesQueryOf(TimeSeriesJobSpec spec, int[][] indices, TimeWindow window,
                                                    String meshId, cbit.vcell.simdata.OutputContext context) {
        String[] names = spec.getVariableNames();
        int[][] crossings = spec.getCrossingMembraneIndices();
        List<TimeSeriesRequest> series = new ArrayList<>(names.length);
        for (int v = 0; v < names.length; v++) {
            int[] c = crossings == null ? null : crossings[v];
            series.add(new TimeSeriesRequest(names[v], new IndexPoints(IndexPoints.KIND, boxed(indices[v]),
                    c == null ? null : boxed(c))));
        }
        return new TimeSeriesQuery(meshId, window, Collections.unmodifiableList(series), functionsOf(context));
    }

    /** The region-statistics query of an RPC request's space statistics over {@code window}. */
    public static RegionStatisticsQuery regionStatisticsQueryOf(TimeSeriesJobSpec spec, int[][] indices, TimeWindow window,
                                                                String meshId, cbit.vcell.simdata.OutputContext context) {
        String[] names = spec.getVariableNames();
        List<RegionStatisticsRequest> regions = new ArrayList<>(names.length);
        for (int v = 0; v < names.length; v++) {
            regions.add(new RegionStatisticsRequest(names[v], new ElementRanges(ElementRanges.KIND, ranges(indices[v]))));
        }
        return new RegionStatisticsQuery(meshId, window, Collections.unmodifiableList(regions), functionsOf(context));
    }

    /**
     * {@code window} split into windows of at most {@code timesPerWindow} selected times each, aligned on its
     * {@code every} (TS-5): their time indexes, concatenated, are the window's.
     */
    public static List<TimeWindow> slices(TimeWindow window, int timesPerWindow) {
        if (timesPerWindow < 1) {
            throw new IllegalArgumentException("a window holds at least one time");
        }
        int every = every(window);
        int total = (window.toTimeIndex() - window.fromTimeIndex()) / every + 1;
        List<TimeWindow> out = new ArrayList<>();
        for (int first = 0; first < total; first += timesPerWindow) {
            int last = Math.min(total, first + timesPerWindow) - 1;
            out.add(new TimeWindow(window.fromTimeIndex() + first * every, window.fromTimeIndex() + last * every, every));
        }
        return out;
    }

    /** Time series of consecutive windows of one request, as one answer (exact: every time is answered alone, §4.2). */
    public static TimeSeries concat(List<TimeSeries> parts) {
        if (parts.size() == 1) {
            return parts.get(0);
        }
        List<Integer> timeIndexes = new ArrayList<>();
        List<Double> times = new ArrayList<>();
        for (TimeSeries p : parts) {
            timeIndexes.addAll(p.timeIndexes());
            times.addAll(p.times());
        }
        List<TimeSeriesValues> series = new ArrayList<>();
        int n = parts.get(0).series().size();
        for (int v = 0; v < n; v++) {
            TimeSeriesValues first = parts.get(0).series().get(v);
            int points = first.pointCount();
            List<Double> values = new ArrayList<>(points * times.size());
            for (int p = 0; p < points; p++) {
                for (TimeSeries part : parts) {
                    int t = part.times().size();
                    values.addAll(part.series().get(v).values().subList(p * t, (p + 1) * t));
                }
            }
            series.add(new TimeSeriesValues(first.variable(), first.kind(), points, Collections.unmodifiableList(values)));
        }
        return new TimeSeries(parts.get(0).meshId(), Collections.unmodifiableList(timeIndexes),
                Collections.unmodifiableList(times), Collections.unmodifiableList(series));
    }

    /** Region statistics of consecutive windows of one request, as one answer. */
    public static RegionStatistics concatStatistics(List<RegionStatistics> parts) {
        if (parts.size() == 1) {
            return parts.get(0);
        }
        List<Integer> timeIndexes = new ArrayList<>();
        List<Double> times = new ArrayList<>();
        for (RegionStatistics p : parts) {
            timeIndexes.addAll(p.timeIndexes());
            times.addAll(p.times());
        }
        List<RegionStatisticsValues> regions = new ArrayList<>();
        int n = parts.get(0).regions().size();
        for (int r = 0; r < n; r++) {
            RegionStatisticsValues first = parts.get(0).regions().get(r);
            List<Double> min = new ArrayList<>(), max = new ArrayList<>(), mean = new ArrayList<>(), sum = new ArrayList<>();
            List<Double> wmean = first.weightedMean() == null ? null : new ArrayList<>();
            List<Double> integral = first.integral() == null ? null : new ArrayList<>();
            for (RegionStatistics part : parts) {
                RegionStatisticsValues v = part.regions().get(r);
                min.addAll(v.min());
                max.addAll(v.max());
                mean.addAll(v.mean());
                sum.addAll(v.sum());
                if (wmean != null) {
                    if (v.weightedMean() == null) {
                        throw new IllegalStateException("weighted statistics in one window and not another");
                    }
                    wmean.addAll(v.weightedMean());
                }
                if (integral != null) {
                    if (v.integral() == null) {
                        throw new IllegalStateException("weighted statistics in one window and not another");
                    }
                    integral.addAll(v.integral());
                }
            }
            regions.add(new RegionStatisticsValues(first.variable(), first.kind(), first.count(), first.missingCount(),
                    first.regionSize(), min, max, mean, wmean, sum, integral));
        }
        return new RegionStatistics(parts.get(0).meshId(), Collections.unmodifiableList(timeIndexes),
                Collections.unmodifiableList(times), Collections.unmodifiableList(regions));
    }

    /** RPC's answer rebuilt from a time series (§4.1): {@code values[v][0]} the times, {@code values[v][1 + p]} a point's. */
    public static TSJobResultsNoStats toResults(TimeSeries ts, String[] names, int[][] indices) {
        double[] times = unboxed(ts.times());
        double[][][] values = new double[ts.series().size()][][];
        for (int v = 0; v < values.length; v++) {
            TimeSeriesValues s = ts.series().get(v);
            values[v] = new double[s.pointCount() + 1][];
            values[v][0] = times.clone();
            for (int p = 0; p < s.pointCount(); p++) {
                double[] row = new double[times.length];
                for (int t = 0; t < times.length; t++) {
                    row[t] = s.values().get(p * times.length + t);
                }
                values[v][1 + p] = row;
            }
        }
        return new TSJobResultsNoStats(names, indices, times, values);
    }

    /** RPC's answer rebuilt from region statistics (§4.1): the weighted ones null when the answer has none. */
    public static TSJobResultsSpaceStats toResults(RegionStatistics rs, String[] names, int[][] indices) {
        int n = rs.regions().size();
        double[][] min = new double[n][];
        double[][] max = new double[n][];
        double[][] mean = new double[n][];
        double[][] wmean = new double[n][];
        double[][] sum = new double[n][];
        double[][] wsum = new double[n][];
        double[] total = new double[n];
        boolean weighted = true;
        for (int v = 0; v < n; v++) {
            RegionStatisticsValues r = rs.regions().get(v);
            min[v] = unboxed(r.min());
            max[v] = unboxed(r.max());
            mean[v] = unboxed(r.mean());
            sum[v] = unboxed(r.sum());
            if (r.weightedMean() == null || r.integral() == null || r.regionSize() == null) {
                weighted = false;
            } else {
                wmean[v] = unboxed(r.weightedMean());
                wsum[v] = unboxed(r.integral());
                total[v] = r.regionSize();
            }
        }
        return new TSJobResultsSpaceStats(names, indices, unboxed(rs.times()), min, max, mean, weighted ? wmean : null,
                sum, weighted ? wsum : null, weighted ? total : null);
    }

    // ------------------------------------------------------------------ helpers

    static int[] ints(List<Integer> list) {
        int[] out = new int[list.size()];
        for (int i = 0; i < out.length; i++) {
            out[i] = list.get(i);
        }
        return out;
    }

    static List<Integer> boxed(int[] a) {
        List<Integer> out = new ArrayList<>(a.length);
        for (int x : a) {
            out.add(x);
        }
        return Collections.unmodifiableList(out);
    }

    static List<Double> boxed(double[] a) {
        List<Double> out = new ArrayList<>(a.length);
        for (double x : a) {
            out.add(x);
        }
        return Collections.unmodifiableList(out);
    }

    static double[] unboxed(List<Double> list) {
        double[] out = new double[list.size()];
        for (int i = 0; i < out.length; i++) {
            out[i] = list.get(i);
        }
        return out;
    }

    private static String json(Object o) {
        try {
            return WireJson.MAPPER.writeValueAsString(o);
        } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Doubles as a JSON array of strings ({@code Double.toString}, which round-trips and names NaN and infinities). */
    private static String doublesJson(List<Double> values) {
        List<String> s = new ArrayList<>(values.size());
        for (Double d : values) {
            s.add(Double.toString(d));
        }
        return json(s);
    }

    private static List<Double> parseDoubles(String jsonArray) throws IOException {
        List<String> s = WireJson.MAPPER.readValue(jsonArray, new TypeReference<>() { });
        List<Double> out = new ArrayList<>(s.size());
        for (String x : s) {
            try {
                out.add(Double.parseDouble(x));
            } catch (NumberFormatException e) {
                throw new IOException("not a time: " + x, e);
            }
        }
        return Collections.unmodifiableList(out);
    }

    private static String required(Map<String, String> md, String key) throws IOException {
        String v = md.get(key);
        if (v == null) {
            throw new IOException("the stream's metadata lacks " + key);
        }
        return v;
    }
}
