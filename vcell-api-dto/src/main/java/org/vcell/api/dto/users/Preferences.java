package org.vcell.api.dto.users;

import java.util.List;

import org.eclipse.microprofile.openapi.annotations.media.Schema;

/**
 * All preferences of the signed-in user. The same representation is read ({@code GET}) and
 * written ({@code PUT} replaces the whole set).
 */
@Schema(description = "All preferences of the signed-in user. Read with GET; PUT replaces the whole set "
        + "with the one sent. Keys are unique; responses list them sorted by key.")
public record Preferences(
        @Schema(required = true, maxItems = Preferences.MAX_PREFERENCES,
                description = "The preferences, at most 500, with unique keys. An empty list means none.")
        List<Preference> preferences) {

    /** Most preferences one user may store (a request-size cap, docs/api-style-guide.md §8.3). */
    public static final int MAX_PREFERENCES = 500;
}
