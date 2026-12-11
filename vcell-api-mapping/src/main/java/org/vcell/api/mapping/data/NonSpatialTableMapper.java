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
import org.apache.arrow.vector.types.FloatingPointPrecision;
import org.apache.arrow.vector.types.pojo.ArrowType;
import org.apache.arrow.vector.types.pojo.Field;
import org.apache.arrow.vector.types.pojo.FieldType;
import org.apache.arrow.vector.types.pojo.Schema;
import org.vcell.api.dto.data.DatasetInfo;
import org.vcell.api.dto.data.NonSpatialColumn;
import org.vcell.api.dto.data.NonSpatialColumnKind;
import org.vcell.api.dto.data.NonSpatialTable;
import org.vcell.api.dto.data.NonSpatialTableId;
import org.vcell.api.dto.data.ResultsFormat;
import org.vcell.api.dto.problem.FieldError;
import org.vcell.api.mapping.arrow.ArrowStream;
import org.vcell.api.mapping.events.WireJson;
import org.vcell.util.document.VCDataIdentifier;

import cbit.vcell.math.FunctionColumnDescription;
import cbit.vcell.math.ODESolverResultSetColumnDescription;
import cbit.vcell.math.RowColumnResultSet;
import cbit.vcell.parser.Expression;
import cbit.vcell.parser.ExpressionException;
import cbit.vcell.simdata.LangevinBatchResultSet;
import cbit.vcell.solver.ode.ODESimData;
import cbit.vcell.solver.ode.ODESolverResultSet;
import cbit.vcell.util.ColumnDescription;

/**
 * Maps a table of non-spatial results between the wire ({@link NonSpatialTable}, and its Arrow form) and the
 * {@link ODESimData} RPC {@code getODEData} (D6) and {@code getLangevinBatchResultSet} (D7) answer
 * (docs/api-v2-nonspatial-results-design.md §3.1). The only code that knows {@code ODESimData}'s structure, so a
 * domain refactor cannot change the wire (§3: DTO names are the API's).
 *
 * <p><b>Functions</b> (NS-1) travel as their expressions only, exactly the flattened infix of data columns RPC carries;
 * {@link #toODESimData} adds them back through {@code addFunctionColumn}, and {@code extractColumn} evaluates them on
 * the client, NaN on a domain error included, as today.
 *
 * <p><b>The Arrow form</b>: one non-nullable float64 field per data column, in the results' order, with the field
 * metadata {@value #META_DISPLAY_NAME} and (sensitivity columns) {@value #META_PARAMETER_NAME}; function columns are not
 * fields. The schema metadata carries {@value #META_TABLE}, {@value #META_TABLE_VERSION}, {@value #META_MODIFIED},
 * {@value #META_COLUMNS} (the JSON list of every column without values, data columns then function columns, so the
 * stream describes itself), {@value ArrowStream#BATCH_ROWS_KEY} and {@value ArrowStream#ROW_COUNT_KEY}. Record batches
 * hold at most about {@code batchValues} values (rows × data columns).
 */
public final class NonSpatialTableMapper {

    /** The path parameter of {@code GET …/tables/{table}}. */
    public static final String TABLE_PARAM = "table";

    /** Schema metadata keys of the Arrow form (§3.1). */
    public static final String META_TABLE = "vcell.table";
    public static final String META_TABLE_VERSION = "vcell.tableVersion";
    public static final String META_MODIFIED = "vcell.modified";
    public static final String META_COLUMNS = "vcell.columns";

    /** Field metadata keys of a data column in the Arrow form. */
    public static final String META_DISPLAY_NAME = "vcell.displayName";
    public static final String META_PARAMETER_NAME = "vcell.parameterName";

    /** {@code validation-failed} code: results that are not non-spatial have no tables (§5.4). */
    public static final String NOT_NONSPATIAL = org.vcell.api.dto.problem.FieldError.NOT_NONSPATIAL;

    /** The batch tables, in {@code info.outputs.tables} order, with the Langevin file each is read from. */
    private static final Map<NonSpatialTableId, LangevinBatchResultSet.LangevinFileType> BATCH_FILES = Map.of(
            NonSpatialTableId.MEAN, LangevinBatchResultSet.LangevinFileType.Avg,
            NonSpatialTableId.MIN, LangevinBatchResultSet.LangevinFileType.Min,
            NonSpatialTableId.MAX, LangevinBatchResultSet.LangevinFileType.Max,
            NonSpatialTableId.STD_DEV, LangevinBatchResultSet.LangevinFileType.Std,
            NonSpatialTableId.CLUSTER_COUNTS, LangevinBatchResultSet.LangevinFileType.ClusterCounts,
            NonSpatialTableId.CLUSTER_MEAN, LangevinBatchResultSet.LangevinFileType.ClusterMean,
            NonSpatialTableId.CLUSTER_OVERALL, LangevinBatchResultSet.LangevinFileType.ClusterOverall);

    /** The batch tables in the order {@code info.outputs.tables} lists them. */
    public static final List<NonSpatialTableId> BATCH_TABLES = List.of(NonSpatialTableId.MEAN, NonSpatialTableId.MIN,
            NonSpatialTableId.MAX, NonSpatialTableId.STD_DEV, NonSpatialTableId.CLUSTER_COUNTS,
            NonSpatialTableId.CLUSTER_MEAN, NonSpatialTableId.CLUSTER_OVERALL);

    private NonSpatialTableMapper() {
    }

    /** The Langevin batch file a batch table is read from; null for {@link NonSpatialTableId#VALUES}. */
    public static LangevinBatchResultSet.LangevinFileType batchFileOf(NonSpatialTableId table) {
        return BATCH_FILES.get(table);
    }

    // ------------------------------------------------------------------ request validation (§5.4)

    /**
     * The table a path segment names, or null when it names none ({@code 400 invalid-value}): one of the
     * {@link NonSpatialTableId} wire values, never {@code unknown}.
     */
    public static NonSpatialTableId tableOf(String segment) {
        NonSpatialTableId t = NonSpatialTableId.fromValue(segment);
        return t == NonSpatialTableId.UNKNOWN ? null : t;
    }

    /** The {@code validation-failed} error of a path segment that names no table; null when it names one. */
    public static FieldError validateTable(String segment) {
        if (tableOf(segment) != null) {
            return null;
        }
        return new FieldError(TABLE_PARAM, FieldError.INVALID_VALUE, "The table is one of 'values', 'mean', 'min', "
                + "'max', 'std-dev', 'cluster-counts', 'cluster-mean', 'cluster-overall'.");
    }

    /**
     * The {@code validation-failed} error of a request for a table of a dataset whose results are not non-spatial
     * ({@value #NOT_NONSPATIAL}); null when they are.
     */
    public static FieldError validateFormat(DatasetInfo info) {
        if (info.format() == ResultsFormat.NONSPATIAL) {
            return null;
        }
        return new FieldError(TABLE_PARAM, NOT_NONSPATIAL, "These results are not non-spatial: they have no tables "
                + "(read their field values instead).");
    }

    /** Whether the dataset's {@code info.outputs.tables} lists {@code table}. */
    public static boolean listed(DatasetInfo info, NonSpatialTableId table) {
        return info.outputs() != null && info.outputs().tables() != null && info.outputs().tables().contains(table);
    }

    // ------------------------------------------------------------------ domain to wire

    /**
     * Domain to wire, JSON form: every column of {@code data} in {@code getColumnDescriptions()} order, the data
     * columns with their values, the function columns with their expressions.
     */
    public static NonSpatialTable toDto(RowColumnResultSet data, NonSpatialTableId table, String tableVersion,
                                        long modified) {
        List<NonSpatialColumn> columns = columnsOf(data, true);
        return new NonSpatialTable(table, tableVersion, modified, data.getRowCount(), columns);
    }

    /** The values a table carries on the wire: rows × data columns (the JSON cap and the size limit count these). */
    public static long valueCount(RowColumnResultSet data) {
        return (long) data.getRowCount() * data.getDataColumnCount();
    }

    /** The column catalogue, with the data columns' values when {@code withValues}. */
    static List<NonSpatialColumn> columnsOf(RowColumnResultSet data, boolean withValues) {
        ColumnDescription[] all = data.getColumnDescriptions();
        int dataColumns = data.getDataColumnCount();
        List<double[]> rows = withValues ? data.getRows() : List.of();
        List<NonSpatialColumn> columns = new ArrayList<>(all.length);
        for (int c = 0; c < all.length; c++) {
            ColumnDescription d = all[c];
            if (d instanceof FunctionColumnDescription f) {
                columns.add(new NonSpatialColumn(f.getName(), f.getDisplayName(), NonSpatialColumnKind.FUNCTION,
                        f.getParameterName(), f.getExpression().infix(), null));
            } else {
                if (c >= dataColumns) {
                    throw new IllegalArgumentException("a data column after the function columns: " + d.getName());
                }
                List<Double> values = null;
                if (withValues) {
                    Double[] v = new Double[rows.size()];
                    for (int r = 0; r < v.length; r++) {
                        v[r] = rows.get(r)[c];
                    }
                    values = Collections.unmodifiableList(java.util.Arrays.asList(v));
                }
                columns.add(new NonSpatialColumn(d.getName(), d.getDisplayName(), NonSpatialColumnKind.DATA,
                        d.getParameterName(), null, values));
            }
        }
        return columns;
    }

    /**
     * Domain to wire, Arrow form (class comment): one float64 field per data column, record batches of at most
     * {@code max(1, batchValues / dataColumns)} rows, written from {@code data}'s rows (no copy of the table).
     */
    public static ArrowStream toArrow(RowColumnResultSet data, NonSpatialTableId table, String tableVersion,
                                      long modified, int batchValues) {
        if (batchValues < 1) {
            throw new IllegalArgumentException("batchValues must be positive: " + batchValues);
        }
        int dataColumns = data.getDataColumnCount();
        int batchRows = batchRows(dataColumns, batchValues);
        List<NonSpatialColumn> catalogue = columnsOf(data, false);
        List<Field> fields = new ArrayList<>(dataColumns);
        for (NonSpatialColumn c : catalogue) {
            if (c.kind() == NonSpatialColumnKind.DATA) {
                Map<String, String> md = new HashMap<>();
                md.put(META_DISPLAY_NAME, c.displayName());
                if (c.parameterName() != null) {
                    md.put(META_PARAMETER_NAME, c.parameterName());
                }
                fields.add(new Field(c.name(), new FieldType(false,
                        new ArrowType.FloatingPoint(FloatingPointPrecision.DOUBLE), null, md), null));
            }
        }
        Map<String, String> metadata = new HashMap<>();
        metadata.put(META_TABLE, table.value());
        metadata.put(META_TABLE_VERSION, tableVersion);
        metadata.put(META_MODIFIED, Long.toString(modified));
        metadata.put(META_COLUMNS, json(catalogue));
        metadata.put(ArrowStream.BATCH_ROWS_KEY, Integer.toString(batchRows));
        List<double[]> rows = data.getRows();
        int rowCount = rows.size();
        return new ArrowStream(new Schema(fields, metadata), rowCount, (root, sink) -> {
            List<FieldVector> vectors = root.getFieldVectors();
            int n0 = Math.min(batchRows, rowCount);
            for (FieldVector v : vectors) {
                ((Float8Vector) v).allocateNew(n0);
            }
            int offset = 0;
            do {
                int n = Math.min(batchRows, rowCount - offset);
                for (int c = 0; c < vectors.size(); c++) {
                    Float8Vector v = (Float8Vector) vectors.get(c);
                    for (int i = 0; i < n; i++) {
                        v.set(i, rows.get(offset + i)[c]);
                    }
                    v.setValueCount(n);
                }
                root.setRowCount(n);
                sink.writeBatch(n);
                offset += n;
            } while (offset < rowCount);
        });
    }

    /** Rows per record batch of a table with {@code dataColumns} data columns: about {@code batchValues} values. */
    public static int batchRows(int dataColumns, int batchValues) {
        return Math.max(1, batchValues / Math.max(1, dataColumns));
    }

    private static String json(List<NonSpatialColumn> catalogue) {
        try {
            return WireJson.MAPPER.writeValueAsString(catalogue);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("the column list is always JSON", e);
        }
    }

    // ------------------------------------------------------------------ wire to domain

    /**
     * Wire to wire: the table read from its Arrow stream ({@link #toArrow}) through {@link ArrowStream#read}, which
     * checks the declared row count, as the JSON form's record.
     *
     * @throws IOException the stream is malformed or short, lacks the metadata of {@link #toArrow}, or its fields do not
     *                     match its column list
     */
    public static NonSpatialTable fromArrow(InputStream in) throws IOException {
        List<List<Double>> values = new ArrayList<>();
        Schema schema = ArrowStream.read(in, batch -> {
            List<FieldVector> vectors = batch.getFieldVectors();
            if (values.isEmpty()) {
                for (int c = 0; c < vectors.size(); c++) {
                    values.add(new ArrayList<>());
                }
            }
            if (vectors.size() != values.size()) {
                throw new IOException("a record batch has " + vectors.size() + " columns, not " + values.size());
            }
            for (int c = 0; c < vectors.size(); c++) {
                if (!(vectors.get(c) instanceof Float8Vector v)) {
                    throw new IOException("column " + c + " is not float64: not a non-spatial table");
                }
                for (int i = 0; i < batch.getRowCount(); i++) {
                    if (v.isNull(i)) {
                        throw new IOException("a value of column " + c + " is missing: a stored table has none");
                    }
                    values.get(c).add(v.get(i));
                }
            }
        });
        Map<String, String> md = schema.getCustomMetadata();
        if (md == null || md.get(META_TABLE) == null || md.get(META_COLUMNS) == null || md.get(META_TABLE_VERSION) == null
                || md.get(META_MODIFIED) == null) {
            throw new IOException("the stream's metadata is not a non-spatial table's");
        }
        List<NonSpatialColumn> catalogue;
        try {
            catalogue = WireJson.MAPPER.readValue(md.get(META_COLUMNS), new TypeReference<List<NonSpatialColumn>>() {
            });
        } catch (JsonProcessingException e) {
            throw new IOException("the stream's " + META_COLUMNS + " is not a column list: " + e.getMessage(), e);
        }
        int rowCount = (int) Long.parseLong(md.get(ArrowStream.ROW_COUNT_KEY));
        List<Field> fields = schema.getFields();
        List<NonSpatialColumn> columns = new ArrayList<>(catalogue.size());
        int d = 0;
        for (NonSpatialColumn c : catalogue) {
            if (c.kind() == NonSpatialColumnKind.DATA) {
                if (d >= fields.size() || !fields.get(d).getName().equals(c.name())) {
                    throw new IOException("the stream's fields do not match its column list at data column " + d);
                }
                List<Double> v = values.isEmpty() ? List.of() : Collections.unmodifiableList(values.get(d));
                columns.add(new NonSpatialColumn(c.name(), c.displayName(), c.kind(), c.parameterName(), null, v));
                d++;
            } else {
                columns.add(c);
            }
        }
        if (d != fields.size()) {
            throw new IOException("the stream has " + fields.size() + " fields but its column list " + d + " data columns");
        }
        try {
            return new NonSpatialTable(NonSpatialTableId.fromValue(md.get(META_TABLE)), md.get(META_TABLE_VERSION),
                    Long.parseLong(md.get(META_MODIFIED)), rowCount, List.copyOf(columns));
        } catch (NumberFormatException e) {
            throw new IOException("the stream's " + META_MODIFIED + " is not a time: " + e.getMessage(), e);
        }
    }

    /**
     * Wire to domain: the {@code ODESimData} RPC answers for this table of the dataset {@code id}: the data columns
     * ({@code ODESolverResultSetColumnDescription(name, parameterName, displayName)}) with their rows, then the function
     * columns through {@code addFunctionColumn}, which binds and flattens them as RPC's reader did. Its
     * {@code mathName} is {@code id.getID()}, as RPC's; its {@code formatID} is the compact ODE format's (RPC's names
     * the file's format; no desktop code reads it), and it has no {@code hdf5FileBytes} (NS-4).
     *
     * @throws IllegalArgumentException a column's values are not {@code rowCount} long, a data column follows a
     *                                  function column, or a function's expression does not parse or bind
     */
    public static ODESimData toODESimData(NonSpatialTable table, VCDataIdentifier id) {
        ODESolverResultSet rs = new ODESolverResultSet();
        List<NonSpatialColumn> dataColumns = new ArrayList<>();
        List<NonSpatialColumn> functions = new ArrayList<>();
        for (NonSpatialColumn c : table.columns()) {
            if (c.kind() == NonSpatialColumnKind.DATA) {
                if (!functions.isEmpty()) {
                    throw new IllegalArgumentException("data column " + c.name() + " follows a function column");
                }
                if (c.values() == null || c.values().size() != table.rowCount()) {
                    throw new IllegalArgumentException("data column " + c.name() + " has "
                            + (c.values() == null ? "no" : c.values().size()) + " values, not " + table.rowCount());
                }
                dataColumns.add(c);
                rs.addDataColumn(new ODESolverResultSetColumnDescription(c.name(), c.parameterName(), c.displayName()));
            } else if (c.kind() == NonSpatialColumnKind.FUNCTION) {
                functions.add(c);
            } else {
                throw new IllegalArgumentException("column " + c.name() + " is of a kind this client does not know");
            }
        }
        for (int r = 0; r < table.rowCount(); r++) {
            double[] row = new double[dataColumns.size()];
            for (int c = 0; c < row.length; c++) {
                Double v = dataColumns.get(c).values().get(r);
                if (v == null) {
                    throw new IllegalArgumentException("data column " + dataColumns.get(c).name() + " has a missing value");
                }
                row[c] = v;
            }
            rs.addRow(row);
        }
        ODESimData data = new ODESimData(id, rs);
        for (NonSpatialColumn f : functions) {
            try {
                data.addFunctionColumn(new FunctionColumnDescription(new Expression(f.expression()), f.name(),
                        f.parameterName(), f.displayName(), false));
            } catch (ExpressionException e) {
                throw new IllegalArgumentException("function " + f.name() + " cannot be added: " + e.getMessage(), e);
            }
        }
        return data;
    }
}
