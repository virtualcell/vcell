package org.vcell.api.dto.data;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonInclude;
import org.eclipse.microprofile.openapi.annotations.media.Schema;
import org.vcell.api.dto.Float64;

/** One statistic channel of a job's post-processing results and its value at each post-processing time (§5.2). */
@JsonInclude(JsonInclude.Include.NON_NULL)   // absent means null (style §2.2 rule 2)
@Schema(description = "One statistic channel of the post-processing results, with its value at each post-processing "
        + "time.")
public record PostProcessingStatistic(
        @Schema(required = true, description = "The statistic's name.", example = "Ca_cyt_average")
        String name,
        @Schema(description = "Its unit as stored (may be empty); null when none is stored.", example = "uM")
        String unit,
        @Schema(required = true, description = "Its value at each post-processing time, in the order of times "
                + "(Float64: a number, or \"NaN\", \"Infinity\", \"-Infinity\").")
        @Float64
        List<Double> values) {
}
