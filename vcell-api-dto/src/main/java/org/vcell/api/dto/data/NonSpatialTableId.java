package org.vcell.api.dto.data;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

/**
 * Which table of a job's non-spatial results (docs/api-v2-nonspatial-results-design.md §2, §3.1): {@link #VALUES}, the
 * results table every non-spatial result has (RPC {@code getODEData}), and the tables of a Langevin batch run (RPC
 * {@code getLangevinBatchResultSet}): statistics over the runs and cluster tables. {@link #UNKNOWN} is what a client
 * reads for a value added after it was built (docs/api-style-guide.md §2.2 rule 1); the server never sends it.
 */
@Schema(description = "A table of a job's non-spatial results: 'values' (the results table), or a table of a Langevin "
        + "batch run: 'mean', 'min', 'max', 'std-dev' (statistics over the runs, per time), 'cluster-counts', "
        + "'cluster-mean', 'cluster-overall' (cluster statistics). A client must accept values it does not know.",
        enumeration = {"values", "mean", "min", "max", "std-dev", "cluster-counts", "cluster-mean", "cluster-overall"})
public enum NonSpatialTableId {

    VALUES("values"),
    MEAN("mean"),
    MIN("min"),
    MAX("max"),
    STD_DEV("std-dev"),
    CLUSTER_COUNTS("cluster-counts"),
    CLUSTER_MEAN("cluster-mean"),
    CLUSTER_OVERALL("cluster-overall"),
    /** Client side only: a value this client does not know. Never sent by the server. */
    UNKNOWN("unknown");

    private final String value;

    NonSpatialTableId(String value) {
        this.value = value;
    }

    /** The wire value, also the table's path segment ({@code …/tables/{table}}). */
    @JsonValue
    public String value() {
        return value;
    }

    /** The table with this wire value, or {@link #UNKNOWN}. */
    @JsonCreator
    public static NonSpatialTableId fromValue(String value) {
        for (NonSpatialTableId t : values()) {
            if (t != UNKNOWN && t.value.equals(value)) {
                return t;
            }
        }
        return UNKNOWN;
    }
}
