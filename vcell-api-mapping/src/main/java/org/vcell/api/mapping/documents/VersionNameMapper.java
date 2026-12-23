package org.vcell.api.mapping.documents;

import java.util.List;

import org.vcell.api.dto.documents.VersionName;
import org.vcell.api.dto.problem.FieldError;

/**
 * Checks a requested {@link VersionName} (docs/api-v2-database-families-design.md §2.10). The name is stored as sent:
 * it is not trimmed, so what the user sees is what they typed.
 */
public final class VersionNameMapper {

    private VersionNameMapper() {
    }

    /** The response for a stored name; null is a version without one. */
    public static VersionName toDto(String givenName) {
        return new VersionName(givenName);
    }

    /**
     * The errors in a request, or none. A body without a name is a request to remove the name, so it is valid; no body
     * at all is a mistake, and is refused rather than read as one. A name that is present must be 1 to 255 UTF-16 code
     * units, with something to see in it ({@link #isBlank}) and only characters a one-line name can hold
     * ({@link #hasUnusableCharacter}).
     */
    public static List<FieldError> validateRequest(VersionName requested) {
        if (null == requested) {
            return List.of(new FieldError("name", FieldError.REQUIRED,
                    "Send a body: {\"name\": \"...\"} to name the version, or {} to remove its name."));
        }
        if (null == requested.name()) {
            return List.of();
        }
        String name = requested.name();
        if (VersionNameMapper.isBlank(name)) {
            return List.of(new FieldError("name", FieldError.INVALID_VALUE,
                    "A name cannot be blank. To remove the name, send no name."));
        }
        if (VersionName.MAX_LENGTH < name.length()) {
            return List.of(new FieldError("name", FieldError.TOO_LONG,
                    "A name is at most " + VersionName.MAX_LENGTH + " characters; this one has " + name.length() + "."));
        }
        if (VersionNameMapper.hasUnusableCharacter(name)) {
            return List.of(new FieldError("name", FieldError.INVALID_VALUE,
                    "A name cannot contain control characters such as line breaks or tabs."));
        }
        return List.of();
    }

    /**
     * True if {@code name} has nothing to see in it: only spaces of any kind, a no-break space included, and invisible
     * format characters such as a zero-width space. The desktop asks the same before it sends a name.
     */
    public static boolean isBlank(String name) {
        return name.codePoints().allMatch(VersionNameMapper::isInvisible);
    }

    /**
     * True if {@code name} has a character that a one-line name cannot hold: a control character (line breaks and tabs
     * among them), a Unicode line or paragraph separator, or half of a surrogate pair, which cannot be stored.
     */
    public static boolean hasUnusableCharacter(String name) {
        return name.codePoints().anyMatch(VersionNameMapper::isUnusable);
    }

    private static boolean isInvisible(int codePoint) {
        return Character.isWhitespace(codePoint) || Character.isSpaceChar(codePoint)
                || Character.FORMAT == Character.getType(codePoint);
    }

    private static boolean isUnusable(int codePoint) {
        int type = Character.getType(codePoint);
        return Character.CONTROL == type || Character.LINE_SEPARATOR == type || Character.PARAGRAPH_SEPARATOR == type
                || Character.SURROGATE == type;
    }
}
