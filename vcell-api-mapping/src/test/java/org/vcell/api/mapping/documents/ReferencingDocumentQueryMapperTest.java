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
    public void thePositionTextHasOneFixedWidth() {
        String a = ReferencingDocumentQueryMapper.encodeCursor(new Position(LocalDateTime.of(2026, 1, 1, 0, 0), 1, 0));
        String b = ReferencingDocumentQueryMapper.encodeCursor(new Position(LocalDateTime.of(2026, 11, 30, 14, 5, 7, 123456000),
                Long.MAX_VALUE, Long.MAX_VALUE));
        assertEquals("r1|2026-01-01T00:00:00.000000|0000000000000000001|0000000000000000000", a);
        assertEquals(a.length(), b.length(), "every cursor seals to the same length");
    }

    /**
     * Only positions the decoder opens again are encoded: a version saved before 1970 (or ±infinity on PostgreSQL) or
     * finer than a microsecond is refused, so the service ends the page instead of issuing a cursor that answers 400.
     * The edges of the range encode and round-trip.
     */
    @Test
    public void aDateNoCursorCanHoldIsRefusedWhenEncoding() {
        for (LocalDateTime t : List.of(LocalDateTime.of(1969, 12, 31, 23, 59, 59), LocalDateTime.of(1960, 1, 1, 0, 0),
                LocalDateTime.of(2026, 11, 30, 14, 5, 6, 123_456_789), LocalDateTime.MIN, LocalDateTime.MAX)) {
            assertThrows(IllegalArgumentException.class,
                    () -> ReferencingDocumentQueryMapper.encodeCursor(new Position(t, 5, 6)), t.toString());
        }
        for (LocalDateTime t : List.of(LocalDateTime.of(1970, 1, 1, 0, 0), LocalDateTime.of(9999, 12, 31, 23, 59, 59, 999_999_000))) {
            Position p = new Position(t, 5, 6);
            assertEquals(p, ReferencingDocumentQueryMapper.decodeCursor(ReferencingDocumentQueryMapper.encodeCursor(p)), t.toString());
        }
    }

    @Test
    public void textThatIsNotAPositionIsRefused() {
        String good = "r1|2026-01-01T00:00:00.000000|0000000000000000005|0000000000000000006";
        assertEquals(new Position(LocalDateTime.of(2026, 1, 1, 0, 0), 5, 6), ReferencingDocumentQueryMapper.decodeCursor(good));
        for (String bad : new String[]{"", "x",
                "r1|2026-01-01T00:00|5|6",                                                      // the variable-width form
                "r1|2026-01-01T00:00:00.000000|0000000000000000005",                            // no application key
                "r1|2026-01-01T00:00:00.000000|0000000000000000005|0000000000000000006|1",      // one part too many
                "r2|2026-01-01T00:00:00.000000|0000000000000000005|0000000000000000006",        // another version
                "r1|2026-01-01T00:00:00.000|0000000000000000005|0000000000000000006",           // short fraction
                "r1|2026-01-01 00:00:00.000000|0000000000000000005|0000000000000000006",        // no T
                "r1|2026-02-30T00:00:00.000000|0000000000000000005|0000000000000000006",        // no such day
                "r1|2026-01-01T00:00:00.000000|0000000000000000000|0000000000000000006",        // document key 0
                "r1|2026-01-01T00:00:00.000000|-000000000000000005|0000000000000000006",
                "r1|2026-01-01T00:00:00.000000|000000000000000005|0000000000000000006",         // 18 digits
                "r1|2026-01-01T00:00:00.000000|9999999999999999999|0000000000000000006",        // beyond a long
                "r1|0100-01-01T00:00:00.000000|0000000000000000005|0000000000000000006",        // a year no cursor holds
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
