package org.vcell.api.dto.data;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonInclude;
import org.eclipse.microprofile.openapi.annotations.media.Schema;
import org.vcell.api.dto.Float64;

/**
 * The values of one VTU variable at one saved time, JSON form of {@code GET …/vtu/field-values}
 * (docs/api-v2-3d-viewer-data-design.md §4 V3, §5; the Arrow form carries the same data): one value per cell (or point)
 * of the variable's VTU mesh at that time, in the mesh's order. A value is {@code null} where the stored results hold
 * none (the Chombo solver's sentinel, as in {@code field-values}).
 */
@JsonInclude(JsonInclude.Include.NON_NULL)   // absent means null (style §2.2 rule 2)
@Schema(description = "The values of one VTU variable at one saved time: one value per cell (or point) of the "
        + "variable's VTU mesh at that time, in the mesh's order. A value is null where the stored results hold none; "
        + "NaN and infinities are the strings \"NaN\", \"Infinity\", \"-Infinity\".")
public record VtuFieldValues(
        @Schema(required = true, description = "The variable's name.", example = "C_cyt")
        String variable,
        @Schema(required = true, description = "The VTU domain whose mesh the values belong to.", example = "subdomain1")
        String domain,
        @Schema(required = true, description = "The saved time, an index into the dataset's times.", example = "0")
        int timeIndex,
        @Schema(required = true, description = "The saved time itself, in seconds.", example = "0.0")
        double time,
        @Schema(required = true, description = "Opaque version of these values; changes whenever they do. Also sent "
                + "as the response's ETag.", example = "51be0f9a2c7d4e18")
        String valuesVersion,
        @Schema(required = true, description = "The values (Float64: a number, null where missing, or \"NaN\", "
                + "\"Infinity\", \"-Infinity\").")
        @Float64(nullable = true)
        List<Double> values) {
}
