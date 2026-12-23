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
 * <p><b>Areas:</b> the areas this server serves are the areas the <b>site</b> serves, {@code vcell.api.site-areas}
 * (D-22, {@link ApiAreas#siteAreas()}; dataset-metadata design §3.2, §3.5), which defaults to the pod's own
 * {@code vcell.api.areas}. {@link #featureGroups()} lists only the groups of those areas. When the areas are split over
 * deployments (stage B), a core pod answers this path and still reports the data area that {@code rest-data} serves,
 * so the answer describes the site at this base URL, not the one pod that answered.
 */
@ApplicationScoped
public class CapabilitiesService {

    /** Every feature group this build implements, with the area whose endpoints it consists of. */
    static final Map<String, String> FEATURE_GROUPS = Map.ofEntries(
            Map.entry(Capabilities.FEATURE_USERS_PREFERENCES, Capabilities.AREA_CORE),
            Map.entry(Capabilities.FEATURE_USERS_ME, Capabilities.AREA_CORE),
            Map.entry(Capabilities.FEATURE_DOCUMENTS_ACCESS, Capabilities.AREA_CORE),
            Map.entry(Capabilities.FEATURE_DOCUMENTS_CURATION, Capabilities.AREA_CORE),
            Map.entry(Capabilities.FEATURE_DOCUMENTS_REFERENCES, Capabilities.AREA_CORE),
            Map.entry(Capabilities.FEATURE_DOCUMENTS_GEOMETRIES, Capabilities.AREA_CORE),
            Map.entry(Capabilities.FEATURE_DOCUMENTS_VERSION_NAMES, Capabilities.AREA_CORE),
            // the species and reaction dictionary, thin v2 (docs/api-v2-database-families-design.md §2.9)
            Map.entry(Capabilities.FEATURE_DICTIONARY_SPECIES, Capabilities.AREA_CORE),
            Map.entry(Capabilities.FEATURE_DICTIONARY_REACTIONS, Capabilities.AREA_CORE),
            // Phase 5 (run control, status, jobs, events, announcement): added by the PR that completes its step 7 (§4.1)
            Map.entry(Capabilities.FEATURE_SIMULATIONS_RUNS, Capabilities.AREA_CORE),
            // error reports for VCell support, in place of /api/v0/contactus (contract-defaults sheet CD-118)
            Map.entry(Capabilities.FEATURE_SUPPORT_ERROR_REPORTS, Capabilities.AREA_CORE),
            Map.entry(Capabilities.FEATURE_DATA_DATASET_INFO, Capabilities.AREA_DATA),
            Map.entry(Capabilities.FEATURE_DATA_MESH, Capabilities.AREA_DATA),
            Map.entry(Capabilities.FEATURE_DATA_FIELD_VALUES, Capabilities.AREA_DATA),
            Map.entry(Capabilities.FEATURE_DATA_PARTICLES, Capabilities.AREA_DATA),
            Map.entry(Capabilities.FEATURE_DATA_FIELD_DATA, Capabilities.AREA_DATA),
            Map.entry(Capabilities.FEATURE_DATA_NONSPATIAL, Capabilities.AREA_DATA),
            // the 3D viewer's data, thin v2 (docs/api-v2-3d-viewer-data-design.md §4)
            Map.entry(Capabilities.FEATURE_DATA_VTU, Capabilities.AREA_DATA),
            Map.entry(Capabilities.FEATURE_DATA_FENICS_BUNDLE, Capabilities.AREA_DATA),
            // time series, region statistics and line scans, thin v2 (docs/api-v2-time-series-design.md §3)
            Map.entry(Capabilities.FEATURE_DATA_TIME_SERIES, Capabilities.AREA_DATA),
            // post-processing results, thin v2 (docs/api-v2-exports-postprocessing-design.md §5), while switched on
            Map.entry(Capabilities.FEATURE_DATA_POST_PROCESSING, Capabilities.AREA_DATA),
            // exports, thin v2 (docs/api-v2-exports-postprocessing-design.md §4), while switched on (default off)
            Map.entry(Capabilities.FEATURE_DATA_EXPORTS, Capabilities.AREA_DATA));

    /** The VCell software version, as {@code /api/v0/swversion} reports it ({@code PropertyLoader.vcellSoftwareVersion}). */
    @ConfigProperty(name = "vcell.softwareVersion")
    Optional<String> softwareVersion;

    /** The configured software version, if any. */
    public Optional<String> serverVersion() {
        return softwareVersion;
    }

    @Inject
    ApiAreas apiAreas;

    /** {@code vcell.api.data.post-processing}: off, {@code data.post-processing} is not listed (its endpoints answer 404). */
    @ConfigProperty(name = "vcell.api.data.post-processing", defaultValue = "true")
    boolean postProcessingServed;

    /** {@code vcell.api.data.exports.enabled}: off (the default), {@code data.exports} is not listed (its endpoints answer 404). */
    @ConfigProperty(name = "vcell.api.data.exports.enabled", defaultValue = "false")
    boolean exportsServed;

    /** The API areas this site serves, sorted: {@code vcell.api.site-areas}, by default {@code vcell.api.areas} (D-22). */
    public List<String> servedAreas() {
        return apiAreas.siteAreas();
    }

    /** The feature groups whose area this server serves, sorted ({@code Capabilities.featureGroups}). */
    public List<String> featureGroups() {
        List<String> areas = servedAreas();
        return FEATURE_GROUPS.entrySet().stream()
                .filter(e -> areas.contains(e.getValue()))
                .filter(e -> postProcessingServed || !e.getKey().equals(Capabilities.FEATURE_DATA_POST_PROCESSING))
                .filter(e -> exportsServed || !e.getKey().equals(Capabilities.FEATURE_DATA_EXPORTS))
                .map(Map.Entry::getKey)
                .sorted()
                .toList();
    }
}
