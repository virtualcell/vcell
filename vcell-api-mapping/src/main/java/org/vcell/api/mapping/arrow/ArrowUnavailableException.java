package org.vcell.api.mapping.arrow;

/**
 * Arrow cannot run in this JVM, usually because it was started without
 * {@code --add-opens=java.base/java.nio=ALL-UNNAMED} (docs/api-v2-field-values-mesh-design.md FM-16). A client checks
 * {@link ArrowStream#available()} first and asks for JSON instead (design §6.1).
 */
public class ArrowUnavailableException extends IllegalStateException {

    public ArrowUnavailableException(Throwable cause) {
        super("Apache Arrow is not available in this JVM (start it with --add-opens=java.base/java.nio=ALL-UNNAMED)", cause);
    }
}
