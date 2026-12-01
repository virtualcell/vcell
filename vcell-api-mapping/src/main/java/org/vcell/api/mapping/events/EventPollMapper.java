package org.vcell.api.mapping.events;

import java.util.ArrayList;
import java.util.List;

import org.vcell.api.dto.events.Event;
import org.vcell.api.dto.events.EventPage;
import org.vcell.api.dto.problem.FieldError;

/**
 * The parameters and the page of {@code GET /api/v2/users/me/events} (docs/api-v2-run-control-design.md §2.1 #9,
 * §3.3; docs/api-style-guide.md §1.2: {@code after} + {@code limit}).
 */
public final class EventPollMapper {

    /** Events per poll when {@code limit} is not given. */
    public static final int DEFAULT_LIMIT = 500;
    /** The largest {@code limit}. */
    public static final int MAX_LIMIT = 1000;

    private EventPollMapper() {
    }

    /**
     * The validation errors of a poll's parameters, empty if they are valid: {@code limit} a whole number from 1 to
     * {@value #MAX_LIMIT} ({@code invalid-value}, {@code out-of-range}); {@code after} a cursor this server made
     * ({@code invalid-cursor}). An expired cursor is valid here: its age is judged against the database clock.
     */
    public static List<FieldError> validate(String after, String limit) {
        List<FieldError> errors = new ArrayList<>();
        if (limit != null) {
            Integer n = parseInt(limit);
            if (n == null) {
                errors.add(new FieldError("limit", FieldError.INVALID_VALUE, "The limit is a whole number."));
            } else if (n < 1 || n > MAX_LIMIT) {
                errors.add(new FieldError("limit", FieldError.OUT_OF_RANGE, "The limit is from 1 to " + MAX_LIMIT + "."));
            }
        }
        if (after != null) {
            try {
                EventCursor.decode(after);
            } catch (IllegalArgumentException e) {
                errors.add(invalidCursor());
            }
        }
        return errors;
    }

    /** The error for a cursor this server did not make (also for one dated in the future). */
    public static FieldError invalidCursor() {
        return new FieldError("after", FieldError.INVALID_CURSOR,
                "Not a cursor from this endpoint. Pass back nextCursor exactly as received, or omit 'after' to start at the head.");
    }

    /** The limit of valid parameters ({@link #validate} first). */
    public static int limitOf(String limit) {
        return limit == null ? DEFAULT_LIMIT : Integer.parseInt(limit.trim());
    }

    /** One poll's page. */
    public static EventPage toPage(List<Event> items, String nextCursor, boolean hasMore) {
        return new EventPage(List.copyOf(items), nextCursor, hasMore);
    }

    private static Integer parseInt(String s) {
        try {
            return Integer.parseInt(s.trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
