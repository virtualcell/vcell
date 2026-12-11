package cbit.vcell.modeldb;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Map;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/** {@link AsciiStoredText}: lossless ASCII forms for prod's WE8MSWIN1252 columns. */
@Tag("Fast")
public class AsciiStoredTextTest {

    /** Greek, CJK, a superscript, an emoji (a surrogate pair), a backslash, a quote and a literal escape-like text. */
    static final String MIXED = "αβγ 细胞 µm² 🧪 a\\b \"q\" \\u0041 end";

    private static final ObjectMapper JSON = new ObjectMapper();

    @Test
    public void jsonIsAsciiAndParsesBackExactly() throws Exception {
        String json = JSON.writeValueAsString(Map.of("name", MIXED));
        assertFalse(AsciiStoredText.isAscii(json), "control: the plain JSON is not ASCII");
        String stored = AsciiStoredText.json(json);
        assertTrue(AsciiStoredText.isAscii(stored), stored);
        assertEquals(MIXED, JSON.readTree(stored).get("name").asText());
        assertTrue(stored.contains("\\ud83e\\uddea"), "the emoji is two escapes: " + stored);
        assertEquals(stored, AsciiStoredText.json(stored), "escaping is idempotent");
        assertEquals("{\"a\":1}", AsciiStoredText.json("{\"a\":1}"), "ASCII JSON is unchanged");
    }

    @Test
    public void textRoundTrips() {
        String stored = AsciiStoredText.encodeText(MIXED);
        assertTrue(AsciiStoredText.isAscii(stored), stored);
        assertEquals(MIXED, AsciiStoredText.decodeText(stored));
        assertEquals("plain", AsciiStoredText.decodeText(AsciiStoredText.encodeText("plain")));
        String controls = "nul \u0000 bell \u0007 tab \t line \n";
        String encoded = AsciiStoredText.encodeText(controls);
        assertTrue(encoded.indexOf('\u0000') < 0 && encoded.indexOf('\u0007') < 0, "NUL and BEL are escaped (PostgreSQL refuses NUL)");
        assertTrue(encoded.indexOf('\t') >= 0 && encoded.indexOf('\n') >= 0, "tab and line feed are kept");
        assertEquals(controls, AsciiStoredText.decodeText(encoded));
        assertEquals("trailing \\", AsciiStoredText.decodeText("trailing \\"), "a stray backslash is kept");
        assertEquals("\\u12", AsciiStoredText.decodeText("\\u12"), "a short escape is kept");
    }

    @Test
    public void truncationKeepsWholeCharacters() {
        String emoji = "🧪";                                   // 12 encoded characters
        String stored = AsciiStoredText.encodeText("ab" + emoji + "é");   // ab + 12 + 6 = 20
        assertEquals(20, stored.length());
        for (int max = 0; max <= 21; max++) {
            String cut = AsciiStoredText.truncateEncoded(stored, max);
            assertTrue(cut.length() <= max, "max " + max);
            String expected = max < 1 ? "" : max < 2 ? "a" : max < 14 ? "ab" : max < 20 ? "ab" + emoji : "ab" + emoji + "é";
            assertEquals(expected, AsciiStoredText.decodeText(cut), "max " + max);
        }
        // controls: a plain cut inside an escape decodes to other text; a plain cut between the pair's escapes leaves a
        // lone high surrogate
        assertFalse(("ab" + emoji).startsWith(AsciiStoredText.decodeText(stored.substring(0, 5))));
        String half = AsciiStoredText.decodeText(stored.substring(0, 8));
        assertTrue(Character.isHighSurrogate(half.charAt(half.length() - 1)));
        String backslashes = AsciiStoredText.encodeText("\\\\\\");         // three backslashes, 6 characters
        assertEquals("\\", AsciiStoredText.decodeText(AsciiStoredText.truncateEncoded(backslashes, 3)));
    }
}
