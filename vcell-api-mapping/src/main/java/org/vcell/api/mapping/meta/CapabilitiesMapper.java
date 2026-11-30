package org.vcell.api.mapping.meta;

import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.regex.Pattern;

import org.vcell.api.dto.meta.Capabilities;

/**
 * Builds the {@link Capabilities} record of {@code GET /api/v2/capabilities} (migration plan D-16) from what
 * the server knows about itself: its configured software version, the areas it serves and the feature groups
 * it offers. There is no domain type on the other side; the desktop reads the record directly.
 */
public final class CapabilitiesMapper {

    /** Lowercase words separated by {@code -}, optionally namespaced with {@code .}: {@code users.preferences}. */
    static final Pattern IDENTIFIER = Pattern.compile("[a-z][a-z0-9]*(-[a-z0-9]+)*(\\.[a-z][a-z0-9]*(-[a-z0-9]+)*)*");

    private CapabilitiesMapper() {
    }

    /**
     * The record a server answers. Lists come out sorted and without duplicates, so responses are stable; a
     * blank version is reported as {@code null}.
     *
     * @throws IllegalArgumentException if an area or feature group is not a valid identifier (a server bug)
     */
    public static Capabilities toDto(String serverVersion, Collection<String> areas, Collection<String> featureGroups) {
        String version = serverVersion == null || serverVersion.isBlank() ? null : serverVersion.trim();
        return new Capabilities(version, identifiers(areas), identifiers(featureGroups));
    }

    private static List<String> identifiers(Collection<String> ids) {
        Objects.requireNonNull(ids);
        for (String id : ids) {
            if (id == null || !IDENTIFIER.matcher(id).matches()) {
                throw new IllegalArgumentException("not a capability identifier: " + id);
            }
        }
        return ids.stream().distinct().sorted().toList();
    }
}
