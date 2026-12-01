package org.vcell.restq.v2.data;

import cbit.vcell.simdata.DataIdentifier;
import cbit.vcell.solver.AnnotatedFunction;
import cbit.vcell.solver.VCSimulationDataIdentifier;
import org.vcell.api.dto.data.ResultsFormat;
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
