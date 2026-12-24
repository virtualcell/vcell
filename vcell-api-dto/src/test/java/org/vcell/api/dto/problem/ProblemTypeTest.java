package org.vcell.api.dto.problem;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.HashSet;
import java.util.Set;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

@Tag("Fast")
public class ProblemTypeTest {

    @Test
    public void catalogueDescriptionInTheSpecListsEveryType() {
        assertEquals(ProblemType.describeCatalogue(), ProblemType.CATALOGUE_DESCRIPTION,
                "update ProblemType.CATALOGUE_DESCRIPTION when the catalogue changes");
    }

    @Test
    public void everyTypeRoundTripsThroughItsUri() {
        for (ProblemType t : ProblemType.values()) {
            if (t != ProblemType.UNKNOWN) {
                assertEquals(t, ProblemType.fromType(t.type()));
            }
        }
    }

    @Test
    public void anUnrecognisedTypeIsUnknown() {
        assertEquals(ProblemType.UNKNOWN, ProblemType.fromType("/api/problems/added-in-a-later-release"));
        assertEquals(ProblemType.UNKNOWN, ProblemType.fromType(ProblemType.ABOUT_BLANK));
        assertEquals(ProblemType.UNKNOWN, ProblemType.fromType(null));
    }

    @Test
    public void slugsAreUniqueAndKebabCase() {
        Set<String> seen = new HashSet<>();
        for (ProblemType t : ProblemType.values()) {
            assertEquals(true, seen.add(t.slug()), "duplicate slug " + t.slug());
            assertEquals(true, t.slug().matches("[a-z]+(-[a-z]+)*"), "slug " + t.slug());
        }
    }

    @Test
    public void clientTooOldIsA426() {
        // migration plan D-16, decision C
        assertEquals(426, ProblemType.CLIENT_TOO_OLD.status());
        assertEquals("/api/problems/client-too-old", ProblemType.CLIENT_TOO_OLD.type());
        assertEquals(ProblemType.CLIENT_TOO_OLD, ProblemType.fromType("/api/problems/client-too-old"));
    }

    @Test
    public void tooManyRequestsIsA429() {
        // docs/api-v2-anonymous-limits-design.md §3.5, D20-7 (the hosted viewer's HV-17)
        assertEquals(429, ProblemType.TOO_MANY_REQUESTS.status());
        assertEquals("/api/problems/too-many-requests", ProblemType.TOO_MANY_REQUESTS.type());
        assertEquals(ProblemType.TOO_MANY_REQUESTS, ProblemType.fromType("/api/problems/too-many-requests"));
    }

    @Test
    public void noResultsIsA404DistinctFromNotFound() {
        assertEquals(404, ProblemType.NO_RESULTS.status());
        assertEquals("/api/problems/no-results", ProblemType.NO_RESULTS.type());
        assertEquals(ProblemType.NO_RESULTS, ProblemType.fromType("/api/problems/no-results"));
        assertEquals(true, ProblemType.NO_RESULTS != ProblemType.NOT_FOUND
                && !ProblemType.NO_RESULTS.title().equals(ProblemType.NOT_FOUND.title()));
    }

    @Test
    public void documentProblemsHaveTheirDesignedStatuses() {
        // docs/api-v2-database-families-design.md §2.4
        assertEquals(409, ProblemType.DOCUMENT_PUBLISHED.status());
        assertEquals("/api/problems/document-published", ProblemType.DOCUMENT_PUBLISHED.type());
        assertEquals(409, ProblemType.CURATION_TRANSITION.status());
        assertEquals("/api/problems/curation-transition", ProblemType.CURATION_TRANSITION.type());
        assertEquals(412, ProblemType.PRECONDITION_FAILED.status());
        assertEquals("/api/problems/precondition-failed", ProblemType.PRECONDITION_FAILED.type());
        assertEquals(ProblemType.CURATION_TRANSITION, ProblemType.fromType("/api/problems/curation-transition"));
        // §2.10
        assertEquals(409, ProblemType.VERSION_NAME_LOCKED.status());
        assertEquals("/api/problems/version-name-locked", ProblemType.VERSION_NAME_LOCKED.type());
        assertEquals(ProblemType.VERSION_NAME_LOCKED, ProblemType.fromType("/api/problems/version-name-locked"));
    }

    @Test
    public void tooLargeIsA413DistinctFromRequestTooLarge() {
        // a result over a size limit (field values design §2.6), not a request body over one
        assertEquals(413, ProblemType.TOO_LARGE.status());
        assertEquals("/api/problems/too-large", ProblemType.TOO_LARGE.type());
        assertEquals(ProblemType.TOO_LARGE, ProblemType.fromType("/api/problems/too-large"));
        assertEquals(ProblemType.REQUEST_TOO_LARGE, ProblemType.fromType("/api/problems/request-too-large"));
        assertEquals(false, ProblemType.TOO_LARGE.title().equals(ProblemType.REQUEST_TOO_LARGE.title()));
    }
}
