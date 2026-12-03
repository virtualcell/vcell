package org.vcell.api.mapping.documents;

import java.time.DateTimeException;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.regex.Pattern;

import org.vcell.api.dto.problem.FieldError;

/**
 * The query parameters of the reference lists, {@code GET /api/v2/geometries/{geometryId}/referencing-documents} and
 * {@code GET /api/v2/field-data/{fieldDataId}/referencing-documents} (docs/api-v2-database-families-design.md §2.2;
 * docs/api-style-guide.md §1.2: {@code limit} + {@code cursor}), and the opaque cursor.
 *
 * <p><b>The cursor's position</b> is the last examined row's key {@code (savedAt, documentId, applicationId)}: the
 * version date as the database's local wall-clock time, the document version's key and the application's key (0 for
 * a MathModel row), as text with a version prefix ({@link #encodeCursor}). The server seals that text before it
 * leaves (vcell-rest's {@code CursorCodec}: opaque and integrity-protected), so clients never see, build or parse it.
 * A position is not a permission: every page is filtered for the caller again.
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
    private static final int MAX_CURSOR_LENGTH = 200;
    /** Dates outside these years are not in any cursor this server made. */
    private static final int MIN_YEAR = 1970;
    private static final int MAX_YEAR = 9999;

    private ReferencingDocumentQueryMapper() {
    }

    /**
     * The errors of {@code limit}, empty when valid: a whole number from 1 to {@value #MAX_LIMIT}
     * ({@code invalid-value}, {@code out-of-range}). The cursor is checked where it is opened ({@link #invalidCursor}).
     */
    public static List<FieldError> validateLimit(String limit) {
        List<FieldError> errors = new ArrayList<>();
        if (limit != null) {
            Integer n = parseInt(limit);
            if (n == null) {
                errors.add(new FieldError("limit", FieldError.INVALID_VALUE, "The limit is a whole number."));
            } else if (n < 1 || n > MAX_LIMIT) {
                errors.add(new FieldError("limit", FieldError.OUT_OF_RANGE, "The limit is from 1 to " + MAX_LIMIT + "."));
            }
        }
        return errors;
    }

    /** The error for a cursor this server did not issue for this listing. */
    public static FieldError invalidCursor() {
        return new FieldError("cursor", FieldError.INVALID_CURSOR,
                "Not a cursor from this endpoint. Pass back nextCursor exactly as received, or omit it.");
    }

    /** The limit of valid parameters ({@link #validate} first). */
    public static int limitOf(String limit) {
        return limit == null ? DEFAULT_LIMIT : Integer.parseInt(limit.trim());
    }

    /**
     * The text of a position, which the server seals into the cursor. Fixed width, so every sealed cursor has the
     * same length: {@code r1|uuuu-MM-dd'T'HH:mm:ss.SSSSSS|<19 digits>|<19 digits>}. Only positions that
     * {@link #decodeCursor} opens again are written: a date it would refuse is refused here, so the server never issues
     * a cursor that answers 400.
     *
     * @throws IllegalArgumentException for a date outside the years {@value #MIN_YEAR}–{@value #MAX_YEAR} or finer
     *                                  than a microsecond, or a key that is not positive (application 0 for a MathModel)
     */
    public static String encodeCursor(Position position) {
        if (position.documentId() < 1 || position.applicationId() < 0) {
            throw new IllegalArgumentException("keys are positive (application 0 for a MathModel)");
        }
        LocalDateTime t = position.savedAt();
        if (t.getNano() % 1000 != 0 || t.getYear() < MIN_YEAR || t.getYear() > MAX_YEAR) {
            throw new IllegalArgumentException("a cursor date is whole microseconds in the years " + MIN_YEAR + " to "
                    + MAX_YEAR + ": " + t);
        }
        return CURSOR_VERSION + "|" + position.savedAt().format(DATE) + "|" + String.format(Locale.ROOT, "%019d", position.documentId())
                + "|" + String.format(Locale.ROOT, "%019d", position.applicationId());
    }

    private static final java.time.format.DateTimeFormatter DATE =
            java.time.format.DateTimeFormatter.ofPattern("uuuu-MM-dd'T'HH:mm:ss.SSSSSS", Locale.ROOT)
                    .withResolverStyle(java.time.format.ResolverStyle.STRICT);
    /** The only form {@link #decodeCursor} accepts. */
    private static final Pattern FORM = Pattern.compile(
            "r1\\|(\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}\\.\\d{6})\\|(\\d{19})\\|(\\d{19})");

    /**
     * The position in a cursor's text.
     *
     * @throws IllegalArgumentException if it is not a position this mapper wrote
     */
    public static Position decodeCursor(String text) {
        if (text == null || text.isEmpty() || text.length() > MAX_CURSOR_LENGTH) {
            throw new IllegalArgumentException("bad cursor length");
        }
        java.util.regex.Matcher m = FORM.matcher(text);
        if (!m.matches()) {
            throw new IllegalArgumentException("not a reference cursor");
        }
        LocalDateTime savedAt;
        long documentId;
        long applicationId;
        try {
            savedAt = LocalDateTime.parse(m.group(1), DATE);
            documentId = Long.parseLong(m.group(2));
            applicationId = Long.parseLong(m.group(3));
        } catch (DateTimeException | NumberFormatException e) {
            throw new IllegalArgumentException("bad cursor value", e);
        }
        if (savedAt.getYear() < MIN_YEAR || savedAt.getYear() > MAX_YEAR || documentId < 1) {
            throw new IllegalArgumentException("cursor value out of range");
        }
        return new Position(savedAt, documentId, applicationId);
    }

    private static Integer parseInt(String s) {
        try {
            return Integer.parseInt(s.trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
