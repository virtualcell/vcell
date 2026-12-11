package org.vcell.api.mapping.data;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.vcell.api.dto.data.DatasetInfo;
import org.vcell.api.dto.data.DatasetVariable;
import org.vcell.api.dto.data.FieldValues;
import org.vcell.api.dto.data.FieldValuesQuery;
import org.vcell.api.dto.data.FunctionDefinition;
import org.vcell.api.dto.data.ResultsFormat;
import org.vcell.api.dto.data.VariableKind;
import org.vcell.api.dto.problem.FieldError;
import org.vcell.api.mapping.arrow.ArrowStream;
import org.vcell.util.document.User;

import cbit.vcell.math.MathException;
import cbit.vcell.simdata.OutputContext;
import cbit.vcell.simdata.PDEDataInfo;
import cbit.vcell.simdata.SimDataBlock;
import cbit.vcell.solver.AnnotatedFunction;
import cbit.vcell.solvers.CartesianMesh;
import cbit.vcell.solvers.CartesianMeshFactory;
import cbit.vcell.solvers.SubdomainInfo;

/**
 * Maps the values of one variable at one time between the wire ({@link FieldValues}) and the {@link SimDataBlock}
 * RPC {@code getSimDataBlock} (D15) answers (docs/api-v2-field-values-mesh-design.md §2.2, §2.4, §2.5).
 *
 * <p><b>Missing values.</b> The server marks a value missing (null on the wire, a cleared validity bit in Arrow)
 * where nothing is there (style §2.3 rule 1):
 * <ul>
 *   <li>outside the variable's domain (FM-5; {@link #outsideDomain}): finite volume stores 0.0 there for state
 *   variables and evaluates functions there anyway;</li>
 *   <li>where the Chombo solver stored its sentinel {@value #CHOMBO_SENTINEL} (FM-8; {@link #chomboSentinel}).</li>
 * </ul>
 * The desktop fills missing values back with what RPC returns there ({@link #fillFor}): 0.0 for finite volume, NaN
 * for Chombo (RPC turns the sentinel into NaN). So a state variable maps back bit-identical to RPC; a function
 * differs from RPC only outside its domain.
 */
public final class FieldValuesMapper {

    /** The value the Chombo solver stores where an element holds no value (DataSetControllerImpl.getSimDataBlock). */
    public static final double CHOMBO_SENTINEL = 1.23456789e300;

    /** The column of a field's Arrow stream (design §2.3). */
    public static final String VALUE_COLUMN = "value";

    /** Schema metadata keys of a field's Arrow stream: what the JSON form carries outside {@code values} (§2.3). */
    public static final String META_VARIABLE = "vcell.variable";
    public static final String META_KIND = "vcell.kind";
    public static final String META_DOMAIN = "vcell.domain";
    public static final String META_TIME_INDEX = "vcell.timeIndex";
    public static final String META_TIME = "vcell.time";
    public static final String META_MESH_ID = "vcell.meshId";
    public static final String META_SUBDOMAIN = "vcell.subdomain";
    public static final String META_VALUES_VERSION = "vcell.valuesVersion";

    /** {@code validation-failed} codes of a field request (design §2.6), beside {@link FieldError#OUT_OF_RANGE}; catalogued in {@link FieldError} (CD-106). */
    public static final String UNKNOWN_NAME = org.vcell.api.dto.problem.FieldError.UNKNOWN_NAME;
    public static final String WRONG_DOMAIN = org.vcell.api.dto.problem.FieldError.WRONG_DOMAIN;
    public static final String UNSUPPORTED_VARIABLE = org.vcell.api.dto.problem.FieldError.UNSUPPORTED_VARIABLE;
    public static final String NOT_SPATIAL = org.vcell.api.dto.problem.FieldError.NOT_SPATIAL;

    /** The kinds of variable that have field values (§2.6: the others are {@value #UNSUPPORTED_VARIABLE}). */
    public static final java.util.Set<VariableKind> FIELD_KINDS = java.util.Collections.unmodifiableSet(
            java.util.EnumSet.of(VariableKind.VOLUME, VariableKind.MEMBRANE, VariableKind.VOLUME_REGION,
                    VariableKind.MEMBRANE_REGION));

    /** The results formats whose fields are served (§3; COMSOL is dead, non-spatial results have none). */
    public static final java.util.Set<ResultsFormat> FIELD_FORMATS = java.util.Collections.unmodifiableSet(
            java.util.EnumSet.of(ResultsFormat.FINITE_VOLUME, ResultsFormat.CHOMBO, ResultsFormat.MOVING_BOUNDARY));

    private FieldValuesMapper() {
    }

    // ------------------------------------------------------------------ missing values (server)

    /**
     * FM-5: the elements of a variable's values that lie outside its domain. The values are indexed by the
     * variable's kind: volume elements, membrane elements, volume regions or membrane regions.
     *
     * <p>Nothing is outside when the variable has no domain, or when the mesh cannot tell (a moving boundary or
     * Chombo mesh, or results that do not name their subdomains).
     *
     * @param mesh   the dataset's mesh
     * @param kind   the variable's kind
     * @param domain the variable's domain, or null
     * @return one bit per value, set where the value is outside the domain
     * @throws IllegalArgumentException for a kind without per-element values (post-processing, contour,
     *                                  non-spatial, point, undetermined), or a domain the mesh does not have
     */
    public static BitSet outsideDomain(CartesianMesh mesh, VariableKind kind, String domain) {
        Elements elements = elements(mesh, kind);
        BitSet outside = new BitSet(elements == null ? 0 : elements.count);
        if (domain == null || elements == null) {
            return outside;
        }
        BitSet inside = elements.regionsNamed(domain);
        if (inside.isEmpty() && !domainExists(mesh, kind, domain)) {
            throw new IllegalArgumentException("the mesh has no " + kind.value() + " domain named " + domain);
        }
        for (int e = 0; e < elements.count; e++) {
            if (!inside.get(elements.regionOf.applyAsInt(e))) {
                outside.set(e);
            }
        }
        return outside;
    }

    /** FM-8: the values that are the Chombo solver's sentinel, read before RPC turns them into NaN. */
    public static BitSet chomboSentinel(double[] values) {
        BitSet missing = new BitSet(values.length);
        for (int i = 0; i < values.length; i++) {
            if (values[i] == CHOMBO_SENTINEL) {
                missing.set(i);
            }
        }
        return missing;
    }

    /**
     * §2.4: the elements of one subdomain, in ascending element index, for a variable of this kind: a compartment's
     * volume elements or volume regions, or a membrane's membrane elements or membrane regions.
     *
     * @throws IllegalArgumentException if the mesh cannot tell, or {@code subdomain} is not a subdomain of the
     *                                  kind's sort (a membrane for a volume variable, or a name the mesh does not
     *                                  have)
     */
    public static int[] elementsOf(CartesianMesh mesh, VariableKind kind, String subdomain) {
        Elements elements = elements(mesh, kind);
        if (elements == null) {
            throw new IllegalArgumentException("this mesh does not name its subdomains");
        }
        if (!domainExists(mesh, kind, subdomain)) {
            throw new IllegalArgumentException("the mesh has no " + kind.value() + " domain named " + subdomain);
        }
        BitSet inside = elements.regionsNamed(subdomain);
        int n = 0;
        for (int e = 0; e < elements.count; e++) {
            if (inside.get(elements.regionOf.applyAsInt(e))) n++;
        }
        int[] out = new int[n];
        n = 0;
        for (int e = 0; e < elements.count; e++) {
            if (inside.get(elements.regionOf.applyAsInt(e))) out[n++] = e;
        }
        return out;
    }

    /** {@code elementsOf(mesh, kind, subdomain).length}, counted without allocating the list. */
    public static int countOf(CartesianMesh mesh, VariableKind kind, String subdomain) {
        Elements elements = elements(mesh, kind);
        if (elements == null) {
            throw new IllegalArgumentException("this mesh does not name its subdomains");
        }
        if (!domainExists(mesh, kind, subdomain)) {
            throw new IllegalArgumentException("the mesh has no " + kind.value() + " domain named " + subdomain);
        }
        BitSet inside = elements.regionsNamed(subdomain);
        int n = 0;
        for (int e = 0; e < elements.count; e++) {
            if (inside.get(elements.regionOf.applyAsInt(e))) n++;
        }
        return n;
    }

    /** The values at {@code elements}, in that order. */
    public static double[] select(double[] values, int[] elements) {
        double[] out = new double[elements.length];
        for (int i = 0; i < elements.length; i++) {
            out[i] = values[elements[i]];
        }
        return out;
    }

    /** The bits at {@code elements}, renumbered from 0. */
    public static BitSet select(BitSet bits, int[] elements) {
        BitSet out = new BitSet(elements.length);
        for (int i = 0; i < elements.length; i++) {
            out.set(i, bits.get(elements[i]));
        }
        return out;
    }

    /**
     * The values of a variable of one kind on a mesh: how many, and the region of each, read from the mesh one element
     * at a time (no per-element array: a field read's memory is reserved, and these are not in it); with the names of
     * the regions (a region the results name no subdomain for has none).
     */
    private static final class Elements {
        final int count;
        final java.util.function.IntUnaryOperator regionOf;
        final Map<Integer, String> regionNames;

        Elements(int count, java.util.function.IntUnaryOperator regionOf, Map<Integer, String> regionNames) {
            this.count = count;
            this.regionOf = regionOf;
            this.regionNames = regionNames;
        }

        /** The ids of the regions named {@code name}. */
        BitSet regionsNamed(String name) {
            BitSet ids = new BitSet();
            for (Map.Entry<Integer, String> r : regionNames.entrySet()) {
                if (name.equals(r.getValue())) ids.set(r.getKey());
            }
            return ids;
        }
    }

    /** The values of a variable of this kind; null when the mesh cannot tell (not finite volume, or no names). */
    private static Elements elements(CartesianMesh mesh, VariableKind kind) {
        switch (kind) {
            case VOLUME, MEMBRANE, VOLUME_REGION, MEMBRANE_REGION -> {
            }
            default -> throw new IllegalArgumentException("a " + kind.value() + " variable has no field values here");
        }
        if (MeshMapper.kindOf(mesh) != org.vcell.api.dto.data.MeshKind.CARTESIAN
                || !CartesianMeshFactory.isRepresentable(mesh) || CartesianMeshFactory.subdomainInfo(mesh) == null) {
            return null;
        }
        // representable: the mesh has its region info, so the region getters read it and never inflate the mesh
        Names n = names(mesh);
        return switch (kind) {
            case VOLUME -> new Elements(mesh.getISize().getXYZ(), mesh::getVolumeRegionIndex, n.volumeRegion);
            case MEMBRANE -> {
                cbit.vcell.solvers.MembraneElement[] elements = CartesianMeshFactory.membraneElements(mesh);
                yield new Elements(elements == null ? 0 : elements.length, mesh::getMembraneRegionIndex, n.membraneRegion);
            }
            case VOLUME_REGION -> {
                int[] ids = CartesianMeshFactory.volumeRegions(mesh).stream().mapToInt(CartesianMeshFactory.VolumeRegion::id).toArray();
                yield new Elements(ids.length, r -> ids[r], n.volumeRegion);
            }
            case MEMBRANE_REGION -> {
                int[] ids = CartesianMeshFactory.membraneRegions(mesh).stream().mapToInt(CartesianMeshFactory.MembraneRegion::id).toArray();
                yield new Elements(ids.length, r -> ids[r], n.membraneRegion);
            }
            default -> throw new IllegalStateException();
        };
    }

    private record Names(Map<Integer, String> volumeRegion, Map<Integer, String> membraneRegion) {
    }

    private static Names names(CartesianMesh mesh) {
        SubdomainInfo info = CartesianMeshFactory.subdomainInfo(mesh);
        Map<Integer, String> volume = new HashMap<>();
        Map<Integer, Integer> handle = new HashMap<>();
        for (CartesianMeshFactory.VolumeRegion r : CartesianMeshFactory.volumeRegions(mesh)) {
            volume.put(r.id(), r.subdomain());
            handle.put(r.id(), r.subvolumeHandle());
        }
        Map<Integer, String> membrane = new HashMap<>();
        for (CartesianMeshFactory.MembraneRegion r : CartesianMeshFactory.membraneRegions(mesh)) {
            String name = null;
            try {
                name = info.getMembraneSubdomainName(handle.get(r.insideVolumeRegion()), handle.get(r.outsideVolumeRegion()));
            } catch (MathException | NullPointerException e) {
                // no membrane named between these compartments
            }
            membrane.put(r.id(), name);
        }
        return new Names(volume, membrane);
    }

    /** True when the results name a compartment (volume kinds) or membrane (membrane kinds) {@code domain}. */
    private static boolean domainExists(CartesianMesh mesh, VariableKind kind, String domain) {
        SubdomainInfo info = CartesianMeshFactory.subdomainInfo(mesh);
        if (info == null || domain == null) {
            return false;
        }
        boolean volume = kind == VariableKind.VOLUME || kind == VariableKind.VOLUME_REGION;
        if (volume) {
            return Arrays.stream(info.getCompartmentSubdomainInfos()).anyMatch(c -> domain.equals(c.getName()));
        }
        return Arrays.stream(info.getMembraneSubdomainInfos()).anyMatch(m -> domain.equals(m.getName()));
    }

    // ------------------------------------------------------------------ request validation (design §2.6)

    /** The query parameters of {@code GET …/field-values} (design §2.1 #7). */
    public static final String VARIABLE_PARAM = "variable";
    public static final String TIME_INDEX_PARAM = "timeIndex";
    public static final String SUBDOMAIN_PARAM = "subdomain";

    /**
     * The {@code validation-failed} errors of the query parameters of {@code GET …/field-values} as sent, before
     * anything is resolved or read: {@link FieldError#REQUIRED} for a missing or empty {@code variable} or
     * {@code timeIndex}, {@link FieldError#INVALID_VALUE} for a {@code timeIndex} that is not a whole number and for an
     * empty {@code subdomain} (omit it for the whole mesh). A whole number outside the saved times is
     * {@link FieldError#OUT_OF_RANGE}, which {@link #validate} answers against the dataset. Empty when valid; then
     * {@link #timeIndexOf} parses {@code timeIndex}.
     */
    public static List<FieldError> validateQuery(String variable, String timeIndex, String subdomain) {
        List<FieldError> errors = new ArrayList<>();
        if (variable == null || variable.isEmpty()) {
            errors.add(new FieldError(VARIABLE_PARAM, FieldError.REQUIRED,
                    "Name the variable or stored function, as the dataset's info lists it."));
        }
        if (timeIndex == null || timeIndex.isEmpty()) {
            errors.add(new FieldError(TIME_INDEX_PARAM, FieldError.REQUIRED,
                    "Send the saved time's index into the dataset's info.times."));
        } else if (timeIndexOf(timeIndex) == null) {
            errors.add(new FieldError(TIME_INDEX_PARAM, FieldError.INVALID_VALUE,
                    "The time index is a whole number, an index into the dataset's info.times."));
        }
        if (subdomain != null && subdomain.isEmpty()) {
            errors.add(new FieldError(SUBDOMAIN_PARAM, FieldError.INVALID_VALUE,
                    "Omit the parameter for the whole mesh instead of sending it empty."));
        }
        return errors;
    }

    /**
     * {@link #validateQuery(String, String, String)} for the parameters as the request sent them, every occurrence of
     * each (empty when absent): a parameter sent more than once is {@link FieldError#INVALID_VALUE} (the request is
     * ambiguous; the mesh endpoints read every occurrence of {@code columns}, which is a list, but these are single
     * values). Otherwise each parameter's one value is validated.
     */
    public static List<FieldError> validateQuery(List<String> variable, List<String> timeIndex, List<String> subdomain) {
        List<FieldError> errors = new ArrayList<>();
        for (Map.Entry<String, List<String>> p : List.of(Map.entry(VARIABLE_PARAM, variable),
                Map.entry(TIME_INDEX_PARAM, timeIndex), Map.entry(SUBDOMAIN_PARAM, subdomain))) {
            if (p.getValue() != null && p.getValue().size() > 1) {
                errors.add(new FieldError(p.getKey(), FieldError.INVALID_VALUE,
                        "Send " + p.getKey() + " once; it was sent " + p.getValue().size() + " times."));
            }
        }
        if (!errors.isEmpty()) {
            return errors;
        }
        return validateQuery(single(variable), single(timeIndex), single(subdomain));
    }

    private static String single(List<String> values) {
        return values == null || values.isEmpty() ? null : values.get(0);
    }

    /**
     * A {@code timeIndex} parameter as an int: an optional minus sign and decimal digits (a negative one is then
     * {@link FieldError#OUT_OF_RANGE} by {@link #validate}); null when it is not such a whole number or does not fit.
     */
    public static Integer timeIndexOf(String timeIndex) {
        if (timeIndex == null || !timeIndex.matches("-?[0-9]{1,10}")) {
            return null;
        }
        try {
            return Integer.parseInt(timeIndex);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /**
     * The {@code validation-failed} errors of a request for {@code variable} at {@code timeIndex} of a dataset:
     * {@value #NOT_SPATIAL} for non-spatial results, {@value #UNSUPPORTED_VARIABLE} for a format or a kind of
     * variable without field values here (contour, a point function; post-processing variables are served since VD-5,
     * stored point variables since FM-20),
     * {@value #UNKNOWN_NAME} for a variable the dataset
     * does not have, {@link FieldError#OUT_OF_RANGE} for a time index outside {@code info.times}. Empty when valid.
     */
    public static List<FieldError> validate(DatasetInfo info, String variable, int timeIndex) {
        List<FieldError> errors = new ArrayList<>();
        if (info.format() == ResultsFormat.NONSPATIAL) {
            errors.add(new FieldError("variable", NOT_SPATIAL, "These results are not spatial: they have no field values."));
            return errors;
        }
        if (!FIELD_FORMATS.contains(info.format())) {
            errors.add(new FieldError("variable", UNSUPPORTED_VARIABLE,
                    "Field values of " + info.format().value() + " results are not available."));
            return errors;
        }
        DatasetVariable v = variableOf(info, variable);
        if (v == null) {
            errors.add(new FieldError("variable", UNKNOWN_NAME, "The results have no variable or function named '"
                    + variable + "'."));
        } else if (v.kind() == VariableKind.NONSPATIAL) {
            errors.add(new FieldError("variable", NOT_SPATIAL, "'" + variable + "' is not spatial."));
        } else if (!FIELD_KINDS.contains(v.kind()) && v.kind() != VariableKind.POST_PROCESSING && !isStoredPoint(v)) {
            // post-processing variables are served as stored, on their own grid (docs/api-v2-3d-viewer-data-design.md
            // §4 E1, VD-5), and a stored point variable as its one value (FM-20); contour variables, point functions
            // and the other kinds have no field values here
            errors.add(new FieldError("variable", UNSUPPORTED_VARIABLE, "Field values of a " + v.kind().value()
                    + " variable are not available."));
        }
        int times = info.times() == null ? 0 : info.times().size();
        if (timeIndex < 0 || timeIndex >= times) {
            errors.add(new FieldError("timeIndex", FieldError.OUT_OF_RANGE, times == 0
                    ? "The results have no saved times." : "The time index must be from 0 to " + (times - 1) + "."));
        }
        return errors;
    }

    /**
     * {@link FieldError#INVALID_VALUE} for a subdomain with a post-processing variable (VD-5): its values are on its
     * own grid, which has no subdomains.
     */
    public static FieldError postProcessingSubdomain(String variable) {
        return new FieldError(SUBDOMAIN_PARAM, FieldError.INVALID_VALUE, "'" + variable + "' is a post-processing variable: "
                + "its values are on its own grid, which has no subdomains. Omit subdomain.");
    }

    /**
     * True for a stored point variable (FM-20): a moving boundary point object's position, one value per saved time
     * (MovingBoundarySimDataReader lists the solver's {@code Point} datasets), served as RPC's one-value block. A
     * function of kind point is not served: no solver writes one and RPC sizes it by its arguments.
     */
    public static boolean isStoredPoint(DatasetVariable v) {
        return v != null && v.kind() == VariableKind.POINT && !v.function();
    }

    /**
     * {@link FieldError#INVALID_VALUE} for a subdomain with a point variable (FM-20): its one value is the point's,
     * in no subdomain of the mesh.
     */
    public static FieldError pointSubdomain(String variable) {
        return new FieldError(SUBDOMAIN_PARAM, FieldError.INVALID_VALUE, "'" + variable + "' is a point variable: "
                + "its one value is the point's, in no subdomain of the mesh. Omit subdomain.");
    }

    /** The dataset's variable or stored function named {@code name}; null when there is none. */
    public static DatasetVariable variableOf(DatasetInfo info, String name) {
        if (name == null || info.variables() == null) {
            return null;
        }
        for (DatasetVariable v : info.variables()) {
            if (name.equals(v.name())) {
                return v;
            }
        }
        return null;
    }

    /**
     * The {@code validation-failed} errors of {@code subdomain} for a variable of this kind (§2.4, §2.6):
     * {@value #WRONG_DOMAIN} for a subdomain of the other sort (a membrane for a volume variable, a compartment for a
     * membrane variable), {@value #UNKNOWN_NAME} for one the mesh does not name (or a mesh that names none). Empty
     * when valid or when {@code subdomain} is null.
     */
    public static List<FieldError> validateSubdomain(CartesianMesh mesh, VariableKind kind, String subdomain) {
        if (subdomain == null) {
            return List.of();
        }
        boolean meshNames = MeshMapper.kindOf(mesh) == org.vcell.api.dto.data.MeshKind.CARTESIAN
                && CartesianMeshFactory.isRepresentable(mesh) && CartesianMeshFactory.subdomainInfo(mesh) != null;
        if (meshNames && domainExists(mesh, kind, subdomain)) {
            return List.of();
        }
        VariableKind otherSort = kind == VariableKind.VOLUME || kind == VariableKind.VOLUME_REGION
                ? VariableKind.MEMBRANE : VariableKind.VOLUME;
        if (meshNames && domainExists(mesh, otherSort, subdomain)) {
            return List.of(new FieldError("subdomain", WRONG_DOMAIN, "'" + subdomain + "' is a "
                    + (otherSort == VariableKind.MEMBRANE ? "membrane" : "compartment") + "; a " + kind.value()
                    + " variable has values in " + (otherSort == VariableKind.MEMBRANE ? "compartments" : "membranes") + "."));
        }
        return List.of(new FieldError("subdomain", UNKNOWN_NAME, meshNames
                ? "The mesh has no subdomain named '" + subdomain + "'." : "These results do not name their subdomains."));
    }

    // ------------------------------------------------------------------ domain to wire

    /**
     * Domain to wire: values with the missing ones marked.
     *
     * @param values  the values, one per element (of the subdomain, when one is named)
     * @param missing set where a value is missing; null for none
     * @throws IllegalArgumentException if {@code missing} has a bit beyond the values
     */
    public static FieldValues toDto(String variable, VariableKind kind, String domain, int timeIndex, double time,
                                    String meshId, String subdomain, String valuesVersion, double[] values,
                                    BitSet missing) {
        if (missing != null && missing.length() > values.length) {
            throw new IllegalArgumentException("a missing value beyond the " + values.length + " values");
        }
        List<Double> list = new ArrayList<>(values.length);
        for (int i = 0; i < values.length; i++) {
            list.add(missing != null && missing.get(i) ? null : values[i]);
        }
        return new FieldValues(variable, kind, domain, timeIndex, time, meshId, subdomain, valuesVersion,
                Collections.unmodifiableList(list));
    }

    /**
     * Domain to wire: a whole-mesh block, named and timed as RPC answered it.
     *
     * @param missing set where a value is missing ({@link #outsideDomain}, {@link #chomboSentinel}); null for none
     */
    public static FieldValues toDto(SimDataBlock block, VariableKind kind, String domain, int timeIndex,
                                    String meshId, String valuesVersion, BitSet missing) {
        PDEDataInfo info = block.getPDEDataInfo();
        return toDto(info.getVarName(), kind, domain, timeIndex, info.getSimTime(), meshId, null, valuesVersion,
                block.getData(), missing);
    }

    /**
     * Domain to wire, binary form (§2.3): one float64 column {@value #VALUE_COLUMN}, missing values null in the
     * validity bitmap, in record batches of at most {@code batchValues}; the schema metadata carries the
     * {@code vcell.*} keys above (a null one is left out), and {@link ArrowStream} adds the row count.
     *
     * @param values  the values, never changed (they may be a cached array other responses share)
     * @param missing set where a value is missing; null for none
     */
    public static ArrowStream toArrow(String variable, VariableKind kind, String domain, int timeIndex, double time,
                                      String meshId, String subdomain, String valuesVersion, double[] values,
                                      BitSet missing, int batchValues) {
        if (missing != null && missing.length() > values.length) {
            throw new IllegalArgumentException("a missing value beyond the " + values.length + " values");
        }
        Map<String, String> metadata = new HashMap<>();
        metadata.put(META_VARIABLE, variable);
        metadata.put(META_KIND, kind.value());
        if (domain != null) metadata.put(META_DOMAIN, domain);
        metadata.put(META_TIME_INDEX, Integer.toString(timeIndex));
        metadata.put(META_TIME, Double.toString(time));
        metadata.put(META_MESH_ID, meshId);
        if (subdomain != null) metadata.put(META_SUBDOMAIN, subdomain);
        if (valuesVersion != null) metadata.put(META_VALUES_VERSION, valuesVersion);
        return ArrowStream.float64Column(VALUE_COLUMN, values, missing, metadata, batchValues);
    }

    // ------------------------------------------------------------------ wire to domain

    /**
     * Wire to domain: the values read from their Arrow stream ({@link #toArrow}) through {@link ArrowStream#read},
     * which checks the declared row count, as the JSON form's record: a cleared validity bit is a null value, and the
     * {@code vcell.*} schema metadata fills the record's other fields.
     *
     * @throws IOException the stream is malformed or short, has no float64 {@value #VALUE_COLUMN} column, or lacks
     *                     the metadata a field's stream carries
     */
    public static FieldValues fromArrow(java.io.InputStream in) throws java.io.IOException {
        List<Double> values = new ArrayList<>();
        org.apache.arrow.vector.types.pojo.Schema schema = ArrowStream.read(in, batch -> {
            org.apache.arrow.vector.FieldVector v = batch.getVector(VALUE_COLUMN);
            if (!(v instanceof org.apache.arrow.vector.Float8Vector f)) {
                throw new java.io.IOException("the stream has no float64 " + VALUE_COLUMN + " column: not a field's values");
            }
            for (int i = 0; i < batch.getRowCount(); i++) {
                values.add(f.isNull(i) ? null : f.get(i));
            }
        });
        Map<String, String> md = schema.getCustomMetadata();
        if (schema.findField(VALUE_COLUMN) == null || md == null) {
            throw new java.io.IOException("the stream has no " + VALUE_COLUMN + " column: not a field's values");
        }
        try {
            return new FieldValues(required(md, META_VARIABLE), VariableKind.fromValue(required(md, META_KIND)),
                    md.get(META_DOMAIN), Integer.parseInt(required(md, META_TIME_INDEX)),
                    Double.parseDouble(required(md, META_TIME)), required(md, META_MESH_ID), md.get(META_SUBDOMAIN),
                    md.get(META_VALUES_VERSION), Collections.unmodifiableList(values));
        } catch (IllegalArgumentException e) {
            throw new java.io.IOException("the stream's metadata is not a field's: " + e.getMessage(), e);
        }
    }

    /**
     * A field's Arrow stream read straight into the desktop's block (field values step 9): what
     * {@code toSimDataBlock(fromArrow(in), …)} answers, without a boxed {@code Double} per value, which at 10⁶-10⁷
     * values costs the desktop more than the transfer. {@code header} is the stream's record with no values.
     */
    public record ArrowBlock(FieldValues header, SimDataBlock block) {
    }

    /**
     * Wire to domain: the block of a field's Arrow stream ({@link #toArrow}) read through {@link ArrowStream#read},
     * which checks the declared row count; a cleared validity bit is filled with {@code fill}. Equal to
     * {@code toSimDataBlock(fromArrow(in), owner, simId, timeStamp, fill)}.
     *
     * @throws java.io.IOException as {@link #fromArrow}, and for a subdomain's values (a block is the whole mesh)
     */
    public static ArrowBlock blockFromArrow(java.io.InputStream in, User owner, String simId, long timeStamp, double fill)
            throws java.io.IOException {
        double[][] data = {new double[0]};
        int[] n = {0};
        org.apache.arrow.vector.types.pojo.Schema schema = ArrowStream.read(in, batch -> {
            org.apache.arrow.vector.FieldVector v = batch.getVector(VALUE_COLUMN);
            if (!(v instanceof org.apache.arrow.vector.Float8Vector f)) {
                throw new java.io.IOException("the stream has no float64 " + VALUE_COLUMN + " column: not a field's values");
            }
            if (data[0].length == 0) {
                // the declared total, already checked against the batches by ArrowStream.read as they come
                data[0] = new double[(int) Math.min(Integer.MAX_VALUE - 8, declaredRows(batch.getSchema()))];
            }
            int rows = batch.getRowCount();
            if (n[0] + rows > data[0].length) {
                data[0] = Arrays.copyOf(data[0], Math.max(n[0] + rows, data[0].length * 2));
            }
            for (int i = 0; i < rows; i++) {
                data[0][n[0] + i] = f.isNull(i) ? fill : f.get(i);
            }
            n[0] += rows;
        });
        Map<String, String> md = schema.getCustomMetadata();
        if (schema.findField(VALUE_COLUMN) == null || md == null) {
            throw new java.io.IOException("the stream has no " + VALUE_COLUMN + " column: not a field's values");
        }
        FieldValues header;
        try {
            header = new FieldValues(required(md, META_VARIABLE), VariableKind.fromValue(required(md, META_KIND)),
                    md.get(META_DOMAIN), Integer.parseInt(required(md, META_TIME_INDEX)),
                    Double.parseDouble(required(md, META_TIME)), required(md, META_MESH_ID), md.get(META_SUBDOMAIN),
                    md.get(META_VALUES_VERSION), List.of());
        } catch (IllegalArgumentException e) {
            throw new java.io.IOException("the stream's metadata is not a field's: " + e.getMessage(), e);
        }
        if (header.subdomain() != null) {
            throw new java.io.IOException("a block holds the whole mesh, not subdomain " + header.subdomain());
        }
        double[] values = n[0] == data[0].length ? data[0] : Arrays.copyOf(data[0], n[0]);
        return new ArrowBlock(header, new SimDataBlock(new PDEDataInfo(owner, simId, header.variable(), header.time(),
                timeStamp), values, DatasetVariableMapper.toVariableType(header.kind())));
    }

    private static long declaredRows(org.apache.arrow.vector.types.pojo.Schema schema) {
        String declared = schema.getCustomMetadata() == null ? null : schema.getCustomMetadata().get(ArrowStream.ROW_COUNT_KEY);
        try {
            return declared == null ? 0 : Math.max(0, Long.parseLong(declared));
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private static String required(Map<String, String> metadata, String key) throws java.io.IOException {
        String value = metadata.get(key);
        if (value == null) {
            throw new java.io.IOException("the stream's metadata has no " + key);
        }
        return value;
    }

    /** FM-5 and FM-8: what RPC returns where v2 has a missing value: NaN for Chombo results, 0.0 otherwise. */
    public static double fillFor(ResultsFormat format) {
        return format == ResultsFormat.CHOMBO ? Double.NaN : 0.0;
    }

    /**
     * Wire to domain: the block RPC {@code getSimDataBlock} answers, missing values filled with {@code fill}.
     *
     * @param owner     the dataset's owner, as the desktop's identifier names it
     * @param simId     the dataset's id, as the desktop's identifier names it ({@code VCDataIdentifier.getID()})
     * @param timeStamp the block's modification time (the desktop caches by it)
     * @param fill      the value for a missing one ({@link #fillFor})
     * @throws IllegalArgumentException for a subdomain's values (a block is the whole mesh)
     */
    public static SimDataBlock toSimDataBlock(FieldValues values, User owner, String simId, long timeStamp, double fill) {
        if (values.subdomain() != null) {
            throw new IllegalArgumentException("a block holds the whole mesh, not subdomain " + values.subdomain());
        }
        double[] data = new double[values.values().size()];
        for (int i = 0; i < data.length; i++) {
            Double v = values.values().get(i);
            data[i] = v == null ? fill : v;
        }
        return new SimDataBlock(new PDEDataInfo(owner, simId, values.variable(), values.time(), timeStamp), data,
                DatasetVariableMapper.toVariableType(values.kind()));
    }

    /**
     * Domain to wire: the query for one variable at one time with the desktop's own functions (FM-10), each with its
     * domain and its function type as the kind, so the server evaluates it as RPC does (build step 7). A type without
     * field values here (none the desktop gives a spatial result's output functions) is left for the server to infer.
     *
     * @param context the desktop's output functions; null for none
     */
    public static FieldValuesQuery queryOf(String variable, int timeIndex, String subdomain, OutputContext context) {
        List<FunctionDefinition> functions = new ArrayList<>();
        if (context != null && context.getOutputFunctions() != null) {
            for (AnnotatedFunction f : context.getOutputFunctions()) {
                VariableKind kind = f.getFunctionType() == null ? null : DatasetVariableMapper.kindOf(f.getFunctionType());
                functions.add(new FunctionDefinition(f.getName(), f.getExpression().infix(),
                        f.getDomain() == null ? null : f.getDomain().getName(),
                        kind != null && FIELD_KINDS.contains(kind) ? kind : null));
            }
        }
        return new FieldValuesQuery(variable, timeIndex, subdomain, List.copyOf(functions));
    }
}
