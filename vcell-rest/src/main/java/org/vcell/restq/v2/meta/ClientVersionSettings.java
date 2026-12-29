package org.vcell.restq.v2.meta;

import java.util.Optional;

import io.quarkus.runtime.Startup;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.vcell.api.dto.meta.VersionInfo;
import org.vcell.api.mapping.meta.ClientVersions;
import org.vcell.api.mapping.meta.VersionInfoMapper;

/**
 * This site's desktop version settings (migration plan D-16, decision C), read once at startup: what
 * {@code GET /api/v2/version} answers, and the minimum the {@code 426 client-too-old} filter
 * ({@link ClientVersionGate}) enforces.
 *
 * <ul>
 *   <li>{@value #MINIMUM} (environment {@code VCELL_CLIENT_MINIMUM_VERSION}): the oldest desktop this site accepts,
 *       a VCell version ({@code Rel_Version_8.3.7_build_01}, or {@code 8.3.7.01}). Unset: no minimum. The release
 *       process raises it (docs/RELEASING.md).</li>
 *   <li>{@value #MINIMUM_RECOMMENDED} ({@code VCELL_CLIENT_MINIMUM_RECOMMENDED_VERSION}): the oldest desktop whose user is not asked to
 *       update. Unset: nobody is asked. Raised for a release worth asking for (docs/RELEASING.md).</li>
 *   <li>{@value #CURRENT} ({@code VCELL_CLIENT_CURRENT_VERSION}): the current desktop for this site. Unset: this
 *       server's own version ({@code vcell.softwareVersion}), which is what lockstep releases ship.</li>
 *   <li>{@value #DOWNLOAD_URL} ({@code VCELL_CLIENT_DOWNLOAD_URL}): where to download it. Unset:
 *       {@value VersionInfoMapper#DEFAULT_DOWNLOAD_URL}.</li>
 * </ul>
 *
 * A version setting that is not a VCell version is logged at {@code WARN} at startup and ignored (no minimum or recommendation; the
 * server's version as current): a typo must neither refuse every desktop nor stop the server, which the desktop
 * cannot do without (plan D-25).
 */
@ApplicationScoped
@Startup
public class ClientVersionSettings {

    private static final Logger lg = LogManager.getLogger(ClientVersionSettings.class);

    public static final String MINIMUM = "vcell.client.minimum-version";
    public static final String MINIMUM_RECOMMENDED = "vcell.client.minimum-recommended-version";
    public static final String CURRENT = "vcell.client.current-version";
    public static final String DOWNLOAD_URL = "vcell.client.download-url";

    private final VersionInfo versionInfo;

    @Inject
    public ClientVersionSettings(@ConfigProperty(name = "vcell.softwareVersion") Optional<String> serverVersion,
                                 @ConfigProperty(name = MINIMUM) Optional<String> minimum,
                                 @ConfigProperty(name = MINIMUM_RECOMMENDED) Optional<String> recommended,
                                 @ConfigProperty(name = CURRENT) Optional<String> current,
                                 @ConfigProperty(name = DOWNLOAD_URL) Optional<String> downloadUrl) {
        warnIfNotAVersion(MINIMUM, minimum, "no minimum client version is enforced");
        warnIfNotAVersion(MINIMUM_RECOMMENDED, recommended, "no minimum recommended version");
        warnIfNotAVersion(CURRENT, current, "the server's version is reported as current");
        this.versionInfo = VersionInfoMapper.toDto(serverVersion.orElse(null), minimum.orElse(null),
                recommended.orElse(null), current.orElse(null), downloadUrl.orElse(null));
        lg.info("client versions: minimum " + versionInfo.minimumClientVersion() + ", minimum recommended "
                + versionInfo.minimumRecommendedClientVersion() + ", current "
                + versionInfo.currentClientVersion() + ", download " + versionInfo.downloadUrl());
    }

    private static void warnIfNotAVersion(String setting, Optional<String> value, String consequence) {
        if (value.isPresent() && !value.get().isBlank() && !ClientVersions.isKnown(value.get())) {
            lg.warn(setting + " is not a VCell version ('" + value.get().trim() + "'; expected e.g. "
                    + "Rel_Version_8.3.7_build_01 or 8.3.7.01): ignored, " + consequence);
        }
    }

    /** What {@code GET /api/v2/version} answers. */
    public VersionInfo versionInfo() {
        return versionInfo;
    }

    /** The minimum client version in force, or null for none. */
    public String minimumClientVersion() {
        return versionInfo.minimumClientVersion();
    }

    /** Where to download the current desktop. */
    public String downloadUrl() {
        return versionInfo.downloadUrl();
    }
}
