package org.vcell.restq.v2.documents;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.List;

import cbit.vcell.modeldb.DocumentVersionName;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.vcell.access.AccessPolicy;
import org.vcell.api.dto.documents.VersionName;
import org.vcell.api.dto.problem.FieldError;
import org.vcell.api.dto.problem.ProblemType;
import org.vcell.api.mapping.documents.VersionNameMapper;
import org.vcell.api.mapping.simulations.SimulationIds;
import org.vcell.restq.db.AgroalConnectionFactory;
import org.vcell.restq.v2.documents.CurationStatusService.DocumentType;
import org.vcell.restq.v2.problems.ProblemException;
import org.vcell.util.DataAccessException;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.User;

/**
 * The name of a BioModel or MathModel version: {@code GET} and {@code PUT …/version-name}
 * (docs/api-v2-database-families-design.md §2.10). A version with a name is an Official version; one without is a Backup
 * version, or one from before names (before VCell 8.4), which counts as Official.
 *
 * <h2>Rules</h2>
 * <ul>
 *   <li><b>Read</b>: whoever can read the version, as for its curation state; anyone else gets 404, as for a version
 *       that does not exist.</li>
 *   <li><b>Replace</b>: the owner only. A reader who is not the owner gets 403 {@code forbidden}, administrators
 *       included; a caller who cannot read the version gets 404.</li>
 *   <li>A request with no name removes the name. The name the version already has answers 200 and changes nothing
 *       (the {@code PUT} is repeatable, style §1.1).</li>
 *   <li>An archived or published version is frozen, and a version saved before 2005 has no {@code vc_softwareversion}
 *       row to keep a name in: a change to either answers 409 {@code version-name-locked}.</li>
 *   <li>The update is one statement on one row, which changes the name only while the version is current, so a version
 *       archived or published since it was read stays as it was (409). The last of two concurrent renames wins, as for
 *       any setting.</li>
 * </ul>
 *
 * <p>The name changes nothing else: the version's content, its cached VCML (which holds no name) and its key stay as
 * they are, so a rename is not a save.
 */
@ApplicationScoped
public class VersionNameService {

    private static final Logger lg = LogManager.getLogger(VersionNameService.class);

    /** The detail of a change to a frozen version. */
    static final String FROZEN_DETAIL = "%s %s is %s, so its name cannot change.";

    /** The detail of a change to a version saved before 2005. */
    static final String UNNAMEABLE_DETAIL = "%s %s was saved before VCell kept a record of each version, so it cannot "
            + "be named. Save it again to make a version that can be.";

    private final AgroalConnectionFactory connectionFactory;

    @Inject
    AccessPolicy accessPolicy;

    public VersionNameService(AgroalConnectionFactory connectionFactory) {
        this.connectionFactory = connectionFactory;
    }

    /** The version's name. {@code caller} is null for an anonymous caller. */
    public VersionName get(User caller, DocumentType type, String id) throws DataAccessException {
        KeyValue key = VersionNameService.validId(type, id);
        this.requireReadable(caller, type, key);
        return VersionNameMapper.toDto(this.requireRow(type, key).givenName());
    }

    /** Replace the version's name; {@code caller} is the linked, signed-in user. */
    public VersionName replace(User caller, DocumentType type, String id, VersionName requested) throws DataAccessException {
        KeyValue key = VersionNameService.validId(type, id);
        List<FieldError> errors = VersionNameMapper.validateRequest(requested);
        if (!errors.isEmpty()) {
            throw new ProblemException(ProblemType.VALIDATION_FAILED, "The version name is not valid.", errors);
        }
        String name = requested.name();
        this.requireReadable(caller, type, key);
        DocumentVersionName.Row row = this.requireRow(type, key);
        switch (DocumentVersionName.outcome(row, caller.getID(), name)) {
            case NOT_OWNER -> throw new ProblemException(ProblemType.FORBIDDEN,
                    "Only the owner of " + type.label + " " + id + " can name it.");
            case UNCHANGED -> {
                return VersionNameMapper.toDto(row.givenName());
            }
            case UNNAMEABLE -> throw new ProblemException(ProblemType.VERSION_NAME_LOCKED,
                    String.format(UNNAMEABLE_DETAIL, type.label, id));
            case FROZEN -> throw VersionNameService.frozen(type, key, row);
            case CHANGE -> this.write(type, key, name);
        }
        lg.info("version name: {} {} {} by user {} ({})", type.label, id, null == name ? "unnamed" : "named",
                caller.getName(), caller.getID());
        return VersionNameMapper.toDto(this.requireRow(type, key).givenName());
    }

    // ------------------------------------------------------------------ helpers

    private static ProblemException frozen(DocumentType type, KeyValue key, DocumentVersionName.Row row) {
        return new ProblemException(ProblemType.VERSION_NAME_LOCKED, String.format(FROZEN_DETAIL, type.label, key,
                row.versionFlag().isPublished() ? "published" : "archived"));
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
            case BIOMODEL -> this.accessPolicy.canReadBioModel(caller, key);
            case MATHMODEL -> this.accessPolicy.canReadMathModel(caller, key);
        };
        if (!readable) {
            throw VersionNameService.notFound(type, key.toString());
        }
    }

    private DocumentVersionName.Row requireRow(DocumentType type, KeyValue key) throws DataAccessException {
        Object lock = new Object();
        Connection con = null;
        try {
            con = this.connectionFactory.getConnection(lock);
            DocumentVersionName.Row row = DocumentVersionName.read(con, type.versionableType, key);
            con.commit();
            if (null == row) {
                throw VersionNameService.notFound(type, key.toString()); // deleted since the access check
            }
            return row;
        } catch (SQLException e) {
            throw new DataAccessException("reading the version name failed: " + e.getMessage(), e);
        } finally {
            this.release(con, lock);
        }
    }

    private void write(DocumentType type, KeyValue key, String name) throws DataAccessException {
        Object lock = new Object();
        Connection con = null;
        try {
            con = this.connectionFactory.getConnection(lock);
            int changed = DocumentVersionName.write(con, type.versionableType, key, name, this.connectionFactory.getDatabaseSyntax());
            con.commit();
            if (0 < changed) {
                return;
            }
            // since it was read, the version was deleted, archived or published: read it again to say which
            DocumentVersionName.Row row = DocumentVersionName.read(con, type.versionableType, key);
            con.commit();
            if (null == row) {
                throw VersionNameService.notFound(type, key.toString());
            }
            throw VersionNameService.frozen(type, key, row);
        } catch (SQLException e) {
            VersionNameService.rollback(con);
            throw new DataAccessException("storing the version name failed: " + e.getMessage(), e);
        } finally {
            this.release(con, lock);
        }
    }

    private void release(Connection con, Object lock) {
        if (null == con) {
            return;
        }
        try {
            this.connectionFactory.release(con, lock);
        } catch (SQLException e) {
            lg.warn("releasing a connection failed: " + e.getMessage(), e);
        }
    }

    private static void rollback(Connection con) {
        if (null == con) {
            return;
        }
        try {
            con.rollback();
        } catch (SQLException e) {
            lg.warn("rolling back failed: " + e.getMessage(), e);
        }
    }

    private static ProblemException notFound(DocumentType type, String id) {
        return new ProblemException(ProblemType.NOT_FOUND, "No " + type.label + " " + id + " that you can read.");
    }
}
