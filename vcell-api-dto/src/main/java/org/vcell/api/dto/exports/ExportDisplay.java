package org.vcell.api.dto.exports;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonInclude;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

/**
 * How one variable is drawn in an image, animation or PLY export: the RPC's {@code DisplayPreferences} without its
 * domain mask, which the server computes (exports design §4.2).
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
@Schema(description = "How one variable is drawn: its colour map, its scale range (absent for automatic), special "
        + "colours, and whether the range is automatic and taken over all times.")
public record ExportDisplay(
        @Schema(required = true, description = "The colour map's name, as the desktop names it.", example = "Default")
        String colorMode,
        @Schema(description = "The low end of the scale; absent with scaleMax for none.") Double scaleMin,
        @Schema(description = "The high end of the scale; absent with scaleMin for none.") Double scaleMax,
        @Schema(description = "The special colours (RGB integers) for below range, above range, not in domain and "
                + "the like, in the desktop's order; absent for the defaults.")
        List<Integer> specialColors,
        @Schema(required = true, description = "Whether the scale range is chosen automatically.") boolean auto,
        @Schema(required = true, description = "Whether an automatic range covers all times, not each frame's.") boolean allTimes) {
}
