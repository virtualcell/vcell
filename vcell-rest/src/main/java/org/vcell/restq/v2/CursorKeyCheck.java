package org.vcell.restq.v2;

import java.util.Optional;

import io.quarkus.arc.properties.IfBuildProperty;
import io.quarkus.runtime.Startup;
import io.quarkus.runtime.configuration.ConfigUtils;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import org.eclipse.microprofile.config.inject.ConfigProperty;

/**
 * The vcell-rest build's startup check of the {@code /api/v2} paging-cursor key (review round 8, fix 2, and its
 * review): outside the {@code dev} and {@code test} profiles, vcell-rest does not start without
 * {@code VCELL_API_CURSOR_KEY} ({@link CursorCodec#requireKey}).
 *
 * <p>Only in the build that serves {@code /api/v2} listings: {@code vcell.exporter=false}, a build-time property (CI
 * builds the rest image with {@code -Dvcell.exporter=false} and the exporter image with {@code -Dvcell.exporter=true},
 * from this one module; {@code ExportRequestListenerMQ} and {@code ServerExportEventController} choose their beans the
 * same way). The exporter reads the same {@code rest-secrets} but serves no cursor, so it is exempt: a missing key
 * must not take the export service down with vcell-rest. The test profile builds the exporter variant
 * ({@code %test.vcell.exporter=true}), so this bean is not in the Quarkus tests; {@code CursorCodecTest} covers it.
 */
@ApplicationScoped
@Startup
@IfBuildProperty(name = "vcell.exporter", stringValue = "false")
public class CursorKeyCheck {

    @Inject
    public CursorKeyCheck(@ConfigProperty(name = CursorCodec.KEY_PROPERTY) Optional<String> configured) {
        CursorCodec.requireKey(configured, ConfigUtils.getProfiles());
    }
}
