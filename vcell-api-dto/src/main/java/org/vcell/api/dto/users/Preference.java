package org.vcell.api.dto.users;

import org.eclipse.microprofile.openapi.annotations.media.Schema;

/**
 * One stored preference of the signed-in user: an opaque key and its value, both strings. The
 * desktop client decides what the keys mean; the server only stores them.
 */
@Schema(description = "One preference of the signed-in user: an opaque key and its value. The desktop "
        + "client decides what keys mean; the server stores them unchanged.")
public record Preference(
        @Schema(required = true, minLength = 1, maxLength = Preference.MAX_KEY_LENGTH,
                description = "Preference key, unique within the user's preferences. At most 128 bytes "
                        + "as stored in UTF-8, where each single quote (') is stored as 6 characters and a "
                        + "non-ASCII character takes 2 to 4 bytes.",
                example = "WARN3")
        String key,
        @Schema(required = true, minLength = 1, maxLength = Preference.MAX_VALUE_LENGTH,
                description = "Preference value. At most 4000 bytes as stored in UTF-8, where each single "
                        + "quote (') is stored as 6 characters and a non-ASCII character takes 2 to 4 bytes.",
                example = "true")
        String value) {

    /** Longest key the database stores (vc_userpref.userPrefKey). */
    public static final int MAX_KEY_LENGTH = 128;
    /** Longest value the database stores (vc_userpref.userPrefValue). */
    public static final int MAX_VALUE_LENGTH = 4000;
}
