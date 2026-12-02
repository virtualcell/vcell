package org.vcell.restq.v2.arrow;

import io.quarkus.runtime.StartupEvent;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.vcell.api.mapping.arrow.ArrowStream;

/**
 * Applies {@code vcell.api.data.arrow-max-bytes}, the limit of all off-heap Arrow memory in vcell-rest
 * (docs/api-v2-field-values-mesh-design.md §4.3), at startup, and logs whether Arrow works in this JVM: it does not
 * without {@code --add-opens=java.base/java.nio=ALL-UNNAMED} in the image's {@code JAVA_DEFAULT_OPTS} (FM-16), and then
 * every Arrow response is a 500, so the log says so loudly at startup rather than at the first request.
 */
@ApplicationScoped
public class ArrowSettings {

    private static final Logger lg = LogManager.getLogger(ArrowSettings.class);

    @ConfigProperty(name = "vcell.api.data.arrow-max-bytes", defaultValue = "268435456")
    long arrowMaxBytes;

    void onStart(@Observes StartupEvent event) {
        ArrowStream.setMaxBytes(arrowMaxBytes);
        if (ArrowStream.available()) {
            lg.info("Arrow responses: available, off-heap limit " + arrowMaxBytes + " bytes (vcell.api.data.arrow-max-bytes)");
        } else {
            lg.error("Arrow responses: NOT available in this JVM; start it with --add-opens=java.base/java.nio=ALL-UNNAMED");
        }
    }
}
