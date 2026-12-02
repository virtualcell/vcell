package org.vcell.restq.v2;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Base64;
import java.util.List;
import java.util.Optional;

import io.quarkus.runtime.Startup;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/** {@link CursorCodec}: opaque, integrity-protected cursors bound to their listing, under a configured key. */
@Tag("Fast")
public class CursorCodecTest {

    static final String KEY = Base64.getEncoder().encodeToString("0123456789abcdef0123456789abcdef".getBytes());
    static final String OTHER_KEY = Base64.getEncoder().encodeToString("fedcba9876543210fedcba9876543210".getBytes());

    @Test
    public void aCursorOpensOnlyForItsListingUnderTheSameKey() {
        CursorCodec codec = new CursorCodec(Optional.of(KEY));
        String plain = "r1|2026-03-08T02:30|201234567|201234569";
        String cursor = codec.seal(plain, "list|GEOMETRY|5");
        assertFalse(cursor.contains("201234567"), "opaque");
        assertEquals(plain, codec.open(cursor, "list|GEOMETRY|5"));
        assertEquals(plain, new CursorCodec(Optional.of(KEY)).open(cursor, "list|GEOMETRY|5"), "another replica with the same key");
        assertNotEquals(cursor, codec.seal(plain, "list|GEOMETRY|5"), "a fresh nonce every time");
        assertThrows(IllegalArgumentException.class, () -> codec.open(cursor, "list|GEOMETRY|6"), "another listing");
        assertThrows(IllegalArgumentException.class, () -> new CursorCodec(Optional.of(OTHER_KEY)).open(cursor, "list|GEOMETRY|5"));
        for (int i = 0; i < cursor.length(); i++) {
            char c = cursor.charAt(i);
            String altered = cursor.substring(0, i) + (c == 'A' ? 'B' : 'A') + cursor.substring(i + 1);
            assertThrows(IllegalArgumentException.class, () -> codec.open(altered, "list|GEOMETRY|5"), "altered at " + i);
        }
        for (String bad : new String[]{"", "x", "!!!", cursor.substring(0, 20), "A".repeat(CursorCodec.MAX_CURSOR_LENGTH + 1),
                Base64.getUrlEncoder().withoutPadding().encodeToString(plain.getBytes())}) {
            assertThrows(IllegalArgumentException.class, () -> codec.open(bad, "list|GEOMETRY|5"), bad);
        }
    }

    /** The form check the event poll uses to tell malformed input (400) from a cursor that does not open (410). */
    @Test
    public void wellFormedIsTheFormNotWhetherItOpens() {
        CursorCodec codec = new CursorCodec(Optional.of(KEY));
        String cursor = codec.seal("p", "c");
        assertTrue(CursorCodec.wellFormed(cursor));
        assertTrue(CursorCodec.wellFormed(new CursorCodec(Optional.of(OTHER_KEY)).seal("p", "c")), "another key's");
        assertTrue(CursorCodec.wellFormed(Base64.getUrlEncoder().withoutPadding().encodeToString("v1.0.1".getBytes())),
                "a pre-upgrade cursor, too short to open");
        assertTrue(CursorCodec.wellFormed("A".repeat(CursorCodec.MAX_CURSOR_LENGTH)));
        for (String bad : new String[]{null, "", "not a cursor", "!!!", "AAAA=", "AAB", "a+b/", "A".repeat(CursorCodec.MAX_CURSOR_LENGTH + 1)}) {
            assertFalse(CursorCodec.wellFormed(bad), String.valueOf(bad));
        }
    }

    @Test
    public void aConfiguredKeyMustBeBase64OfThirtyTwoBytes() {
        assertThrows(IllegalStateException.class, () -> new CursorCodec(Optional.of("not base64 !")));
        assertThrows(IllegalStateException.class, () -> new CursorCodec(Optional.of(Base64.getEncoder().encodeToString(new byte[31]))));
        // unset, in dev or test: a random key for this process only (logged as an ERROR); its cursors still round-trip here
        CursorCodec fallback = new CursorCodec(Optional.empty(), List.of("test"));
        assertEquals("p", fallback.open(fallback.seal("p", "c"), "c"));
        assertThrows(IllegalArgumentException.class,
                () -> new CursorCodec(Optional.empty(), List.of("dev")).open(fallback.seal("p", "c"), "c"));
    }

    /**
     * Round 8, fix 2: outside the dev and test profiles vcell-rest refuses to start without the key, with a message
     * naming the environment variable to set; a blank value counts as unset.
     */
    @Test
    public void withoutAKeyOutsideDevAndTestTheServerRefusesToStart() {
        for (List<String> profiles : List.of(List.of("prod"), List.<String>of(), List.of("prod", "remote"))) {
            for (Optional<String> unset : List.of(Optional.<String>empty(), Optional.of("  "))) {
                IllegalStateException e = assertThrows(IllegalStateException.class, () -> new CursorCodec(unset, profiles),
                        profiles + " " + unset);
                assertTrue(e.getMessage().startsWith("VCELL_API_CURSOR_KEY is not set"), e.getMessage());
            }
        }
        new CursorCodec(Optional.empty(), List.of("test"));
        new CursorCodec(Optional.empty(), List.of("dev"));
        new CursorCodec(Optional.empty(), List.of("prod", "test"));   // a test profile whose parent is test
        new CursorCodec(Optional.of(KEY), List.of("prod"));
    }

    /** The check runs at startup, not at the first cursor: the bean is created eagerly. */
    @Test
    public void theCodecIsCreatedAtStartup() {
        assertTrue(CursorCodec.class.isAnnotationPresent(Startup.class));
    }
}
