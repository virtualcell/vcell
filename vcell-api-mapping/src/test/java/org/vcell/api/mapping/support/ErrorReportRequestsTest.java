package org.vcell.api.mapping.support;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.vcell.api.dto.problem.FieldError;
import org.vcell.api.dto.support.ErrorReport;

@Tag("Fast")
public class ErrorReportRequestsTest {

    static ErrorReport report(String userMessage, Integer version, String clientLog) {
        return new ErrorReport(null, userMessage, null, null, null, null, version, null, clientLog, null);
    }

    @Test
    public void anEmptyReportNamesTheBody() {
        assertEquals("body", ErrorReportRequests.validate(null).get(0).field());
        assertEquals("body", ErrorReportRequests.validate(report(" ", null, null)).get(0).field());
    }

    @Test
    public void layout2PartsNeedVersion2() {
        assertEquals("reportVersion", ErrorReportRequests.validate(report("x", null, "log")).get(0).field());
        assertEquals("reportVersion", ErrorReportRequests.validate(report("x", 1, "log")).get(0).field());
        assertEquals(List.of(), ErrorReportRequests.validate(report("x", 2, "log")));
        assertEquals(List.of(), ErrorReportRequests.validate(report("x", null, null)));
    }

    @Test
    public void anOversizedBodyIsTooMany() {
        FieldError e = ErrorReportRequests.bodyTooLarge(5, 4);
        assertEquals("body", e.field());
        assertEquals(FieldError.TOO_MANY, e.code());
    }
}
