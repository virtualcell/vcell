package org.vcell.api.mapping.documents;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.vcell.api.dto.documents.DocumentGeometries;
import org.vcell.api.dto.documents.DocumentGeometry;
import org.vcell.util.ObjectNotFoundException;
import org.vcell.util.document.BioModelChildSummary;
import org.vcell.util.document.BioModelChildSummary.MathType;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.MathModelChildSummary;

/**
 * DB-free round trips of {@link DocumentGeometriesMapper} (docs/api-v2-database-families-design.md §5.1): a
 * document's child summary and geometry keys to the wire, and the wire back to what {@code ModelGeometryOP} answers
 * for the application the user picks.
 */
@Tag("Fast")
public class DocumentGeometriesMapperTest {

    private static final String[] APPS = {"compartmental", "2D slice", "3D spatial"};

    private static BioModelChildSummary bioModel() {
        return new BioModelChildSummary(APPS,
                new MathType[]{MathType.Deterministic, MathType.Deterministic, MathType.Stochastic},
                new String[3], new String[][]{{}, {}, {}}, new String[][]{{}, {}, {}}, new String[0],
                new String[]{BioModelChildSummary.COMPARTMENTAL_GEO_STR, "slice", "cell3d"}, new int[]{0, 2, 3});
    }

    private static Map<String, KeyValue> keys() {
        Map<String, KeyValue> keys = new HashMap<>();
        keys.put("2D slice", new KeyValue("501"));
        keys.put("3D spatial", new KeyValue("502"));
        return keys;
    }

    @Test
    public void aBioModelListsItsSpatialApplicationsInOrder() {
        assertEquals(new DocumentGeometries(List.of(
                        new DocumentGeometry("2D slice", "501", "slice", 2),
                        new DocumentGeometry("3D spatial", "502", "cell3d", 3))),
                DocumentGeometriesMapper.forBioModel(bioModel(), keys()));
    }

    @Test
    public void aBioModelRoundTripsThroughModelGeometryOP() throws Exception {
        DocumentGeometries wire = DocumentGeometriesMapper.forBioModel(bioModel(), keys());
        Map<String, KeyValue> back = new HashMap<>();
        for (DocumentGeometry g : wire.geometries()) {
            back.put(g.applicationName(),
                    DocumentGeometriesMapper.toModelGeometryOPResults(wire, g.applicationName()).getGeometryKey());
        }
        assertEquals(keys(), back);
        assertEquals(wire, DocumentGeometriesMapper.forBioModel(bioModel(), back));
    }

    @Test
    public void aMathModelRoundTrips() throws Exception {
        MathModelChildSummary spatial = new MathModelChildSummary(MathType.Deterministic, "cube", 3,
                new String[0], new String[0], new String[0]);
        DocumentGeometries wire = DocumentGeometriesMapper.forMathModel(spatial, new KeyValue("700"));
        assertEquals(new DocumentGeometries(List.of(new DocumentGeometry(null, "700", "cube", 3))), wire);
        KeyValue key = DocumentGeometriesMapper.toModelGeometryOPResults(wire, null).getGeometryKey();
        assertEquals(new KeyValue("700"), key);
        assertEquals(wire, DocumentGeometriesMapper.forMathModel(spatial, key));

        MathModelChildSummary compartmental = new MathModelChildSummary(MathType.Deterministic,
                BioModelChildSummary.COMPARTMENTAL_GEO_STR, 0, new String[0], new String[0], new String[0]);
        assertEquals(new DocumentGeometries(List.of()), DocumentGeometriesMapper.forMathModel(compartmental, null));
    }

    @Test
    public void aMissingGeometryIsReported() {
        DocumentGeometries wire = DocumentGeometriesMapper.forBioModel(bioModel(), keys());
        assertThrows(ObjectNotFoundException.class, () -> DocumentGeometriesMapper.geometryKeyOf(wire, "compartmental"));
        assertThrows(ObjectNotFoundException.class, () -> DocumentGeometriesMapper.geometryKeyOf(wire, null));
        Map<String, KeyValue> missing = keys();
        missing.remove("3D spatial");
        assertThrows(IllegalArgumentException.class, () -> DocumentGeometriesMapper.forBioModel(bioModel(), missing));
    }
}
