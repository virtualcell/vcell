package org.vcell.api.mapping.support;

import java.util.List;
import java.util.stream.Stream;

import org.vcell.api.dto.problem.FieldError;
import org.vcell.api.dto.support.ErrorReport;

/**
 * The checks of an error report sent to {@code POST /api/v2/support/error-reports} (contract-defaults sheet CD-118), and
 * their field errors: a report must say something, and the layout-2 parts need {@code reportVersion} 2, since the
 * layout-1 email has no place for them.
 */
public final class ErrorReportRequests {

    private ErrorReportRequests() {
    }

    /** The field errors of {@code report}, empty when it may be mailed. */
    public static List<FieldError> validate(ErrorReport report) {
        if (isEmpty(report)) {
            return List.of(new FieldError("body", FieldError.REQUIRED, "Give at least one field of the report."));
        }
        boolean layout2 = report.reportVersion() != null && report.reportVersion() >= 2;
        if (!layout2 && Stream.of(report.modelInfo(), report.clientLog(), report.userEvents()).anyMatch(s -> !isBlank(s))) {
            return List.of(new FieldError("reportVersion", FieldError.REQUIRED,
                    "Give reportVersion 2 with modelInfo, clientLog or userEvents."));
        }
        return List.of();
    }

    /** The field error of a body of {@code bytes} over the limit of {@code maxBytes}. */
    public static FieldError bodyTooLarge(long bytes, long maxBytes) {
        return new FieldError("body", FieldError.TOO_MANY,
                "The report is " + bytes + " bytes, over the limit of " + maxBytes + ". Shorten the client log.");
    }

    static boolean isEmpty(ErrorReport r) {
        return r == null || Stream.of(r.userName(), r.userMessage(), r.exceptionMessage(), r.stackTrace(),
                r.softwareVersion(), r.platform(), r.modelInfo(), r.clientLog(), r.userEvents())
                .allMatch(ErrorReportRequests::isBlank);
    }

    private static boolean isBlank(String s) {
        return s == null || s.isBlank();
    }
}
