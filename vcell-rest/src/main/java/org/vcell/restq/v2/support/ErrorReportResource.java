package org.vcell.restq.v2.support;

import java.util.List;
import java.util.stream.Stream;

import jakarta.annotation.security.PermitAll;
import jakarta.inject.Inject;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import org.eclipse.microprofile.openapi.annotations.Operation;
import org.eclipse.microprofile.openapi.annotations.media.Content;
import org.eclipse.microprofile.openapi.annotations.media.Schema;
import org.eclipse.microprofile.openapi.annotations.parameters.RequestBody;
import org.eclipse.microprofile.openapi.annotations.responses.APIResponse;
import org.eclipse.microprofile.openapi.annotations.tags.Tag;
import org.vcell.api.dto.problem.FieldError;
import org.vcell.api.dto.problem.Problem;
import org.vcell.api.dto.problem.ProblemType;
import org.vcell.api.dto.support.ErrorReport;
import org.vcell.restq.v2.ApiV2;
import org.vcell.restq.v2.problems.ProblemException;

/**
 * {@code POST /api/v2/support/error-reports}: an error report for VCell support, from a desktop signed in or not
 * (contract-defaults sheet CD-118). The thin v2 form of {@code POST /api/v0/contactus}: the same report, delivered the
 * same way (an email to VCell support, laid out by {@code ErrorUtils.ErrorReport.toEmailText}), answered {@code 202}.
 *
 * <p>Access (docs/api-style-guide.md §10.3): public, as {@code /api/v0/contactus} is: a desktop that is not signed in
 * reports its errors too. Anonymous callers go through the anonymous limiter like every {@code /api/v2} request, at the
 * heavy weight ({@code vcell.api.anonymous.heavy-routes}), since each report is an email. A token that is sent but
 * invalid is refused with {@code 401} by proactive authentication. The user name is the one the client reports, as on
 * v0; the server does not verify it.
 *
 * <p>The body is bounded before it is read ({@link ErrorReportBodyLimit}). Nothing of the report is logged: the request
 * line carries the route and status only, and a delivery failure logs its cause, not the report.
 */
@Path(ErrorReportResource.PATH)
@Tag(name = ApiV2.TAG_SUPPORT, description = "Reports sent to the VCell team, such as the desktop's error reports.")
@PermitAll
public class ErrorReportResource {

    /** The endpoint's path. */
    public static final String PATH = ApiV2.PATH + "/support/error-reports";

    private static final String PROBLEM = Problem.MEDIA_TYPE;

    @Inject
    ErrorReportMailer mailer;

    @POST
    @Consumes(MediaType.APPLICATION_JSON)
    @Operation(operationId = "createErrorReport", summary = "Send an error report to VCell support",
            description = "Delivers an error report to VCell support by email, as the VCell desktop sends it when the "
                    + "user agrees to report an error. Public: no sign-in is needed. The user name is the one the "
                    + "client reports; the server does not verify it. The body is at most "
                    + ErrorReportBodyLimit.DEFAULT_MAX_BYTES + " bytes by default and must have a Content-Length. "
                    + "A token that is sent but invalid or expired gets 401 (not-authenticated).")
    @RequestBody(required = true, content = @Content(mediaType = MediaType.APPLICATION_JSON,
            schema = @Schema(implementation = ErrorReport.class)))
    @APIResponse(responseCode = "202", description = "The report was handed to the mail server for VCell support.")
    @APIResponse(responseCode = "400", description = "Problem validation-failed: the report is empty (errors[] names "
            + "the body), modelInfo, clientLog or userEvents is given without reportVersion 2 (errors[] names "
            + "reportVersion), or the body is not a valid report.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "401", description = "Problem not-authenticated: a token was sent but is invalid or expired.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "411", description = "Problem about:blank: the request has no Content-Length.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "413", description = "Problem request-too-large: the body is over the size limit.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "415", description = "Problem about:blank: the request body is not application/json.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "500", description = "Problem internal-error: unexpected server error.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "503", description = "Problem service-unavailable: the mail server could not take the "
            + "report. Retry after Retry-After seconds.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    public Response createErrorReport(ErrorReport report) {
        if (isEmpty(report)) {
            throw new ProblemException(ProblemType.VALIDATION_FAILED, "The error report is empty.",
                    List.of(new FieldError("body", FieldError.REQUIRED, "Give at least one field of the report.")));
        }
        if ((report.reportVersion() == null || report.reportVersion() < 2)
                && Stream.of(report.modelInfo(), report.clientLog(), report.userEvents()).anyMatch(s -> s != null && !s.isBlank())) {
            // the layout-1 email has no place for them: refused rather than mailed without them
            throw new ProblemException(ProblemType.VALIDATION_FAILED, "modelInfo, clientLog and userEvents need reportVersion 2.",
                    List.of(new FieldError("reportVersion", FieldError.REQUIRED,
                            "Give reportVersion 2 with modelInfo, clientLog or userEvents.")));
        }
        mailer.send(report);
        return Response.accepted().build();
    }

    static boolean isEmpty(ErrorReport r) {
        return r == null || Stream.of(r.userName(), r.userMessage(), r.exceptionMessage(), r.stackTrace(),
                r.softwareVersion(), r.platform(), r.modelInfo(), r.clientLog(), r.userEvents())
                .allMatch(s -> s == null || s.isBlank());
    }
}
