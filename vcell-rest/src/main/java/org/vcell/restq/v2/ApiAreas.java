package org.vcell.restq.v2;

import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;

import io.quarkus.runtime.Startup;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.vcell.api.dto.meta.Capabilities;

/**
 * The API areas this server serves (migration plan D-22; docs/api-v2-dataset-metadata-design.md §3.2): the
 * run-time setting {@code vcell.api.areas} (environment {@code VCELL_API_AREAS}), a comma-separated set of
 * {@code core} and {@code data}. One image serves any set of areas; each deployment says which.
 *
 * <ul>
 *   <li>{@code data} is every path under {@code /api/v2/data}; {@code core} is every other {@code /api/v2} path
 *       ({@link #areaOf(String)}). {@code /api/v1} and {@code /api/v0} paths belong to no area.</li>
 *   <li>The default, {@code core,data} in {@code application.properties}, serves everything in one process:
 *       development, the test suite, and production stage A (DM-18), where the one {@code rest} deployment
 *       serves both areas.</li>
 *   <li>An unknown area or an empty set fails startup, so a typo in a deployment's configuration is not a pod
 *       that silently refuses everything.</li>
 * </ul>
 *
 * Used by the gate ({@link ApiAreaGate}), the {@value #HEADER} response header ({@link ApiAreaHeader}) and
 * {@code GET /api/v2/capabilities} ({@link org.vcell.restq.v2.meta.CapabilitiesService}).
 */
@ApplicationScoped
@Startup
public class ApiAreas {

    /** The setting's name. */
    public static final String SETTING = "vcell.api.areas";

    /**
     * Response header on every {@code /api/v2} response: the areas this pod serves, for operations (which pod
     * answered). Clients decide by {@code GET /api/v2/capabilities} instead (DM-12).
     */
    public static final String HEADER = "VCell-Api-Areas";

    /** Every area there is (D-22: areas are few and decided explicitly). */
    static final Set<String> KNOWN = Set.of(Capabilities.AREA_CORE, Capabilities.AREA_DATA);

    /** Path prefix of the data area. */
    static final String DATA_PREFIX = ApiV2.PATH + "/data";

    private final List<String> served;
    private final String headerValue;

    @Inject
    public ApiAreas(@ConfigProperty(name = SETTING) List<String> configured) {
        this.served = parse(configured);
        this.headerValue = String.join(",", served);
    }

    /**
     * The configured areas, trimmed, lower-cased and sorted, without duplicates.
     *
     * @throws IllegalStateException if the set is empty or names an unknown area
     */
    static List<String> parse(Collection<String> configured) {
        TreeSet<String> areas = new TreeSet<>();
        if (configured != null) {
            for (String area : configured) {
                if (area == null || area.isBlank()) {
                    continue;
                }
                String a = area.trim().toLowerCase(Locale.ROOT);
                if (!KNOWN.contains(a)) {
                    throw new IllegalStateException(SETTING + " names an unknown API area '" + area.trim()
                            + "'; the areas are " + String.join(", ", new TreeSet<>(KNOWN)));
                }
                areas.add(a);
            }
        }
        if (areas.isEmpty()) {
            throw new IllegalStateException(SETTING + " is empty; set it to one or more of "
                    + String.join(", ", new TreeSet<>(KNOWN)));
        }
        return List.copyOf(areas);
    }

    /**
     * The area of a request path: {@code data} for {@code /api/v2/data} and below, {@code core} for every other
     * {@code /api/v2} path, {@code null} for a path outside {@code /api/v2}.
     */
    public static String areaOf(String path) {
        if (!ApiV2.isV2Path(path)) {
            return null;
        }
        if (path.equals(DATA_PREFIX) || path.startsWith(DATA_PREFIX + "/")) {
            return Capabilities.AREA_DATA;
        }
        return Capabilities.AREA_CORE;
    }

    /** The areas this server serves, sorted. */
    public List<String> served() {
        return served;
    }

    /** True if this server serves the area. */
    public boolean serves(String area) {
        return served.contains(area);
    }

    /** The value of the {@value #HEADER} header: the served areas, sorted, comma-separated ({@code core,data}). */
    public String headerValue() {
        return headerValue;
    }
}
