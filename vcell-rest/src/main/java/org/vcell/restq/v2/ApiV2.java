package org.vcell.restq.v2;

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

    /** Swagger tag of running simulations: run control, and later status and jobs (style guide §5.1: "Simulations"). */
    public static final String TAG_SIMULATIONS = "Simulations";

    /** Swagger tag of simulation results under {@code /api/v2/data} (style guide §5.1: "Simulation data"). */
    public static final String TAG_SIMULATION_DATA = "Simulation data";

    /** Swagger tag of the signed-in user's own resources (style guide §5.1: "Users & accounts"). */
    public static final String TAG_USERS = "Users & accounts";

    /** Swagger tag of what is sent to the VCell team: the desktop's error reports (contract-defaults sheet CD-118). */
    public static final String TAG_SUPPORT = "Support";

    /** Swagger tag of what the server itself is and serves (its capabilities, D-16). */
    public static final String TAG_SERVER = "Server";

    /** Swagger tag of operations for VCell administrators only (style guide §5.1 and §5.4: "Admin", last). */
    public static final String TAG_ADMIN = "Admin";

    private ApiV2() {
    }

    /** True for a request path under {@code /api/v2}. */
    public static boolean isV2Path(String path) {
        return path != null && (path.equals(PATH) || path.startsWith(PATH + "/"));
    }
}
