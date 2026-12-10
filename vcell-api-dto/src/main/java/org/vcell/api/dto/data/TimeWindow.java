package org.vcell.api.dto.data;

import com.fasterxml.jackson.annotation.JsonInclude;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

/**
 * The saved times a time-series query reads (docs/api-v2-time-series-design.md §3.1): indexes into the dataset's
 * {@code info.times} (FM-4: a time is an index, never a double), from {@code fromTimeIndex} to {@code toTimeIndex}
 * inclusive, every {@code every}-th one.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)   // absent means null (style §2.2 rule 2)
@Schema(description = "The saved times to read: indexes into the dataset's info.times, from fromTimeIndex to "
        + "toTimeIndex inclusive, every 'every'-th one (fromTimeIndex, fromTimeIndex + every, ... up to toTimeIndex).")
public record TimeWindow(
        @Schema(required = true, description = "The first saved time, an index into info.times.", minimum = "0",
                example = "0")
        Integer fromTimeIndex,
        @Schema(required = true, description = "The last saved time that may be read, inclusive, at or after "
                + "fromTimeIndex.", minimum = "0", example = "100")
        Integer toTimeIndex,
        @Schema(description = "Read every every-th saved time from fromTimeIndex; 1 (the default) for all.",
                minimum = "1", example = "1")
        Integer every) {
}
