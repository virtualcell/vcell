package org.vcell.api.dto.exports;

import org.eclipse.microprofile.openapi.annotations.media.Schema;

import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonTypeInfo;
import org.eclipse.microprofile.openapi.annotations.media.DiscriminatorMapping;

/**
 * One spatial selection of a table export (exports design §4.2): a discriminated union on {@code kind}. It names only
 * what the exporters read; the server rebuilds the RPC {@code SpatialSelection} against the dataset's mesh. A kind the
 * server does not know reads as {@link UnknownExportSelection} and is refused ({@code 400 unsupported-selection}).
 */
@JsonTypeInfo(use = JsonTypeInfo.Id.NAME, include = JsonTypeInfo.As.EXISTING_PROPERTY, property = "kind",
        visible = true, defaultImpl = UnknownExportSelection.class)
@JsonSubTypes({
        @JsonSubTypes.Type(value = VolumePointSelection.class, name = VolumePointSelection.KIND),
        @JsonSubTypes.Type(value = VolumeCurveSelection.class, name = VolumeCurveSelection.KIND),
        @JsonSubTypes.Type(value = MembranePointSelection.class, name = MembranePointSelection.KIND),
        @JsonSubTypes.Type(value = MembraneCurveSelection.class, name = MembraneCurveSelection.KIND)})
@Schema(description = "A spatial selection: branch on 'kind'.",
        oneOf = {VolumePointSelection.class, VolumeCurveSelection.class, MembranePointSelection.class, MembraneCurveSelection.class},
        discriminatorProperty = "kind",
        discriminatorMapping = {
                @DiscriminatorMapping(value = VolumePointSelection.KIND, schema = VolumePointSelection.class),
                @DiscriminatorMapping(value = VolumeCurveSelection.KIND, schema = VolumeCurveSelection.class),
                @DiscriminatorMapping(value = MembranePointSelection.KIND, schema = MembranePointSelection.class),
                @DiscriminatorMapping(value = MembraneCurveSelection.KIND, schema = MembraneCurveSelection.class)})
public sealed interface ExportSelection
        permits VolumePointSelection, VolumeCurveSelection, MembranePointSelection, MembraneCurveSelection, UnknownExportSelection {

    /** The discriminator. */
    String kind();
}
