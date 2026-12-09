package org.vcell.api.mapping.data;

import java.util.ArrayList;
import java.util.List;

import org.vcell.api.dto.data.DatasetInfo;
import org.vcell.api.dto.data.IndexPoints;
import org.vcell.api.dto.data.LineScan;
import org.vcell.api.dto.data.LineScanQuery;
import org.vcell.api.dto.data.LineScanSelection;
import org.vcell.api.dto.data.VariableKind;
import org.vcell.api.dto.problem.FieldError;

import cbit.vcell.math.VariableType;
import cbit.vcell.simdata.SpatialSelection;
import cbit.vcell.solvers.CartesianMesh;

/**
 * Line scans (RPC D4, {@code getLineScan}) between the wire and the domain (docs/api-v2-time-series-design.md §3.4,
 * TS-4): the client samples its drawn curve on the dataset's mesh ({@code SpatialSelection.getIndexSamples}), sends the
 * samples, and the server runs the rest of {@code getLineScan} ({@code DataSetControllerImpl.getLineScanValues}).
 */
public final class LineScanMapper {

    public static final String TIME_INDEX = "timeIndex";
    public static final String VARIABLE = "variable";
    public static final String SELECTION = "selection";
    public static final String SAMPLES = "samples";

    private LineScanMapper() {
    }

    /**
     * The {@code validation-failed} errors of a line-scan query as sent, before anything is resolved or read:
     * {@code required}, {@code invalid-value} (an unknown selection, crossings on a membrane selection or of the wrong
     * length), {@code too-many} (samples), the functions' own. Empty when valid.
     */
    public static List<FieldError> validateQuery(LineScanQuery query) {
        List<FieldError> errors = new ArrayList<>();
        if (query == null) {
            errors.add(new FieldError(SAMPLES, FieldError.REQUIRED,
                    "Send the query: meshId, timeIndex, variable, selection and samples."));
            return errors;
        }
        TimeSeriesMapper.requireMesh(query.meshId(), errors);
        if (query.timeIndex() == null) {
            errors.add(new FieldError(TIME_INDEX, FieldError.REQUIRED, "Send the saved time's index."));
        } else if (query.timeIndex() < 0) {
            errors.add(new FieldError(TIME_INDEX, FieldError.OUT_OF_RANGE, "A time index is 0 or more."));
        }
        if (query.variable() == null || query.variable().isEmpty()) {
            errors.add(new FieldError(VARIABLE, FieldError.REQUIRED,
                    "Name the variable, stored function or one of the functions of the query."));
        }
        if (query.selection() == null) {
            errors.add(new FieldError(SELECTION, FieldError.REQUIRED, "Send the selection: 'volume' or 'membrane'."));
        } else if (query.selection() == LineScanSelection.UNKNOWN) {
            errors.add(new FieldError(SELECTION, FieldError.INVALID_VALUE, "The selection is 'volume' or 'membrane'."));
        }
        if (query.samples() == null) {
            errors.add(new FieldError(SAMPLES, FieldError.REQUIRED, "Send the samples along the curve."));
        } else {
            TimeSeriesMapper.validateIndexPoints(query.samples(), SAMPLES, 1, errors);
            if (query.samples().crossingMembraneIndices() != null && query.selection() == LineScanSelection.MEMBRANE) {
                errors.add(new FieldError(SAMPLES + ".crossingMembraneIndices", FieldError.INVALID_VALUE,
                        "Crossings are for a volume selection only."));
            }
        }
        errors.addAll(ClientFunctions.validateFunctions(query.functions()));
        return errors;
    }

    /**
     * The errors of a line-scan query against the dataset's view (with the query's functions) and its mesh: the
     * variable ({@link TimeSeriesMapper#variableError}), its kind against the selection ({@code wrong-domain}: a volume
     * selection reads a volume or volume-region variable, a membrane selection a membrane or membrane-region one, as
     * RPC's), each sample within the variable's array and each crossing within the membrane elements
     * ({@code out-of-range}), the time within the saved times.
     */
    public static List<FieldError> validate(DatasetInfo info, CartesianMesh mesh, LineScanQuery query) {
        List<FieldError> errors = new ArrayList<>();
        int times = info.times() == null ? 0 : info.times().size();
        if (query.timeIndex() >= times) {
            errors.add(new FieldError(TIME_INDEX, FieldError.OUT_OF_RANGE, times == 0 ? "The results have no saved times."
                    : "A time index is from 0 to " + (times - 1) + "."));
        }
        FieldError e = TimeSeriesMapper.variableError(info, query.variable(), VARIABLE);
        if (e != null) {
            errors.add(e);
            return errors;
        }
        VariableKind kind = FieldValuesMapper.variableOf(info, query.variable()).kind();
        boolean volume = query.selection() == LineScanSelection.VOLUME;
        if (volume != (kind == VariableKind.VOLUME || kind == VariableKind.VOLUME_REGION)) {
            errors.add(new FieldError(VARIABLE, FieldValuesMapper.WRONG_DOMAIN, "A " + query.selection().value()
                    + " selection does not read a " + kind.value() + " variable."));
            return errors;
        }
        int size = TimeSeriesMapper.arraySize(mesh, kind);
        List<Integer> indices = query.samples().indices();
        for (int j = 0; j < indices.size(); j++) {
            if (indices.get(j) >= size) {
                errors.add(new FieldError(SAMPLES + ".indices[" + j + "]", FieldError.OUT_OF_RANGE, "A " + kind.value()
                        + " index is from 0 to " + (size - 1) + "."));
                break;
            }
        }
        List<Integer> crossings = query.samples().crossingMembraneIndices();
        if (crossings != null) {
            int membranes = mesh.getNumMembraneElements();
            for (int j = 0; j < crossings.size(); j++) {
                if (crossings.get(j) >= membranes) {
                    errors.add(new FieldError(SAMPLES + ".crossingMembraneIndices[" + j + "]", FieldError.OUT_OF_RANGE,
                            "A membrane element index is from 0 to " + (membranes - 1) + ", or -1."));
                    break;
                }
            }
        }
        return errors;
    }

    /** True for a volume selection. */
    public static boolean volumeSelection(LineScanQuery query) {
        return query.selection() == LineScanSelection.VOLUME;
    }

    /** The samples' element indexes. */
    public static int[] sampledIndexes(LineScanQuery query) {
        return TimeSeriesMapper.ints(query.samples().indices());
    }

    /** The samples' crossings, or null for none. */
    public static int[] crossings(LineScanQuery query) {
        List<Integer> c = query.samples().crossingMembraneIndices();
        return c == null ? null : TimeSeriesMapper.ints(c);
    }

    /**
     * The selection type {@code getLineScanValues} checks the variable against: the variable's own type (a v2 query
     * names its variable's kind; the client checks its selection against it before sending, {@link #checkSelection}).
     */
    public static VariableType selectionType(VariableKind kind) {
        return DatasetVariableMapper.toVariableType(kind);
    }

    /** Domain to wire: the values at the samples. */
    public static LineScan toDto(String variable, VariableKind kind, int timeIndex, double time, double[] values) {
        return new LineScan(variable, kind, timeIndex, time, TimeSeriesMapper.boxed(values));
    }

    // ------------------------------------------------------------------ the desktop (facade)

    /**
     * The query for a sampled selection (§3.4): its indexes and, for a volume selection with any, its crossings.
     *
     * @param helper the selection's samples ({@code SpatialSelectionVolume.getIndexSamples(0, 1)} or
     *               {@code SpatialSelectionMembrane.getIndexSamples()})
     */
    public static LineScanQuery toQuery(String meshId, int timeIndex, String variable, boolean volumeSelection,
                                        SpatialSelection.SSHelper helper, List<org.vcell.api.dto.data.FunctionDefinition> functions) {
        int[] crossings = volumeSelection ? helper.getMembraneIndexesInOut() : null;
        IndexPoints samples = new IndexPoints(IndexPoints.KIND, TimeSeriesMapper.boxed(helper.getSampledIndexes()),
                crossings == null || crossings.length == 0 ? null : TimeSeriesMapper.boxed(crossings));
        return new LineScanQuery(meshId, timeIndex, variable,
                volumeSelection ? LineScanSelection.VOLUME : LineScanSelection.MEMBRANE, samples,
                functions == null || functions.isEmpty() ? null : functions);
    }

    /**
     * RPC's own check of a selection's type against the variable's ({@code SSHelper.initializeValues_*}), made by the
     * client before it sends, with RPC's message: v2 reads the variable's type from the dataset.
     *
     * @throws IllegalArgumentException RPC's message when they do not fit
     */
    public static void checkSelection(VariableType variableType, VariableType selectionType) {
        String helper = SpatialSelection.SSHelper.class.getName();
        if (variableType.equals(VariableType.VOLUME)) {
            if (!(selectionType.equals(VariableType.VOLUME) || selectionType.equals(VariableType.POSTPROCESSING))) {
                throw new IllegalArgumentException(helper + ".initializeValues_VOLUME Unsupported VariableType="
                        + selectionType.getTypeName());
            }
        } else if (!variableType.equals(selectionType)) {
            String which = variableType.equals(VariableType.VOLUME_REGION) ? "VOLUMEREGION"
                    : variableType.equals(VariableType.MEMBRANE) ? "MEMBRANE"
                    : variableType.equals(VariableType.MEMBRANE_REGION) ? "MEMBRANEREGION" : null;
            if (which != null) {
                throw new IllegalArgumentException(helper + ".initializeValues_" + which + " Unsupported VariableType="
                        + selectionType.getTypeName());
            }
        }
    }
}
