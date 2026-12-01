package org.vcell.restq.v2.meta;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import jakarta.enterprise.context.ApplicationScoped;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.vcell.api.dto.meta.Capabilities;

/**
 * What this server serves, for {@code GET /api/v2/capabilities} (migration plan D-16).
 *
 * <p><b>Adding a feature group:</b> when a group of {@code /api/v2} endpoints is complete (its D-24 definition
 * of done, so a client can switch to all of it at once), add its identifier to {@link #FEATURE_GROUPS} with the
 * area that serves it, in the same PR, and a constant for it on {@link Capabilities}. An identifier is never
 * renamed or reused once published.
 *
 * <p><b>Areas:</b> this server serves the {@code core} area only. The run-time area switch of D-22
 * ({@code vcell.api.areas}, dataset-metadata design #2279 step 2) does not exist yet; when it does, it replaces
 * {@link #servedAreas()}, and {@link #featureGroups()} then lists only the groups of the areas served.
 */
@ApplicationScoped
public class CapabilitiesService {

    /** Every feature group this build implements, with the area whose endpoints it consists of. */
    static final Map<String, String> FEATURE_GROUPS = Map.of(
            Capabilities.FEATURE_USERS_PREFERENCES, Capabilities.AREA_CORE,
            // Phase 5 (run control, status, jobs, events, announcement): added by the PR that completes its step 7 (§4.1)
            Capabilities.FEATURE_SIMULATIONS_RUNS, Capabilities.AREA_CORE);

    /** The VCell software version, as {@code /api/v0/swversion} reports it ({@code PropertyLoader.vcellSoftwareVersion}). */
    @ConfigProperty(name = "vcell.softwareVersion")
    Optional<String> softwareVersion;

    /** The configured software version, if any. */
    public Optional<String> serverVersion() {
        return softwareVersion;
    }

    /** The API areas this server serves. Extension point for the D-22 area switch (see the class comment). */
    public List<String> servedAreas() {
        return List.of(Capabilities.AREA_CORE);
    }

    /** The feature groups whose area this server serves. */
    public List<String> featureGroups() {
        List<String> areas = servedAreas();
        return FEATURE_GROUPS.entrySet().stream()
                .filter(e -> areas.contains(e.getValue()))
                .map(Map.Entry::getKey)
                .toList();
    }
}
