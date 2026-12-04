package org.vcell.restq.v2;

import io.quarkus.vertx.http.runtime.filters.Filters;
import io.vertx.ext.web.RoutingContext;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;
import jakarta.inject.Inject;

/**
 * Adds the {@value ApiAreas#HEADER} header, the areas this server serves ({@code core,data}), to <b>every</b>
 * {@code /api/v2} response (docs/api-v2-dataset-metadata-design.md §3.2, DM-11): successes, problems, the area
 * gate's refusals, unknown routes, and the 401 that proactive authentication answers before JAX-RS runs. It is
 * for operations, to see which deployment answered; clients decide by {@code GET /api/v2/capabilities} (DM-12).
 *
 * <p>A Vert.x filter that runs before authentication, so no response escapes it; the header is set when the
 * response's headers are written, whoever writes them. {@code /api/v1} and {@code /api/v0} responses are not
 * touched.
 */
@ApplicationScoped
public class ApiAreaHeader {

    /**
     * Filter priority: above Quarkus's authentication (200) and CORS (300) filters, so the header is in place
     * before either can answer.
     */
    static final int PRIORITY = 1000;

    @Inject
    ApiAreas apiAreas;

    void register(@Observes Filters filters) {
        String value = apiAreas.headerValue();
        filters.register(rc -> addHeader(rc, value), PRIORITY);
    }

    static void addHeader(RoutingContext rc, String value) {
        if (ApiV2.isV2Path(withoutMatrixParameters(rc.normalizedPath()))) {
            rc.addHeadersEndHandler(v -> rc.response().headers().set(ApiAreas.HEADER, value));
        }
        rc.next();
    }

    /**
     * The path with every segment's matrix parameters dropped ({@code /api/v2;x/data} → {@code /api/v2/data}), as
     * RESTEasy Reactive drops them before routing: Vert.x's normalized path keeps them, so without this a request
     * the router serves as {@code /api/v2} would get no header.
     */
    static String withoutMatrixParameters(String path) {
        if (path == null || path.indexOf(';') < 0) {
            return path;
        }
        StringBuilder b = new StringBuilder(path.length());
        boolean inParameters = false;
        for (int i = 0; i < path.length(); i++) {
            char c = path.charAt(i);
            if (c == '/') {
                inParameters = false;
            } else if (c == ';') {
                inParameters = true;
            }
            if (!inParameters) {
                b.append(c);
            }
        }
        return b.toString();
    }
}
