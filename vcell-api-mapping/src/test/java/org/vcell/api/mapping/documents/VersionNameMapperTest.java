package org.vcell.api.mapping.documents;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.vcell.api.dto.documents.VersionName;
import org.vcell.api.dto.problem.FieldError;

/** DB-free checks of {@link VersionNameMapper} (docs/api-v2-database-families-design.md §2.10). */
@Tag("Fast")
public class VersionNameMapperTest {

    @Test
    public void noNameRemovesTheName() {
        assertTrue(VersionNameMapper.validateRequest(new VersionName(null)).isEmpty());
    }

    /** An empty body or a JSON null must not remove a name by accident. */
    @Test
    public void noBodyIsRefused() {
        List<FieldError> errors = VersionNameMapper.validateRequest(null);
        assertEquals(1, errors.size());
        assertEquals(FieldError.REQUIRED, errors.get(0).code());
    }

    @Test
    public void namesUpToTheColumnSizeAreAccepted() {
        assertTrue(VersionNameMapper.validateRequest(new VersionName("Figure 3")).isEmpty());
        assertTrue(VersionNameMapper.validateRequest(new VersionName("x".repeat(VersionName.MAX_LENGTH))).isEmpty());
        // counted in UTF-16 units, as the column is: 128 accented letters are 128 units
        assertTrue(VersionNameMapper.validateRequest(new VersionName("\u00e9".repeat(128))).isEmpty());
        assertTrue(VersionNameMapper.validateRequest(new VersionName("\u03b1-actinin \u2192 \u4e2d\u6587 \u2713")).isEmpty());
        // kept as typed: surrounding spaces are not an error
        assertTrue(VersionNameMapper.validateRequest(new VersionName(" spaced ")).isEmpty());
    }

    @Test
    public void aNameOverTheColumnSizeIsTooLong() {
        VersionNameMapperTest.assertCode(FieldError.TOO_LONG, "x".repeat(VersionName.MAX_LENGTH + 1));
        // a character outside the Basic Multilingual Plane is two units
        VersionNameMapperTest.assertCode(FieldError.TOO_LONG, "\ud83d\ude00".repeat(128));
    }

    @Test
    public void blankAndControlCharactersAreRefused() {
        VersionNameMapperTest.assertCode(FieldError.INVALID_VALUE, "");
        VersionNameMapperTest.assertCode(FieldError.INVALID_VALUE, "   ");
        VersionNameMapperTest.assertCode(FieldError.INVALID_VALUE, "two\nlines");
        VersionNameMapperTest.assertCode(FieldError.INVALID_VALUE, "a\ttab");
        // nothing to see: a no-break space, a zero-width space
        VersionNameMapperTest.assertCode(FieldError.INVALID_VALUE, "\u00a0");
        VersionNameMapperTest.assertCode(FieldError.INVALID_VALUE, "\u200b \u200b");
        // Unicode's own line and paragraph separators, and half of a surrogate pair
        VersionNameMapperTest.assertCode(FieldError.INVALID_VALUE, "two" + (char) 0x2028 + "lines");
        VersionNameMapperTest.assertCode(FieldError.INVALID_VALUE, "two" + (char) 0x2029 + "paragraphs");
        VersionNameMapperTest.assertCode(FieldError.INVALID_VALUE, "half " + (char) 0xd83d);
        // a zero-width joiner within a name is part of it (some scripts and emoji need it)
        assertTrue(VersionNameMapper.validateRequest(new VersionName("a\u200db")).isEmpty());
    }

    @Test
    public void theResponseCarriesTheStoredName() {
        assertEquals(new VersionName("Figure 3"), VersionNameMapper.toDto("Figure 3"));
        assertEquals(new VersionName(null), VersionNameMapper.toDto(null));
    }

    private static void assertCode(String code, String name) {
        List<FieldError> errors = VersionNameMapper.validateRequest(new VersionName(name));
        assertEquals(1, errors.size(), name);
        assertEquals("name", errors.get(0).field());
        assertEquals(code, errors.get(0).code(), name);
    }
}
