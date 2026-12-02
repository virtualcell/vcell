package org.vcell.api.mapping.problem;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.vcell.api.dto.problem.FieldError;
import org.vcell.api.dto.problem.Problem;
import org.vcell.api.dto.problem.ProblemType;
import org.vcell.util.DataAccessException;
import org.vcell.util.ObjectNotFoundException;
import org.vcell.util.PermissionException;

/** DB-free tests for {@link ProblemMapper} (docs/api-style-guide.md §9.4). */
@Tag("Fast")
public class ProblemMapperTest {

    @Test
    public void aProblemCarriesItsTypesUriTitleAndStatus() {
        Problem p = ProblemMapper.problem(ProblemType.NOT_AUTHENTICATED, "Sign in.", "/api/v2/x", "req-12345678", null);
        assertEquals("/api/problems/not-authenticated", p.type());
        assertEquals(ProblemType.NOT_AUTHENTICATED.title(), p.title());
        assertEquals(401, p.status());
        assertEquals("/api/v2/x", p.instance());
        assertEquals("req-12345678", p.requestId());
        assertNull(p.errors(), "no errors[] unless validation failed");
    }

    @Test
    public void tooManyRequestsSaysTheServerIsBusy() {
        // after the client's one retry (anonymous-access design §4.3), whatever its type URI
        Exception busy = ProblemMapper.toDomainException(new Problem("/api/problems/rate-limited", "Too many requests", 429, null, null, null, null));
        assertInstanceOf(DataAccessException.class, busy);
        assertEquals(ProblemMapper.SERVER_BUSY, busy.getMessage());
        // the control: another status keeps its own message
        Exception other = ProblemMapper.toDomainException(new Problem("/api/problems/service-unavailable", "Unavailable", 503, null, null, null, null));
        assertTrue(!ProblemMapper.SERVER_BUSY.equals(other.getMessage()));
    }

    @Test
    public void theServerNeverSendsUnknown() {
        assertThrows(IllegalArgumentException.class, () -> ProblemMapper.problem(ProblemType.UNKNOWN, null, null, null, null));
    }

    @Test
    public void frameworkStatusesWithOneCataloguedTypeUseIt() {
        assertEquals(ProblemType.NOT_FOUND.type(), ProblemMapper.forStatus(404, "Not Found", null, null).type());
        assertEquals(ProblemType.INTERNAL_ERROR.type(), ProblemMapper.forStatus(500, "Internal Server Error", null, null).type());
        assertEquals(ProblemType.INTERNAL_ERROR.type(), ProblemMapper.forStatus(502, "Bad Gateway", null, null).type());
    }

    @Test
    public void otherFrameworkStatusesAreAboutBlankWithTheReasonPhrase() {
        Problem p = ProblemMapper.forStatus(405, "Method Not Allowed", "/api/v2/x", null);
        assertEquals(ProblemType.ABOUT_BLANK, p.type());
        assertEquals("Method Not Allowed", p.title());
        assertEquals(405, p.status());
    }

    @Test
    public void aboutBlankIsAboutBlankEvenForAStatusWithACataloguedType() {
        // a refused API area (DM-11): a plain no-route 404, not the catalogue's not-found
        Problem p = ProblemMapper.aboutBlank(404, "Not Found", "/api/v2/data/x", "req-12345678");
        assertEquals(ProblemType.ABOUT_BLANK, p.type());
        assertEquals("Not Found", p.title());
        assertEquals(404, p.status());
        assertEquals("/api/v2/data/x", p.instance());
        assertEquals("req-12345678", p.requestId());
        assertEquals("HTTP 404", ProblemMapper.aboutBlank(404, null, null, null).title());
    }

    @Test
    public void domainExceptionsMapToTheirTypes() {
        assertEquals(ProblemType.NOT_FOUND, ProblemMapper.typeOf(new ObjectNotFoundException("x")));
        assertEquals(ProblemType.FORBIDDEN, ProblemMapper.typeOf(new PermissionException("x")));
        assertEquals(ProblemType.INTERNAL_ERROR, ProblemMapper.typeOf(new DataAccessException("x")));
        assertEquals(ProblemType.INTERNAL_ERROR, ProblemMapper.typeOf(new NullPointerException()));
    }

    @Test
    public void problemsMapBackToTheDomainExceptionsTheDesktopHandles() {
        assertInstanceOf(ObjectNotFoundException.class, back(ProblemType.NOT_FOUND));
        assertInstanceOf(PermissionException.class, back(ProblemType.FORBIDDEN));
        assertInstanceOf(PermissionException.class, back(ProblemType.NOT_AUTHENTICATED));
        assertInstanceOf(PermissionException.class, back(ProblemType.ACCOUNT_NOT_LINKED));
        assertInstanceOf(IllegalArgumentException.class, back(ProblemType.VALIDATION_FAILED));
        assertInstanceOf(IllegalArgumentException.class, back(ProblemType.REQUEST_TOO_LARGE));
        Exception e = back(ProblemType.INTERNAL_ERROR);
        assertEquals(DataAccessException.class, e.getClass());
    }

    @Test
    public void clientTooOldIsADataAccessExceptionCarryingTheDetail() {
        // migration plan D-16, decision C: the call that got the 426 fails with the detail, which names the download
        Exception e = back(ProblemType.CLIENT_TOO_OLD);
        assertEquals(DataAccessException.class, e.getClass());
        assertTrue(e.getMessage().startsWith(ProblemType.CLIENT_TOO_OLD.title() + ": d"), e.getMessage());
    }

    @Test
    public void runControlAndCursorProblemsAreDataAccessExceptionsCarryingTheDetail() {
        // design §4.1: the desktop reports a refused start or stop as RPC's exception text reached users
        for (ProblemType type : new ProblemType[]{ProblemType.SIMULATION_RUNNING, ProblemType.TOO_MANY_JOBS,
                ProblemType.WRONG_SITE, ProblemType.CURSOR_EXPIRED}) {
            Exception e = back(type);
            assertEquals(DataAccessException.class, e.getClass(), type.slug());
            assertTrue(e.getMessage().contains(": d"), e.getMessage());
        }
        assertEquals(409, ProblemType.SIMULATION_RUNNING.status());
        assertEquals(409, ProblemType.TOO_MANY_JOBS.status());
        assertEquals(409, ProblemType.WRONG_SITE.status());
        assertEquals(410, ProblemType.CURSOR_EXPIRED.status());
    }

    @Test
    public void conflictAndGoneHaveNoSingleFrameworkType() {
        assertEquals(ProblemType.ABOUT_BLANK, ProblemMapper.forStatus(409, "Conflict", null, null).type());
        assertEquals(ProblemType.ABOUT_BLANK, ProblemMapper.forStatus(410, "Gone", null, null).type());
    }

    @Test
    public void cursorExpiredCarriesTheHeadCursorAndOtherProblemsNone() {
        Problem gone = ProblemMapper.problem(ProblemType.CURSOR_EXPIRED, "re-read", "/api/v2/users/me/events", "r1", null, "abc");
        assertEquals(410, gone.status());
        assertEquals("abc", gone.cursor());
        assertNull(ProblemMapper.problem(ProblemType.NOT_FOUND, null, null, null, null).cursor());
    }

    @Test
    public void anUnknownProblemTypeIsADataAccessException() {
        Problem future = new Problem("/api/problems/added-later", "Something new", 409, null, null, null, null);
        assertEquals(DataAccessException.class, ProblemMapper.toDomainException(future).getClass());
    }

    @Test
    public void theDesktopMessageNamesTheFieldsAndRequestId() {
        Problem p = ProblemMapper.problem(ProblemType.VALIDATION_FAILED, null, null, "req-abcdefgh",
                List.of(new FieldError("preferences[0].key", FieldError.DUPLICATE, "dup")));
        String message = ProblemMapper.toDomainException(p).getMessage();
        assertTrue(message.contains("preferences[0].key duplicate"), message);
        assertTrue(message.contains("req-abcdefgh"), message);
    }

    private static Exception back(ProblemType type) {
        return ProblemMapper.toDomainException(ProblemMapper.problem(type, "d", null, null, null));
    }

    @Test
    public void noResultsIsTheDataAccessExceptionViewersShowForMissingData() {
        // dataset metadata design §5.1: final, not an ObjectNotFoundException, carrying the detail
        Problem p = ProblemMapper.problem(ProblemType.NO_RESULTS, "Simulation 301234567 job 0 has no results yet.",
                "/api/v2/data/simulations/301234567/jobs/0/info", "req-12345678", null);
        assertEquals("/api/problems/no-results", p.type());
        assertEquals(404, p.status());
        Exception e = ProblemMapper.toDomainException(p);
        assertEquals(DataAccessException.class, e.getClass());
        assertTrue(e.getMessage().contains("has no results yet"), e.getMessage());
        // a framework 404 (no route) is still not-found, never no-results
        assertEquals(ProblemType.NOT_FOUND.type(), ProblemMapper.forStatus(404, "Not Found", null, null).type());
    }

    @Test
    public void documentProblemsAreDataAccessExceptionsCarryingTheDetail() {
        // database families design §4.1: the sharing and curation dialogs show the detail, as RPC's text today
        Problem p = ProblemMapper.problem(ProblemType.CURATION_TRANSITION,
                "A curator publishes this version through the publication workflow.",
                "/api/v2/biomodels/201234567/curation-status", "req-12345678", null);
        assertEquals("/api/problems/curation-transition", p.type());
        assertEquals(409, p.status());
        Exception e = ProblemMapper.toDomainException(p);
        assertEquals(DataAccessException.class, e.getClass());
        assertTrue(e.getMessage().contains("publication workflow"), e.getMessage());
        for (ProblemType type : new ProblemType[]{ProblemType.DOCUMENT_PUBLISHED, ProblemType.PRECONDITION_FAILED}) {
            Exception back = back(type);
            assertEquals(DataAccessException.class, back.getClass(), type.slug());
            assertTrue(back.getMessage().contains(": d"), back.getMessage());
        }
    }

    @Test
    public void aFramework412IsPreconditionFailed() {
        // the only catalogued 412: a conditional request the framework evaluated
        assertEquals(ProblemType.PRECONDITION_FAILED.type(),
                ProblemMapper.forStatus(412, "Precondition Failed", null, null).type());
    }

    @Test
    public void tooLargeIsADataAccessExceptionCarryingTheDetail() {
        // field values design §2.6: the request was valid; the detail names what to ask for instead
        Problem p = ProblemMapper.problem(ProblemType.TOO_LARGE,
                "The result has 150000 values, over the JSON limit of 100000. Ask for application/vnd.apache.arrow.stream.",
                "/api/v2/data/simulations/301234567/jobs/0/field-values", "req-12345678", null);
        assertEquals("/api/problems/too-large", p.type());
        assertEquals(413, p.status());
        Exception e = ProblemMapper.toDomainException(p);
        assertEquals(DataAccessException.class, e.getClass());
        assertTrue(e.getMessage().contains("application/vnd.apache.arrow.stream"), e.getMessage());
        // a framework 413 (a request body over quarkus.http.limits.max-body-size) is still request-too-large
        assertEquals(ProblemType.REQUEST_TOO_LARGE.type(), ProblemMapper.forStatus(413, "Request Entity Too Large", null, null).type());
        assertInstanceOf(IllegalArgumentException.class, back(ProblemType.REQUEST_TOO_LARGE));
    }
}
