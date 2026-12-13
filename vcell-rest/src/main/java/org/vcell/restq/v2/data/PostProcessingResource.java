package org.vcell.restq.v2.data;

import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;

import io.quarkus.security.identity.SecurityIdentity;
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
import org.vcell.api.dto.data.PostProcessingImageValues;
import org.vcell.api.dto.data.PostProcessingInfo;
import org.vcell.api.dto.data.PostProcessingTimeSeries;
import org.vcell.api.dto.data.PostProcessingTimeSeriesQuery;
import org.vcell.api.dto.problem.FieldError;
import org.vcell.api.dto.problem.Problem;
import org.vcell.api.dto.problem.ProblemType;
import org.vcell.api.mapping.arrow.ArrowStream;
import org.vcell.api.mapping.data.ClientFunctions;
import org.vcell.api.mapping.data.FieldValuesMapper;
import org.vcell.api.mapping.data.PostProcessingMapper;
import org.vcell.api.mapping.simulations.SimulationIds;
import org.vcell.restq.v2.ApiV2;
import org.vcell.restq.v2.arrow.BulkRepresentations;
import org.vcell.restq.v2.auth.Callers;
import org.vcell.restq.v2.problems.ProblemException;
import org.vcell.util.DataAccessException;
import org.eclipse.microprofile.openapi.annotations.extensions.Extension;
import org.vcell.restq.v2.Transitional;

/**
 * A job's post-processing results (docs/api-v2-exports-postprocessing-design.md §5, PP-1; build step 6; RPC D18
 * {@code doDataOperation}): P1 {@code GET …/jobs/{jobIndex}/post-processing}, P2 {@code GET …/post-processing/images/
 * {variable}?timeIndex=} and P3 {@code POST …/post-processing/time-series/query}. The work is
 * {@link PostProcessingReader}'s.
 *
 * <p><b>Access</b> is {@code info}'s (DM's matrix, resolution before any storage read; public results readable signed
 * out under {@code vcell.api.data.anonymous}, PP-6). <b>Caching</b>: P1 and P2 have {@code ETag}s from the
 * post-processing file's {@code stat}s, {@code Cache-Control: private, no-cache}; P3 (a {@code POST}) has none.
 * <b>Switch</b>: {@value #SERVED_SETTING} (default on); off, every endpoint answers {@code 404} and
 * {@code data.post-processing} leaves the capabilities.
 */
@Path(ApiV2.PATH + "/data/simulations/{simulationId}/jobs/{jobIndex}/post-processing")
@Tag(name = ApiV2.TAG_SIMULATION_DATA, description = ApiV2.TAG_SIMULATION_DATA_DESCRIPTION)
@PermitAll
public class PostProcessingResource {

    /** Whether the post-processing endpoints are served (default on). */
    public static final String SERVED_SETTING = "vcell.api.data.post-processing";

    static final String PROBLEM = Problem.MEDIA_TYPE;

    /** The {@code 404} detail while {@value #SERVED_SETTING} is off. */
    static final String NOT_SERVED = "This server does not serve post-processing results.";

    static final String NO_OUTPUT = " The dataset has no post-processing results (code no-output; info.outputs"
            + ".postProcessing says whether it does).";

    static final String NOT_FOUND = VtuResource.NOT_FOUND + " Also 404 not-found when this server does not serve "
            + "post-processing results (the capabilities list data.post-processing when it does).";

    static final String TOO_LARGE_IMAGE = "Problem too-large: the image has more values than one response may carry "
            + "(export the results instead), or the JSON form would be over its limit (ask for application/vnd.apache"
            + ".arrow.stream)." + DataShare.ANONYMOUS_TOO_LARGE_DESCRIPTION;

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

    @ConfigProperty(name = DatasetInfoResource.ANONYMOUS_SETTING, defaultValue = "true")
    boolean anonymousReads;

    @ConfigProperty(name = SERVED_SETTING, defaultValue = "true")
    boolean served;

    // ------------------------------------------------------------------ P1

    @GET
    @Produces(MediaType.APPLICATION_JSON)
    @SecurityRequirementsSet(@SecurityRequirement(name = "openId"))
    @SecurityRequirementsSet
    @Operation(operationId = "getPostProcessingInfo",
            extensions = @Extension(name = Transitional.EXTENSION, value = "true", parseValue = true),
            summary = "Get a job's post-processing results: times, statistics, images",
            description = Transitional.PORT_OF + "RPC D18 `doDataOperation` (`DataProcessingOutputInfoOP`)" + Transitional.NOT_FINAL
                    + "Returns the post-processing results a run saved (info.outputs.postProcessing is true): the "
                    + "post-processing times, every statistic channel with its value at each of those times, and each "
                    + "image variable's grid (sizes, origin, extent). The post-processing times can differ from "
                    + "info.times; the images and time series of the post-processing results are indexed by these. "
                    + "Readable by whoever can read the dataset's info. The ETag depends on the post-processing file; "
                    + "send it back in If-None-Match to get 304 while it has not changed. Statistics too many for one "
                    + "response are read a page at a time with statisticsFromTimeIndex.")
    @Parameter(name = "simulationId", description = "The simulation.",
            schema = @Schema(type = SchemaType.STRING, example = "301234567"))
    @Parameter(name = SimulationIds.JOB_INDEX, description = "The job's index, from 0: its parameter scan point.",
            schema = @Schema(type = SchemaType.STRING, example = "0"))
    @APIResponse(responseCode = "200", description = "The post-processing results' catalogue.",
            headers = {
                    @Header(name = HttpHeaders.ETAG, description = "Its version, quoted.",
                            schema = @Schema(type = SchemaType.STRING)),
                    @Header(name = HttpHeaders.CACHE_CONTROL, description = "private, no-cache: revalidate before reuse.",
                            schema = @Schema(type = SchemaType.STRING))},
            content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = PostProcessingInfo.class)))
    @APIResponse(responseCode = "304", description = "Not modified: If-None-Match names the current version.",
            headers = {
                    @Header(name = HttpHeaders.ETAG, description = "Its version, quoted.",
                            schema = @Schema(type = SchemaType.STRING)),
                    @Header(name = HttpHeaders.CACHE_CONTROL, description = "private, no-cache: revalidate before reuse.",
                            schema = @Schema(type = SchemaType.STRING))})
    @APIResponse(responseCode = "400", description = "Problem validation-failed: an id in the path is not valid (code "
            + "invalid-id); statisticsFromTimeIndex is repeated or not a whole number from 0 (code invalid-value)."
            + NO_OUTPUT,
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "401", description = VtuResource.UNAUTHENTICATED,
            headers = @Header(name = "WWW-Authenticate", description = "Bearer", schema = @Schema(type = SchemaType.STRING)),
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "403", description = VtuResource.FORBIDDEN,
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "404", description = NOT_FOUND,
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "406", description = "Problem about:blank: JSON is not acceptable.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "413", description = "Problem too-large: without statisticsFromTimeIndex, the statistics "
            + "have more values than the JSON limit (ask for them a page at a time); with it, more statistics than "
            + "the limit at a single time (export the results instead)." + DataShare.ANONYMOUS_TOO_LARGE_DESCRIPTION,
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "500", description = "Problem internal-error: unexpected server error, such as a "
            + "post-processing file that cannot be read.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "503", description = VtuResource.UNAVAILABLE,
            headers = @Header(name = "Retry-After", description = "Seconds to wait before retrying.",
                    schema = @Schema(type = SchemaType.INTEGER)),
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    public RestResponse<PostProcessingInfo> getPostProcessingInfo(
            @PathParam("simulationId") String simulationId,
            @PathParam(SimulationIds.JOB_INDEX) String jobIndex,
            @Parameter(description = "The ETag of a copy the caller already has; 304 if it has not changed since.",
                    example = "\"51be0f9a2c7d4e18\"")
            @HeaderParam(HttpHeaders.IF_NONE_MATCH) String ifNoneMatch,
            @Parameter(name = PostProcessingMapper.STATISTICS_FROM_PARAM, description = "Optional. The statistics' values "
                    + "start at this post-processing time index and carry as many whole times as fit in one response: "
                    + "every statistic has the same number n of values, those of times from to from + n - 1, so the "
                    + "next page starts at from + n; check that every page has the same postProcessingVersion (the "
                    + "results did not change between pages). At or past the last time, the statistics' names and "
                    + "units without values (the times and images alone). Absent: every value, or 413 if they do not "
                    + "fit.",
                    schema = @Schema(type = SchemaType.INTEGER, minimum = "0", example = "0"))
            @QueryParam(PostProcessingMapper.STATISTICS_FROM_PARAM) String statisticsFrom,
            @Context HttpHeaders headers) throws DataAccessException, SQLException {
        requireServed();
        List<FieldError> errors = PostProcessingMapper.validateStatisticsFrom(
                routingContext.queryParam(PostProcessingMapper.STATISTICS_FROM_PARAM));
        ResolvedDataset dataset = NonSpatialTablesResource.resolve(callers, securityIdentity, store, anonymousReads,
                simulationId, jobIndex, new ArrayList<>(errors));
        Integer from = statisticsFrom == null ? null : PostProcessingMapper.statisticsFromOf(statisticsFrom);
        if (MeshResource.hasConditions(headers) && !MeshResource.hasStar(headers)) {
            String version = store.postProcessingInfoVersion(dataset);
            if (MeshResource.conditionsMatch(headers, version)) {
                return MeshResource.notModified(version);
            }
        }
        HeldRead<PostProcessingInfo> read = FenicsBundleResource.held(routingContext,
                () -> store.postProcessingInfo(dataset, from));
        String version = read.value().postProcessingVersion();
        if (MeshResource.hasStar(headers)) {
            read.close();
            return MeshResource.notModified(version);
        }
        return tagged(read, BulkRepresentations.Form.JSON, null, version);
    }

    // ------------------------------------------------------------------ P2

    @GET
    @Path("images/{" + PostProcessingMapper.VARIABLE_PARAM + "}")
    @Produces({MediaType.APPLICATION_JSON, ArrowStream.MEDIA_TYPE})
    @SecurityRequirementsSet(@SecurityRequirement(name = "openId"))
    @SecurityRequirementsSet
    @Operation(operationId = "getPostProcessingImage",
            extensions = @Extension(name = Transitional.EXTENSION, value = "true", parseValue = true),
            summary = "Get a post-processing image at one post-processing time",
            description = Transitional.PORT_OF + "RPC D18 `doDataOperation` (`DataProcessingOutputDataValuesOP`)" + Transitional.NOT_FINAL
                    + "Returns every pixel's value of a post-processing image variable at one post-processing "
                    + "time (timeIndex, an index into …/post-processing's times, not info.times), x fastest, then y, then "
                    + "z, as the desktop's post-processing viewer reads it. As an Arrow IPC stream (one non-nullable "
                    + "float64 column 'value'; schema metadata vcell.variable, vcell.timeIndex, vcell.time, "
                    + "vcell.valuesVersion and vcell.rowCount, which a reader must check) or JSON, up to the JSON limit "
                    + "of values. Readable by whoever can read the dataset's info. The ETag depends on the "
                    + "post-processing file, the variable, the time and the representation; send it back in "
                    + "If-None-Match to get 304 while they have not changed.")
    @Parameter(name = "simulationId", description = "The simulation.",
            schema = @Schema(type = SchemaType.STRING, example = "301234567"))
    @Parameter(name = SimulationIds.JOB_INDEX, description = "The job's index, from 0: its parameter scan point.",
            schema = @Schema(type = SchemaType.STRING, example = "0"))
    @Parameter(name = PostProcessingMapper.VARIABLE_PARAM, description = "The image variable, as …/post-processing "
            + "lists it (images[].name).", schema = @Schema(type = SchemaType.STRING, example = "fluor"))
    @APIResponse(responseCode = "200", description = "The image's values.",
            headers = {
                    @Header(name = HttpHeaders.ETAG, description = "The values' version, quoted.",
                            schema = @Schema(type = SchemaType.STRING)),
                    @Header(name = HttpHeaders.CACHE_CONTROL, description = "private, no-cache: revalidate before reuse.",
                            schema = @Schema(type = SchemaType.STRING))},
            content = {
                    @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = PostProcessingImageValues.class)),
                    @Content(mediaType = ArrowStream.MEDIA_TYPE, schema = @Schema(type = SchemaType.STRING, format = "binary"))})
    @APIResponse(responseCode = "304", description = "Not modified: If-None-Match names the values' current version.",
            headers = {
                    @Header(name = HttpHeaders.ETAG, description = "The values' version, quoted.",
                            schema = @Schema(type = SchemaType.STRING)),
                    @Header(name = HttpHeaders.CACHE_CONTROL, description = "private, no-cache: revalidate before reuse.",
                            schema = @Schema(type = SchemaType.STRING))})
    @APIResponse(responseCode = "400", description = "Problem validation-failed: an id in the path is not valid (code "
            + "invalid-id); timeIndex is missing (code required), not a whole number or sent more than once (code "
            + "invalid-value), or not an index into the post-processing times (code out-of-range); the variable is not "
            + "an image of the post-processing results (code unknown-name)." + NO_OUTPUT,
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "401", description = VtuResource.UNAUTHENTICATED,
            headers = @Header(name = "WWW-Authenticate", description = "Bearer", schema = @Schema(type = SchemaType.STRING)),
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "403", description = VtuResource.FORBIDDEN,
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "404", description = NOT_FOUND,
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "406", description = "Problem about:blank: neither JSON nor the Arrow stream is acceptable.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "413", description = TOO_LARGE_IMAGE,
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "500", description = "Problem internal-error: unexpected server error, such as a "
            + "post-processing file that cannot be read.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "503", description = VtuResource.UNAVAILABLE,
            headers = @Header(name = "Retry-After", description = "Seconds to wait before retrying.",
                    schema = @Schema(type = SchemaType.INTEGER)),
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    public RestResponse<PostProcessingImageValues> getPostProcessingImage(
            @PathParam("simulationId") String simulationId,
            @PathParam(SimulationIds.JOB_INDEX) String jobIndex,
            @PathParam(PostProcessingMapper.VARIABLE_PARAM) String variable,
            @Parameter(required = true, description = "The post-processing time: an index into …/post-processing's times, "
                    + "from 0.", schema = @Schema(type = SchemaType.INTEGER, minimum = "0"), example = "0")
            @QueryParam(FieldValuesMapper.TIME_INDEX_PARAM) String timeIndex,
            @Parameter(description = "The ETag of a copy the caller already has; 304 if the values have not changed "
                    + "since.", example = "\"51be0f9a2c7d4e18\"")
            @HeaderParam(HttpHeaders.IF_NONE_MATCH) String ifNoneMatch,
            @Context HttpHeaders headers) throws DataAccessException, SQLException {
        requireServed();
        BulkRepresentations.Form form = representations.negotiate(headers);
        // every occurrence, not only the first the annotated parameter receives: a repeated one is refused
        List<FieldError> errors = new ArrayList<>(PostProcessingMapper.validateImageQuery(
                routingContext.queryParam(FieldValuesMapper.TIME_INDEX_PARAM)));
        ResolvedDataset dataset = NonSpatialTablesResource.resolve(callers, securityIdentity, store, anonymousReads,
                simulationId, jobIndex, errors);
        int index = FieldValuesMapper.timeIndexOf(timeIndex);
        if (MeshResource.hasConditions(headers) && !MeshResource.hasStar(headers)) {
            String version = store.postProcessingImageVersion(dataset, variable, index, form);
            if (MeshResource.conditionsMatch(headers, version)) {
                return MeshResource.notModified(version);
            }
        }
        HeldRead<PostProcessingImageValues> read = FenicsBundleResource.held(routingContext,
                () -> store.postProcessingImage(dataset, variable, index, form));
        String version = read.value().valuesVersion();
        if (MeshResource.hasStar(headers)) {
            read.close();
            return MeshResource.notModified(version);
        }
        return tagged(read, form, v -> PostProcessingMapper.toArrow(v, ArrowStream.DEFAULT_BATCH_VALUES), version);
    }

    // ------------------------------------------------------------------ P3

    @POST
    @Path("time-series/query")
    @Consumes(MediaType.APPLICATION_JSON)
    @Produces({MediaType.APPLICATION_JSON, ArrowStream.MEDIA_TYPE})
    @SecurityRequirementsSet(@SecurityRequirement(name = "openId"))
    @SecurityRequirementsSet
    @Operation(operationId = "queryPostProcessingTimeSeries",
            extensions = @Extension(name = Transitional.EXTENSION, value = "true", parseValue = true),
            summary = "Get post-processing image values at pixels over post-processing times",
            description = Transitional.PORT_OF + "RPC D18 `doDataOperation` (`DataProcessingOutputTimeSeriesOP`)" + Transitional.NOT_FINAL
                    + "Returns, for each image variable of the body (1 to 16) and each of its pixel indices (at most "
                    + "65,536 in all; x fastest, then y, then z), its values at the post-processing times of the window "
                    + "(fromTimeIndex to toTimeIndex, every step-th; indexes into …/post-processing's times), as the "
                    + "desktop's post-processing time plots read them. As an Arrow IPC stream (one row per time; a "
                    + "float64 column 'time', then one float64 column per variable and index named "
                    + "'<variable>[<index>]'; schema metadata vcell.columns (the JSON list of {variable, index}), "
                    + "vcell.timeIndexes and vcell.rowCount, which a reader must check) or JSON. A safe, side-effect-free "
                    + "query: POST only because its body may be long (at most 64 KB). Readable by whoever can read the "
                    + "dataset's info; not cached.")
    @Parameter(name = "simulationId", description = "The simulation.",
            schema = @Schema(type = SchemaType.STRING, example = "301234567"))
    @Parameter(name = SimulationIds.JOB_INDEX, description = "The job's index, from 0: its parameter scan point.",
            schema = @Schema(type = SchemaType.STRING, example = "0"))
    @RequestBody(required = true, content = @Content(mediaType = MediaType.APPLICATION_JSON,
            schema = @Schema(implementation = PostProcessingTimeSeriesQuery.class)))
    @APIResponse(responseCode = "200", description = "The values.",
            headers = @Header(name = HttpHeaders.CACHE_CONTROL, description = "private, no-cache.",
                    schema = @Schema(type = SchemaType.STRING)),
            content = {
                    @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = PostProcessingTimeSeries.class)),
                    @Content(mediaType = ArrowStream.MEDIA_TYPE, schema = @Schema(type = SchemaType.STRING, format = "binary"))})
    @APIResponse(responseCode = "400", description = "Problem bad-request: the body is not JSON of this shape. Problem "
            + "validation-failed: an id in the path is not valid (code invalid-id); variables, indices, fromTimeIndex or "
            + "toTimeIndex is missing, or a variable has no index (code required); indices is not one list per "
            + "variable, an index is negative, or step is below 1 (code invalid-value); a time index outside the "
            + "post-processing times, toTimeIndex before fromTimeIndex, or an index outside its image's pixels (code "
            + "out-of-range); a variable that is not an image of the post-processing results (code unknown-name)."
            + NO_OUTPUT,
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "401", description = VtuResource.UNAUTHENTICATED,
            headers = @Header(name = "WWW-Authenticate", description = "Bearer", schema = @Schema(type = SchemaType.STRING)),
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "403", description = VtuResource.FORBIDDEN,
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "404", description = NOT_FOUND,
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "406", description = "Problem about:blank: neither JSON nor the Arrow stream is acceptable.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "411", description = "Problem about:blank: the request has no Content-Length (a chunked "
            + "body); send the body with its length.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "413", description = "Problem request-too-large: more than 16 variables or 65,536 "
            + "indices, or a body over 64 KB (code too-many). Problem too-large: the answer would have more values than "
            + "one response may carry, the request would read more values from storage than one request may (ask for "
            + "fewer times or variables), or the JSON form over its limit (ask for application/vnd.apache.arrow.stream)."
            + DataShare.ANONYMOUS_TOO_LARGE_DESCRIPTION,
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "415", description = "Problem about:blank: the body is not application/json.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "500", description = "Problem internal-error: unexpected server error, such as a "
            + "post-processing file that cannot be read.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "503", description = VtuResource.UNAVAILABLE,
            headers = @Header(name = "Retry-After", description = "Seconds to wait before retrying.",
                    schema = @Schema(type = SchemaType.INTEGER)),
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    public RestResponse<PostProcessingTimeSeries> queryPostProcessingTimeSeries(
            @PathParam("simulationId") String simulationId,
            @PathParam(SimulationIds.JOB_INDEX) String jobIndex,
            PostProcessingTimeSeriesQuery query,
            @Context HttpHeaders headers) throws DataAccessException, SQLException {
        requireServed();
        BulkRepresentations.Form form = representations.negotiate(headers);
        long bodyBytes = routingContext.request().bytesRead();
        if (bodyBytes > ClientFunctions.MAX_BODY_BYTES) {
            // a Content-Length understating the body (the filter checked the declared length)
            throw TimeSeriesResource.requestTooLarge(List.of(PostProcessingMapper.bodyTooLarge(bodyBytes)));
        }
        // every size cap is 413 request-too-large (CD-48 with CD-106): the body, 16 variables, 65,536 indices
        List<FieldError> errors = new ArrayList<>();
        List<FieldError> caps = new ArrayList<>();
        for (FieldError e : PostProcessingMapper.validateQuery(query)) {
            (ClientFunctions.TOO_MANY.equals(e.code()) ? caps : errors).add(e);
        }
        if (!caps.isEmpty()) {
            throw TimeSeriesResource.requestTooLarge(caps);
        }
        ResolvedDataset dataset = NonSpatialTablesResource.resolve(callers, securityIdentity, store, anonymousReads,
                simulationId, jobIndex, errors);
        HeldRead<PostProcessingTimeSeries> read = FenicsBundleResource.held(routingContext,
                () -> store.postProcessingTimeSeries(dataset, query, form));
        return FenicsBundleResource.answer(routingContext, read, form,
                ts -> PostProcessingMapper.toArrow(ts, ArrowStream.DEFAULT_BATCH_VALUES), ts -> ts);
    }

    // ------------------------------------------------------------------ helpers

    private void requireServed() {
        if (!served) {
            throw new ProblemException(ProblemType.NOT_FOUND, NOT_SERVED);
        }
    }

    /** {@link FenicsBundleResource#answer} with the read's {@code ETag}. */
    private <T> RestResponse<T> tagged(HeldRead<T> read, BulkRepresentations.Form form,
                                       java.util.function.Function<T, ArrowStream> arrow, String version) {
        try {
            read.onWriteDeadline(() -> VtuResource.reset(routingContext.response()));
            Object entity;
            MediaType type;
            if (form == BulkRepresentations.Form.ARROW) {
                entity = read.toArrow(arrow);
                type = BulkRepresentations.ARROW;
            } else {
                entity = read.toDto(v -> v);
                type = MediaType.APPLICATION_JSON_TYPE;
            }
            return MeshResource.typed(RestResponse.ResponseBuilder.ok(entity, type).tag(new EntityTag(version))
                    .header(HttpHeaders.CACHE_CONTROL, DatasetInfoResource.CACHE_CONTROL)
                    .header(HttpHeaders.VARY, MeshResource.VARY).build());
        } catch (RuntimeException | Error e) {
            read.close();
            throw e;
        }
    }
}
