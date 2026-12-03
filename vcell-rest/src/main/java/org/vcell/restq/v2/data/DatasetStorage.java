package org.vcell.restq.v2.data;

import cbit.vcell.simdata.DataIdentifier;
import cbit.vcell.solver.AnnotatedFunction;
import cbit.vcell.solver.VCSimulationDataIdentifier;
import cbit.vcell.solvers.CartesianMesh;
import org.vcell.api.dto.data.ResultsFormat;
import org.vcell.api.dto.data.VariableKind;
import org.vcell.util.DataAccessException;

/**
 * Simulation storage as the data area reads it (docs/api-v2-dataset-metadata-design.md §2.7 step 6). Every method may
 * block for as long as storage does, so it is called only on a {@link DataStorageWorkers} thread. The production
 * implementation is {@link SimulationStorage}; tests substitute stand-ins (a stalled storage, one that fails if
 * touched).
 */
public interface DatasetStorage {

    /**
     * Whether the dataset's {@code .log} is on primary storage (new-style name, or job 0's old-style one). Touches primary
     * storage only, so a read can take a secondary permit ({@link DataStorageWorkers#onSecondary}) before it touches
     * secondary storage.
     */
    boolean onPrimary(VCSimulationDataIdentifier id);

    /**
     * The storage part of the results' version (design §4.2): the length and modification time of the job's {@code .log}
     * and {@code .functions}, found as {@code SimulationData} finds them (primary, then secondary; new-style names, then
     * job 0's old-style ones), and for non-spatial results also of the data file the {@code .log} names, which grows
     * while the run is live when {@code .log} and {@code .functions} were written once at its start.
     *
     * @return null when storage has no results files for the dataset
     */
    String fingerprint(VCSimulationDataIdentifier id) throws DataAccessException;

    /** The metadata of the dataset's stored results, as D1, D2 (D24), D3, D14 and D25's existence answer it. */
    StoredMetadata read(VCSimulationDataIdentifier id) throws DataAccessException;

    // ------------------------------------------------------------------ fields (docs/api-v2-field-values-mesh-design.md, step 4)

    /**
     * The dataset's mesh, as the data service holds it: the object its {@code Cachetable} keeps, shared by every request
     * for the dataset. <b>Never change it</b>, and read it only through {@code CartesianMeshFactory} and the mappers,
     * which never inflate a mesh that has its fields (design row 3 (a)): {@code getMembraneElements} and
     * {@code getContourElements} inflate whenever their field is null and so replace the fields other threads read.
     */
    default CartesianMesh mesh(VCSimulationDataIdentifier id) throws DataAccessException {
        throw new UnsupportedOperationException(getClass().getSimpleName() + " has no meshes");
    }

    /**
     * The storage part of the mesh's version (field-values design §5.2, {@code meshVersion}), from {@code stat}s only:
     * the length and modification time of the dataset's mesh files, {@code .mesh} (and {@code .mesh.hdf5}),
     * {@code .meshmetrics} and {@code .subdomains}, or a moving boundary run's {@code .h5}.
     *
     * @return null when storage has no results files for the dataset
     */
    default String meshFingerprint(VCSimulationDataIdentifier id) throws DataAccessException {
        throw new UnsupportedOperationException(getClass().getSimpleName() + " has no meshes");
    }

    /**
     * The storage part of one saved time's version (design §5.2), from {@code stat}s only: the length and modification
     * time of the file the {@code .log} names for {@code time} and of the zip holding it, and of {@code .functions}
     * when {@code function}. A run that saves a later time does not change it, unless that time goes into the same zip.
     *
     * @throws DataAccessException the results have no data at exactly this time
     */
    default String timeFingerprint(VCSimulationDataIdentifier id, double time, boolean function) throws DataAccessException {
        throw new UnsupportedOperationException(getClass().getSimpleName() + " has no fields");
    }

    /**
     * The values of {@code variable} at {@code time}, read from storage into an array of the caller's own, never one a
     * cache shares: a stored variable's block exactly as stored (a Chombo block keeps its sentinel, design row 3 (b)),
     * a stored function evaluated from its arguments' blocks; with the kind the block has, which for a function is the
     * kind its evaluation produced, not always the declared one ({@link StoredField#kind}).
     *
     * @param function whether {@code variable} is one of the functions stored with the results
     */
    default StoredField readField(VCSimulationDataIdentifier id, String variable, double time, boolean function)
            throws DataAccessException {
        throw new UnsupportedOperationException(getClass().getSimpleName() + " has no fields");
    }

    /**
     * The values of the client's own function {@code variable} at {@code time} (field-values design §2.1 #8, build
     * step 7): as {@link #readField} reads a stored function, but evaluated beside the request's functions
     * ({@code clientFunctions}, the desktop's {@code OutputContext}), as RPC {@code getSimDataBlock} evaluates them.
     *
     * @param clientFunctions the request's functions, each after those it uses; empty for none
     * @throws ClientFunctionException storage could not evaluate the function (a symbol it cannot bind, such as a
     *                                 region size the results do not store)
     */
    default StoredField readField(VCSimulationDataIdentifier id, String variable, double time,
                                  AnnotatedFunction[] clientFunctions) throws DataAccessException {
        if (clientFunctions == null || clientFunctions.length == 0) {
            return readField(id, variable, time, true);
        }
        throw new UnsupportedOperationException(getClass().getSimpleName() + " evaluates no client functions");
    }

    /**
     * {@link #readField}'s answer: the values and the kind of the block storage produced (a class, not a record: no
     * records in v2 code outside the DTOs).
     */
    final class StoredField {
        private final double[] values;
        private final VariableKind kind;

        public StoredField(double[] values, VariableKind kind) {
            this.values = values;
            this.kind = kind;
        }

        /** The values, an array of the caller's own. */
        public double[] values() {
            return values;
        }

        /**
         * The kind of the values, as the block storage produced is labelled ({@code SimDataBlock.getVariableType}): for
         * a function, the kind its evaluation produced, which is not the declared one when the mesh has no elements of
         * the declared kind. {@code DataSetControllerImpl.evaluateFunction} then evaluates it over its arguments' kind,
         * or over every volume element when it has none (Chombo's {@code KFlux_nm_cyt = 1.0}, declared volume-region:
         * Chombo meshes have no region table), as RPC answers it.
         */
        public VariableKind kind() {
            return kind;
        }
    }

    /**
     * A client's function (field-values design §2.1 #8) that storage could not evaluate: an expression error, not a
     * storage failure, so the request is answered {@code 400 validation-failed} ({@code expression-rejected}), not
     * {@code 500}.
     */
    final class ClientFunctionException extends DataAccessException {
        public ClientFunctionException(String message, Throwable cause) {
            super(message, cause);
        }
    }

    // ------------------------------------------------------------------ particles (field-values design §2.1 #9, step 8)

    /**
     * The particle (Smoldyn output) file of one saved time, from {@code stat}s only: the storage part of its version
     * (its name, length and modification time) and its length.
     *
     * @throws DataAccessException the results have no particle file for exactly this time
     */
    default ParticleFile particleFile(VCSimulationDataIdentifier id, double time) throws DataAccessException {
        throw new UnsupportedOperationException(getClass().getSimpleName() + " has no particles");
    }

    /**
     * Reads the particles of {@code time} into {@code sink}, one at a time in the file's order, as RPC
     * {@code getParticleDataBlock} reads them ({@code ParticleDataBlock.readParticles}), without holding the file. What
     * the sink throws propagates.
     *
     * @throws DataAccessException the results have no particle file for this time, or it is not a particle file
     */
    default void readParticles(VCSimulationDataIdentifier id, double time, cbit.vcell.simdata.ParticleDataBlock.ParticleSink sink)
            throws DataAccessException {
        throw new UnsupportedOperationException(getClass().getSimpleName() + " has no particles");
    }

    /** {@link #particleFile}'s answer (a class, not a record: no records in v2 code outside the DTOs). */
    final class ParticleFile {
        private final String fingerprint;
        private final long length;

        public ParticleFile(String fingerprint, long length) {
            this.fingerprint = fingerprint;
            this.length = length;
        }

        /** The file's name, length and modification time. */
        public String fingerprint() {
            return fingerprint;
        }

        /** The file's length in bytes. */
        public long length() {
            return length;
        }
    }

    /** What {@link #read} found, in domain types; mapped to the wire by {@code DatasetInfoMapper}. */
    final class StoredMetadata {
        final ResultsFormat format;
        final double[] times;
        final DataIdentifier[] identifiers;
        final AnnotatedFunction[] functions;
        final boolean particles;
        final boolean nfsimMolecularConfigurations;

        public StoredMetadata(ResultsFormat format, double[] times, DataIdentifier[] identifiers, AnnotatedFunction[] functions,
                              boolean particles, boolean nfsimMolecularConfigurations) {
            this.format = format;
            this.times = times;
            this.identifiers = identifiers;
            this.functions = functions;
            this.particles = particles;
            this.nfsimMolecularConfigurations = nfsimMolecularConfigurations;
        }
    }
}
