package org.vcell.api.dto.exports;

import java.util.List;

import org.eclipse.microprofile.openapi.annotations.media.Schema;

/** The rendering options images and animations share (the fields {@code ImageSpecs} and {@code MovieSpecs} share). */
@Schema(description = "How images are drawn: one display per variable, mirroring, outline thickness, scales, the mesh "
        + "mode, whether variables are overlaid, and whether particles are drawn.")
public record ExportRendering(
        @Schema(required = true, description = "One per variable, in the order of 'variables'.") List<ExportDisplay> displays,
        @Schema(required = true) ExportMirroring mirroring,
        @Schema(required = true, description = "The outline thickness of volume variables at membranes, in pixels.", minimum = "0") int outlineThickness,
        @Schema(required = true, description = "Pixels per mesh element.", minimum = "1") int imageScale,
        @Schema(required = true, description = "The membranes' drawing scale; 0 when no membrane variable is drawn.", minimum = "0") int membraneScale,
        @Schema(required = true) ExportMeshMode meshMode,
        @Schema(required = true, description = "Whether all variables are drawn into one image.") boolean overlay,
        @Schema(required = true) ExportParticleMode particleMode) {
}
