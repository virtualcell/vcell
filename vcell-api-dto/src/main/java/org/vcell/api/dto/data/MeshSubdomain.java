package org.vcell.api.dto.data;

import com.fasterxml.jackson.annotation.JsonInclude;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

/**
 * One subdomain of the math a mesh's results were computed on, as the results name it (the {@code .subdomains}
 * file; docs/api-v2-field-values-mesh-design.md §2.2): a compartment with its handle, or a membrane with the two
 * compartments it separates.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)   // absent means null (style §2.2 rule 2)
@Schema(description = "A subdomain of the simulation's math: a compartment (with its handle) or a membrane (with "
        + "the compartments inside and outside it).")
public record MeshSubdomain(
        @Schema(required = true, description = "The subdomain's name, as variables name their domain.",
                example = "cyt")
        String name,
        @Schema(description = "Compartments only: the handle VCell's math gives it; null for a membrane.",
                example = "1")
        Integer handle,
        @Schema(description = "Membranes only: the compartment inside it; null for a compartment.", example = "cyt")
        String insideSubdomain,
        @Schema(description = "Membranes only: the compartment outside it; null for a compartment.", example = "ec")
        String outsideSubdomain) {
}
