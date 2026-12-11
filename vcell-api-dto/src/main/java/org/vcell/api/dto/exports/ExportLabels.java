package org.vcell.api.dto.exports;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonInclude;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

/**
 * Labels of an export, for display only (the RPC's {@code HumanReadableExportData}): copied into the job and the
 * desktop's local export history; never read to produce the output.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
@Schema(description = "Labels for display only: the model, application and simulation names, the application type, "
        + "the scan's parameter values, and whether the results are non-spatial. Never read to produce the export.")
public record ExportLabels(
        String bioModelName,
        String applicationName,
        String simulationName,
        String applicationType,
        List<String> scanParameterValues,
        @Schema(required = true) boolean nonSpatial) {
}
