package org.vcell.api.mapping.documents;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.vcell.api.dto.documents.DocumentKind;
import org.vcell.api.dto.documents.ReferencingDocument;
import org.vcell.api.dto.documents.ReferencingDocumentPage;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.ReferenceQueryResult;
import org.vcell.util.document.Version;
import org.vcell.util.document.VersionableFamily;
import org.vcell.util.document.VersionableRelationship;
import org.vcell.util.document.VersionableType;
import org.vcell.util.document.VersionableTypeVersion;

/**
 * Flattens RPC's reference graph ({@link VersionableFamily}, from {@code findReferences}) to the rows the v2
 * reference lists carry (docs/api-v2-database-families-design.md §2.3, §2.8): one {@link ReferencingDocument} per
 * BioModel application, and one per MathModel, that uses the object. It is the walk both desktop dialogs make
 * today ({@code DatabaseWindowManager.findModelsUsingSelectedGeometry}, {@code
 * FieldDataWindowManager.findReferencingModels}), in one place, so the server and the desktop's RPC fallback
 * (design §4.1) build the same list.
 *
 * <p>The walk: a top-level dependant (a BioModel or MathModel version) links an application (BioModel) or its math
 * description (MathModel); that link uses the object when it is of the queried type itself (a MathModel's math
 * description, for field data) or links one directly (an application's or math description's geometry; an
 * application's math description, for field data).
 */
public final class ReferencingDocumentMapper {

    /** Newest first (design §2.2), then by document id descending, then application name. */
    public static final Comparator<ReferencingDocument> NEWEST_FIRST = Comparator
            .comparing(ReferencingDocument::savedAt, Comparator.nullsLast(Comparator.<OffsetDateTime>reverseOrder()))
            .thenComparing(d -> numericKey(d.documentId()), Comparator.nullsLast(Comparator.<BigDecimal>reverseOrder()))
            .thenComparing(ReferencingDocument::applicationName, Comparator.nullsFirst(Comparator.naturalOrder()));

    private ReferencingDocumentMapper() {
    }

    // ------------------------------------------------------------------ domain to wire

    /**
     * Domain to wire: RPC's answer as one page of every row, for the desktop's fallback. {@code unreadableCount} is
     * null (RPC refuses the whole call when a version is unreadable) and there is no next page.
     *
     * @param result    RPC's answer; null when no math description uses the field data
     * @param fieldData true for a field-data query, whose graph starts at a math description that uses it
     */
    public static ReferencingDocumentPage toPage(ReferenceQueryResult result, boolean fieldData) {
        VersionableFamily family = result == null ? null : result.getVersionableFamily();
        List<ReferencingDocument> rows = toDto(family);
        return new ReferencingDocumentPage(rows, null, hasUnlinkedReferences(family, rows, fieldData), null);
    }

    /**
     * Domain to wire: one page of the server's reference list (design §2.8).
     *
     * @param hasUnlinkedReferences null when the caller is not given it (not the owner or an administrator)
     * @param unreadableCount       null when the caller is not given it
     */
    public static ReferencingDocumentPage page(List<ReferencingDocument> items, String nextCursor,
                                               Boolean hasUnlinkedReferences, Integer unreadableCount) {
        return new ReferencingDocumentPage(List.copyOf(items), nextCursor, hasUnlinkedReferences, unreadableCount);
    }

    /** Domain to wire: the rows of a reference graph, unique, newest first. Null or no dependants is no row. */
    public static List<ReferencingDocument> toDto(VersionableFamily family) {
        if (family == null || !family.bDependants()) {
            return List.of();
        }
        VersionableType targetType = family.getTarget().getVType();
        VersionableRelationship[] rels = family.getDependantRelationships();
        Map<List<Object>, ReferencingDocument> rows = new LinkedHashMap<>();
        for (VersionableRelationship link : rels) {
            VersionableTypeVersion top = link.from();
            VersionableTypeVersion child = link.to();
            boolean bioModel = top.getVType().equals(VersionableType.BioModelMetaData);
            boolean mathModel = top.getVType().equals(VersionableType.MathModelMetaData);
            if (!bioModel && !mathModel) {
                continue;
            }
            VersionableType childType = bioModel ? VersionableType.SimulationContext : VersionableType.MathDescription;
            if (!child.getVType().equals(childType) || !uses(child, targetType, rels)) {
                continue;
            }
            ReferencingDocument row = toDto(top, bioModel ? child.getVersion().getName() : null);
            rows.putIfAbsent(Arrays.asList(row.kind(), row.documentId(), row.applicationName()), row);
        }
        List<ReferencingDocument> list = new ArrayList<>(rows.values());
        list.sort(NEWEST_FIRST);
        return List.copyOf(list);
    }

    /**
     * Today's "internal database references from previously linked models" (design §2.8): no row, yet something
     * still uses the object, so it cannot be deleted until the daily cleanup. For a geometry that is a dependant
     * linked from no document; for field data, also a math description that uses it with nothing linking it.
     */
    public static boolean hasUnlinkedReferences(VersionableFamily family, List<ReferencingDocument> rows,
                                                boolean fieldData) {
        if (family == null || !rows.isEmpty()) {
            return false;
        }
        return family.bDependants() || fieldData;
    }

    /** Domain to wire: one row for a top-level document version. */
    static ReferencingDocument toDto(VersionableTypeVersion top, String applicationName) {
        Version v = top.getVersion();
        return toDto(kindOf(top.getVType()), v.getVersionKey(), v.getName(),
                v.getOwner() == null ? null : v.getOwner().getName(), v.getDate(), applicationName);
    }

    /**
     * Domain to wire: one row from its parts, as the server's flattened query reads them (design §2.8). The same
     * conversions as for a walk's row: the key as text, the version date in UTC.
     *
     * @param savedAt the version date, as {@link Version#getDate()} gives it
     */
    public static ReferencingDocument toDto(DocumentKind kind, KeyValue documentKey, String name, String ownerName,
                                            java.util.Date savedAt, String applicationName) {
        return new ReferencingDocument(kind,
                documentKey == null ? null : documentKey.toString(),
                name,
                ownerName,
                savedAt == null ? null : savedAt.toInstant().atOffset(ZoneOffset.UTC),
                applicationName);
    }

    /** Domain to wire: the kind of a top-level document type. */
    public static DocumentKind kindOf(VersionableType type) {
        if (VersionableType.BioModelMetaData.equals(type)) {
            return DocumentKind.BIOMODEL;
        }
        if (VersionableType.MathModelMetaData.equals(type)) {
            return DocumentKind.MATHMODEL;
        }
        throw new IllegalArgumentException("not a BioModel or MathModel: " + type);
    }

    // ------------------------------------------------------------------ wire to domain

    /**
     * Wire to domain: the type of document a row names, which the dialogs open.
     *
     * @throws IllegalArgumentException for a kind this client does not know: it cannot open it
     */
    public static VersionableType typeOf(DocumentKind kind) {
        if (kind == DocumentKind.BIOMODEL) {
            return VersionableType.BioModelMetaData;
        }
        if (kind == DocumentKind.MATHMODEL) {
            return VersionableType.MathModelMetaData;
        }
        throw new IllegalArgumentException("a document kind this client does not know");
    }

    /** Wire to domain: the key of the version a row names, which the dialogs open. */
    public static KeyValue documentKey(ReferencingDocument row) {
        return new KeyValue(row.documentId());
    }

    // ------------------------------------------------------------------ internals

    /** Whether the application or math description {@code child} uses an object of {@code targetType}. */
    private static boolean uses(VersionableTypeVersion child, VersionableType targetType,
                                VersionableRelationship[] rels) {
        if (child.getVType().equals(targetType)) {
            return true;
        }
        for (VersionableRelationship r : rels) {
            if (r.from() == child && r.to().getVType().equals(targetType)) {
                return true;
            }
        }
        return false;
    }

    private static BigDecimal numericKey(String id) {
        if (id == null) {
            return null;
        }
        try {
            return new BigDecimal(id);
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
