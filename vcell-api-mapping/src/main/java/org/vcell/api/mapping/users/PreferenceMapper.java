package org.vcell.api.mapping.users;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.vcell.api.dto.problem.FieldError;
import org.vcell.api.dto.users.Preference;
import org.vcell.api.dto.users.Preferences;
import org.vcell.util.TokenMangler;

/**
 * Maps a user's preferences between the {@code /api/v2} wire type ({@link Preferences}) and the domain
 * ({@code org.vcell.util.Preference[]}), in both directions. The server and the desktop use the same
 * methods (docs/api-style-guide.md §2.1 rule 3).
 */
public final class PreferenceMapper {

    private PreferenceMapper() {
    }

    /** Domain to wire. A null array is no preferences; entries are sorted by key, so responses are stable. */
    public static Preferences toDto(org.vcell.util.Preference[] domain) {
        if (domain == null) {
            return new Preferences(List.of());
        }
        return new Preferences(Arrays.stream(domain)
                .map(p -> new Preference(p.getKey(), p.getValue()))
                .sorted(Comparator.comparing(Preference::key))
                .toList());
    }

    /**
     * Wire to domain. The preferences must be valid: call {@link #exceedsSizeLimit} and {@link #validate}
     * first and refuse the request if either objects.
     *
     * @throws IllegalArgumentException if they are not valid
     */
    public static org.vcell.util.Preference[] toDomain(Preferences dto) {
        List<FieldError> errors = validate(dto);
        if (!errors.isEmpty()) {
            throw new IllegalArgumentException("invalid preferences: " + errors);
        }
        return dto.preferences().stream()
                .map(p -> new org.vcell.util.Preference(p.key(), p.value()))
                .toArray(org.vcell.util.Preference[]::new);
    }

    /** True when there are more preferences than one user may store ({@link Preferences#MAX_PREFERENCES}). */
    public static boolean exceedsSizeLimit(Preferences dto) {
        return dto != null && dto.preferences() != null && dto.preferences().size() > Preferences.MAX_PREFERENCES;
    }

    /**
     * Every reason the preferences cannot be stored, one entry per offending field; empty when they are
     * valid. The length limits are the domain's ({@code org.vcell.util.Preference}), counted in UTF-8
     * bytes as stored, after a single quote is escaped: Oracle's {@code varchar(n)} holds n bytes unless the
     * database counts characters, so counting bytes fits either. Empty strings are refused because Oracle
     * stores them as NULL in NOT NULL columns.
     */
    public static List<FieldError> validate(Preferences dto) {
        List<FieldError> errors = new ArrayList<>();
        if (dto == null || dto.preferences() == null) {
            errors.add(new FieldError("preferences", FieldError.REQUIRED, "The list of preferences is required (it may be empty)."));
            return errors;
        }
        Set<String> keys = new HashSet<>();
        for (int i = 0; i < dto.preferences().size(); i++) {
            Preference p = dto.preferences().get(i);
            String at = "preferences[" + i + "]";
            if (p == null) {
                errors.add(new FieldError(at, FieldError.REQUIRED, "A preference is required, not null."));
                continue;
            }
            checkString(errors, at + ".key", p.key(), org.vcell.util.Preference.MAX_KEY_LENGTH);
            checkString(errors, at + ".value", p.value(), org.vcell.util.Preference.MAX_VALUE_LENGTH);
            if (p.key() != null && !keys.add(p.key())) {
                errors.add(new FieldError(at + ".key", FieldError.DUPLICATE, "Key '" + p.key() + "' appears more than once."));
            }
        }
        return errors;
    }

    private static void checkString(List<FieldError> errors, String field, String s, int maxStoredLength) {
        if (s == null || s.isEmpty()) {
            errors.add(new FieldError(field, FieldError.REQUIRED, "A non-empty string is required."));
        } else if (TokenMangler.getSQLEscapedString(s).getBytes(java.nio.charset.StandardCharsets.UTF_8).length > maxStoredLength) {
            errors.add(new FieldError(field, FieldError.TOO_LONG,
                    "At most " + maxStoredLength + " bytes as stored in UTF-8 (a single quote is stored as 6; "
                            + "a non-ASCII character takes 2 to 4)."));
        }
    }
}
