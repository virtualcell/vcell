package org.vcell.restq.v2.data;

import java.sql.SQLException;
import java.util.ArrayList;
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
import org.vcell.api.dto.data.NonSpatialTable;
import org.vcell.api.dto.data.NonSpatialTableId;
import org.vcell.api.dto.problem.FieldError;
import org.vcell.api.dto.problem.Problem;
import org.vcell.api.dto.problem.ProblemType;
import org.vcell.api.mapping.arrow.ArrowStream;
import org.vcell.api.mapping.data.NonSpatialTableMapper;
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
 * A table of a job's non-spatial results (docs/api-v2-nonspatial-results-design.md §2, §3.1; build step 3),
 * {@code GET /api/v2/data/simulations/{simulationId}/jobs/{jobIndex}/tables/{table}}: {@code values}, the results table
 * (replaces RPC {@code getODEData}, D6), or a table of a Langevin batch run (replaces {@code getLangevinBatchResultSet},
 * D7, one request per table, NS-2), as an Arrow IPC stream or JSON, chosen by {@code Accept} (FM-1, FM-2). The work is
 * {@link SimulationDataStore}'s ({@link NonSpatialReader}).
 *
 * <p><b>Functions</b> travel as expressions only; the client evaluates them, as RPC's clients always have (NS-1).
 *
 * <p><b>Access, caching and memory</b> are exactly {@link ParticlesResource}'s: the same resolution before any storage
 * read, the anonymous switch (DM-22), {@code Cache-Control: private, no-cache} and {@code Vary}; an explicit
 * {@code If-None-Match} revalidated from {@code stat}s after the served checks, {@code *} through the read path; the
 * reservation's release registered on the response's end <b>before</b> the read, and the write deadline closing the
 * connection.
 */
@Path(ApiV2.PATH + "/data/simulations/{simulationId}/jobs/{jobIndex}/tables")
@Tag(name = ApiV2.TAG_SIMULATION_DATA, description = ApiV2.TAG_SIMULATION_DATA_DESCRIPTION)
@PermitAll
public class NonSpatialTablesResource {

    private static final Logger lg = LogManager.getLogger(NonSpatialTablesResource.class);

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
    @Path("{" + NonSpatialTableMapper.TABLE_PARAM + "}")
    @Produces({MediaType.APPLICATION_JSON, ArrowStream.MEDIA_TYPE})
    @SecurityRequirementsSet(@SecurityRequirement(name = "openId"))
    @SecurityRequirementsSet
    @Operation(operationId = "getNonSpatialTable",
            extensions = @Extension(name = Transitional.EXTENSION, value = "true", parseValue = true),
            summary = "Get a table of a job's non-spatial results",
            description = Transitional.PORT_OF + "RPC D6 `getODEData` and D7 `getLangevinBatchResultSet`" + Transitional.NOT_FINAL
                    + "Returns one table of a job's non-spatial results (ODE, stochastic, rule-based and Langevin "
                    + "results: the dataset's info.format is 'nonspatial'): 'values', the results table, or a table of "
                    + "a Langevin batch run ('mean', 'min', 'max', 'std-dev', 'cluster-counts', 'cluster-mean', "
                    + "'cluster-overall'). The dataset's info.outputs.tables lists the tables it has. Data columns carry "
                    + "their stored values; function columns carry only their expression (of the data columns), which "
                    + "the client evaluates row by row. As an Arrow IPC stream (Accept: application/vnd.apache.arrow."
                    + "stream; one non-nullable float64 column per data column, in order, with the field metadata "
                    + "vcell.displayName and, for sensitivity columns, vcell.parameterName; the schema metadata "
                    + "carries vcell.table, vcell.tableVersion, vcell.modified, vcell.columns (the JSON list of every "
                    + "column without values) and vcell.rowCount, which a reader must check) or as JSON, up to the "
                    + "JSON limit of values (413 above it). A table with more values than one response may carry is "
                    + "413: export it instead. Readable by whoever can read the dataset's info. The ETag depends on "
                    + "the table's files and the representation; send it back in If-None-Match to get 304 while they "
                    + "have not changed.")
    @Parameter(name = "simulationId", description = "The simulation.",
            schema = @Schema(type = SchemaType.STRING, example = "301234567"))
    @Parameter(name = SimulationIds.JOB_INDEX, description = "The job's index, from 0: its parameter scan point.",
            schema = @Schema(type = SchemaType.STRING, example = "0"))
    @Parameter(name = NonSpatialTableMapper.TABLE_PARAM, description = "The table: 'values', or a Langevin batch "
            + "table, 'mean', 'min', 'max', 'std-dev', 'cluster-counts', 'cluster-mean', 'cluster-overall'.",
            schema = @Schema(type = SchemaType.STRING, example = "values"))
    @APIResponse(responseCode = "200", description = "The table.",
            headers = {
                    @Header(name = HttpHeaders.ETAG, description = "The table's version, quoted.",
                            schema = @Schema(type = SchemaType.STRING)),
                    @Header(name = HttpHeaders.CACHE_CONTROL, description = "private, no-cache: revalidate before reuse.",
                            schema = @Schema(type = SchemaType.STRING))},
            content = {
                    @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = NonSpatialTable.class)),
                    @Content(mediaType = ArrowStream.MEDIA_TYPE, schema = @Schema(type = SchemaType.STRING, format = "binary"))})
    @APIResponse(responseCode = "304", description = "Not modified: If-None-Match names the table's current version.",
            headers = {
                    @Header(name = HttpHeaders.ETAG, description = "The table's version, quoted.",
                            schema = @Schema(type = SchemaType.STRING)),
                    @Header(name = HttpHeaders.CACHE_CONTROL, description = "private, no-cache: revalidate before reuse.",
                            schema = @Schema(type = SchemaType.STRING))})
    @APIResponse(responseCode = "400", description = "Problem validation-failed: an id in the path is not valid (code "
            + "invalid-id); the table is not one of the tables named above (code invalid-value); the results are not "
            + "non-spatial (code not-nonspatial).",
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
            + "read, no such job index, or a table the dataset does not have (info.outputs.tables lists those it has). "
            + DatasetInfoResource.NO_RESULTS,
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "406", description = "Problem about:blank: neither JSON nor the Arrow stream is acceptable.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "413", description = "Problem too-large: the JSON form would have more values than its "
            + "limit (ask for application/vnd.apache.arrow.stream), or the table has more values than one response may "
            + "carry (export the results instead)."
            + DataShare.ANONYMOUS_TOO_LARGE_DESCRIPTION,
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "500", description = "Problem internal-error: unexpected server error, such as a "
            + "results file that cannot be read or parsed.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "503", description = "Problem service-unavailable: simulation storage did not answer "
            + "in time or is busy, or the server is reading too much data now. Retry after the Retry-After header's "
            + "seconds.",
            headers = @Header(name = "Retry-After", description = "Seconds to wait before retrying.",
                    schema = @Schema(type = SchemaType.INTEGER)),
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    public RestResponse<NonSpatialTable> getNonSpatialTable(
            @PathParam("simulationId") String simulationId,
            @PathParam(SimulationIds.JOB_INDEX) String jobIndex,
            @PathParam(NonSpatialTableMapper.TABLE_PARAM) String table,
            @Parameter(description = "The ETag of a copy the caller already has; 304 if the table has not changed since.",
                    example = "\"51be0f9a2c7d4e18\"")
            @HeaderParam(HttpHeaders.IF_NONE_MATCH) String ifNoneMatch,
            @Context HttpHeaders headers) throws DataAccessException, SQLException {
        BulkRepresentations.Form form = representations.negotiate(headers);
        List<FieldError> errors = new ArrayList<>();
        FieldError badTable = NonSpatialTableMapper.validateTable(table);
        if (badTable != null) {
            errors.add(badTable);
        }
        ResolvedDataset dataset = resolve(callers, securityIdentity, store, anonymousReads, simulationId, jobIndex, errors);
        NonSpatialTableId id = NonSpatialTableMapper.tableOf(table);
        if (MeshResource.hasConditions(headers) && !MeshResource.hasStar(headers)) {
            // after the checks that the table is served (against the dataset's info), from stats only
            String version = store.nonSpatialTableVersion(dataset, id, form);
            if (MeshResource.conditionsMatch(headers, version)) {
                return MeshResource.notModified(version);
            }
        }
        // The release is registered before the read reserves anything (#2407 review): a client gone while the file is
        // read has already ended the response, and an end handler added after that never runs.
        HttpServerResponse response = routingContext.response();
        AtomicReference<NonSpatialTableRead> held = new AtomicReference<>();
        routingContext.addEndHandler(ended -> {
            NonSpatialTableRead r = held.get();
            if (r != null) {
                r.close();
            }
        });
        NonSpatialTableRead read = store.nonSpatialTable(dataset, id, form);
        held.set(read);
        if (response.ended() || response.closed()) {
            read.close();   // the client left while the table was read; nothing will be written
        }
        if (MeshResource.hasStar(headers)) {
            // If-None-Match: * matches any current representation, and only one that exists: this read proved it does
            read.close();
            return MeshResource.notModified(read.version());
        }
        try {
            read.onWriteDeadline(() -> {
                try {
                    response.reset();
                } catch (RuntimeException e) {
                    lg.debug("closing a response past its write deadline: {}", e.getMessage());
                }
            });
            Object entity;
            MediaType type;
            if (form == BulkRepresentations.Form.ARROW) {
                entity = read.toArrow();   // ArrowStreamBodyWriter
                type = BulkRepresentations.ARROW;
            } else {
                entity = read.toDto();     // released by the end handler when the response completes
                type = MediaType.APPLICATION_JSON_TYPE;
            }
            return MeshResource.typed(RestResponse.ResponseBuilder.ok(entity, type).tag(new EntityTag(read.version()))
                    .header(HttpHeaders.CACHE_CONTROL, DatasetInfoResource.CACHE_CONTROL)
                    .header(HttpHeaders.VARY, MeshResource.VARY).build());
        } catch (RuntimeException | Error e) {
            read.close();
            throw e;
        }
    }

    /**
     * The anonymous switch, the path's ids and the request's other {@code errors}, then resolution (the database
     * steps, before any storage read), as {@code info} and the other data endpoints do. Shared by the non-spatial
     * endpoints.
     */
    static ResolvedDataset resolve(Callers callers, SecurityIdentity securityIdentity, SimulationDataStore store,
                                   boolean anonymousReads, String simulationId, String jobIndex, List<FieldError> errors)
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
