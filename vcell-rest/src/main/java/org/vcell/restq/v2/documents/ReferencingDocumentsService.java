package org.vcell.restq.v2.documents;

import java.sql.Connection;
import java.sql.SQLException;
import java.time.ZoneId;
import java.util.Date;
import java.util.concurrent.atomic.AtomicLong;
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
import org.vcell.restq.v2.CursorCodec;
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
 *       fatal (today the whole RPC call fails).</li>
 *   <li><b>A bounded scan.</b> One request examines at most {@link #scanBudget} rows ({@value #SCAN_FACTOR} ×
 *       max(limit, {@value #MIN_SCAN}): 400 to 2,000). A page ends when it holds {@code limit} items or the budget is
 *       spent; it can then hold fewer items than asked for, even none, and still carry a cursor.</li>
 *   <li><b>The cursor</b> is the last <em>examined</em> row's key, sealed by
 *       {@link CursorCodec} (opaque and integrity-protected) and bound to this listing, so only a cursor this server
 *       issued for this object opens.</li>
 *   <li><b>{@code unreadableCount}</b> counts the rows left out among those this request examined. With the cursor
 *       above, the pages' counts add up to the total. Given to the object's owner and administrators only; null for
 *       anyone else (§2.5).</li>
 *   <li><b>{@code hasUnlinkedReferences}</b> (today's dialog rule, design §2.8): true only when no row at all uses the
 *       object, readable or not, and something still refers to it (a dependant of a geometry; for field data, a math
 *       description that links it). Given to the owner and administrators only, like the count; null for anyone else,
 *       since for them it would tell rows they cannot see from none.</li>
 *   <li><b>No connection is held while {@link AccessPolicy} runs</b> (it takes its own on a cache miss): each read
 *       takes a connection, reads, and returns it before the rows are checked.</li>
 *   <li><b>No write.</b> The RPC field-data path deletes the caller's unlinked rows before it searches; this never
 *       does (P4-10).</li>
 * </ul>
 */
@ApplicationScoped
public class ReferencingDocumentsService {

    private static final Logger lg = LogManager.getLogger(ReferencingDocumentsService.class);

    /** The scan budget is this many times the larger of {@code limit} and {@link #MIN_SCAN}. */
    static final int SCAN_FACTOR = 4;
    static final int MIN_SCAN = 100;

    private final AgroalConnectionFactory connectionFactory;
    private final CursorCodec cursorCodec;

    @Inject
    AccessPolicy accessPolicy;

    /** Tests only: a smaller scan budget, so a test can reach it with a few rows; null for the rule above. */
    private volatile Integer scanBudgetOverride;

    /** Reads of the reference query since start; tests count them per request. */
    private final AtomicLong queryReads = new AtomicLong();

    /** Tests only: reads of the reference query so far (a method, so it reaches the bean through its proxy). */
    long queryReads() {
        return queryReads.get();
    }

    public ReferencingDocumentsService(AgroalConnectionFactory connectionFactory, CursorCodec cursorCodec) {
        this.connectionFactory = connectionFactory;
        this.cursorCodec = cursorCodec;
    }

    /** #13: the document versions that use geometry {@code geometryId}; {@code caller} is the linked user. */
    public ReferencingDocumentPage forGeometry(User caller, String geometryId, String limit, String cursor) throws DataAccessException {
        long key = validId("geometryId", geometryId, limit);
        ReferencingDocumentQueryMapper.Position start = openCursor(cursor, Target.GEOMETRY, key);
        if (!accessPolicy.canReadGeometry(caller, new KeyValue(geometryId))) {
            throw new ProblemException(ProblemType.NOT_FOUND, "No geometry " + geometryId + " that you can read.");
        }
        return page(caller, Target.GEOMETRY, key, ReferencingDocumentQueryMapper.limitOf(limit), start);
    }

    /** #14: the document versions that use field data {@code fieldDataId}; {@code caller} is the linked user. */
    public ReferencingDocumentPage forFieldData(User caller, String fieldDataId, String limit, String cursor) throws DataAccessException {
        long key = validId("fieldDataId", fieldDataId, limit);
        ReferencingDocumentQueryMapper.Position start = openCursor(cursor, Target.FIELD_DATA, key);
        if (!accessPolicy.canReadFieldData(caller, new KeyValue(fieldDataId))) {
            throw new ProblemException(ProblemType.NOT_FOUND, "No field data " + fieldDataId + " that you can read.");
        }
        return page(caller, Target.FIELD_DATA, key, ReferencingDocumentQueryMapper.limitOf(limit), start);
    }

    /** At most this many rows are examined for one page of {@code limit} items. */
    int scanBudget(int limit) {
        Integer override = scanBudgetOverride;
        return override != null ? override : SCAN_FACTOR * Math.max(limit, MIN_SCAN);
    }

    /** Tests only. */
    void overrideScanBudget(Integer budget) {
        this.scanBudgetOverride = budget;
    }

    private static long validId(String idName, String id, String limit) {
        List<FieldError> errors = new ArrayList<>(SimulationIds.validate(idName, id));
        errors.addAll(ReferencingDocumentQueryMapper.validateLimit(limit));
        if (!errors.isEmpty()) {
            throw new ProblemException(ProblemType.VALIDATION_FAILED, "Some parameters are not valid.", errors);
        }
        return Long.parseLong(id);
    }

    /** The listing a cursor is bound to: the endpoint's object kind and key. */
    private static String context(Target target, long key) {
        return "referencing-documents|" + target + "|" + key;
    }

    private ReferencingDocumentQueryMapper.Position openCursor(String cursor, Target target, long key) {
        if (cursor == null) {
            return null;
        }
        try {
            return ReferencingDocumentQueryMapper.decodeCursor(cursorCodec.open(cursor, context(target, key)));
        } catch (IllegalArgumentException e) {
            throw new ProblemException(ProblemType.VALIDATION_FAILED, "Some parameters are not valid.",
                    List.of(ReferencingDocumentQueryMapper.invalidCursor()));
        }
    }

    private ReferencingDocumentPage page(User caller, Target target, long key, int limit,
                                         ReferencingDocumentQueryMapper.Position start) throws DataAccessException {
        // owner or admin: decided before any connection of this request is taken
        boolean entitled = accessPolicy.isAdmin(caller);
        if (!entitled) {
            KeyValue owner = read(con -> ReferencingDocumentsQuery.ownerOf(con, target, key));
            entitled = owner != null && owner.equals(caller.getID());
        }
        int budget = scanBudget(limit);
        ReferencingDocumentsQuery.Position after = start == null ? null
                : new ReferencingDocumentsQuery.Position(start.savedAt(), start.documentId(), start.applicationId());
        List<ReferencingDocument> items = new ArrayList<>();
        int unreadable = 0;
        int examined = 0;
        boolean more = false;
        while (true) {
            // the rest of the budget plus one row, so one read usually serves the whole request however many rows are
            // hidden, and the extra row tells whether rows follow; rows past a full page are not examined
            int fetch = budget - examined + 1;
            ReferencingDocumentsQuery.Position from = after;
            queryReads.incrementAndGet();
            ReferencingDocumentsQuery.Batch batch = read(con -> ReferencingDocumentsQuery.page(con,
                    connectionFactory.getDatabaseSyntax(), target, key, from, fetch));
            // the connection is back in the pool: the access checks below may take their own
            for (ReferencingDocumentsQuery.Row row : batch.rows()) {
                if (items.size() == limit || examined == budget) {
                    more = true; // a row follows a full page or a spent budget: the next page starts there
                    break;
                }
                examined++;
                after = row.position();
                if (readable(caller, row)) {
                    items.add(toDto(row));
                } else {
                    unreadable++;
                }
            }
            // the database's own count decides the end: a duplicated link row is one row here but two there
            if (more || batch.rawCount() < fetch) {
                break;
            }
        }
        Boolean hasUnlinked = null;
        if (entitled) {
            boolean anyRow = examined > 0 || (start != null
                    && !read(con -> ReferencingDocumentsQuery.page(con, connectionFactory.getDatabaseSyntax(), target, key, null, 1))
                    .rows().isEmpty());
            hasUnlinked = !anyRow && read(con -> ReferencingDocumentsQuery.hasDependants(con, target, key));
        }
        String nextCursor = null;
        if (more) {
            try {
                nextCursor = cursorCodec.seal(ReferencingDocumentQueryMapper.encodeCursor(new ReferencingDocumentQueryMapper.Position(
                        after.savedAt(), after.documentId(), after.applicationId())), context(target, key));
            } catch (IllegalArgumentException e) {
                // a stored version date no cursor can hold (before 1970, or ±infinity on PostgreSQL): the page is served
                // as the last one rather than issuing a cursor that answers 400; older rows are not reachable by paging
                lg.warn("referencing-documents page for " + target + " " + key + " ends at document " + after.documentId()
                        + " application " + after.applicationId() + " whose version date " + after.savedAt()
                        + " cannot be a cursor; nextCursor left null: " + e.getMessage());
            }
        }
        return ReferencingDocumentMapper.page(items, nextCursor, hasUnlinked, entitled ? unreadable : null);
    }

    private interface Read<T> {
        T apply(Connection con) throws SQLException;
    }

    /** One short read on its own pooled connection, returned before the caller goes on. */
    private <T> T read(Read<T> work) throws DataAccessException {
        Object lock = new Object();
        Connection con = null;
        try {
            con = connectionFactory.getConnection(lock);
            T result = work.apply(con);
            con.commit();
            return result;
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

    private static ReferencingDocument toDto(ReferencingDocumentsQuery.Row row) {
        return ReferencingDocumentMapper.toDto(row.bioModel() ? DocumentKind.BIOMODEL : DocumentKind.MATHMODEL,
                row.documentKey(), row.name(), row.ownerName(), // the stored wall-clock time in the server's zone, as the API converts database times; no java.sql.Timestamp
                Date.from(row.position().savedAt().atZone(ZoneId.systemDefault()).toInstant()),
                row.applicationName());
    }
}
