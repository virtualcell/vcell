package org.vcell.restq.v2.data;

import java.util.List;

import io.quarkus.security.identity.SecurityIdentity;
import jakarta.inject.Inject;
import jakarta.ws.rs.HttpMethod;
import jakarta.ws.rs.container.ContainerRequestContext;
import jakarta.ws.rs.core.HttpHeaders;
import jakarta.ws.rs.core.Response;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.jboss.resteasy.reactive.server.ServerRequestFilter;
import org.vcell.api.dto.problem.FieldError;
import org.vcell.api.dto.problem.ProblemType;
import org.vcell.api.mapping.data.ClientFunctions;
import org.vcell.restq.v2.problems.ProblemResponses;
import org.vcell.restq.v2.problems.SignInRequiredException;

/**
 * What {@code POST …/field-values/query} checks before its body is read (docs/api-v2-field-values-mesh-design.md §4.3:
 * 64 KB; build step 7 and its review), so no caller can make the server read, buffer or parse more than that:
 * <ol>
 *   <li>the anonymous switch ({@code vcell.api.data.anonymous}, DM-22): a caller without a token where anonymous data
 *       reads are off is {@code 401} before anything is read, as the endpoint itself would answer (a login not linked to
 *       a VCell account is refused by the endpoint, after the body is read: telling it needs the database);</li>
 *   <li>a body without a {@code Content-Length} (chunked) is {@code 411 Length Required}: without a length it could
 *       only be refused after it was read, up to the server's own 20 MB limit;</li>
 *   <li>a {@code Content-Length} over {@value ClientFunctions#MAX_BODY_BYTES} bytes is {@code 400 validation-failed}
 *       (code {@code too-many}, design §2.6).</li>
 * </ol>
 * The read access (resolution) is checked after the body is read, which is then at most 64 KB. The same applies to
 * field data's query ({@code /data/field-data/{fieldDataId}/field-values/query}, docs/api-v2-3d-viewer-data-design.md
 * §4 E2), with a limit of {@value FenicsBundleResource#MAX_BODY_BYTES} bytes to the FEniCSx bundle queries (B2-B4),
 * and with {@code vcell.api.data.timeseries-body-max-bytes} (1 MB) to the time-series queries
 * (docs/api-v2-time-series-design.md §5.2), whose body over it is {@code 413 request-too-large} (TS-6). The
 * post-processing time-series query (docs/api-v2-exports-postprocessing-design.md §5.3) has the field-values query's
 * limit and answer.
 */
public class FieldValuesQueryBodyLimit {

    /** The path of the query endpoint, after {@code /api/v2/data/simulations/{simulationId}/jobs/{jobIndex}}. */
    static final String SUFFIX = "/field-values/query";

    @Inject
    ProblemResponses problemResponses;

    @Inject
    SecurityIdentity securityIdentity;

    @ConfigProperty(name = DatasetInfoResource.ANONYMOUS_SETTING, defaultValue = "true")
    boolean anonymousReads;

    /** Off, the post-processing query is answered {@code 404} here, as its endpoint would, without reading the body. */
    @ConfigProperty(name = PostProcessingResource.SERVED_SETTING, defaultValue = "true")
    boolean postProcessingServed;

    @ConfigProperty(name = TimeSeriesResource.BODY_MAX_SETTING, defaultValue = "1048576")
    long timeSeriesBodyMaxBytes;

    /**
     * Whether {@code path} is the query endpoint's, in any form routing may match it in (#2422 re-review): matrix
     * parameters on any segment ({@code …/query;x=1}) and trailing slashes are dropped before comparing, so a variant the
     * router sends to the endpoint is never let past this filter.
     */
    static boolean isQueryPath(String path) {
        if (path == null) {
            return false;
        }
        String normalized = path.replaceAll(";[^/]*", "");
        while (normalized.endsWith("/") && normalized.length() > 1) {
            normalized = normalized.substring(0, normalized.length() - 1);
        }
        return normalized.endsWith(SUFFIX) && (normalized.contains("/data/simulations/")
                || normalized.contains("/data/field-data/"));
    }

    /** The FEniCSx bundle queries (docs/api-v2-3d-viewer-data-design.md §4 B2-B4), in any form routing may match. */
    static boolean isBundleQueryPath(String path) {
        if (path == null) {
            return false;
        }
        String normalized = path.replaceAll(";[^/]*", "");
        while (normalized.endsWith("/") && normalized.length() > 1) {
            normalized = normalized.substring(0, normalized.length() - 1);
        }
        return normalized.contains("/data/simulations/") && (normalized.endsWith("/fenics-bundle/files/query")
                || normalized.endsWith("/fenics-bundle/samples/query")
                || normalized.endsWith("/fenics-bundle/located-samples/query"));
    }

    /**
     * The time-series queries (docs/api-v2-time-series-design.md §3, §5.2): {@code time-series/query},
     * {@code region-statistics/query} and {@code line-scan/query}, of a job or of field data, in any form routing may
     * match.
     */
    static boolean isTimeSeriesQueryPath(String path) {
        if (path == null) {
            return false;
        }
        String normalized = path.replaceAll(";[^/]*", "");
        while (normalized.endsWith("/") && normalized.length() > 1) {
            normalized = normalized.substring(0, normalized.length() - 1);
        }
        return (normalized.contains("/data/simulations/") || normalized.contains("/data/field-data/"))
                && (normalized.endsWith("/time-series/query") || normalized.endsWith("/region-statistics/query")
                || normalized.endsWith("/line-scan/query"));
    }

    /**
     * The post-processing time-series query (docs/api-v2-exports-postprocessing-design.md §5.1 P3, §5.3: a 64 KB body), in
     * any form routing may match. Checked before {@link #isTimeSeriesQueryPath}, whose suffix it shares.
     */
    static boolean isPostProcessingQueryPath(String path) {
        if (path == null) {
            return false;
        }
        String normalized = path.replaceAll(";[^/]*", "");
        while (normalized.endsWith("/") && normalized.length() > 1) {
            normalized = normalized.substring(0, normalized.length() - 1);
        }
        return normalized.contains("/data/simulations/") && normalized.endsWith("/post-processing/time-series/query");
    }

    @ServerRequestFilter(preMatching = true)
    public Response limit(ContainerRequestContext request) {
        if (!HttpMethod.POST.equals(request.getMethod())) {
            return null;
        }
        String path = request.getUriInfo().getPath();
        boolean bundle = isBundleQueryPath(path);
        boolean postProcessing = !bundle && isPostProcessingQueryPath(path);
        if (postProcessing && !postProcessingServed) {
            // switched off: the endpoint's own 404, before the body is read
            return problemResponses.of(ProblemType.NOT_FOUND, PostProcessingResource.NOT_SERVED, List.of(), null);
        }
        boolean timeSeries = !bundle && !postProcessing && isTimeSeriesQueryPath(path);
        if (!bundle && !postProcessing && !timeSeries && !isQueryPath(path)) {
            return null;
        }
        long limit = bundle ? FenicsBundleResource.MAX_BODY_BYTES
                : timeSeries ? timeSeriesBodyMaxBytes : ClientFunctions.MAX_BODY_BYTES;
        // without a token, from the identity alone: whether a login is linked to a VCell account needs the database,
        // which this filter (on the event loop) does not call; the endpoint checks that once the body is read
        if (!anonymousReads && (securityIdentity == null || securityIdentity.isAnonymous())) {
            return problemResponses.ofThrowable(new SignInRequiredException(
                    "Sign in with a login linked to a VCell account to read simulation results on this server."));
        }
        String length = request.getHeaderString(HttpHeaders.CONTENT_LENGTH);
        if (length == null) {
            return problemResponses.aboutBlank(411, "Length Required");
        }
        long bytes;
        try {
            bytes = Long.parseLong(length.trim());
        } catch (NumberFormatException e) {
            return problemResponses.aboutBlank(411, "Length Required");
        }
        if (bytes <= limit) {
            return null;
        }
        if (timeSeries) {
            // TS-6: every cap of the time-series queries answers 413, the body's as request-too-large
            FieldError tooLarge = TimeSeriesResource.bodyTooLarge(bytes, limit);
            return problemResponses.of(ProblemType.REQUEST_TOO_LARGE, tooLarge.message(), List.of(tooLarge), null);
        }
        if (postProcessing) {
            return problemResponses.of(ProblemType.VALIDATION_FAILED, "The query body is over its limit of " + limit
                    + " bytes.", List.of(org.vcell.api.mapping.data.PostProcessingMapper.bodyTooLarge(bytes)), null);
        }
        if (bundle) {
            return problemResponses.of(ProblemType.VALIDATION_FAILED, "The query body is over its limit of " + limit
                    + " bytes.", List.of(org.vcell.api.mapping.data.FenicsBundleMapper.bodyTooLarge(bytes, limit)), null);
        }
        return problemResponses.of(ProblemType.VALIDATION_FAILED, "The query body is over its limit of "
                + ClientFunctions.MAX_BODY_BYTES + " bytes.", List.of(ClientFunctions.bodyTooLarge(bytes)), null);
    }
}
