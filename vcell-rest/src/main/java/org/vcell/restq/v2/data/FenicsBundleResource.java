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
import jakarta.ws.rs.HeaderParam;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.EntityTag;
import jakarta.ws.rs.core.HttpHeaders;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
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
import org.vcell.api.dto.data.FenicsBundleFiles;
import org.vcell.api.dto.data.FenicsBundleFilesQuery;
import org.vcell.api.dto.data.FenicsLocatedSamples;
import org.vcell.api.dto.data.FenicsLocatedSamplesQuery;
import org.vcell.api.dto.data.FenicsSamples;
import org.vcell.api.dto.data.FenicsSamplesQuery;
import org.vcell.api.dto.problem.FieldError;
import org.vcell.api.dto.problem.Problem;
import org.vcell.api.dto.problem.ProblemType;
import org.vcell.api.mapping.arrow.ArrowStream;
import org.vcell.api.mapping.data.FenicsBundleMapper;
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
 * The files of a FEniCSx results bundle, as thin v2 desktop transport for the 3D viewer
 * (docs/api-v2-3d-viewer-data-design.md §4 B1-B4, VD-2; build step 5): {@code GET …/fenics-bundle/file?path=} (RPC
 * {@code getFenicsBundleFile}, D9), and {@code POST …/fenics-bundle/files/query} (D12), {@code …/samples/query} (D11)
 * and {@code …/located-samples/query} (D10). The work is {@link FenicsBundleReader}'s, on the data area's storage
 * workers. <b>Not a stable public contract:</b> these follow the bundle's layout, which is the FEniCSx solver's
 * (vcell-fenics ADR 010); the hosted viewer gets semantic routes instead (hosted-viewer design R4).
 *
 * <p><b>Why POST</b> (style §1.2 condition 1): B2 takes up to 256 paths, B3 up to 65,536 indices, B4 up to 4,096
 * points; all three are safe and side-effect free. Their bodies are limited to {@value #MAX_BODY_BYTES} bytes before
 * they are read ({@link FieldValuesQueryBodyLimit}). Not cached by HTTP: no {@code ETag}.
 *
 * <p><b>Access</b> is {@link FieldValuesResource}'s: the same resolution before any storage read, the anonymous switch.
 */
@Path(ApiV2.PATH + "/data/simulations/{simulationId}/jobs/{jobIndex}/fenics-bundle")
@Tag(name = ApiV2.TAG_SIMULATION_DATA, description = ApiV2.TAG_SIMULATION_DATA_DESCRIPTION)
@PermitAll
public class FenicsBundleResource {

    private static final String PROBLEM = Problem.MEDIA_TYPE;

    /** The largest body of a bundle query, refused before it is read ({@link FieldValuesQueryBodyLimit}). */
    public static final long MAX_BODY_BYTES = 1L << 20;

    static final String TRANSPORT = " Desktop transport: the bundle's layout is the FEniCSx solver's, not a stable "
            + "public contract; it may change with the solver.";

    /** A query body over {@link #MAX_BODY_BYTES}: {@code 413}, as every cap (CD-30, CD-106; was {@code 400 too-many}). */
    static final String BODY_TOO_LARGE = "Problem request-too-large: a body over 1 MB (code too-many on field body). ";

    static final String NOT_BUNDLE = "the results are not FEniCSx results (code unsupported-format)";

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

    // ------------------------------------------------------------------ B1

    @GET
    @Path("file")
    @Produces({MediaType.APPLICATION_OCTET_STREAM, MediaType.APPLICATION_XML, MediaType.APPLICATION_JSON})
    @SecurityRequirementsSet(@SecurityRequirement(name = "openId"))
    @SecurityRequirementsSet
    @Operation(operationId = "getFenicsBundleFile",
            extensions = @Extension(name = Transitional.EXTENSION, value = "true", parseValue = true),
            summary = "Get one file of a job's FEniCSx results bundle",
            description = Transitional.PORT_OF + "RPC D9 `getFenicsBundleFile`" + Transitional.NOT_FINAL
                    + "Returns one file of a job's FEniCSx results bundle, by its path relative to the bundle, its "
                    + "bytes unchanged: a .vtu mesh as application/xml, the bundle's .zattrs, .zarray and .zgroup "
                    + "metadata as application/json, anything else (zlib-compressed array chunks) as "
                    + "application/octet-stream. A file the bundle does not have (yet) is 404 not-found: normal for a "
                    + "chunk a running solver has not written. Files over the server's size limit are 413. Readable by "
                    + "whoever can read the dataset's info. The ETag depends on the file's size and modification time: "
                    + "a written chunk never changes, while the bundle's manifest changes as a run writes." + TRANSPORT)
    @Parameter(name = "simulationId", description = "The simulation.",
            schema = @Schema(type = SchemaType.STRING, example = "301234567"))
    @Parameter(name = SimulationIds.JOB_INDEX, description = "The job's index, from 0: its parameter scan point.",
            schema = @Schema(type = SchemaType.STRING, example = "0"))
    @APIResponse(responseCode = "200", description = "The file's bytes.",
            headers = {
                    @Header(name = HttpHeaders.ETAG, description = "The file's version, quoted.",
                            schema = @Schema(type = SchemaType.STRING)),
                    @Header(name = HttpHeaders.CACHE_CONTROL, description = "private, no-cache: revalidate before reuse.",
                            schema = @Schema(type = SchemaType.STRING))},
            content = {
                    @Content(mediaType = MediaType.APPLICATION_OCTET_STREAM, schema = @Schema(type = SchemaType.STRING, format = "binary")),
                    @Content(mediaType = MediaType.APPLICATION_XML, schema = @Schema(type = SchemaType.STRING, format = "binary")),
                    @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(type = SchemaType.STRING, format = "binary"))})
    @APIResponse(responseCode = "304", description = "Not modified: If-None-Match names the file's current version.",
            headers = {
                    @Header(name = HttpHeaders.ETAG, description = "The file's version, quoted.",
                            schema = @Schema(type = SchemaType.STRING)),
                    @Header(name = HttpHeaders.CACHE_CONTROL, description = "private, no-cache: revalidate before reuse.",
                            schema = @Schema(type = SchemaType.STRING))})
    @APIResponse(responseCode = "400", description = "Problem validation-failed: an id in the path is not valid (code "
            + "invalid-id); path is missing (code required); path is sent more than once, is not a plain path relative "
            + "to the bundle, escapes it or is not a regular file of it (code invalid-value); " + NOT_BUNDLE + ".",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "401", description = VtuResource.UNAUTHENTICATED,
            headers = @Header(name = "WWW-Authenticate", description = "Bearer", schema = @Schema(type = SchemaType.STRING)),
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "403", description = VtuResource.FORBIDDEN,
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "404", description = VtuResource.NOT_FOUND + " Problem not-found also when the bundle "
            + "has no such file (yet).",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "413", description = "Problem too-large: the file is larger than one response may carry."
            + DataShare.ANONYMOUS_TOO_LARGE_DESCRIPTION,
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "500", description = "Problem internal-error: unexpected server error, such as a file "
            + "that cannot be read.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "503", description = VtuResource.UNAVAILABLE,
            headers = @Header(name = "Retry-After", description = "Seconds to wait before retrying.",
                    schema = @Schema(type = SchemaType.INTEGER)),
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    public Response getFenicsBundleFile(
            @PathParam("simulationId") String simulationId,
            @PathParam(SimulationIds.JOB_INDEX) String jobIndex,
            @Parameter(required = true, description = "The file's path relative to the bundle, such as cyto/u/3.0 or "
                    + ".zattrs.", example = "cyto/u/3.0")
            @QueryParam(FenicsBundleMapper.PATH_PARAM) String path,
            @Parameter(description = "The ETag of a copy the caller already has; 304 if the file has not changed since.",
                    example = "\"51be0f9a2c7d4e18\"")
            @HeaderParam(HttpHeaders.IF_NONE_MATCH) String ifNoneMatch,
            @Context HttpHeaders headers) throws DataAccessException, SQLException {
        ResolvedDataset dataset = resolve(simulationId, jobIndex,
                FenicsBundleMapper.validateFileQuery(routingContext.queryParam(FenicsBundleMapper.PATH_PARAM)));
        if (MeshResource.hasConditions(headers) && !MeshResource.hasStar(headers)) {
            String version = store.fenicsBundleFileVersion(dataset, path);
            if (MeshResource.conditionsMatch(headers, version)) {
                return MeshResource.notModified(version).toResponse();
            }
        }
        return streamed(routingContext, () -> store.fenicsBundleFile(dataset, path), MeshResource.hasStar(headers))
                .toResponse();
    }

    /** A file read. */
    @FunctionalInterface
    interface FileReadSource {
        FileRead read() throws DataAccessException;
    }

    /**
     * A streamed file response (B1, M1): its reservation's release registered before the read, a response ended when the
     * read returns released at once, the write deadline closing the connection; {@code star} answers {@code 304} for a
     * file that exists ({@code If-None-Match: *}).
     */
    static <T> RestResponse<T> streamed(RoutingContext routingContext, FileReadSource source, boolean star)
            throws DataAccessException {
        HttpServerResponse response = routingContext.response();
        AtomicReference<FileRead> held = new AtomicReference<>();
        routingContext.addEndHandler(ended -> {
            FileRead r = held.get();
            if (r != null) {
                r.close();
            }
        });
        FileRead read = source.read();
        held.set(read);
        if (response.ended() || response.closed()) {
            read.close();
        }
        if (star) {
            read.close();
            return MeshResource.notModified(read.version());
        }
        try {
            read.onWriteDeadline(() -> VtuResource.reset(response));
            return MeshResource.typed(RestResponse.ResponseBuilder.ok(read.body(), MediaType.valueOf(read.mediaType()))
                    .tag(new EntityTag(read.version()))
                    .header(HttpHeaders.CACHE_CONTROL, DatasetInfoResource.CACHE_CONTROL)
                    .header(HttpHeaders.VARY, MeshResource.VARY).build());
        } catch (RuntimeException | Error e) {
            read.close();
            throw e;
        }
    }

    // ------------------------------------------------------------------ B2

    @POST
    @Path("files/query")
    @Consumes(MediaType.APPLICATION_JSON)
    @Produces({MediaType.APPLICATION_JSON, ArrowStream.MEDIA_TYPE})
    @SecurityRequirementsSet(@SecurityRequirement(name = "openId"))
    @SecurityRequirementsSet
    @Operation(operationId = "queryFenicsBundleFiles",
            extensions = @Extension(name = Transitional.EXTENSION, value = "true", parseValue = true),
            summary = "Get several files of a job's FEniCSx results bundle",
            description = Transitional.PORT_OF + "RPC D12 `getFenicsBundleFiles`" + Transitional.NOT_FINAL
                    + "Returns files of a job's FEniCSx results bundle, by their paths relative to the bundle (1 to "
                    + "256): for the longest prefix of the paths that fits in one reply (8 MB of files, the first file "
                    + "always), one entry per path in request order, without content where the bundle has no such file "
                    + "(yet); the client asks again for the rest. As an Arrow IPC stream (Accept: "
                    + "application/vnd.apache.arrow.stream; columns 'path' (string) and 'content' (binary, null when "
                    + "absent); the schema metadata carries vcell.rowCount, which a reader must check) or as JSON (the "
                    + "files in base64, within the JSON limit of bytes). A safe, side-effect-free query: POST only "
                    + "because its body may be long. Readable by whoever can read the dataset's info; not cached." + TRANSPORT)
    @Parameter(name = "simulationId", description = "The simulation.",
            schema = @Schema(type = SchemaType.STRING, example = "301234567"))
    @Parameter(name = SimulationIds.JOB_INDEX, description = "The job's index, from 0: its parameter scan point.",
            schema = @Schema(type = SchemaType.STRING, example = "0"))
    @RequestBody(required = true, content = @Content(mediaType = MediaType.APPLICATION_JSON,
            schema = @Schema(implementation = FenicsBundleFilesQuery.class)))
    @APIResponse(responseCode = "200", description = "The files of a prefix of the paths.",
            headers = @Header(name = HttpHeaders.CACHE_CONTROL, description = "private, no-cache.",
                    schema = @Schema(type = SchemaType.STRING)),
            content = {
                    @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = FenicsBundleFiles.class)),
                    @Content(mediaType = ArrowStream.MEDIA_TYPE, schema = @Schema(type = SchemaType.STRING, format = "binary"))})
    @APIResponse(responseCode = "400", description = "Problem bad-request: the body is not JSON of this shape. Problem "
            + "validation-failed: an id in the path is not valid (code invalid-id); paths is missing or empty (code "
            + "required); more than 256 paths (code too-many); a path is not a plain path relative "
            + "to the bundle, escapes it or is not a regular file of it (code invalid-value); " + NOT_BUNDLE + ".",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "401", description = VtuResource.UNAUTHENTICATED,
            headers = @Header(name = "WWW-Authenticate", description = "Bearer", schema = @Schema(type = SchemaType.STRING)),
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "403", description = VtuResource.FORBIDDEN,
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "404", description = VtuResource.NOT_FOUND,
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "406", description = "Problem about:blank: neither JSON nor the Arrow stream is acceptable.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "411", description = "Problem about:blank: the request has no Content-Length (a chunked "
            + "body); send the body with its length.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "413", description = BODY_TOO_LARGE + "Problem too-large: a file is larger than one "
            + "response may carry, or than the JSON limit (ask for application/vnd.apache.arrow.stream)."
            + DataShare.ANONYMOUS_TOO_LARGE_DESCRIPTION,
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "415", description = "Problem about:blank: the body is not application/json.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "500", description = "Problem internal-error: unexpected server error, such as a file "
            + "that cannot be read.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "503", description = VtuResource.UNAVAILABLE,
            headers = @Header(name = "Retry-After", description = "Seconds to wait before retrying.",
                    schema = @Schema(type = SchemaType.INTEGER)),
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    public RestResponse<FenicsBundleFiles> queryFenicsBundleFiles(
            @PathParam("simulationId") String simulationId,
            @PathParam(SimulationIds.JOB_INDEX) String jobIndex,
            FenicsBundleFilesQuery query,
            @Context HttpHeaders headers) throws DataAccessException, SQLException {
        BulkRepresentations.Form form = representations.negotiate(headers);
        ResolvedDataset dataset = resolve(simulationId, jobIndex, bodyErrors(FenicsBundleMapper.validate(query)));
        HeldRead<byte[][]> read = held(routingContext, () -> store.fenicsBundleFiles(dataset, query, form));
        List<String> paths = query.paths();
        return answer(routingContext, read, form, files -> FenicsBundleMapper.filesToArrow(paths, files),
                files -> FenicsBundleMapper.filesToDto(paths, files));
    }

    // ------------------------------------------------------------------ B3

    @POST
    @Path("samples/query")
    @Consumes(MediaType.APPLICATION_JSON)
    @Produces({MediaType.APPLICATION_JSON, ArrowStream.MEDIA_TYPE})
    @SecurityRequirementsSet(@SecurityRequirement(name = "openId"))
    @SecurityRequirementsSet
    @Operation(operationId = "queryFenicsBundleSamples",
            extensions = @Extension(name = Transitional.EXTENSION, value = "true", parseValue = true),
            summary = "Get some values of some arrays of a job's FEniCSx "
            + "results bundle",
            description = Transitional.PORT_OF + "RPC D11 `getFenicsBundleSamples`" + Transitional.NOT_FINAL
                    + "Returns, for each array (1 to 16, relative to the bundle, all of one row length), at each "
                    + "row (1 to 1,000), its values at the indices (1 to 65,536, strictly increasing), decoded on the "
                    + "server, for the longest prefix of the rows that fits in one reply (2^20 values for Arrow, the JSON "
                    + "limit for JSON); the client asks again for the rest. An unwritten row holds the array's fill "
                    + "value and is marked unwritten. As an Arrow IPC stream (Accept: application/vnd.apache.arrow.stream; "
                    + "one row per (array, answered row), array-major, with columns 'array' (int32, an index into "
                    + "arrays), 'row' (int32), 'written' (bool) and 'values' (fixed-size list of float64, one per index); "
                    + "the schema metadata carries vcell.arrays, vcell.indices and vcell.rowCount, which a reader must "
                    + "check) or as JSON. A safe, side-effect-free query: POST only because its body may be long. "
                    + "Readable by whoever can read the dataset's info; not cached." + TRANSPORT)
    @Parameter(name = "simulationId", description = "The simulation.",
            schema = @Schema(type = SchemaType.STRING, example = "301234567"))
    @Parameter(name = SimulationIds.JOB_INDEX, description = "The job's index, from 0: its parameter scan point.",
            schema = @Schema(type = SchemaType.STRING, example = "0"))
    @RequestBody(required = true, content = @Content(mediaType = MediaType.APPLICATION_JSON,
            schema = @Schema(implementation = FenicsSamplesQuery.class)))
    @APIResponse(responseCode = "200", description = "The samples of a prefix of the rows.",
            headers = @Header(name = HttpHeaders.CACHE_CONTROL, description = "private, no-cache.",
                    schema = @Schema(type = SchemaType.STRING)),
            content = {
                    @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = FenicsSamples.class)),
                    @Content(mediaType = ArrowStream.MEDIA_TYPE, schema = @Schema(type = SchemaType.STRING, format = "binary"))})
    @APIResponse(responseCode = "400", description = "Problem bad-request: the body is not JSON of this shape. Problem "
            + "validation-failed: an id in the path is not valid (code invalid-id); arrays, indices or rows is missing "
            + "or empty (code required); more than 16 arrays, 65,536 indices or 1,000 rows (code too-many)"
            + "; an array path is not a plain relative path or names no array of the bundle, indices are not "
            + "strictly increasing from 0 or lie outside a row, the arrays' rows differ in length, or a row is "
            + "negative (code invalid-value); a row is past the arrays' rows (code "
            + "out-of-range); " + NOT_BUNDLE + ".",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "401", description = VtuResource.UNAUTHENTICATED,
            headers = @Header(name = "WWW-Authenticate", description = "Bearer", schema = @Schema(type = SchemaType.STRING)),
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "403", description = VtuResource.FORBIDDEN,
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "404", description = VtuResource.NOT_FOUND,
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "406", description = "Problem about:blank: neither JSON nor the Arrow stream is acceptable.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "411", description = "Problem about:blank: the request has no Content-Length (a chunked "
            + "body); send the body with its length.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "413", description = BODY_TOO_LARGE + "Problem too-large: the samples need more server memory than one "
            + "read may hold, or one row of the JSON form is more values than one JSON reply (ask for Arrow)."
            + DataShare.ANONYMOUS_TOO_LARGE_DESCRIPTION,
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "415", description = "Problem about:blank: the body is not application/json.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "500", description = "Problem internal-error: unexpected server error, such as an array "
            + "that cannot be decoded.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "503", description = VtuResource.UNAVAILABLE,
            headers = @Header(name = "Retry-After", description = "Seconds to wait before retrying.",
                    schema = @Schema(type = SchemaType.INTEGER)),
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    public RestResponse<FenicsSamples> queryFenicsBundleSamples(
            @PathParam("simulationId") String simulationId,
            @PathParam(SimulationIds.JOB_INDEX) String jobIndex,
            FenicsSamplesQuery query,
            @Context HttpHeaders headers) throws DataAccessException, SQLException {
        BulkRepresentations.Form form = representations.negotiate(headers);
        ResolvedDataset dataset = resolve(simulationId, jobIndex, bodyErrors(FenicsBundleMapper.validate(query)));
        HeldRead<org.vcell.solver.fenics.FenicsSamples> read = held(routingContext,
                () -> store.fenicsBundleSamples(dataset, query, form));
        int arrays = query.arrays().size();
        int indices = query.indices().size();
        return answer(routingContext, read, form, s -> FenicsBundleMapper.samplesToArrow(s, arrays, indices),
                FenicsBundleMapper::samplesToDto);
    }

    // ------------------------------------------------------------------ B4

    @POST
    @Path("located-samples/query")
    @Consumes(MediaType.APPLICATION_JSON)
    @Produces(MediaType.APPLICATION_JSON)
    @SecurityRequirementsSet(@SecurityRequirement(name = "openId"))
    @SecurityRequirementsSet
    @Operation(operationId = "queryFenicsBundleLocatedSamples",
            extensions = @Extension(name = Transitional.EXTENSION, value = "true", parseValue = true),
            summary = "Locate points in a job's moving FEniCSx mesh "
            + "row by row",
            description = Transitional.PORT_OF + "RPC D10 `getFenicsBundleLocatedSamples`" + Transitional.NOT_FINAL
                    + "Locates lab-frame points (1 to 4,096, x, y, z) in a moving FEniCSx mesh at each row (1 to "
                    + "1,000), as the desktop locates them, and returns per answered row the cell each point fell in (its "
                    + "index, VTK type and vertices), the located cells' vertices with their positions in that row, and "
                    + "the arrays' values (0 to 16 arrays) at those vertices, for the longest prefix of the rows that fits "
                    + "in one reply's values and work; the client asks again for the rest. A safe, side-effect-free "
                    + "query: POST only because its body may be long. Readable by whoever can read the dataset's info; "
                    + "not cached." + TRANSPORT)
    @Parameter(name = "simulationId", description = "The simulation.",
            schema = @Schema(type = SchemaType.STRING, example = "301234567"))
    @Parameter(name = SimulationIds.JOB_INDEX, description = "The job's index, from 0: its parameter scan point.",
            schema = @Schema(type = SchemaType.STRING, example = "0"))
    @RequestBody(required = true, content = @Content(mediaType = MediaType.APPLICATION_JSON,
            schema = @Schema(implementation = FenicsLocatedSamplesQuery.class)))
    @APIResponse(responseCode = "200", description = "The located samples of a prefix of the rows.",
            headers = @Header(name = HttpHeaders.CACHE_CONTROL, description = "private, no-cache.",
                    schema = @Schema(type = SchemaType.STRING)),
            content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = FenicsLocatedSamples.class)))
    @APIResponse(responseCode = "400", description = "Problem bad-request: the body is not JSON of this shape. Problem "
            + "validation-failed: an id in the path is not valid (code invalid-id); meshPath, coordsPath, arrays, points "
            + "or rows is missing (code required); more than 16 arrays, 4,096 points or 1,000 rows "
            + "(code too-many); a path is not a plain relative path or names no file of the bundle, points are not "
            + "finite x, y, z triples, the arrays do not fit the mesh, or a row is negative (code invalid-value); a row "
            + "is past the arrays' rows (code out-of-range); " + NOT_BUNDLE + ".",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "401", description = VtuResource.UNAUTHENTICATED,
            headers = @Header(name = "WWW-Authenticate", description = "Bearer", schema = @Schema(type = SchemaType.STRING)),
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "403", description = VtuResource.FORBIDDEN,
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "404", description = VtuResource.NOT_FOUND,
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "411", description = "Problem about:blank: the request has no Content-Length (a chunked "
            + "body); send the body with its length.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "413", description = BODY_TOO_LARGE + "Problem too-large: the reply needs more server memory than one "
            + "read may hold, or the first row's located samples are more values than one reply (ask for fewer points "
            + "or arrays)." + DataShare.ANONYMOUS_TOO_LARGE_DESCRIPTION,
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "415", description = "Problem about:blank: the body is not application/json.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "500", description = "Problem internal-error: unexpected server error, such as a mesh "
            + "that cannot be parsed.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "503", description = VtuResource.UNAVAILABLE,
            headers = @Header(name = "Retry-After", description = "Seconds to wait before retrying.",
                    schema = @Schema(type = SchemaType.INTEGER)),
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    public RestResponse<FenicsLocatedSamples> queryFenicsBundleLocatedSamples(
            @PathParam("simulationId") String simulationId,
            @PathParam(SimulationIds.JOB_INDEX) String jobIndex,
            FenicsLocatedSamplesQuery query,
            @Context HttpHeaders headers) throws DataAccessException, SQLException {
        ResolvedDataset dataset = resolve(simulationId, jobIndex, bodyErrors(FenicsBundleMapper.validate(query)));
        HeldRead<org.vcell.solver.fenics.FenicsLocatedSamples> read = held(routingContext,
                () -> store.fenicsBundleLocatedSamples(dataset, query));
        return answer(routingContext, read, BulkRepresentations.Form.JSON, null, FenicsBundleMapper::locatedToDto);
    }

    // ------------------------------------------------------------------ shared

    /**
     * The body's errors; a body over the limit (a Content-Length that understated it) is {@code 413 request-too-large}
     * (CD-30, CD-106).
     */
    private List<FieldError> bodyErrors(List<FieldError> errors) {
        long bytes = routingContext.request().bytesRead();
        if (bytes > MAX_BODY_BYTES) {
            throw TimeSeriesResource.requestTooLarge(List.of(FenicsBundleMapper.bodyTooLarge(bytes, MAX_BODY_BYTES)));
        }
        return errors;
    }

    /** A bundle read. */
    @FunctionalInterface
    interface Read<T> {
        HeldRead<T> read() throws DataAccessException;
    }

    /** {@code read}, its reservation released when the response ends (registered before the read reserves anything). */
    static <T> HeldRead<T> held(RoutingContext routingContext, Read<T> read) throws DataAccessException {
        HttpServerResponse response = routingContext.response();
        AtomicReference<HeldRead<T>> held = new AtomicReference<>();
        routingContext.addEndHandler(ended -> {
            HeldRead<T> r = held.get();
            if (r != null) {
                r.close();
            }
        });
        HeldRead<T> r = read.read();
        held.set(r);
        if (response.ended() || response.closed()) {
            r.close();
        }
        return r;
    }

    /** The response of a held read in {@code form}: not cached, the write deadline closing its connection. */
    static <T, D> RestResponse<D> answer(RoutingContext routingContext, HeldRead<T> read,
                                                 BulkRepresentations.Form form,
                                                 java.util.function.Function<T, ArrowStream> arrow,
                                                 java.util.function.Function<T, D> json) {
        HttpServerResponse response = routingContext.response();
        try {
            read.onWriteDeadline(() -> VtuResource.reset(response));
            Object entity;
            MediaType type;
            if (form == BulkRepresentations.Form.ARROW) {
                entity = read.toArrow(arrow);
                type = BulkRepresentations.ARROW;
            } else {
                entity = read.toDto(json);
                type = MediaType.APPLICATION_JSON_TYPE;
            }
            return MeshResource.typed(RestResponse.ResponseBuilder.ok(entity, type)
                    .header(HttpHeaders.CACHE_CONTROL, DatasetInfoResource.CACHE_CONTROL)
                    .header(HttpHeaders.VARY, MeshResource.VARY).build());
        } catch (RuntimeException | Error e) {
            read.close();
            throw e;
        }
    }

    /**
     * The anonymous switch, the path's ids and the request's {@code errors}, then resolution (the database steps, before
     * any storage read).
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
