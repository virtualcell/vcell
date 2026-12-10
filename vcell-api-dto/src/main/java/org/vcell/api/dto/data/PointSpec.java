package org.vcell.api.dto.data;

import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonTypeInfo;
import org.eclipse.microprofile.openapi.annotations.media.DiscriminatorMapping;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

/**
 * The points of a time series (the time-series plan's P-1; docs/api-v2-time-series-design.md §3.1): a discriminated
 * union on {@code kind} (style §1.3). Only {@link IndexPoints} is built (thin v2); coordinates and lines are additive
 * later. A {@code kind} the server does not know is read as {@link UnknownPointSpec} and refused.
 */
@JsonTypeInfo(use = JsonTypeInfo.Id.NAME, include = JsonTypeInfo.As.EXISTING_PROPERTY, property = "kind",
        visible = true, defaultImpl = UnknownPointSpec.class)
@JsonSubTypes({@JsonSubTypes.Type(value = IndexPoints.class, name = IndexPoints.KIND)})
@Schema(description = "Where a time series is read: branch on 'kind'. Today only 'indices' (element indexes of the "
        + "variable's own array); other kinds may be added.",
        oneOf = {IndexPoints.class},
        discriminatorProperty = "kind",
        discriminatorMapping = {@DiscriminatorMapping(value = IndexPoints.KIND, schema = IndexPoints.class)})
public sealed interface PointSpec permits IndexPoints, UnknownPointSpec {

    /** The discriminator. */
    String kind();
}
