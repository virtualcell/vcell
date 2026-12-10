package org.vcell.api.dto.data;

import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonTypeInfo;
import org.eclipse.microprofile.openapi.annotations.media.DiscriminatorMapping;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

/**
 * The region of a region-statistics query (the time-series plan's P-2; docs/api-v2-time-series-design.md §3.1): a
 * discriminated union on {@code kind}. Only {@link ElementRanges} is built (thin v2); named subdomains and mesh regions
 * are additive later. A {@code kind} the server does not know is read as {@link UnknownRegionSpec} and refused.
 */
@JsonTypeInfo(use = JsonTypeInfo.Id.NAME, include = JsonTypeInfo.As.EXISTING_PROPERTY, property = "kind",
        visible = true, defaultImpl = UnknownRegionSpec.class)
@JsonSubTypes({@JsonSubTypes.Type(value = ElementRanges.class, name = ElementRanges.KIND)})
@Schema(description = "The elements statistics are computed over: branch on 'kind'. Today only 'elements' (ranges "
        + "of element indexes); other kinds may be added.",
        oneOf = {ElementRanges.class},
        discriminatorProperty = "kind",
        discriminatorMapping = {@DiscriminatorMapping(value = ElementRanges.KIND, schema = ElementRanges.class)})
public sealed interface RegionSpec permits ElementRanges, UnknownRegionSpec {

    /** The discriminator. */
    String kind();
}
