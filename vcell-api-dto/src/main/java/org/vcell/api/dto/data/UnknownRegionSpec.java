package org.vcell.api.dto.data;

import org.eclipse.microprofile.openapi.annotations.media.Schema;

/**
 * A {@link RegionSpec} whose {@code kind} this side does not know (style §2.2 rule 1, the union form): the server
 * refuses it ({@code 400 invalid-value}); never sent.
 */
@Schema(hidden = true)
public record UnknownRegionSpec(String kind) implements RegionSpec {
}
