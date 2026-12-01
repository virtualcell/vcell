package org.vcell.restq.v2.documents;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import cbit.vcell.modeldb.DocumentGeometriesQuery;
import cbit.vcell.modeldb.DocumentGeometriesQuery.Link;
import cbit.vcell.modeldb.DocumentGeometriesQuery.Summary;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.vcell.access.AccessPolicy;
import org.vcell.api.dto.documents.DocumentGeometries;
import org.vcell.api.dto.documents.DocumentGeometry;
import org.vcell.api.dto.problem.FieldError;
import org.vcell.api.dto.problem.ProblemType;
import org.vcell.api.mapping.documents.DocumentGeometriesMapper;
import org.vcell.api.mapping.simulations.SimulationIds;
import org.vcell.restq.db.AgroalConnectionFactory;
import org.vcell.restq.v2.problems.ProblemException;
import org.vcell.util.DataAccessException;
import org.vcell.util.document.BioModelChildSummary;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.MathModelChildSummary;
import org.vcell.util.document.User;

/**
 * The spatial geometries of a BioModel or MathModel version (docs/api-v2-database-families-design.md §2.1 #15/#16;
 * build step 5), replacing the testing framework's {@code ModelGeometryOP} (B5), which the desktop's geometry picker
 * uses ({@code ClientRequestManager.getGeometryFromDocumentSelection}).
 *
 * <ul>
 *   <li><b>Access:</b> whoever can read the version ({@link AccessPolicy#canReadBioModel} /
 *       {@link AccessPolicy#canReadMathModel}), anonymous callers included for a public version; anyone else 404. A
 *       readable version makes the geometries it links readable (style §10.4), so their ids may be shown.</li>
 *   <li><b>Content</b> (step 2's defaults, {@link DocumentGeometriesMapper}): one entry per spatial application
 *       (dimension 1 to 3) in the stored child summary's order, or the MathModel's geometry; a compartmental MathModel
 *       gives an empty list. The geometry keys come from the version's own links
 *       ({@link DocumentGeometriesQuery}).</li>
 *   <li><b>No stored child summary</b> (or one that names an application the version does not link): the entries are
 *       built from the links alone, spatial ones only, by application name, and a WARN is logged. Every save writes a
 *       summary, so this is for damaged rows only.</li>
 * </ul>
 */
@ApplicationScoped
public class DocumentGeometriesService {

    private static final Logger lg = LogManager.getLogger(DocumentGeometriesService.class);

    private final AgroalConnectionFactory connectionFactory;

    @Inject
    AccessPolicy accessPolicy;

    public DocumentGeometriesService(AgroalConnectionFactory connectionFactory) {
        this.connectionFactory = connectionFactory;
    }

    /** #15. {@code caller} is null for an anonymous caller. */
    public DocumentGeometries forBioModel(User caller, String bioModelId) throws DataAccessException {
        long key = validId("bioModelId", bioModelId);
        if (!accessPolicy.canReadBioModel(caller, new KeyValue(bioModelId))) {
            throw notFound("BioModel", bioModelId);
        }
        return read(con -> {
            Summary summary = DocumentGeometriesQuery.bioModelSummary(con, connectionFactory.getDatabaseSyntax(), key);
            if (!summary.exists()) {
                throw notFound("BioModel", bioModelId); // deleted since the access check
            }
            List<Link> links = DocumentGeometriesQuery.bioModelLinks(con, key);
            Map<String, KeyValue> keys = new LinkedHashMap<>();
            for (Link link : links) {
                keys.put(link.applicationName(), link.geometryKey());
            }
            BioModelChildSummary childSummary = summary.serialized() == null ? null
                    : BioModelChildSummary.fromDatabaseSerialization(summary.serialized());
            if (childSummary != null && childSummary.getSimulationContextNames() != null) {
                try {
                    return DocumentGeometriesMapper.forBioModel(childSummary, keys);
                } catch (IllegalArgumentException e) {
                    lg.warn("BioModel {}: its child summary names an application it does not link ({}); answering from its links",
                            bioModelId, e.getMessage());
                }
            } else {
                lg.warn("BioModel {} has no stored child summary; answering from its links", bioModelId);
            }
            return fromLinks(links);
        });
    }

    /** #16. {@code caller} is null for an anonymous caller. */
    public DocumentGeometries forMathModel(User caller, String mathModelId) throws DataAccessException {
        long key = validId("mathModelId", mathModelId);
        if (!accessPolicy.canReadMathModel(caller, new KeyValue(mathModelId))) {
            throw notFound("MathModel", mathModelId);
        }
        return read(con -> {
            Link link = DocumentGeometriesQuery.mathModelLink(con, key);
            if (link == null) {
                throw notFound("MathModel", mathModelId); // deleted since the access check
            }
            Summary summary = DocumentGeometriesQuery.mathModelSummary(con, connectionFactory.getDatabaseSyntax(), key);
            MathModelChildSummary childSummary = summary.serialized() == null ? null
                    : MathModelChildSummary.fromDatabaseSerialization(summary.serialized());
            if (childSummary != null) {
                return DocumentGeometriesMapper.forMathModel(childSummary, link.geometryKey());
            }
            lg.warn("MathModel {} has no stored child summary; answering from its link", mathModelId);
            return fromLinks(List.of(link));
        });
    }

    /** The spatial links, by application name (a MathModel's single link has none). */
    static DocumentGeometries fromLinks(List<Link> links) {
        List<DocumentGeometry> list = new ArrayList<>();
        links.stream()
                .filter(l -> l.dimension() > 0)
                .sorted(Comparator.comparing(Link::applicationName, Comparator.nullsFirst(Comparator.naturalOrder())))
                .forEach(l -> list.add(new DocumentGeometry(l.applicationName(), l.geometryKey().toString(),
                        l.geometryName(), l.dimension())));
        return new DocumentGeometries(List.copyOf(list));
    }

    private interface Read<T> {
        T apply(Connection con) throws SQLException, DataAccessException;
    }

    private <T> T read(Read<T> work) throws DataAccessException {
        Object lock = new Object();
        Connection con = null;
        try {
            con = connectionFactory.getConnection(lock);
            T result = work.apply(con);
            con.commit();
            return result;
        } catch (SQLException e) {
            throw new DataAccessException("reading the document's geometries failed: " + e.getMessage(), e);
        } finally {
            if (con != null) {
                try {
                    connectionFactory.release(con, lock);
                } catch (SQLException e) {
                    lg.warn("releasing a connection failed: " + e.getMessage(), e);
                }
            }
        }
    }

    private static long validId(String name, String id) {
        List<FieldError> errors = SimulationIds.validate(name, id);
        if (!errors.isEmpty()) {
            throw new ProblemException(ProblemType.VALIDATION_FAILED, "An id in the path is not valid.", errors);
        }
        return Long.parseLong(id);
    }

    private static ProblemException notFound(String label, String id) {
        return new ProblemException(ProblemType.NOT_FOUND, "No " + label + " " + id + " that you can read.");
    }
}
