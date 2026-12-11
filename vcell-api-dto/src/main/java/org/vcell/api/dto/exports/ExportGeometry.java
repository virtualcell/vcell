package org.vcell.api.dto.exports;

import org.eclipse.microprofile.openapi.annotations.media.Schema;

import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonTypeInfo;
import org.eclipse.microprofile.openapi.annotations.media.DiscriminatorMapping;

/**
 * What part of the geometry an export reads (exports design §4.2): selections, one slice, or the full geometry; a
 * discriminated union on {@code kind}. Which kinds a format takes is in §4.8; others are {@code 400 invalid-options}.
 */
@JsonTypeInfo(use = JsonTypeInfo.Id.NAME, include = JsonTypeInfo.As.EXISTING_PROPERTY, property = "kind",
        visible = true, defaultImpl = UnknownExportGeometry.class)
@JsonSubTypes({
        @JsonSubTypes.Type(value = ExportSelections.class, name = ExportSelections.KIND),
        @JsonSubTypes.Type(value = ExportSlice.class, name = ExportSlice.KIND),
        @JsonSubTypes.Type(value = ExportFull.class, name = ExportFull.KIND)})
@Schema(description = "What part of the geometry is exported: branch on 'kind'.",
        oneOf = {ExportSelections.class, ExportSlice.class, ExportFull.class},
        discriminatorProperty = "kind",
        discriminatorMapping = {
                @DiscriminatorMapping(value = ExportSelections.KIND, schema = ExportSelections.class),
                @DiscriminatorMapping(value = ExportSlice.KIND, schema = ExportSlice.class),
                @DiscriminatorMapping(value = ExportFull.KIND, schema = ExportFull.class)})
public sealed interface ExportGeometry permits ExportSelections, ExportSlice, ExportFull, UnknownExportGeometry {

    /** The discriminator. */
    String kind();
}
