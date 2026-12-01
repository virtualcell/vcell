package org.vcell.api.mapping.documents;

import java.nio.charset.StandardCharsets;
import java.time.DateTimeException;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Objects;
import java.util.regex.Pattern;

import org.vcell.api.dto.problem.FieldError;

/**
 * The query parameters of the reference lists, {@code GET /api/v2/geometries/{geometryId}/referencing-documents} and
 * {@code GET /api/v2/field-data/{fieldDataId}/referencing-documents} (docs/api-v2-database-families-design.md §2.2;
 * docs/api-style-guide.md §1.2: {@code limit} + {@code cursor}), and the opaque cursor.
 *
 * <p><b>The cursor</b> holds the last returned row's key {@code (savedAt, documentId, applicationId)}: the version
 * date as the database's local wall-clock time, the document version's key and the application's key (0 for a
 * MathModel row). It is base64url text with a version prefix; clients never build or parse one. It only ever holds
 * a row the caller was given, never one it could not read, and it is a position, not a permission: every page is
 * filtered for the caller again.
 */
public final class ReferencingDocumentQueryMapper {

    /** Rows per page when {@code limit} is not given (design §2.2, P4-25). */
    public static final int DEFAULT_LIMIT = 100;
    /** The largest {@code limit}. */
    public static final int MAX_LIMIT = 500;

    /** A position in the order: the last returned row's key. */
    public record Position(LocalDateTime savedAt, long documentId, long applicationId) {
        public Position {
            Objects.requireNonNull(savedAt, "savedAt");
        }
    }

    static final String CURSOR_VERSION = "r1";
    private static final Pattern KEY = Pattern.compile("[1-9][0-9]{0,17}");
    private static final Pattern APPLICATION = Pattern.compile("0|[1-9][0-9]{0,17}");
    private static final int MAX_CURSOR_LENGTH = 200;
    /** Dates outside these years are not in any cursor this server made. */
    private static final int MIN_YEAR = 1970;
    private static final int MAX_YEAR = 9999;

    private ReferencingDocumentQueryMapper() {
    }

    /**
     * One entry per invalid parameter, empty when both are valid: {@code limit} a whole number from 1 to
     * {@value #MAX_LIMIT} ({@code invalid-value}, {@code out-of-range}); {@code cursor} one this server made
     * ({@code invalid-cursor}).
     */
    public static List<FieldError> validate(String limit, String cursor) {
        List<FieldError> errors = new ArrayList<>();
        if (limit != null) {
            Integer n = parseInt(limit);
            if (n == null) {
                errors.add(new FieldError("limit", FieldError.INVALID_VALUE, "The limit is a whole number."));
            } else if (n < 1 || n > MAX_LIMIT) {
                errors.add(new FieldError("limit", FieldError.OUT_OF_RANGE, "The limit is from 1 to " + MAX_LIMIT + "."));
            }
        }
        if (cursor != null) {
            try {
                decodeCursor(cursor);
            } catch (IllegalArgumentException e) {
                errors.add(new FieldError("cursor", FieldError.INVALID_CURSOR,
                        "Not a cursor from this endpoint. Pass back nextCursor exactly as received, or omit it."));
            }
        }
        return errors;
    }

    /** The limit of valid parameters ({@link #validate} first). */
    public static int limitOf(String limit) {
        return limit == null ? DEFAULT_LIMIT : Integer.parseInt(limit.trim());
    }

    /** The opaque cursor of a position. */
    public static String encodeCursor(Position position) {
        String text = CURSOR_VERSION + "|" + position.savedAt() + "|" + position.documentId() + "|" + position.applicationId();
        return Base64.getUrlEncoder().withoutPadding().encodeToString(text.getBytes(StandardCharsets.UTF_8));
    }

    /**
     * The position a cursor encodes.
     *
     * @throws IllegalArgumentException if it is not a cursor this mapper made
     */
    public static Position decodeCursor(String cursor) {
        if (cursor == null || cursor.isEmpty() || cursor.length() > MAX_CURSOR_LENGTH) {
            throw new IllegalArgumentException("bad cursor length");
        }
        String text;
        try {
            text = new String(Base64.getUrlDecoder().decode(cursor), StandardCharsets.UTF_8);
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("not base64url", e);
        }
        String[] parts = text.split("\\|", -1);
        if (parts.length != 4 || !parts[0].equals(CURSOR_VERSION) || !KEY.matcher(parts[2]).matches()
                || !APPLICATION.matcher(parts[3]).matches()) {
            throw new IllegalArgumentException("not a reference cursor");
        }
        LocalDateTime savedAt;
        try {
            savedAt = LocalDateTime.parse(parts[1]);
        } catch (DateTimeException e) {
            throw new IllegalArgumentException("bad cursor date", e);
        }
        if (savedAt.getYear() < MIN_YEAR || savedAt.getYear() > MAX_YEAR) {
            throw new IllegalArgumentException("cursor date out of range");
        }
        return new Position(savedAt, Long.parseLong(parts[2]), Long.parseLong(parts[3]));
    }

    private static Integer parseInt(String s) {
        try {
            return Integer.parseInt(s.trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
