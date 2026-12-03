package org.vcell.restq.v2;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Base64;
import java.util.List;
import java.util.Optional;

import io.quarkus.arc.properties.IfBuildProperty;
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
        // unset (the codec itself never refuses: the exporter build uses it too): a random key for this process only,
        // logged as an ERROR; its cursors still round-trip here
        CursorCodec fallback = new CursorCodec(Optional.empty());
        assertEquals("p", fallback.open(fallback.seal("p", "c"), "c"));
        assertThrows(IllegalArgumentException.class,
                () -> new CursorCodec(Optional.empty()).open(fallback.seal("p", "c"), "c"));
    }

    /**
     * Round 8, fix 2: outside the dev and test profiles the vcell-rest build refuses to start without the key, with a
     * message naming the environment variable to set; a blank value counts as unset.
     */
    @Test
    public void withoutAKeyOutsideDevAndTestTheRestBuildRefusesToStart() {
        for (List<String> profiles : List.of(List.of("prod"), List.<String>of(), List.of("prod", "remote"))) {
            for (Optional<String> unset : List.of(Optional.<String>empty(), Optional.of("  "))) {
                IllegalStateException e = assertThrows(IllegalStateException.class, () -> new CursorKeyCheckProbe(unset, profiles),
                        profiles + " " + unset);
                assertTrue(e.getMessage().startsWith("VCELL_API_CURSOR_KEY is not set"), e.getMessage());
            }
        }
        CursorCodec.requireKey(Optional.empty(), List.of("test"));
        CursorCodec.requireKey(Optional.empty(), List.of("dev"));
        CursorCodec.requireKey(Optional.empty(), List.of("prod", "test"));   // a test profile whose parent is test
        CursorCodec.requireKey(Optional.of(KEY), List.of("prod"));
    }

    private record CursorKeyCheckProbe(Optional<String> configured, List<String> profiles) {
        CursorKeyCheckProbe {
            CursorCodec.requireKey(configured, profiles);
        }
    }

    /**
     * The review of round 8: the check runs at startup, and only in the vcell-rest build ({@code vcell.exporter=false});
     * the exporter build (same module, same rest-secrets, no cursor served) must not refuse to start. The codec itself
     * is not eager and never refuses a missing key.
     */
    @Test
    public void onlyTheRestBuildChecksTheKeyAtStartup() {
        assertTrue(CursorKeyCheck.class.isAnnotationPresent(Startup.class));
        IfBuildProperty build = CursorKeyCheck.class.getAnnotation(IfBuildProperty.class);
        assertEquals("vcell.exporter", build.name());
        assertEquals("false", build.stringValue());
        assertFalse(build.enableIfMissing(), "a build that does not say which one it is gets no check");
        assertFalse(CursorCodec.class.isAnnotationPresent(Startup.class));
        new CursorCodec(Optional.empty());   // the exporter's codec: no refusal
    }
}
