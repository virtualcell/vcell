package org.vcell.restq.openapi;

import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import io.quarkus.smallrye.openapi.OpenApiFilter;
import org.eclipse.microprofile.openapi.OASFactory;
import org.eclipse.microprofile.openapi.OASFilter;
import org.eclipse.microprofile.openapi.models.OpenAPI;
import org.eclipse.microprofile.openapi.models.Operation;
import org.eclipse.microprofile.openapi.models.PathItem;
import org.eclipse.microprofile.openapi.models.headers.Header;
import org.eclipse.microprofile.openapi.models.responses.APIResponse;
import org.eclipse.microprofile.openapi.models.responses.APIResponses;
import org.eclipse.microprofile.openapi.models.security.SecurityRequirement;
import org.jboss.jandex.IndexView;
import org.vcell.api.dto.problem.Problem;
import org.vcell.restq.v2.meta.VersionResource;

/**
 * Documents the anonymous limiter's answers (docs/api-v2-anonymous-limits-design.md §3.5, D20-7, D20-8) on every
 * {@code /api/v1} and {@code /api/v2} operation that admits anonymous callers (no security requirement, or an empty
 * one among its alternatives), but {@code GET /api/v2/version}: {@code 429 too-many-requests} and {@code 503
 * service-unavailable}, each with its {@code Retry-After} header. An operation that already documents a {@code 503}
 * (an unavailable dependency) keeps its description, extended with the anonymous capacity, and gains the header if it
 * lacks it. The answers come from a filter in front of the endpoints ({@link org.vcell.restq.limits.AnonymousLimitFilter}),
 * so they are added here rather than annotated on each endpoint. The 429's text names the kinds of limit but no numbers
 * (CD-109; D20-8: no {@code RateLimit} headers). The operation's responses are kept sorted by status.
 */
@OpenApiFilter(OpenApiFilter.RunStage.BUILD)
public class AnonymousLimitResponsesFilter implements OASFilter {

    static final String TOO_MANY = "429";
    static final String UNAVAILABLE = "503";
    static final String RETRY_AFTER = "Retry-After";

    /**
     * No numbers (contract-defaults CD-109, lead architect 2026-12-10): the limits are settings of each server, and a
     * number here went stale in 71 copies (CD-112) and churned all three generated clients on every change.
     */
    static final String TOO_MANY_DESCRIPTION = "Problem too-many-requests: an anonymous caller (no token, or a login with "
            + "no linked VCell account) is over its share of this server, per client address: a burst of requests, a "
            + "rate a second or an hour, or a number of requests at once. The limits are this server's settings (per "
            + "server instance; heavier requests cost more). The member 'reason' says which: rate, hourly or "
            + "concurrency. Wait Retry-After seconds and retry, or sign in, which removes these limits.";
    static final String UNAVAILABLE_DESCRIPTION = "Problem service-unavailable: this server's capacity for anonymous "
            + "callers is full. Retry after Retry-After seconds, or sign in.";
    static final String UNAVAILABLE_ADDITION = " Also when this server's capacity for anonymous callers is full "
            + "(sign in, or retry after Retry-After seconds).";

    /** In every 503 text this filter wrote, so that it adds nothing twice (the filter may run more than once). */
    static final String ANONYMOUS_CAPACITY = "capacity for anonymous callers";

    public AnonymousLimitResponsesFilter(IndexView view) {
    }

    @Override
    public void filterOpenAPI(OpenAPI openAPI) {
        if (openAPI.getPaths() == null || openAPI.getPaths().getPathItems() == null) {
            return;
        }
        for (Map.Entry<String, PathItem> path : openAPI.getPaths().getPathItems().entrySet()) {
            if (!isLimited(path.getKey())) {
                continue;
            }
            for (Operation operation : path.getValue().getOperations().values()) {
                if (admitsAnonymous(operation)) {
                    addLimitResponses(operation);
                }
            }
        }
    }

    static boolean isLimited(String path) {
        boolean api = path.equals("/api/v1") || path.startsWith("/api/v1/") || path.equals("/api/v2") || path.startsWith("/api/v2/");
        return api && !path.equals(VersionResource.PATH);
    }

    /** No security requirement, or an empty one among the alternatives (optional sign-in). */
    static boolean admitsAnonymous(Operation operation) {
        List<SecurityRequirement> security = operation.getSecurity();
        if (security == null || security.isEmpty()) {
            return true;
        }
        for (SecurityRequirement requirement : security) {
            if (requirement == null || requirement.getSchemes() == null || requirement.getSchemes().isEmpty()) {
                return true;
            }
        }
        return false;
    }

    private static void addLimitResponses(Operation operation) {
        APIResponses responses = operation.getResponses();
        if (responses == null || responses.getAPIResponses() == null) {
            return;
        }
        Map<String, APIResponse> sorted = new TreeMap<>(responses.getAPIResponses());
        if (!sorted.containsKey(TOO_MANY)) {
            sorted.put(TOO_MANY, problem(TOO_MANY_DESCRIPTION));
        }
        APIResponse unavailable = sorted.get(UNAVAILABLE);
        if (unavailable == null) {
            sorted.put(UNAVAILABLE, problem(UNAVAILABLE_DESCRIPTION));
        } else {
            String description = unavailable.getDescription();
            if (description == null || !description.contains(ANONYMOUS_CAPACITY)) {
                unavailable.setDescription((description == null ? "Problem service-unavailable." : description) + UNAVAILABLE_ADDITION);
            }
            if (unavailable.getHeaders() == null || !unavailable.getHeaders().containsKey(RETRY_AFTER)) {
                unavailable.addHeader(RETRY_AFTER, retryAfter());
            }
        }
        for (String status : responses.getAPIResponses().keySet().toArray(new String[0])) {
            responses.removeAPIResponse(status);
        }
        responses.setAPIResponses(sorted);
    }

    private static APIResponse problem(String description) {
        return OASFactory.createAPIResponse().description(description)
                .addHeader(RETRY_AFTER, retryAfter())
                .content(OASFactory.createContent().addMediaType(Problem.MEDIA_TYPE, OASFactory.createMediaType()
                        .schema(OASFactory.createSchema().ref("Problem"))));
    }

    private static Header retryAfter() {
        return OASFactory.createHeader().description("Seconds to wait before retrying.")
                .schema(OASFactory.createSchema().type(org.eclipse.microprofile.openapi.models.media.Schema.SchemaType.INTEGER));
    }
}
