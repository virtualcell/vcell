package org.vcell.restq.v2.data;

import java.sql.SQLException;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;

import io.quarkus.security.identity.SecurityIdentity;
import io.vertx.core.http.HttpServerResponse;
import io.vertx.ext.web.RoutingContext;
import jakarta.annotation.security.PermitAll;
import jakarta.inject.Inject;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.HeaderParam;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.EntityTag;
import jakarta.ws.rs.core.HttpHeaders;
import jakarta.ws.rs.core.MediaType;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.eclipse.microprofile.openapi.annotations.Operation;
import org.eclipse.microprofile.openapi.annotations.enums.SchemaType;
import org.eclipse.microprofile.openapi.annotations.headers.Header;
import org.eclipse.microprofile.openapi.annotations.media.Content;
import org.eclipse.microprofile.openapi.annotations.media.Schema;
import org.eclipse.microprofile.openapi.annotations.parameters.Parameter;
import org.eclipse.microprofile.openapi.annotations.responses.APIResponse;
import org.eclipse.microprofile.openapi.annotations.security.SecurityRequirement;
import org.eclipse.microprofile.openapi.annotations.security.SecurityRequirementsSet;
import org.eclipse.microprofile.openapi.annotations.tags.Tag;
import org.jboss.resteasy.reactive.RestResponse;
import org.vcell.api.dto.data.Mesh;
import org.vcell.api.dto.data.MeshMembraneElements;
import org.vcell.api.dto.data.MeshVolumeElements;
import org.vcell.api.dto.problem.FieldError;
import org.vcell.api.dto.problem.Problem;
import org.vcell.api.dto.problem.ProblemType;
import org.vcell.api.mapping.arrow.ArrowStream;
import org.vcell.api.mapping.data.MeshMapper;
import org.vcell.api.mapping.simulations.SimulationIds;
import org.vcell.restq.v2.ApiV2;
import org.vcell.restq.v2.arrow.BulkRepresentations;
import org.vcell.restq.v2.auth.Callers;
import org.vcell.restq.v2.problems.ProblemException;
import org.vcell.restq.v2.problems.SignInRequiredException;
import org.vcell.util.DataAccessException;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.User;
import org.eclipse.microprofile.openapi.annotations.extensions.Extension;
import org.vcell.restq.v2.Transitional;

/**
 * A dataset's mesh (docs/api-v2-field-values-mesh-design.md §2.1 #4-#6, FM-3; build step 5), under
 * {@code /api/v2/data/simulations/{simulationId}/jobs/{jobIndex}/meshes/{meshId}}: the structure (grid, regions,
 * subdomains) as JSON, and the per-element tables {@code volume-elements} and {@code membrane-elements} as an Arrow IPC
 * stream or JSON, chosen by {@code Accept} (FM-1, FM-2). The work is {@link SimulationDataStore}'s ({@link MeshReader}).
 *
 * <p><b>Access</b> is exactly {@code info}'s ({@link DatasetInfoResource}; dataset-metadata design §2.5): the same
 * resolution before any storage read, {@code 404 not-found} for a simulation the caller cannot read,
 * {@code 404 no-results} without touching storage, and the anonymous switch {@code vcell.api.data.anonymous} (DM-22).
 *
 * <p><b>The membrane table's columns</b> are only those the request names in {@code columns}; there is no default set
 * (FM-3 as noted from step 1: every column makes the tables about the size of the RPC mesh, 0.94× at 10⁵ elements, so
 * the size argument holds only for the columns a caller uses: a viewer asks for {@code inside,outside,region}, the
 * desktop for all of them to rebuild the {@code CartesianMesh}). A request naming none is {@code 400}.
 *
 * <p><b>Caching</b> (§5.2, DM-13): {@code Cache-Control: private, no-cache} and {@code Vary: Accept, Accept-Encoding}
 * on every answer. The structure's {@code ETag} is its {@code meshVersion}; a table's adds the table, its columns and
 * the representation. A matching {@code If-None-Match} is {@code 304} after the database steps and a few {@code stat}s,
 * before anything is read.
 *
 * <p><b>Memory</b> (§4.3): a table's response holds a reservation of {@code vcell.api.data.inflight-bytes}, released when
 * the response ends (its Arrow stream ends, or the response completes or fails), and closes its connection if the write
 * deadline ({@code vcell.api.data.write-timeout}) passes first.
 */
@Path(ApiV2.PATH + "/data/simulations/{simulationId}/jobs/{jobIndex}/meshes/{meshId}")
@Tag(name = ApiV2.TAG_SIMULATION_DATA, description = ApiV2.TAG_SIMULATION_DATA_DESCRIPTION)
@PermitAll
public class MeshResource {

    private static final Logger lg = LogManager.getLogger(MeshResource.class);

    private static final String PROBLEM = Problem.MEDIA_TYPE;

    /** {@code Vary} of every answer: a table's URL answers JSON or Arrow, and either may be compressed (§5.2). */
    static final String VARY = HttpHeaders.ACCEPT + ", " + HttpHeaders.ACCEPT_ENCODING;

    static final String COLUMNS = "columns";

    @Inject
    SecurityIdentity securityIdentity;

    @Inject
    Callers callers;

    @Inject
    SimulationDataStore store;

    @Inject
    BulkRepresentations representations;

    @Inject
    RoutingContext routingContext;

    /** {@link DatasetInfoResource#ANONYMOUS_SETTING} (DM-22): the data area's one switch. */
    @ConfigProperty(name = DatasetInfoResource.ANONYMOUS_SETTING, defaultValue = "true")
    boolean anonymousReads;

    // ------------------------------------------------------------------ #4 the structure

    @GET
    @Produces(MediaType.APPLICATION_JSON)
    @SecurityRequirementsSet(@SecurityRequirement(name = "openId"))
    @SecurityRequirementsSet
    @Operation(operationId = "getMesh", summary = "Get the structure of one mesh of a job's results",
            description = "Returns one mesh of a job's results, as the dataset's info lists them (meshes): its grid "
                    + "(size, origin, extent, how an element index maps to a position), its volume and membrane "
                    + "regions, and the compartments and membranes they belong to. The per-element tables are "
                    + "separate resources (volume-elements, membrane-elements). Finite volume and moving boundary "
                    + "meshes are served; a Chombo mesh is not (400 unsupported-mesh: its mesh file is chombo-file). Readable by whoever can read "
                    + "the dataset's info. The ETag is the meshVersion; send it back in If-None-Match to get 304 "
                    + "while the mesh has not changed.")
    @Parameter(name = "simulationId", description = "The simulation.",
            schema = @Schema(type = SchemaType.STRING, example = "301234567"))
    @Parameter(name = SimulationIds.JOB_INDEX, description = "The job's index, from 0: its parameter scan point.",
            schema = @Schema(type = SchemaType.STRING, example = "0"))
    @Parameter(name = "meshId", description = "The mesh, as the dataset's info lists it (meshes[].meshId); opaque.",
            schema = @Schema(type = SchemaType.STRING, example = "0"))
    @APIResponse(responseCode = "200", description = "The mesh's structure.",
            headers = {
                    @Header(name = HttpHeaders.ETAG, description = "The mesh's version (meshVersion), quoted.",
                            schema = @Schema(type = SchemaType.STRING)),
                    @Header(name = HttpHeaders.CACHE_CONTROL, description = "private, no-cache: revalidate before reuse.",
                            schema = @Schema(type = SchemaType.STRING))},
            content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = Mesh.class)))
    @APIResponse(responseCode = "304", description = "Not modified: If-None-Match names the mesh's current version.",
            headers = {
                    @Header(name = HttpHeaders.ETAG, description = "The mesh's version (meshVersion), quoted.",
                            schema = @Schema(type = SchemaType.STRING)),
                    @Header(name = HttpHeaders.CACHE_CONTROL, description = "private, no-cache: revalidate before reuse.",
                            schema = @Schema(type = SchemaType.STRING))})
    @APIResponse(responseCode = "400", description = "Problem validation-failed: the simulation id is not a number, or "
            + "the job index not a non-negative whole number (errors[] code invalid-id); or the mesh is not served "
            + "here (code unsupported-mesh: a Chombo mesh).",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "401", description = "Problem not-authenticated: a token was sent but is invalid or "
            + "expired, or this server does not allow anonymous data reads and the caller is anonymous or its login "
            + "has no linked VCell account.",
            headers = @Header(name = "WWW-Authenticate", description = "Bearer", schema = @Schema(type = SchemaType.STRING)),
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "403", description = "Problem forbidden: a token was sent for a login linked to more "
            + "than one VCell account.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "404", description = "Problem not-found: no such simulation, not one the caller can "
            + "read, no such job index, or no such mesh (non-spatial results have none). "
            + DatasetInfoResource.NO_RESULTS,
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "500", description = "Problem internal-error: unexpected server error.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "503", description = "Problem service-unavailable: simulation storage did not answer "
            + "in time, or is busy. Retry after the Retry-After header's seconds.",
            headers = @Header(name = "Retry-After", description = "Seconds to wait before retrying.",
                    schema = @Schema(type = SchemaType.INTEGER)),
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    public RestResponse<Mesh> getMesh(@PathParam("simulationId") String simulationId,
                                      @PathParam(SimulationIds.JOB_INDEX) String jobIndex,
                                      @PathParam("meshId") String meshId,
                                      @Parameter(description = "The ETag of a copy the caller already has; 304 if the "
                                              + "mesh has not changed since.", example = "\"9a1c44e0b7d2f315\"")
                                      @HeaderParam(HttpHeaders.IF_NONE_MATCH) String ifNoneMatch,
                                      @Context HttpHeaders headers) throws DataAccessException, SQLException {
        ResolvedDataset dataset = resolve(simulationId, jobIndex);
        return structure(store, dataset, meshId, headers);
    }

    /**
     * The structure of mesh {@code meshId} of a resolved dataset (a simulation's job, or field data,
     * {@link FieldDataDatasetResource}), or {@code 304}.
     */
    static RestResponse<Mesh> structure(SimulationDataStore store, ResolvedDataset dataset, String meshId,
                                        HttpHeaders headers) throws DataAccessException {
        if (hasConditions(headers) && !hasStar(headers)) {
            String version = store.meshVersion(dataset, meshId);   // after the checks that the mesh is served
            if (version != null && conditionsMatch(headers, version)) {
                return notModified(version);
            }
        }
        Mesh mesh = store.mesh(dataset, meshId);
        if (hasStar(headers)) {
            // If-None-Match: * matches any current representation, and only one that exists: this read proved it does
            return notModified(mesh.meshVersion());
        }
        return RestResponse.ResponseBuilder.ok(mesh, MediaType.APPLICATION_JSON_TYPE).tag(new EntityTag(mesh.meshVersion()))
                .header(HttpHeaders.CACHE_CONTROL, DatasetInfoResource.CACHE_CONTROL).header(HttpHeaders.VARY, VARY).build();
    }

    // ------------------------------------------------------------------ M1 the Chombo mesh file (3D viewer data)

    @GET
    @Path("/chombo-file")
    @Produces(SimulationDataStore.CHOMBO_MESH_MEDIA_TYPE)
    @SecurityRequirementsSet(@SecurityRequirement(name = "openId"))
    @SecurityRequirementsSet
    @Operation(operationId = "getChomboMeshFile",
            extensions = @Extension(name = Transitional.EXTENSION, value = "true", parseValue = true),
            summary = "Get the mesh file of a job's Chombo results",
            description = Transitional.PORT_OF + "RPC D5 `getMesh` (Chombo meshes)" + Transitional.NOT_FINAL
                    + "Returns the Chombo results' mesh file (.mesh.hdf5) unchanged, as application/x-hdf5, for the "
                    + "desktop to read with VCell's own Chombo mesh reader (docs/api-v2-3d-viewer-data-design.md VD-4): "
                    + "the Chombo mesh getMesh does not serve. The format is the retired Chombo solver's. Files over the "
                    + "server's size limit are 413. Readable by whoever can read the dataset's info. The ETag depends on "
                    + "the file's size and modification time; send it back in If-None-Match to get 304 while it has not "
                    + "changed.")
    @Parameter(name = "simulationId", description = "The simulation.",
            schema = @Schema(type = SchemaType.STRING, example = "301234567"))
    @Parameter(name = SimulationIds.JOB_INDEX, description = "The job's index, from 0: its parameter scan point.",
            schema = @Schema(type = SchemaType.STRING, example = "0"))
    @Parameter(name = "meshId", description = "The mesh, as the dataset's info lists it (meshes[].meshId); opaque.",
            schema = @Schema(type = SchemaType.STRING, example = "0"))
    @APIResponse(responseCode = "200", description = "The mesh file's bytes.",
            headers = {
                    @Header(name = HttpHeaders.ETAG, description = "The file's version, quoted.",
                            schema = @Schema(type = SchemaType.STRING)),
                    @Header(name = HttpHeaders.CACHE_CONTROL, description = "private, no-cache: revalidate before reuse.",
                            schema = @Schema(type = SchemaType.STRING))},
            content = @Content(mediaType = SimulationDataStore.CHOMBO_MESH_MEDIA_TYPE,
                    schema = @Schema(type = SchemaType.STRING, format = "binary")))
    @APIResponse(responseCode = "304", description = "Not modified: If-None-Match names the file's current version.",
            headers = {
                    @Header(name = HttpHeaders.ETAG, description = "The file's version, quoted.",
                            schema = @Schema(type = SchemaType.STRING)),
                    @Header(name = HttpHeaders.CACHE_CONTROL, description = "private, no-cache: revalidate before reuse.",
                            schema = @Schema(type = SchemaType.STRING))})
    @APIResponse(responseCode = "400", description = "Problem validation-failed: the simulation id is not a number, or "
            + "the job index not a non-negative whole number (errors[] code invalid-id); the results are not Chombo "
            + "results (code unsupported-format).",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "401", description = VtuResource.UNAUTHENTICATED,
            headers = @Header(name = "WWW-Authenticate", description = "Bearer", schema = @Schema(type = SchemaType.STRING)),
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "403", description = VtuResource.FORBIDDEN,
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "404", description = "Problem not-found: no such simulation, not one the caller can "
            + "read, no such job index, no such mesh, or no mesh file. " + DatasetInfoResource.NO_RESULTS,
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "413", description = "Problem too-large: the file is larger than one response may carry."
            + DataShare.ANONYMOUS_TOO_LARGE_DESCRIPTION,
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "500", description = "Problem internal-error: unexpected server error.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "503", description = VtuResource.UNAVAILABLE,
            headers = @Header(name = "Retry-After", description = "Seconds to wait before retrying.",
                    schema = @Schema(type = SchemaType.INTEGER)),
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    public jakarta.ws.rs.core.Response getChomboMeshFile(@PathParam("simulationId") String simulationId,
                                                  @PathParam(SimulationIds.JOB_INDEX) String jobIndex,
                                                  @PathParam("meshId") String meshId,
                                                  @Parameter(description = "The ETag of a copy the caller already has; "
                                                          + "304 if the file has not changed since.",
                                                          example = "\"9a1c44e0b7d2f315\"")
                                                  @HeaderParam(HttpHeaders.IF_NONE_MATCH) String ifNoneMatch,
                                                  @Context HttpHeaders headers) throws DataAccessException, SQLException {
        ResolvedDataset dataset = resolve(simulationId, jobIndex);
        if (hasConditions(headers) && !hasStar(headers)) {
            String version = store.chomboMeshFileVersion(dataset, meshId);
            if (conditionsMatch(headers, version)) {
                return notModified(version).toResponse();
            }
        }
        return FenicsBundleResource.streamed(routingContext, () -> store.chomboMeshFile(dataset, meshId), hasStar(headers))
                .toResponse();
    }

    // ------------------------------------------------------------------ #5 volume elements

    @GET
    @Path("/volume-elements")
    @Produces({MediaType.APPLICATION_JSON, ArrowStream.MEDIA_TYPE})
    @SecurityRequirementsSet(@SecurityRequirement(name = "openId"))
    @SecurityRequirementsSet
    @Operation(operationId = "getMeshVolumeElements", summary = "Get the volume element table of a mesh",
            description = "Returns one row per volume element of a finite volume mesh, in element index order (the "
                    + "index field values use): its volume region (column region, int32). As an Arrow IPC stream "
                    + "(Accept: application/vnd.apache.arrow.stream; the schema metadata carries vcell.meshId, "
                    + "vcell.meshVersion and vcell.rowCount, which a reader must check) or as JSON, column-major, "
                    + "up to the JSON limit of values (413 above it). Moving boundary and Chombo meshes have no "
                    + "element tables (400 unsupported-mesh). Access, ETag and 304 as for the mesh; the ETag also "
                    + "depends on the representation.")
    @Parameter(name = "simulationId", description = "The simulation.",
            schema = @Schema(type = SchemaType.STRING, example = "301234567"))
    @Parameter(name = SimulationIds.JOB_INDEX, description = "The job's index, from 0: its parameter scan point.",
            schema = @Schema(type = SchemaType.STRING, example = "0"))
    @Parameter(name = "meshId", description = "The mesh, as the dataset's info lists it (meshes[].meshId); opaque.",
            schema = @Schema(type = SchemaType.STRING, example = "0"))
    @APIResponse(responseCode = "200", description = "The volume element table.",
            headers = {
                    @Header(name = HttpHeaders.ETAG, description = "The table's version, quoted.",
                            schema = @Schema(type = SchemaType.STRING)),
                    @Header(name = HttpHeaders.CACHE_CONTROL, description = "private, no-cache: revalidate before reuse.",
                            schema = @Schema(type = SchemaType.STRING))},
            content = {
                    @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = MeshVolumeElements.class)),
                    @Content(mediaType = ArrowStream.MEDIA_TYPE, schema = @Schema(type = SchemaType.STRING, format = "binary"))})
    @APIResponse(responseCode = "304", description = "Not modified: If-None-Match names the table's current version.",
            headers = {
                    @Header(name = HttpHeaders.ETAG, description = "The table's version, quoted.",
                            schema = @Schema(type = SchemaType.STRING)),
                    @Header(name = HttpHeaders.CACHE_CONTROL, description = "private, no-cache: revalidate before reuse.",
                            schema = @Schema(type = SchemaType.STRING))})
    @APIResponse(responseCode = "400", description = "Problem validation-failed: an id in the path is not valid "
            + "(code invalid-id), or the mesh has no element tables here (code unsupported-mesh: a moving boundary or "
            + "Chombo mesh).",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "401", description = "Problem not-authenticated: as for the mesh.",
            headers = @Header(name = "WWW-Authenticate", description = "Bearer", schema = @Schema(type = SchemaType.STRING)),
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "403", description = "Problem forbidden: as for the mesh.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "404", description = "Problem not-found or no-results: as for the mesh.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "406", description = "Problem about:blank: neither JSON nor the Arrow stream is acceptable.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "413", description = "Problem too-large: the JSON form would have more values than its "
            + "limit (ask for application/vnd.apache.arrow.stream), or the table more rows than one response may carry."
            + DataShare.ANONYMOUS_TOO_LARGE_DESCRIPTION,
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "500", description = "Problem internal-error: unexpected server error.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "503", description = "Problem service-unavailable: simulation storage did not answer "
            + "in time or is busy, or the server is reading too much data now. Retry after the Retry-After header's "
            + "seconds.",
            headers = @Header(name = "Retry-After", description = "Seconds to wait before retrying.",
                    schema = @Schema(type = SchemaType.INTEGER)),
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    public RestResponse<MeshVolumeElements> getMeshVolumeElements(
            @PathParam("simulationId") String simulationId,
            @PathParam(SimulationIds.JOB_INDEX) String jobIndex,
            @PathParam("meshId") String meshId,
            @Parameter(description = "The ETag of a copy the caller already has; 304 if the table has not changed since.",
                    example = "\"5be09c71d2a4f803\"")
            @HeaderParam(HttpHeaders.IF_NONE_MATCH) String ifNoneMatch,
            @Context HttpHeaders headers) throws DataAccessException, SQLException {
        BulkRepresentations.Form form = representations.negotiate(headers);
        ResolvedDataset dataset = resolve(simulationId, jobIndex);
        return table(store, routingContext, dataset, meshId, MeshReader.Table.VOLUME, Set.of(), form, headers);
    }

    // ------------------------------------------------------------------ #6 membrane elements

    @GET
    @Path("/membrane-elements")
    @Produces({MediaType.APPLICATION_JSON, ArrowStream.MEDIA_TYPE})
    @SecurityRequirementsSet(@SecurityRequirement(name = "openId"))
    @SecurityRequirementsSet
    @Operation(operationId = "getMeshMembraneElements", summary = "Get the membrane element table of a mesh",
            description = "Returns one row per membrane element of a finite volume mesh, in element index order (the "
                    + "index field values use), with the columns named in columns, and only those: inside, outside "
                    + "(the volume elements on either side), region (the membrane region), n0-n3 (neighbouring "
                    + "membrane elements, -1 for none), all int32; area, normalX, normalY, normalZ, centroidX, "
                    + "centroidY, centroidZ, float64, null where the results stored no metrics. A viewer needs "
                    + "inside,outside,region; rebuilding the mesh needs all of them. As an Arrow IPC stream (Accept: "
                    + "application/vnd.apache.arrow.stream; the schema metadata carries vcell.meshId, "
                    + "vcell.meshVersion and vcell.rowCount, which a reader must check) or as JSON, column-major, up "
                    + "to the JSON limit of values, counted as rows times columns (413 above it). Moving boundary and "
                    + "Chombo meshes have no element tables (400 unsupported-mesh). Access, ETag and 304 as for the "
                    + "mesh; the ETag also depends on the columns and the representation.")
    @Parameter(name = "simulationId", description = "The simulation.",
            schema = @Schema(type = SchemaType.STRING, example = "301234567"))
    @Parameter(name = SimulationIds.JOB_INDEX, description = "The job's index, from 0: its parameter scan point.",
            schema = @Schema(type = SchemaType.STRING, example = "0"))
    @Parameter(name = "meshId", description = "The mesh, as the dataset's info lists it (meshes[].meshId); opaque.",
            schema = @Schema(type = SchemaType.STRING, example = "0"))
    @APIResponse(responseCode = "200", description = "The membrane element table, with the columns asked for.",
            headers = {
                    @Header(name = HttpHeaders.ETAG, description = "The table's version, quoted.",
                            schema = @Schema(type = SchemaType.STRING)),
                    @Header(name = HttpHeaders.CACHE_CONTROL, description = "private, no-cache: revalidate before reuse.",
                            schema = @Schema(type = SchemaType.STRING))},
            content = {
                    @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = MeshMembraneElements.class)),
                    @Content(mediaType = ArrowStream.MEDIA_TYPE, schema = @Schema(type = SchemaType.STRING, format = "binary"))})
    @APIResponse(responseCode = "304", description = "Not modified: If-None-Match names the table's current version.",
            headers = {
                    @Header(name = HttpHeaders.ETAG, description = "The table's version, quoted.",
                            schema = @Schema(type = SchemaType.STRING)),
                    @Header(name = HttpHeaders.CACHE_CONTROL, description = "private, no-cache: revalidate before reuse.",
                            schema = @Schema(type = SchemaType.STRING))})
    @APIResponse(responseCode = "400", description = "Problem validation-failed: an id in the path is not valid "
            + "(code invalid-id); columns names no column (code required) or one that is not a column (code "
            + "unknown-name); or the mesh has no element tables here (code unsupported-mesh: a moving boundary or "
            + "Chombo mesh).",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "401", description = "Problem not-authenticated: as for the mesh.",
            headers = @Header(name = "WWW-Authenticate", description = "Bearer", schema = @Schema(type = SchemaType.STRING)),
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "403", description = "Problem forbidden: as for the mesh.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "404", description = "Problem not-found or no-results: as for the mesh.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "406", description = "Problem about:blank: neither JSON nor the Arrow stream is acceptable.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "413", description = "Problem too-large: the JSON form would have more values than its "
            + "limit (ask for application/vnd.apache.arrow.stream, or for fewer columns), or the table more rows than "
            + "one response may carry."
            + DataShare.ANONYMOUS_TOO_LARGE_DESCRIPTION,
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "500", description = "Problem internal-error: unexpected server error.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "503", description = "Problem service-unavailable: simulation storage did not answer "
            + "in time or is busy, or the server is reading too much data now. Retry after the Retry-After header's "
            + "seconds.",
            headers = @Header(name = "Retry-After", description = "Seconds to wait before retrying.",
                    schema = @Schema(type = SchemaType.INTEGER)),
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    public RestResponse<MeshMembraneElements> getMeshMembraneElements(
            @PathParam("simulationId") String simulationId,
            @PathParam(SimulationIds.JOB_INDEX) String jobIndex,
            @PathParam("meshId") String meshId,
            @Parameter(required = true, description = "The columns to return, comma-separated, in any order: inside, "
                    + "outside, region, n0, n1, n2, n3, area, normalX, normalY, normalZ, centroidX, centroidY, "
                    + "centroidZ. There is no default: name the columns you use.", example = "inside,outside,region")
            @QueryParam(COLUMNS) String columns,
            @Parameter(description = "The ETag of a copy the caller already has; 304 if the table has not changed since.",
                    example = "\"5be09c71d2a4f803\"")
            @HeaderParam(HttpHeaders.IF_NONE_MATCH) String ifNoneMatch,
            @Context HttpHeaders headers) throws DataAccessException, SQLException {
        BulkRepresentations.Form form = representations.negotiate(headers);
        // every occurrence of the parameter, not only the first that the annotated one receives
        Set<String> named = new LinkedHashSet<>();
        List<FieldError> errors = MeshMapper.validateColumns(routingContext.queryParam(COLUMNS), named);
        ResolvedDataset dataset = resolve(simulationId, jobIndex, errors);
        return table(store, routingContext, dataset, meshId, MeshReader.Table.MEMBRANE, named, form, headers);
    }

    // ------------------------------------------------------------------ shared

    /** {@link #resolve(String, String, List)} with nothing else to validate. */
    private ResolvedDataset resolve(String simulationId, String jobIndex) throws DataAccessException, SQLException {
        return resolve(simulationId, jobIndex, List.of());
    }

    /**
     * The anonymous switch, the path's ids and the request's other {@code errors}, then resolution (the database steps,
     * before any storage read), as {@code info} does.
     */
    private ResolvedDataset resolve(String simulationId, String jobIndex, List<FieldError> errors)
            throws DataAccessException, SQLException {
        User caller = callers.optionalLinkedUser(securityIdentity);
        if (caller == null && !anonymousReads) {
            throw new SignInRequiredException(
                    "Sign in with a login linked to a VCell account to read simulation results on this server.");
        }
        DatasetInfoResource.validate(simulationId, jobIndex);
        if (!errors.isEmpty()) {
            throw new ProblemException(ProblemType.VALIDATION_FAILED, errors.get(0).message(), errors);
        }
        return store.resolve(caller, new KeyValue(simulationId), Integer.parseInt(jobIndex));
    }

    /**
     * An element table of a resolved dataset (a simulation's job, or field data, {@link FieldDataDatasetResource}), or
     * {@code 304}; its reservation released when the response ends.
     */
    static <T> RestResponse<T> table(SimulationDataStore store, RoutingContext routingContext, ResolvedDataset dataset,
                                     String meshId, MeshReader.Table table, Set<String> columns,
                                     BulkRepresentations.Form form, HttpHeaders headers) throws DataAccessException {
        if (hasConditions(headers) && !hasStar(headers)) {
            String version = store.meshTableVersion(dataset, meshId, table, columns, form);
            if (version != null && conditionsMatch(headers, version)) {
                return notModified(version);
            }
        }
        // The release is registered before the read reserves anything (#2407 review): a client gone while the table is
        // read has already ended the response, and an end handler added after that never runs, which would leave the
        // reservation charged until the write deadline. The handler closes whatever read is held by then; a response
        // already ended when the read returns is released at once below.
        HttpServerResponse response = routingContext.response();
        AtomicReference<MeshTableRead> held = new AtomicReference<>();
        routingContext.addEndHandler(ended -> {
            MeshTableRead r = held.get();
            if (r != null) {
                r.close();
            }
        });
        MeshTableRead read = store.meshTable(dataset, meshId, table, columns, form);
        held.set(read);
        if (response.ended() || response.closed()) {
            read.close();   // the client left while the table was read; nothing will be written
        }
        if (hasStar(headers)) {
            // If-None-Match: * matches any current representation, and only one that exists: this read proved it does
            read.close();
            return notModified(read.tableVersion());
        }
        try {
            // the Arrow stream also releases it when written
            read.onWriteDeadline(() -> {
                try {
                    response.reset();   // a stalled client: close its stream (HTTP/1.1: the connection)
                } catch (RuntimeException e) {
                    lg.debug("closing a response past its write deadline: {}", e.getMessage());
                }
            });
            Object entity;
            MediaType type;
            if (form == BulkRepresentations.Form.ARROW) {
                entity = read.toArrow();   // ArrowStreamBodyWriter (see its note on RestResponse endpoints)
                type = BulkRepresentations.ARROW;
            } else {
                entity = table == MeshReader.Table.VOLUME ? read.toVolumeDto() : read.toMembraneDto();
                type = MediaType.APPLICATION_JSON_TYPE;
            }
            return typed(RestResponse.ResponseBuilder.ok(entity, type).tag(new EntityTag(read.tableVersion()))
                    .header(HttpHeaders.CACHE_CONTROL, DatasetInfoResource.CACHE_CONTROL).header(HttpHeaders.VARY, VARY)
                    .build());
        } catch (RuntimeException | Error e) {
            read.close();
            throw e;
        }
    }

    /**
     * The response as the endpoint's declared type: the JSON form is the declared DTO; the Arrow form's entity is an
     * {@link ArrowStream}, written by {@code ArrowStreamBodyWriter} (the OpenAPI document lists both media types).
     */
    @SuppressWarnings("unchecked")
    static <T> RestResponse<T> typed(RestResponse<?> response) {
        return (RestResponse<T>) response;
    }

    static boolean hasConditions(HttpHeaders headers) {
        List<String> conditions = headers.getRequestHeader(HttpHeaders.IF_NONE_MATCH);
        return conditions != null && !conditions.isEmpty();
    }

    /** Whether {@code If-None-Match} is {@code *} (in any of its lines). */
    static boolean hasStar(HttpHeaders headers) {
        List<String> conditions = headers.getRequestHeader(HttpHeaders.IF_NONE_MATCH);
        if (conditions == null) {
            return false;
        }
        for (String line : conditions) {
            for (String tag : line.split(",")) {
                if (tag.trim().equals("*")) {
                    return true;
                }
            }
        }
        return false;
    }

    /** Whether any {@code If-None-Match} line names {@code version} ({@link DatasetInfoResource#matches}). */
    static boolean conditionsMatch(HttpHeaders headers, String version) {
        return headers.getRequestHeader(HttpHeaders.IF_NONE_MATCH).stream()
                .anyMatch(c -> DatasetInfoResource.matches(c, version));
    }

    static <T> RestResponse<T> notModified(String version) {
        return RestResponse.ResponseBuilder.<T>create(RestResponse.Status.NOT_MODIFIED).tag(new EntityTag(version))
                .header(HttpHeaders.CACHE_CONTROL, DatasetInfoResource.CACHE_CONTROL).header(HttpHeaders.VARY, VARY).build();
    }
}
