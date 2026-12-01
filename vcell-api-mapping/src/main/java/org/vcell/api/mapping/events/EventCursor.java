package org.vcell.api.mapping.events;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The event log's opaque cursor (docs/api-v2-run-control-design.md §3.3): base64url (no padding) of
 * {@code v1.<lastId>.<issuedAtMillis>}.
 * <ul>
 *   <li>{@code lastId}: the position, the highest event id the client has been given (or the head it started at);</li>
 *   <li>{@code issuedAt}: the database clock when the cursor became valid. A cursor older than the log's retention minus
 *   the settle window is expired ({@code 410 cursor-expired}): judged on its age, because ids have gaps and the table
 *   cannot tell a deleted row from one that never existed.</li>
 * </ul>
 * A cursor is a position, not a permission: the poll filters on the caller, whatever the cursor says. Clients never
 * build or parse one.
 */
public final class EventCursor {

    private static final String VERSION = "v1";
    private static final Pattern FORM = Pattern.compile("v1\\.(0|[1-9][0-9]{0,18})\\.(0|[1-9][0-9]{0,18})");
    /** Longer input is never a cursor this server made. */
    private static final int MAX_LENGTH = 100;

    private EventCursor() {
    }

    /** A decoded cursor. */
    public record Position(long lastId, Instant issuedAt) {
    }

    /** The cursor of a position. */
    public static String encode(long lastId, Instant issuedAt) {
        if (lastId < 0) {
            throw new IllegalArgumentException("negative event id " + lastId);
        }
        String text = VERSION + "." + lastId + "." + issuedAt.toEpochMilli();
        return Base64.getUrlEncoder().withoutPadding().encodeToString(text.getBytes(StandardCharsets.UTF_8));
    }

    /**
     * The position a cursor encodes.
     *
     * @throws IllegalArgumentException if it is not a cursor this server made
     */
    public static Position decode(String cursor) {
        if (cursor == null || cursor.isEmpty() || cursor.length() > MAX_LENGTH) {
            throw new IllegalArgumentException("bad cursor length");
        }
        String text;
        try {
            text = new String(Base64.getUrlDecoder().decode(cursor), StandardCharsets.UTF_8);
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("not base64url", e);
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
}
