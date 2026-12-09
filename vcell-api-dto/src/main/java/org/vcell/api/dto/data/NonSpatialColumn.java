package org.vcell.api.dto.data;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonInclude;
import org.eclipse.microprofile.openapi.annotations.media.Schema;
import org.vcell.api.dto.Float64;

/**
 * One column of a non-spatial table (docs/api-v2-nonspatial-results-design.md §3.1): a data column with its values,
 * or a function column with its expression and no values (NS-1: the client evaluates functions, as the desktop always
 * has).
 */
@JsonInclude(JsonInclude.Include.NON_NULL)   // absent means null (style §2.2 rule 2)
@Schema(description = "One column of a non-spatial table: a data column with one value per row, or a function "
        + "column with its expression (of the data columns only) and no values.")
public record NonSpatialColumn(
        @Schema(required = true, description = "The column's name: 't' (or 'TrialNo' for the histogram form of "
                + "multi-trial stochastic results) first, then the variables and functions.", example = "Ca_cyt")
        String name,
        @Schema(required = true, description = "The name to show for the column.", example = "Ca_cyt")
        String displayName,
        @Schema(required = true, description = "Whether the column carries values or is a function.")
        NonSpatialColumnKind kind,
        @Schema(description = "The parameter a sensitivity column is the sensitivity to; null otherwise.",
                example = "Kf")
        String parameterName,
        @Schema(description = "A function column's expression, in VCell infix syntax, of the data columns only "
                + "(functions of functions are already substituted); null for a data column. A row where the "
                + "expression divides by zero or leaves its domain evaluates to NaN.", example = "(2.0 * Ca_cyt)")
        String expression,
        @Schema(description = "A data column's values, one per row (Float64: a number, or \"NaN\", \"Infinity\", "
                + "\"-Infinity\"); null for a function column.")
        @Float64
        List<Double> values) {
}
