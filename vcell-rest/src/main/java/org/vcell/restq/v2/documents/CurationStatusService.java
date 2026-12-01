package org.vcell.restq.v2.documents;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.List;

import cbit.vcell.modeldb.DatabaseServerImpl;
import cbit.vcell.modeldb.DocumentCurationRow;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.vcell.access.AccessPolicy;
import org.vcell.api.dto.documents.CurationState;
import org.vcell.api.dto.documents.CurationStatus;
import org.vcell.api.dto.problem.FieldError;
import org.vcell.api.dto.problem.ProblemType;
import org.vcell.api.mapping.documents.CurationStatusMapper;
import org.vcell.api.mapping.simulations.SimulationIds;
import org.vcell.restq.db.AgroalConnectionFactory;
import org.vcell.restq.v2.problems.ProblemException;
import org.vcell.util.DataAccessException;
import org.vcell.util.document.BioModelInfo;
import org.vcell.util.document.CurateSpec;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.MathModelInfo;
import org.vcell.util.document.User;
import org.vcell.util.document.VersionableType;

/**
 * The curation state of a BioModel or MathModel version: {@code GET} and {@code PUT …/curation-status}
 * (docs/api-v2-database-families-design.md §2.1 #9-#12, §2.5, §2.7; build step 4a).
 *
 * <h2>Rules</h2>
 * <ul>
 *   <li><b>Read</b>: whoever can read the version ({@link AccessPolicy#canReadBioModel} /
 *       {@link AccessPolicy#canReadMathModel}: owner, group members, anyone if public, administrators); anyone else
 *       gets 404, as for a version that does not exist.</li>
 *   <li><b>Replace</b>: the owner only. A reader who is not the owner gets 403 {@code forbidden}, administrators
 *       included (P4-24); a caller who cannot read the version gets 404.</li>
 *   <li>The same state again answers 200 and changes nothing (the {@code PUT} is repeatable, style §1.1).</li>
 *   <li>{@code current} to {@code archived} is the one change made here, through
 *       {@link DatabaseServerImpl#curate} with {@link CurateSpec#ARCHIVE}, the method RPC's {@code curate} (B2) calls,
 *       so the archive rule lives in one place ({@code DbDriver.curate}: owner only, from {@code current} only).
 *       That method sets {@code versionFlag} and deletes the version's cached VCML row
 *       ({@code vc_biomodelxml} / {@code vc_mathmodelxml}) in one transaction ({@code DBTopLevel.curate}), as
 *       docs/database-design-patterns.md "Cached VCML" requires of an in-place edit of a saved version. Its update
 *       is a compare-and-set on the flag it read, so a lost race is refused, never applied: lost to another
 *       archive, this answers 200 (the state asked for is stored); lost to a curator's publish, 409
 *       {@code curation-transition}.</li>
 *   <li>{@code published} is never accepted (Q-2): a curator publishes through the publication workflow. It and any
 *       backward step answer 409 {@code curation-transition}, with a {@code detail} naming the allowed step.
 *       {@link CurateSpec#PUBLISH} is never sent from here.</li>
 * </ul>
 *
 * <p>The owner and state are read from the version row ({@link DocumentCurationRow}), never from cached VCML.
 */
@ApplicationScoped
public class CurationStatusService {

    private static final Logger lg = LogManager.getLogger(CurationStatusService.class);

    /** The two document types with a curation state. */
    public enum DocumentType {
        BIOMODEL(VersionableType.BioModelMetaData, "BioModel", "bioModelId"),
        MATHMODEL(VersionableType.MathModelMetaData, "MathModel", "mathModelId");

        final VersionableType versionableType;
        final String label;
        final String pathParameter;

        DocumentType(VersionableType versionableType, String label, String pathParameter) {
            this.versionableType = versionableType;
            this.label = label;
            this.pathParameter = pathParameter;
        }
    }

    /** The detail of a refused {@code published}. */
    static final String PUBLISH_DETAIL = "A %s version is published by a curator through the publication workflow "
            + "(/api/v1/publications), never through this resource. To prepare it for publication, share it with "
            + "everyone, archive it (state 'archived'), and ask a curator to publish it with its publication.";

    /** The detail of a backward step. */
    static final String BACKWARD_DETAIL = "%s %s is '%s' and cannot be set back to '%s': curation cannot be undone "
            + "(only a VCell administrator can, on request). The only change this resource makes is from 'current' "
            + "to 'archived'.";

    private final AgroalConnectionFactory connectionFactory;
    private final DatabaseServerImpl databaseServer;

    @Inject
    AccessPolicy accessPolicy;

    public CurationStatusService(AgroalConnectionFactory connectionFactory) throws DataAccessException {
        this.connectionFactory = connectionFactory;
        this.databaseServer = new DatabaseServerImpl(connectionFactory, connectionFactory.getKeyFactory());
    }

    /** #9, #11: the version's curation state. {@code caller} is null for an anonymous caller. */
    public CurationStatus get(User caller, DocumentType type, String id) throws DataAccessException {
        KeyValue key = validId(type, id);
        requireReadable(caller, type, key);
        return CurationStatusMapper.toDto(requireRow(type, key).versionFlag());
    }

    /** #10, #12: replace the version's curation state; {@code caller} is the linked, signed-in user. */
    public CurationStatus replace(User caller, DocumentType type, String id, CurationStatus requested) throws DataAccessException {
        KeyValue key = validId(type, id);
        CurationState target = validState(requested);
        requireReadable(caller, type, key);
        DocumentCurationRow.Row row = requireRow(type, key);
        if (!row.ownerKey().equals(caller.getID())) {
            throw new ProblemException(ProblemType.FORBIDDEN,
                    "Only the owner of " + type.label + " " + id + " can change its curation state.");
        }
        CurationState current = CurationStatusMapper.stateOf(row.versionFlag());
        if (current == target) {
            return CurationStatusMapper.toDto(row.versionFlag());
        }
        if (target == CurationState.PUBLISHED) {
            throw new ProblemException(ProblemType.CURATION_TRANSITION, String.format(PUBLISH_DETAIL, type.label));
        }
        if (current != CurationState.CURRENT || target != CurationState.ARCHIVED) {
            throw new ProblemException(ProblemType.CURATION_TRANSITION,
                    String.format(BACKWARD_DETAIL, type.label, id, current.value(), target.value()));
        }
        return archive(caller, type, key, id);
    }

    private CurationStatus archive(User caller, DocumentType type, KeyValue key, String id) throws DataAccessException {
        CurateSpec spec = switch (type) {
            case BIOMODEL -> {
                BioModelInfo info = databaseServer.getBioModelInfo(caller, key);
                yield info == null ? null : new CurateSpec(info, CurateSpec.ARCHIVE);
            }
            case MATHMODEL -> {
                MathModelInfo info = databaseServer.getMathModelInfo(caller, key);
                yield info == null ? null : new CurateSpec(info, CurateSpec.ARCHIVE);
            }
        };
        if (spec == null) {
            throw notFound(type, id); // deleted since the row was read
        }
        try {
            databaseServer.curate(caller, spec);
        } catch (DataAccessException e) {
            // DbDriver.curate refuses an archive whose version stopped being current after it was read (its update is
            // a compare-and-set on versionFlag). Lost to a concurrent archive: the state asked for is stored, so 200
            // and the PUT stays repeatable. Lost to a curator's publish: 'archived' is now a step back (§2.7), 409.
            // Anything else (the version is still current) was a real failure and stays 500.
            DocumentCurationRow.Row now = readRow(type, key);
            if (now == null) {
                throw notFound(type, id);
            }
            CurationState stored = CurationStatusMapper.stateOf(now.versionFlag());
            if (stored == CurationState.ARCHIVED) {
                return CurationStatusMapper.toDto(now.versionFlag());
            }
            if (stored == CurationState.PUBLISHED) {
                throw new ProblemException(ProblemType.CURATION_TRANSITION, String.format(BACKWARD_DETAIL, type.label, id,
                        stored.value(), CurationState.ARCHIVED.value()));
            }
            throw e;
        }
        lg.info("curation: {} {} current -> archived by user {} ({})", type.label, id, caller.getName(), caller.getID());
        return CurationStatusMapper.toDto(requireRow(type, key).versionFlag());
    }

    // ------------------------------------------------------------------ helpers

    private static KeyValue validId(DocumentType type, String id) {
        List<FieldError> errors = SimulationIds.validate(type.pathParameter, id);
        if (!errors.isEmpty()) {
            throw new ProblemException(ProblemType.VALIDATION_FAILED, "An id in the path is not valid.", errors);
        }
        return new KeyValue(id);
    }

    private static CurationState validState(CurationStatus requested) {
        List<FieldError> errors = CurationStatusMapper.validateRequest(requested);
        if (!errors.isEmpty()) {
            throw new ProblemException(ProblemType.VALIDATION_FAILED, "The curation state is missing or not valid.", errors);
        }
        return requested.state();
    }

    private void requireReadable(User caller, DocumentType type, KeyValue key) throws DataAccessException {
        boolean readable = switch (type) {
            case BIOMODEL -> accessPolicy.canReadBioModel(caller, key);
            case MATHMODEL -> accessPolicy.canReadMathModel(caller, key);
        };
        if (!readable) {
            throw notFound(type, key.toString());
        }
    }

    private DocumentCurationRow.Row requireRow(DocumentType type, KeyValue key) throws DataAccessException {
        DocumentCurationRow.Row row = readRow(type, key);
        if (row == null) {
            throw notFound(type, key.toString()); // deleted since the access check
        }
        return row;
    }

    private DocumentCurationRow.Row readRow(DocumentType type, KeyValue key) throws DataAccessException {
        Object lock = new Object();
        Connection con = null;
        try {
            con = connectionFactory.getConnection(lock);
            DocumentCurationRow.Row row = DocumentCurationRow.read(con, type.versionableType, key);
            con.commit();
            return row;
        } catch (SQLException e) {
            throw new DataAccessException("reading the curation state failed: " + e.getMessage(), e);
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
}
