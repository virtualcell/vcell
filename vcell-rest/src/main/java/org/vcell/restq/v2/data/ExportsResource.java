package org.vcell.restq.v2.data;

import java.io.IOException;
import java.io.OutputStream;
import java.net.URI;
import java.nio.channels.FileChannel;
import java.sql.SQLException;

import io.quarkus.security.Authenticated;
import io.quarkus.security.identity.SecurityIdentity;
import jakarta.inject.Inject;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.HeaderParam;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.EntityTag;
import jakarta.ws.rs.core.HttpHeaders;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.Context;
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
import org.eclipse.microprofile.openapi.annotations.parameters.RequestBody;
import org.eclipse.microprofile.openapi.annotations.responses.APIResponse;
import org.eclipse.microprofile.openapi.annotations.tags.Tag;
import org.jboss.resteasy.reactive.RestResponse;
import org.jboss.resteasy.reactive.server.ServerExceptionMapper;
import org.vcell.api.dto.exports.AnimationExportRequest;
import org.vcell.api.dto.exports.ExportJob;
import org.vcell.api.dto.exports.ImageExportRequest;
import org.vcell.api.dto.exports.N5DatasetExportRequest;
import org.vcell.api.dto.exports.TableExportRequest;
import org.vcell.api.dto.exports.VolumeExportRequest;
import org.vcell.api.dto.problem.Problem;
import org.vcell.api.dto.problem.ProblemType;
import org.vcell.restq.v2.ApiV2;
import org.vcell.restq.v2.auth.Callers;
import org.vcell.restq.v2.problems.ProblemException;
import org.vcell.restq.v2.problems.ProblemResponses;
import org.vcell.restq.v2.problems.ServiceUnavailableException;
import org.vcell.util.DataAccessException;
import org.vcell.util.document.User;

/**
 * Exports (docs/api-v2-exports-postprocessing-design.md §4; RPC D17 {@code makeRemoteFile}, v1 {@code exportN5} and
 * {@code exportStatus}): X1, one {@code POST /api/v2/data/exports/{format}} per format (EX-1), each taking its family's
 * request; X2 {@code GET …/exports/{exportJobId}}, the job; X3 {@code GET …/exports/{exportJobId}/file/{fileName}}, its
 * file, with a single {@code Range}. The work is {@link ExportJobsService}'s; the export runs in the export pod.
 *
 * <p><b>Signed in only</b>, with a linked VCell account. <b>Switch</b>: {@value ExportJobsService#SERVED_SETTING}
 * (default off); off, every endpoint answers {@code 404} ({@link ExportBodyLimit} answers X1 before its body is read)
 * and {@code data.exports} is not listed. <b>Caching</b>: X2 and X3 have {@code ETag}s, {@code Cache-Control: private,
 * no-cache} (DM-13: each revalidation re-checks access).
 */
@Path(ApiV2.PATH + "/data/exports")
@Tag(name = ExportsResource.TAG, description = "Exports of simulation results to files: create one, follow it, download its file.")
@Authenticated
public class ExportsResource {

    private static final Logger lg = LogManager.getLogger(ExportsResource.class);

    public static final String TAG = ApiV2.TAG_EXPORTS;

    static final String PROBLEM = Problem.MEDIA_TYPE;

    /** The {@code 404} detail while the switch is off. */
    static final String NOT_SERVED = "This server does not serve exports.";

    /** X3 reads a file this many bytes at a time, each read on a storage worker (DM-9). */
    static final int CHUNK = 64 * 1024;

    /** How long X3 keeps retrying a chunk read the storage workers refused (busy or slow) before it gives up. */
    static final long CHUNK_RETRY_NANOS = java.util.concurrent.TimeUnit.SECONDS.toNanos(90);

    static final String CREATE_DESCRIPTION = "The export runs in the background: the answer is the new job (202), "
            + "state assembling; follow it with GET /api/v2/data/exports/{exportJobId} (or the export-job events of "
            + "/api/v2/users/me/events) and, once completed, download its file. Every simulation and job the request "
            + "names must be readable by the caller, and have results. At most 4 of a user's exports run at once. Send "
            + "an Idempotency-Key to make a retry safe: the same key and body within 24 hours answer the same job (200).";

    static final String ACCEPTED = "Accepted: the new job, state assembling.";
    static final String REPLAYED = "The job this Idempotency-Key created in the last 24 hours, for the same request.";
    static final String BAD_REQUEST = "Problem bad-request: the body is not JSON of this shape. Problem validation-failed: "
            + "a field is missing (code required) or not valid (code invalid-value), such as the Idempotency-Key; a "
            + "simulation id (code invalid-id); a time index outside the results' times (code out-of-range); a variable "
            + "that is neither the results' nor one of the request's functions (code unknown-name); a selection that "
            + "cannot be exported (code unsupported-selection); a function that is not valid (code expression-rejected "
            + "and the other function codes); options that do not fit the path (code invalid-options).";
    static final String UNAUTHENTICATED = "Problem not-authenticated: no valid sign-in.";
    static final String NOT_LINKED = "Problem account-not-linked: the login has no linked VCell account.";
    static final String CREATE_NOT_FOUND = "Problem not-found: a simulation that does not exist or that the caller cannot "
            + "read, or a job index outside its jobs (the detail names the field); also when this server does not serve "
            + "exports (the capabilities list data.exports when it does). Problem no-results: a job without results.";
    static final String LENGTH_REQUIRED = "Problem about:blank: the request has no Content-Length (a chunked body); send "
            + "the body with its length.";
    static final String TOO_LARGE = "Problem request-too-large: a body over 256 KB, or more selections, simulations, "
            + "jobs or functions than one export takes (code too-many).";
    static final String UNSUPPORTED_MEDIA = "Problem about:blank: the body is not application/json.";
    static final String KEY_REUSED = "Problem idempotency-key-reused: the Idempotency-Key was used in the last 24 hours "
            + "for another request.";
    static final String TOO_MANY_ACTIVE = "Problem too-many-requests, reason active-exports: the caller already has 4 "
            + "exports that have not finished; wait for one.";
    static final String INTERNAL = "Problem internal-error: unexpected server error.";
    static final String CREATE_UNAVAILABLE = "Problem service-unavailable: the export could not be queued (the job is "
            + "recorded as failed; retry with a new Idempotency-Key), or storage did not answer in time.";
    static final String IDEMPOTENCY_KEY_DESCRIPTION = "Optional. 1 to 200 visible ASCII characters, one per user "
            + "action: a retry with the same key and body within 24 hours answers the same job instead of starting "
            + "another.";

    @Inject
    SecurityIdentity securityIdentity;

    @Inject
    Callers callers;

    @Inject
    ExportJobsService service;

    @Inject
    ProblemResponses problemResponses;

    @ConfigProperty(name = ExportJobsService.SERVED_SETTING, defaultValue = "false")
    boolean served;

    // ------------------------------------------------------------------ X1

    @POST
    @Path("csv")
    @Consumes(MediaType.APPLICATION_JSON)
    @Produces(MediaType.APPLICATION_JSON)
    @Operation(operationId = "createCsvExport", summary = "Export tables as CSV",
            description = "CSV tables, zipped (ASCIIExporter): the variables over the times, at the geometry's selections, slice or full domain, or the particles of a particle run; one table per simulation and job named. Layout required. " + CREATE_DESCRIPTION)
    @RequestBody(required = true, content = @Content(mediaType = MediaType.APPLICATION_JSON,
            schema = @Schema(implementation = TableExportRequest.class)))
    @APIResponse(responseCode = "202", description = ACCEPTED,
            headers = @Header(name = HttpHeaders.LOCATION, description = "The job: GET it for its status.",
                    schema = @Schema(type = SchemaType.STRING)),
            content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = ExportJob.class)))
    @APIResponse(responseCode = "200", description = REPLAYED,
            headers = @Header(name = HttpHeaders.LOCATION, description = "The job: GET it for its status.",
                    schema = @Schema(type = SchemaType.STRING)),
            content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = ExportJob.class)))
    @APIResponse(responseCode = "400", description = BAD_REQUEST,
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "401", description = UNAUTHENTICATED,
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "403", description = NOT_LINKED,
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "404", description = CREATE_NOT_FOUND,
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "411", description = LENGTH_REQUIRED,
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "413", description = TOO_LARGE,
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "415", description = UNSUPPORTED_MEDIA,
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "422", description = KEY_REUSED,
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "429", description = TOO_MANY_ACTIVE,
            headers = @Header(name = "Retry-After", description = "Seconds to wait before retrying.",
                    schema = @Schema(type = SchemaType.INTEGER)),
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "500", description = INTERNAL,
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "503", description = CREATE_UNAVAILABLE,
            headers = @Header(name = "Retry-After", description = "Seconds to wait before retrying.",
                    schema = @Schema(type = SchemaType.INTEGER)),
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    public RestResponse<ExportJob> createCsvExport(
            @Parameter(description = IDEMPOTENCY_KEY_DESCRIPTION, schema = @Schema(type = SchemaType.STRING, maxLength = 200))
            @HeaderParam(ExportJobsService.IDEMPOTENCY_KEY) String idempotencyKey,
            TableExportRequest body)
            throws DataAccessException, SQLException, ExportJobsService.TooManyActiveExports {
        return create("csv", body, idempotencyKey);
    }

    @POST
    @Path("hdf5")
    @Consumes(MediaType.APPLICATION_JSON)
    @Produces(MediaType.APPLICATION_JSON)
    @Operation(operationId = "createHdf5Export", summary = "Export tables as HDF5",
            description = "An HDF5 file (ASCIIExporter with HDF5 output): as csv, without a layout. " + CREATE_DESCRIPTION)
    @RequestBody(required = true, content = @Content(mediaType = MediaType.APPLICATION_JSON,
            schema = @Schema(implementation = TableExportRequest.class)))
    @APIResponse(responseCode = "202", description = ACCEPTED,
            headers = @Header(name = HttpHeaders.LOCATION, description = "The job: GET it for its status.",
                    schema = @Schema(type = SchemaType.STRING)),
            content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = ExportJob.class)))
    @APIResponse(responseCode = "200", description = REPLAYED,
            headers = @Header(name = HttpHeaders.LOCATION, description = "The job: GET it for its status.",
                    schema = @Schema(type = SchemaType.STRING)),
            content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = ExportJob.class)))
    @APIResponse(responseCode = "400", description = BAD_REQUEST,
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "401", description = UNAUTHENTICATED,
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "403", description = NOT_LINKED,
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "404", description = CREATE_NOT_FOUND,
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "411", description = LENGTH_REQUIRED,
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "413", description = TOO_LARGE,
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "415", description = UNSUPPORTED_MEDIA,
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "422", description = KEY_REUSED,
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "429", description = TOO_MANY_ACTIVE,
            headers = @Header(name = "Retry-After", description = "Seconds to wait before retrying.",
                    schema = @Schema(type = SchemaType.INTEGER)),
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "500", description = INTERNAL,
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "503", description = CREATE_UNAVAILABLE,
            headers = @Header(name = "Retry-After", description = "Seconds to wait before retrying.",
                    schema = @Schema(type = SchemaType.INTEGER)),
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    public RestResponse<ExportJob> createHdf5Export(
            @Parameter(description = IDEMPOTENCY_KEY_DESCRIPTION, schema = @Schema(type = SchemaType.STRING, maxLength = 200))
            @HeaderParam(ExportJobsService.IDEMPOTENCY_KEY) String idempotencyKey,
            TableExportRequest body)
            throws DataAccessException, SQLException, ExportJobsService.TooManyActiveExports {
        return create("hdf5", body, idempotencyKey);
    }

    @POST
    @Path("gif")
    @Consumes(MediaType.APPLICATION_JSON)
    @Produces(MediaType.APPLICATION_JSON)
    @Operation(operationId = "createGifExport", summary = "Export images as GIF",
            description = "GIF images, zipped, one per variable and time, of one job (IMGExporter), at a slice or the full domain, rendered as the request's displays say. No quality. " + CREATE_DESCRIPTION)
    @RequestBody(required = true, content = @Content(mediaType = MediaType.APPLICATION_JSON,
            schema = @Schema(implementation = ImageExportRequest.class)))
    @APIResponse(responseCode = "202", description = ACCEPTED,
            headers = @Header(name = HttpHeaders.LOCATION, description = "The job: GET it for its status.",
                    schema = @Schema(type = SchemaType.STRING)),
            content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = ExportJob.class)))
    @APIResponse(responseCode = "200", description = REPLAYED,
            headers = @Header(name = HttpHeaders.LOCATION, description = "The job: GET it for its status.",
                    schema = @Schema(type = SchemaType.STRING)),
            content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = ExportJob.class)))
    @APIResponse(responseCode = "400", description = BAD_REQUEST,
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "401", description = UNAUTHENTICATED,
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "403", description = NOT_LINKED,
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "404", description = CREATE_NOT_FOUND,
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "411", description = LENGTH_REQUIRED,
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "413", description = TOO_LARGE,
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "415", description = UNSUPPORTED_MEDIA,
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "422", description = KEY_REUSED,
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "429", description = TOO_MANY_ACTIVE,
            headers = @Header(name = "Retry-After", description = "Seconds to wait before retrying.",
                    schema = @Schema(type = SchemaType.INTEGER)),
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "500", description = INTERNAL,
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "503", description = CREATE_UNAVAILABLE,
            headers = @Header(name = "Retry-After", description = "Seconds to wait before retrying.",
                    schema = @Schema(type = SchemaType.INTEGER)),
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    public RestResponse<ExportJob> createGifExport(
            @Parameter(description = IDEMPOTENCY_KEY_DESCRIPTION, schema = @Schema(type = SchemaType.STRING, maxLength = 200))
            @HeaderParam(ExportJobsService.IDEMPOTENCY_KEY) String idempotencyKey,
            ImageExportRequest body)
            throws DataAccessException, SQLException, ExportJobsService.TooManyActiveExports {
        return create("gif", body, idempotencyKey);
    }

    @POST
    @Path("jpeg")
    @Consumes(MediaType.APPLICATION_JSON)
    @Produces(MediaType.APPLICATION_JSON)
    @Operation(operationId = "createJpegExport", summary = "Export images as JPEG",
            description = "JPEG images, zipped, as gif, with a quality. " + CREATE_DESCRIPTION)
    @RequestBody(required = true, content = @Content(mediaType = MediaType.APPLICATION_JSON,
            schema = @Schema(implementation = ImageExportRequest.class)))
    @APIResponse(responseCode = "202", description = ACCEPTED,
            headers = @Header(name = HttpHeaders.LOCATION, description = "The job: GET it for its status.",
                    schema = @Schema(type = SchemaType.STRING)),
            content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = ExportJob.class)))
    @APIResponse(responseCode = "200", description = REPLAYED,
            headers = @Header(name = HttpHeaders.LOCATION, description = "The job: GET it for its status.",
                    schema = @Schema(type = SchemaType.STRING)),
            content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = ExportJob.class)))
    @APIResponse(responseCode = "400", description = BAD_REQUEST,
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "401", description = UNAUTHENTICATED,
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "403", description = NOT_LINKED,
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "404", description = CREATE_NOT_FOUND,
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "411", description = LENGTH_REQUIRED,
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "413", description = TOO_LARGE,
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "415", description = UNSUPPORTED_MEDIA,
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "422", description = KEY_REUSED,
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "429", description = TOO_MANY_ACTIVE,
            headers = @Header(name = "Retry-After", description = "Seconds to wait before retrying.",
                    schema = @Schema(type = SchemaType.INTEGER)),
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "500", description = INTERNAL,
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "503", description = CREATE_UNAVAILABLE,
            headers = @Header(name = "Retry-After", description = "Seconds to wait before retrying.",
                    schema = @Schema(type = SchemaType.INTEGER)),
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    public RestResponse<ExportJob> createJpegExport(
            @Parameter(description = IDEMPOTENCY_KEY_DESCRIPTION, schema = @Schema(type = SchemaType.STRING, maxLength = 200))
            @HeaderParam(ExportJobsService.IDEMPOTENCY_KEY) String idempotencyKey,
            ImageExportRequest body)
            throws DataAccessException, SQLException, ExportJobsService.TooManyActiveExports {
        return create("jpeg", body, idempotencyKey);
    }

    @POST
    @Path("animated-gif")
    @Consumes(MediaType.APPLICATION_JSON)
    @Produces(MediaType.APPLICATION_JSON)
    @Operation(operationId = "createAnimatedGifExport", summary = "Export an animated GIF",
            description = "Animated GIFs, zipped, one per variable over the times (IMGExporter), with a duration and looping. " + CREATE_DESCRIPTION)
    @RequestBody(required = true, content = @Content(mediaType = MediaType.APPLICATION_JSON,
            schema = @Schema(implementation = AnimationExportRequest.class)))
    @APIResponse(responseCode = "202", description = ACCEPTED,
            headers = @Header(name = HttpHeaders.LOCATION, description = "The job: GET it for its status.",
                    schema = @Schema(type = SchemaType.STRING)),
            content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = ExportJob.class)))
    @APIResponse(responseCode = "200", description = REPLAYED,
            headers = @Header(name = HttpHeaders.LOCATION, description = "The job: GET it for its status.",
                    schema = @Schema(type = SchemaType.STRING)),
            content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = ExportJob.class)))
    @APIResponse(responseCode = "400", description = BAD_REQUEST,
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "401", description = UNAUTHENTICATED,
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "403", description = NOT_LINKED,
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "404", description = CREATE_NOT_FOUND,
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "411", description = LENGTH_REQUIRED,
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "413", description = TOO_LARGE,
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "415", description = UNSUPPORTED_MEDIA,
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "422", description = KEY_REUSED,
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "429", description = TOO_MANY_ACTIVE,
            headers = @Header(name = "Retry-After", description = "Seconds to wait before retrying.",
                    schema = @Schema(type = SchemaType.INTEGER)),
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "500", description = INTERNAL,
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "503", description = CREATE_UNAVAILABLE,
            headers = @Header(name = "Retry-After", description = "Seconds to wait before retrying.",
                    schema = @Schema(type = SchemaType.INTEGER)),
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    public RestResponse<ExportJob> createAnimatedGifExport(
            @Parameter(description = IDEMPOTENCY_KEY_DESCRIPTION, schema = @Schema(type = SchemaType.STRING, maxLength = 200))
            @HeaderParam(ExportJobsService.IDEMPOTENCY_KEY) String idempotencyKey,
            AnimationExportRequest body)
            throws DataAccessException, SQLException, ExportJobsService.TooManyActiveExports {
        return create("animated-gif", body, idempotencyKey);
    }

    @POST
    @Path("quicktime")
    @Consumes(MediaType.APPLICATION_JSON)
    @Produces(MediaType.APPLICATION_JSON)
    @Operation(operationId = "createQuicktimeExport", summary = "Export a QuickTime movie",
            description = "QuickTime movies (IMGExporter), with a duration, a quality and QTVR. " + CREATE_DESCRIPTION)
    @RequestBody(required = true, content = @Content(mediaType = MediaType.APPLICATION_JSON,
            schema = @Schema(implementation = AnimationExportRequest.class)))
    @APIResponse(responseCode = "202", description = ACCEPTED,
            headers = @Header(name = HttpHeaders.LOCATION, description = "The job: GET it for its status.",
                    schema = @Schema(type = SchemaType.STRING)),
            content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = ExportJob.class)))
    @APIResponse(responseCode = "200", description = REPLAYED,
            headers = @Header(name = HttpHeaders.LOCATION, description = "The job: GET it for its status.",
                    schema = @Schema(type = SchemaType.STRING)),
            content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = ExportJob.class)))
    @APIResponse(responseCode = "400", description = BAD_REQUEST,
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "401", description = UNAUTHENTICATED,
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "403", description = NOT_LINKED,
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "404", description = CREATE_NOT_FOUND,
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "411", description = LENGTH_REQUIRED,
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "413", description = TOO_LARGE,
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "415", description = UNSUPPORTED_MEDIA,
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "422", description = KEY_REUSED,
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "429", description = TOO_MANY_ACTIVE,
            headers = @Header(name = "Retry-After", description = "Seconds to wait before retrying.",
                    schema = @Schema(type = SchemaType.INTEGER)),
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "500", description = INTERNAL,
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "503", description = CREATE_UNAVAILABLE,
            headers = @Header(name = "Retry-After", description = "Seconds to wait before retrying.",
                    schema = @Schema(type = SchemaType.INTEGER)),
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    public RestResponse<ExportJob> createQuicktimeExport(
            @Parameter(description = IDEMPOTENCY_KEY_DESCRIPTION, schema = @Schema(type = SchemaType.STRING, maxLength = 200))
            @HeaderParam(ExportJobsService.IDEMPOTENCY_KEY) String idempotencyKey,
            AnimationExportRequest body)
            throws DataAccessException, SQLException, ExportJobsService.TooManyActiveExports {
        return create("quicktime", body, idempotencyKey);
    }

    @POST
    @Path("nrrd")
    @Consumes(MediaType.APPLICATION_JSON)
    @Produces(MediaType.APPLICATION_JSON)
    @Operation(operationId = "createNrrdExport", summary = "Export NRRD volumes",
            description = "NRRD volumes, zipped (RasterExporter), with a geometry (slice or full with an axis), a layout and a separate header or not. " + CREATE_DESCRIPTION)
    @RequestBody(required = true, content = @Content(mediaType = MediaType.APPLICATION_JSON,
            schema = @Schema(implementation = VolumeExportRequest.class)))
    @APIResponse(responseCode = "202", description = ACCEPTED,
            headers = @Header(name = HttpHeaders.LOCATION, description = "The job: GET it for its status.",
                    schema = @Schema(type = SchemaType.STRING)),
            content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = ExportJob.class)))
    @APIResponse(responseCode = "200", description = REPLAYED,
            headers = @Header(name = HttpHeaders.LOCATION, description = "The job: GET it for its status.",
                    schema = @Schema(type = SchemaType.STRING)),
            content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = ExportJob.class)))
    @APIResponse(responseCode = "400", description = BAD_REQUEST,
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "401", description = UNAUTHENTICATED,
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "403", description = NOT_LINKED,
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "404", description = CREATE_NOT_FOUND,
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "411", description = LENGTH_REQUIRED,
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "413", description = TOO_LARGE,
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "415", description = UNSUPPORTED_MEDIA,
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "422", description = KEY_REUSED,
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "429", description = TOO_MANY_ACTIVE,
            headers = @Header(name = "Retry-After", description = "Seconds to wait before retrying.",
                    schema = @Schema(type = SchemaType.INTEGER)),
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "500", description = INTERNAL,
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "503", description = CREATE_UNAVAILABLE,
            headers = @Header(name = "Retry-After", description = "Seconds to wait before retrying.",
                    schema = @Schema(type = SchemaType.INTEGER)),
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    public RestResponse<ExportJob> createNrrdExport(
            @Parameter(description = IDEMPOTENCY_KEY_DESCRIPTION, schema = @Schema(type = SchemaType.STRING, maxLength = 200))
            @HeaderParam(ExportJobsService.IDEMPOTENCY_KEY) String idempotencyKey,
            VolumeExportRequest body)
            throws DataAccessException, SQLException, ExportJobsService.TooManyActiveExports {
        return create("nrrd", body, idempotencyKey);
    }

    @POST
    @Path("ucd")
    @Consumes(MediaType.APPLICATION_JSON)
    @Produces(MediaType.APPLICATION_JSON)
    @Operation(operationId = "createUcdExport", summary = "Export UCD meshes",
            description = "UCD meshes with values, zipped (RasterExporter), of one job; nothing beyond the shared fields. " + CREATE_DESCRIPTION)
    @RequestBody(required = true, content = @Content(mediaType = MediaType.APPLICATION_JSON,
            schema = @Schema(implementation = VolumeExportRequest.class)))
    @APIResponse(responseCode = "202", description = ACCEPTED,
            headers = @Header(name = HttpHeaders.LOCATION, description = "The job: GET it for its status.",
                    schema = @Schema(type = SchemaType.STRING)),
            content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = ExportJob.class)))
    @APIResponse(responseCode = "200", description = REPLAYED,
            headers = @Header(name = HttpHeaders.LOCATION, description = "The job: GET it for its status.",
                    schema = @Schema(type = SchemaType.STRING)),
            content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = ExportJob.class)))
    @APIResponse(responseCode = "400", description = BAD_REQUEST,
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "401", description = UNAUTHENTICATED,
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "403", description = NOT_LINKED,
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "404", description = CREATE_NOT_FOUND,
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "411", description = LENGTH_REQUIRED,
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "413", description = TOO_LARGE,
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "415", description = UNSUPPORTED_MEDIA,
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "422", description = KEY_REUSED,
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "429", description = TOO_MANY_ACTIVE,
            headers = @Header(name = "Retry-After", description = "Seconds to wait before retrying.",
                    schema = @Schema(type = SchemaType.INTEGER)),
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "500", description = INTERNAL,
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "503", description = CREATE_UNAVAILABLE,
            headers = @Header(name = "Retry-After", description = "Seconds to wait before retrying.",
                    schema = @Schema(type = SchemaType.INTEGER)),
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    public RestResponse<ExportJob> createUcdExport(
            @Parameter(description = IDEMPOTENCY_KEY_DESCRIPTION, schema = @Schema(type = SchemaType.STRING, maxLength = 200))
            @HeaderParam(ExportJobsService.IDEMPOTENCY_KEY) String idempotencyKey,
            VolumeExportRequest body)
            throws DataAccessException, SQLException, ExportJobsService.TooManyActiveExports {
        return create("ucd", body, idempotencyKey);
    }

    @POST
    @Path("vtk-image")
    @Consumes(MediaType.APPLICATION_JSON)
    @Produces(MediaType.APPLICATION_JSON)
    @Operation(operationId = "createVtkImageExport", summary = "Export VTK image data",
            description = "VTK image data, zipped (RasterExporter), of one job; nothing beyond the shared fields. " + CREATE_DESCRIPTION)
    @RequestBody(required = true, content = @Content(mediaType = MediaType.APPLICATION_JSON,
            schema = @Schema(implementation = VolumeExportRequest.class)))
    @APIResponse(responseCode = "202", description = ACCEPTED,
            headers = @Header(name = HttpHeaders.LOCATION, description = "The job: GET it for its status.",
                    schema = @Schema(type = SchemaType.STRING)),
            content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = ExportJob.class)))
    @APIResponse(responseCode = "200", description = REPLAYED,
            headers = @Header(name = HttpHeaders.LOCATION, description = "The job: GET it for its status.",
                    schema = @Schema(type = SchemaType.STRING)),
            content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = ExportJob.class)))
    @APIResponse(responseCode = "400", description = BAD_REQUEST,
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "401", description = UNAUTHENTICATED,
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "403", description = NOT_LINKED,
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "404", description = CREATE_NOT_FOUND,
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "411", description = LENGTH_REQUIRED,
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "413", description = TOO_LARGE,
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "415", description = UNSUPPORTED_MEDIA,
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "422", description = KEY_REUSED,
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "429", description = TOO_MANY_ACTIVE,
            headers = @Header(name = "Retry-After", description = "Seconds to wait before retrying.",
                    schema = @Schema(type = SchemaType.INTEGER)),
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "500", description = INTERNAL,
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "503", description = CREATE_UNAVAILABLE,
            headers = @Header(name = "Retry-After", description = "Seconds to wait before retrying.",
                    schema = @Schema(type = SchemaType.INTEGER)),
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    public RestResponse<ExportJob> createVtkImageExport(
            @Parameter(description = IDEMPOTENCY_KEY_DESCRIPTION, schema = @Schema(type = SchemaType.STRING, maxLength = 200))
            @HeaderParam(ExportJobsService.IDEMPOTENCY_KEY) String idempotencyKey,
            VolumeExportRequest body)
            throws DataAccessException, SQLException, ExportJobsService.TooManyActiveExports {
        return create("vtk-image", body, idempotencyKey);
    }

    @POST
    @Path("vtk-unstructured")
    @Consumes(MediaType.APPLICATION_JSON)
    @Produces(MediaType.APPLICATION_JSON)
    @Operation(operationId = "createVtkUnstructuredExport", summary = "Export VTK unstructured meshes",
            description = "VTK unstructured meshes, zipped (RasterExporter), of one job; nothing beyond the shared fields. " + CREATE_DESCRIPTION)
    @RequestBody(required = true, content = @Content(mediaType = MediaType.APPLICATION_JSON,
            schema = @Schema(implementation = VolumeExportRequest.class)))
    @APIResponse(responseCode = "202", description = ACCEPTED,
            headers = @Header(name = HttpHeaders.LOCATION, description = "The job: GET it for its status.",
                    schema = @Schema(type = SchemaType.STRING)),
            content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = ExportJob.class)))
    @APIResponse(responseCode = "200", description = REPLAYED,
            headers = @Header(name = HttpHeaders.LOCATION, description = "The job: GET it for its status.",
                    schema = @Schema(type = SchemaType.STRING)),
            content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = ExportJob.class)))
    @APIResponse(responseCode = "400", description = BAD_REQUEST,
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "401", description = UNAUTHENTICATED,
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "403", description = NOT_LINKED,
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "404", description = CREATE_NOT_FOUND,
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "411", description = LENGTH_REQUIRED,
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "413", description = TOO_LARGE,
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "415", description = UNSUPPORTED_MEDIA,
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "422", description = KEY_REUSED,
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "429", description = TOO_MANY_ACTIVE,
            headers = @Header(name = "Retry-After", description = "Seconds to wait before retrying.",
                    schema = @Schema(type = SchemaType.INTEGER)),
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "500", description = INTERNAL,
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "503", description = CREATE_UNAVAILABLE,
            headers = @Header(name = "Retry-After", description = "Seconds to wait before retrying.",
                    schema = @Schema(type = SchemaType.INTEGER)),
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    public RestResponse<ExportJob> createVtkUnstructuredExport(
            @Parameter(description = IDEMPOTENCY_KEY_DESCRIPTION, schema = @Schema(type = SchemaType.STRING, maxLength = 200))
            @HeaderParam(ExportJobsService.IDEMPOTENCY_KEY) String idempotencyKey,
            VolumeExportRequest body)
            throws DataAccessException, SQLException, ExportJobsService.TooManyActiveExports {
        return create("vtk-unstructured", body, idempotencyKey);
    }

    @POST
    @Path("ply")
    @Consumes(MediaType.APPLICATION_JSON)
    @Produces(MediaType.APPLICATION_JSON)
    @Operation(operationId = "createPlyExport", summary = "Export PLY surfaces",
            description = "PLY surfaces with textures, zipped (RasterExporter), of one job, with one display per variable. " + CREATE_DESCRIPTION)
    @RequestBody(required = true, content = @Content(mediaType = MediaType.APPLICATION_JSON,
            schema = @Schema(implementation = VolumeExportRequest.class)))
    @APIResponse(responseCode = "202", description = ACCEPTED,
            headers = @Header(name = HttpHeaders.LOCATION, description = "The job: GET it for its status.",
                    schema = @Schema(type = SchemaType.STRING)),
            content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = ExportJob.class)))
    @APIResponse(responseCode = "200", description = REPLAYED,
            headers = @Header(name = HttpHeaders.LOCATION, description = "The job: GET it for its status.",
                    schema = @Schema(type = SchemaType.STRING)),
            content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = ExportJob.class)))
    @APIResponse(responseCode = "400", description = BAD_REQUEST,
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "401", description = UNAUTHENTICATED,
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "403", description = NOT_LINKED,
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "404", description = CREATE_NOT_FOUND,
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "411", description = LENGTH_REQUIRED,
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "413", description = TOO_LARGE,
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "415", description = UNSUPPORTED_MEDIA,
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "422", description = KEY_REUSED,
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "429", description = TOO_MANY_ACTIVE,
            headers = @Header(name = "Retry-After", description = "Seconds to wait before retrying.",
                    schema = @Schema(type = SchemaType.INTEGER)),
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "500", description = INTERNAL,
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "503", description = CREATE_UNAVAILABLE,
            headers = @Header(name = "Retry-After", description = "Seconds to wait before retrying.",
                    schema = @Schema(type = SchemaType.INTEGER)),
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    public RestResponse<ExportJob> createPlyExport(
            @Parameter(description = IDEMPOTENCY_KEY_DESCRIPTION, schema = @Schema(type = SchemaType.STRING, maxLength = 200))
            @HeaderParam(ExportJobsService.IDEMPOTENCY_KEY) String idempotencyKey,
            VolumeExportRequest body)
            throws DataAccessException, SQLException, ExportJobsService.TooManyActiveExports {
        return create("ply", body, idempotencyKey);
    }

    @POST
    @Path("n5")
    @Consumes(MediaType.APPLICATION_JSON)
    @Produces(MediaType.APPLICATION_JSON)
    @Operation(operationId = "createN5Export", summary = "Export an N5 dataset",
            description = "An N5 dataset of one job (N5Exporter), with a compression, a dataset name and the sub-volume names. It is read in place at the job's n5 location, never downloaded. " + CREATE_DESCRIPTION)
    @RequestBody(required = true, content = @Content(mediaType = MediaType.APPLICATION_JSON,
            schema = @Schema(implementation = N5DatasetExportRequest.class)))
    @APIResponse(responseCode = "202", description = ACCEPTED,
            headers = @Header(name = HttpHeaders.LOCATION, description = "The job: GET it for its status.",
                    schema = @Schema(type = SchemaType.STRING)),
            content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = ExportJob.class)))
    @APIResponse(responseCode = "200", description = REPLAYED,
            headers = @Header(name = HttpHeaders.LOCATION, description = "The job: GET it for its status.",
                    schema = @Schema(type = SchemaType.STRING)),
            content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = ExportJob.class)))
    @APIResponse(responseCode = "400", description = BAD_REQUEST,
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "401", description = UNAUTHENTICATED,
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "403", description = NOT_LINKED,
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "404", description = CREATE_NOT_FOUND,
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "411", description = LENGTH_REQUIRED,
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "413", description = TOO_LARGE,
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "415", description = UNSUPPORTED_MEDIA,
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "422", description = KEY_REUSED,
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "429", description = TOO_MANY_ACTIVE,
            headers = @Header(name = "Retry-After", description = "Seconds to wait before retrying.",
                    schema = @Schema(type = SchemaType.INTEGER)),
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "500", description = INTERNAL,
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "503", description = CREATE_UNAVAILABLE,
            headers = @Header(name = "Retry-After", description = "Seconds to wait before retrying.",
                    schema = @Schema(type = SchemaType.INTEGER)),
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    public RestResponse<ExportJob> createN5Export(
            @Parameter(description = IDEMPOTENCY_KEY_DESCRIPTION, schema = @Schema(type = SchemaType.STRING, maxLength = 200))
            @HeaderParam(ExportJobsService.IDEMPOTENCY_KEY) String idempotencyKey,
            N5DatasetExportRequest body)
            throws DataAccessException, SQLException, ExportJobsService.TooManyActiveExports {
        return create("n5", body, idempotencyKey);
    }

    // ------------------------------------------------------------------ X2

    @GET
    @Path("{exportJobId}")
    @Produces(MediaType.APPLICATION_JSON)
    @Operation(operationId = "getExport", summary = "Get an export job",
            description = "Returns one of the caller's export jobs: its state, progress and, once completed, its file "
                    + "(or N5 location). Only the job's creator can read it. The ETag changes whenever the job does; "
                    + "send it back in If-None-Match to get 304 while it has not changed.")
    @Parameter(name = "exportJobId", description = "The job's id, as X1 answered it.",
            schema = @Schema(type = SchemaType.STRING, example = "4611686018427387904"))
    @APIResponse(responseCode = "200", description = "The job.",
            headers = {
                    @Header(name = HttpHeaders.ETAG, description = "Its version, quoted.",
                            schema = @Schema(type = SchemaType.STRING)),
                    @Header(name = HttpHeaders.CACHE_CONTROL, description = "private, no-cache: revalidate before reuse.",
                            schema = @Schema(type = SchemaType.STRING))},
            content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = ExportJob.class)))
    @APIResponse(responseCode = "304", description = "Not modified: If-None-Match names the current version.",
            headers = {
                    @Header(name = HttpHeaders.ETAG, description = "Its version, quoted.",
                            schema = @Schema(type = SchemaType.STRING)),
                    @Header(name = HttpHeaders.CACHE_CONTROL, description = "private, no-cache: revalidate before reuse.",
                            schema = @Schema(type = SchemaType.STRING))})
    @APIResponse(responseCode = "401", description = UNAUTHENTICATED,
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "403", description = NOT_LINKED,
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "404", description = "Problem not-found: no job of the caller's has this id (another "
            + "user's job, an admin's included, is not found either); also when this server does not serve exports.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "500", description = INTERNAL,
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    public RestResponse<ExportJob> getExport(
            @PathParam("exportJobId") String exportJobId,
            @Parameter(description = "The ETag of a copy the caller already has; 304 if it has not changed since.",
                    example = "\"51be0f9a2c7d4e18\"")
            @HeaderParam(HttpHeaders.IF_NONE_MATCH) String ifNoneMatch) throws DataAccessException, SQLException {
        requireServed();
        User caller = callers.requireLinkedUser(securityIdentity);
        ExportJob job = service.get(caller, exportJobId);
        String version = service.version(job);
        if (ifNoneMatch != null && DatasetInfoResource.matches(ifNoneMatch, version)) {
            return MeshResource.notModified(version);
        }
        return RestResponse.ResponseBuilder.ok(job, MediaType.APPLICATION_JSON_TYPE).tag(new EntityTag(version))
                .header(HttpHeaders.CACHE_CONTROL, DatasetInfoResource.CACHE_CONTROL).build();
    }

    // ------------------------------------------------------------------ X3

    @GET
    @Path("{exportJobId}/file/{fileName}")
    @Produces({"application/zip", "application/x-hdf5", "video/quicktime", "image/gif", "image/jpeg",
            MediaType.APPLICATION_OCTET_STREAM, MediaType.APPLICATION_JSON})
    @Operation(operationId = "getExportFile", summary = "Download an export's file",
            description = "Returns a completed export's file (its name is the job's file.fileName), with its media type "
                    + "and Content-Disposition: attachment. One byte range may be asked for with Range (206). Only the "
                    + "job's creator can download it, and only while they can still read every simulation the export "
                    + "read. Files are removed 30 days after completion (then 410). An N5 export has no file (404): it "
                    + "is read at its n5 location.")
    @Parameter(name = "exportJobId", description = "The job's id.",
            schema = @Schema(type = SchemaType.STRING, example = "4611686018427387904"))
    @Parameter(name = "fileName", description = "The job's file name (file.fileName).",
            schema = @Schema(type = SchemaType.STRING, example = "SimID_301234567_0__exported.zip"))
    @APIResponse(responseCode = "200", description = "The file.",
            headers = {
                    @Header(name = HttpHeaders.ETAG, description = "The file's version, quoted.",
                            schema = @Schema(type = SchemaType.STRING)),
                    @Header(name = HttpHeaders.CACHE_CONTROL, description = "private, no-cache.",
                            schema = @Schema(type = SchemaType.STRING)),
                    @Header(name = "Accept-Ranges", description = "bytes.", schema = @Schema(type = SchemaType.STRING)),
                    @Header(name = "Content-Disposition", description = "attachment, with the file name.",
                            schema = @Schema(type = SchemaType.STRING))},
            content = {
                    @Content(mediaType = "application/zip", schema = @Schema(type = SchemaType.STRING, format = "binary")),
                    @Content(mediaType = "application/x-hdf5", schema = @Schema(type = SchemaType.STRING, format = "binary")),
                    @Content(mediaType = "video/quicktime", schema = @Schema(type = SchemaType.STRING, format = "binary")),
                    @Content(mediaType = "image/gif", schema = @Schema(type = SchemaType.STRING, format = "binary")),
                    @Content(mediaType = "image/jpeg", schema = @Schema(type = SchemaType.STRING, format = "binary")),
                    @Content(mediaType = MediaType.APPLICATION_OCTET_STREAM,
                            schema = @Schema(type = SchemaType.STRING, format = "binary"))})
    @APIResponse(responseCode = "206", description = "The byte range Range asked for.",
            headers = {
                    @Header(name = "Content-Range", description = "bytes first-last/size.",
                            schema = @Schema(type = SchemaType.STRING)),
                    @Header(name = HttpHeaders.ETAG, description = "The file's version, quoted.",
                            schema = @Schema(type = SchemaType.STRING))},
            content = {
                    @Content(mediaType = "application/zip", schema = @Schema(type = SchemaType.STRING, format = "binary")),
                    @Content(mediaType = "application/x-hdf5", schema = @Schema(type = SchemaType.STRING, format = "binary")),
                    @Content(mediaType = "video/quicktime", schema = @Schema(type = SchemaType.STRING, format = "binary")),
                    @Content(mediaType = "image/gif", schema = @Schema(type = SchemaType.STRING, format = "binary")),
                    @Content(mediaType = "image/jpeg", schema = @Schema(type = SchemaType.STRING, format = "binary")),
                    @Content(mediaType = MediaType.APPLICATION_OCTET_STREAM,
                            schema = @Schema(type = SchemaType.STRING, format = "binary"))})
    @APIResponse(responseCode = "304", description = "Not modified: If-None-Match names the file's current version.",
            headers = @Header(name = HttpHeaders.ETAG, description = "The file's version, quoted.",
                    schema = @Schema(type = SchemaType.STRING)))
    @APIResponse(responseCode = "401", description = UNAUTHENTICATED,
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "403", description = NOT_LINKED,
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "404", description = "Problem not-found: no job of the caller's has this id, the file "
            + "name is not the job's, the job is an N5 export, or a simulation it read is no longer readable by the "
            + "caller; also when this server does not serve exports.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "409", description = "Problem not-complete: the export has not completed (or failed).",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "410", description = "Problem export-expired: the file was removed after its retention "
            + "time; export again.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "416", description = "Problem about:blank: the range starts past the file's end.",
            headers = @Header(name = "Content-Range", description = "bytes */size.", schema = @Schema(type = SchemaType.STRING)),
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "500", description = INTERNAL,
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "503", description = "Problem service-unavailable: storage did not answer in time.",
            headers = @Header(name = "Retry-After", description = "Seconds to wait before retrying.",
                    schema = @Schema(type = SchemaType.INTEGER)),
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    public Response getExportFile(
            @PathParam("exportJobId") String exportJobId,
            @PathParam("fileName") String fileName,
            @Parameter(description = "One byte range: bytes=first-last, bytes=first- or bytes=-suffixLength. Several "
                    + "ranges, or one that is not valid, get the whole file.", example = "bytes=0-1048575")
            @HeaderParam("Range") String range,
            @Parameter(description = "With Range: the ETag the range must belong to; another version gets the whole file.")
            @HeaderParam("If-Range") String ifRange,
            @Parameter(description = "The ETag of a copy the caller already has; 304 if it has not changed since.")
            @HeaderParam(HttpHeaders.IF_NONE_MATCH) String ifNoneMatch,
            @Context jakarta.ws.rs.core.Request request) throws DataAccessException, SQLException {
        requireServed();
        User caller = callers.requireLinkedUser(securityIdentity);
        ExportJobsService.Download download = service.download(caller, exportJobId, fileName);
        long id = ExportJobsService.parseId(exportJobId);
        String version = download.version(id);
        String tag = "\"" + version + "\"";
        if (ifNoneMatch != null && DatasetInfoResource.matches(ifNoneMatch, version)) {
            return Response.notModified(new EntityTag(version)).header(HttpHeaders.CACHE_CONTROL,
                    DatasetInfoResource.CACHE_CONTROL).build();
        }
        long size = download.size();
        long[] span = ifRange != null && !ifRange.trim().equals(tag) ? null : ByteRange.parse(range, size);
        if (span == ByteRange.UNSATISFIABLE) {
            return Response.fromResponse(problemResponses.aboutBlank(416, "Range Not Satisfiable"))
                    .header("Content-Range", "bytes */" + size).build();
        }
        long first = span == null ? 0 : span[0];
        long length = span == null ? size : span[1] - span[0] + 1;
        Response.ResponseBuilder builder = Response.status(span == null ? 200 : 206);
        if (!"HEAD".equals(request.getMethod())) {
            // a HEAD runs this method too, and its entity is never written: the file is opened only for a GET, or
            // the channel would never be closed
            FileChannel channel = service.open(download.file(), id);
            StreamingOutput body = out -> stream(channel, first, length, id, out);
            builder.entity(body);
        }
        builder.type(download.mediaType())
                .tag(new EntityTag(version))
                .header(HttpHeaders.CACHE_CONTROL, DatasetInfoResource.CACHE_CONTROL)
                .header("Accept-Ranges", "bytes")
                .header("Content-Disposition", "attachment; filename=\"" + download.fileName() + "\"")
                .header(HttpHeaders.CONTENT_LENGTH, length);
        if (span != null) {
            builder.header("Content-Range", "bytes " + span[0] + "-" + span[1] + "/" + size);
        }
        return builder.build();
    }

    /**
     * Writes {@code length} bytes from {@code first}, a chunk at a time, each read on a storage worker. A chunk the
     * workers refuse (busy, or storage slow) is asked for again for up to {@link #CHUNK_RETRY_NANOS}; after that, or when
     * the file ends early, the response is cut short (its {@code Content-Length} was sent, so the client sees it as
     * incomplete).
     */
    private void stream(FileChannel channel, long first, long length, long id, OutputStream out) throws IOException {
        try (channel) {
            long position = first;
            long end = first + length;
            while (position < end) {
                int n = (int) Math.min(CHUNK, end - position);
                byte[] bytes = readChunk(channel, position, n, id);
                if (bytes.length == 0) {
                    throw new IOException("export file " + id + " ended at " + position + " of " + end);
                }
                out.write(bytes);
                position += bytes.length;
            }
            out.flush();
        }
    }

    private byte[] readChunk(FileChannel channel, long position, int n, long id) throws IOException {
        long deadline = System.nanoTime() + CHUNK_RETRY_NANOS;
        while (true) {
            try {
                return service.readChunk(channel, position, n, id);
            } catch (ServiceUnavailableException e) {
                if (System.nanoTime() > deadline) {
                    throw new IOException("export file " + id + ": storage did not answer", e);
                }
                try {
                    Thread.sleep(100);
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    throw new IOException("interrupted", ie);
                }
            } catch (DataAccessException e) {
                throw new IOException("export file " + id + " could not be read", e);
            }
        }
    }

    /** A single byte range (RFC 9110 §14.1.2). */
    static final class ByteRange {
        /** A range that starts past the end. */
        static final long[] UNSATISFIABLE = new long[0];

        /** {@code [first, last]}; null for none, several, or one that is not valid (the whole file is sent). */
        static long[] parse(String header, long size) {
            if (header == null) {
                return null;
            }
            String h = header.trim();
            if (!h.regionMatches(true, 0, "bytes=", 0, 6)) {
                return null;
            }
            String spec = h.substring(6).trim();
            if (spec.contains(",")) {
                return null;
            }
            int dash = spec.indexOf('-');
            if (dash < 0) {
                return null;
            }
            String a = spec.substring(0, dash).trim();
            String b = spec.substring(dash + 1).trim();
            try {
                if (a.isEmpty()) {
                    if (b.isEmpty()) {
                        return null;
                    }
                    long suffix = Long.parseLong(b);
                    if (suffix <= 0) {
                        return suffix == 0 ? UNSATISFIABLE : null;
                    }
                    if (size == 0) {
                        return UNSATISFIABLE;
                    }
                    return new long[]{Math.max(0, size - suffix), size - 1};
                }
                long first = Long.parseLong(a);
                long last = b.isEmpty() ? Long.MAX_VALUE : Long.parseLong(b);
                if (first < 0 || last < first) {
                    return null;
                }
                if (first >= size) {
                    return UNSATISFIABLE;
                }
                return new long[]{first, Math.min(last, size - 1)};
            } catch (NumberFormatException e) {
                return null;
            }
        }
    }

    // ------------------------------------------------------------------ helpers

    /** X1's {@code 429} (CD-93): {@code too-many-requests}, reason {@code active-exports}, {@code Retry-After}. */
    @ServerExceptionMapper
    public Response tooManyActive(ExportJobsService.TooManyActiveExports e) {
        return problemResponses.tooManyRequests("You already have " + e.active + " exports that have not finished; wait "
                + "for one to finish.", ExportJobsService.REASON_ACTIVE_EXPORTS, ExportJobsService.ACTIVE_RETRY_AFTER_SECONDS);
    }

    private RestResponse<ExportJob> create(String path, Object body, String idempotencyKey)
            throws DataAccessException, SQLException, ExportJobsService.TooManyActiveExports {
        requireServed();
        User caller = callers.requireLinkedUser(securityIdentity);
        ExportJobsService.Accepted accepted = service.create(caller, path, body, idempotencyKey);
        ExportJob job = accepted.job();
        URI location = URI.create(ApiV2.PATH + "/data/exports/" + job.exportJobId());
        return RestResponse.ResponseBuilder.create(accepted.created() ? RestResponse.Status.ACCEPTED : RestResponse.Status.OK, job)
                .type(MediaType.APPLICATION_JSON_TYPE).location(location)
                .header(HttpHeaders.CACHE_CONTROL, "no-store").build();
    }

    private void requireServed() {
        if (!served) {
            throw new ProblemException(ProblemType.NOT_FOUND, NOT_SERVED);
        }
    }
}
