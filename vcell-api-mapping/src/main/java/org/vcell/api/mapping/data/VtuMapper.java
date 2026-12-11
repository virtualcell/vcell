package org.vcell.api.mapping.data;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.Collections;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import cbit.vcell.math.VariableType.VariableDomain;
import org.apache.arrow.vector.FieldVector;
import org.apache.arrow.vector.Float8Vector;
import org.apache.arrow.vector.VarBinaryVector;
import org.apache.arrow.vector.VarCharVector;
import org.apache.arrow.vector.types.FloatingPointPrecision;
import org.apache.arrow.vector.types.pojo.ArrowType;
import org.apache.arrow.vector.types.pojo.Field;
import org.apache.arrow.vector.types.pojo.FieldType;
import org.apache.arrow.vector.types.pojo.Schema;
import org.vcell.api.dto.data.DatasetInfo;
import org.vcell.api.dto.data.ResultsFormat;
import org.vcell.api.dto.data.VtuDomainKind;
import org.vcell.api.dto.data.VtuFieldValues;
import org.vcell.api.dto.data.VtuLocation;
import org.vcell.api.dto.data.VtuVariable;
import org.vcell.api.dto.data.VtuVariables;
import org.vcell.api.dto.problem.FieldError;
import org.vcell.api.mapping.arrow.ArrowStream;
import org.vcell.vis.io.VtuFileContainer;
import org.vcell.vis.io.VtuVarInfo;

/**
 * The VTU family of the 3D viewer's thin v2 data endpoints (docs/api-v2-3d-viewer-data-design.md §4 V1-V3, §5): the
 * variables of a dataset's VTU meshes ({@code VtuVarInfo[]} to {@link VtuVariables}), the VTU meshes of one saved time
 * ({@code VtuFileContainer} to an Arrow table of {@code (domain, time, content)}, VD-3) and the values of one VTU
 * variable ({@code double[]} to a one-column Arrow stream or {@link VtuFieldValues}), each with its way back to the
 * class the desktop's RPC answered, so the desktop's facade maps an answer back to what it holds today.
 *
 * <p>Only Chombo and moving boundary results have VTU meshes here ({@link #VTU_FORMATS}): finite volume VTU needs
 * Python and no live caller reads it, and COMSOL is dead (design §4 notes). Chombo results have them only when the run
 * saved Chombo's own files ({@code info.outputs.vtu}, {@link #hasVtu}). Others are {@value #UNSUPPORTED_FORMAT}.
 */
public final class VtuMapper {

    /** Query parameters (design §4). */
    public static final String VARIABLE_PARAM = "variable";
    public static final String DOMAIN_PARAM = "domain";
    public static final String TIME_INDEX_PARAM = "timeIndex";

    /** Columns of the meshes' Arrow table (design §5, VD-3). */
    public static final String DOMAIN_COLUMN = "domain";
    public static final String TIME_COLUMN = "time";
    public static final String CONTENT_COLUMN = "content";

    /** Schema metadata of the meshes' table. */
    public static final String META_TIME_INDEX = "vcell.timeIndex";
    public static final String META_MESH_VERSION = "vcell.meshVersion";

    /** Schema metadata of a VTU variable's values. */
    public static final String META_VARIABLE = "vcell.variable";
    public static final String META_DOMAIN = "vcell.domain";
    public static final String META_TIME = "vcell.time";
    public static final String META_VALUES_VERSION = "vcell.valuesVersion";

    /** The new {@code validation-failed} code of design §7: results of a format these endpoints do not serve. */
    public static final String UNSUPPORTED_FORMAT = org.vcell.api.dto.problem.FieldError.UNSUPPORTED_FORMAT;

    /** The results formats with VTU meshes here (design §4 notes). */
    public static final Set<ResultsFormat> VTU_FORMATS = Collections.unmodifiableSet(
            EnumSet.of(ResultsFormat.CHOMBO, ResultsFormat.MOVING_BOUNDARY));

    private VtuMapper() {
    }

    // ------------------------------------------------------------------ variables (V1)

    /** Domain to wire: the variables RPC {@code getVtuVarInfos} answers, in its order. */
    public static VtuVariables toDto(String resultsVersion, VtuVarInfo[] infos) {
        List<VtuVariable> variables = new ArrayList<>(infos == null ? 0 : infos.length);
        if (infos != null) {
            for (VtuVarInfo v : infos) {
                variables.add(new VtuVariable(v.name, v.displayName, v.domainName, kindOf(v.variableDomain),
                        v.dataType == null ? null : v.dataType == VtuVarInfo.DataType.PointData ? VtuLocation.POINT
                                : VtuLocation.CELL,
                        v.functionExpression, v.bMeshVariable));
            }
        }
        return new VtuVariables(resultsVersion, Collections.unmodifiableList(variables));
    }

    /** Wire to domain: the {@code VtuVarInfo[]} the desktop's RPC answered. */
    public static VtuVarInfo[] fromDto(VtuVariables dto) {
        VtuVarInfo[] infos = new VtuVarInfo[dto.variables().size()];
        for (int i = 0; i < infos.length; i++) {
            VtuVariable v = dto.variables().get(i);
            VtuVarInfo.DataType type = v.location() == null ? null
                    : v.location() == VtuLocation.POINT ? VtuVarInfo.DataType.PointData : VtuVarInfo.DataType.CellData;
            infos[i] = new VtuVarInfo(v.name(), v.displayName(), v.domain(), domainOf(v.domainKind()), v.expression(),
                    type, v.meshVariable());
        }
        return infos;
    }

    /** The wire kind of a {@code VariableDomain}; null for null. */
    public static VtuDomainKind kindOf(VariableDomain domain) {
        if (domain == null) {
            return null;
        }
        return switch (domain) {
            case VARIABLEDOMAIN_VOLUME -> VtuDomainKind.VOLUME;
            case VARIABLEDOMAIN_MEMBRANE -> VtuDomainKind.MEMBRANE;
            case VARIABLEDOMAIN_CONTOUR -> VtuDomainKind.CONTOUR;
            case VARIABLEDOMAIN_NONSPATIAL -> VtuDomainKind.NONSPATIAL;
            case VARIABLEDOMAIN_POINT -> VtuDomainKind.POINT;
            case VARIABLEDOMAIN_POSTPROCESSING -> VtuDomainKind.POST_PROCESSING;
            case VARIABLEDOMAIN_UNKNOWN -> VtuDomainKind.UNDETERMINED;
        };
    }

    /** The {@code VariableDomain} of a wire kind; null for null, and {@code VARIABLEDOMAIN_UNKNOWN} for one not known. */
    public static VariableDomain domainOf(VtuDomainKind kind) {
        if (kind == null) {
            return null;
        }
        return switch (kind) {
            case VOLUME -> VariableDomain.VARIABLEDOMAIN_VOLUME;
            case MEMBRANE -> VariableDomain.VARIABLEDOMAIN_MEMBRANE;
            case CONTOUR -> VariableDomain.VARIABLEDOMAIN_CONTOUR;
            case NONSPATIAL -> VariableDomain.VARIABLEDOMAIN_NONSPATIAL;
            case POINT -> VariableDomain.VARIABLEDOMAIN_POINT;
            case POST_PROCESSING -> VariableDomain.VARIABLEDOMAIN_POSTPROCESSING;
            case UNDETERMINED, UNKNOWN -> VariableDomain.VARIABLEDOMAIN_UNKNOWN;
        };
    }

    /**
     * The variable named {@code (variable, domain)} among {@code infos} (the server's own D23 answer: the server never
     * takes a variable's expression from the client, design §4 notes); null when there is none.
     */
    public static VtuVarInfo find(VtuVarInfo[] infos, String variable, String domain) {
        if (infos == null) {
            return null;
        }
        for (VtuVarInfo v : infos) {
            if (v.name != null && v.name.equals(variable) && v.domainName != null && v.domainName.equals(domain)) {
                return v;
            }
        }
        return null;
    }

    // ------------------------------------------------------------------ requests

    /** The errors of {@code vtu/meshes}' query: {@code timeIndex} sent once, a whole number. */
    public static List<FieldError> validateMeshesQuery(List<String> timeIndex) {
        return validateParams(Map.of(TIME_INDEX_PARAM, nonNull(timeIndex)), List.of(TIME_INDEX_PARAM));
    }

    /** The errors of {@code vtu/field-values}' query: each of {@code variable}, {@code domain}, {@code timeIndex} once. */
    public static List<FieldError> validateFieldQuery(List<String> variable, List<String> domain, List<String> timeIndex) {
        Map<String, List<String>> params = new HashMap<>();
        params.put(VARIABLE_PARAM, nonNull(variable));
        params.put(DOMAIN_PARAM, nonNull(domain));
        params.put(TIME_INDEX_PARAM, nonNull(timeIndex));
        return validateParams(params, List.of(VARIABLE_PARAM, DOMAIN_PARAM, TIME_INDEX_PARAM));
    }

    private static List<String> nonNull(List<String> values) {
        return values == null ? List.of() : values;
    }

    /** Each parameter required, sent once and not empty; {@code timeIndex} a whole number (FM §2.6 rules). */
    private static List<FieldError> validateParams(Map<String, List<String>> params, List<String> order) {
        List<FieldError> errors = new ArrayList<>();
        for (String name : order) {
            List<String> values = params.get(name);
            if (values.size() > 1) {
                errors.add(new FieldError(name, FieldError.INVALID_VALUE,
                        "Send " + name + " once; it was sent " + values.size() + " times."));
            } else if (values.isEmpty() || values.get(0) == null || values.get(0).isEmpty()) {
                errors.add(new FieldError(name, FieldError.REQUIRED, "Send " + name + "."));
            } else if (name.equals(TIME_INDEX_PARAM) && FieldValuesMapper.timeIndexOf(values.get(0)) == null) {
                errors.add(new FieldError(name, FieldError.INVALID_VALUE,
                        "The time index is a whole number, an index into the dataset's info.times."));
            }
        }
        return errors;
    }

    /**
     * The errors of a VTU request for {@code timeIndex} of a dataset (design §7): {@value #UNSUPPORTED_FORMAT} for
     * results without VTU meshes here, {@link FieldError#OUT_OF_RANGE} for a time index outside {@code info.times}, or
     * for Chombo's meshes ({@code meshes}) any time index but 0 (one static mesh).
     */
    public static List<FieldError> validate(DatasetInfo info, int timeIndex, boolean meshes) {
        List<FieldError> errors = new ArrayList<>();
        if (!hasVtu(info)) {
            errors.add(noVtu(info));
            return errors;
        }
        int times = info.times() == null ? 0 : info.times().size();
        if (timeIndex < 0 || timeIndex >= times) {
            errors.add(new FieldError(TIME_INDEX_PARAM, FieldError.OUT_OF_RANGE, times == 0
                    ? "The results have no saved times." : "The time index must be from 0 to " + (times - 1) + "."));
        } else if (meshes && info.format() == ResultsFormat.CHOMBO && timeIndex != 0) {
            errors.add(new FieldError(TIME_INDEX_PARAM, FieldError.OUT_OF_RANGE,
                    "Chombo results have one VTU mesh, at time index 0."));
        }
        return errors;
    }

    /**
     * Whether the dataset has VTU meshes, as its {@code info.outputs.vtu} says: Chombo results saved in Chombo's format,
     * and moving boundary results. A Chombo run that saved its results only in VCell's format has none.
     */
    public static boolean hasVtu(DatasetInfo info) {
        return info.outputs() != null && info.outputs().vtu() && VTU_FORMATS.contains(info.format());
    }

    /**
     * {@value #UNSUPPORTED_FORMAT} for a dataset without VTU meshes ({@link #hasVtu} false): its format has none here,
     * or it is a Chombo run saved only in VCell's format.
     */
    public static FieldError noVtu(DatasetInfo info) {
        if (info.format() == ResultsFormat.CHOMBO) {
            return new FieldError("simulationId", UNSUPPORTED_FORMAT, "These Chombo results were saved only in "
                    + "VCell's format, not in Chombo's, so they have no VTU meshes; their field values and Chombo mesh "
                    + "file are served. To get VTU meshes, select the 'Chombo' data format in the solver options and rerun.");
        }
        return unsupportedFormat(info.format());
    }

    /** {@value #UNSUPPORTED_FORMAT} for results of {@code format}: the field is the path's dataset. */
    public static FieldError unsupportedFormat(ResultsFormat format) {
        return new FieldError("simulationId", UNSUPPORTED_FORMAT,
                "VTU meshes of " + (format == null ? "these" : format.value()) + " results are not served here; only "
                        + "Chombo and moving boundary results have them.");
    }

    /** {@value FieldValuesMapper#UNKNOWN_NAME}: no VTU variable {@code (variable, domain)} ({@code vtu/variables}). */
    public static FieldError unknownVariable(String variable, String domain) {
        return new FieldError(VARIABLE_PARAM, FieldValuesMapper.UNKNOWN_NAME, "The results have no VTU variable '" + variable
                + "' in domain '" + domain + "' (vtu/variables lists them).");
    }

    /** {@value FieldValuesMapper#UNSUPPORTED_VARIABLE}: RPC answers no values of this variable (null). */
    public static FieldError noValues(VtuVarInfo variable) {
        return new FieldError(VARIABLE_PARAM, FieldValuesMapper.UNSUPPORTED_VARIABLE, "The results have no VTU values of '"
                + variable.name + "' (a " + (variable.variableDomain == null ? "variable" : variable.variableDomain.getName())
                + " variable) in " + variable.domainName + ".");
    }

    /**
     * {@value FieldValuesMapper#UNSUPPORTED_VARIABLE}: a function the VTU writers do not evaluate on this mesh
     * ({@code reason}, from {@code VtuFunctionNotEvaluatedException}): a size or field function, a Chombo membrane
     * function.
     */
    public static FieldError notEvaluated(VtuVarInfo variable, String reason) {
        return new FieldError(VARIABLE_PARAM, FieldValuesMapper.UNSUPPORTED_VARIABLE, "Function '" + variable.name
                + "' has no values on the VTU mesh of " + variable.domainName + ": " + reason + ".");
    }

    /** {@value #UNSUPPORTED_FORMAT} for the Chombo mesh file of results that are not Chombo's. */
    public static FieldError notChombo(ResultsFormat format) {
        return new FieldError("meshId", UNSUPPORTED_FORMAT, "Only Chombo results have a Chombo mesh file; these are "
                + (format == null ? "other" : format.value()) + " results.");
    }

    // ------------------------------------------------------------------ meshes (V2)

    /**
     * Domain to wire: the VTU files RPC {@code getEmptyVtuMeshFiles} answers for one time, one row per domain in its
     * order, the VTU bytes unchanged, in one record batch (design §5, VD-3).
     */
    public static ArrowStream meshesToArrow(VtuFileContainer container, int timeIndex, String meshVersion) {
        List<VtuFileContainer.VtuMesh> meshes = container.getVtuMeshes();
        Map<String, String> md = new HashMap<>();
        md.put(META_TIME_INDEX, Integer.toString(timeIndex));
        if (meshVersion != null) {
            md.put(META_MESH_VERSION, meshVersion);
        }
        Schema schema = new Schema(List.of(utf8Field(DOMAIN_COLUMN, true),
                new Field(TIME_COLUMN, FieldType.notNullable(new ArrowType.FloatingPoint(FloatingPointPrecision.DOUBLE)), null),
                binaryField(CONTENT_COLUMN, false)), md);
        return new ArrowStream(schema, meshes.size(), (root, sink) -> {
            VarCharVector domains = (VarCharVector) root.getVector(DOMAIN_COLUMN);
            Float8Vector times = (Float8Vector) root.getVector(TIME_COLUMN);
            VarBinaryVector contents = (VarBinaryVector) root.getVector(CONTENT_COLUMN);
            domains.allocateNew(meshes.size());
            times.allocateNew(meshes.size());
            long bytes = 0;
            for (VtuFileContainer.VtuMesh m : meshes) {
                bytes += m.vtuMeshContents == null ? 0 : m.vtuMeshContents.length;
            }
            contents.allocateNew(Math.max(bytes, 1), meshes.size());
            for (int i = 0; i < meshes.size(); i++) {
                VtuFileContainer.VtuMesh m = meshes.get(i);
                if (m.domainName == null) {
                    domains.setNull(i);
                } else {
                    domains.setSafe(i, m.domainName.getBytes(java.nio.charset.StandardCharsets.UTF_8));
                }
                times.set(i, m.time);
                contents.setSafe(i, m.vtuMeshContents == null ? new byte[0] : m.vtuMeshContents);
            }
            domains.setValueCount(meshes.size());
            times.setValueCount(meshes.size());
            contents.setValueCount(meshes.size());
            sink.writeBatch(meshes.size());
        });
    }

    /**
     * Wire to domain: the {@code VtuFileContainer} of a meshes stream ({@link #meshesToArrow}), read through
     * {@link ArrowStream#read}, which checks the declared row count.
     */
    public static VtuFileContainer meshesFromArrow(InputStream in) throws IOException {
        VtuFileContainer container = new VtuFileContainer();
        ArrowStream.read(in, batch -> {
            FieldVector d = batch.getVector(DOMAIN_COLUMN);
            FieldVector t = batch.getVector(TIME_COLUMN);
            FieldVector c = batch.getVector(CONTENT_COLUMN);
            if (!(d instanceof VarCharVector domains) || !(t instanceof Float8Vector times)
                    || !(c instanceof VarBinaryVector contents)) {
                throw new IOException("the stream is not a VTU meshes table (domain, time, content)");
            }
            for (int i = 0; i < batch.getRowCount(); i++) {
                String domain = domains.isNull(i) ? null
                        : new String(domains.get(i), java.nio.charset.StandardCharsets.UTF_8);
                container.addVtuMesh(new VtuFileContainer.VtuMesh(domain, times.get(i), contents.get(i)));
            }
        });
        return container;
    }

    /** Domain to wire: the JSON form of the meshes (the files in base64), in the container's order. */
    public static org.vcell.api.dto.data.VtuMeshes meshesToDto(VtuFileContainer container, int timeIndex, String meshVersion) {
        List<org.vcell.api.dto.data.VtuMesh> meshes = new ArrayList<>();
        for (VtuFileContainer.VtuMesh m : container.getVtuMeshes()) {
            meshes.add(new org.vcell.api.dto.data.VtuMesh(m.domainName, m.time, m.vtuMeshContents));
        }
        return new org.vcell.api.dto.data.VtuMeshes(timeIndex, meshVersion, Collections.unmodifiableList(meshes));
    }

    /** Wire to domain: the {@code VtuFileContainer} of the JSON form. */
    public static VtuFileContainer meshesFromDto(org.vcell.api.dto.data.VtuMeshes dto) {
        VtuFileContainer container = new VtuFileContainer();
        for (org.vcell.api.dto.data.VtuMesh m : dto.meshes()) {
            container.addVtuMesh(new VtuFileContainer.VtuMesh(m.domain(), m.time(), m.content()));
        }
        return container;
    }

    // ------------------------------------------------------------------ field values (V3)

    /**
     * The values of a VTU variable that are missing: Chombo's sentinel ({@link FieldValuesMapper#CHOMBO_SENTINEL}, as
     * {@code field-values} marks it, style §2.3 rule 3); none for moving boundary results.
     */
    public static BitSet missingOf(double[] values, ResultsFormat format) {
        return format == ResultsFormat.CHOMBO ? FieldValuesMapper.chomboSentinel(values) : new BitSet(values.length);
    }

    /**
     * What a missing value of {@code format} is filled back with to equal RPC's answer: RPC's VTU values are the stored
     * values as they are, so Chombo's sentinel.
     */
    public static double fillFor(ResultsFormat format) {
        return format == ResultsFormat.CHOMBO ? FieldValuesMapper.CHOMBO_SENTINEL : 0.0;
    }

    /** Domain to wire: the JSON form of a VTU variable's values. */
    public static VtuFieldValues fieldToDto(String variable, String domain, int timeIndex, double time,
                                            String valuesVersion, double[] values, BitSet missing) {
        List<Double> list = new ArrayList<>(values.length);
        for (int i = 0; i < values.length; i++) {
            list.add(missing != null && missing.get(i) ? null : values[i]);
        }
        return new VtuFieldValues(variable, domain, timeIndex, time, valuesVersion, Collections.unmodifiableList(list));
    }

    /** Domain to wire: the Arrow form of a VTU variable's values, a float64 column {@code value} as #7's. */
    public static ArrowStream fieldToArrow(String variable, String domain, int timeIndex, double time,
                                           String valuesVersion, double[] values, BitSet missing, int batchValues) {
        Map<String, String> md = new HashMap<>();
        md.put(META_VARIABLE, variable);
        md.put(META_DOMAIN, domain);
        md.put(META_TIME_INDEX, Integer.toString(timeIndex));
        md.put(META_TIME, Double.toString(time));
        md.put(META_VALUES_VERSION, valuesVersion);
        return ArrowStream.float64Column(FieldValuesMapper.VALUE_COLUMN, values, missing, md, batchValues);
    }

    /**
     * Wire to domain: the {@code double[]} RPC {@code getVtuMeshData} answered, from a VTU variable's Arrow stream
     * (row count checked), each missing value filled with {@code fill} ({@link #fillFor}).
     */
    public static double[] fieldFromArrow(InputStream in, double fill) throws IOException {
        return timedFieldFromArrow(in, fill).values();
    }

    /** A VTU variable's values and the time the server read them at ({@link #META_TIME}; NaN when absent). */
    public record TimedField(double time, double[] values) {
    }

    /** {@link #fieldFromArrow}, with the time the server says the values are of. */
    public static TimedField timedFieldFromArrow(InputStream in, double fill) throws IOException {
        double[][] out = {new double[0]};
        int[] n = {0};
        Schema schema = ArrowStream.read(in, batch -> {
            FieldVector v = batch.getVector(FieldValuesMapper.VALUE_COLUMN);
            if (!(v instanceof Float8Vector f)) {
                throw new IOException("the stream has no float64 " + FieldValuesMapper.VALUE_COLUMN + " column");
            }
            int rows = batch.getRowCount();
            if (n[0] + rows > out[0].length) {
                out[0] = java.util.Arrays.copyOf(out[0], Math.max(n[0] + rows, 2 * out[0].length));
            }
            for (int i = 0; i < rows; i++) {
                out[0][n[0]++] = f.isNull(i) ? fill : f.get(i);
            }
        });
        if (schema.getCustomMetadata() == null || !schema.getCustomMetadata().containsKey(META_VARIABLE)) {
            throw new IOException("the stream is not a VTU variable's values");
        }
        String t = schema.getCustomMetadata().get(META_TIME);
        double time = t == null ? Double.NaN : Double.parseDouble(t);
        return new TimedField(time, n[0] == out[0].length ? out[0] : java.util.Arrays.copyOf(out[0], n[0]));
    }

    /** Wire to domain: the {@code double[]} of the JSON form, each missing value filled with {@code fill}. */
    public static double[] fieldFromDto(VtuFieldValues dto, double fill) {
        double[] values = new double[dto.values().size()];
        for (int i = 0; i < values.length; i++) {
            Double v = dto.values().get(i);
            values[i] = v == null ? fill : v;
        }
        return values;
    }

    // ------------------------------------------------------------------ Arrow fields

    /** A utf8 column. */
    static Field utf8Field(String column, boolean nullable) {
        return new Field(column, nullable ? FieldType.nullable(ArrowType.Utf8.INSTANCE)
                : FieldType.notNullable(ArrowType.Utf8.INSTANCE), null);
    }

    /** A binary column. */
    static Field binaryField(String column, boolean nullable) {
        return new Field(column, nullable ? FieldType.nullable(ArrowType.Binary.INSTANCE)
                : FieldType.notNullable(ArrowType.Binary.INSTANCE), null);
    }
}
