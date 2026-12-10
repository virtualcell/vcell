package org.vcell.restq.v2.support;

import java.util.List;

import jakarta.inject.Inject;
import jakarta.ws.rs.HttpMethod;
import jakarta.ws.rs.container.ContainerRequestContext;
import jakarta.ws.rs.core.HttpHeaders;
import jakarta.ws.rs.core.Response;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.jboss.resteasy.reactive.server.ServerRequestFilter;
import org.vcell.api.dto.problem.FieldError;
import org.vcell.api.dto.problem.ProblemType;
import org.vcell.restq.v2.problems.ProblemResponses;

/**
 * Bounds an error report's body before it is read ({@link ErrorReportResource}): no {@code Content-Length} (a chunked
 * body) is {@code 411}, one over {@code vcell.api.support.error-report-max-bytes} is {@code 413 request-too-large}, so
 * no caller, signed in or not, can make the server read or buffer more than that. The default, 4 MB, is several times
 * the largest report the desktop sends (its last 1,000 log lines, the model's summary and the recorded events).
 */
public class ErrorReportBodyLimit {

    /** {@code vcell.api.support.error-report-max-bytes}. */
    static final String MAX_BYTES_SETTING = "vcell.api.support.error-report-max-bytes";
    /** Its default: 4 MB. */
    static final long DEFAULT_MAX_BYTES = 4L << 20;

    @Inject
    ProblemResponses problemResponses;

    @ConfigProperty(name = MAX_BYTES_SETTING, defaultValue = "4194304")
    long maxBytes;

    /** Whether {@code path} is the endpoint's, in any form routing may match it in (matrix parameters, final slashes). */
    static boolean isReportPath(String path) {
        if (path == null) {
            return false;
        }
        String normalized = path.replaceAll(";[^/]*", "");
        while (normalized.endsWith("/") && normalized.length() > 1) {
            normalized = normalized.substring(0, normalized.length() - 1);
        }
        return normalized.equals(ErrorReportResource.PATH);
    }

    @ServerRequestFilter(preMatching = true)
    public Response limit(ContainerRequestContext request) {
        if (!HttpMethod.POST.equals(request.getMethod()) || !isReportPath(request.getUriInfo().getPath())) {
            return null;
        }
        String length = request.getHeaderString(HttpHeaders.CONTENT_LENGTH);
        long bytes;
        try {
            bytes = length == null ? -1 : Long.parseLong(length.trim());
        } catch (NumberFormatException e) {
            bytes = -1;
        }
        if (bytes < 0) {
            return problemResponses.aboutBlank(411, "Length Required");
        }
        if (bytes <= maxBytes) {
            return null;
        }
        FieldError tooLarge = new FieldError("body", FieldError.TOO_LONG,
                "The report is " + bytes + " bytes, over the limit of " + maxBytes + ". Shorten the client log.");
        return problemResponses.of(ProblemType.REQUEST_TOO_LARGE, tooLarge.message(), List.of(tooLarge), null);
    }
}
