package org.vcell.api.mapping.data;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.apache.arrow.vector.BitVector;
import org.apache.arrow.vector.FieldVector;
import org.apache.arrow.vector.Float8Vector;
import org.apache.arrow.vector.IntVector;
import org.apache.arrow.vector.VarBinaryVector;
import org.apache.arrow.vector.VarCharVector;
import org.apache.arrow.vector.complex.FixedSizeListVector;
import org.apache.arrow.vector.types.FloatingPointPrecision;
import org.apache.arrow.vector.types.pojo.ArrowType;
import org.apache.arrow.vector.types.pojo.Field;
import org.apache.arrow.vector.types.pojo.FieldType;
import org.apache.arrow.vector.types.pojo.Schema;
import org.vcell.api.dto.data.FenicsBundleFilesQuery;
import org.vcell.api.dto.data.FenicsLocatedSamplesQuery;
import org.vcell.api.dto.data.FenicsSamplesQuery;
import org.vcell.api.dto.problem.FieldError;
import org.vcell.api.mapping.arrow.ArrowStream;
import org.vcell.solver.fenics.BundleStore;
import org.vcell.solver.fenics.FenicsBundle;
import org.vcell.solver.fenics.FenicsLocatedSamples;
import org.vcell.solver.fenics.FenicsSamples;

/**
 * The FEniCSx bundle family of the 3D viewer's thin v2 data endpoints (docs/api-v2-3d-viewer-data-design.md §4 B1-B4,
 * §5): the requests' checks, the files of a bundle as an Arrow table of {@code (path, content)} (VD-3), the samples as
 * an Arrow table or JSON, the located samples as JSON, each with its way back to the class the desktop's RPC answered.
 *
 * <p><b>Desktop transport</b> (VD-2): these follow the bundle's layout, which is the FEniCSx solver's (vcell-fenics ADR
 * 010), not a stable public contract. The hosted viewer gets semantic routes instead (hosted-viewer design R4).
 */
public final class FenicsBundleMapper {

    /** The single file's query parameter (B1). */
    public static final String PATH_PARAM = "path";

    /** The files table's columns (B2). */
    public static final String PATH_COLUMN = "path";
    public static final String CONTENT_COLUMN = "content";

    /** The samples table's columns (B3). */
    public static final String ARRAY_COLUMN = "array";
    public static final String ROW_COLUMN = "row";
    public static final String WRITTEN_COLUMN = "written";
    public static final String VALUES_COLUMN = "values";

    /** The samples table's metadata: how many arrays and indices were asked for. */
    public static final String META_ARRAYS = "vcell.arrays";
    public static final String META_INDICES = "vcell.indices";

    /** RPC's limits (DataSetControllerImpl, FenicsBundle), unchanged (design §6). */
    public static final int MAX_FILES = 256;
    public static final long MAX_FILES_BYTES = 8L * 1024 * 1024;
    public static final int MAX_ARRAYS = FenicsBundle.MAX_SAMPLE_ARRAYS;
    public static final int MAX_INDICES = FenicsBundle.MAX_SAMPLE_INDICES;
    public static final int MAX_ROWS = FenicsBundle.MAX_SAMPLE_ROWS;
    public static final int MAX_POINTS = FenicsBundle.MAX_LOCATE_POINTS;

    private FenicsBundleMapper() {
    }

    // ------------------------------------------------------------------ requests

    /** The errors of a bundle path ({@code BundleStore.checkRelativePath}), named {@code field}; null when valid. */
    public static FieldError pathError(String field, String path) {
        if (path == null || path.isEmpty()) {
            return new FieldError(field, FieldError.REQUIRED, "Send a path relative to the bundle.");
        }
        try {
            BundleStore.checkRelativePath(path);
            return null;
        } catch (IllegalArgumentException e) {
            return new FieldError(field, FieldError.INVALID_VALUE, "'" + path + "' is not a plain path relative to the "
                    + "bundle (no leading '/', no '\\', no empty, '.' or '..' segment).");
        }
    }

    /** The errors of B1's query: {@code path} sent once, a plain relative path. */
    public static List<FieldError> validateFileQuery(List<String> path) {
        List<String> values = path == null ? List.of() : path;
        if (values.size() > 1) {
            return List.of(new FieldError(PATH_PARAM, FieldError.INVALID_VALUE,
                    "Send " + PATH_PARAM + " once; it was sent " + values.size() + " times."));
        }
        FieldError e = pathError(PATH_PARAM, values.isEmpty() ? null : values.get(0));
        return e == null ? List.of() : List.of(e);
    }

    /** The errors of B2's body: 1 to {@value #MAX_FILES} plain relative paths. */
    public static List<FieldError> validate(FenicsBundleFilesQuery query) {
        if (query == null || query.paths() == null || query.paths().isEmpty()) {
            return List.of(new FieldError("paths", FieldError.REQUIRED, "Send 1 to " + MAX_FILES + " paths."));
        }
        if (query.paths().size() > MAX_FILES) {
            return List.of(new FieldError("paths", ClientFunctions.TOO_MANY, "At most " + MAX_FILES
                    + " paths per request; got " + query.paths().size() + "."));
        }
        return pathErrors("paths", query.paths());
    }

    /**
     * The errors of B3's body (FenicsBundle.gather's checks that need no file): 1 to {@value #MAX_ARRAYS} arrays,
     * 1 to {@value #MAX_INDICES} indices strictly increasing from 0, 1 to {@value #MAX_ROWS} rows, none negative.
     */
    public static List<FieldError> validate(FenicsSamplesQuery query) {
        List<FieldError> errors = new ArrayList<>();
        if (query == null) {
            return List.of(new FieldError("arrays", FieldError.REQUIRED, "Send arrays, indices and rows."));
        }
        count(errors, "arrays", query.arrays(), MAX_ARRAYS);
        count(errors, "indices", query.indices(), MAX_INDICES);
        count(errors, "rows", query.rows(), MAX_ROWS);
        if (!errors.isEmpty()) {
            return errors;
        }
        errors.addAll(pathErrors("arrays", query.arrays()));
        List<Integer> indices = query.indices();
        for (int i = 0; i < indices.size(); i++) {
            Integer v = indices.get(i);
            if (v == null || v < 0 || (i > 0 && indices.get(i - 1) != null && v <= indices.get(i - 1))) {
                errors.add(new FieldError("indices[" + i + "]", FieldError.INVALID_VALUE,
                        "Indices are whole numbers from 0, strictly increasing."));
                break;
            }
        }
        rowErrors(errors, query.rows());
        return errors;
    }

    /**
     * The errors of B4's body (FenicsBundle.locate's checks that need no file): a mesh and a coordinates path, 0 to
     * {@value #MAX_ARRAYS} arrays, 1 to {@value #MAX_POINTS} points as finite x, y, z triples (style §2.3 rule 5), 1
     * to {@value #MAX_ROWS} rows, none negative.
     */
    public static List<FieldError> validate(FenicsLocatedSamplesQuery query) {
        List<FieldError> errors = new ArrayList<>();
        if (query == null) {
            return List.of(new FieldError("meshPath", FieldError.REQUIRED, "Send meshPath, coordsPath, arrays, points "
                    + "and rows."));
        }
        FieldError mesh = pathError("meshPath", query.meshPath());
        if (mesh != null) {
            errors.add(mesh);
        }
        FieldError coords = pathError("coordsPath", query.coordsPath());
        if (coords != null) {
            errors.add(coords);
        }
        if (query.arrays() == null) {
            errors.add(new FieldError("arrays", FieldError.REQUIRED, "Send arrays (it may be empty)."));
        } else if (query.arrays().size() > MAX_ARRAYS) {
            errors.add(new FieldError("arrays", ClientFunctions.TOO_MANY, "At most " + MAX_ARRAYS + " arrays; got "
                    + query.arrays().size() + "."));
        } else {
            errors.addAll(pathErrors("arrays", query.arrays()));
        }
        List<Double> points = query.points();
        if (points == null || points.isEmpty()) {
            errors.add(new FieldError("points", FieldError.REQUIRED, "Send x, y, z of 1 to " + MAX_POINTS + " points."));
        } else if (points.size() % 3 != 0) {
            errors.add(new FieldError("points", FieldError.INVALID_VALUE, "Points are x, y, z triples; got "
                    + points.size() + " numbers."));
        } else if (points.size() / 3 > MAX_POINTS) {
            errors.add(new FieldError("points", ClientFunctions.TOO_MANY, "At most " + MAX_POINTS + " points; got "
                    + points.size() / 3 + "."));
        } else {
            for (int i = 0; i < points.size(); i++) {
                Double p = points.get(i);
                if (p == null || !Double.isFinite(p)) {
                    errors.add(new FieldError("points[" + i + "]", FieldError.INVALID_VALUE,
                            "A point's coordinates are finite numbers."));
                    break;
                }
            }
        }
        count(errors, "rows", query.rows(), MAX_ROWS);
        if (query.rows() != null && !query.rows().isEmpty() && query.rows().size() <= MAX_ROWS) {
            rowErrors(errors, query.rows());
        }
        return errors;
    }

    /** A query body over {@code limit} bytes, sent with {@code 413 request-too-large} (CD-30, CD-106). */
    public static FieldError bodyTooLarge(long bytes, long limit) {
        return new FieldError("body", ClientFunctions.TOO_MANY, "The query body is " + bytes + " bytes, over its limit of "
                + limit + ".");
    }

    /** {@value VtuMapper#UNSUPPORTED_FORMAT}: results without a FEniCSx bundle (not FEniCSx results). */
    public static FieldError notFenicsResults() {
        return new FieldError("simulationId", VtuMapper.UNSUPPORTED_FORMAT,
                "These results have no FEniCSx bundle: they are not FEniCSx results.");
    }

    /**
     * A request the bundle cannot answer, refused by the server's checks or by {@code FenicsBundle} (a path that is
     * not a file of the bundle, an array it does not have, a row past its arrays): {@code field} and {@code code} say
     * which.
     */
    public static FieldError refused(String field, String code, String message) {
        return new FieldError(field, code, message);
    }

    private static void count(List<FieldError> errors, String field, List<?> values, int max) {
        if (values == null || values.isEmpty()) {
            errors.add(new FieldError(field, FieldError.REQUIRED, "Send 1 to " + max + " " + field + "."));
        } else if (values.size() > max) {
            errors.add(new FieldError(field, ClientFunctions.TOO_MANY, "At most " + max + " " + field + " per request; got "
                    + values.size() + "."));
        }
    }

    private static List<FieldError> pathErrors(String field, List<String> paths) {
        for (int i = 0; i < paths.size(); i++) {
            FieldError e = pathError(field + "[" + i + "]", paths.get(i));
            if (e != null) {
                return List.of(e);
            }
        }
        return List.of();
    }

    private static void rowErrors(List<FieldError> errors, List<Integer> rows) {
        for (int i = 0; i < rows.size(); i++) {
            Integer r = rows.get(i);
            if (r == null || r < 0) {
                errors.add(new FieldError("rows[" + i + "]", FieldError.INVALID_VALUE, "Rows are whole numbers from 0."));
                return;
            }
        }
    }

    /** A list of integers as an {@code int[]} (a validated request: no nulls). */
    public static int[] ints(List<Integer> values) {
        int[] out = new int[values.size()];
        for (int i = 0; i < out.length; i++) {
            out[i] = values.get(i);
        }
        return out;
    }

    /** A list of doubles as a {@code double[]} (a validated request: no nulls). */
    public static double[] doubles(List<Double> values) {
        double[] out = new double[values.size()];
        for (int i = 0; i < out.length; i++) {
            out[i] = values.get(i);
        }
        return out;
    }

    // ------------------------------------------------------------------ files (B2)

    /**
     * Domain to wire: RPC {@code getFenicsBundleFiles}'s answer for the first {@code files.length} of {@code paths} (a
     * prefix), one row per answered path in request order, {@code content} null for an absent file, in one batch.
     */
    public static ArrowStream filesToArrow(List<String> paths, byte[][] files) {
        if (files.length > paths.size()) {
            throw new IllegalArgumentException(files.length + " files answer " + paths.size() + " paths");
        }
        Schema schema = new Schema(List.of(VtuMapper.utf8Field(PATH_COLUMN, false),
                VtuMapper.binaryField(CONTENT_COLUMN, true)), Map.of());
        return new ArrowStream(schema, files.length, (root, sink) -> {
            VarCharVector p = (VarCharVector) root.getVector(PATH_COLUMN);
            VarBinaryVector c = (VarBinaryVector) root.getVector(CONTENT_COLUMN);
            long bytes = 0;
            for (byte[] f : files) {
                bytes += f == null ? 0 : f.length;
            }
            p.allocateNew(files.length);
            c.allocateNew(Math.max(bytes, 1), files.length);
            for (int i = 0; i < files.length; i++) {
                p.setSafe(i, paths.get(i).getBytes(StandardCharsets.UTF_8));
                if (files[i] == null) {
                    c.setNull(i);
                } else {
                    c.setSafe(i, files[i]);
                }
            }
            p.setValueCount(files.length);
            c.setValueCount(files.length);
            sink.writeBatch(files.length);
        });
    }

    /** Wire to domain: the {@code byte[][]} RPC answered (a prefix of the paths; null for an absent file). */
    public static byte[][] filesFromArrow(InputStream in) throws IOException {
        List<byte[]> files = new ArrayList<>();
        ArrowStream.read(in, batch -> {
            FieldVector c = batch.getVector(CONTENT_COLUMN);
            if (!(c instanceof VarBinaryVector contents) || !(batch.getVector(PATH_COLUMN) instanceof VarCharVector)) {
                throw new IOException("the stream is not a bundle files table (path, content)");
            }
            for (int i = 0; i < batch.getRowCount(); i++) {
                files.add(contents.isNull(i) ? null : contents.get(i));
            }
        });
        return files.toArray(new byte[0][]);
    }

    /** Domain to wire: the JSON form of {@link #filesToArrow}'s rows (the files in base64, absent ones without content). */
    public static org.vcell.api.dto.data.FenicsBundleFiles filesToDto(List<String> paths, byte[][] files) {
        List<org.vcell.api.dto.data.FenicsBundleFile> out = new ArrayList<>(files.length);
        for (int i = 0; i < files.length; i++) {
            out.add(new org.vcell.api.dto.data.FenicsBundleFile(paths.get(i), files[i]));
        }
        return new org.vcell.api.dto.data.FenicsBundleFiles(Collections.unmodifiableList(out));
    }

    /** Wire to domain: the {@code byte[][]} of the JSON form. */
    public static byte[][] filesFromDto(org.vcell.api.dto.data.FenicsBundleFiles dto) {
        byte[][] files = new byte[dto.files().size()][];
        for (int i = 0; i < files.length; i++) {
            files[i] = dto.files().get(i).content();
        }
        return files;
    }

    // ------------------------------------------------------------------ samples (B3)

    /**
     * Domain to wire: RPC {@code getFenicsBundleSamples}'s answer, one row per (array, answered row), array-major, with
     * the array's index into the request's {@code arrays}, the row, whether it is written, and its values at the
     * indices as a fixed-size list of float64 (design §5), in one batch.
     */
    public static ArrowStream samplesToArrow(FenicsSamples samples, int arrays, int indices) {
        int answered = samples.rows.length;
        int count = arrays * answered;
        Map<String, String> md = new HashMap<>();
        md.put(META_ARRAYS, Integer.toString(arrays));
        md.put(META_INDICES, Integer.toString(indices));
        Field item = new Field("item", FieldType.notNullable(new ArrowType.FloatingPoint(FloatingPointPrecision.DOUBLE)), null);
        Schema schema = new Schema(List.of(ArrowStream.int32Field(ARRAY_COLUMN), ArrowStream.int32Field(ROW_COLUMN),
                new Field(WRITTEN_COLUMN, FieldType.notNullable(ArrowType.Bool.INSTANCE), null),
                new Field(VALUES_COLUMN, FieldType.notNullable(new ArrowType.FixedSizeList(indices)), List.of(item))), md);
        return new ArrowStream(schema, count, (root, sink) -> {
            IntVector a = (IntVector) root.getVector(ARRAY_COLUMN);
            IntVector r = (IntVector) root.getVector(ROW_COLUMN);
            BitVector w = (BitVector) root.getVector(WRITTEN_COLUMN);
            FixedSizeListVector v = (FixedSizeListVector) root.getVector(VALUES_COLUMN);
            Float8Vector data = (Float8Vector) v.getDataVector();
            a.allocateNew(count);
            r.allocateNew(count);
            w.allocateNew(count);
            v.setInitialCapacity(count);
            v.allocateNew();
            data.allocateNew((int) Math.min(Integer.MAX_VALUE, (long) count * indices));
            int i = 0;
            for (int ai = 0; ai < arrays; ai++) {
                for (int ri = 0; ri < answered; ri++, i++) {
                    a.set(i, ai);
                    r.set(i, samples.rows[ri]);
                    w.set(i, samples.written[ai][ri] ? 1 : 0);
                    v.setNotNull(i);
                    double[] values = samples.values[ai][ri];
                    for (int k = 0; k < indices; k++) {
                        data.set(i * indices + k, values[k]);
                    }
                }
            }
            a.setValueCount(count);
            r.setValueCount(count);
            w.setValueCount(count);
            data.setValueCount(count * indices);
            v.setValueCount(count);
            sink.writeBatch(count);
        });
    }

    /** Wire to domain: the {@code FenicsSamples} of a samples stream ({@link #samplesToArrow}), row count checked. */
    public static FenicsSamples samplesFromArrow(InputStream in) throws IOException {
        List<int[]> keys = new ArrayList<>();
        List<Boolean> written = new ArrayList<>();
        List<double[]> values = new ArrayList<>();
        Schema schema = ArrowStream.read(in, batch -> {
            if (!(batch.getVector(ARRAY_COLUMN) instanceof IntVector a) || !(batch.getVector(ROW_COLUMN) instanceof IntVector r)
                    || !(batch.getVector(WRITTEN_COLUMN) instanceof BitVector w)
                    || !(batch.getVector(VALUES_COLUMN) instanceof FixedSizeListVector v)) {
                throw new IOException("the stream is not a bundle samples table (array, row, written, values)");
            }
            Float8Vector data = (Float8Vector) v.getDataVector();
            int size = v.getListSize();
            for (int i = 0; i < batch.getRowCount(); i++) {
                keys.add(new int[]{a.get(i), r.get(i)});
                written.add(w.get(i) != 0);
                double[] row = new double[size];
                for (int k = 0; k < size; k++) {
                    row[k] = data.get(i * size + k);
                }
                values.add(row);
            }
        });
        Map<String, String> md = schema.getCustomMetadata();
        int arrays;
        try {
            arrays = Integer.parseInt(md.get(META_ARRAYS));
        } catch (RuntimeException e) {
            throw new IOException("the samples stream does not declare " + META_ARRAYS);
        }
        if (arrays < 1 || keys.size() % arrays != 0) {
            throw new IOException("the samples stream has " + keys.size() + " rows for " + arrays + " arrays");
        }
        int answered = keys.size() / arrays;
        int[] rows = new int[answered];
        double[][][] v = new double[arrays][answered][];
        boolean[][] w = new boolean[arrays][answered];
        for (int i = 0; i < keys.size(); i++) {
            int a = i / answered;
            int r = i % answered;
            if (keys.get(i)[0] != a) {
                throw new IOException("the samples stream is not array-major at row " + i);
            }
            if (a == 0) {
                rows[r] = keys.get(i)[1];
            } else if (rows[r] != keys.get(i)[1]) {
                throw new IOException("the samples stream's arrays answer different rows at row " + i);
            }
            v[a][r] = values.get(i);
            w[a][r] = written.get(i);
        }
        return new FenicsSamples(rows, v, w);
    }

    /** Domain to wire: the JSON form of samples. */
    public static org.vcell.api.dto.data.FenicsSamples samplesToDto(FenicsSamples s) {
        List<List<List<Double>>> values = new ArrayList<>(s.values.length);
        for (double[][] array : s.values) {
            values.add(rowsOf(array));
        }
        List<List<Boolean>> written = new ArrayList<>(s.written.length);
        for (boolean[] w : s.written) {
            written.add(booleans(w));
        }
        return new org.vcell.api.dto.data.FenicsSamples(integers(s.rows), Collections.unmodifiableList(values),
                Collections.unmodifiableList(written));
    }

    /** Wire to domain: the {@code FenicsSamples} of the JSON form. */
    public static FenicsSamples samplesFromDto(org.vcell.api.dto.data.FenicsSamples dto) {
        double[][][] values = new double[dto.values().size()][][];
        for (int a = 0; a < values.length; a++) {
            values[a] = toRows(dto.values().get(a));
        }
        boolean[][] written = new boolean[dto.written().size()][];
        for (int a = 0; a < written.length; a++) {
            written[a] = toBooleans(dto.written().get(a));
        }
        return new FenicsSamples(ints(dto.rows()), values, written);
    }

    /**
     * The values a samples request decodes (design §6, D-20): whole rows are decoded to pick the indices, so at least
     * the values it sends; the reservation counts {@code arrays × rows × indices}, at least one per row.
     */
    public static long sampledValues(int arrays, int rows, int indices) {
        return (long) arrays * rows * Math.max(1, indices);
    }

    // ------------------------------------------------------------------ located samples (B4)

    /** Domain to wire: the JSON form of located samples (a null entry becomes an empty list, see the DTO). */
    public static org.vcell.api.dto.data.FenicsLocatedSamples locatedToDto(FenicsLocatedSamples s) {
        List<List<Integer>> cells = new ArrayList<>();
        for (int[] c : s.cells) {
            cells.add(integers(c));
        }
        List<List<List<Integer>>> cellVertices = new ArrayList<>();
        for (int[][] row : s.cellVertices) {
            List<List<Integer>> list = new ArrayList<>();
            for (int[] v : row) {
                list.add(v == null ? List.of() : integers(v));
            }
            cellVertices.add(Collections.unmodifiableList(list));
        }
        List<List<Integer>> cellTypes = new ArrayList<>();
        for (int[] t : s.cellTypes) {
            cellTypes.add(integers(t));
        }
        List<List<Double>> snapped = new ArrayList<>();
        for (double[] p : s.snapped) {
            snapped.add(p == null ? List.of() : doublesOf(p));
        }
        List<List<Integer>> vertices = new ArrayList<>();
        for (int[] v : s.vertices) {
            vertices.add(integers(v));
        }
        List<List<Double>> coords = rowsOf(s.coords);
        List<List<List<Double>>> values = new ArrayList<>();
        for (double[][] a : s.values) {
            values.add(rowsOf(a));
        }
        List<List<Boolean>> written = new ArrayList<>();
        for (boolean[] w : s.written) {
            written.add(booleans(w));
        }
        return new org.vcell.api.dto.data.FenicsLocatedSamples(integers(s.rows), Collections.unmodifiableList(cells),
                Collections.unmodifiableList(cellVertices), Collections.unmodifiableList(cellTypes),
                Collections.unmodifiableList(snapped), Collections.unmodifiableList(vertices), coords,
                booleans(s.coordsWritten), Collections.unmodifiableList(values), Collections.unmodifiableList(written));
    }

    /** Wire to domain: the {@code FenicsLocatedSamples} of the JSON form (an empty list back to null, see the DTO). */
    public static FenicsLocatedSamples locatedFromDto(org.vcell.api.dto.data.FenicsLocatedSamples dto) {
        int rows = dto.rows().size();
        int[][] cells = new int[rows][];
        int[][][] cellVertices = new int[rows][][];
        int[][] cellTypes = new int[rows][];
        double[][] snapped = new double[rows][];
        int[][] vertices = new int[rows][];
        for (int r = 0; r < rows; r++) {
            cells[r] = ints(dto.cells().get(r));
            List<List<Integer>> cv = dto.cellVertices().get(r);
            cellVertices[r] = new int[cv.size()][];
            for (int p = 0; p < cv.size(); p++) {
                cellVertices[r][p] = cv.get(p).isEmpty() ? null : ints(cv.get(p));
            }
            cellTypes[r] = ints(dto.cellTypes().get(r));
            List<Double> s = dto.snapped().get(r);
            snapped[r] = s.isEmpty() ? null : doubles(s);
            vertices[r] = ints(dto.vertices().get(r));
        }
        double[][][] values = new double[dto.values().size()][][];
        for (int a = 0; a < values.length; a++) {
            values[a] = toRows(dto.values().get(a));
        }
        boolean[][] written = new boolean[dto.written().size()][];
        for (int a = 0; a < written.length; a++) {
            written[a] = toBooleans(dto.written().get(a));
        }
        return new FenicsLocatedSamples(ints(dto.rows()), cells, cellVertices, cellTypes, snapped, vertices,
                toRows(dto.coords()), toBooleans(dto.coordsWritten()), values, written);
    }

    /** The values a located samples reply sends (its reservation, design §6): coordinates and array values. */
    public static long locatedValues(FenicsLocatedSamples s) {
        long n = 0;
        for (double[] c : s.coords) {
            n += c.length;
        }
        for (double[][] a : s.values) {
            for (double[] r : a) {
                n += r.length;
            }
        }
        for (double[] p : s.snapped) {
            n += p == null ? 0 : p.length;
        }
        for (int[][] row : s.cellVertices) {
            for (int[] v : row) {
                n += v == null ? 0 : v.length;
            }
        }
        return n;
    }

    // ------------------------------------------------------------------ helpers

    private static List<Integer> integers(int[] values) {
        List<Integer> out = new ArrayList<>(values.length);
        for (int v : values) {
            out.add(v);
        }
        return Collections.unmodifiableList(out);
    }

    private static List<Boolean> booleans(boolean[] values) {
        List<Boolean> out = new ArrayList<>(values.length);
        for (boolean v : values) {
            out.add(v);
        }
        return Collections.unmodifiableList(out);
    }

    private static boolean[] toBooleans(List<Boolean> values) {
        boolean[] out = new boolean[values.size()];
        for (int i = 0; i < out.length; i++) {
            out[i] = values.get(i);
        }
        return out;
    }

    private static List<Double> doublesOf(double[] values) {
        List<Double> out = new ArrayList<>(values.length);
        for (double v : values) {
            out.add(v);
        }
        return Collections.unmodifiableList(out);
    }

    private static List<List<Double>> rowsOf(double[][] rows) {
        List<List<Double>> out = new ArrayList<>(rows.length);
        for (double[] r : rows) {
            out.add(doublesOf(r));
        }
        return Collections.unmodifiableList(out);
    }

    private static double[][] toRows(List<List<Double>> rows) {
        double[][] out = new double[rows.size()][];
        for (int i = 0; i < out.length; i++) {
            out[i] = doubles(rows.get(i));
        }
        return out;
    }
}
