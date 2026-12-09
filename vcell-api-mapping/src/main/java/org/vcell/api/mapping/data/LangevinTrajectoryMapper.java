package org.vcell.api.mapping.data;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import cbit.vcell.simdata.SpringSaladTrajectory;

/**
 * Builds the {@link SpringSaladTrajectory} RPC {@code getLangevinTrajectory} (D8) answers from the two files
 * {@code GET …/langevin-trajectory} and {@code GET …/langevin-trajectory/site-ids} serve as stored
 * (docs/api-v2-nonspatial-results-design.md §3.2, NS-3), with the parser the server uses today
 * ({@code DataSetControllerImpl.getLangevinTrajectory}): the viewer file parsed, then the site identities added when
 * the run saved them. As there, a site-ids file that cannot be parsed costs only the names, never the trajectory.
 */
public final class LangevinTrajectoryMapper {

    private static final Logger lg = LogManager.getLogger(LangevinTrajectoryMapper.class);

    /** The site-ids resource's media type ({@code text/csv}); the trajectory's is {@code text/plain; charset=utf-8}. */
    public static final String SITE_IDS_MEDIA_TYPE = "text/csv";

    private LangevinTrajectoryMapper() {
    }

    /**
     * Wire to domain.
     *
     * @param trajectory the viewer file's bytes (UTF-8 text)
     * @param siteIds    {@code SiteIDs.csv}'s bytes, or null when the run saved none
     * @throws IOException the viewer file cannot be read or parsed
     */
    public static SpringSaladTrajectory toTrajectory(InputStream trajectory, InputStream siteIds) throws IOException {
        SpringSaladTrajectory parsed;
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(trajectory, StandardCharsets.UTF_8))) {
            parsed = SpringSaladTrajectory.parse(reader);
        }
        if (siteIds != null) {
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(siteIds, StandardCharsets.UTF_8))) {
                parsed = parsed.withSiteIdentities(SpringSaladTrajectory.parseSiteIdentities(reader));
            } catch (IOException e) {
                // as the server does today: a malformed legend must not cost the user the trajectory itself
                lg.warn("could not read SpringSaLaD site ids, continuing unnamed: {}", e.getMessage());
            }
        }
        return parsed;
    }
}
