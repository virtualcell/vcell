package org.vcell.restq.v2.data;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import io.quarkus.security.identity.SecurityIdentity;
import io.vertx.ext.web.RoutingContext;
import jakarta.annotation.security.PermitAll;
import jakarta.inject.Inject;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.HeaderParam;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.HttpHeaders;
import jakarta.ws.rs.core.MediaType;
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
import org.vcell.api.dto.data.DatasetInfo;
import org.vcell.api.dto.data.FieldValues;
import org.vcell.api.dto.data.Mesh;
import org.vcell.api.dto.data.MeshMembraneElements;
import org.vcell.api.dto.data.MeshVolumeElements;
import org.vcell.api.dto.problem.FieldError;
import org.vcell.api.dto.problem.Problem;
import org.vcell.api.dto.problem.ProblemType;
import org.vcell.api.mapping.arrow.ArrowStream;
import org.vcell.api.mapping.data.FieldValuesMapper;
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
 * A field data set read as a dataset, under {@code /api/v2/data/field-data/{fieldDataId}} ({@code {fd}};
 * docs/api-v2-dataset-metadata-design.md §2.1 #2, docs/api-v2-field-values-mesh-design.md §2.1 "#4-#9: the same under
 * {@code {fd}} (no #8, #9)"; field-values build step 10, dataset-metadata step 8): its {@code info}, its mesh's structure
 * and element tables, and the values of one variable at one saved time. RPC reads these with an
 * {@code ExternalDataIdentifier} ({@code getDataIdentifiers}, {@code getDataSetTimes}, {@code getMesh},
 * {@code getSimDataBlock}; the desktop's {@code FieldDataWindowManager}).
 *
 * <p><b>The same endpoints as a simulation's job.</b> Each method resolves the field data set and then answers exactly as
 * its simulation counterpart ({@link DatasetInfoResource}, {@link MeshResource}, {@link FieldValuesResource}): the same
 * readers ({@link MeshReader}, {@link FieldReader}), limits, memory reservations, {@code ETag}s, {@code 304},
 * Arrow/JSON negotiation and error codes. The differences are only the dataset's:
 * <ul>
 *   <li><b>Access</b> (dataset-metadata design §2.5 row 2, DM-17): the field data's owner and administrators only; anyone
 *       else, anonymous callers and logins with no linked VCell account included, gets {@code 404 not-found}, as for
 *       field data that does not exist (never {@code 403}). The data area's anonymous switch
 *       ({@code vcell.api.data.anonymous}, DM-22) applies as on every data endpoint: switched off, an anonymous caller
 *       gets {@code 401} before the path is validated.</li>
 *   <li><b>{@code info}</b> (dataset-metadata design §2.2): {@code simulationId} and {@code dataSimulationId} are the
 *       field data id, {@code jobIndex} 0, {@code resultsFinal} true; the functions stored with the field data are listed
 *       and served as a simulation's stored functions are (decided 2026-12-04): field data copied from a simulation's
 *       results has that simulation's functions, as RPC lists them; field data made from an image has none.</li>
 *   <li><b>No {@code no-results} before storage:</b> field data has no job rows; a field data row whose files storage
 *       does not have is {@code 404 no-results}.</li>
 *   <li><b>No {@code POST …/field-values/query}</b> (#8) and <b>no particles</b> (#9): field data has neither client
 *       functions nor particles (field-values design §2.1).</li>
 * </ul>
 */
@Path(ApiV2.PATH + "/data/field-data/{fieldDataId}")
@Tag(name = ApiV2.TAG_SIMULATION_DATA, description = ApiV2.TAG_SIMULATION_DATA_DESCRIPTION)
@PermitAll
public class FieldDataDatasetResource {

    private static final String PROBLEM = Problem.MEDIA_TYPE;

    /** The path parameter, validated as a database key ({@code invalid-id}). */
    static final String FIELD_DATA_ID = "fieldDataId";

    private static final String ACCESS = "Readable by the field data's owner and administrators only; anyone else, "
            + "anonymous callers included, gets 404 (not-found), as for field data that does not exist.";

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

    @ConfigProperty(name = TimeSeriesResource.BODY_MAX_SETTING, defaultValue = "1048576")
    long timeSeriesBodyMaxBytes;

    // ------------------------------------------------------------------ #2 info

    @GET
    @Path("/info")
    @Produces(MediaType.APPLICATION_JSON)
    @SecurityRequirementsSet(@SecurityRequirement(name = "openId"))
    @SecurityRequirementsSet
    @Operation(operationId = "getFieldDataInfo", summary = "Get the metadata of one field data set",
            description = "Returns the metadata of a field data set, as getDatasetInfo returns a job's: its saved times, "
                    + "its variables and its mesh. simulationId and dataSimulationId are the field data id, jobIndex is 0, "
                    + "resultsFinal is true. The functions stored with the field data are listed (field data copied from a "
                    + "simulation's results has that simulation's; field data made from an image has none). " + ACCESS + " The response's ETag is its "
                    + "resultsVersion; send it back in If-None-Match to get 304 while the field data has not changed.")
    @Parameter(name = FIELD_DATA_ID, description = "The field data set.",
            schema = @Schema(type = SchemaType.STRING, example = "301234568"))
    @APIResponse(responseCode = "200", description = "The field data's metadata.",
            headers = {
                    @Header(name = HttpHeaders.ETAG, description = "The field data's version (resultsVersion), quoted.",
                            schema = @Schema(type = SchemaType.STRING)),
                    @Header(name = HttpHeaders.CACHE_CONTROL, description = "private, no-cache: revalidate before reuse.",
                            schema = @Schema(type = SchemaType.STRING))},
            content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = DatasetInfo.class)))
    @APIResponse(responseCode = "304", description = "Not modified: If-None-Match names the field data's current version.",
            headers = {
                    @Header(name = HttpHeaders.ETAG, description = "The field data's version (resultsVersion), quoted.",
                            schema = @Schema(type = SchemaType.STRING)),
                    @Header(name = HttpHeaders.CACHE_CONTROL, description = "private, no-cache: revalidate before reuse.",
                            schema = @Schema(type = SchemaType.STRING))})
    @APIResponse(responseCode = "400", description = "Problem validation-failed: the field data id is not a number "
            + "(errors[] code invalid-id).",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "401", description = "Problem not-authenticated: a token was sent but is invalid or "
            + "expired, or this server does not allow anonymous data reads and the caller is anonymous or its login "
            + "has no linked VCell account.",
            headers = @Header(name = "WWW-Authenticate", description = "Bearer", schema = @Schema(type = SchemaType.STRING)),
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "403", description = "Problem forbidden: a token was sent for a login linked to more "
            + "than one VCell account.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "404", description = "Problem not-found: no such field data, or not field data the "
            + "caller can read (only its owner and administrators can). Problem no-results: the field data's files are "
            + "missing.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "500", description = "Problem internal-error: unexpected server error.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "503", description = "Problem service-unavailable: simulation storage did not answer "
            + "in time, or is busy. Retry after the Retry-After header's seconds.",
            headers = @Header(name = "Retry-After", description = "Seconds to wait before retrying.",
                    schema = @Schema(type = SchemaType.INTEGER)),
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    public RestResponse<DatasetInfo> getFieldDataInfo(
            @PathParam(FIELD_DATA_ID) String fieldDataId,
            @Parameter(description = "The ETag of a copy the caller already has; 304 if the field data has not changed "
                    + "since.", example = "\"4f9c2a17e0b3d685\"")
            @HeaderParam(HttpHeaders.IF_NONE_MATCH) String ifNoneMatch,
            @Context HttpHeaders headers) throws DataAccessException {
        return DatasetInfoResource.answer(store, resolve(fieldDataId, List.of()), headers);
    }

    // ------------------------------------------------------------------ #4 the mesh's structure

    @GET
    @Path("/meshes/{meshId}")
    @Produces(MediaType.APPLICATION_JSON)
    @SecurityRequirementsSet(@SecurityRequirement(name = "openId"))
    @SecurityRequirementsSet
    @Operation(operationId = "getFieldDataMesh", summary = "Get the structure of one mesh of a field data set",
            description = "Returns one mesh of a field data set, as its info lists them (meshes), as getMesh returns "
                    + "a job's: its grid, its volume and membrane regions, and the compartments and membranes they "
                    + "belong to. " + ACCESS + " The ETag is the meshVersion; send it back in If-None-Match to get 304 "
                    + "while the mesh has not changed.")
    @Parameter(name = FIELD_DATA_ID, description = "The field data set.",
            schema = @Schema(type = SchemaType.STRING, example = "301234568"))
    @Parameter(name = "meshId", description = "The mesh, as the field data's info lists it (meshes[].meshId); opaque.",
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
    @APIResponse(responseCode = "400", description = "Problem validation-failed: the field data id is not a number "
            + "(errors[] code invalid-id), or the mesh is not served here (code unsupported-mesh).",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "401", description = "Problem not-authenticated: as for the field data's info.",
            headers = @Header(name = "WWW-Authenticate", description = "Bearer", schema = @Schema(type = SchemaType.STRING)),
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "403", description = "Problem forbidden: as for the field data's info.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "404", description = "Problem not-found: no such field data, not field data the caller "
            + "can read, or no such mesh. Problem no-results: the field data's files are missing.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "500", description = "Problem internal-error: unexpected server error.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "503", description = "Problem service-unavailable: simulation storage did not answer "
            + "in time, or is busy. Retry after the Retry-After header's seconds.",
            headers = @Header(name = "Retry-After", description = "Seconds to wait before retrying.",
                    schema = @Schema(type = SchemaType.INTEGER)),
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    public RestResponse<Mesh> getFieldDataMesh(
            @PathParam(FIELD_DATA_ID) String fieldDataId,
            @PathParam("meshId") String meshId,
            @Parameter(description = "The ETag of a copy the caller already has; 304 if the mesh has not changed since.",
                    example = "\"9a1c44e0b7d2f315\"")
            @HeaderParam(HttpHeaders.IF_NONE_MATCH) String ifNoneMatch,
            @Context HttpHeaders headers) throws DataAccessException {
        return MeshResource.structure(store, resolve(fieldDataId, List.of()), meshId, headers);
    }

    // ------------------------------------------------------------------ #5 volume elements

    @GET
    @Path("/meshes/{meshId}/volume-elements")
    @Produces({MediaType.APPLICATION_JSON, ArrowStream.MEDIA_TYPE})
    @SecurityRequirementsSet(@SecurityRequirement(name = "openId"))
    @SecurityRequirementsSet
    @Operation(operationId = "getFieldDataMeshVolumeElements", summary = "Get the volume element table of a field data mesh",
            description = "Returns one row per volume element of a field data set's mesh, in element index order, as "
                    + "getMeshVolumeElements returns a job's: its volume region (column region, int32). As an Arrow IPC "
                    + "stream (Accept: application/vnd.apache.arrow.stream; the schema metadata carries vcell.meshId, "
                    + "vcell.meshVersion and vcell.rowCount, which a reader must check) or as JSON, column-major, up to "
                    + "the JSON limit of values (413 above it). " + ACCESS + " ETag and 304 as for the mesh; the ETag "
                    + "also depends on the representation.")
    @Parameter(name = FIELD_DATA_ID, description = "The field data set.",
            schema = @Schema(type = SchemaType.STRING, example = "301234568"))
    @Parameter(name = "meshId", description = "The mesh, as the field data's info lists it (meshes[].meshId); opaque.",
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
    @APIResponse(responseCode = "400", description = "Problem validation-failed: the field data id is not a number "
            + "(code invalid-id), or the mesh has no element tables here (code unsupported-mesh).",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "401", description = "Problem not-authenticated: as for the field data's info.",
            headers = @Header(name = "WWW-Authenticate", description = "Bearer", schema = @Schema(type = SchemaType.STRING)),
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "403", description = "Problem forbidden: as for the field data's info.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "404", description = "Problem not-found or no-results: as for the mesh.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "406", description = "Problem about:blank: neither JSON nor the Arrow stream is acceptable.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "413", description = "Problem too-large: the JSON form would have more values than its "
            + "limit (ask for application/vnd.apache.arrow.stream), or the table more rows than one response may carry.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "500", description = "Problem internal-error: unexpected server error.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "503", description = "Problem service-unavailable: simulation storage did not answer "
            + "in time or is busy, or the server is reading too much data now. Retry after the Retry-After header's "
            + "seconds.",
            headers = @Header(name = "Retry-After", description = "Seconds to wait before retrying.",
                    schema = @Schema(type = SchemaType.INTEGER)),
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    public RestResponse<MeshVolumeElements> getFieldDataMeshVolumeElements(
            @PathParam(FIELD_DATA_ID) String fieldDataId,
            @PathParam("meshId") String meshId,
            @Parameter(description = "The ETag of a copy the caller already has; 304 if the table has not changed since.",
                    example = "\"5be09c71d2a4f803\"")
            @HeaderParam(HttpHeaders.IF_NONE_MATCH) String ifNoneMatch,
            @Context HttpHeaders headers) throws DataAccessException {
        BulkRepresentations.Form form = representations.negotiate(headers);
        ResolvedDataset dataset = resolve(fieldDataId, List.of());
        return MeshResource.table(store, routingContext, dataset, meshId, MeshReader.Table.VOLUME, Set.of(), form, headers);
    }

    // ------------------------------------------------------------------ #6 membrane elements

    @GET
    @Path("/meshes/{meshId}/membrane-elements")
    @Produces({MediaType.APPLICATION_JSON, ArrowStream.MEDIA_TYPE})
    @SecurityRequirementsSet(@SecurityRequirement(name = "openId"))
    @SecurityRequirementsSet
    @Operation(operationId = "getFieldDataMeshMembraneElements", summary = "Get the membrane element table of a field data mesh",
            description = "Returns one row per membrane element of a field data set's mesh, in element index order, "
                    + "with the columns named in columns, and only those, as getMeshMembraneElements returns a job's "
                    + "(field data made from an image has no membrane elements: an empty table). As an Arrow IPC stream "
                    + "or as JSON, column-major, up to the JSON limit of values, counted as rows times columns (413 "
                    + "above it). " + ACCESS + " ETag and 304 as for the mesh; the ETag also depends on the columns and "
                    + "the representation.")
    @Parameter(name = FIELD_DATA_ID, description = "The field data set.",
            schema = @Schema(type = SchemaType.STRING, example = "301234568"))
    @Parameter(name = "meshId", description = "The mesh, as the field data's info lists it (meshes[].meshId); opaque.",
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
    @APIResponse(responseCode = "400", description = "Problem validation-failed: the field data id is not a number "
            + "(code invalid-id); columns names no column (code required) or one that is not a column (code "
            + "unknown-name); or the mesh has no element tables here (code unsupported-mesh).",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "401", description = "Problem not-authenticated: as for the field data's info.",
            headers = @Header(name = "WWW-Authenticate", description = "Bearer", schema = @Schema(type = SchemaType.STRING)),
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "403", description = "Problem forbidden: as for the field data's info.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "404", description = "Problem not-found or no-results: as for the mesh.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "406", description = "Problem about:blank: neither JSON nor the Arrow stream is acceptable.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "413", description = "Problem too-large: the JSON form would have more values than its "
            + "limit (ask for application/vnd.apache.arrow.stream, or for fewer columns), or the table more rows than "
            + "one response may carry.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "500", description = "Problem internal-error: unexpected server error.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "503", description = "Problem service-unavailable: simulation storage did not answer "
            + "in time or is busy, or the server is reading too much data now. Retry after the Retry-After header's "
            + "seconds.",
            headers = @Header(name = "Retry-After", description = "Seconds to wait before retrying.",
                    schema = @Schema(type = SchemaType.INTEGER)),
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    public RestResponse<MeshMembraneElements> getFieldDataMeshMembraneElements(
            @PathParam(FIELD_DATA_ID) String fieldDataId,
            @PathParam("meshId") String meshId,
            @Parameter(required = true, description = "The columns to return, comma-separated, in any order: inside, "
                    + "outside, region, n0, n1, n2, n3, area, normalX, normalY, normalZ, centroidX, centroidY, "
                    + "centroidZ. There is no default: name the columns you use.", example = "inside,outside,region")
            @QueryParam(MeshResource.COLUMNS) String columns,
            @Parameter(description = "The ETag of a copy the caller already has; 304 if the table has not changed since.",
                    example = "\"5be09c71d2a4f803\"")
            @HeaderParam(HttpHeaders.IF_NONE_MATCH) String ifNoneMatch,
            @Context HttpHeaders headers) throws DataAccessException {
        BulkRepresentations.Form form = representations.negotiate(headers);
        // every occurrence of the parameter, not only the first that the annotated one receives
        Set<String> named = new LinkedHashSet<>();
        List<FieldError> errors = MeshMapper.validateColumns(routingContext.queryParam(MeshResource.COLUMNS), named);
        ResolvedDataset dataset = resolve(fieldDataId, errors);
        return MeshResource.table(store, routingContext, dataset, meshId, MeshReader.Table.MEMBRANE, named, form, headers);
    }

    // ------------------------------------------------------------------ #7 field values

    @GET
    @Path("/field-values")
    @Produces({MediaType.APPLICATION_JSON, ArrowStream.MEDIA_TYPE})
    @SecurityRequirementsSet(@SecurityRequirement(name = "openId"))
    @SecurityRequirementsSet
    @Operation(operationId = "getFieldDataFieldValues", summary = "Get the values of one field data variable at one saved time",
            description = "Returns the values of one variable of a field data set at one saved time, as getFieldValues "
                    + "returns a job's: one value per element of the variable's kind, in element index order, or, with "
                    + "subdomain, only that compartment's or membrane's elements. A value is missing (null in JSON, a "
                    + "cleared validity bit in Arrow) outside the variable's domain and where no value was stored. As an "
                    + "Arrow IPC stream (one float64 column 'value'; the schema metadata carries vcell.variable, "
                    + "vcell.kind, vcell.domain, vcell.timeIndex, vcell.time, vcell.meshId, vcell.subdomain, "
                    + "vcell.valuesVersion and vcell.rowCount, which a reader must check) or as JSON, up to the JSON "
                    + "limit of values (413 above it). The variable may be a function stored with the field data, evaluated "
                    + "as getFieldValues evaluates a stored function; queryFieldDataFieldValues takes functions of the "
                    + "caller's own. " + ACCESS + " The ETag is the "
                    + "valuesVersion, which also depends on the subdomain and the representation; send it back in "
                    + "If-None-Match to get 304 while the values have not changed.")
    @Parameter(name = FIELD_DATA_ID, description = "The field data set.",
            schema = @Schema(type = SchemaType.STRING, example = "301234568"))
    @APIResponse(responseCode = "200", description = "The values.",
            headers = {
                    @Header(name = HttpHeaders.ETAG, description = "The values' version (valuesVersion), quoted.",
                            schema = @Schema(type = SchemaType.STRING)),
                    @Header(name = HttpHeaders.CACHE_CONTROL, description = "private, no-cache: revalidate before reuse.",
                            schema = @Schema(type = SchemaType.STRING))},
            content = {
                    @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = FieldValues.class)),
                    @Content(mediaType = ArrowStream.MEDIA_TYPE, schema = @Schema(type = SchemaType.STRING, format = "binary"))})
    @APIResponse(responseCode = "304", description = "Not modified: If-None-Match names the values' current version.",
            headers = {
                    @Header(name = HttpHeaders.ETAG, description = "The values' version (valuesVersion), quoted.",
                            schema = @Schema(type = SchemaType.STRING)),
                    @Header(name = HttpHeaders.CACHE_CONTROL, description = "private, no-cache: revalidate before reuse.",
                            schema = @Schema(type = SchemaType.STRING))})
    @APIResponse(responseCode = "400", description = "Problem validation-failed: the field data id is not a number (code "
            + "invalid-id); variable or timeIndex is missing (code required); timeIndex is not a whole number, "
            + "subdomain is empty, or a parameter is sent more than once (code invalid-value); timeIndex is not an "
            + "index into the field data's times (code out-of-range); the field data has no such variable or stored "
            + "function, or no such subdomain (code unknown-name); the subdomain is a membrane for a volume variable or a "
            + "compartment for a membrane variable (code wrong-domain); a post-processing or contour variable (code "
            + "unsupported-variable).",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "401", description = "Problem not-authenticated: as for the field data's info.",
            headers = @Header(name = "WWW-Authenticate", description = "Bearer", schema = @Schema(type = SchemaType.STRING)),
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "403", description = "Problem forbidden: as for the field data's info.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "404", description = "Problem not-found: no such field data, or not field data the "
            + "caller can read. Problem no-results: the field data's files are missing.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "406", description = "Problem about:blank: neither JSON nor the Arrow stream is acceptable.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "413", description = "Problem too-large: the JSON form would have more values than its "
            + "limit (ask for application/vnd.apache.arrow.stream, or for one subdomain), or the field more values "
            + "than one response may carry.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "500", description = "Problem internal-error: unexpected server error, such as stored "
            + "values that cannot be read or a stored function that cannot be evaluated.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "503", description = "Problem service-unavailable: simulation storage did not answer "
            + "in time or is busy, or the server is reading too much data now. Retry after the Retry-After header's "
            + "seconds.",
            headers = @Header(name = "Retry-After", description = "Seconds to wait before retrying.",
                    schema = @Schema(type = SchemaType.INTEGER)),
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    public RestResponse<FieldValues> getFieldDataFieldValues(
            @PathParam(FIELD_DATA_ID) String fieldDataId,
            @Parameter(required = true, description = "The variable, as the field data's info lists it (variables[].name).",
                    example = "channel0")
            @QueryParam(FieldValuesMapper.VARIABLE_PARAM) String variable,
            @Parameter(required = true, description = "The saved time: an index into the field data's info.times, from 0.",
                    schema = @Schema(type = SchemaType.INTEGER, minimum = "0"), example = "0")
            @QueryParam(FieldValuesMapper.TIME_INDEX_PARAM) String timeIndex,
            @Parameter(description = "Only the elements of this compartment (a volume variable) or membrane (a "
                    + "membrane variable), as the mesh names them; omit it for the whole mesh.", example = "cyt")
            @QueryParam(FieldValuesMapper.SUBDOMAIN_PARAM) String subdomain,
            @Parameter(description = "The ETag of a copy the caller already has; 304 if the values have not changed "
                    + "since.", example = "\"51be0f9a2c7d4e18\"")
            @HeaderParam(HttpHeaders.IF_NONE_MATCH) String ifNoneMatch,
            @Context HttpHeaders headers) throws DataAccessException {
        BulkRepresentations.Form form = representations.negotiate(headers);
        ResolvedDataset dataset = resolve(fieldDataId,
                // every occurrence, not only the first the annotated parameters receive: a repeated one is refused
                FieldValuesMapper.validateQuery(routingContext.queryParam(FieldValuesMapper.VARIABLE_PARAM),
                        routingContext.queryParam(FieldValuesMapper.TIME_INDEX_PARAM),
                        routingContext.queryParam(FieldValuesMapper.SUBDOMAIN_PARAM)));
        return FieldValuesResource.values(store, routingContext, dataset, variable, FieldValuesMapper.timeIndexOf(timeIndex),
                subdomain, form, headers);
    }

    // ------------------------------------------------------------------ E2: the caller's own functions (3D viewer data)

    @POST
    @Path("/field-values/query")
    @Consumes(MediaType.APPLICATION_JSON)
    @Produces({MediaType.APPLICATION_JSON, ArrowStream.MEDIA_TYPE})
    @SecurityRequirementsSet(@SecurityRequirement(name = "openId"))
    @SecurityRequirementsSet
    @Operation(operationId = "queryFieldDataFieldValues", summary = "Get the values of one field data variable at one "
            + "saved time, with functions of the caller's own",
            description = "Returns what getFieldDataFieldValues returns, for a variable that may also be one of the "
                    + "functions the body defines, exactly as queryFieldValues does for a job's results "
                    + "(docs/api-v2-3d-viewer-data-design.md §4 E2): the same body, limits and evaluation. " + ACCESS
                    + " A POST is not cached: the response carries the valuesVersion but no ETag.")
    @Parameter(name = FIELD_DATA_ID, description = "The field data set.",
            schema = @Schema(type = SchemaType.STRING, example = "301234568"))
    @org.eclipse.microprofile.openapi.annotations.parameters.RequestBody(required = true,
            content = @Content(mediaType = MediaType.APPLICATION_JSON,
                    schema = @Schema(implementation = org.vcell.api.dto.data.FieldValuesQuery.class)))
    @APIResponse(responseCode = "200", description = "The values.",
            headers = @Header(name = HttpHeaders.CACHE_CONTROL, description = "private, no-cache.",
                    schema = @Schema(type = SchemaType.STRING)),
            content = {
                    @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = FieldValues.class)),
                    @Content(mediaType = ArrowStream.MEDIA_TYPE, schema = @Schema(type = SchemaType.STRING, format = "binary"))})
    @APIResponse(responseCode = "400", description = "Problem bad-request: the body is not JSON of this shape. Problem "
            + "validation-failed: as for queryFieldValues; and the field data id is not a number (code invalid-id).",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "401", description = "Problem not-authenticated: as for the field data's info.",
            headers = @Header(name = "WWW-Authenticate", description = "Bearer", schema = @Schema(type = SchemaType.STRING)),
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "403", description = "Problem forbidden: as for the field data's info.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "404", description = "Problem not-found: no such field data, or not field data the "
            + "caller can read. Problem no-results: the field data's files are missing.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "406", description = "Problem about:blank: neither JSON nor the Arrow stream is acceptable.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "411", description = "Problem about:blank: the request has no Content-Length (a chunked "
            + "body); send the body with its length.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "413", description = FieldValuesResource.QUERY_TOO_LARGE_SIGNED_IN,
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "415", description = "Problem about:blank: the body is not application/json.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "500", description = "Problem internal-error: unexpected server error, such as stored "
            + "values that cannot be read.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "503", description = "Problem service-unavailable: simulation storage did not answer "
            + "in time or is busy, or the server is reading too much data now. Retry after the Retry-After header's "
            + "seconds.",
            headers = @Header(name = "Retry-After", description = "Seconds to wait before retrying.",
                    schema = @Schema(type = SchemaType.INTEGER)),
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    public RestResponse<FieldValues> queryFieldDataFieldValues(
            @PathParam(FIELD_DATA_ID) String fieldDataId,
            org.vcell.api.dto.data.FieldValuesQuery query,
            @Context HttpHeaders headers) throws DataAccessException {
        BulkRepresentations.Form form = representations.negotiate(headers);
        long bodyBytes = routingContext.request().bytesRead();
        if (bodyBytes > org.vcell.api.mapping.data.ClientFunctions.MAX_BODY_BYTES) {
            throw TimeSeriesResource.requestTooLarge(
                    List.of(org.vcell.api.mapping.data.ClientFunctions.bodyTooLarge(bodyBytes)));
        }
        List<FieldError> errors = org.vcell.api.mapping.data.ClientFunctions.validateQuery(query);
        ResolvedDataset dataset = resolve(fieldDataId, errors);
        FieldRead read = FieldValuesResource.held(routingContext, () -> store.fieldValuesQuery(dataset, query, form));
        return FieldValuesResource.answer(routingContext, read, form, false);
    }

    // ------------------------------------------------------------------ time series (docs/api-v2-time-series-design.md §3)

    @POST
    @Path("/time-series/query")
    @Consumes(MediaType.APPLICATION_JSON)
    @Produces({MediaType.APPLICATION_JSON, ArrowStream.MEDIA_TYPE})
    @SecurityRequirementsSet(@SecurityRequirement(name = "openId"))
    @SecurityRequirementsSet
    @Operation(operationId = "queryFieldDataTimeSeries",
            extensions = @Extension(name = Transitional.EXTENSION, value = "true", parseValue = true),
            summary = "Get the values of field data at element indexes over saved times",
            description = Transitional.PORT_OF + "RPC D16 `getTimeSeriesValues` (field data)" + Transitional.NOT_FINAL
                    + TimeSeriesResource.TIME_SERIES_DESCRIPTION + " As for a job's results; " + ACCESS)
    @Parameter(name = FIELD_DATA_ID, description = "The field data set.",
            schema = @Schema(type = SchemaType.STRING, example = "301234568"))
    @org.eclipse.microprofile.openapi.annotations.parameters.RequestBody(required = true,
            content = @Content(mediaType = MediaType.APPLICATION_JSON,
                    schema = @Schema(implementation = org.vcell.api.dto.data.TimeSeriesQuery.class)))
    @APIResponse(responseCode = "200", description = "The answer.",
            headers = @Header(name = HttpHeaders.CACHE_CONTROL, description = "private, no-cache.",
                    schema = @Schema(type = SchemaType.STRING)),
            content = {
                    @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = org.vcell.api.dto.data.TimeSeries.class)),
                    @Content(mediaType = ArrowStream.MEDIA_TYPE, schema = @Schema(type = SchemaType.STRING, format = "binary"))})
    @APIResponse(responseCode = "400", description = TimeSeriesResource.BAD_REQUEST + " The field data id is not a "
            + "number (code invalid-id).",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "401", description = "Problem not-authenticated: as for the field data's info.",
            headers = @Header(name = "WWW-Authenticate", description = "Bearer", schema = @Schema(type = SchemaType.STRING)),
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "403", description = "Problem forbidden: as for the field data's info.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "404", description = "Problem not-found: no such field data, not field data the caller "
            + "can read, or no mesh of that meshId. Problem no-results: the field data's files are missing.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "406", description = "Problem about:blank: no representation offered is acceptable.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "411", description = "Problem about:blank: the request has no Content-Length (a chunked "
            + "body); send the body with its length.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "413", description = TimeSeriesResource.TOO_LARGE,
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "415", description = "Problem about:blank: the body is not application/json.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "500", description = "Problem internal-error: unexpected server error, such as stored "
            + "values that cannot be read.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "503", description = VtuResource.UNAVAILABLE,
            headers = @Header(name = "Retry-After", description = "Seconds to wait before retrying.",
                    schema = @Schema(type = SchemaType.INTEGER)),
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    public RestResponse<org.vcell.api.dto.data.TimeSeries> queryFieldDataTimeSeries(
            @PathParam(FIELD_DATA_ID) String fieldDataId,
            org.vcell.api.dto.data.TimeSeriesQuery query,
            @Context HttpHeaders headers) throws DataAccessException {
        BulkRepresentations.Form form = representations.negotiate(headers);
        List<FieldError> errors = TimeSeriesResource.checked(routingContext, timeSeriesBodyMaxBytes,
                org.vcell.api.mapping.data.TimeSeriesMapper.validateQuery(query));
        ResolvedDataset dataset = resolve(fieldDataId, errors);
        HeldRead<org.vcell.api.dto.data.TimeSeries> read = FenicsBundleResource.held(routingContext,
                () -> store.timeSeries(dataset, query, form));
        return FenicsBundleResource.answer(routingContext, read, form, x -> org.vcell.api.mapping.data.TimeSeriesMapper.toArrow(x, ArrowStream.DEFAULT_BATCH_VALUES), x -> x);
    }

    @POST
    @Path("/region-statistics/query")
    @Consumes(MediaType.APPLICATION_JSON)
    @Produces({MediaType.APPLICATION_JSON, ArrowStream.MEDIA_TYPE})
    @SecurityRequirementsSet(@SecurityRequirement(name = "openId"))
    @SecurityRequirementsSet
    @Operation(operationId = "queryFieldDataRegionStatistics",
            extensions = @Extension(name = Transitional.EXTENSION, value = "true", parseValue = true),
            summary = "Get statistics of field data element regions over saved times",
            description = Transitional.PORT_OF + "RPC D16 `getTimeSeriesValues` (field data region statistics)" + Transitional.NOT_FINAL
                    + TimeSeriesResource.REGION_STATISTICS_DESCRIPTION + " As for a job's results; " + ACCESS)
    @Parameter(name = FIELD_DATA_ID, description = "The field data set.",
            schema = @Schema(type = SchemaType.STRING, example = "301234568"))
    @org.eclipse.microprofile.openapi.annotations.parameters.RequestBody(required = true,
            content = @Content(mediaType = MediaType.APPLICATION_JSON,
                    schema = @Schema(implementation = org.vcell.api.dto.data.RegionStatisticsQuery.class)))
    @APIResponse(responseCode = "200", description = "The answer.",
            headers = @Header(name = HttpHeaders.CACHE_CONTROL, description = "private, no-cache.",
                    schema = @Schema(type = SchemaType.STRING)),
            content = {
                    @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = org.vcell.api.dto.data.RegionStatistics.class)),
                    @Content(mediaType = ArrowStream.MEDIA_TYPE, schema = @Schema(type = SchemaType.STRING, format = "binary"))})
    @APIResponse(responseCode = "400", description = TimeSeriesResource.BAD_REQUEST + " The field data id is not a "
            + "number (code invalid-id).",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "401", description = "Problem not-authenticated: as for the field data's info.",
            headers = @Header(name = "WWW-Authenticate", description = "Bearer", schema = @Schema(type = SchemaType.STRING)),
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "403", description = "Problem forbidden: as for the field data's info.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "404", description = "Problem not-found: no such field data, not field data the caller "
            + "can read, or no mesh of that meshId. Problem no-results: the field data's files are missing.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "406", description = "Problem about:blank: no representation offered is acceptable.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "411", description = "Problem about:blank: the request has no Content-Length (a chunked "
            + "body); send the body with its length.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "413", description = TimeSeriesResource.TOO_LARGE,
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "415", description = "Problem about:blank: the body is not application/json.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "500", description = "Problem internal-error: unexpected server error, such as stored "
            + "values that cannot be read.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "503", description = VtuResource.UNAVAILABLE,
            headers = @Header(name = "Retry-After", description = "Seconds to wait before retrying.",
                    schema = @Schema(type = SchemaType.INTEGER)),
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    public RestResponse<org.vcell.api.dto.data.RegionStatistics> queryFieldDataRegionStatistics(
            @PathParam(FIELD_DATA_ID) String fieldDataId,
            org.vcell.api.dto.data.RegionStatisticsQuery query,
            @Context HttpHeaders headers) throws DataAccessException {
        BulkRepresentations.Form form = representations.negotiate(headers);
        List<FieldError> errors = TimeSeriesResource.checked(routingContext, timeSeriesBodyMaxBytes,
                org.vcell.api.mapping.data.TimeSeriesMapper.validateQuery(query));
        ResolvedDataset dataset = resolve(fieldDataId, errors);
        HeldRead<org.vcell.api.dto.data.RegionStatistics> read = FenicsBundleResource.held(routingContext,
                () -> store.regionStatistics(dataset, query, form));
        return FenicsBundleResource.answer(routingContext, read, form, x -> org.vcell.api.mapping.data.TimeSeriesMapper.toArrow(x, ArrowStream.DEFAULT_BATCH_VALUES), x -> x);
    }

    @POST
    @Path("/line-scan/query")
    @Consumes(MediaType.APPLICATION_JSON)
    @Produces(MediaType.APPLICATION_JSON)
    @SecurityRequirementsSet(@SecurityRequirement(name = "openId"))
    @SecurityRequirementsSet
    @Operation(operationId = "queryFieldDataLineScan",
            extensions = @Extension(name = Transitional.EXTENSION, value = "true", parseValue = true),
            summary = "Get the values of field data along a sampled curve at one saved time",
            description = Transitional.PORT_OF + "RPC D4 `getLineScan` (field data)" + Transitional.NOT_FINAL
                    + TimeSeriesResource.LINE_SCAN_DESCRIPTION + " As for a job's results; " + ACCESS)
    @Parameter(name = FIELD_DATA_ID, description = "The field data set.",
            schema = @Schema(type = SchemaType.STRING, example = "301234568"))
    @org.eclipse.microprofile.openapi.annotations.parameters.RequestBody(required = true,
            content = @Content(mediaType = MediaType.APPLICATION_JSON,
                    schema = @Schema(implementation = org.vcell.api.dto.data.LineScanQuery.class)))
    @APIResponse(responseCode = "200", description = "The answer.",
            headers = @Header(name = HttpHeaders.CACHE_CONTROL, description = "private, no-cache.",
                    schema = @Schema(type = SchemaType.STRING)),
            content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = org.vcell.api.dto.data.LineScan.class)))
    @APIResponse(responseCode = "400", description = TimeSeriesResource.BAD_REQUEST + " The field data id is not a "
            + "number (code invalid-id).",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "401", description = "Problem not-authenticated: as for the field data's info.",
            headers = @Header(name = "WWW-Authenticate", description = "Bearer", schema = @Schema(type = SchemaType.STRING)),
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "403", description = "Problem forbidden: as for the field data's info.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "404", description = "Problem not-found: no such field data, not field data the caller "
            + "can read, or no mesh of that meshId. Problem no-results: the field data's files are missing.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "406", description = "Problem about:blank: no representation offered is acceptable.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "411", description = "Problem about:blank: the request has no Content-Length (a chunked "
            + "body); send the body with its length.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "413", description = TimeSeriesResource.TOO_LARGE,
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "415", description = "Problem about:blank: the body is not application/json.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "500", description = "Problem internal-error: unexpected server error, such as stored "
            + "values that cannot be read.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "503", description = VtuResource.UNAVAILABLE,
            headers = @Header(name = "Retry-After", description = "Seconds to wait before retrying.",
                    schema = @Schema(type = SchemaType.INTEGER)),
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    public RestResponse<org.vcell.api.dto.data.LineScan> queryFieldDataLineScan(
            @PathParam(FIELD_DATA_ID) String fieldDataId,
            org.vcell.api.dto.data.LineScanQuery query) throws DataAccessException {
        List<FieldError> errors = TimeSeriesResource.checked(routingContext, timeSeriesBodyMaxBytes,
                org.vcell.api.mapping.data.LineScanMapper.validateQuery(query));
        ResolvedDataset dataset = resolve(fieldDataId, errors);
        HeldRead<org.vcell.api.dto.data.LineScan> read = FenicsBundleResource.held(routingContext,
                () -> store.lineScan(dataset, query));
        return FenicsBundleResource.answer(routingContext, read, BulkRepresentations.Form.JSON, null, x -> x);
    }

    // ------------------------------------------------------------------ shared

    /**
     * The anonymous switch, the path's id and the request's other {@code errors}, then resolution (access and the
     * field data's row, from the database, before any storage read).
     */
    private ResolvedDataset resolve(String fieldDataId, List<FieldError> errors) throws DataAccessException {
        User caller = callers.optionalLinkedUser(securityIdentity);
        if (caller == null && !anonymousReads) {
            throw new SignInRequiredException(
                    "Sign in with a login linked to a VCell account to read field data on this server.");
        }
        List<FieldError> idErrors = SimulationIds.validate(FIELD_DATA_ID, fieldDataId);
        if (!idErrors.isEmpty()) {
            throw new ProblemException(ProblemType.VALIDATION_FAILED, "An id in the path is not valid.", idErrors);
        }
        if (!errors.isEmpty()) {
            throw TimeSeriesResource.validationFailed(errors);
        }
        return store.resolveFieldData(caller, new KeyValue(fieldDataId));
    }
}
