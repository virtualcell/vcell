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
    public void noResultsIsA404DistinctFromNotFound() {
        assertEquals(404, ProblemType.NO_RESULTS.status());
        assertEquals("/api/problems/no-results", ProblemType.NO_RESULTS.type());
        assertEquals(ProblemType.NO_RESULTS, ProblemType.fromType("/api/problems/no-results"));
        assertEquals(true, ProblemType.NO_RESULTS != ProblemType.NOT_FOUND
                && !ProblemType.NO_RESULTS.title().equals(ProblemType.NOT_FOUND.title()));
    }
}
