package org.vcell.restq.v2.documents;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.List;

import cbit.vcell.modeldb.ReferencingDocumentsQuery;
import cbit.vcell.modeldb.ReferencingDocumentsQuery.Target;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.vcell.access.AccessPolicy;
import org.vcell.api.dto.documents.DocumentKind;
import org.vcell.api.dto.documents.ReferencingDocument;
import org.vcell.api.dto.documents.ReferencingDocumentPage;
import org.vcell.api.dto.problem.FieldError;
import org.vcell.api.dto.problem.ProblemType;
import org.vcell.api.mapping.documents.ReferencingDocumentMapper;
import org.vcell.api.mapping.documents.ReferencingDocumentQueryMapper;
import org.vcell.api.mapping.simulations.SimulationIds;
import org.vcell.restq.db.AgroalConnectionFactory;
import org.vcell.restq.v2.problems.ProblemException;
import org.vcell.util.DataAccessException;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.User;

/**
 * The document versions that use a geometry or field data (docs/api-v2-database-families-design.md §2.1 #13/#14,
 * §2.2, §2.5, §2.8; build step 5). Replaces RPC {@code findReferences} (B6).
 *
 * <h2>Rules</h2>
 * <ul>
 *   <li><b>Who may ask.</b> A geometry: whoever can read it ({@link AccessPolicy#canReadGeometry}: its own access, or
 *       a readable document that links it; administrators). Field data: its owner and administrators
 *       ({@link AccessPolicy#canReadFieldData}). Anyone else gets 404, as for an object that does not exist.</li>
 *   <li><b>Rows.</b> The flattened query ({@link ReferencingDocumentsQuery}) gives every referencing (document version,
 *       application) in key order; each row is shown only when the caller can read its document version
 *       ({@link AccessPolicy#canReadBioModel} / {@link AccessPolicy#canReadMathModel}). The others are left out, not
 *       fatal (today the whole RPC call fails), and counted.</li>
 *   <li><b>{@code unreadableCount}</b> counts the rows left out on this page: those after the cursor and before the
 *       page's last row, or up to the end on the last page. Rows left out after a full page's last row belong to the
 *       next page, which may then be empty with a count. Given to the object's owner and administrators only; null for
 *       anyone else (§2.5).</li>
 *   <li><b>The cursor</b> is the last <em>returned</em> row's key, never a left-out row's, so it discloses nothing
 *       the caller was not shown. {@code nextCursor} is set when the page is full and another row, readable or not,
 *       follows.</li>
 *   <li><b>{@code hasUnlinkedReferences}</b> (today's dialog rule, design §2.8 and step 2's default): true only when
 *       no row at all uses the object, readable or not, and something still refers to it (a dependant of a geometry;
 *       for field data, a math description that links it).</li>
 *   <li><b>No write.</b> The RPC field-data path deletes the caller's unlinked rows before it searches; this never
 *       does (P4-10).</li>
 * </ul>
 */
@ApplicationScoped
public class ReferencingDocumentsService {

    private static final Logger lg = LogManager.getLogger(ReferencingDocumentsService.class);

    private final AgroalConnectionFactory connectionFactory;

    @Inject
    AccessPolicy accessPolicy;

    public ReferencingDocumentsService(AgroalConnectionFactory connectionFactory) {
        this.connectionFactory = connectionFactory;
    }

    /** #13: the document versions that use geometry {@code geometryId}; {@code caller} is the linked user. */
    public ReferencingDocumentPage forGeometry(User caller, String geometryId, String limit, String cursor) throws DataAccessException {
        long key = validate("geometryId", geometryId, limit, cursor);
        if (!accessPolicy.canReadGeometry(caller, new KeyValue(geometryId))) {
            throw new ProblemException(ProblemType.NOT_FOUND, "No geometry " + geometryId + " that you can read.");
        }
        return page(caller, Target.GEOMETRY, key, limit, cursor);
    }

    /** #14: the document versions that use field data {@code fieldDataId}; {@code caller} is the linked user. */
    public ReferencingDocumentPage forFieldData(User caller, String fieldDataId, String limit, String cursor) throws DataAccessException {
        long key = validate("fieldDataId", fieldDataId, limit, cursor);
        if (!accessPolicy.canReadFieldData(caller, new KeyValue(fieldDataId))) {
            throw new ProblemException(ProblemType.NOT_FOUND, "No field data " + fieldDataId + " that you can read.");
        }
        return page(caller, Target.FIELD_DATA, key, limit, cursor);
    }

    private static long validate(String idName, String id, String limit, String cursor) {
        List<FieldError> errors = new ArrayList<>(SimulationIds.validate(idName, id));
        errors.addAll(ReferencingDocumentQueryMapper.validate(limit, cursor));
        if (!errors.isEmpty()) {
            throw new ProblemException(ProblemType.VALIDATION_FAILED, "Some parameters are not valid.", errors);
        }
        return Long.parseLong(id);
    }

    private ReferencingDocumentPage page(User caller, Target target, long key, String limitParam, String cursor)
            throws DataAccessException {
        int limit = ReferencingDocumentQueryMapper.limitOf(limitParam);
        ReferencingDocumentQueryMapper.Position start = cursor == null ? null : ReferencingDocumentQueryMapper.decodeCursor(cursor);
        ReferencingDocumentsQuery.Position after = start == null ? null
                : new ReferencingDocumentsQuery.Position(start.savedAt(), start.documentId(), start.applicationId());
        Object lock = new Object();
        Connection con = null;
        try {
            con = connectionFactory.getConnection(lock);
            List<ReferencingDocument> items = new ArrayList<>();
            ReferencingDocumentsQuery.Row lastReturned = null;
            int unreadable = 0;
            int examined = 0;
            boolean more = false;
            // read in batches of one more row than still fits, so a full page also tells whether another row follows
            while (true) {
                int fetch = limit - items.size() + 1;
                List<ReferencingDocumentsQuery.Row> batch = ReferencingDocumentsQuery.page(con, connectionFactory.getDatabaseSyntax(),
                        target, key, after, fetch);
                for (ReferencingDocumentsQuery.Row row : batch) {
                    if (items.size() == limit) {
                        more = true; // a row follows a full page; it is the next page's first, readable or not
                        break;
                    }
                    examined++;
                    after = row.position();
                    if (readable(caller, row)) {
                        items.add(toDto(row));
                        lastReturned = row;
                    } else {
                        unreadable++;
                    }
                }
                if (more || batch.size() < fetch) {
                    break; // the page is full, or no row is left
                }
                // the batch was used up by rows the caller cannot read: read on
            }
            boolean hasUnlinked = false;
            if (examined == 0 && start == null) {
                // no row at all uses the object; does anything still refer to it?
                hasUnlinked = ReferencingDocumentsQuery.hasDependants(con, target, key);
            } else if (examined == 0) {
                hasUnlinked = ReferencingDocumentsQuery.page(con, connectionFactory.getDatabaseSyntax(), target, key, null, 1).isEmpty()
                        && ReferencingDocumentsQuery.hasDependants(con, target, key);
            }
            con.commit();
            String nextCursor = more && lastReturned != null
                    ? ReferencingDocumentQueryMapper.encodeCursor(new ReferencingDocumentQueryMapper.Position(
                    lastReturned.position().savedAt(), lastReturned.position().documentId(), lastReturned.position().applicationId()))
                    : null;
            Integer unreadableCount = mayCount(caller, target, con, key) ? unreadable : null;
            return new ReferencingDocumentPage(List.copyOf(items), nextCursor, hasUnlinked, unreadableCount);
        } catch (SQLException e) {
            throw new DataAccessException("listing the referencing documents failed: " + e.getMessage(), e);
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

    private boolean readable(User caller, ReferencingDocumentsQuery.Row row) throws DataAccessException {
        KeyValue doc = row.documentKey();
        return row.bioModel() ? accessPolicy.canReadBioModel(caller, doc) : accessPolicy.canReadMathModel(caller, doc);
    }

    /** {@code unreadableCount} is given to the object's owner and administrators only (§2.5). */
    private boolean mayCount(User caller, Target target, Connection con, long key) throws SQLException, DataAccessException {
        if (accessPolicy.isAdmin(caller)) {
            return true;
        }
        KeyValue owner = ReferencingDocumentsQuery.ownerOf(con, target, key);
        return owner != null && owner.equals(caller.getID());
    }

    private static ReferencingDocument toDto(ReferencingDocumentsQuery.Row row) {
        return ReferencingDocumentMapper.toDto(row.bioModel() ? DocumentKind.BIOMODEL : DocumentKind.MATHMODEL,
                row.documentKey(), row.name(), row.ownerName(), Timestamp.valueOf(row.position().savedAt()),
                row.applicationName());
    }
}
