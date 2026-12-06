package org.vcell.api.dto.data;

import java.util.List;

import org.eclipse.microprofile.openapi.annotations.media.Schema;

/**
 * One table of a job's non-spatial results, JSON form (docs/api-v2-nonspatial-results-design.md §3.1): column-major,
 * the data columns with their values and the function columns with their expressions, in the results' order (data
 * columns, then function columns). The Arrow form carries the same table: one float64 field per data column, and the
 * column list in the schema metadata ({@code vcell.columns}).
 */
@Schema(description = "One table of a job's non-spatial results: its columns in order (data columns, then function "
        + "columns), each data column with one value per row.")
public record NonSpatialTable(
        @Schema(required = true, description = "Which table this is.")
        NonSpatialTableId table,
        @Schema(required = true, description = "Opaque version of this table; changes whenever it does. Also sent as "
                + "the response's ETag.", example = "51be0f9a2c7d4e18")
        String tableVersion,
        @Schema(required = true, description = "When the results' data file was last modified, in milliseconds since "
                + "1970-01-01T00:00:00Z.", example = "1733500000000")
        long modified,
        @Schema(required = true, description = "The number of rows: the length of every data column's values.",
                example = "101")
        int rowCount,
        @Schema(required = true, description = "The columns, data columns first, in the results' order.")
        List<NonSpatialColumn> columns) {
}
