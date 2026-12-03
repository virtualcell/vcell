package org.vcell.api.mapping.documents;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.vcell.api.dto.documents.DocumentKind;
import org.vcell.api.dto.documents.ReferencingDocument;
import org.vcell.api.dto.documents.ReferencingDocumentPage;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.ReferenceQueryResult;
import org.vcell.util.document.User;
import org.vcell.util.document.Version;
import org.vcell.util.document.VersionFlag;
import org.vcell.util.document.VersionableFamily;
import org.vcell.util.document.VersionableRelationship;
import org.vcell.util.document.VersionableType;
import org.vcell.util.document.VersionableTypeVersion;

/**
 * DB-free tests of {@link ReferencingDocumentMapper} (docs/api-v2-database-families-design.md §5.1): the rows equal
 * what each desktop dialog builds from the same RPC graph today (the dialogs' loops are copied below as the
 * reference), unique and newest first; unlinked references as the dialogs report them; and the rows back to what the
 * dialogs open.
 */
@Tag("Fast")
public class ReferencingDocumentMapperTest {

    private static final User OWNER = new User("jdoe", new KeyValue("101"));
    private static final User OTHER = new User("asmith", new KeyValue("102"));

    private static VersionableTypeVersion vtv(VersionableType type, String key, String name, User owner, String date) {
        return new VersionableTypeVersion(type, new Version(new KeyValue(key), name, owner, null, null, null,
                date == null ? null : Date.from(Instant.parse(date)), VersionFlag.Current, null));
    }

    private static void link(VersionableFamily f, VersionableTypeVersion from, VersionableTypeVersion to) {
        f.addDependantRelationship(new VersionableRelationship(from, to));
    }

    /**
     * A geometry used by: BioModel B1 through two applications (one also through its math) and, only through its
     * math, a third, an older BioModel B0, a MathModel M1 of another owner through its math, and an application no
     * document links any more.
     */
    private static VersionableFamily geometryFamily() {
        VersionableTypeVersion geo = vtv(VersionableType.Geometry, "500", "cell3d", OWNER, "2026-01-01T00:00:00Z");
        VersionableFamily f = new VersionableFamily(geo);
        VersionableTypeVersion b1 = vtv(VersionableType.BioModelMetaData, "210", "Calcium wave", OWNER, "2026-03-01T12:00:00Z");
        VersionableTypeVersion b0 = vtv(VersionableType.BioModelMetaData, "200", "Calcium wave", OWNER, "2026-02-01T12:00:00Z");
        VersionableTypeVersion app1 = vtv(VersionableType.SimulationContext, "211", "3D spatial", OWNER, null);
        VersionableTypeVersion app2 = vtv(VersionableType.SimulationContext, "212", "2D slice", OWNER, null);
        VersionableTypeVersion app0 = vtv(VersionableType.SimulationContext, "201", "old app", OWNER, null);
        VersionableTypeVersion math1 = vtv(VersionableType.MathDescription, "213", "math1", OWNER, null);
        VersionableTypeVersion m1 = vtv(VersionableType.MathModelMetaData, "300", "Diffusion", OTHER, "2026-04-01T08:30:00Z");
        VersionableTypeVersion mmath = vtv(VersionableType.MathDescription, "301", "mmath", OTHER, null);
        VersionableTypeVersion orphan = vtv(VersionableType.SimulationContext, "400", "orphan", OWNER, null);
        // an application that reaches the geometry only through its math: the dialog does not list it
        VersionableTypeVersion app3 = vtv(VersionableType.SimulationContext, "214", "indirect", OWNER, null);
        VersionableTypeVersion math3 = vtv(VersionableType.MathDescription, "215", "math3", OWNER, null);
        link(f, app3, math3);
        link(f, math3, geo);
        link(f, b1, app3);
        link(f, app1, geo);
        link(f, app1, math1);
        link(f, math1, geo);
        link(f, app2, geo);
        link(f, app0, geo);
        link(f, mmath, geo);
        link(f, orphan, geo);
        link(f, b1, app1);
        link(f, b1, app2);
        link(f, b0, app0);
        link(f, m1, mmath);
        return f;
    }

    /** Field data used by math descriptions of BioModel B2's application and of MathModel M2. */
    private static VersionableFamily fieldDataFamily() {
        VersionableTypeVersion md = vtv(VersionableType.MathDescription, "600", "fd math", OWNER, null);
        VersionableFamily f = new VersionableFamily(md);
        VersionableTypeVersion b2 = vtv(VersionableType.BioModelMetaData, "610", "Imaging", OWNER, "2026-05-01T00:00:00Z");
        VersionableTypeVersion app = vtv(VersionableType.SimulationContext, "611", "from image", OWNER, null);
        VersionableTypeVersion m2 = vtv(VersionableType.MathModelMetaData, "620", "Image math", OWNER, "2026-05-02T00:00:00Z");
        link(f, app, md);
        link(f, b2, app);
        link(f, m2, md);
        return f;
    }

    // ------------------------------------------------------------------ domain -> wire

    @Test
    public void geometryRowsAreUniqueAndNewestFirst() {
        List<ReferencingDocument> rows = ReferencingDocumentMapper.toDto(geometryFamily());
        assertEquals(List.of(
                new ReferencingDocument(DocumentKind.MATHMODEL, "300", "Diffusion", "asmith",
                        Instant.parse("2026-04-01T08:30:00Z").atOffset(java.time.ZoneOffset.UTC), null),
                new ReferencingDocument(DocumentKind.BIOMODEL, "210", "Calcium wave", "jdoe",
                        Instant.parse("2026-03-01T12:00:00Z").atOffset(java.time.ZoneOffset.UTC), "2D slice"),
                new ReferencingDocument(DocumentKind.BIOMODEL, "210", "Calcium wave", "jdoe",
                        Instant.parse("2026-03-01T12:00:00Z").atOffset(java.time.ZoneOffset.UTC), "3D spatial"),
                new ReferencingDocument(DocumentKind.BIOMODEL, "200", "Calcium wave", "jdoe",
                        Instant.parse("2026-02-01T12:00:00Z").atOffset(java.time.ZoneOffset.UTC), "old app")),
                rows);
    }

    @Test
    public void geometryRowsAreWhatTheGeometryDialogLists() {
        VersionableFamily f = geometryFamily();
        assertEquals(geometryDialog(f), asDialogStrings(ReferencingDocumentMapper.toDto(f)));
    }

    @Test
    public void fieldDataRowsAreWhatTheFieldDataDialogLists() {
        VersionableFamily f = fieldDataFamily();
        List<ReferencingDocument> rows = ReferencingDocumentMapper.toDto(f);
        assertEquals(2, rows.size());
        assertEquals(DocumentKind.MATHMODEL, rows.get(0).kind());
        assertNull(rows.get(0).applicationName());
        assertEquals("from image", rows.get(1).applicationName());
        assertEquals(fieldDataDialog(f), asFieldDataStrings(rows));
    }

    @Test
    public void unlinkedReferencesAreReportedAsTheDialogsDo() {
        // geometry: only a dependant no document links (dialog: "internal database references")
        VersionableTypeVersion geo = vtv(VersionableType.Geometry, "500", "g", OWNER, null);
        VersionableFamily orphaned = new VersionableFamily(geo);
        link(orphaned, vtv(VersionableType.SimulationContext, "400", "orphan", OWNER, null), geo);
        ReferencingDocumentPage page = ReferencingDocumentMapper.toPage(new ReferenceQueryResult(orphaned), false);
        assertTrue(page.items().isEmpty());
        assertTrue(page.hasUnlinkedReferences());

        // geometry: nothing uses it
        page = ReferencingDocumentMapper.toPage(new ReferenceQueryResult(new VersionableFamily(geo)), false);
        assertTrue(page.items().isEmpty());
        assertFalse(page.hasUnlinkedReferences());

        // field data: a math description uses it, and nothing links that math description
        VersionableTypeVersion md = vtv(VersionableType.MathDescription, "600", "m", OWNER, null);
        page = ReferencingDocumentMapper.toPage(new ReferenceQueryResult(new VersionableFamily(md)), true);
        assertTrue(page.hasUnlinkedReferences());

        // field data: no math description uses it (RPC answers null)
        page = ReferencingDocumentMapper.toPage(null, true);
        assertTrue(page.items().isEmpty());
        assertFalse(page.hasUnlinkedReferences());

        // documents found: the dialogs list them and say nothing of unlinked rows
        page = ReferencingDocumentMapper.toPage(new ReferenceQueryResult(geometryFamily()), false);
        assertEquals(4, page.items().size());
        assertFalse(page.hasUnlinkedReferences());
        assertNull(page.nextCursor());
        assertNull(page.unreadableCount(), "RPC refuses the whole call when a version is unreadable");
    }

    // ------------------------------------------------------------------ wire -> domain

    @Test
    public void rowsMapBackToTheDocumentsTheDialogsOpen() {
        VersionableFamily f = geometryFamily();
        Set<String> expected = new TreeSet<>();
        for (VersionableTypeVersion v : f.getUniqueDependants()) {
            if (v.getVType().getIsTopLevel() && !v.getVType().equals(VersionableType.Geometry)) {
                expected.add(v.getVType().getTypeName() + ":" + v.getVersion().getVersionKey());
            }
        }
        Set<String> back = new TreeSet<>();
        for (ReferencingDocument row : ReferencingDocumentMapper.toDto(f)) {
            back.add(ReferencingDocumentMapper.typeOf(row.kind()).getTypeName() + ":"
                    + ReferencingDocumentMapper.documentKey(row));
        }
        assertEquals(expected, back);
    }

    @Test
    public void everyKindRoundTrips() {
        for (DocumentKind k : DocumentKind.values()) {
            if (k != DocumentKind.UNKNOWN) {
                assertEquals(k, ReferencingDocumentMapper.kindOf(ReferencingDocumentMapper.typeOf(k)), k.value());
            }
        }
        assertThrows(IllegalArgumentException.class, () -> ReferencingDocumentMapper.typeOf(DocumentKind.UNKNOWN));
        assertThrows(IllegalArgumentException.class, () -> ReferencingDocumentMapper.kindOf(VersionableType.Geometry));
    }

    // ------------------------------------------------------------------ the dialogs' walks, as they are today

    /** {@code DatabaseWindowManager.findModelsUsingSelectedGeometry}: the list entries (kind, name, date, app). */
    private static Set<String> geometryDialog(VersionableFamily family) {
        Set<String> choices = new TreeSet<>();
        VersionableTypeVersion[] dependants = family.getUniqueDependants();
        VersionableRelationship[] vrArr2 = family.getDependantRelationships();
        for (VersionableTypeVersion dep : dependants) {
            boolean isBioModel = dep.getVType().equals(VersionableType.BioModelMetaData);
            boolean isTop = isBioModel || dep.getVType().equals(VersionableType.MathModelMetaData);
            if (!isTop) {
                continue;
            }
            for (VersionableRelationship j : vrArr2) {
                if (j.from() == dep && j.to().getVType().equals(
                        isBioModel ? VersionableType.SimulationContext : VersionableType.MathDescription)) {
                    for (VersionableRelationship k : vrArr2) {
                        if (k.from() == j.to() && k.to().getVType().equals(VersionableType.Geometry)) {
                            choices.add((isBioModel ? "BioModel" : "MathModel") + "|" + dep.getVersion().getVersionKey()
                                    + "|" + dep.getVersion().getName() + "|" + dep.getVersion().getDate().getTime()
                                    + "|" + (isBioModel ? k.from().getVersion().getName() : ""));
                        }
                    }
                }
            }
        }
        return choices;
    }

    private static Set<String> asDialogStrings(List<ReferencingDocument> rows) {
        Set<String> s = new TreeSet<>();
        for (ReferencingDocument r : rows) {
            s.add((r.kind() == DocumentKind.BIOMODEL ? "BioModel" : "MathModel") + "|" + r.documentId() + "|" + r.name()
                    + "|" + r.savedAt().toInstant().toEpochMilli() + "|"
                    + (r.applicationName() == null ? "" : r.applicationName()));
        }
        return s;
    }

    /**
     * {@code FieldDataWindowManager.findReferencingModels}: (name, type, application, key) per entry. The dialog keys
     * its table by document, so it shows one application per BioModel; the v2 list has one row per application.
     */
    private static Set<String> fieldDataDialog(VersionableFamily family) {
        Set<String> choices = new TreeSet<>();
        VersionableType bioModelType = VersionableType.BioModelMetaData;
        VersionableType mathModelType = VersionableType.MathModelMetaData;
        VersionableTypeVersion[] dependants = family.getUniqueDependants();
        VersionableRelationship[] vrArr2 = family.getDependantRelationships();
        for (VersionableTypeVersion dep : dependants) {
            boolean isBioModel = dep.getVType().equals(bioModelType);
            boolean isTop = isBioModel || dep.getVType().equals(mathModelType);
            if (!isTop) {
                continue;
            }
            for (int j = 0; j < vrArr2.length; j++) {
                if (vrArr2[j].from() == dep && vrArr2[j].to().getVType().equals(
                        isBioModel ? VersionableType.SimulationContext : VersionableType.MathDescription)) {
                    for (int k = 0; k < vrArr2.length; k++) {
                        boolean bAdd = k == j && vrArr2[k].from().getVType().equals(mathModelType);
                        if (vrArr2[k].from() == vrArr2[j].to()
                                && vrArr2[k].to().getVType().equals(VersionableType.MathDescription)) {
                            bAdd = true;
                        }
                        if (bAdd) {
                            choices.add(dep.getVersion().getName() + "|"
                                    + (isBioModel ? bioModelType.getTypeName() : mathModelType.getTypeName()) + "|"
                                    + (isBioModel ? vrArr2[k].from().getVersion().getName() : "") + "|"
                                    + dep.getVersion().getVersionKey());
                        }
                    }
                }
            }
        }
        return choices;
    }

    private static Set<String> asFieldDataStrings(List<ReferencingDocument> rows) {
        List<String> list = new ArrayList<>();
        for (ReferencingDocument r : rows) {
            VersionableType type = ReferencingDocumentMapper.typeOf(r.kind());
            list.add(r.name() + "|" + type.getTypeName() + "|"
                    + (r.applicationName() == null ? "" : r.applicationName()) + "|" + r.documentId());
        }
        return new TreeSet<>(list);
    }
}
