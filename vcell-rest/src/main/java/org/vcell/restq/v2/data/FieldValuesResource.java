package org.vcell.restq.v2.data;

import java.sql.SQLException;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import io.quarkus.security.identity.SecurityIdentity;
import io.vertx.core.http.HttpServerResponse;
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
import org.eclipse.microprofile.openapi.annotations.parameters.RequestBody;
import org.eclipse.microprofile.openapi.annotations.responses.APIResponse;
import org.eclipse.microprofile.openapi.annotations.security.SecurityRequirement;
import org.eclipse.microprofile.openapi.annotations.security.SecurityRequirementsSet;
import org.eclipse.microprofile.openapi.annotations.tags.Tag;
import org.jboss.resteasy.reactive.RestResponse;
import org.vcell.api.dto.data.FieldValues;
import org.vcell.api.dto.data.FieldValuesQuery;
import org.vcell.api.dto.problem.FieldError;
import org.vcell.api.dto.problem.Problem;
import org.vcell.api.dto.problem.ProblemType;
import org.vcell.api.mapping.arrow.ArrowStream;
import org.vcell.api.mapping.data.ClientFunctions;
import org.vcell.api.mapping.data.FieldValuesMapper;
import org.vcell.api.mapping.simulations.SimulationIds;
import org.vcell.restq.v2.ApiV2;
import org.vcell.restq.v2.arrow.BulkRepresentations;
import org.vcell.restq.v2.auth.Callers;
import org.vcell.restq.v2.problems.ProblemException;
import org.vcell.restq.v2.problems.SignInRequiredException;
import org.vcell.util.DataAccessException;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.User;

/**
 * The values of one stored variable or stored function at one saved time (docs/api-v2-field-values-mesh-design.md
 * §2.1 #7, §2.4; build step 6), {@code GET /api/v2/data/simulations/{simulationId}/jobs/{jobIndex}/field-values
 * ?variable=&timeIndex=[&subdomain=]}: as an Arrow IPC stream or JSON, chosen by {@code Accept} (FM-1, FM-2;
 * {@link BulkRepresentations}). The work is {@link SimulationDataStore}'s ({@link FieldReader}, build step 4).
 *
 * <p><b>Access</b> is exactly {@code info}'s and the mesh's ({@link DatasetInfoResource}, {@link MeshResource};
 * dataset-metadata design §2.5): the same resolution before any storage read, {@code 404 not-found} for a simulation
 * the caller cannot read, {@code 404 no-results} without touching storage, and the anonymous switch
 * {@code vcell.api.data.anonymous} (DM-22). A malformed request is {@code 400} before it is resolved.
 *
 * <p><b>Caching</b> (§5.2, DM-13): {@code Cache-Control: private, no-cache} and {@code Vary: Accept, Accept-Encoding}
 * on every answer; the {@code ETag} is the {@code valuesVersion}, which depends on that saved time's files, the
 * subdomain and the representation (FM-14). A matching {@code If-None-Match} is {@code 304} after the database steps,
 * the checks that the field is served (the dataset's cached info) and a few {@code stat}s, before any block is read.
 * {@code If-None-Match: *} takes the read path, so it is {@code 304} only for a field that exists.
 *
 * <p><b>Memory</b> (§4.3; build plan rows 4, 5 and 6): the response holds a reservation of
 * {@code vcell.api.data.inflight-bytes}. Its release is registered on the response's end <b>before</b> the read, and a
 * response that has already ended when the read returns (the client left during a slow read) is released at once,
 * because an end handler added after the response ended never runs. Both representations are released when the
 * response ends (the Arrow stream also releases it when written); the write deadline
 * ({@code vcell.api.data.write-timeout}) closes the connection of a response still being written.
 *
 * <p><b>Client functions</b> (§2.1 #8, FM-10, D-9; build step 7): {@code POST …/field-values/query} reads the same
 * field, where the variable may be one of the functions its body defines ({@link ClientFunctions}): the same access,
 * resolution, limits and reservation as the {@code GET}; the body checked before resolution (64 KB, 50 functions, each
 * expression parsed and its calls checked) and against the dataset and its mesh before any block is read. Not cached by
 * HTTP (§5.2): no {@code ETag}; the field cache keys a client function by the hash of the query's functions.
 */
@Path(ApiV2.PATH + "/data/simulations/{simulationId}/jobs/{jobIndex}/field-values")
@Tag(name = ApiV2.TAG_SIMULATION_DATA, description = "Simulation data: the results of simulation runs.")
@PermitAll
public class FieldValuesResource {

    private static final Logger lg = LogManager.getLogger(FieldValuesResource.class);

    private static final String PROBLEM = Problem.MEDIA_TYPE;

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

    @GET
    @Produces({MediaType.APPLICATION_JSON, ArrowStream.MEDIA_TYPE})
    @SecurityRequirementsSet(@SecurityRequirement(name = "openId"))
    @SecurityRequirementsSet
    @Operation(operationId = "getFieldValues", summary = "Get the values of one variable at one saved time",
            description = "Returns the values of one variable, or one function stored with the results, at one saved "
                    + "time of a job's spatial results: one value per element of the variable's kind (volume "
                    + "elements, membrane elements, or regions), in element index order, as the mesh's element tables "
                    + "number them; or, with subdomain, only that compartment's or membrane's elements, in ascending "
                    + "element index. A value is missing (null in JSON, a cleared validity bit in Arrow) outside the "
                    + "variable's domain and where the results stored no value. As an Arrow IPC stream (Accept: "
                    + "application/vnd.apache.arrow.stream; one float64 column 'value'; the schema metadata carries "
                    + "vcell.variable, vcell.kind, vcell.domain, vcell.timeIndex, vcell.time, vcell.meshId, "
                    + "vcell.subdomain, vcell.valuesVersion and vcell.rowCount, which a reader must check) or as "
                    + "JSON, up to the JSON limit of values (413 above it). A post-processing variable's values are "
                    + "served as stored, on the variable's own grid (meshId 'post-processing'; no subdomain). Contour "
                    + "variables, functions not stored with the results, and non-spatial results have no field values "
                    + "here (400). Readable by whoever can read the dataset's info. The ETag is the valuesVersion, which "
                    + "also depends on the subdomain and the representation; send it back in If-None-Match to get "
                    + "304 while the values have not changed. Saving later times does not change it.")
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
                    @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = FieldValues.class)),
                    @Content(mediaType = ArrowStream.MEDIA_TYPE, schema = @Schema(type = SchemaType.STRING, format = "binary"))})
    @APIResponse(responseCode = "304", description = "Not modified: If-None-Match names the values' current version.",
            headers = {
                    @Header(name = HttpHeaders.ETAG, description = "The values' version (valuesVersion), quoted.",
                            schema = @Schema(type = SchemaType.STRING)),
                    @Header(name = HttpHeaders.CACHE_CONTROL, description = "private, no-cache: revalidate before reuse.",
                            schema = @Schema(type = SchemaType.STRING))})
    @APIResponse(responseCode = "400", description = "Problem validation-failed: an id in the path is not valid (code "
            + "invalid-id); variable or timeIndex is missing (code required); timeIndex is not a whole number, "
            + "subdomain is empty, or a parameter is sent more than once (code invalid-value); timeIndex is not an index into the dataset's times (code "
            + "out-of-range); the results have no such variable or stored function, or no such subdomain (code "
            + "unknown-name); the subdomain is a membrane for a volume variable or a compartment for a membrane "
            + "variable (code wrong-domain); a subdomain for a post-processing variable (code invalid-value); the "
            + "variable is a contour variable, or the results' format has no field values here (code "
            + "unsupported-variable); the results are not spatial (code "
            + "not-spatial).",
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
            + "read, or no such job index. " + DatasetInfoResource.NO_RESULTS,
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "406", description = "Problem about:blank: neither JSON nor the Arrow stream is acceptable.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "413", description = "Problem too-large: the JSON form would have more values than its "
            + "limit (ask for application/vnd.apache.arrow.stream, or for one subdomain), or the field more values "
            + "than one response may carry (export the results instead)."
            + DataShare.ANONYMOUS_TOO_LARGE_DESCRIPTION,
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
    public RestResponse<FieldValues> getFieldValues(
            @PathParam("simulationId") String simulationId,
            @PathParam(SimulationIds.JOB_INDEX) String jobIndex,
            @Parameter(required = true, description = "The variable, or a function stored with the results, as the "
                    + "dataset's info lists it (variables[].name).", example = "Ca_cyt")
            @QueryParam(FieldValuesMapper.VARIABLE_PARAM) String variable,
            @Parameter(required = true, description = "The saved time: an index into the dataset's info.times, from 0.",
                    schema = @Schema(type = SchemaType.INTEGER, minimum = "0"), example = "0")
            @QueryParam(FieldValuesMapper.TIME_INDEX_PARAM) String timeIndex,
            @Parameter(description = "Only the elements of this compartment (a volume variable) or membrane (a "
                    + "membrane variable), as the mesh names them; omit it for the whole mesh.", example = "cyt")
            @QueryParam(FieldValuesMapper.SUBDOMAIN_PARAM) String subdomain,
            @Parameter(description = "The ETag of a copy the caller already has; 304 if the values have not changed "
                    + "since.", example = "\"51be0f9a2c7d4e18\"")
            @HeaderParam(HttpHeaders.IF_NONE_MATCH) String ifNoneMatch,
            @Context HttpHeaders headers) throws DataAccessException, SQLException {
        BulkRepresentations.Form form = representations.negotiate(headers);
        ResolvedDataset dataset = resolve(simulationId, jobIndex,
                // every occurrence, not only the first the annotated parameters receive: a repeated one is refused
                FieldValuesMapper.validateQuery(routingContext.queryParam(FieldValuesMapper.VARIABLE_PARAM),
                        routingContext.queryParam(FieldValuesMapper.TIME_INDEX_PARAM),
                        routingContext.queryParam(FieldValuesMapper.SUBDOMAIN_PARAM)));
        return values(store, routingContext, dataset, variable, FieldValuesMapper.timeIndexOf(timeIndex), subdomain, form,
                headers);
    }

    /**
     * The values of a resolved dataset (a simulation's job, or field data, {@link FieldDataDatasetResource}) whose
     * request has been validated ({@code FieldValuesMapper.validateQuery}), or {@code 304}.
     */
    static RestResponse<FieldValues> values(SimulationDataStore store, RoutingContext routingContext,
                                            ResolvedDataset dataset, String variable, int index, String subdomain,
                                            BulkRepresentations.Form form, HttpHeaders headers)
            throws DataAccessException {
        if (MeshResource.hasConditions(headers) && !MeshResource.hasStar(headers)) {
            // after the checks that the field is served (the version path validates the variable and the time against
            // the dataset's info, so a field no longer served never revalidates), from stats only
            String version = store.fieldValuesVersion(dataset, variable, index, subdomain, form);
            if (version != null && MeshResource.conditionsMatch(headers, version)) {
                return MeshResource.notModified(version);
            }
        }
        FieldRead read = held(routingContext, () -> store.fieldValues(dataset, variable, index, subdomain, form));
        if (MeshResource.hasStar(headers)) {
            // If-None-Match: * matches any current representation, and only one that exists: this read proved it does
            read.close();
            return MeshResource.notModified(read.valuesVersion());
        }
        return answer(routingContext, read, form, true);
    }

    /** The {@code 413} of the field-values queries (this one and the field data one): every cap answers 413 (CD-106). */
    /** {@link #QUERY_TOO_LARGE} without the anonymous clause: field data is never read anonymously (404 instead). */
    static final String QUERY_TOO_LARGE_SIGNED_IN = "Problem request-too-large: a body over 64 KB (code too-many on "
            + "field body). Problem too-large: evaluating the functions would take more work than one request may "
            + "(simplify the function), the JSON form would have more values than its limit (ask for "
            + "application/vnd.apache.arrow.stream, or for one subdomain), or the field more values than one response "
            + "may carry (export the results instead).";

    static final String QUERY_TOO_LARGE = QUERY_TOO_LARGE_SIGNED_IN + DataShare.ANONYMOUS_TOO_LARGE_DESCRIPTION;

    @POST
    @Path("query")
    @Consumes(MediaType.APPLICATION_JSON)
    @Produces({MediaType.APPLICATION_JSON, ArrowStream.MEDIA_TYPE})
    @SecurityRequirementsSet(@SecurityRequirement(name = "openId"))
    @SecurityRequirementsSet
    @Operation(operationId = "queryFieldValues", summary = "Get the values of one variable at one saved time, with "
            + "functions of the caller's own",
            description = "Returns what getFieldValues returns, for a variable that may also be one of the functions the "
                    + "body defines: expressions of the dataset's variables, its stored functions, t, x, y, z and each "
                    + "other, in VCell's infix syntax, evaluated on the server as the desktop's own output functions "
                    + "are. Each function may give the compartment or membrane it is defined on (values outside it are "
                    + "missing) and its kind (one value per volume element, membrane element, volume region or membrane "
                    + "region; inferred from its variables when absent). At most 50 functions in a body of at most 64 "
                    + "KB; an expression calls only the built-in math functions and vcRegionVolume, vcRegionArea, "
                    + "normalX, normalY and vcGrad (field data functions are refused); each, with the functions it uses "
                    + "substituted, has at most 10,000 operations 250 levels deep, and its evaluation over the field's "
                    + "values is limited in work. Readable by whoever can read the dataset's info. A POST is not cached: "
                    + "the response carries the valuesVersion but no ETag, and conditional headers are ignored.")
    @Parameter(name = "simulationId", description = "The simulation.",
            schema = @Schema(type = SchemaType.STRING, example = "301234567"))
    @Parameter(name = SimulationIds.JOB_INDEX, description = "The job's index, from 0: its parameter scan point.",
            schema = @Schema(type = SchemaType.STRING, example = "0"))
    @RequestBody(required = true, content = @Content(mediaType = MediaType.APPLICATION_JSON,
            schema = @Schema(implementation = FieldValuesQuery.class)))
    @APIResponse(responseCode = "200", description = "The values.",
            headers = @Header(name = HttpHeaders.CACHE_CONTROL, description = "private, no-cache.",
                    schema = @Schema(type = SchemaType.STRING)),
            content = {
                    @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = FieldValues.class)),
                    @Content(mediaType = ArrowStream.MEDIA_TYPE, schema = @Schema(type = SchemaType.STRING, format = "binary"))})
    @APIResponse(responseCode = "400", description = "Problem bad-request: the body is not JSON of this shape. Problem "
            + "validation-failed: an id in the path is not valid (code invalid-id); variable or timeIndex is missing, "
            + "or a function has no name or expression (code required); subdomain is empty, a function's name is not "
            + "an identifier or is reserved, its domain is empty or its kind has no field values (code invalid-value); "
            + "two functions, or a function and the results, have the same name (code duplicate); a function does not "
            + "parse, calls a function it may not call, uses a name that is neither the results' nor the query's, uses "
            + "functions in a cycle, or cannot be evaluated on these results (code expression-rejected); more than 50 "
            + "functions, or an expression too large or too deep (code too-many); and, as for getFieldValues, out-of-range, unknown-name (also for a function's domain), "
            + "wrong-domain, unsupported-variable and not-spatial.",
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
            + "read, or no such job index. " + DatasetInfoResource.NO_RESULTS,
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "406", description = "Problem about:blank: neither JSON nor the Arrow stream is acceptable.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "413", description = QUERY_TOO_LARGE,
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "411", description = "Problem about:blank: the request has no Content-Length (a chunked "
            + "body); send the body with its length.",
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
    public RestResponse<FieldValues> queryFieldValues(
            @PathParam("simulationId") String simulationId,
            @PathParam(SimulationIds.JOB_INDEX) String jobIndex,
            FieldValuesQuery query,
            @Context HttpHeaders headers) throws DataAccessException, SQLException {
        BulkRepresentations.Form form = representations.negotiate(headers);
        // the body as received: FieldValuesQueryBodyLimit has refused a chunked one and a Content-Length over the limit
        // before reading; this holds if a length understated the body
        long bodyBytes = routingContext.request().bytesRead();
        if (bodyBytes > ClientFunctions.MAX_BODY_BYTES) {
            throw TimeSeriesResource.requestTooLarge(List.of(ClientFunctions.bodyTooLarge(bodyBytes)));
        }
        List<FieldError> errors = ClientFunctions.validateQuery(query);
        ResolvedDataset dataset = resolve(simulationId, jobIndex, errors);
        FieldRead read = held(routingContext, () -> store.fieldValuesQuery(dataset, query, form));
        // a POST is not cacheable (design §5.2): the valuesVersion is in the body, and no ETag is sent
        return answer(routingContext, read, form, false);
    }

    /** A field read. */
    @FunctionalInterface
    interface Read {
        FieldRead read() throws DataAccessException;
    }

    /**
     * {@code read}, its reservation released when the response ends. The release is registered before the read
     * reserves anything (#2407 review, design row 6): a client gone while the field is read has already ended the
     * response, and an end handler added after that never runs, which would leave the reservation charged until the
     * write deadline. The handler closes whatever read is held by then; a response already ended when the read returns
     * is released at once.
     */
    static FieldRead held(RoutingContext routingContext, Read read) throws DataAccessException {
        HttpServerResponse response = routingContext.response();
        AtomicReference<FieldRead> held = new AtomicReference<>();
        routingContext.addEndHandler(ended -> {
            FieldRead r = held.get();
            if (r != null) {
                r.close();
            }
        });
        FieldRead r = read.read();
        held.set(r);
        if (response.ended() || response.closed()) {
            r.close();   // the client left while the field was read; nothing will be written
        }
        return r;
    }

    /**
     * The response of a held read in {@code form}: {@code Cache-Control: private, no-cache}, {@code Vary}, and, when
     * {@code tagged}, the {@code ETag}; the write deadline closes its connection.
     */
    static RestResponse<FieldValues> answer(RoutingContext routingContext, FieldRead read,
                                                    BulkRepresentations.Form form, boolean tagged) {
        HttpServerResponse response = routingContext.response();
        try {
            // always: the write deadline then closes the connection, not only the stream (design row 6)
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
                entity = read.toDto();     // released by the end handler when the response completes
                type = MediaType.APPLICATION_JSON_TYPE;
            }
            RestResponse.ResponseBuilder<Object> ok = RestResponse.ResponseBuilder.ok(entity, type);
            if (tagged) {
                ok = ok.tag(new EntityTag(read.valuesVersion()));
            }
            return MeshResource.typed(ok.header(HttpHeaders.CACHE_CONTROL, DatasetInfoResource.CACHE_CONTROL)
                    .header(HttpHeaders.VARY, MeshResource.VARY).build());
        } catch (RuntimeException | Error e) {
            read.close();
            throw e;
        }
    }

    /**
     * The anonymous switch, the path's ids and the query's {@code errors}, then resolution (the database steps, before
     * any storage read), as {@code info} and the mesh do.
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
