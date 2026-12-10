package org.vcell.api.dto.data;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonInclude;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

/**
 * A region given as ranges of element indexes (the time-series plan's P-2 {@code elements};
 * docs/api-v2-time-series-design.md §3.1): {@code [start, end]} inclusive, of the variable's own array, on the query's
 * mesh. The ranges are a run-length encoding of the caller's index sequence, kept in the caller's order, since sums of
 * floating point numbers depend on it. Only the elements in the variable's own domain count (P-4).
 */
@JsonInclude(JsonInclude.Include.NON_NULL)   // absent means null (style §2.2 rule 2)
@Schema(description = "Elements given as ranges of element indexes of the variable's own array, each [start, end] "
        + "inclusive, in the order given (the order of a sum). Only elements in the variable's own domain are counted.")
public record ElementRanges(
        @Schema(required = true, description = "Always 'elements'.", example = "elements",
                enumeration = {ElementRanges.KIND})
        String kind,
        @Schema(required = true, description = "The ranges, each a pair [start, end] with start <= end.",
                example = "[[0, 99], [200, 249]]")
        List<List<Integer>> ranges) implements RegionSpec {

    /** The discriminator value. */
    public static final String KIND = "elements";

    /** The ranges given. */
    public ElementRanges(List<List<Integer>> ranges) {
        this(KIND, ranges);
    }
}
