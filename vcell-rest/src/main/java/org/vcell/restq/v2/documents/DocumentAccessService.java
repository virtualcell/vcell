package org.vcell.restq.v2.documents;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;

import cbit.vcell.modeldb.DbDriver;
import cbit.vcell.modeldb.DbDriver.SharingOutcome;
import cbit.vcell.modeldb.DbDriver.SharingResult;
import cbit.vcell.modeldb.DbDriver.SharingVisibility;
import cbit.vcell.modeldb.DocumentAccessRow;
import io.quarkus.runtime.StartupEvent;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;
import jakarta.inject.Inject;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.jboss.resteasy.reactive.RestResponse;
import org.vcell.access.AccessPolicy;
import org.vcell.api.dto.documents.DocumentAccess;
import org.vcell.api.dto.problem.FieldError;
import org.vcell.api.dto.problem.ProblemType;
import org.vcell.api.mapping.documents.DocumentAccessMapper;
import org.vcell.api.mapping.simulations.SimulationIds;
import org.vcell.restq.db.AgroalConnectionFactory;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.vcell.restq.v2.problems.ProblemException;
import org.vcell.restq.v2.problems.ServiceUnavailableException;
import org.vcell.util.DataAccessException;
import org.vcell.util.document.GroupAccess;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.User;
import org.vcell.util.document.VersionFlag;
import org.vcell.util.document.VersionableType;

/**
 * Who may read a BioModel, MathModel, geometry or image version: {@code GET} and {@code PUT …/access}
 * (docs/api-v2-database-families-design.md §2.1 #1-#8, §2.5, §2.6; build step 3). Replaces the RPC sharing calls
 * {@code groupAddUser}, {@code groupRemoveUser}, {@code groupSetPrivate} and {@code groupSetPublic} (B19-B22) with one
 * replace of the whole setting, in one transaction.
 *
 * <h2>Rules</h2>
 * <ul>
 *   <li><b>Read</b>: whoever can read the version ({@link AccessPolicy}: owner, group members, anyone if public,
 *       administrators; for geometries and images also reach through a readable document version). Anyone else gets
 *       404, as for a version that does not exist. The members are listed to the owner and administrators only; any
 *       other reader sees the visibility (P4-4).</li>
 *   <li><b>Replace</b>: the owner only. A reader who is not the owner gets 403 {@code forbidden}, administrators
 *       included (P4-24); a caller who cannot read the version gets 404; a published version 409
 *       {@code document-published} (P4-6).</li>
 *   <li><b>All or nothing.</b> Every name is resolved before anything is written: an unknown name, the owner, a
 *       duplicate or a mismatched id refuses the whole request (400 {@code validation-failed}) and nothing changes.</li>
 *   <li><b>One transaction</b> ({@link DbDriver#groupReplace}): find or create the group (reused only for an exact
 *       member match), a conditional {@code UPDATE} of {@code privacy} (not published, and still the {@code privacy}
 *       read), and the delete of the version's cached VCML row. Hidden members of a shared version stay (P4-3).</li>
 *   <li><b>Concurrency</b> (P4-5): the owner's and administrators' {@code ETag} stands for (key, {@code privacy},
 *       {@code versionFlag}); other readers get one made from what they are shown (key, visibility, curation state).
 *       With an {@code If-Match} that does not match the full tag, or a version that changes between the read and the
 *       write (a replace that changes nothing confirms the row under a lock), 412 {@code precondition-failed} and
 *       nothing changes. Without {@code If-Match}, a write that loses the race to another change is read again and
 *       retried (the last writer wins, and hidden members are never lost). A version published or deleted in
 *       between: 409 or 404. A row lock held by another writer past {@code vcell.api.sharing.lock-timeout-seconds}
 *       (default 10): 503 with {@code Retry-After}, nothing changed.</li>
 * </ul>
 *
 * <p>No pooled connection is held while {@link AccessPolicy} runs.
 */
@ApplicationScoped
public class DocumentAccessService {

    private static final Logger lg = LogManager.getLogger(DocumentAccessService.class);

    /** Attempts of a replace without {@code If-Match} that keeps losing its compare-and-set to concurrent changes. */
    static final int MAX_ATTEMPTS = 3;

    /** The four top-level document types with an access setting. */
    public enum DocumentType {
        BIOMODEL(VersionableType.BioModelMetaData, "BioModel", "bioModelId"),
        MATHMODEL(VersionableType.MathModelMetaData, "MathModel", "mathModelId"),
        GEOMETRY(VersionableType.Geometry, "Geometry", "geometryId"),
        IMAGE(VersionableType.VCImage, "Image", "imageId");

        final VersionableType versionableType;
        final String label;
        final String pathParameter;

        DocumentType(VersionableType versionableType, String label, String pathParameter) {
            this.versionableType = versionableType;
            this.label = label;
            this.pathParameter = pathParameter;
        }
    }

    /** {@code Retry-After} of a {@code 503} for a row lock held past {@link #lockTimeoutSeconds}. */
    static final int RETRY_AFTER_SECONDS = 2;

    private final AgroalConnectionFactory connectionFactory;

    @Inject
    AccessPolicy accessPolicy;

    /**
     * How long a replace waits for the version's row lock, held by another writer, before it is answered {@code 503}
     * with {@code Retry-After} (nothing changed). Enforced by the database ({@link DocumentAccessRow#readForUpdate}).
     */
    @ConfigProperty(name = "vcell.api.sharing.lock-timeout-seconds", defaultValue = "10")
    int lockTimeoutSeconds;

    public DocumentAccessService(AgroalConnectionFactory connectionFactory) {
        this.connectionFactory = connectionFactory;
    }

    /** Refuses to start vcell-rest with a lock wait setting no replace could use (every PUT would fail otherwise). */
    void onStart(@Observes StartupEvent event) {
        checkLockTimeout(lockTimeoutSeconds);
    }

    /** @throws IllegalStateException unless {@code seconds} is at least 1 */
    static void checkLockTimeout(int seconds) {
        if (seconds < 1) {
            throw new IllegalStateException("vcell.api.sharing.lock-timeout-seconds is " + seconds + ", but must be at least "
                    + "1: it is how many seconds a replace of a document's access waits for another writer's row lock "
                    + "before answering 503. Set it to a whole number of seconds, 1 or more (default 10).");
        }
    }

    /** For tests: run the startup check with this setting. */
    void checkForTesting(int seconds) {
        this.lockTimeoutSeconds = seconds;
        onStart(null);
    }

    /** The access stored for a version: its row and the group its {@code privacy} names. (No records in v2 code.) */
    private static final class Stored {
        private final DocumentAccessRow.Row row;
        private final GroupAccess access;

        Stored(DocumentAccessRow.Row row, GroupAccess access) {
            this.row = row;
            this.access = access;
        }

        DocumentAccessRow.Row row() {
            return row;
        }

        GroupAccess access() {
            return access;
        }
    }

    // ------------------------------------------------------------------ read

    /** #1, #3, #5, #7: the version's access. {@code caller} is null for an anonymous caller. */
    public RestResponse<DocumentAccess> get(User caller, DocumentType type, String id) throws DataAccessException {
        KeyValue key = validId(type, id);
        requireReadable(caller, type, key);
        Stored stored = readStored(type, key);
        if (stored == null) {
            throw notFound(type, id); // deleted since the access check
        }
        boolean withMembers = isOwner(caller, stored.row()) || accessPolicy.isAdmin(caller);
        return respond(DocumentAccessMapper.toDto(stored.access(), withMembers), key, stored.row(), withMembers);
    }

    // ------------------------------------------------------------------ replace

    /**
     * #2, #4, #6, #8: replace the version's access; {@code caller} is the linked, signed-in user, {@code ifMatch} the
     * request's {@code If-Match} header or null.
     */
    public RestResponse<DocumentAccess> replace(User caller, DocumentType type, String id, String ifMatch, DocumentAccess requested)
            throws DataAccessException {
        KeyValue key = validId(type, id);
        List<FieldError> shape = DocumentAccessMapper.validateRequest(requested);
        if (!shape.isEmpty()) {
            throw new ProblemException(ProblemType.VALIDATION_FAILED, "The access setting is missing or not valid.", shape);
        }
        if (DocumentAccessMapper.isTooLarge(requested)) {
            throw new ProblemException(ProblemType.REQUEST_TOO_LARGE, "A document can be shared with at most "
                    + DocumentAccess.MAX_SHARED_WITH + " users in one request.");
        }
        requireReadable(caller, type, key);
        for (int attempt = 1; ; attempt++) {
            DocumentAccessRow.Row row = readRow(type, key);
            if (row == null) {
                throw notFound(type, id); // deleted since the access check
            }
            if (!isOwner(caller, row)) {
                throw new ProblemException(ProblemType.FORBIDDEN,
                        "Only the owner of " + type.label + " " + id + " can change who may read it.");
            }
            if (row.versionFlag().isPublished()) {
                throw published(type, id);
            }
            if (ifMatch != null && !matches(ifMatch, etag(key, row))) {
                throw stale(type, id);
            }
            Write write = write(caller, type, key, row, requested);
            if (write.result().outcome() != SharingOutcome.CONFLICT) {
                if (write.result().outcome() == SharingOutcome.CHANGED) {
                    // committed: this pod's cached access decisions about the version (and those reaching through it)
                    // are forgotten, so a revoked share takes effect here at once; other pods within AccessPolicy's TTL
                    accessPolicy.accessChanged(key);
                    lg.info("sharing: {} {} {} -> {} by user {} ({})", type.label, id, describe(row.privacy()),
                            describe(write.after().row().privacy()), caller.getName(), caller.getID());
                }
                return respond(DocumentAccessMapper.toDto(write.after().access(), true), key, write.after().row(), true);
            }
            // The conditional UPDATE matched no row: the version changed after it was read. Tell why from the row now.
            DocumentAccessRow.Row now = readRow(type, key);
            if (now == null) {
                throw notFound(type, id);
            }
            if (now.versionFlag().isPublished()) {
                throw published(type, id);
            }
            if (ifMatch != null || attempt >= MAX_ATTEMPTS) {
                throw stale(type, id);
            }
            lg.info("sharing: {} {} changed while it was being replaced; reading it again (attempt {})", type.label, id, attempt + 1);
        }
    }

    /** What one write attempt did, and the access stored after it (read in the same transaction). */
    private static final class Write {
        private final SharingResult result;
        private final Stored after;

        Write(SharingResult result, Stored after) {
            this.result = result;
            this.after = after;
        }

        SharingResult result() {
            return result;
        }

        Stored after() {
            return after;
        }
    }

    /**
     * One transaction: resolve the names, validate the members, {@link DbDriver#groupReplace}, read the result back,
     * and commit; rolled back on a refusal, a conflict or a failure.
     */
    private Write write(User owner, DocumentType type, KeyValue key, DocumentAccessRow.Row row, DocumentAccess requested)
            throws DataAccessException {
        Object lock = new Object();
        Connection con = null;
        boolean committed = false;
        try {
            con = connectionFactory.getConnection(lock);
            con.setAutoCommit(false);
            // First take the version's row lock (waiting a bounded time for any other writer of it) and confirm the row
            // is still what was read. So a replace that changes nothing is confirmed under the lock too: a version
            // deleted meanwhile is 404, one changed meanwhile a lost compare-and-set (409 if published, 412 with
            // If-Match, else read again and retried), never a 200 showing another writer's setting.
            DocumentAccessRow.Row locked = DocumentAccessRow.readForUpdate(con, connectionFactory.getDatabaseSyntax(),
                    type.versionableType, key, lockTimeoutSeconds);
            if (locked == null) {
                throw notFound(type, key.toString()); // deleted since it was read
            }
            if (!sameState(row, locked)) {
                con.rollback();
                return new Write(new SharingResult(SharingOutcome.CONFLICT, locked.privacy()), null);
            }
            List<String> names = DocumentAccessMapper.memberNames(requested);
            Map<String, User> users = DocumentAccessRow.usersByName(con, names);
            List<FieldError> errors = DocumentAccessMapper.validateMembers(requested, users, row.ownerKey());
            if (!errors.isEmpty()) {
                throw new ProblemException(ProblemType.VALIDATION_FAILED,
                        "The users to share with are not valid; nothing was changed.", errors);
            }
            SharingVisibility visibility = switch (requested.visibility()) {
                case PRIVATE -> SharingVisibility.PRIVATE;
                case PUBLIC -> SharingVisibility.PUBLIC;
                case SHARED -> SharingVisibility.SHARED;
                case UNKNOWN -> throw new IllegalStateException("validated before");
            };
            SharingResult result = DbDriver.groupReplace(con, connectionFactory.getKeyFactory(), owner, type.versionableType, key,
                    row.privacy(), visibility, DocumentAccessMapper.resolvedMembers(requested, users));
            if (result.outcome() == SharingOutcome.CONFLICT) {
                con.rollback();
                return new Write(result, null);
            }
            // read back in the same transaction: the row this transaction holds locked
            DocumentAccessRow.Row after = DocumentAccessRow.read(con, type.versionableType, key);
            if (after == null) {
                throw notFound(type, key.toString());
            }
            GroupAccess access = DocumentAccessRow.access(con, after.privacy());
            con.commit();
            committed = true;
            return new Write(result, new Stored(after, access));
        } catch (SQLException e) {
            if (DbDriver.isLockTimeout(e) || DbDriver.isDeadlock(e)) {
                // a lock held elsewhere past the limit, or a deadlock the database broke by failing this transaction:
                // both transient, nothing written
                lg.info("sharing: {} {} was locked by another writer ({}); refused with 503",
                        type.label, key, DbDriver.isDeadlock(e) ? "deadlock" : "more than " + lockTimeoutSeconds + " s");
                throw new ServiceUnavailableException(type.label + " " + key + " is being changed by another request; "
                        + "nothing was changed. Try again shortly.", RETRY_AFTER_SECONDS, e);
            }
            throw new DataAccessException("replacing the access of " + type.label + " " + key + " failed: " + e.getMessage(), e);
        } finally {
            if (con != null) {
                if (!committed) {
                    try {
                        con.rollback();
                    } catch (SQLException e) {
                        lg.warn("rollback failed: " + e.getMessage(), e);
                    }
                }
                try {
                    connectionFactory.release(con, lock);
                } catch (SQLException e) {
                    lg.warn("releasing a connection failed: " + e.getMessage(), e);
                }
            }
        }
    }

    // ------------------------------------------------------------------ ETag

    /**
     * The version's full {@code ETag}, for its owner and administrators: an opaque, strong tag of (version key,
     * {@code privacy}, {@code versionFlag}), which changes whenever the access setting (members included) or the
     * curation state does (P4-5). {@code If-Match} on a replace is compared with this one.
     */
    static String etag(KeyValue key, DocumentAccessRow.Row row) {
        return tag("f|" + key + "|" + row.privacy().toPlainString() + "|" + row.versionFlag().getIntValue());
    }

    /**
     * The {@code ETag} for any other reader, made only from what that reader is shown: the version key, the
     * visibility (private, public or shared, not the group) and the curation state. A change of the members of a
     * shared version does not change it.
     */
    static String readerEtag(KeyValue key, DocumentAccessRow.Row row) {
        return tag("r|" + key + "|" + describeKind(row.privacy()) + "|" + row.versionFlag().getIntValue());
    }

    /** Same {@code privacy} and curation state. */
    private static boolean sameState(DocumentAccessRow.Row read, DocumentAccessRow.Row now) {
        return read.privacy().compareTo(now.privacy()) == 0 && read.versionFlag().getIntValue() == now.versionFlag().getIntValue();
    }

    private static String describeKind(BigDecimal privacy) {
        if (GroupAccess.GROUPACCESS_ALL.compareTo(privacy) == 0) {
            return "public";
        }
        return GroupAccess.GROUPACCESS_NONE.compareTo(privacy) == 0 ? "private" : "shared";
    }

    private static String tag(String text) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8));
            return "\"" + HexFormat.of().formatHex(digest, 0, 16) + "\"";
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /**
     * Does an {@code If-Match} header match the current {@code ETag}? RFC 9110 §13.1.1: {@code *} matches any
     * existing version; otherwise one of the listed entity tags must equal it by strong comparison (a weak tag
     * {@code W/"…"} never matches).
     */
    static boolean matches(String ifMatch, String etag) {
        for (String candidate : ifMatch.split(",")) {
            String tag = candidate.trim();
            if (tag.equals("*") || tag.equals(etag)) {
                return true;
            }
        }
        return false;
    }

    private static RestResponse<DocumentAccess> respond(DocumentAccess body, KeyValue key, DocumentAccessRow.Row row, boolean full) {
        return RestResponse.ResponseBuilder.ok(body).header("ETag", full ? etag(key, row) : readerEtag(key, row)).build();
    }

    // ------------------------------------------------------------------ helpers

    private static boolean isOwner(User caller, DocumentAccessRow.Row row) {
        return caller != null && row.ownerKey().equals(caller.getID());
    }

    private static String describe(BigDecimal privacy) {
        if (GroupAccess.GROUPACCESS_ALL.compareTo(privacy) == 0) {
            return "public";
        }
        if (GroupAccess.GROUPACCESS_NONE.compareTo(privacy) == 0) {
            return "private";
        }
        return "shared (group " + privacy.toPlainString() + ")";
    }

    private static KeyValue validId(DocumentType type, String id) {
        List<FieldError> errors = SimulationIds.validate(type.pathParameter, id);
        if (!errors.isEmpty()) {
            throw new ProblemException(ProblemType.VALIDATION_FAILED, "An id in the path is not valid.", errors);
        }
        return new KeyValue(id);
    }

    private void requireReadable(User caller, DocumentType type, KeyValue key) throws DataAccessException {
        boolean readable = switch (type) {
            case BIOMODEL -> accessPolicy.canReadBioModel(caller, key);
            case MATHMODEL -> accessPolicy.canReadMathModel(caller, key);
            case GEOMETRY -> accessPolicy.canReadGeometry(caller, key);
            case IMAGE -> accessPolicy.canReadImage(caller, key);
        };
        if (!readable) {
            throw notFound(type, key.toString());
        }
    }

    private DocumentAccessRow.Row readRow(DocumentType type, KeyValue key) throws DataAccessException {
        Stored stored = read(type, key, false);
        return stored == null ? null : stored.row();
    }

    private Stored readStored(DocumentType type, KeyValue key) throws DataAccessException {
        return read(type, key, true);
    }

    /** The version row, and with {@code withAccess} the group it names, on one short connection. */
    private Stored read(DocumentType type, KeyValue key, boolean withAccess) throws DataAccessException {
        Object lock = new Object();
        Connection con = null;
        try {
            con = connectionFactory.getConnection(lock);
            DocumentAccessRow.Row row = DocumentAccessRow.read(con, type.versionableType, key);
            GroupAccess access = row != null && withAccess ? DocumentAccessRow.access(con, row.privacy()) : null;
            con.commit();
            return row == null ? null : new Stored(row, access);
        } catch (SQLException e) {
            throw new DataAccessException("reading the access of " + type.label + " " + key + " failed: " + e.getMessage(), e);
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

    private static ProblemException notFound(DocumentType type, String id) {
        return new ProblemException(ProblemType.NOT_FOUND, "No " + type.label + " " + id + " that you can read.");
    }

    private static ProblemException published(DocumentType type, String id) {
        return new ProblemException(ProblemType.DOCUMENT_PUBLISHED, type.label + " " + id
                + " is published: a published version stays public, and who may read it cannot be changed.");
    }

    private static ProblemException stale(DocumentType type, String id) {
        return new ProblemException(ProblemType.PRECONDITION_FAILED, "Who may read " + type.label + " " + id
                + " changed since you read it; nothing was changed. Read it again and repeat the change.");
    }
}
