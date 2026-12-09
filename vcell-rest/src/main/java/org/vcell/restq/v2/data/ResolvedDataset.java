package org.vcell.restq.v2.data;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

import cbit.vcell.solver.VCSimulationDataIdentifier;
import cbit.vcell.solver.VCSimulationIdentifier;
import org.vcell.util.document.ExternalDataIdentifier;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.SimResampleInfoProvider;
import org.vcell.util.document.User;

/**
 * A dataset the caller may read, resolved before anything touches storage: either one job of a simulation's results
 * whose job row says it has results ({@link SimulationDataStore#resolve}, docs/api-v2-dataset-metadata-design.md §2.7
 * steps 2-5), or one field data set ({@link SimulationDataStore#resolveFieldData}, dataset-metadata design §2.1 #2,
 * field-values design §2.1 "under {@code {fd}}", build step 10). The readers ({@link FieldReader}, {@link MeshReader})
 * read both alike: storage is addressed by {@link #dataIdentifier()}, and versions and cache keys by
 * {@link #storageKey()}.
 *
 * <p><b>Field data</b> is stored as finite volume results of job 0 under its own key and its owner's directory
 * ({@code SimID_<key>_0_.log}, written by {@code DataSetControllerImpl.fieldDataAdd} or {@code fieldDataCopySim}). It
 * has no job rows: its {@link #taskId()} is 0 and it is always {@link #resultsFinal()}.
 */
public final class ResolvedDataset {

    /**
     * Changes whenever the representation of {@code DatasetInfo} built from the same files changes, so a server upgrade
     * that changes the JSON changes every {@code resultsVersion} too (design §4.2). {@code /2}: the spatial fields of
     * field-values design step 5 ({@code dimension}, {@code origin}, {@code extent}, {@code lengthUnit}, {@code meshes}).
     * {@code /3}: NFSim results are {@code nonspatial}, no longer {@code finite-volume} (decision 2026-12-03).
     * {@code /4}: {@code outputs.tables}, {@code outputs.langevinTrajectory} and {@code outputs.langevinSiteIds}
     * (docs/api-v2-nonspatial-results-design.md §3.4).
     */
    static final String REPRESENTATION_VERSION = "dataset-info/4";

    /** {@link #REPRESENTATION_VERSION} of a field data set's {@code info}: the same record, without functions (DM §2.2). */
    static final String FIELD_DATA_REPRESENTATION_VERSION = "field-data/" + REPRESENTATION_VERSION;

    private final KeyValue simulationKey;
    private final int jobIndex;
    private final KeyValue dataSimulationKey;
    private final User owner;
    private final int taskId;
    private final boolean resultsFinal;
    private final DataShare share;
    /** The field data set, or null for a simulation's results. */
    private final ExternalDataIdentifier fieldData;

    /** A dataset read by a signed-in caller ({@link DataShare#SIGNED_IN}). */
    ResolvedDataset(KeyValue simulationKey, int jobIndex, KeyValue dataSimulationKey, User owner, int taskId, boolean resultsFinal) {
        this(simulationKey, jobIndex, dataSimulationKey, owner, taskId, resultsFinal, DataShare.SIGNED_IN);
    }

    ResolvedDataset(KeyValue simulationKey, int jobIndex, KeyValue dataSimulationKey, User owner, int taskId, boolean resultsFinal,
                    DataShare share) {
        this(simulationKey, jobIndex, dataSimulationKey, owner, taskId, resultsFinal, share, null);
    }

    private ResolvedDataset(KeyValue simulationKey, int jobIndex, KeyValue dataSimulationKey, User owner, int taskId,
                            boolean resultsFinal, DataShare share, ExternalDataIdentifier fieldData) {
        this.share = share;
        this.simulationKey = simulationKey;
        this.jobIndex = jobIndex;
        this.dataSimulationKey = dataSimulationKey;
        this.owner = owner;
        this.taskId = taskId;
        this.resultsFinal = resultsFinal;
        this.fieldData = fieldData;
    }

    /**
     * A field data set the caller may read ({@code vc_externaldata}: its key, owner and name): job 0, no task, final.
     * {@link #simulationKey()} and {@link #dataSimulationKey()} are its key, as {@code info} names it (DM §2.2).
     */
    static ResolvedDataset ofFieldData(ExternalDataIdentifier fieldData, DataShare share) {
        return new ResolvedDataset(fieldData.getKey(), 0, fieldData.getKey(), fieldData.getOwner(), 0, true, share, fieldData);
    }

    /** {@link #ofFieldData(ExternalDataIdentifier, DataShare)} read by a signed-in caller. */
    static ResolvedDataset ofFieldData(ExternalDataIdentifier fieldData) {
        return ofFieldData(fieldData, DataShare.SIGNED_IN);
    }

    /** Whether this is a field data set rather than a simulation's results. */
    public boolean isFieldData() {
        return fieldData != null;
    }

    /** The simulation the request names (access was decided on it), or the field data set's key. */
    public KeyValue simulationKey() {
        return simulationKey;
    }

    public int jobIndex() {
        return jobIndex;
    }

    /** The simulation whose stored results answer: the named one, or its same-owner parent while it was never started. */
    public KeyValue dataSimulationKey() {
        return dataSimulationKey;
    }

    /** The named simulation's owner, whose directory holds the results (a followed parent has the same owner). */
    public User owner() {
        return owner;
    }

    /** The task id of the latest job row of (data simulation, job index). */
    public int taskId() {
        return taskId;
    }

    /** The latest job row has ended: the results change only if the simulation is run again. */
    public boolean resultsFinal() {
        return resultsFinal;
    }

    /**
     * The share of the data area's budgets the request's reads are taken from, and where their size is charged
     * (docs/api-v2-anonymous-limits-design.md §3.3, D20-6): anonymous for a request with no token or an unlinked login.
     */
    public DataShare share() {
        return share;
    }

    /**
     * The identifier storage is read by: the data simulation's key, under the named simulation's owner; or the field
     * data set's {@code ExternalDataIdentifier}, as RPC reads it ({@code DataServerImpl} with an
     * {@code ExternalDataIdentifier}, {@code FieldDataWindowManager}).
     */
    public SimResampleInfoProvider dataIdentifier() {
        if (fieldData != null) {
            return fieldData;
        }
        return new VCSimulationDataIdentifier(new VCSimulationIdentifier(dataSimulationKey, owner), jobIndex);
    }

    /**
     * What versions and cache keys name the stored data by: the data simulation's key, or {@code field-data/<key>} for a
     * field data set, so the two never share a cache entry or a version (unchanged for simulations, so their versions
     * and {@code ETag}s are those of earlier builds).
     */
    public String storageKey() {
        return fieldData != null ? "field-data/" + fieldData.getKey() : dataSimulationKey.toString();
    }

    /** What a {@code no-results} answer names: "Simulation 123 … job 0" or "Field data 456". */
    String describe() {
        return fieldData != null ? "Field data " + fieldData.getKey() : "Simulation " + simulationKey + " job " + jobIndex;
    }

    /**
     * The results' version (design §4.2), also the {@code ETag}: a hash of the data simulation key, the job index, the
     * latest job row's task id and whether it has ended, storage's {@code fingerprint} (length and modification time of
     * {@code .log} and {@code .functions}), and {@link #REPRESENTATION_VERSION}. 16 hex digits.
     */
    String resultsVersion(String storageFingerprint) {
        String input = String.join("\n", fieldData != null ? FIELD_DATA_REPRESENTATION_VERSION : REPRESENTATION_VERSION,
                storageKey(), Integer.toString(jobIndex),
                Integer.toString(taskId), Boolean.toString(resultsFinal), storageFingerprint);
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(input.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest, 0, 8);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is always available", e);
        }
    }

    @Override
    public String toString() {
        if (fieldData != null) {
            return "field data " + fieldData.getKey() + " (" + fieldData.getOwner().getName() + ")";
        }
        return "simulation " + simulationKey + " job " + jobIndex + " (data simulation " + dataSimulationKey + ", task " + taskId + ")";
    }
}
