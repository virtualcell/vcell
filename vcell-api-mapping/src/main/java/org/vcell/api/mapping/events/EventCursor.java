package org.vcell.api.mapping.events;

import java.time.Instant;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The position in the event log's cursor (docs/api-v2-run-control-design.md §3.3), as fixed-width text
 * {@code v2|<lastId, 19 digits>|<issuedAtMillis, 19 digits>}:
 * <ul>
 *   <li>{@code lastId}: the position, the highest event id the client has been given (or the head it started at);</li>
 *   <li>{@code issuedAt}: the database clock when the cursor became valid. A cursor older than the log's retention minus
 *   the settle window is expired ({@code 410 cursor-expired}): judged on its age, because ids have gaps and the table
 *   cannot tell a deleted row from one that never existed.</li>
 * </ul>
 * The server seals this text before it leaves (vcell-rest's {@code CursorCodec}: opaque and integrity-protected), bound
 * to the caller, so clients never see, build or parse it, and another user's cursor does not open. Fixed width, so
 * every sealed cursor has the same length. A cursor is a position, not a permission: the poll filters on the caller.
 */
public final class EventCursor {

    private static final String VERSION = "v2";
    /** The only form {@link #decode} accepts. */
    private static final Pattern FORM = Pattern.compile("v2\\|(\\d{19})\\|(\\d{19})");
    /** Longer input is never a position this server wrote. */
    private static final int MAX_LENGTH = 100;

    private EventCursor() {
    }

    /** A decoded cursor. */
    public record Position(long lastId, Instant issuedAt) {
    }

    /**
     * The text of a position, which the server seals into the cursor.
     *
     * @throws IllegalArgumentException for a negative event id or an issue time before 1970
     */
    public static String encode(long lastId, Instant issuedAt) {
        if (lastId < 0) {
            throw new IllegalArgumentException("negative event id " + lastId);
        }
        long millis = issuedAt.toEpochMilli();
        if (millis < 0) {
            throw new IllegalArgumentException("issue time before 1970: " + issuedAt);
        }
        return VERSION + "|" + String.format(Locale.ROOT, "%019d", lastId) + "|" + String.format(Locale.ROOT, "%019d", millis);
    }

    /**
     * The position in a cursor's opened text.
     *
     * @throws IllegalArgumentException if it is not a position this server wrote
     */
    public static Position decode(String text) {
        if (text == null || text.isEmpty() || text.length() > MAX_LENGTH) {
            throw new IllegalArgumentException("bad cursor length");
        }
        Matcher m = FORM.matcher(text);
        if (!m.matches()) {
            throw new IllegalArgumentException("not an event cursor");
        }
        try {
            return new Position(Long.parseLong(m.group(1)), Instant.ofEpochMilli(Long.parseLong(m.group(2))));
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("number out of range", e);
        }
    }

    /** The listing an event cursor is bound to: the caller's event log ({@code callerKey}, the caller's user key). */
    public static String context(String callerKey) {
        return "user-events|" + callerKey;
    }
}
