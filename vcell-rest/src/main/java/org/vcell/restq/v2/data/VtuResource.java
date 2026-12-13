package org.vcell.restq.v2.data;

import java.sql.SQLException;
import java.util.List;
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
import org.vcell.api.dto.data.VtuFieldValues;
import org.vcell.api.dto.data.VtuMeshes;
import org.vcell.api.dto.data.VtuVariables;
import org.vcell.api.dto.problem.FieldError;
import org.vcell.api.dto.problem.Problem;
import org.vcell.api.dto.problem.ProblemType;
import org.vcell.api.mapping.arrow.ArrowStream;
import org.vcell.api.mapping.data.FieldValuesMapper;
import org.vcell.api.mapping.data.VtuMapper;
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
 * The VTU meshes of Chombo and moving boundary results, as thin v2 for the desktop's 3D viewer
 * (docs/api-v2-3d-viewer-data-design.md §4 V1-V3; build step 4): {@code GET …/vtu/variables} (RPC
 * {@code getVtuVarInfos}, D23), {@code GET …/vtu/meshes?timeIndex=} (RPC {@code getEmptyVtuMeshFiles}, D21) and
 * {@code GET …/vtu/field-values?variable=&domain=&timeIndex=} (RPC {@code getVtuMeshData}, D22). The work is
 * {@link VtuReader}'s, on the data area's storage workers.
 *
 * <p><b>Access, caching and memory</b> are {@link FieldValuesResource}'s: the same resolution before any storage read,
 * the anonymous switch (DM-22), {@code Cache-Control: private, no-cache} and {@code Vary}; an {@code If-None-Match}
 * revalidated from {@code stat}s after the checks that the answer is served, {@code *} through the read path; the
 * reservation's release registered on the response's end before the read; the write deadline closing the connection.
 */
@Path(ApiV2.PATH + "/data/simulations/{simulationId}/jobs/{jobIndex}/vtu")
@Tag(name = ApiV2.TAG_SIMULATION_DATA, description = ApiV2.TAG_SIMULATION_DATA_DESCRIPTION)
@PermitAll
public class VtuResource {

    private static final Logger lg = LogManager.getLogger(VtuResource.class);

    private static final String PROBLEM = Problem.MEDIA_TYPE;

    static final String UNAUTHENTICATED = "Problem not-authenticated: a token was sent but is invalid or expired, or "
            + "this server does not allow anonymous data reads and the caller is anonymous or its login has no linked "
            + "VCell account.";

    static final String FORBIDDEN = "Problem forbidden: a token was sent for a login linked to more than one VCell "
            + "account.";

    static final String NOT_FOUND = "Problem not-found: no such simulation, not one the caller can read, or no such job "
            + "index. " + DatasetInfoResource.NO_RESULTS;

    static final String UNAVAILABLE = "Problem service-unavailable: simulation storage did not answer in time or is "
            + "busy, or the server is reading too much data now. Retry after the Retry-After header's seconds.";

    static final String FORMATS = "Only results with VTU meshes, as the dataset's info.outputs.vtu says: Chombo "
            + "results saved in Chombo's format, and moving boundary results (finite volume results have the mesh "
            + "endpoints instead, and Chombo results saved only in VCell's format the field values and the Chombo mesh "
            + "file); others are 400 unsupported-format.";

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

    // ------------------------------------------------------------------ V1

    @GET
    @Path("variables")
    @Produces(MediaType.APPLICATION_JSON)
    @SecurityRequirementsSet(@SecurityRequirement(name = "openId"))
    @SecurityRequirementsSet
    @Operation(operationId = "getVtuVariables",
            extensions = @Extension(name = Transitional.EXTENSION, value = "true", parseValue = true),
            summary = "Get the variables of a job's VTU meshes",
            description = Transitional.PORT_OF + "RPC D23 `getVtuVarInfos`" + Transitional.NOT_FINAL
                    + "Returns the variables of the VTU meshes of a job's results, as the desktop's 3D viewer lists "
                    + "them: each named by its name and VTU domain, with the kind of domain, whether its values are on "
                    + "cells or points, and whether it is a quantity of the mesh itself. " + FORMATS + " Readable by "
                    + "whoever can read the dataset's info. The ETag depends on the results' version; send it back in "
                    + "If-None-Match to get 304 while they have not changed.")
    @Parameter(name = "simulationId", description = "The simulation.",
            schema = @Schema(type = SchemaType.STRING, example = "301234567"))
    @Parameter(name = SimulationIds.JOB_INDEX, description = "The job's index, from 0: its parameter scan point.",
            schema = @Schema(type = SchemaType.STRING, example = "0"))
    @APIResponse(responseCode = "200", description = "The variables.",
            headers = {
                    @Header(name = HttpHeaders.ETAG, description = "The variables' version, quoted.",
                            schema = @Schema(type = SchemaType.STRING)),
                    @Header(name = HttpHeaders.CACHE_CONTROL, description = "private, no-cache: revalidate before reuse.",
                            schema = @Schema(type = SchemaType.STRING))},
            content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = VtuVariables.class)))
    @APIResponse(responseCode = "304", description = "Not modified: If-None-Match names the variables' current version.",
            headers = {
                    @Header(name = HttpHeaders.ETAG, description = "The variables' version, quoted.",
                            schema = @Schema(type = SchemaType.STRING)),
                    @Header(name = HttpHeaders.CACHE_CONTROL, description = "private, no-cache: revalidate before reuse.",
                            schema = @Schema(type = SchemaType.STRING))})
    @APIResponse(responseCode = "400", description = "Problem validation-failed: an id in the path is not valid (code "
            + "invalid-id); the results have no VTU meshes (info.outputs.vtu is false; code unsupported-format).",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "401", description = UNAUTHENTICATED,
            headers = @Header(name = "WWW-Authenticate", description = "Bearer", schema = @Schema(type = SchemaType.STRING)),
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "403", description = FORBIDDEN,
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "404", description = NOT_FOUND,
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "500", description = "Problem internal-error: unexpected server error, such as results "
            + "that cannot be read.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "503", description = UNAVAILABLE,
            headers = @Header(name = "Retry-After", description = "Seconds to wait before retrying.",
                    schema = @Schema(type = SchemaType.INTEGER)),
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    public RestResponse<VtuVariables> getVtuVariables(
            @PathParam("simulationId") String simulationId,
            @PathParam(SimulationIds.JOB_INDEX) String jobIndex,
            @Parameter(description = "The ETag of a copy the caller already has; 304 if the variables have not changed "
                    + "since.", example = "\"51be0f9a2c7d4e18\"")
            @HeaderParam(HttpHeaders.IF_NONE_MATCH) String ifNoneMatch,
            @Context HttpHeaders headers) throws DataAccessException, SQLException {
        ResolvedDataset dataset = resolve(simulationId, jobIndex, List.of());
        if (MeshResource.hasConditions(headers) && !MeshResource.hasStar(headers)) {
            String version = store.vtuVariablesVersion(dataset);
            if (MeshResource.conditionsMatch(headers, version)) {
                return MeshResource.notModified(version);
            }
        }
        VtuVariables variables = store.vtuVariables(dataset);
        String version = variablesTag(variables);
        if (MeshResource.hasStar(headers)) {
            return MeshResource.notModified(version);
        }
        return RestResponse.ResponseBuilder.ok(variables, MediaType.APPLICATION_JSON_TYPE).tag(new EntityTag(version))
                .header(HttpHeaders.CACHE_CONTROL, DatasetInfoResource.CACHE_CONTROL)
                .header(HttpHeaders.VARY, MeshResource.VARY).build();
    }

    /** V1's {@code ETag}: the version {@link VtuReader} hashes from the results' version. */
    private static String variablesTag(VtuVariables variables) {
        return VtuReader.variablesTag(variables.resultsVersion());
    }

    // ------------------------------------------------------------------ V2

    @GET
    @Path("meshes")
    @Produces({MediaType.APPLICATION_JSON, ArrowStream.MEDIA_TYPE})
    @SecurityRequirementsSet(@SecurityRequirement(name = "openId"))
    @SecurityRequirementsSet
    @Operation(operationId = "getVtuMeshes",
            extensions = @Extension(name = Transitional.EXTENSION, value = "true", parseValue = true),
            summary = "Get a job's VTU meshes at one saved time",
            description = Transitional.PORT_OF + "RPC D21 `getEmptyVtuMeshFiles`" + Transitional.NOT_FINAL
                    + "Returns the VTU meshes of one saved time of a job's results, one per VTU domain, as the "
                    + "desktop's 3D viewer reads them: as an Arrow IPC stream (Accept: application/vnd.apache.arrow.stream; "
                    + "one row per domain, with columns 'domain' (string), 'time' (float64) and 'content' (binary, the "
                    + "VTU file's bytes unchanged); the schema metadata carries vcell.timeIndex, vcell.meshVersion and "
                    + "vcell.rowCount, which a reader must check) or as JSON (the files in base64), up to the JSON limit "
                    + "of bytes (413 above it). Chombo results have one mesh, at time index 0; moving "
                    + "boundary results one per saved time. The server writes the VTU files on first use, into its own "
                    + "scratch space, never into the results. " + FORMATS + " Readable by whoever can read the dataset's "
                    + "info. The ETag depends on the meshVersion and the representation; send it back in If-None-Match to "
                    + "get 304 while the mesh has not changed.")
    @Parameter(name = "simulationId", description = "The simulation.",
            schema = @Schema(type = SchemaType.STRING, example = "301234567"))
    @Parameter(name = SimulationIds.JOB_INDEX, description = "The job's index, from 0: its parameter scan point.",
            schema = @Schema(type = SchemaType.STRING, example = "0"))
    @APIResponse(responseCode = "200", description = "The meshes.",
            headers = {
                    @Header(name = HttpHeaders.ETAG, description = "The meshes' version (meshVersion), quoted.",
                            schema = @Schema(type = SchemaType.STRING)),
                    @Header(name = HttpHeaders.CACHE_CONTROL, description = "private, no-cache: revalidate before reuse.",
                            schema = @Schema(type = SchemaType.STRING))},
            content = {
                    @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = VtuMeshes.class)),
                    @Content(mediaType = ArrowStream.MEDIA_TYPE, schema = @Schema(type = SchemaType.STRING, format = "binary"))})
    @APIResponse(responseCode = "304", description = "Not modified: If-None-Match names the meshes' current version.",
            headers = {
                    @Header(name = HttpHeaders.ETAG, description = "The meshes' version (meshVersion), quoted.",
                            schema = @Schema(type = SchemaType.STRING)),
                    @Header(name = HttpHeaders.CACHE_CONTROL, description = "private, no-cache: revalidate before reuse.",
                            schema = @Schema(type = SchemaType.STRING))})
    @APIResponse(responseCode = "400", description = "Problem validation-failed: an id in the path is not valid (code "
            + "invalid-id); timeIndex is missing (code required); timeIndex is not a whole number, or is sent more "
            + "than once (code invalid-value); timeIndex is not an index into the dataset's times, or is not 0 for "
            + "Chombo results (code out-of-range); the results have no VTU meshes (info.outputs.vtu is "
            + "false; code unsupported-format).",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "401", description = UNAUTHENTICATED,
            headers = @Header(name = "WWW-Authenticate", description = "Bearer", schema = @Schema(type = SchemaType.STRING)),
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "403", description = FORBIDDEN,
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "404", description = NOT_FOUND,
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "406", description = "Problem about:blank: neither JSON nor the Arrow stream is acceptable.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "413", description = "Problem too-large: the JSON form would carry more bytes than its "
            + "limit (ask for application/vnd.apache.arrow.stream), or the meshes are larger than one response may carry."
            + DataShare.ANONYMOUS_TOO_LARGE_DESCRIPTION,
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "500", description = "Problem internal-error: unexpected server error, such as results "
            + "whose VTU meshes cannot be written.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "503", description = UNAVAILABLE,
            headers = @Header(name = "Retry-After", description = "Seconds to wait before retrying.",
                    schema = @Schema(type = SchemaType.INTEGER)),
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    public RestResponse<VtuMeshes> getVtuMeshes(
            @PathParam("simulationId") String simulationId,
            @PathParam(SimulationIds.JOB_INDEX) String jobIndex,
            @Parameter(required = true, description = "The saved time: an index into the dataset's info.times, from 0 "
                    + "(only 0 for Chombo results).", schema = @Schema(type = SchemaType.INTEGER, minimum = "0"), example = "0")
            @QueryParam(VtuMapper.TIME_INDEX_PARAM) String timeIndex,
            @Parameter(description = "The ETag of a copy the caller already has; 304 if the meshes have not changed "
                    + "since.", example = "\"51be0f9a2c7d4e18\"")
            @HeaderParam(HttpHeaders.IF_NONE_MATCH) String ifNoneMatch,
            @Context HttpHeaders headers) throws DataAccessException, SQLException {
        BulkRepresentations.Form form = representations.negotiate(headers);
        ResolvedDataset dataset = resolve(simulationId, jobIndex,
                VtuMapper.validateMeshesQuery(routingContext.queryParam(VtuMapper.TIME_INDEX_PARAM)));
        int index = FieldValuesMapper.timeIndexOf(timeIndex);
        if (MeshResource.hasConditions(headers) && !MeshResource.hasStar(headers)) {
            String version = meshesTag(store.vtuMeshesVersion(dataset, index), form);
            if (MeshResource.conditionsMatch(headers, version)) {
                return MeshResource.notModified(version);
            }
        }
        HttpServerResponse response = routingContext.response();
        AtomicReference<VtuMeshRead> held = new AtomicReference<>();
        routingContext.addEndHandler(ended -> {
            VtuMeshRead r = held.get();
            if (r != null) {
                r.close();
            }
        });
        VtuMeshRead read = store.vtuMeshes(dataset, index, form);
        held.set(read);
        if (response.ended() || response.closed()) {
            read.close();
        }
        if (MeshResource.hasStar(headers)) {
            read.close();
            return MeshResource.notModified(meshesTag(read.meshVersion(), form));
        }
        try {
            read.onWriteDeadline(() -> reset(response));
            Object entity = form == BulkRepresentations.Form.ARROW ? read.toArrow() : read.toDto();
            MediaType type = form == BulkRepresentations.Form.ARROW ? BulkRepresentations.ARROW : MediaType.APPLICATION_JSON_TYPE;
            // the ETag names the representation too: one URL, two forms
            return MeshResource.typed(RestResponse.ResponseBuilder.ok(entity, type)
                    .tag(new EntityTag(meshesTag(read.meshVersion(), form)))
                    .header(HttpHeaders.CACHE_CONTROL, DatasetInfoResource.CACHE_CONTROL)
                    .header(HttpHeaders.VARY, MeshResource.VARY).build());
        } catch (RuntimeException | Error e) {
            read.close();
            throw e;
        }
    }

    /** V2's {@code ETag}: the meshVersion and the representation. */
    static String meshesTag(String meshVersion, BulkRepresentations.Form form) {
        return form == BulkRepresentations.Form.ARROW ? meshVersion : VtuReader.hash(meshVersion, form.name());
    }

    // ------------------------------------------------------------------ V3

    @GET
    @Path("field-values")
    @Produces({MediaType.APPLICATION_JSON, ArrowStream.MEDIA_TYPE})
    @SecurityRequirementsSet(@SecurityRequirement(name = "openId"))
    @SecurityRequirementsSet
    @Operation(operationId = "getVtuFieldValues",
            extensions = @Extension(name = Transitional.EXTENSION, value = "true", parseValue = true),
            summary = "Get the values of one VTU variable at one saved time",
            description = Transitional.PORT_OF + "RPC D22 `getVtuMeshData`" + Transitional.NOT_FINAL
                    + "Returns the values of one variable of a job's VTU meshes at one saved time, one per cell (or "
                    + "point) of the variable's VTU mesh, in the mesh's order, as the desktop's 3D viewer reads them. The "
                    + "variable is named by its name and domain, as getVtuVariables lists it; functions stored with the "
                    + "results are evaluated on the server. A value is missing (null in JSON, a cleared validity bit in "
                    + "Arrow) where the results stored none. As an Arrow IPC stream (one float64 column 'value'; the "
                    + "schema metadata carries vcell.variable, vcell.domain, vcell.timeIndex, vcell.time, "
                    + "vcell.valuesVersion and vcell.rowCount, which a reader must check) or as JSON, up to the JSON limit "
                    + "of values (413 above it). " + FORMATS + " Readable by whoever can read the dataset's info. The "
                    + "ETag is the valuesVersion, which also depends on the representation; send it back in "
                    + "If-None-Match to get 304 while the values have not changed.")
    @Parameter(name = "simulationId", description = "The simulation.",
            schema = @Schema(type = SchemaType.STRING, example = "301234567"))
    @Parameter(name = SimulationIds.JOB_INDEX, description = "The job's index, from 0: its parameter scan point.",
            schema = @Schema(type = SchemaType.STRING, example = "0"))
    @APIResponse(responseCode = "200", description = "The values.",
            headers = {
                    @Header(name = HttpHeaders.ETAG, description = "The values' version (valuesVersion), quoted.",
                            schema = @Schema(type = SchemaType.STRING)),
                    @Header(name = HttpHeaders.CACHE_CONTROL, description = "private, no-cache: revalidate before reuse.",
                            schema = @Schema(type = SchemaType.STRING))},
            content = {
                    @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = VtuFieldValues.class)),
                    @Content(mediaType = ArrowStream.MEDIA_TYPE, schema = @Schema(type = SchemaType.STRING, format = "binary"))})
    @APIResponse(responseCode = "304", description = "Not modified: If-None-Match names the values' current version.",
            headers = {
                    @Header(name = HttpHeaders.ETAG, description = "The values' version (valuesVersion), quoted.",
                            schema = @Schema(type = SchemaType.STRING)),
                    @Header(name = HttpHeaders.CACHE_CONTROL, description = "private, no-cache: revalidate before reuse.",
                            schema = @Schema(type = SchemaType.STRING))})
    @APIResponse(responseCode = "400", description = "Problem validation-failed: an id in the path is not valid (code "
            + "invalid-id); variable, domain or timeIndex is missing (code required); timeIndex is not a whole number, "
            + "or a parameter is sent more than once (code invalid-value); timeIndex is not an index into the dataset's "
            + "times (code out-of-range); getVtuVariables lists no such variable in that domain (code unknown-name); "
            + "the results have no VTU values of the variable (code unsupported-variable); the results have no VTU meshes "
            + "(info.outputs.vtu is false; code unsupported-format).",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "401", description = UNAUTHENTICATED,
            headers = @Header(name = "WWW-Authenticate", description = "Bearer", schema = @Schema(type = SchemaType.STRING)),
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "403", description = FORBIDDEN,
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "404", description = NOT_FOUND,
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "406", description = "Problem about:blank: neither JSON nor the Arrow stream is acceptable.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "413", description = "Problem too-large: the JSON form would have more values than its "
            + "limit (ask for application/vnd.apache.arrow.stream), or the variable more values than one response may "
            + "carry." + DataShare.ANONYMOUS_TOO_LARGE_DESCRIPTION,
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "500", description = "Problem internal-error: unexpected server error, such as values "
            + "that cannot be read or a stored function that cannot be evaluated.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "503", description = UNAVAILABLE,
            headers = @Header(name = "Retry-After", description = "Seconds to wait before retrying.",
                    schema = @Schema(type = SchemaType.INTEGER)),
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    public RestResponse<VtuFieldValues> getVtuFieldValues(
            @PathParam("simulationId") String simulationId,
            @PathParam(SimulationIds.JOB_INDEX) String jobIndex,
            @Parameter(required = true, description = "The variable's name, as getVtuVariables lists it.", example = "C_cyt")
            @QueryParam(VtuMapper.VARIABLE_PARAM) String variable,
            @Parameter(required = true, description = "The variable's VTU domain, as getVtuVariables lists it.",
                    example = "subdomain1")
            @QueryParam(VtuMapper.DOMAIN_PARAM) String domain,
            @Parameter(required = true, description = "The saved time: an index into the dataset's info.times, from 0.",
                    schema = @Schema(type = SchemaType.INTEGER, minimum = "0"), example = "0")
            @QueryParam(VtuMapper.TIME_INDEX_PARAM) String timeIndex,
            @Parameter(description = "The ETag of a copy the caller already has; 304 if the values have not changed "
                    + "since.", example = "\"51be0f9a2c7d4e18\"")
            @HeaderParam(HttpHeaders.IF_NONE_MATCH) String ifNoneMatch,
            @Context HttpHeaders headers) throws DataAccessException, SQLException {
        BulkRepresentations.Form form = representations.negotiate(headers);
        ResolvedDataset dataset = resolve(simulationId, jobIndex,
                VtuMapper.validateFieldQuery(routingContext.queryParam(VtuMapper.VARIABLE_PARAM),
                        routingContext.queryParam(VtuMapper.DOMAIN_PARAM),
                        routingContext.queryParam(VtuMapper.TIME_INDEX_PARAM)));
        int index = FieldValuesMapper.timeIndexOf(timeIndex);
        if (MeshResource.hasConditions(headers) && !MeshResource.hasStar(headers)) {
            String version = store.vtuFieldValuesVersion(dataset, variable, domain, index, form);
            if (MeshResource.conditionsMatch(headers, version)) {
                return MeshResource.notModified(version);
            }
        }
        HttpServerResponse response = routingContext.response();
        AtomicReference<VtuFieldRead> held = new AtomicReference<>();
        routingContext.addEndHandler(ended -> {
            VtuFieldRead r = held.get();
            if (r != null) {
                r.close();
            }
        });
        VtuFieldRead read = store.vtuFieldValues(dataset, variable, domain, index, form);
        held.set(read);
        if (response.ended() || response.closed()) {
            read.close();
        }
        if (MeshResource.hasStar(headers)) {
            read.close();
            return MeshResource.notModified(read.valuesVersion());
        }
        try {
            read.onWriteDeadline(() -> reset(response));
            Object entity;
            MediaType type;
            if (form == BulkRepresentations.Form.ARROW) {
                entity = read.toArrow();
                type = BulkRepresentations.ARROW;
            } else {
                entity = read.toDto();
                type = MediaType.APPLICATION_JSON_TYPE;
            }
            return MeshResource.typed(RestResponse.ResponseBuilder.ok(entity, type).tag(new EntityTag(read.valuesVersion()))
                    .header(HttpHeaders.CACHE_CONTROL, DatasetInfoResource.CACHE_CONTROL)
                    .header(HttpHeaders.VARY, MeshResource.VARY).build());
        } catch (RuntimeException | Error e) {
            read.close();
            throw e;
        }
    }

    // ------------------------------------------------------------------ shared

    static void reset(HttpServerResponse response) {
        try {
            response.reset();   // a stalled client: close its stream (HTTP/1.1: the connection)
        } catch (RuntimeException e) {
            lg.debug("closing a response past its write deadline: {}", e.getMessage());
        }
    }

    /**
     * The anonymous switch, the path's ids and the query's {@code errors}, then resolution (the database steps, before
     * any storage read), as {@code info} and the field values do.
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
}
