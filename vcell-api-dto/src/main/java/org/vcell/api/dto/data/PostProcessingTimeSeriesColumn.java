package org.vcell.api.dto.data;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonInclude;
import org.eclipse.microprofile.openapi.annotations.media.Schema;
import org.vcell.api.dto.Float64;

/** One column of a post-processing time series (§5.2): a variable's values at one pixel, one per time read. */
@JsonInclude(JsonInclude.Include.NON_NULL)   // absent means null (style §2.2 rule 2)
@Schema(description = "A post-processing image variable's values at one pixel, one per time read.")
public record PostProcessingTimeSeriesColumn(
        @Schema(required = true, description = "The image variable.", example = "fluor")
        String variable,
        @Schema(required = true, description = "The pixel index (x fastest, then y, then z).", example = "2520")
        int index,
        @Schema(required = true, description = "The values, one per time read (Float64).")
        @Float64
        List<Double> values) {
}
