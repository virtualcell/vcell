package org.vcell.api.mapping.dictionary;

import org.vcell.api.dto.problem.FieldError;

/**
 * The field errors of the dictionary's requests (docs/api-v2-database-families-design.md §2.9). DTOs are built on
 * this side of the boundary only (docs/api-style-guide.md §2.1), so the server's validation reports through here.
 */
public final class DictionaryRequests {

    private DictionaryRequests() {
    }

    /** One invalid parameter: its name, an error code of the catalogue ({@code FieldError}), and a message. */
    public static FieldError invalid(String field, String code, String message) {
        return new FieldError(field, code, message);
    }
}
