package org.vcell.restq.v2;

import jakarta.inject.Inject;
import jakarta.ws.rs.container.ContainerRequestContext;
import jakarta.ws.rs.core.Response;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.eclipse.microprofile.metrics.Metadata;
import org.eclipse.microprofile.metrics.MetricRegistry;
import org.eclipse.microprofile.metrics.Tag;
import org.jboss.resteasy.reactive.server.ServerRequestFilter;
import org.vcell.restq.v2.problems.ProblemResponses;

/**
 * The area gate (migration plan D-22; docs/api-v2-dataset-metadata-design.md §3.2, DM-11): before routing, a
 * request for an {@code /api/v2} path of an area this server does not serve ({@link ApiAreas}) is answered
 * {@code 404} with {@code type: about:blank}, the answer for a route that does not exist here, never the
 * catalogue's {@code not-found} (which means "no such object"). The refusal is logged at {@code WARN} with the
 * area and counted ({@value #REFUSED_METRIC}, tag {@code area}), because it means the ingress sent a request to
 * the wrong deployment: a misrouted request fails loudly and is visible, instead of looking like a missing
 * object. {@code /api/v1} and {@code /api/v0} paths are not gated.
 *
 * <p>The gate classifies {@code UriInfo.getPath()}, which is the path the router matches on, decoded: Vert.x's
 * normalized path (dot segments removed, doubled slashes collapsed, unreserved characters decoded), with matrix
 * parameters already dropped by RESTEasy Reactive. So no spelling of a data path ({@code /api/v2//data},
 * {@code /api/v2;x/data}, {@code /api/v2/x/../data}, {@code /api/v2/%64ata}) reaches a data resource on a core pod,
 * and no spelling of a core path ({@code /api/v2/data/../capabilities}) reaches a core resource on a data pod
 * ({@code AreaGatePathNormalizationTest}, {@code AreaGateDataPodPathNormalizationTest}). Do not classify the raw
 * request URI instead: those tests fail.
 *
 * <p>The {@code VCell-Api-Areas} header on the refusal (and on every other {@code /api/v2} response) is added by
 * {@link ApiAreaHeader}.
 */
public class ApiAreaGate {

    private static final Logger lg = LogManager.getLogger(ApiAreaGate.class);

    /** Counter of requests refused because this server does not serve their area. */
    public static final String REFUSED_METRIC = "vcell_api_area_refused";

    static final Metadata REFUSED = Metadata.builder()
            .withName(REFUSED_METRIC)
            .withDescription("Requests for an /api/v2 path of an API area this server does not serve "
                    + "(vcell.api.areas), answered 404: a request the ingress routed to the wrong deployment.")
            .build();

    /** Longest part of a caller's path that is logged (style guide §7.1: caller values are capped). */
    static final int MAX_LOGGED_PATH = 200;

    @Inject
    ApiAreas apiAreas;

    @Inject
    ProblemResponses problemResponses;

    @Inject
    MetricRegistry metrics;

    @ServerRequestFilter(preMatching = true)
    public Response gate(ContainerRequestContext request) {
        String path = request.getUriInfo().getPath();
        String area = ApiAreas.areaOf(path);
        if (area == null || apiAreas.serves(area)) {
            return null;
        }
        lg.warn("api area refused: area " + area + " is not served here (" + ApiAreas.SETTING + "="
                + apiAreas.headerValue() + "): " + request.getMethod() + " " + printable(path));
        metrics.counter(REFUSED, new Tag("area", area)).inc();
        return problemResponses.aboutBlank(404, "Not Found");
    }

    /** The path made printable and capped in length, for the log. */
    static String printable(String path) {
        StringBuilder b = new StringBuilder(Math.min(path.length(), MAX_LOGGED_PATH) + 3);
        for (int i = 0; i < path.length() && i < MAX_LOGGED_PATH; i++) {
            char c = path.charAt(i);
            b.append(c >= 0x20 && c < 0x7f ? c : '?');
        }
        if (path.length() > MAX_LOGGED_PATH) {
            b.append("...");
        }
        return b.toString();
    }
}
