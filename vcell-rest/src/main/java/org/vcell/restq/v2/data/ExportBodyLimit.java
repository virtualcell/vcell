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
import org.vcell.api.mapping.exports.ExportFormats;
import org.vcell.restq.v2.problems.ProblemResponses;
import org.vcell.restq.v2.problems.SignInRequiredException;

/**
 * What X1 ({@code POST /api/v2/data/exports/{format}}) checks before its body is read
 * (docs/api-v2-exports-postprocessing-design.md §4.8), so no caller can make the server read, buffer or parse more than
 * {@value ExportJobsService#BODY_MAX_SETTING} (256 KB, CD-93):
 * <ol>
 *   <li>the switch ({@value ExportJobsService#SERVED_SETTING}): off, {@code 404}, as the endpoint answers;</li>
 *   <li>a caller without a token: {@code 401}, as {@code @Authenticated} answers (a login not linked to a VCell account
 *       is refused by the endpoint, after the body is read: telling it needs the database);</li>
 *   <li>a body without a {@code Content-Length} (chunked): {@code 411 Length Required};</li>
 *   <li>a {@code Content-Length} over the limit: {@code 413 request-too-large} (field {@code body}, code
 *       {@code too-many}).</li>
 * </ol>
 */
public class ExportBodyLimit {

    @Inject
    ProblemResponses problemResponses;

    @Inject
    SecurityIdentity securityIdentity;

    @ConfigProperty(name = ExportJobsService.SERVED_SETTING, defaultValue = "false")
    boolean served;

    @ConfigProperty(name = ExportJobsService.BODY_MAX_SETTING, defaultValue = "262144")
    long bodyMaxBytes;

    /**
     * Whether {@code path} is an X1 path, in any form routing may match it in: matrix parameters on any segment and
     * trailing slashes are dropped before comparing, so a variant the router sends to the endpoint is never let past.
     */
    static boolean isCreatePath(String path) {
        if (path == null) {
            return false;
        }
        String normalized = path.replaceAll(";[^/]*", "");
        while (normalized.endsWith("/") && normalized.length() > 1) {
            normalized = normalized.substring(0, normalized.length() - 1);
        }
        String prefix = "/api/v2/data/exports/";
        int at = normalized.indexOf(prefix);
        if (at < 0) {
            return false;
        }
        String format = normalized.substring(at + prefix.length());
        return !format.contains("/") && ExportFormats.paths().contains(format);
    }

    /** The body over its limit. */
    static FieldError bodyTooLarge(long bytes, long limit) {
        return org.vcell.api.mapping.exports.ExportRequestValidator.error("body", FieldError.TOO_MANY, "The body has " + bytes + " bytes; an export request has at "
                + "most " + limit + ".");
    }

    @ServerRequestFilter(preMatching = true)
    public Response limit(ContainerRequestContext request) {
        if (!HttpMethod.POST.equals(request.getMethod()) || !isCreatePath(request.getUriInfo().getPath())) {
            return null;
        }
        if (!served) {
            return problemResponses.of(ProblemType.NOT_FOUND, ExportsResource.NOT_SERVED, List.of(), null);
        }
        if (securityIdentity == null || securityIdentity.isAnonymous()) {
            return problemResponses.ofThrowable(new SignInRequiredException("Sign in to export simulation results."));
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
        if (bytes <= bodyMaxBytes) {
            return null;
        }
        FieldError tooLarge = bodyTooLarge(bytes, bodyMaxBytes);
        return problemResponses.of(ProblemType.REQUEST_TOO_LARGE, tooLarge.message(), List.of(tooLarge), null);
    }
}
