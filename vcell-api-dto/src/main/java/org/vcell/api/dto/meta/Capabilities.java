package org.vcell.api.dto.meta;

import java.util.List;

import org.eclipse.microprofile.openapi.annotations.media.Schema;

/**
 * What this server serves, read once per session by clients that choose between {@code /api/v2} and an
 * older path (the desktop's RPC fallback; migration plan D-16). A client that finds an area or feature group
 * it needs missing, or gets no answer at all (an older server), uses the older path for the whole session.
 *
 * <p>Identifiers are lowercase words separated by {@code -}; a feature group is namespaced by the resource
 * family it belongs to ({@code users.preferences}). Both lists only grow (docs/api-style-guide.md §6.1): a
 * client ignores identifiers it does not know, and an identifier keeps its meaning once published.
 */
@Schema(description = "What this server serves: its VCell version, the API areas it serves, and the "
        + "feature groups it offers. Clients read it once per session to decide whether to use /api/v2 or "
        + "an older path. Both lists only grow; ignore identifiers you do not know.")
public record Capabilities(
        @Schema(required = true, nullable = true,
                description = "VCell software version of this server, as configured on it (the string "
                        + "/api/v0/swversion returns). Null if the server has no version configured.",
                example = "Rel_Version_8.3.5_build_02")
        String serverVersion,
        @Schema(required = true,
                description = "API areas this server serves (migration plan D-22), sorted: core (/api/v2/...) "
                        + "and data (/api/v2/data/...). Paths of an area not listed are not served "
                        + "here.",
                example = "[\"core\", \"data\"]")
        List<String> areas,
        @Schema(required = true,
                description = "Feature groups this server offers, sorted. Each names a set of /api/v2 "
                        + "endpoints that a client switches to together, such as users.preferences "
                        + "(GET and PUT /api/v2/users/me/preferences).",
                example = "[\"simulations.runs\", \"users.preferences\"]")
        List<String> featureGroups) {

    /** Area of every {@code /api/v2} path outside the other areas: documents, simulations, users, ... (D-22). */
    public static final String AREA_CORE = "core";
    /** Area of the simulation-results and field-data reads under {@code /api/v2/data} (D-22). */
    public static final String AREA_DATA = "data";

    /**
     * {@code POST /api/v2/support/error-reports}: an error report for VCell support, signed in or not (contract-defaults
     * sheet CD-118; it replaces {@code POST /api/v0/contactus}).
     */
    public static final String FEATURE_SUPPORT_ERROR_REPORTS = "support.error-reports";

    /** {@code GET} and {@code PUT /api/v2/users/me/preferences} (the Phase 2 pilot). */
    public static final String FEATURE_USERS_PREFERENCES = "users.preferences";

    /**
     * {@code GET /api/v2/users/me}: the signed-in user's VCell account and roles (docs/api-v2-identity-events-design.md
     * §2, build step 1).
     */
    public static final String FEATURE_USERS_ME = "users.me";

    /**
     * API v2 Phase 5, as one group (docs/api-v2-run-control-design.md §4.1, added with step 7): simulation run control
     * and run requests, run status (one simulation and a document's simulations), job lists, the event log
     * ({@code /api/v2/users/me/events}) and the announcement. A client uses all of them, or none, for a session.
     */
    public static final String FEATURE_SIMULATIONS_RUNS = "simulations.runs";

    /**
     * {@code GET} and {@code PUT /api/v2/biomodels/{bioModelId}/access} and the same for MathModels, geometries and
     * images (docs/api-v2-database-families-design.md §2.1 #1-#8, build step 3).
     */
    public static final String FEATURE_DOCUMENTS_ACCESS = "documents.access";

    /**
     * {@code GET} and {@code PUT /api/v2/biomodels/{bioModelId}/curation-status} and the same for MathModels
     * (docs/api-v2-database-families-design.md §2.1 #9-#12, build step 4a).
     */
    public static final String FEATURE_DOCUMENTS_CURATION = "documents.curation";

    /**
     * {@code GET /api/v2/geometries/{geometryId}/referencing-documents} and
     * {@code GET /api/v2/field-data/{fieldDataId}/referencing-documents} (docs/api-v2-database-families-design.md §2.1
     * #13, #14, build step 5).
     */
    public static final String FEATURE_DOCUMENTS_REFERENCES = "documents.references";

    /**
     * {@code GET /api/v2/biomodels/{bioModelId}/geometries} and {@code GET /api/v2/mathmodels/{mathModelId}/geometries}
     * (docs/api-v2-database-families-design.md §2.1 #15, #16, build step 5).
     */
    public static final String FEATURE_DOCUMENTS_GEOMETRIES = "documents.geometries";

    /**
     * {@code GET} and {@code PUT /api/v2/biomodels/{bioModelId}/version-name} and the same for MathModels: the name that
     * makes a saved version an Official version (docs/api-v2-database-families-design.md §2.10, #22-#25).
     */
    public static final String FEATURE_DOCUMENTS_VERSION_NAMES = "documents.version-names";

    /**
     * The dictionary's species searches: {@code GET /api/v2/dictionary/compounds}, {@code …/enzymes},
     * {@code …/proteins} and {@code …/species-name-matches} (thin v2 of {@code getDatabaseSpecies};
     * docs/api-v2-database-families-design.md §2.9).
     */
    public static final String FEATURE_DICTIONARY_SPECIES = "dictionary.species";

    /**
     * The dictionary's reactions: {@code GET /api/v2/dictionary/reactions}, {@code …/reaction-sources} and
     * {@code …/reactions/{reactionId}/model} (thin v2 of {@code getUserReactionDescriptions},
     * {@code getReactionStepInfos} and {@code getReactionStepAsModel}; database-families design §2.9).
     */
    public static final String FEATURE_DICTIONARY_REACTIONS = "dictionary.reactions";

    /**
     * {@code GET /api/v2/data/simulations/{simulationId}/jobs/{jobIndex}/info}: a dataset's metadata (area
     * {@code data}; docs/api-v2-dataset-metadata-design.md §5.1, §8 step 6).
     */
    public static final String FEATURE_DATA_DATASET_INFO = "data.dataset-info";

    /**
     * {@code GET …/jobs/{jobIndex}/meshes/{meshId}} with its {@code volume-elements} and {@code membrane-elements}
     * tables, and the spatial fields of {@code info}: a dataset's mesh (area {@code data};
     * docs/api-v2-field-values-mesh-design.md §2.1 #4-#6, FM-17, §9 step 5).
     */
    public static final String FEATURE_DATA_MESH = "data.mesh";

    /**
     * {@code GET …/jobs/{jobIndex}/field-values}: the values of one stored variable or stored function at one saved
     * time, of the whole mesh or of one subdomain (area {@code data}; docs/api-v2-field-values-mesh-design.md §2.1 #7,
     * FM-17, §9 step 6). The desktop's own functions ({@code POST …/field-values/query}, #8) are not part of it yet.
     */
    public static final String FEATURE_DATA_FIELD_VALUES = "data.field-values";

    /**
     * {@code GET …/jobs/{jobIndex}/particles}: the particle positions of one saved time of spatial stochastic results
     * (area {@code data}; docs/api-v2-field-values-mesh-design.md §2.1 #9, FM-17, §9 step 8).
     */
    public static final String FEATURE_DATA_PARTICLES = "data.particles";

    /**
     * Field data read as a dataset, under {@code /api/v2/data/field-data/{fieldDataId}}: its {@code info}, its mesh
     * ({@code meshes/{meshId}} with its {@code volume-elements} and {@code membrane-elements} tables) and
     * {@code field-values} (area {@code data}; docs/api-v2-dataset-metadata-design.md §2.1 #2,
     * docs/api-v2-field-values-mesh-design.md §2.1 under {@code {fd}}, §9 step 10). One group for all five: the field data
     * viewer needs them together, and the simulation groups ({@code data.mesh}, {@code data.field-values}) keep the
     * meaning they were published with.
     */
    public static final String FEATURE_DATA_FIELD_DATA = "data.field-data";

    /**
     * A job's non-spatial results: {@code GET …/jobs/{jobIndex}/tables/{table}} (the results table and the Langevin
     * batch tables), {@code …/langevin-trajectory} with {@code …/langevin-trajectory/site-ids}, {@code …/nfsim-species},
     * and {@code info.outputs}' {@code tables}, {@code langevinTrajectory} and {@code langevinSiteIds} (area
     * {@code data}; docs/api-v2-nonspatial-results-design.md §2). For pyvcell and other clients; the desktop reads none
     * (D-25).
     */
    public static final String FEATURE_DATA_NONSPATIAL = "data.nonspatial";

    /**
     * {@code GET …/jobs/{jobIndex}/vtu/variables}, {@code …/vtu/meshes} and {@code …/vtu/field-values}: the VTU meshes
     * of Chombo and moving boundary results and their variables' values, for the desktop's 3D viewer, with the Chombo
     * mesh file ({@code …/meshes/{meshId}/chombo-file}) (area {@code data}; docs/api-v2-3d-viewer-data-design.md §4
     * V1-V3, M1).
     */
    public static final String FEATURE_DATA_VTU = "data.vtu";

    /**
     * {@code GET …/jobs/{jobIndex}/fenics-bundle/file} and {@code POST …/fenics-bundle/files/query},
     * {@code …/samples/query} and {@code …/located-samples/query}: a FEniCSx results bundle's files and samples, as
     * desktop transport whose layout is the solver's, not a stable contract (area {@code data};
     * docs/api-v2-3d-viewer-data-design.md §4 B1-B4, VD-2).
     */
    public static final String FEATURE_DATA_FENICS_BUNDLE = "data.fenics-bundle";

    /**
     * {@code POST …/jobs/{jobIndex}/time-series/query}, {@code …/region-statistics/query} and {@code …/line-scan/query},
     * and the same three under {@code /api/v2/data/field-data/{fieldDataId}}: values at element indexes over saved
     * times, statistics of element regions, and a line scan along client-sampled elements, for finite-volume results
     * (area {@code data}; docs/api-v2-time-series-design.md §3, TS-1, TS-4).
     */
    public static final String FEATURE_DATA_TIME_SERIES = "data.time-series";

    /**
     * {@code GET …/jobs/{jobIndex}/post-processing}, {@code …/post-processing/images/{variable}} and
     * {@code POST …/post-processing/time-series/query}: the post-processing results of a job (statistics, images and
     * values at pixels over time; area {@code data}; docs/api-v2-exports-postprocessing-design.md §5, PP-1). Listed only
     * while {@code vcell.api.data.post-processing} is on.
     */
    public static final String FEATURE_DATA_POST_PROCESSING = "data.post-processing";

    /**
     * {@code POST /api/v2/data/exports/{format}} (one operation per format), {@code GET /api/v2/data/exports/{exportJobId}}
     * and {@code GET …/{exportJobId}/file/{fileName}}: export jobs, their status and their files (area {@code data};
     * docs/api-v2-exports-postprocessing-design.md §4, EX-1). Listed only while {@code vcell.api.data.exports.enabled} is
     * on.
     */
    public static final String FEATURE_DATA_EXPORTS = "data.exports";

    /** True if this server serves the given area. */
    public boolean servesArea(String area) {
        return areas != null && areas.contains(area);
    }

    /** True if this server offers the given feature group. */
    public boolean offersFeatureGroup(String featureGroup) {
        return featureGroups != null && featureGroups.contains(featureGroup);
    }
}
