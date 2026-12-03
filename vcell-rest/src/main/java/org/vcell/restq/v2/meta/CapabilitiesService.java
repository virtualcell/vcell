package org.vcell.restq.v2.meta;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.vcell.api.dto.meta.Capabilities;
import org.vcell.restq.v2.ApiAreas;

/**
 * What this server serves, for {@code GET /api/v2/capabilities} (migration plan D-16).
 *
 * <p><b>Adding a feature group:</b> when a group of {@code /api/v2} endpoints is complete (its D-24 definition
 * of done, so a client can switch to all of it at once), add its identifier to {@link #FEATURE_GROUPS} with the
 * area that serves it, in the same PR, and a constant for it on {@link Capabilities}. An identifier is never
 * renamed or reused once published.
 *
 * <p><b>Areas:</b> the areas this server serves are the run-time setting {@code vcell.api.areas} (D-22,
 * {@link ApiAreas}; dataset-metadata design §3.2), and {@link #featureGroups()} lists only the groups of the areas
 * served. The answer describes the deployment that answers {@code /api/v2/capabilities}.
 */
@ApplicationScoped
public class CapabilitiesService {

    /** Every feature group this build implements, with the area whose endpoints it consists of. */
    static final Map<String, String> FEATURE_GROUPS = Map.of(
            Capabilities.FEATURE_USERS_PREFERENCES, Capabilities.AREA_CORE,
            Capabilities.FEATURE_DOCUMENTS_ACCESS, Capabilities.AREA_CORE,
            Capabilities.FEATURE_DOCUMENTS_CURATION, Capabilities.AREA_CORE,
            Capabilities.FEATURE_DOCUMENTS_REFERENCES, Capabilities.AREA_CORE,
            Capabilities.FEATURE_DOCUMENTS_GEOMETRIES, Capabilities.AREA_CORE,
            // Phase 5 (run control, status, jobs, events, announcement): added by the PR that completes its step 7 (§4.1)
            Capabilities.FEATURE_SIMULATIONS_RUNS, Capabilities.AREA_CORE,
            Capabilities.FEATURE_DATA_DATASET_INFO, Capabilities.AREA_DATA,
            Capabilities.FEATURE_DATA_MESH, Capabilities.AREA_DATA,
            Capabilities.FEATURE_DATA_FIELD_VALUES, Capabilities.AREA_DATA,
            Capabilities.FEATURE_DATA_PARTICLES, Capabilities.AREA_DATA);

    /** The VCell software version, as {@code /api/v0/swversion} reports it ({@code PropertyLoader.vcellSoftwareVersion}). */
    @ConfigProperty(name = "vcell.softwareVersion")
    Optional<String> softwareVersion;

    /** The configured software version, if any. */
    public Optional<String> serverVersion() {
        return softwareVersion;
    }

    @Inject
    ApiAreas apiAreas;

    /** The API areas this server serves, sorted: {@code vcell.api.areas} (D-22). */
    public List<String> servedAreas() {
        return apiAreas.served();
    }

    /** The feature groups whose area this server serves, sorted ({@code Capabilities.featureGroups}). */
    public List<String> featureGroups() {
        List<String> areas = servedAreas();
        return FEATURE_GROUPS.entrySet().stream()
                .filter(e -> areas.contains(e.getValue()))
                .map(Map.Entry::getKey)
                .sorted()
                .toList();
    }
}
