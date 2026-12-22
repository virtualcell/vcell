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

    /** The response for a stored name; null is a Backup version. */
    public static VersionName toDto(String givenName) {
        return new VersionName(givenName);
    }

    /**
     * The errors in a request, or none. A missing body or a missing name is a request to remove the name, so it is
     * valid; a name that is present must be 1 to 255 UTF-16 code units, not blank, with no control characters.
     */
    public static List<FieldError> validateRequest(VersionName requested) {
        if (null == requested || null == requested.name()) {
            return List.of();
        }
        String name = requested.name();
        if (name.isBlank()) {
            return List.of(new FieldError("name", FieldError.INVALID_VALUE,
                    "A name cannot be blank. To remove the name, send no name."));
        }
        if (VersionName.MAX_LENGTH < name.length()) {
            return List.of(new FieldError("name", FieldError.TOO_LONG,
                    "A name is at most " + VersionName.MAX_LENGTH + " characters; this one has " + name.length() + "."));
        }
        if (name.chars().anyMatch(Character::isISOControl)) {
            return List.of(new FieldError("name", FieldError.INVALID_VALUE,
                    "A name cannot contain control characters such as line breaks or tabs."));
        }
        return List.of();
    }
}
