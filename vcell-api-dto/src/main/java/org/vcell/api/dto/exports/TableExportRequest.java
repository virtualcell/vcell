package org.vcell.api.dto.exports;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonInclude;
import org.eclipse.microprofile.openapi.annotations.media.Schema;
import org.vcell.api.dto.data.FunctionDefinition;

/** The body of {@code POST /api/v2/data/exports/csv} and {@code …/hdf5} (the tables family, exports design §4.2). */
@JsonInclude(JsonInclude.Include.NON_NULL)
@Schema(description = "A CSV or HDF5 export of one or more simulations.")
public record TableExportRequest(
        @Schema(required = true, description = "The simulations, at least one. The first's first job is the export's own run.")
        List<TableSimulation> simulations,
        @Schema(required = true, description = "The variables exported, at least one: names of the dataset's variables and functions, or of 'functions'.")
        List<String> variables,
        @Schema(required = true, description = "The first time exported, an index into the dataset's times.", minimum = "0")
        int beginTimeIndex,
        @Schema(required = true, description = "The last time exported, an index into the dataset's times, at least beginTimeIndex.", minimum = "0")
        int endTimeIndex,
        @Schema(description = "Functions defined for this export only.")
        List<FunctionDefinition> functions,
        @Schema(required = true) TableDataType dataType,
        @Schema(description = "selections, slice or full; for 'variables' only, absent for 'particles'.")
        ExportGeometry geometry,
        @Schema(required = true, description = "Whether rows and columns are swapped.") boolean switchRowsColumns,
        @Schema(description = "CSV only (required there); absent for HDF5.") CsvLayout layout,
        @Schema(description = "Header text: the model or context name.") String contextName,
        ExportLabels labels) {
}
