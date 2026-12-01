package org.vcell.api.mapping.documents;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.LocalDateTime;
import java.util.List;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.vcell.api.dto.problem.FieldError;
import org.vcell.api.mapping.documents.ReferencingDocumentQueryMapper.Position;

/**
 * The reference lists' {@code limit} and the position text inside their cursor (docs/api-v2-database-families-design.md
 * §2.2). Sealing the text (opaque, integrity-protected) is vcell-rest's {@code CursorCodec}, tested there.
 */
@Tag("Fast")
public class ReferencingDocumentQueryMapperTest {

    @Test
    public void aPositionRoundTripsEveryPartOfTheKey() {
        for (Position p : List.of(
                new Position(LocalDateTime.of(2026, 11, 30, 14, 5, 0), 201234567L, 201234569L),
                new Position(LocalDateTime.of(2026, 11, 30, 14, 5, 7, 123456000), 300000000001L, 0L),   // a MathModel row
                new Position(LocalDateTime.of(2026, 3, 8, 2, 30, 0), 1L, 999999999999999999L))) {        // a New York DST gap
            assertEquals(p, ReferencingDocumentQueryMapper.decodeCursor(ReferencingDocumentQueryMapper.encodeCursor(p)));
        }
    }

    @Test
    public void textThatIsNotAPositionIsRefused() {
        for (String bad : new String[]{"", "x",
                "r1|2026-01-01T00:00|5",                 // no application key
                "r1|2026-01-01T00:00|5|6|7",             // one part too many
                "r2|2026-01-01T00:00|5|6",               // another version
                "j1|2026-01-01T00:00|5",                 // the job list's cursor
                "r1|yesterday|5|6",
                "r1|2026-01-01T00:00|0|6",               // document key 0
                "r1|2026-01-01T00:00|-5|6",
                "r1|2026-01-01T00:00|5|-6",
                "r1|2026-01-01T00:00|05|6",
                "r1|2026-01-01T00:00|5|1234567890123456789",   // beyond 18 digits
                "r1|0100-01-01T00:00|5|6",               // a year no cursor holds
                "A".repeat(201)}) {
            assertThrows(IllegalArgumentException.class, () -> ReferencingDocumentQueryMapper.decodeCursor(bad), bad);
        }
        FieldError e = ReferencingDocumentQueryMapper.invalidCursor();
        assertEquals("cursor", e.field());
        assertEquals(FieldError.INVALID_CURSOR, e.code());
    }

    @Test
    public void limitIsOneToFiveHundredWithDefaultOneHundred() {
        assertTrue(ReferencingDocumentQueryMapper.validateLimit(null).isEmpty());
        assertTrue(ReferencingDocumentQueryMapper.validateLimit("1").isEmpty());
        assertTrue(ReferencingDocumentQueryMapper.validateLimit("500").isEmpty());
        assertEquals(100, ReferencingDocumentQueryMapper.limitOf(null));
        assertEquals(500, ReferencingDocumentQueryMapper.limitOf("500"));
        for (String outOfRange : new String[]{"0", "501", "-1"}) {
            assertEquals(List.of(FieldError.OUT_OF_RANGE), codes(ReferencingDocumentQueryMapper.validateLimit(outOfRange)), outOfRange);
        }
        for (String notANumber : new String[]{"ten", "1.5", "", "99999999999"}) {
            assertEquals(List.of(FieldError.INVALID_VALUE), codes(ReferencingDocumentQueryMapper.validateLimit(notANumber)), notANumber);
        }
    }

    private static List<String> codes(List<FieldError> errors) {
        return errors.stream().map(FieldError::code).toList();
    }
}
