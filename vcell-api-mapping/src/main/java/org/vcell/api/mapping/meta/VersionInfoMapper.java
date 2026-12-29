package org.vcell.api.mapping.meta;

import org.vcell.api.dto.meta.VersionInfo;

/**
 * Builds the {@link VersionInfo} record of {@code GET /api/v2/version} (migration plan D-16, decision C) from the
 * server's configured version and the site's client-version settings. There is no domain type on the other side; the
 * desktop reads the record directly and decides with {@link ClientVersions}.
 *
 * <p>The rules, so that a mistyped setting never refuses anyone:
 * <ul>
 *   <li>blank values are unset;</li>
 *   <li>a minimum that is not a known VCell version ({@link ClientVersions#parse}) is reported as no minimum;</li>
 *   <li>the same goes for the minimum recommended version; one above the current version is reported as the current version,
 *       so that nobody is asked for an update that does not exist;</li>
 *   <li>the current client version defaults to the server's version, as does one that is not a known version;</li>
 *   <li>the download URL defaults to {@value #DEFAULT_DOWNLOAD_URL}.</li>
 * </ul>
 */
public final class VersionInfoMapper {

    /** Where the desktop is downloaded when the site does not say. */
    public static final String DEFAULT_DOWNLOAD_URL = "https://vcell.org";

    private VersionInfoMapper() {
    }

    /** The record a server answers, with the defaults above applied. */
    public static VersionInfo toDto(String serverVersion, String minimumClientVersion, String minimumRecommendedClientVersion,
                                    String currentClientVersion, String downloadUrl) {
        String server = blankToNull(serverVersion);
        String minimum = blankToNull(minimumClientVersion);
        if (minimum != null && !ClientVersions.isKnown(minimum)) {
            minimum = null;
        }
        String current = blankToNull(currentClientVersion);
        if (current == null || !ClientVersions.isKnown(current)) {
            current = server;
        }
        String recommended = blankToNull(minimumRecommendedClientVersion);
        if (recommended != null && !ClientVersions.isKnown(recommended)) {
            recommended = null;
        }
        if (ClientVersions.isBelow(current, recommended)) {
            recommended = current;
        }
        String url = blankToNull(downloadUrl);
        return new VersionInfo(server, minimum, recommended, current, url == null ? DEFAULT_DOWNLOAD_URL : url);
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }
}
