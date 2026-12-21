package org.vcell.restq.limits;

import java.util.LinkedHashSet;
import java.util.Set;

import org.vcell.restq.v2.meta.VersionResource;

/**
 * What an anonymous request costs up front (docs/api-v2-anonymous-limits-design.md §3.2, D20-5): 1 token for every
 * request, {@code 304}, {@code 404} and every other {@code 4xx} included, because each costs database queries;
 * {@code heavy-weight} (10) for the few anonymous v1 routes that parse a whole document or compute, and for the error
 * reports, each of which is an email ({@code heavy-routes}); 0 for the {@code free-routes}, by default {@code GET /api/v2/announcement}, the heartbeat of
 * every signed-out desktop (D20-5 as amended 2026-12-04: a classroom of desktops behind one address must not spend its
 * budget polling). A route of weight 0 is still admitted through the limiter, so it still holds an address and a pod
 * concurrency slot, and is still counted and logged; it can never be refused for rate or hourly.
 * {@code GET /api/v2/version} is exempt altogether, as the {@code 426} gate exempts it, so a refused client can always
 * read why (not a setting: it is what lets a refused client learn why).
 *
 * <p>The weight and both route lists are settings ({@link AnonymousLimitSettings}, amended 2026-12-04: every limit is
 * tunable per site). A route is {@code "METHOD route-template"}; one ending in {@code *} matches every route template
 * with that prefix ({@code POST /api/v1/solver/*}).
 */
final class RouteWeights {

    /** The default of {@code heavy-weight}. */
    static final int HEAVY = 10;

    /** The default of {@code heavy-routes}. */
    static final String DEFAULT_HEAVY_ROUTES = "GET /api/v1/bioModel/{bioModelID},"
            + "GET /api/v1/bioModel/{bioModelID}/vcml_download,"
            + "GET /api/v1/vcInfoContainer,"
            + "POST /api/v1/solver/*,"
            // the ported vcell-api downloads, diagram, simulation, ModelBrick fragment and job values: each parses a
            // whole BioModel or reads unbounded results (#2658)
            + "GET /api/v0/biomodel/{biomodelid}/biomodel.vcml,"
            + "GET /api/v0/biomodel/{biomodelid}/simulation/{simulationid},"
            + "GET /api/v0/modelbrick,"
            + "GET /api/v0/simdata/{simdataid}/jobindex/{jobindex},"
            + "GET /api/v0/biomodel/{biomodelid}/biomodel.sbml,"
            + "GET /api/v0/biomodel/{biomodelid}/biomodel.bngl,"
            + "GET /api/v0/biomodel/{biomodelid}/biomodel.omex,"
            + "GET /api/v0/biomodel/{biomodelid}/diagram,"
            // each report is an email to VCell support (CD-118)
            + "POST /api/v2/support/error-reports";

    /** The default of {@code free-routes}. */
    static final String DEFAULT_FREE_ROUTES = "GET /api/v2/announcement";

    /** The code defaults. */
    static final RouteWeights DEFAULTS = new RouteWeights(HEAVY, parse(DEFAULT_HEAVY_ROUTES), parse(DEFAULT_FREE_ROUTES));

    private final int heavyWeight;
    private final Set<String> heavyRoutes;
    private final Set<String> freeRoutes;

    RouteWeights(int heavyWeight, Set<String> heavyRoutes, Set<String> freeRoutes) {
        this.heavyWeight = heavyWeight;
        this.heavyRoutes = Set.copyOf(heavyRoutes);
        this.freeRoutes = Set.copyOf(freeRoutes);
    }

    /** A comma-separated list of {@code "METHOD route-template"}; blank entries and {@code none} are skipped. */
    static Set<String> parse(String list) {
        Set<String> routes = new LinkedHashSet<>();
        if (list != null) {
            for (String part : list.split(",")) {
                String r = part.trim().replaceAll("\\s+", " ");
                if (!r.isEmpty() && !r.equalsIgnoreCase("none")) {
                    if (r.indexOf(' ') < 1) {
                        throw new IllegalStateException("a route must be \"METHOD route-template\", not '" + r
                                + "' (docs/api-v2-anonymous-limits-design.md §4.1)");
                    }
                    routes.add(r);
                }
            }
        }
        return routes;
    }

    int heavyWeight() {
        return heavyWeight;
    }

    Set<String> heavyRoutes() {
        return heavyRoutes;
    }

    Set<String> freeRoutes() {
        return freeRoutes;
    }

    /** True for a path the limiter never charges or refuses: {@code /api/v2/version}, with or without a final slash. */
    static boolean isExempt(String path) {
        return path.equals(VersionResource.PATH) || path.equals(VersionResource.PATH + "/");
    }

    /** {@link #weightOf} with the code defaults. */
    static int weight(String requestMethod, String route) {
        return DEFAULTS.weightOf(requestMethod, route);
    }

    /** The up-front tokens of a request whose matched route template is {@code route} (null if unknown). */
    int weightOf(String requestMethod, String route) {
        if (route == null) {
            return 1;
        }
        // JAX-RS answers HEAD by running the GET method in full: it costs what GET costs
        String method = "HEAD".equals(requestMethod) ? "GET" : requestMethod;
        String key = method + " " + route;
        if (matches(freeRoutes, key)) {
            return 0;
        }
        if (matches(heavyRoutes, key)) {
            return heavyWeight;
        }
        return 1;
    }

    private static boolean matches(Set<String> routes, String key) {
        if (routes.contains(key)) {
            return true;
        }
        for (String r : routes) {
            if (r.endsWith("*") && key.startsWith(r.substring(0, r.length() - 1))) {
                return true;
            }
        }
        return false;
    }

    @Override
    public String toString() {
        return "heavy-weight=" + heavyWeight + ", heavy-routes=" + heavyRoutes + ", free-routes=" + freeRoutes;
    }
}
