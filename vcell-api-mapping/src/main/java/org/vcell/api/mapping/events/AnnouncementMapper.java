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
 * control characters except tab, line feed and carriage return, and no unpaired surrogate. It must also fit where it
 * is stored: the shared Oracle database is Windows-1252 (docs/database-design-patterns.md, "Character set"), so
 * {@code vc_announcement.message} ({@code VARCHAR2(4000)}) holds the message as ASCII text, each character above
 * U+007F as a six-character escape and a backslash doubled ({@link #storedLength}), and its event's payload is ASCII
 * JSON ({@link EventLogPayloads#fits}). Both must be at most 4,000 bytes; an ASCII message of 1,000 characters always
 * is, while one of mostly non-ASCII characters may be refused below 1,000 characters ({@code too-long}).
 */
public final class AnnouncementMapper {

    /** The longest announcement, in characters. */
    public static final int MAX_MESSAGE_CHARS = 1000;

    /** The longest stored form of a message ({@code vc_announcement.message VARCHAR2(4000)}), in bytes. */
    public static final int MAX_STORED_BYTES = 4000;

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
        } else if (storedLength(message) > MAX_STORED_BYTES
                || !EventLogPayloads.fits(EventLogPayloads.announcement(message))) {
            errors.add(new FieldError("message", FieldError.TOO_LONG,
                    "A message is at most " + MAX_STORED_BYTES + " bytes as stored, where each character outside "
                            + "ASCII takes 6 bytes (an emoji 12). Shorten it, or use fewer such characters."));
        }
        return errors;
    }

    /**
     * The length, in characters and so in bytes, of a message as {@code vc_announcement.message} stores it: a
     * backslash doubled, each character above U+007F (and each control character but tab and line breaks) as a
     * six-character {@code \}{@code uXXXX} escape. Equal to the length of vcell-server's
     * {@code AsciiStoredText.encodeText(message)}, which {@code AnnouncementDbDriver} applies.
     */
    public static int storedLength(String message) {
        int n = 0;
        for (int i = 0; i < message.length(); i++) {
            char c = message.charAt(i);
            if (c == '\\') {
                n += 2;
            } else if (c > 0x7F || (c < 0x20 && c != '\t' && c != '\n' && c != '\r')) {
                n += 6;
            } else {
                n += 1;
            }
        }
        return n;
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
