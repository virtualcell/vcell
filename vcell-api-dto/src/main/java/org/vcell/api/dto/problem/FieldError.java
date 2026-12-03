package org.vcell.api.dto.problem;

import org.eclipse.microprofile.openapi.annotations.media.Schema;

/** One invalid field of a request that failed validation (docs/api-style-guide.md §9.1, {@code errors[]}). */
@Schema(description = "One invalid field of a request that failed validation.")
public record FieldError(
        @Schema(required = true, description = "Path of the field in the request body, for example "
                + "'preferences[2].value', or the name of a path or query parameter, for example 'simulationId' or "
                + "'limit'.",
                example = "preferences[2].value")
        String field,
        @Schema(required = true, description = "Stable machine-readable reason: 'required', 'too-long', "
                + "'duplicate', 'invalid-id' (a path id not of the id's form), 'invalid-value', 'out-of-range', "
                + "'invalid-cursor', and for a document's access: 'unknown-user', 'owner-in-list', 'duplicate-user', "
                + "'user-id-mismatch', 'members-not-allowed' or 'members-required'. Clients branch on this, not on the "
                + "message; more codes may be added.",
                example = "too-long")
        String code,
        @Schema(description = "Human-readable explanation, safe to show to a user.")
        String message) {

    public static final String REQUIRED = "required";
    public static final String TOO_LONG = "too-long";
    public static final String DUPLICATE = "duplicate";
    /** A path parameter that is not of its id's form (a simulation id that is not a number, ...). */
    public static final String INVALID_ID = "invalid-id";
    /** A value that is not of the parameter's type or not one of its allowed values. */
    public static final String INVALID_VALUE = "invalid-value";
    /** A number or date outside the documented range. */
    public static final String OUT_OF_RANGE = "out-of-range";
    /** A paging cursor this server did not issue, or one that was altered (docs/api-style-guide.md §1.2). */
    public static final String INVALID_CURSOR = "invalid-cursor";

    // A document's access setting (docs/api-v2-database-families-design.md §2.4): field 'sharedWith[i].userName',
    // 'sharedWith[i].userId', 'sharedWith' or 'visibility'.

    /** A user name with no VCell account; the whole replace is refused and nothing changes. */
    public static final String UNKNOWN_USER = "unknown-user";
    /** The owner listed among the users a document is shared with. */
    public static final String OWNER_IN_LIST = "owner-in-list";
    /** One user listed twice. */
    public static final String DUPLICATE_USER = "duplicate-user";
    /** A {@code userId} that is not the id of the user the {@code userName} names. */
    public static final String USER_ID_MISMATCH = "user-id-mismatch";
    /** Users listed with visibility {@code private} or {@code public}. */
    public static final String MEMBERS_NOT_ALLOWED = "members-not-allowed";
    /** Visibility {@code shared} with no users. */
    public static final String MEMBERS_REQUIRED = "members-required";
}
