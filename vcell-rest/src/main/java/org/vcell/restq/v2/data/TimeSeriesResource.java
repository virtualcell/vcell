package org.vcell.restq.v2.data;

import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;

import io.quarkus.security.identity.SecurityIdentity;
import io.vertx.ext.web.RoutingContext;
import jakarta.annotation.security.PermitAll;
import jakarta.inject.Inject;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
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
import org.eclipse.microprofile.openapi.annotations.parameters.RequestBody;
import org.eclipse.microprofile.openapi.annotations.responses.APIResponse;
import org.eclipse.microprofile.openapi.annotations.security.SecurityRequirement;
import org.eclipse.microprofile.openapi.annotations.security.SecurityRequirementsSet;
import org.eclipse.microprofile.openapi.annotations.tags.Tag;
import org.jboss.resteasy.reactive.RestResponse;
import org.vcell.api.dto.data.LineScan;
import org.vcell.api.dto.data.LineScanQuery;
import org.vcell.api.dto.data.RegionStatistics;
import org.vcell.api.dto.data.RegionStatisticsQuery;
import org.vcell.api.dto.data.TimeSeries;
import org.vcell.api.dto.data.TimeSeriesQuery;
import org.vcell.api.dto.problem.FieldError;
import org.vcell.api.dto.problem.Problem;
import org.vcell.api.dto.problem.ProblemType;
import org.vcell.api.mapping.arrow.ArrowStream;
import org.vcell.api.mapping.data.ClientFunctions;
import org.vcell.api.mapping.data.LineScanMapper;
import org.vcell.api.mapping.data.TimeSeriesMapper;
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
 * Time series, region statistics and line scans of a job's results (docs/api-v2-time-series-design.md §3, build step
 * 4; RPC D16 and D4): {@code POST /api/v2/data/simulations/{simulationId}/jobs/{jobIndex}/time-series/query},
 * {@code …/region-statistics/query} and {@code …/line-scan/query}. The work is {@link TimeSeriesReader}'s.
 *
 * <p><b>Access</b> is {@code info}'s ({@link DatasetInfoResource}): resolution before any storage read, the anonymous
 * switch, {@code 404} for a simulation the caller cannot read. <b>Caps</b> (§5.2, TS-6), every one before reading and
 * {@code 413}: the body ({@code vcell.api.data.timeseries-body-max-bytes}, by {@code Content-Length} in
 * {@link FieldValuesQueryBodyLimit}, {@code 411} without one), 64 series or regions, 65,536 points a series
 * ({@code request-too-large}); the answer, the values read, the saved times read (time series and region statistics,
 * {@code vcell.api.data.time-series.max-times}, with the problem's {@code maxTimes}), RPC's 20 MB rule and the JSON form
 * ({@code too-large}).
 * Not cached by HTTP: no {@code ETag}.
 */
@Path(ApiV2.PATH + "/data/simulations/{simulationId}/jobs/{jobIndex}")
@Tag(name = ApiV2.TAG_SIMULATION_DATA, description = ApiV2.TAG_SIMULATION_DATA_DESCRIPTION)
@PermitAll
public class TimeSeriesResource {

    static final String PROBLEM = Problem.MEDIA_TYPE;

    /** The body cap's setting (TS-6), shared with {@link FieldValuesQueryBodyLimit}. */
    static final String BODY_MAX_SETTING = "vcell.api.data.timeseries-body-max-bytes";

    static final String SAFE = " A safe, side-effect-free query: POST only because its body may be long. Readable by "
            + "whoever can read the dataset's info; not cached. Finite-volume, Chombo and moving-boundary results "
            + "only.";

    static final String TIME_SERIES_DESCRIPTION = "Returns, for each series of the body (1 to 64, answered in order: a "
            + "variable, a stored function or one of the body's functions, and up to 65,536 element indexes into its "
            + "values: volume elements, membrane elements, volume regions or membrane regions by its kind), its values "
            + "at those elements at each saved time of the window (fromTimeIndex to toTimeIndex, every every-th), as "
            + "the desktop's time plots and kymographs read them. A single series may give, per index, the membrane "
            + "element crossed there (crossingMembraneIndices, -1 for none), whose adjacent value replaces the volume "
            + "value as the desktop's line plots show it. Values are in [series][point][time] order. As an Arrow IPC "
            + "stream (one float64 column 'value'; schema metadata vcell.meshId, vcell.timeIndexes, vcell.times, "
            + "vcell.series and vcell.rowCount, which a reader must check) or JSON. One request reads at most the "
            + "server's cap of saved times (512 by default), counted after every; a larger window is 413 too-large "
            + "with the cap as the problem's maxTimes: split it into requests of at most that many." + SAFE;

    static final String REGION_STATISTICS_DESCRIPTION = "Returns, for each region of the body (1 to 64, answered in "
            + "order: a variable and element ranges [start, end] into its values, order and repeats kept), per saved "
            + "time of the window: min, max, mean and sum, and, when the mesh's element sizes are known, weightedMean "
            + "and integral (weighted by element volume or membrane area) with the region's size. Only the region's "
            + "elements in its variable's own domain are used (count; the others are missingCount), and a non-finite "
            + "value makes every statistic of that time non-finite (the statistics contract; these differ from the "
            + "desktop's RPC answers where a region crosses compartments or holds NaN). As an Arrow IPC stream (one "
            + "row per region and time, region-major: 'region' int32, 'min', 'max', 'mean', 'sum', nullable "
            + "'weightedMean' and 'integral'; metadata vcell.meshId, vcell.timeIndexes, vcell.times, vcell.regions and "
            + "vcell.rowCount) or JSON. One request reads at most the server's cap of saved times (512 by default), "
            + "counted after every; a larger window is 413 too-large with the cap as the problem's maxTimes." + SAFE;

    static final String LINE_SCAN_DESCRIPTION = "Returns the values of a variable, a stored function or one of the "
            + "body's functions at one saved time at the elements the client sampled along a drawn curve, in order: "
            + "volume elements or regions of a volume selection (with, per sample, the membrane element crossed there "
            + "or -1), membrane elements or regions of a membrane selection. Functions are evaluated over the whole "
            + "field, as the desktop's line scans show them. JSON only." + SAFE;

    static final String BAD_REQUEST = "Problem bad-request: the body is not JSON of this shape. Problem "
            + "validation-failed: an id in the path is not valid (code invalid-id); meshId, the window, a series, region "
            + "or sample list, or a variable is missing (code required); an unknown points or region kind or selection, "
            + "crossings with several series, of the wrong length or on a membrane selection, a range that is not a "
            + "pair with 0 <= start <= end, a negative index, or every below 1 (code invalid-value); a time index "
            + "outside info.times, toTimeIndex before fromTimeIndex, or an index outside the variable's values (code "
            + "out-of-range); a name the results do not have (code unknown-name); a variable whose kind does not fit "
            + "the selection or crossings, or a region with no element in its variable's domain (code wrong-domain); "
            + "results that are not spatial or of another format than finite volume, Chombo or moving boundary (codes "
            + "not-spatial, unsupported-format); a variable without element "
            + "values here (post-processing, contour: code unsupported-variable); more elements in a region than its "
            + "variable has values, or more than 50 functions (code too-many); and the function "
            + "codes of queryFieldValues (expression-rejected, duplicate).";

    /** The function complexity limit as a {@code 413 too-large} case (a work cap; CD-106, lead architect 2026-12-10). */
    static final String COMPLEXITY_TOO_LARGE = "a function that, with the functions it uses substituted, has more than "
            + "10,000 operations or is more than 250 levels deep (code too-many on functions[i].expression; simplify "
            + "the function)";

    static final String TOO_LARGE = "Problem request-too-large: a body over its limit (1 MB), more than 64 series or "
            + "regions, more than 65,536 points a series, or more than 65,536 samples in a line scan (code too-many). "
            + "Problem too-large: the answer would have more values than one response may carry (a line scan: more "
            + "samples than the server's JSON limit), the request would read more values from storage than one "
            + "request may (ask for fewer saved times per request), a time series or region statistics whose window "
            + "has more saved times, counted after every, than the server's cap (512 by default; the problem's "
            + "maxTimes carries it: split the window into requests of at most that many), RPC's own job-size rule, "
            + "the JSON form over its limit (ask for application/vnd.apache.arrow.stream), or " + COMPLEXITY_TOO_LARGE + "."
            + DataShare.ANONYMOUS_TOO_LARGE_DESCRIPTION;

    static final String NOT_FOUND = VtuResource.NOT_FOUND + " Also no mesh of that meshId, and for a line scan no values "
            + "of the variable at that time.";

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

    @ConfigProperty(name = BODY_MAX_SETTING, defaultValue = "1048576")
    long bodyMaxBytes;

    @POST
    @Path("time-series/query")
    @Consumes(MediaType.APPLICATION_JSON)
    @Produces({MediaType.APPLICATION_JSON, ArrowStream.MEDIA_TYPE})
    @SecurityRequirementsSet(@SecurityRequirement(name = "openId"))
    @SecurityRequirementsSet
    @Operation(operationId = "queryTimeSeries",
            extensions = @Extension(name = Transitional.EXTENSION, value = "true", parseValue = true),
            summary = "Get the values at element indexes over saved times",
            description = Transitional.PORT_OF + "RPC D16 `getTimeSeriesValues`" + Transitional.NOT_FINAL
                    + TIME_SERIES_DESCRIPTION)
    @Parameter(name = "simulationId", description = "The simulation.",
            schema = @Schema(type = SchemaType.STRING, example = "301234567"))
    @Parameter(name = SimulationIds.JOB_INDEX, description = "The job's index, from 0: its parameter scan point.",
            schema = @Schema(type = SchemaType.STRING, example = "0"))
    @RequestBody(required = true, content = @Content(mediaType = MediaType.APPLICATION_JSON,
            schema = @Schema(implementation = TimeSeriesQuery.class)))
    @APIResponse(responseCode = "200", description = "The values.",
            headers = @Header(name = HttpHeaders.CACHE_CONTROL, description = "private, no-cache.",
                    schema = @Schema(type = SchemaType.STRING)),
            content = {
                    @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = TimeSeries.class)),
                    @Content(mediaType = ArrowStream.MEDIA_TYPE, schema = @Schema(type = SchemaType.STRING, format = "binary"))})
    @APIResponse(responseCode = "400", description = BAD_REQUEST,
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
    @APIResponse(responseCode = "413", description = TOO_LARGE,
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
    public RestResponse<TimeSeries> queryTimeSeries(
            @PathParam("simulationId") String simulationId,
            @PathParam(SimulationIds.JOB_INDEX) String jobIndex,
            TimeSeriesQuery query,
            @Context HttpHeaders headers) throws DataAccessException, SQLException {
        BulkRepresentations.Form form = representations.negotiate(headers);
        List<FieldError> errors = checked(routingContext, bodyMaxBytes, TimeSeriesMapper.validateQuery(query));
        ResolvedDataset dataset = resolve(simulationId, jobIndex, errors);
        HeldRead<TimeSeries> read = FenicsBundleResource.held(routingContext, () -> store.timeSeries(dataset, query, form));
        return FenicsBundleResource.answer(routingContext, read, form,
                ts -> TimeSeriesMapper.toArrow(ts, ArrowStream.DEFAULT_BATCH_VALUES), ts -> ts);
    }

    @POST
    @Path("region-statistics/query")
    @Consumes(MediaType.APPLICATION_JSON)
    @Produces({MediaType.APPLICATION_JSON, ArrowStream.MEDIA_TYPE})
    @SecurityRequirementsSet(@SecurityRequirement(name = "openId"))
    @SecurityRequirementsSet
    @Operation(operationId = "queryRegionStatistics",
            extensions = @Extension(name = Transitional.EXTENSION, value = "true", parseValue = true),
            summary = "Get statistics of element regions over saved times",
            description = Transitional.PORT_OF + "RPC D16 `getTimeSeriesValues` (region statistics)" + Transitional.NOT_FINAL
                    + REGION_STATISTICS_DESCRIPTION)
    @Parameter(name = "simulationId", description = "The simulation.",
            schema = @Schema(type = SchemaType.STRING, example = "301234567"))
    @Parameter(name = SimulationIds.JOB_INDEX, description = "The job's index, from 0: its parameter scan point.",
            schema = @Schema(type = SchemaType.STRING, example = "0"))
    @RequestBody(required = true, content = @Content(mediaType = MediaType.APPLICATION_JSON,
            schema = @Schema(implementation = RegionStatisticsQuery.class)))
    @APIResponse(responseCode = "200", description = "The statistics.",
            headers = @Header(name = HttpHeaders.CACHE_CONTROL, description = "private, no-cache.",
                    schema = @Schema(type = SchemaType.STRING)),
            content = {
                    @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = RegionStatistics.class)),
                    @Content(mediaType = ArrowStream.MEDIA_TYPE, schema = @Schema(type = SchemaType.STRING, format = "binary"))})
    @APIResponse(responseCode = "400", description = BAD_REQUEST,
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
    @APIResponse(responseCode = "413", description = TOO_LARGE,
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
    public RestResponse<RegionStatistics> queryRegionStatistics(
            @PathParam("simulationId") String simulationId,
            @PathParam(SimulationIds.JOB_INDEX) String jobIndex,
            RegionStatisticsQuery query,
            @Context HttpHeaders headers) throws DataAccessException, SQLException {
        BulkRepresentations.Form form = representations.negotiate(headers);
        List<FieldError> errors = checked(routingContext, bodyMaxBytes, TimeSeriesMapper.validateQuery(query));
        ResolvedDataset dataset = resolve(simulationId, jobIndex, errors);
        HeldRead<RegionStatistics> read = FenicsBundleResource.held(routingContext,
                () -> store.regionStatistics(dataset, query, form));
        return FenicsBundleResource.answer(routingContext, read, form,
                rs -> TimeSeriesMapper.toArrow(rs, ArrowStream.DEFAULT_BATCH_VALUES), rs -> rs);
    }

    @POST
    @Path("line-scan/query")
    @Consumes(MediaType.APPLICATION_JSON)
    @Produces(MediaType.APPLICATION_JSON)
    @SecurityRequirementsSet(@SecurityRequirement(name = "openId"))
    @SecurityRequirementsSet
    @Operation(operationId = "queryLineScan",
            extensions = @Extension(name = Transitional.EXTENSION, value = "true", parseValue = true),
            summary = "Get the values along a sampled curve at one saved time",
            description = Transitional.PORT_OF + "RPC D4 `getLineScan`" + Transitional.NOT_FINAL
                    + LINE_SCAN_DESCRIPTION)
    @Parameter(name = "simulationId", description = "The simulation.",
            schema = @Schema(type = SchemaType.STRING, example = "301234567"))
    @Parameter(name = SimulationIds.JOB_INDEX, description = "The job's index, from 0: its parameter scan point.",
            schema = @Schema(type = SchemaType.STRING, example = "0"))
    @RequestBody(required = true, content = @Content(mediaType = MediaType.APPLICATION_JSON,
            schema = @Schema(implementation = LineScanQuery.class)))
    @APIResponse(responseCode = "200", description = "The values, one per sample.",
            headers = @Header(name = HttpHeaders.CACHE_CONTROL, description = "private, no-cache.",
                    schema = @Schema(type = SchemaType.STRING)),
            content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = LineScan.class)))
    @APIResponse(responseCode = "400", description = BAD_REQUEST,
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
    @APIResponse(responseCode = "411", description = "Problem about:blank: the request has no Content-Length (a chunked "
            + "body); send the body with its length.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "413", description = TOO_LARGE,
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
    public RestResponse<LineScan> queryLineScan(
            @PathParam("simulationId") String simulationId,
            @PathParam(SimulationIds.JOB_INDEX) String jobIndex,
            LineScanQuery query) throws DataAccessException, SQLException {
        List<FieldError> errors = checked(routingContext, bodyMaxBytes, LineScanMapper.validateQuery(query));
        ResolvedDataset dataset = resolve(simulationId, jobIndex, errors);
        HeldRead<LineScan> read = FenicsBundleResource.held(routingContext, () -> store.lineScan(dataset, query));
        return FenicsBundleResource.answer(routingContext, read, BulkRepresentations.Form.JSON, null, ls -> ls);
    }

    /**
     * The body's own checks, before resolution: a body read past its limit (a {@code Content-Length} understating it)
     * and the request caps (TS-6: too many series, regions, points or samples) are {@code 413 request-too-large}; the
     * remaining errors are returned for {@code 400}.
     */
    static List<FieldError> checked(RoutingContext routingContext, long bodyMaxBytes, List<FieldError> errors) {
        long bodyBytes = routingContext.request().bytesRead();
        if (bodyBytes > bodyMaxBytes) {
            throw requestTooLarge(List.of(bodyTooLarge(bodyBytes, bodyMaxBytes)));
        }
        List<FieldError> caps = new ArrayList<>();
        List<FieldError> others = new ArrayList<>();
        for (FieldError e : errors) {
            (isRequestCap(e) ? caps : others).add(e);
        }
        if (!caps.isEmpty()) {
            throw requestTooLarge(caps);
        }
        return others;
    }

    /** A {@code too-many} of the request's size (series, regions, points, samples), not of its functions. */
    static boolean isRequestCap(FieldError e) {
        if (!ClientFunctions.TOO_MANY.equals(e.code()) || e.field() == null) {
            return false;
        }
        String f = e.field();
        return f.equals(TimeSeriesMapper.SERIES) || f.equals(TimeSeriesMapper.REGIONS) || f.equals("body")
                || (f.endsWith(".indices") && (f.startsWith(TimeSeriesMapper.SERIES + "[")
                || f.startsWith(LineScanMapper.SAMPLES)));
    }

    static FieldError bodyTooLarge(long bytes, long limit) {
        return TimeSeriesMapper.fieldError("body", ClientFunctions.TOO_MANY, "The query body is " + bytes + " bytes, over its limit of "
                + limit + ". Send fewer points or regions per query.");
    }

    /**
     * A body's or a query's validation errors as a problem: {@code 413 too-large} when a function is over the
     * complexity limits (a work cap, CD-106; its errors only), else {@code 400 validation-failed} with all of them.
     */
    static ProblemException validationFailed(List<FieldError> errors) {
        List<FieldError> tooComplex = errors.stream().filter(ClientFunctions::isTooComplex).toList();
        if (!tooComplex.isEmpty()) {
            return new ProblemException(ProblemType.TOO_LARGE, tooComplex.get(0).message()
                    + " Simplify the function.", tooComplex);
        }
        return new ProblemException(ProblemType.VALIDATION_FAILED, errors.get(0).message(), errors);
    }

    static ProblemException requestTooLarge(List<FieldError> errors) {
        return new ProblemException(ProblemType.REQUEST_TOO_LARGE, errors.get(0).message(), errors);
    }

    /** The anonymous switch, the path's ids and the body's {@code errors}, then resolution (before any storage read). */
    private ResolvedDataset resolve(String simulationId, String jobIndex, List<FieldError> errors)
            throws DataAccessException, SQLException {
        User caller = callers.optionalLinkedUser(securityIdentity);
        if (caller == null && !anonymousReads) {
            throw new SignInRequiredException(
                    "Sign in with a login linked to a VCell account to read simulation results on this server.");
        }
        DatasetInfoResource.validate(simulationId, jobIndex);
        if (!errors.isEmpty()) {
            throw validationFailed(errors);
        }
        return store.resolve(caller, new KeyValue(simulationId), Integer.parseInt(jobIndex));
    }
}
