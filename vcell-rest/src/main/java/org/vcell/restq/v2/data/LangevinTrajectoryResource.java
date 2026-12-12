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
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.EntityTag;
import jakarta.ws.rs.core.HttpHeaders;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.StreamingOutput;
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
import org.vcell.api.dto.problem.Problem;
import org.vcell.api.mapping.simulations.SimulationIds;
import org.vcell.restq.v2.ApiV2;
import org.vcell.restq.v2.auth.Callers;
import org.vcell.util.DataAccessException;
import org.eclipse.microprofile.openapi.annotations.extensions.Extension;
import org.vcell.restq.v2.Transitional;

/**
 * A SpringSaLaD run's trajectory files, served as stored (docs/api-v2-nonspatial-results-design.md §2, §3.2, NS-3;
 * build step 4): {@code GET /api/v2/data/simulations/{simulationId}/jobs/{jobIndex}/langevin-trajectory}, the viewer
 * file of the first run, and {@code …/langevin-trajectory/site-ids}, its {@code SiteIDs.csv}. Together they replace RPC
 * {@code getLangevinTrajectory} (D8): the client parses them with the parser the server uses today
 * ({@code LangevinTrajectoryMapper}).
 *
 * <p>Each file is streamed from storage, never loaded whole, at most the length it had when it was checked (its
 * {@code ETag}'s); the response's reservation holds only the copy buffer, and its size debit (D-20) is the file's
 * length. Access, the anonymous switch, {@code ETag}s and {@code 304} are as on every data endpoint.
 */
@Path(ApiV2.PATH + "/data/simulations/{simulationId}/jobs/{jobIndex}/langevin-trajectory")
@Tag(name = ApiV2.TAG_SIMULATION_DATA, description = ApiV2.TAG_SIMULATION_DATA_DESCRIPTION)
@PermitAll
public class LangevinTrajectoryResource {

    private static final Logger lg = LogManager.getLogger(LangevinTrajectoryResource.class);

    private static final String PROBLEM = Problem.MEDIA_TYPE;

    /** The trajectory's media type: the viewer file is ASCII text. */
    static final String TRAJECTORY_TYPE = "text/plain; charset=utf-8";

    /** The site names' media type. */
    static final String SITE_IDS_TYPE = "text/csv; charset=utf-8";

    static final String VARY = HttpHeaders.ACCEPT_ENCODING;

    @Inject
    SecurityIdentity securityIdentity;

    @Inject
    Callers callers;

    @Inject
    SimulationDataStore store;

    @Inject
    RoutingContext routingContext;

    /** {@link DatasetInfoResource#ANONYMOUS_SETTING} (DM-22): the data area's one switch. */
    @ConfigProperty(name = DatasetInfoResource.ANONYMOUS_SETTING, defaultValue = "true")
    boolean anonymousReads;

    @GET
    @Produces(TRAJECTORY_TYPE)
    @SecurityRequirementsSet(@SecurityRequirement(name = "openId"))
    @SecurityRequirementsSet
    @Operation(operationId = "getLangevinTrajectory",
            extensions = @Extension(name = Transitional.EXTENSION, value = "true", parseValue = true),
            summary = "Get a SpringSaLaD run's trajectory file",
            description = Transitional.PORT_OF + "RPC D8 `getLangevinTrajectory`" + Transitional.NOT_FINAL
                    + "Returns the trajectory of the first run of a job's SpringSaLaD (Langevin) results as the "
                    + "solver wrote it (the viewer file: per saved frame, every site's id, radius, color and position, "
                    + "and the links between sites; docs/salad-3d-renderer-design.md §5 describes the format). The "
                    + "dataset's info.outputs.langevinTrajectory says whether it has one. Readable by whoever can read "
                    + "the dataset's info. A file longer than one response may carry is 413. The ETag depends on the "
                    + "file; send it back in If-None-Match to get 304 while it has not changed.")
    @Parameter(name = "simulationId", description = "The simulation.",
            schema = @Schema(type = SchemaType.STRING, example = "301234567"))
    @Parameter(name = SimulationIds.JOB_INDEX, description = "The job's index, from 0: its parameter scan point.",
            schema = @Schema(type = SchemaType.STRING, example = "0"))
    @APIResponse(responseCode = "200", description = "The trajectory file.",
            headers = {
                    @Header(name = HttpHeaders.ETAG, description = "The file's version, quoted.",
                            schema = @Schema(type = SchemaType.STRING)),
                    @Header(name = HttpHeaders.CACHE_CONTROL, description = "private, no-cache: revalidate before reuse.",
                            schema = @Schema(type = SchemaType.STRING))},
            content = @Content(mediaType = TRAJECTORY_TYPE, schema = @Schema(type = SchemaType.STRING)))
    @APIResponse(responseCode = "304", description = "Not modified: If-None-Match names the file's current version.",
            headers = {
                    @Header(name = HttpHeaders.ETAG, description = "The file's version, quoted.",
                            schema = @Schema(type = SchemaType.STRING)),
                    @Header(name = HttpHeaders.CACHE_CONTROL, description = "private, no-cache: revalidate before reuse.",
                            schema = @Schema(type = SchemaType.STRING))})
    @APIResponse(responseCode = "400", description = "Problem validation-failed: an id in the path is not valid (code "
            + "invalid-id); the results saved no trajectory (code no-output).",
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
    @APIResponse(responseCode = "406", description = "Problem about:blank: text/plain is not acceptable.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "413", description = "Problem too-large: the file is longer than one response may "
            + "carry (export the results instead)." + DataShare.ANONYMOUS_TOO_LARGE_DESCRIPTION,
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "500", description = "Problem internal-error: unexpected server error.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "503", description = "Problem service-unavailable: simulation storage did not answer "
            + "in time or is busy, or the server is reading too much data now. Retry after the Retry-After header's "
            + "seconds.",
            headers = @Header(name = "Retry-After", description = "Seconds to wait before retrying.",
                    schema = @Schema(type = SchemaType.INTEGER)),
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    public RestResponse<StreamingOutput> getLangevinTrajectory(
            @PathParam("simulationId") String simulationId,
            @PathParam(SimulationIds.JOB_INDEX) String jobIndex,
            @Parameter(description = "The ETag of a copy the caller already has; 304 if the file has not changed since.",
                    example = "\"51be0f9a2c7d4e18\"")
            @HeaderParam(HttpHeaders.IF_NONE_MATCH) String ifNoneMatch,
            @Context HttpHeaders headers) throws DataAccessException, SQLException {
        return serve(simulationId, jobIndex, DatasetStorage.OutputFile.LANGEVIN_TRAJECTORY, TRAJECTORY_TYPE, headers);
    }

    @GET
    @Path("site-ids")
    @Produces(SITE_IDS_TYPE)
    @SecurityRequirementsSet(@SecurityRequirement(name = "openId"))
    @SecurityRequirementsSet
    @Operation(operationId = "getLangevinSiteIds",
            extensions = @Extension(name = Transitional.EXTENSION, value = "true", parseValue = true),
            summary = "Get the names of a SpringSaLaD trajectory's sites",
            description = Transitional.PORT_OF + "RPC D8 `getLangevinTrajectory` (its site ids)" + Transitional.NOT_FINAL
                    + "Returns the SiteIDs.csv the solver wrote beside the trajectory of the first run: one line "
                    + "per site, '<siteId>,<Molecule> Site <n> SiteType <Type>'. The dataset's "
                    + "info.outputs.langevinSiteIds says whether it has one; runs from before the solver saved it have "
                    + "none (404), and a client then shows the sites unnamed. Readable by whoever can read the "
                    + "dataset's info. The ETag depends on the file; send it back in If-None-Match to get 304 while it "
                    + "has not changed.")
    @Parameter(name = "simulationId", description = "The simulation.",
            schema = @Schema(type = SchemaType.STRING, example = "301234567"))
    @Parameter(name = SimulationIds.JOB_INDEX, description = "The job's index, from 0: its parameter scan point.",
            schema = @Schema(type = SchemaType.STRING, example = "0"))
    @APIResponse(responseCode = "200", description = "The site names.",
            headers = {
                    @Header(name = HttpHeaders.ETAG, description = "The file's version, quoted.",
                            schema = @Schema(type = SchemaType.STRING)),
                    @Header(name = HttpHeaders.CACHE_CONTROL, description = "private, no-cache: revalidate before reuse.",
                            schema = @Schema(type = SchemaType.STRING))},
            content = @Content(mediaType = SITE_IDS_TYPE, schema = @Schema(type = SchemaType.STRING)))
    @APIResponse(responseCode = "304", description = "Not modified: If-None-Match names the file's current version.",
            headers = {
                    @Header(name = HttpHeaders.ETAG, description = "The file's version, quoted.",
                            schema = @Schema(type = SchemaType.STRING)),
                    @Header(name = HttpHeaders.CACHE_CONTROL, description = "private, no-cache: revalidate before reuse.",
                            schema = @Schema(type = SchemaType.STRING))})
    @APIResponse(responseCode = "400", description = "Problem validation-failed: an id in the path is not valid (code "
            + "invalid-id); the results saved no trajectory (code no-output).",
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
            + "read, no such job index, or the run saved no site names. " + DatasetInfoResource.NO_RESULTS,
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "406", description = "Problem about:blank: text/csv is not acceptable.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "413", description = "Problem too-large: the file is longer than one response may "
            + "carry." + DataShare.ANONYMOUS_TOO_LARGE_DESCRIPTION,
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "500", description = "Problem internal-error: unexpected server error.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "503", description = "Problem service-unavailable: simulation storage did not answer "
            + "in time or is busy, or the server is reading too much data now. Retry after the Retry-After header's "
            + "seconds.",
            headers = @Header(name = "Retry-After", description = "Seconds to wait before retrying.",
                    schema = @Schema(type = SchemaType.INTEGER)),
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    public RestResponse<StreamingOutput> getLangevinSiteIds(
            @PathParam("simulationId") String simulationId,
            @PathParam(SimulationIds.JOB_INDEX) String jobIndex,
            @Parameter(description = "The ETag of a copy the caller already has; 304 if the file has not changed since.",
                    example = "\"51be0f9a2c7d4e18\"")
            @HeaderParam(HttpHeaders.IF_NONE_MATCH) String ifNoneMatch,
            @Context HttpHeaders headers) throws DataAccessException, SQLException {
        return serve(simulationId, jobIndex, DatasetStorage.OutputFile.LANGEVIN_SITE_IDS, SITE_IDS_TYPE, headers);
    }

    /**
     * Resolution, then {@code 304} from {@code stat}s for an explicit {@code If-None-Match}, else the file streamed
     * ({@link OutputFileRead}); the reservation's release registered before the read, as on every data endpoint.
     */
    private RestResponse<StreamingOutput> serve(String simulationId, String jobIndex, DatasetStorage.OutputFile which,
                                       String type, HttpHeaders headers) throws DataAccessException, SQLException {
        ResolvedDataset dataset = NonSpatialTablesResource.resolve(callers, securityIdentity, store, anonymousReads,
                simulationId, jobIndex, List.of());
        if (MeshResource.hasConditions(headers) && !MeshResource.hasStar(headers)) {
            String version = store.outputFileVersion(dataset, which);
            if (MeshResource.conditionsMatch(headers, version)) {
                return notModified(version);
            }
        }
        HttpServerResponse response = routingContext.response();
        AtomicReference<OutputFileRead> held = new AtomicReference<>();
        routingContext.addEndHandler(ended -> {
            OutputFileRead r = held.get();
            if (r != null) {
                r.close();
            }
        });
        OutputFileRead read = store.outputFile(dataset, which);
        held.set(read);
        if (response.ended() || response.closed()) {
            read.close();
        }
        if (MeshResource.hasStar(headers)) {
            read.close();
            return notModified(read.version());
        }
        try {
            read.onWriteDeadline(() -> {
                try {
                    response.reset();
                } catch (RuntimeException e) {
                    lg.debug("closing a response past its write deadline: {}", e.getMessage());
                }
            });
            read.requireHeld();
            StreamingOutput body = read::writeTo;
            return RestResponse.ResponseBuilder.ok(body, MediaType.valueOf(type))
                    .tag(new EntityTag(read.version()))
                    .header(HttpHeaders.CACHE_CONTROL, DatasetInfoResource.CACHE_CONTROL)
                    .header(HttpHeaders.VARY, VARY).build();
        } catch (RuntimeException | Error e) {
            read.close();
            throw e;
        }
    }

    static <T> RestResponse<T> notModified(String version) {
        return RestResponse.ResponseBuilder.<T>create(RestResponse.Status.NOT_MODIFIED).tag(new EntityTag(version))
                .header(HttpHeaders.CACHE_CONTROL, DatasetInfoResource.CACHE_CONTROL).header(HttpHeaders.VARY, VARY).build();
    }
}
