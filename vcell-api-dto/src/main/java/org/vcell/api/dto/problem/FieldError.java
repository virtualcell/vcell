package org.vcell.api.dto.problem;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.List;

import org.eclipse.microprofile.openapi.annotations.media.Schema;

/**
 * One invalid field of a request that failed validation (docs/api-style-guide.md §9.1, {@code errors[]}).
 *
 * <p><b>The code catalogue</b> (contract-defaults CD-106, lead architect 2026-12-10): every {@code code} the server
 * sends is one of the constants below, and only these; the mappers' own names for them are aliases. A code is stable
 * forever once published, as a {@link ProblemType} slug is: adding one is an additive change, renaming or removing one
 * is a breaking change. {@link #CODE_CATALOGUE} lists them for the spec; {@code FieldErrorTest} checks it against the
 * constants.
 */
@Schema(description = "One invalid field of a request that failed validation.")
public record FieldError(
        @Schema(required = true, description = "Path of the field in the request body, for example "
                + "'preferences[2].value', or the name of a path or query parameter, for example 'simulationId' or "
                + "'limit'.",
                example = "preferences[2].value")
        String field,
        @Schema(required = true, description = "Stable machine-readable reason. Clients branch on this, not on the "
                + "message. The codes: " + FieldError.CODE_CATALOGUE + " More codes may be added: a client treats a "
                + "code it does not know as a validation failure of that field.",
                example = "too-long")
        String code,
        @Schema(description = "Human-readable explanation, safe to show to a user.")
        String message) {

    // ------------------------------------------------------------------ general

    /** A required field, parameter or body that is missing or empty. */
    public static final String REQUIRED = "required";
    /** A string over its documented length. */
    public static final String TOO_LONG = "too-long";
    /** A value given twice where each must be unique (a function name, a column). */
    public static final String DUPLICATE = "duplicate";
    /** A path parameter that is not of its id's form (a simulation id that is not a number, ...). */
    public static final String INVALID_ID = "invalid-id";
    /** A value that is not of the parameter's type or not one of its allowed values. */
    public static final String INVALID_VALUE = "invalid-value";
    /** A number or date outside the documented range (a time index outside the saved times, ...). */
    public static final String OUT_OF_RANGE = "out-of-range";
    /** A paging cursor this server did not issue, or one that was altered (docs/api-style-guide.md §1.2). */
    public static final String INVALID_CURSOR = "invalid-cursor";
    /**
     * A count inside a request of valid size over its limit: more functions, paths, arrays or points than one request
     * may carry. A request over a size or work limit is {@code 413} instead (CD-106).
     */
    public static final String TOO_MANY = "too-many";

    // ------------------------------------------------------------------ a document's access (database families §2.4)
    // field 'sharedWith[i].userName', 'sharedWith[i].userId', 'sharedWith' or 'visibility'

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

    // ------------------------------------------------------------------ simulation data (the data designs)

    /** A variable, function, subdomain or column the results or the mesh do not have. */
    public static final String UNKNOWN_NAME = "unknown-name";
    /** A name of the wrong kind of domain for this variable (a membrane subdomain of a volume variable, ...). */
    public static final String WRONG_DOMAIN = "wrong-domain";
    /** A variable whose kind this operation does not serve (contour, post-processing, ...). */
    public static final String UNSUPPORTED_VARIABLE = "unsupported-variable";
    /** Results, or a variable, that are not spatial, asked for something only spatial results have. */
    public static final String NOT_SPATIAL = "not-spatial";
    /** Results that are not non-spatial, asked for a non-spatial table. */
    public static final String NOT_NONSPATIAL = "not-nonspatial";
    /** A client function's expression the server refuses: unparsable, a symbol it may not use, a cycle, ... */
    public static final String EXPRESSION_REJECTED = "expression-rejected";
    /** An output the results do not have (no Langevin trajectory, no NFSim species file, ...). */
    public static final String NO_OUTPUT = "no-output";
    /** Spatial results without particle positions. */
    public static final String NO_PARTICLES = "no-particles";
    /** Results of a format this operation does not serve (a Chombo or FEniCSx operation on other results, ...). */
    public static final String UNSUPPORTED_FORMAT = "unsupported-format";
    /** A mesh this operation does not serve (Chombo, a moving-boundary element table, contour elements, ...). */
    public static final String UNSUPPORTED_MESH = "unsupported-mesh";
    /** Export options that do not fit together or this format (exports design §4.8). */
    public static final String INVALID_OPTIONS = "invalid-options";
    /** A spatial selection this export does not serve: an unknown kind, or a mesh it cannot be placed on. */
    public static final String UNSUPPORTED_SELECTION = "unsupported-selection";

    /**
     * The catalogue as text, for the {@code code} schema description in the OpenAPI spec (an annotation needs a
     * constant). {@code FieldErrorTest} checks it against the constants.
     */
    public static final String CODE_CATALOGUE =
            "required, too-long, duplicate, invalid-id, invalid-value, out-of-range, invalid-cursor, too-many; for a "
                    + "document's access: unknown-user, owner-in-list, duplicate-user, user-id-mismatch, "
                    + "members-not-allowed, members-required; for simulation data: unknown-name, wrong-domain, "
                    + "unsupported-variable, not-spatial, not-nonspatial, expression-rejected, no-output, no-particles, "
                    + "unsupported-format, unsupported-mesh; for exports: invalid-options, unsupported-selection.";

    /** The codes, from the constants, in declaration order: what {@link #CODE_CATALOGUE} must list. */
    static List<String> codes() {
        List<String> codes = new ArrayList<>();
        for (Field f : FieldError.class.getDeclaredFields()) {
            int m = f.getModifiers();
            if (Modifier.isStatic(m) && Modifier.isPublic(m) && f.getType() == String.class
                    && !f.getName().equals("CODE_CATALOGUE")) {
                try {
                    codes.add((String) f.get(null));
                } catch (IllegalAccessException e) {
                    throw new IllegalStateException(e);
                }
            }
        }
        return codes;
    }
}
