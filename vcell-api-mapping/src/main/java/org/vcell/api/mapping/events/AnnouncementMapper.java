package org.vcell.api.mapping.events;

import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;

import org.vcell.api.dto.events.Announcement;
import org.vcell.api.dto.problem.FieldError;

/**
 * The announcement to all users, {@code GET /api/v2/announcement} and {@code PUT}/{@code DELETE
 * /api/v2/admin/announcement} (docs/api-v2-run-control-design.md §2.1 #10, #11).
 *
 * <p><b>Length.</b> A message is at most {@value #MAX_MESSAGE_CHARS} characters ({@code String.length()}), with no
 * control characters except tab, line feed and carriage return, and no unpaired surrogate. Each character is then at
 * most 3 bytes of UTF-8, also once JSON-escaped (a quote or backslash is 2; a supplementary character is 4 bytes for 2
 * characters), so a message is at most 3,000 bytes: it always fits {@code vc_announcement.message}
 * ({@code VARCHAR2(4000)}, bytes on Oracle) and its event's payload ({@link EventLogPayloads#MAX_BYTES}), which
 * {@code AnnouncementMapperTest} checks at the worst case.
 */
public final class AnnouncementMapper {

    /** The longest announcement, in characters. */
    public static final int MAX_MESSAGE_CHARS = 1000;

    private AnnouncementMapper() {
    }

    /**
     * The validation errors of a replacing {@code PUT}'s body, empty if it is valid. {@code message} is required and not
     * blank ({@code required}; Oracle stores an empty string as null, style §2.3 rule 6), at most
     * {@value #MAX_MESSAGE_CHARS} characters ({@code too-long}), without other control characters or an unpaired
     * surrogate ({@code invalid-value}). {@code updatedAt} is ignored: the server sets it.
     */
    public static List<FieldError> validate(Announcement announcement) {
        List<FieldError> errors = new ArrayList<>();
        if (announcement == null) {
            errors.add(new FieldError("message", FieldError.REQUIRED, "A message is required."));
            return errors;
        }
        String message = announcement.message();
        if (message == null || message.isBlank()) {
            errors.add(new FieldError("message", FieldError.REQUIRED, "A message that is not blank is required."));
        } else if (message.length() > MAX_MESSAGE_CHARS) {
            errors.add(new FieldError("message", FieldError.TOO_LONG,
                    "A message is at most " + MAX_MESSAGE_CHARS + " characters."));
        } else if (!isAllowedText(message)) {
            errors.add(new FieldError("message", FieldError.INVALID_VALUE,
                    "A message may not contain control characters other than tab and line breaks."));
        }
        return errors;
    }

    /** No control character but tab, line feed and carriage return; no unpaired surrogate. */
    static boolean isAllowedText(String s) {
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (Character.isHighSurrogate(c)) {
                if (i + 1 >= s.length() || !Character.isLowSurrogate(s.charAt(i + 1))) {
                    return false;
                }
                i++;
            } else if (Character.isLowSurrogate(c)) {
                return false;
            } else if (Character.isISOControl(c) && c != '\t' && c != '\n' && c != '\r') {
                return false;
            }
        }
        return true;
    }

    /** The stored announcement on the wire. */
    public static Announcement toDto(String message, Instant updateDate) {
        return new Announcement(message, updateDate == null ? null : updateDate.atOffset(ZoneOffset.UTC));
    }
}
