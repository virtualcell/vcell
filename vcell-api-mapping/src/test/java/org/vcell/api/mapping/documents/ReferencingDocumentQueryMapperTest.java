package org.vcell.api.mapping.documents;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.Base64;
import java.util.List;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.vcell.api.dto.problem.FieldError;
import org.vcell.api.mapping.documents.ReferencingDocumentQueryMapper.Position;

/** The reference lists' {@code limit} and cursor (docs/api-v2-database-families-design.md §2.2). */
@Tag("Fast")
public class ReferencingDocumentQueryMapperTest {

    @Test
    public void aCursorRoundTripsEveryPartOfTheKey() {
        for (Position p : List.of(
                new Position(LocalDateTime.of(2026, 11, 30, 14, 5, 0), 201234567L, 201234569L),
                new Position(LocalDateTime.of(2026, 11, 30, 14, 5, 7, 123456000), 300000000001L, 0L),   // a MathModel row
                new Position(LocalDateTime.of(1999, 1, 1, 0, 0), 1L, 999999999999999999L))) {
            assertEquals(p, ReferencingDocumentQueryMapper.decodeCursor(ReferencingDocumentQueryMapper.encodeCursor(p)));
        }
    }

    @Test
    public void aForgedOrDamagedCursorIsRefused() {
        String good = ReferencingDocumentQueryMapper.encodeCursor(new Position(LocalDateTime.of(2026, 1, 1, 0, 0), 5, 6));
        for (String bad : new String[]{"", "x", "!!!", good + "A", good.substring(1),
                b64("r1|2026-01-01T00:00|5"),                 // no application key
                b64("r1|2026-01-01T00:00|5|6|7"),             // one part too many
                b64("r2|2026-01-01T00:00|5|6"),               // another version
                b64("j1|2026-01-01T00:00|5"),                 // the job list's cursor
                b64("r1|yesterday|5|6"),
                b64("r1|2026-01-01T00:00|0|6"),               // document key 0
                b64("r1|2026-01-01T00:00|-5|6"),
                b64("r1|2026-01-01T00:00|5|-6"),
                b64("r1|2026-01-01T00:00|05|6"),
                b64("r1|2026-01-01T00:00|5|1234567890123456789"),   // beyond 18 digits
                b64("r1|0100-01-01T00:00|5|6"),               // a year no cursor holds
                "A".repeat(201)}) {
            assertThrows(IllegalArgumentException.class, () -> ReferencingDocumentQueryMapper.decodeCursor(bad), bad);
            List<FieldError> errors = ReferencingDocumentQueryMapper.validate(null, bad);
            assertEquals(1, errors.size(), bad);
            assertEquals("cursor", errors.get(0).field());
            assertEquals(FieldError.INVALID_CURSOR, errors.get(0).code());
        }
    }

    @Test
    public void limitIsOneToFiveHundredWithDefaultOneHundred() {
        assertTrue(ReferencingDocumentQueryMapper.validate(null, null).isEmpty());
        assertTrue(ReferencingDocumentQueryMapper.validate("1", null).isEmpty());
        assertTrue(ReferencingDocumentQueryMapper.validate("500", null).isEmpty());
        assertEquals(100, ReferencingDocumentQueryMapper.limitOf(null));
        assertEquals(500, ReferencingDocumentQueryMapper.limitOf("500"));
        for (String outOfRange : new String[]{"0", "501", "-1"}) {
            assertEquals(List.of(FieldError.OUT_OF_RANGE), codes(ReferencingDocumentQueryMapper.validate(outOfRange, null)), outOfRange);
        }
        for (String notANumber : new String[]{"ten", "1.5", "", "99999999999"}) {
            assertEquals(List.of(FieldError.INVALID_VALUE), codes(ReferencingDocumentQueryMapper.validate(notANumber, null)), notANumber);
        }
        assertEquals(2, ReferencingDocumentQueryMapper.validate("0", "x").size(), "both parameters reported");
    }

    private static List<String> codes(List<FieldError> errors) {
        return errors.stream().map(FieldError::code).toList();
    }

    private static String b64(String text) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(text.getBytes(StandardCharsets.UTF_8));
    }
}
