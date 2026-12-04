package org.vcell.restq.v2.data;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

import cbit.vcell.solver.VCSimulationDataIdentifier;
import cbit.vcell.solver.VCSimulationIdentifier;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.User;

/**
 * A dataset the caller may read and whose job row says it has results: the outcome of {@link SimulationDataStore#resolve}
 * (docs/api-v2-dataset-metadata-design.md §2.7 steps 2-5). Nothing here has touched storage.
 */
public final class ResolvedDataset {

    /**
     * Changes whenever the representation of {@code DatasetInfo} built from the same files changes, so a server upgrade
     * that changes the JSON changes every {@code resultsVersion} too (design §4.2). {@code /2}: the spatial fields of
     * field-values design step 5 ({@code dimension}, {@code origin}, {@code extent}, {@code lengthUnit}, {@code meshes}).
     * {@code /3}: NFSim results are {@code nonspatial}, no longer {@code finite-volume} (decision 2026-12-03).
     */
    static final String REPRESENTATION_VERSION = "dataset-info/3";

    private final KeyValue simulationKey;
    private final int jobIndex;
    private final KeyValue dataSimulationKey;
    private final User owner;
    private final int taskId;
    private final boolean resultsFinal;
    private final DataShare share;

    /** A dataset read by a signed-in caller ({@link DataShare#SIGNED_IN}). */
    ResolvedDataset(KeyValue simulationKey, int jobIndex, KeyValue dataSimulationKey, User owner, int taskId, boolean resultsFinal) {
        this(simulationKey, jobIndex, dataSimulationKey, owner, taskId, resultsFinal, DataShare.SIGNED_IN);
    }

    ResolvedDataset(KeyValue simulationKey, int jobIndex, KeyValue dataSimulationKey, User owner, int taskId, boolean resultsFinal,
                    DataShare share) {
        this.share = share;
        this.simulationKey = simulationKey;
        this.jobIndex = jobIndex;
        this.dataSimulationKey = dataSimulationKey;
        this.owner = owner;
        this.taskId = taskId;
        this.resultsFinal = resultsFinal;
    }

    /** The simulation the request names; access was decided on it. */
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

    /** The identifier storage is read by: the data simulation's key, under the named simulation's owner. */
    public VCSimulationDataIdentifier dataIdentifier() {
        return new VCSimulationDataIdentifier(new VCSimulationIdentifier(dataSimulationKey, owner), jobIndex);
    }

    /**
     * The results' version (design §4.2), also the {@code ETag}: a hash of the data simulation key, the job index, the
     * latest job row's task id and whether it has ended, storage's {@code fingerprint} (length and modification time of
     * {@code .log} and {@code .functions}), and {@link #REPRESENTATION_VERSION}. 16 hex digits.
     */
    String resultsVersion(String storageFingerprint) {
        String input = String.join("\n", REPRESENTATION_VERSION, dataSimulationKey.toString(), Integer.toString(jobIndex),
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
        return "simulation " + simulationKey + " job " + jobIndex + " (data simulation " + dataSimulationKey + ", task " + taskId + ")";
    }
}
