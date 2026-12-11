package cbit.vcell.modeldb;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/**
 * Text stored in the shared Oracle schema as pure ASCII, so it survives the database character set losslessly.
 * <p>
 * Prod's {@code NLS_CHARACTERSET} is WE8MSWIN1252 (checked by the lead architect, 2026-12-11; see
 * docs/database-design-patterns.md, "Character set"): a {@code VARCHAR2} or {@code CLOB} keeps only characters of
 * Windows-1252 and turns the rest into {@code ?}. A column whose text may hold any Unicode therefore stores an ASCII
 * encoding of it (lead architect's ruling 2026-12-11, for {@code vc_exportjob.request} and {@code .problem}):
 * <ul>
 *   <li><b>JSON</b> ({@link #json}): every character above U+007F escaped as {@code \}{@code uXXXX} (one escape per
 *   UTF-16 unit, so a surrogate pair is two). A valid JSON text has such characters only inside strings, where the
 *   escape means the same character, so any JSON parser reads back the original strings exactly.</li>
 *   <li><b>Plain text</b> ({@link #encodeText} / {@link #decodeText}): the same escape, also for control characters
 *   other than tab and line breaks (PostgreSQL refuses U+0000), and a backslash doubled, so decoding is exact
 *   whatever the text holds.</li>
 * </ul>
 * Being ASCII, the stored form's length in characters is its length in bytes in any of the database's encodings.
 */
public final class AsciiStoredText {

    private AsciiStoredText() {
    }

    /**
     * The JSON text with every character above U+007F escaped. {@code json} must be a valid JSON text (as a JSON
     * library writes it); escaping outside a string would not be JSON, but a valid text has no such character there.
     */
    public static String json(String json) {
        StringBuilder sb = null;
        for (int i = 0; i < json.length(); i++) {
            char c = json.charAt(i);
            if (c > 0x7F) {
                if (sb == null) {
                    sb = new StringBuilder(json.length() + 16).append(json, 0, i);
                }
                appendEscape(sb, c);
            } else if (sb != null) {
                sb.append(c);
            }
        }
        return sb == null ? json : sb.toString();
    }

    /** Plain text as ASCII: a backslash doubled; every character above U+007F, and every control character but tab,
     *  line feed and carriage return, escaped. */
    public static String encodeText(String text) {
        StringBuilder sb = new StringBuilder(text.length() + 16);
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '\\') {
                sb.append("\\\\");
            } else if (c > 0x7F || (c < 0x20 && c != '\t' && c != '\n' && c != '\r')) {
                appendEscape(sb, c);
            } else {
                sb.append(c);
            }
        }
        return sb.toString();
    }

    /**
     * The text {@link #encodeText} encoded. A stray backslash (text stored before this encoding, or edited by hand)
     * is kept as it is, so decoding never fails.
     */
    public static String decodeText(String stored) {
        if (stored == null || stored.indexOf('\\') < 0) {
            return stored;
        }
        StringBuilder sb = new StringBuilder(stored.length());
        int i = 0;
        while (i < stored.length()) {
            char c = stored.charAt(i);
            if (c == '\\' && i + 1 < stored.length() && stored.charAt(i + 1) == '\\') {
                sb.append('\\');
                i += 2;
            } else if (c == '\\' && i + 1 < stored.length() && stored.charAt(i + 1) == 'u' && isHex4(stored, i + 2)) {
                sb.append((char) Integer.parseInt(stored.substring(i + 2, i + 6), 16));
                i += 6;
            } else {
                sb.append(c);
                i += 1;
            }
        }
        return sb.toString();
    }

    /**
     * The longest prefix of an {@link #encodeText encoded} text that is at most {@code maxChars} long and ends on a
     * whole character: never inside an escape, never between the two halves of a surrogate pair.
     */
    public static String truncateEncoded(String encoded, int maxChars) {
        if (encoded.length() <= maxChars) {
            return encoded;
        }
        int end = 0;            // the cut, after the last whole character that fits
        int i = 0;
        while (i < encoded.length()) {
            int len = tokenLength(encoded, i);
            boolean high = len == 6 && Character.isHighSurrogate(unit(encoded, i));
            int whole = len;
            if (high && i + 6 < encoded.length() && tokenLength(encoded, i + 6) == 6 && Character.isLowSurrogate(unit(encoded, i + 6))) {
                whole = 12;    // a surrogate pair: both escapes or neither
            }
            if (i + whole > maxChars) {
                break;
            }
            i += whole;
            end = i;
        }
        return encoded.substring(0, end);
    }

    /** Whether every character is ASCII (U+0000 to U+007F). */
    public static boolean isAscii(String s) {
        for (int i = 0; i < s.length(); i++) {
            if (s.charAt(i) > 0x7F) {
                return false;
            }
        }
        return true;
    }

    /** The SHA-256 of a stored (ASCII) form, as 64 lower-case hex digits. */
    public static String sha256Hex(String stored) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(stored.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void appendEscape(StringBuilder sb, char c) {
        sb.append("\\u");
        String hex = Integer.toHexString(c);
        for (int k = hex.length(); k < 4; k++) {
            sb.append('0');
        }
        sb.append(hex);
    }

    /** The length of the encoded token at {@code i}: 2 for {@code \\}, 6 for an escape, else 1. */
    private static int tokenLength(String s, int i) {
        if (s.charAt(i) == '\\' && i + 1 < s.length()) {
            if (s.charAt(i + 1) == '\\') return 2;
            if (s.charAt(i + 1) == 'u' && isHex4(s, i + 2)) return 6;
        }
        return 1;
    }

    private static char unit(String s, int i) {
        return (char) Integer.parseInt(s.substring(i + 2, i + 6), 16);
    }

    private static boolean isHex4(String s, int from) {
        if (from + 4 > s.length()) return false;
        for (int k = from; k < from + 4; k++) {
            if (Character.digit(s.charAt(k), 16) < 0) return false;
        }
        return true;
    }
}
