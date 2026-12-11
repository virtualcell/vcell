package org.vcell.api.dto.data;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonInclude;
import org.eclipse.microprofile.openapi.annotations.media.Schema;
import org.vcell.api.dto.Float64;

/**
 * The values of one variable at one saved time, JSON form (docs/api-v2-field-values-mesh-design.md §2.2; the Arrow
 * form carries the same data). One value per element of the variable's kind, in element index order: volume
 * elements for a volume variable, membrane elements for a membrane variable, regions for a region variable. With a
 * {@code subdomain}, only that subdomain's elements, in ascending element index.
 *
 * <p>A value is {@code null} where it is missing: outside the variable's domain (FM-5) or where the stored results
 * hold no value (the Chombo solver's sentinel, FM-8). NaN and ±Infinity are the strings {@code "NaN"},
 * {@code "Infinity"} and {@code "-Infinity"} (style §2.3).
 *
 * <p>{@link #kind} is the kind of the values produced, not the kind the variable declares in {@code info} (#2429;
 * contract-defaults CD-10, kept by the lead architect 2026-12-10, documented in the schema).
 */
@JsonInclude(JsonInclude.Include.NON_NULL)   // absent means null (style §2.2 rule 2)
@Schema(description = "The values of one variable at one saved time: one value per element of the variable's "
        + "kind (volume elements, membrane elements, or regions), in element index order, or the point's single "
        + "value for a point variable (a point object's position), or only one subdomain's "
        + "elements in ascending element index. A value is null where it is missing (outside the variable's "
        + "domain, or no value stored); NaN and infinities are the strings \"NaN\", \"Infinity\", \"-Infinity\".")
public record FieldValues(
        @Schema(required = true, description = "The variable's name.", example = "Ca_cyt")
        String variable,
        @Schema(required = true, description = "The kind of the values this answer carries, which says what they are "
                + "indexed by: place the values by this kind, not by the kind the dataset's info declares for the "
                + "variable. The two can differ (a function whose evaluation gives values of another kind than its "
                + "declared one); info keeps the declared kind. The Arrow form carries the same in vcell.kind.")
        VariableKind kind,
        @Schema(description = "The subdomain or membrane the variable is defined on; null when it is defined "
                + "everywhere.", example = "cyt")
        String domain,
        @Schema(required = true, description = "The saved time, an index into the dataset's times.", example = "3")
        int timeIndex,
        @Schema(required = true, description = "The saved time itself, in seconds.", example = "0.3")
        double time,
        @Schema(required = true, description = "The mesh the values are indexed by.", example = "0")
        String meshId,
        @Schema(description = "The subdomain the values were restricted to; null for the whole mesh.",
                example = "cyt")
        String subdomain,
        @Schema(required = true, description = "Opaque version of these values; changes whenever they do. Also "
                + "sent as the response's ETag.", example = "51be0f9a2c7d4e18")
        String valuesVersion,
        @Schema(required = true, description = "The values (Float64: a number, null where missing, or \"NaN\", "
                + "\"Infinity\", \"-Infinity\"). Missing means outside the variable's domain, or a solver's "
                + "no-value. On Chombo results a function's NaN is always sent as missing: Chombo cannot tell a "
                + "value outside the domain from a NaN the expression produces inside it (0/0), so both are null "
                + "here and cleared validity bits in Arrow.")
        @Float64(nullable = true)
        List<Double> values) {
}
