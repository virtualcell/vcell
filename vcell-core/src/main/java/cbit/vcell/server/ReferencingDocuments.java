package cbit.vcell.server;

import java.util.Date;
import java.util.List;

import org.vcell.util.document.KeyValue;
import org.vcell.util.document.VersionableType;

/**
 * The saved document versions that use a geometry or a field data, as one flat list: one row per BioModel
 * application that uses it, and one per MathModel (docs/api-v2-database-families-design.md §2.8, §4.1). The desktop's
 * "Models Using Geometry" and field-data references dialogs show it. Over {@code /api/v2} it is every page of
 * {@code GET …/referencing-documents}; on an older server it is RPC's reference graph flattened by the same rule
 * ({@code ReferencingDocumentMapper}), so both give the same rows.
 *
 * @param rows                  newest first
 * @param hasUnlinkedReferences no row, yet rows left by earlier edits still refer to the object, which keep it from
 *                              being deleted until the daily cleanup (today's "internal database references")
 * @param unreadableCount       versions that use the object but the caller cannot read, left out of {@code rows};
 *                              null when the server does not say (RPC, or a caller other than the owner)
 */
public record ReferencingDocuments(List<Row> rows, boolean hasUnlinkedReferences, Integer unreadableCount) {

    public ReferencingDocuments {
        rows = rows == null ? List.of() : List.copyOf(rows);
    }

    /**
     * One document version that uses the object.
     *
     * @param documentType    {@link VersionableType#BioModelMetaData} or {@link VersionableType#MathModelMetaData}
     * @param documentKey     the version's key, which the dialogs open
     * @param applicationName the BioModel application that uses the object; null for a MathModel
     */
    public record Row(VersionableType documentType, KeyValue documentKey, String name, String ownerName, Date savedAt,
                      String applicationName) {
    }
}
