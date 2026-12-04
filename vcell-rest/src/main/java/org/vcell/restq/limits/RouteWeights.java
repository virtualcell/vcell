package org.vcell.restq.limits;

import java.util.Set;

import org.vcell.restq.v2.meta.VersionResource;

/**
 * What an anonymous request costs up front (docs/api-v2-anonymous-limits-design.md §3.2, D20-5): 1 token for every
 * request, {@code 304}, {@code 404} and every other {@code 4xx} included, because each costs database queries;
 * {@value #HEAVY} for the few anonymous v1 routes that parse a whole document or compute. {@code GET /api/v2/version} is
 * exempt, as the {@code 426} gate exempts it, so a refused client can always read why. A table in code, not settings.
 */
final class RouteWeights {

    static final int HEAVY = 10;

    /** The heavy routes, as "METHOD route-template". */
    static final Set<String> HEAVY_ROUTES = Set.of(
            "GET /api/v1/bioModel/{bioModelID}",
            "GET /api/v1/bioModel/{bioModelID}/vcml_download",
            "GET /api/v1/vcInfoContainer");

    /** Every POST under this prefix is heavy: the solver input routes. */
    static final String HEAVY_POST_PREFIX = "/api/v1/solver/";

    private RouteWeights() {
    }

    /** True for a path the limiter never charges or refuses: {@code /api/v2/version}, with or without a final slash. */
    static boolean isExempt(String path) {
        return path.equals(VersionResource.PATH) || path.equals(VersionResource.PATH + "/");
    }

    /** The up-front tokens of a request whose matched route template is {@code route} (null if unknown). */
    static int weight(String requestMethod, String route) {
        if (route == null) {
            return 1;
        }
        // JAX-RS answers HEAD by running the GET method in full: it costs what GET costs
        String method = "HEAD".equals(requestMethod) ? "GET" : requestMethod;
        if (HEAVY_ROUTES.contains(method + " " + route)) {
            return HEAVY;
        }
        if ("POST".equals(method) && route.startsWith(HEAVY_POST_PREFIX)) {
            return HEAVY;
        }
        return 1;
    }
}
