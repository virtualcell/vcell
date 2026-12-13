package org.vcell.restq.v2;

import java.util.List;

/**
 * Constants shared by the {@code /api/v2} endpoints (docs/api-style-guide.md). Everything under
 * {@code org.vcell.restq.v2} serves {@code /api/v2} only; v1 code never depends on it, except the one
 * hook that hands v2 errors to {@link org.vcell.restq.v2.problems.ProblemResponses}.
 */
public final class ApiV2 {

    /** Path prefix of every v2 endpoint. */
    public static final String PATH = "/api/v2";

    /** Swagger tag of BioModel documents: their sharing, curation and links (style guide §5.1: "BioModels", first). */
    public static final String TAG_BIOMODELS = "BioModels";

    /** Swagger tag of MathModel documents: their sharing, curation and links (style guide §5.1: "MathModels"). */
    public static final String TAG_MATHMODELS = "MathModels";

    /** Swagger tag of geometries: what uses them (style guide §5.1: "Geometries"). */
    public static final String TAG_GEOMETRIES = "Geometries";

    /** Swagger tag of images: who may read them (style guide §5.1: "Images"). */
    public static final String TAG_IMAGES = "Images";

    /** Swagger tag of field data: what uses it (style guide §5.1: "Field data"). */
    public static final String TAG_FIELD_DATA = "Field data";

    /**
     * Swagger tag of the species and reaction dictionary: reference compounds, enzymes and proteins, and the reactions
     * saved in readable BioModels (docs/api-v2-database-families-design.md §2.9; after Field data, P4-20).
     */
    public static final String TAG_DICTIONARY = "Dictionary";

    /** The description of {@link #TAG_DICTIONARY}, the same on every resource class that carries it. */
    public static final String TAG_DICTIONARY_DESCRIPTION = "Dictionary: reference compounds, enzymes and proteins, "
            + "and the reactions saved in BioModels you can read. Every operation here is transitional (RPC-shaped, "
            + Transitional.EXTENSION + "): a temporary port of the desktop's RPC calls, not the final shape of this "
            + "API. Do not model new endpoints on them or extend them (style guide §0).";

    /** Swagger tag of running simulations: run control, and later status and jobs (style guide §5.1: "Simulations"). */
    public static final String TAG_SIMULATIONS = "Simulations";

    /** Swagger tag of simulation results under {@code /api/v2/data} (style guide §5.1: "Simulation data"). */
    public static final String TAG_SIMULATION_DATA = "Simulation data";

    /**
     * The description of {@link #TAG_SIMULATION_DATA}, the same on every resource class that carries it. Some of the
     * tag's operations are transitional ({@link Transitional}).
     */
    public static final String TAG_SIMULATION_DATA_DESCRIPTION = "Simulation data: the results of simulation runs. "
            + "Operations marked " + Transitional.EXTENSION + " (their description starts \"Transitional "
            + "(RPC-shaped)\") are temporary ports of the desktop's RPC calls, not the final shape of this API. Do not "
            + "model new endpoints on them or extend them (style guide §0).";

    /** Swagger tag of exports of simulation results to files (style guide §5.1: "Exports", after Simulation data). */
    public static final String TAG_EXPORTS = "Exports";

    /** Swagger tag of the signed-in user's own resources (style guide §5.1: "Users & accounts"). */
    public static final String TAG_USERS = "Users & accounts";

    /** Swagger tag of what is sent to the VCell team: the desktop's error reports (contract-defaults sheet CD-118). */
    public static final String TAG_SUPPORT = "Support";

    /** Swagger tag of what the server itself is and serves (its capabilities, D-16). */
    public static final String TAG_SERVER = "Server";

    /** Swagger tag of operations for VCell administrators only (style guide §5.1 and §5.4: "Admin", last). */
    public static final String TAG_ADMIN = "Admin";

    /**
     * The order the v2 tags are declared in at the top of the spec, which Swagger UI keeps (style guide §5.1; CD-108,
     * lead architect 2026-12-10): core documents first, simulation results after simulations, admin last;
     * Support (CD-118) added before Server.
     * {@code TagOrderFilter} applies it; tags not listed (v1's) follow in the order the scan found them.
     */
    public static final List<String> TAG_ORDER = List.of(TAG_BIOMODELS, TAG_MATHMODELS, TAG_GEOMETRIES, TAG_IMAGES,
            TAG_SIMULATIONS, TAG_SIMULATION_DATA, TAG_EXPORTS, TAG_FIELD_DATA, TAG_DICTIONARY, TAG_USERS, TAG_SUPPORT, TAG_SERVER, TAG_ADMIN);

    private ApiV2() {
    }

    /** True for a request path under {@code /api/v2}. */
    public static boolean isV2Path(String path) {
        return path != null && (path.equals(PATH) || path.startsWith(PATH + "/"));
    }
}
