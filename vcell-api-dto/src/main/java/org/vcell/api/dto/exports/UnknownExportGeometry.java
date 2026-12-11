package org.vcell.api.dto.exports;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

/** An {@link ExportGeometry} whose {@code kind} this side does not know: refused by the server, never sent. */
@JsonIgnoreProperties(ignoreUnknown = true) // a kind added later carries fields this side does not know
@Schema(hidden = true)
public record UnknownExportGeometry(String kind) implements ExportGeometry {
}
