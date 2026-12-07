package org.vcell.api.dto.data;

import com.fasterxml.jackson.annotation.JsonInclude;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

/**
 * One variable of a dataset's VTU meshes (docs/api-v2-3d-viewer-data-design.md §5): one to one with the desktop's
 * {@code VtuVarInfo}. A {@code (name, domain)} pair names it in {@code vtu/field-values}.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)   // absent means null (style §2.2 rule 2)
@Schema(description = "One variable of a dataset's VTU meshes, named in vtu/field-values by its name and domain.")
public record VtuVariable(
        @Schema(required = true, description = "The variable's name.", example = "C_cyt")
        String name,
        @Schema(description = "The name to show for it.", example = "(subdomain1)  C_cyt")
        String displayName,
        @Schema(description = "The VTU domain whose mesh carries its values.", example = "subdomain1")
        String domain,
        @Schema(description = "The kind of domain it lives on; null when the results do not say.")
        VtuDomainKind domainKind,
        @Schema(description = "Where its values sit in the VTU mesh.")
        VtuLocation location,
        @Schema(description = "For a function stored with the results, its expression; null for a variable. "
                + "Informational: the server evaluates it, a client never sends it back.", example = "C_cyt + 1")
        String expression,
        @Schema(required = true, description = "True for a quantity of the mesh itself (an element's index or "
                + "level), false for a simulation variable or function.")
        boolean meshVariable) {
}
