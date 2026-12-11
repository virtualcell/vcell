package org.vcell.api.mapping.data;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.vcell.api.dto.data.DatasetInfo;
import org.vcell.api.dto.data.DatasetOutputs;
import org.vcell.api.dto.data.DatasetVariable;
import org.vcell.api.dto.data.MeshSummary;
import org.vcell.api.dto.data.NonSpatialTableId;
import org.vcell.api.dto.data.ResultsFormat;

import cbit.vcell.parser.ExpressionException;
import cbit.vcell.simdata.DataIdentifier;
import cbit.vcell.solver.AnnotatedFunction;
import cbit.vcell.solvers.CartesianMesh;

/**
 * Maps a dataset's metadata between the wire ({@link DatasetInfo}) and the answers of {@code DataSetControllerImpl}
 * it replaces (docs/api-v2-dataset-metadata-design.md §2.2, §2.3): {@code getDataIdentifiers} (D1),
 * {@code getDataSetTimes} (D2, and D24 for every format), {@code getFunctions} (D3) and
 * {@code getParticleDataExists} (D14), with the existence of NFSim molecular configurations (D25).
 *
 * <p>The server maps domain to wire; the desktop maps the wire back to the four answers (style §2.1 rule 3). The
 * functions are those stored with the results (DM-4): the desktop appends the functions of its own
 * {@code OutputContext} to what it maps back, as {@code SimulationData} does (design §2.6).
 */
public final class DatasetInfoMapper {

    /**
     * The results formats indexed by a mesh, whose {@code DatasetInfo} carries the spatial fields ({@link #withMesh}):
     * finite volume (field data included), Chombo and moving boundary. COMSOL (dead) and non-spatial results have none.
     */
    public static final java.util.Set<ResultsFormat> MESH_FORMATS = java.util.Collections.unmodifiableSet(
            java.util.EnumSet.of(ResultsFormat.FINITE_VOLUME, ResultsFormat.CHOMBO, ResultsFormat.MOVING_BOUNDARY));

    private DatasetInfoMapper() {
    }

    // ------------------------------------------------------------------ domain to wire

    /**
     * The storage format of a simulation's results, from what {@code VCData} reports of them. COMSOL, Chombo and
     * moving boundary results are recognised first (as {@code DataServerImpl} picks the VTU source); otherwise
     * non-spatial results (ODE, IDA, NFSim, Langevin batch), otherwise VCell's finite volume format.
     */
    public static ResultsFormat formatOf(boolean nonSpatial, boolean chombo, boolean movingBoundary, boolean comsol) {
        if (comsol) {
            return ResultsFormat.COMSOL;
        }
        if (chombo) {
            return ResultsFormat.CHOMBO;
        }
        if (movingBoundary) {
            return ResultsFormat.MOVING_BOUNDARY;
        }
        return nonSpatial ? ResultsFormat.NONSPATIAL : ResultsFormat.FINITE_VOLUME;
    }

    /**
     * Domain to wire: the metadata of one job of a simulation's results.
     *
     * @param simulationId                 the simulation the request names
     * @param jobIndex                     the job index
     * @param dataSimulationId             the simulation whose stored results answer (run-control design §2.9):
     *                                     the named simulation, or its same-owner parent while the named one has
     *                                     never been started
     * @param resultsVersion               the results' version (design §4.2), also the ETag
     * @param resultsFinal                 true once the job has ended
     * @param format                       the storage format ({@link #formatOf})
     * @param times                        D2's answer (D24's for COMSOL); null is no saved time
     * @param identifiers                  D1's answer, in its order
     * @param functions                    D3's answer: the stored functions, at least every function of D1
     * @param particles                    D14's answer
     * @param nfsimMolecularConfigurations true when D25 would answer a configuration
     * @throws IllegalArgumentException if a time is not finite, or a function of D1 is missing from D3
     */
    public static DatasetInfo toDto(String simulationId, int jobIndex, String dataSimulationId, String resultsVersion,
                                    boolean resultsFinal, ResultsFormat format, double[] times,
                                    DataIdentifier[] identifiers, AnnotatedFunction[] functions, boolean particles,
                                    boolean nfsimMolecularConfigurations) {
        return toDto(simulationId, jobIndex, dataSimulationId, resultsVersion, resultsFinal, format, times, identifiers,
                functions, particles, nfsimMolecularConfigurations, List.of(), false, false);
    }

    /**
     * {@link #toDto(String, int, String, String, boolean, ResultsFormat, double[], DataIdentifier[], AnnotatedFunction[],
     * boolean, boolean)} with the non-spatial outputs (docs/api-v2-nonspatial-results-design.md §3.4): {@code tables}
     * lists {@link NonSpatialTableId#VALUES} whenever the results are {@code nonspatial}, then the batch tables of
     * {@code batchTables} in {@link NonSpatialTableMapper#BATCH_TABLES} order.
     *
     * @param batchTables        the Langevin batch tables whose files exist (only for non-spatial results)
     * @param langevinTrajectory true when D8 would answer a trajectory
     * @param langevinSiteIds    true when the trajectory's site names were saved
     */
    public static DatasetInfo toDto(String simulationId, int jobIndex, String dataSimulationId, String resultsVersion,
                                    boolean resultsFinal, ResultsFormat format, double[] times,
                                    DataIdentifier[] identifiers, AnnotatedFunction[] functions, boolean particles,
                                    boolean nfsimMolecularConfigurations, java.util.Collection<NonSpatialTableId> batchTables,
                                    boolean langevinTrajectory, boolean langevinSiteIds) {
        return toDto(simulationId, jobIndex, dataSimulationId, resultsVersion, resultsFinal, format, times, identifiers,
                functions, particles, nfsimMolecularConfigurations, batchTables, langevinTrajectory, langevinSiteIds, false);
    }

    /**
     * {@link #toDto(String, int, String, String, boolean, ResultsFormat, double[], DataIdentifier[], AnnotatedFunction[],
     * boolean, boolean, java.util.Collection, boolean, boolean)} (which says there are none) with whether the results have VTU meshes
     * (docs/api-v2-3d-viewer-data-design.md §7): a Chombo run that saved its results only in VCell's format has none.
     *
     * @param vtu true when the VTU endpoints serve the results
     * @throws IllegalArgumentException also if {@code vtu} is true for a format without VTU meshes here
     *                                  ({@link VtuMapper#VTU_FORMATS})
     */
    public static DatasetInfo toDto(String simulationId, int jobIndex, String dataSimulationId, String resultsVersion,
                                    boolean resultsFinal, ResultsFormat format, double[] times,
                                    DataIdentifier[] identifiers, AnnotatedFunction[] functions, boolean particles,
                                    boolean nfsimMolecularConfigurations, java.util.Collection<NonSpatialTableId> batchTables,
                                    boolean langevinTrajectory, boolean langevinSiteIds, boolean vtu) {
        return toDto(simulationId, jobIndex, dataSimulationId, resultsVersion, resultsFinal, format, times, identifiers,
                functions, particles, nfsimMolecularConfigurations, batchTables, langevinTrajectory, langevinSiteIds, vtu,
                false);
    }

    /**
     * {@link #toDto(String, int, String, String, boolean, ResultsFormat, double[], DataIdentifier[], AnnotatedFunction[],
     * boolean, boolean, java.util.Collection, boolean, boolean, boolean)} (which says there are none) with whether the
     * run saved post-processing results (docs/api-v2-exports-postprocessing-design.md §5.1): the file RPC D18 reads.
     *
     * @param postProcessing true when the post-processing endpoints serve the results
     */
    public static DatasetInfo toDto(String simulationId, int jobIndex, String dataSimulationId, String resultsVersion,
                                    boolean resultsFinal, ResultsFormat format, double[] times,
                                    DataIdentifier[] identifiers, AnnotatedFunction[] functions, boolean particles,
                                    boolean nfsimMolecularConfigurations, java.util.Collection<NonSpatialTableId> batchTables,
                                    boolean langevinTrajectory, boolean langevinSiteIds, boolean vtu,
                                    boolean postProcessing) {
        if (vtu && !VtuMapper.VTU_FORMATS.contains(format)) {
            throw new IllegalArgumentException("no VTU meshes of " + format + " results");
        }
        if (format == null || format == ResultsFormat.UNKNOWN) {
            throw new IllegalArgumentException("the server always names the results' format");
        }
        List<NonSpatialTableId> tables = new ArrayList<>();
        if (format == ResultsFormat.NONSPATIAL) {
            tables.add(NonSpatialTableId.VALUES);
            for (NonSpatialTableId t : NonSpatialTableMapper.BATCH_TABLES) {
                if (batchTables.contains(t)) {
                    tables.add(t);
                }
            }
        }
        return new DatasetInfo(simulationId, jobIndex, dataSimulationId, resultsVersion, resultsFinal, format,
                timesToDto(times), variablesToDto(identifiers, functions),
                new DatasetOutputs(particles, nfsimMolecularConfigurations, List.copyOf(tables), langevinTrajectory,
                        langevinSiteIds, vtu, postProcessing), null, null, null, null, null);
    }

    /**
     * Domain to wire: {@code info} with the spatial fields of a dataset whose values are indexed by {@code mesh}
     * (docs/api-v2-field-values-mesh-design.md §2.2): the domain's dimension, origin and extent in µm, and the one
     * mesh, {@link MeshMapper#MESH_ID}, covering every saved time. With no saved time, {@code meshes} is empty.
     *
     * @throws IllegalArgumentException if {@code info} already has spatial fields
     */
    public static DatasetInfo withMesh(DatasetInfo info, CartesianMesh mesh) {
        if (info.dimension() != null || info.meshes() != null) {
            throw new IllegalArgumentException("the dataset's spatial fields are already set");
        }
        int timeCount = info.times().size();
        List<MeshSummary> meshes = timeCount == 0 ? List.of()
                : List.of(new MeshSummary(MeshMapper.MESH_ID, MeshMapper.kindOf(mesh), 0, timeCount - 1));
        return new DatasetInfo(info.simulationId(), info.jobIndex(), info.dataSimulationId(), info.resultsVersion(),
                info.resultsFinal(), info.format(), info.times(), info.variables(), info.outputs(),
                mesh.getGeometryDimension(), MeshMapper.toList(mesh.getOrigin()), MeshMapper.toList(mesh.getExtent()),
                MeshMapper.LENGTH_UNIT, meshes);
    }

    /** Domain to wire: saved times. Null (no saved time) is an empty list. */
    static List<Double> timesToDto(double[] times) {
        List<Double> list = new ArrayList<>(times == null ? 0 : times.length);
        if (times != null) {
            for (double t : times) {
                if (!Double.isFinite(t)) {
                    throw new IllegalArgumentException("a saved time is not finite: " + t);
                }
                list.add(t);
            }
        }
        return List.copyOf(list);
    }

    /**
     * Domain to wire: D1's entries in order, each function with its D3 function. An {@code X_INSIDE}/{@code X_OUTSIDE}
     * entry of a listed {@code X} is left out: it is not a variable of the results but a name for {@code X}'s values
     * beside a membrane, which binding a function added to the dataset's shared identifier list (until field-values
     * step 7's review), so every later caller's D1 listed it, and reading it as a variable failed.
     */
    static List<DatasetVariable> variablesToDto(DataIdentifier[] identifiers, AnnotatedFunction[] functions) {
        Map<String, AnnotatedFunction> byName = new HashMap<>();
        if (functions != null) {
            for (AnnotatedFunction f : functions) {
                byName.put(f.getName(), f);
            }
        }
        java.util.Set<String> names = new java.util.HashSet<>();
        if (identifiers != null) {
            for (DataIdentifier di : identifiers) {
                names.add(di.getName());
            }
        }
        List<DatasetVariable> list = new ArrayList<>();
        if (identifiers != null) {
            for (DataIdentifier di : identifiers) {
                if (isBesideMembraneName(di.getName(), names)) {
                    continue;
                }
                list.add(DatasetVariableMapper.toDto(di, di.isFunction() ? byName.get(di.getName()) : null));
            }
        }
        return List.copyOf(list);
    }

    /** {@code X_INSIDE} or {@code X_OUTSIDE} where {@code X} is one of {@code names}. */
    static boolean isBesideMembraneName(String name, java.util.Set<String> names) {
        for (String suffix : new String[]{cbit.vcell.math.InsideVariable.INSIDE_VARIABLE_SUFFIX,
                cbit.vcell.math.OutsideVariable.OUTSIDE_VARIABLE_SUFFIX}) {
            if (name.endsWith(suffix) && names.contains(name.substring(0, name.length() - suffix.length()))) {
                return true;
            }
        }
        return false;
    }

    // ------------------------------------------------------------------ wire to domain

    /** Wire to domain: D1's answer, without the desktop's own functions. */
    public static DataIdentifier[] toDataIdentifiers(DatasetInfo info) {
        return info.variables().stream().map(DatasetVariableMapper::toDataIdentifier).toArray(DataIdentifier[]::new);
    }

    /**
     * Wire to domain: D3's answer, the stored functions in the server's order, without the desktop's own functions.
     *
     * @throws ExpressionException if a function's expression does not parse
     */
    public static AnnotatedFunction[] toFunctions(DatasetInfo info) throws ExpressionException {
        List<AnnotatedFunction> list = new ArrayList<>();
        for (DatasetVariable v : info.variables()) {
            if (v.function()) {
                list.add(DatasetVariableMapper.toFunction(v));
            }
        }
        return list.toArray(new AnnotatedFunction[0]);
    }

    /** Wire to domain: D2's (and D24's) answer. */
    public static double[] toTimes(DatasetInfo info) {
        return info.times().stream().mapToDouble(Double::doubleValue).toArray();
    }

    /** Wire to domain: D14's answer. */
    public static boolean particleDataExists(DatasetInfo info) {
        return info.outputs().particles();
    }
}
