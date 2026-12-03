package org.vcell.api.mapping.documents;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import org.vcell.api.dto.documents.DocumentGeometries;
import org.vcell.api.dto.documents.DocumentGeometry;
import org.vcell.util.ObjectNotFoundException;
import org.vcell.util.document.BioModelChildSummary;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.MathModelChildSummary;

import cbit.vcell.numericstest.ModelGeometryOPResults;

/**
 * Maps the spatial geometries of a document version between the wire ({@link DocumentGeometries}) and what the
 * desktop has today: the child summary of the document (application names, geometry names and dimensions) and the
 * geometry key the testing framework's {@code ModelGeometryOP} returns for one application
 * (docs/api-v2-database-families-design.md §1.6, §2.3, §4.1).
 *
 * <p>Only spatial geometries (dimension 1 to 3) are listed, because the desktop picks only those
 * ({@code ClientRequestManager.getGeometryFromDocumentSelection}); a compartmental application is left out.
 */
public final class DocumentGeometriesMapper {

    private DocumentGeometriesMapper() {
    }

    // ------------------------------------------------------------------ domain to wire

    /**
     * Domain to wire: a BioModel version's spatial applications, in the summary's order.
     *
     * @param geometryKeys the geometry key of each spatial application, by application name
     * @throws IllegalArgumentException if a spatial application has no geometry key
     */
    public static DocumentGeometries forBioModel(BioModelChildSummary summary, Map<String, KeyValue> geometryKeys) {
        List<DocumentGeometry> list = new ArrayList<>();
        String[] apps = summary == null ? null : summary.getSimulationContextNames();
        if (apps != null) {
            String[] names = summary.getGeometryNames();
            int[] dims = summary.getGeometryDimensions();
            for (int i = 0; i < apps.length; i++) {
                if (dims[i] > 0) {
                    KeyValue key = geometryKeys == null ? null : geometryKeys.get(apps[i]);
                    if (key == null) {
                        throw new IllegalArgumentException("no geometry key for application '" + apps[i] + "'");
                    }
                    list.add(new DocumentGeometry(apps[i], key.toString(), names[i], dims[i]));
                }
            }
        }
        return new DocumentGeometries(List.copyOf(list));
    }

    /** One application's (or a MathModel's, {@code applicationName} null) geometry, as the server reads its links. */
    public record GeometryLink(String applicationName, KeyValue geometryKey, String geometryName, int dimension) {
    }

    /**
     * Domain to wire from a version's links alone, when it has no usable stored child summary: the spatial ones
     * (dimension 1 to 3), by application name.
     */
    public static DocumentGeometries fromLinks(List<GeometryLink> links) {
        List<DocumentGeometry> list = new ArrayList<>();
        links.stream()
                .filter(l -> l.dimension() > 0)
                .sorted(Comparator.comparing(GeometryLink::applicationName, Comparator.nullsFirst(Comparator.naturalOrder())))
                .forEach(l -> list.add(new DocumentGeometry(l.applicationName(), l.geometryKey().toString(),
                        l.geometryName(), l.dimension())));
        return new DocumentGeometries(List.copyOf(list));
    }

    /** Domain to wire: a MathModel version's geometry, or no entry when it is not spatial. */
    public static DocumentGeometries forMathModel(MathModelChildSummary summary, KeyValue geometryKey) {
        if (summary == null || summary.getGeometryDimension() <= 0) {
            return new DocumentGeometries(List.of());
        }
        if (geometryKey == null) {
            throw new IllegalArgumentException("no geometry key for a spatial MathModel");
        }
        return new DocumentGeometries(List.of(new DocumentGeometry(null, geometryKey.toString(),
                summary.getGeometryName(), summary.getGeometryDimension())));
    }

    // ------------------------------------------------------------------ wire to domain

    /**
     * Wire to domain: what {@code ModelGeometryOP} answers for one application (a BioModel) or for the document (a
     * MathModel, {@code applicationName} null).
     *
     * @throws ObjectNotFoundException if the document has no spatial geometry for that application
     */
    public static ModelGeometryOPResults toModelGeometryOPResults(DocumentGeometries geometries,
                                                                  String applicationName)
            throws ObjectNotFoundException {
        return new ModelGeometryOPResults(geometryKeyOf(geometries, applicationName));
    }

    /**
     * Wire to domain: the geometry key of one application (a BioModel) or of the document (a MathModel,
     * {@code applicationName} null).
     *
     * @throws ObjectNotFoundException if the document has no spatial geometry for that application
     */
    public static KeyValue geometryKeyOf(DocumentGeometries geometries, String applicationName)
            throws ObjectNotFoundException {
        if (geometries != null && geometries.geometries() != null) {
            for (DocumentGeometry g : geometries.geometries()) {
                if (Objects.equals(g.applicationName(), applicationName)) {
                    return new KeyValue(g.geometryId());
                }
            }
        }
        throw new ObjectNotFoundException(applicationName == null
                ? "the MathModel has no spatial geometry"
                : "application '" + applicationName + "' has no spatial geometry");
    }
}
