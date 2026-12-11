package org.vcell.restq.v2.dictionary;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

import cbit.vcell.model.DBFormalSpecies;
import cbit.vcell.model.FormalSpeciesType;
import cbit.vcell.model.ReactionQuerySpec;
import cbit.vcell.model.ReactionStepInfo;
import cbit.vcell.modeldb.BioModelTable;
import cbit.vcell.modeldb.DatabaseServerImpl;
import cbit.vcell.modeldb.ModelTable;
import cbit.vcell.modeldb.ReactStepTable;
import cbit.vcell.modeldb.SpeciesContextModelTable;
import cbit.vcell.modeldb.UserTable;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.vcell.access.AccessPolicy;
import org.vcell.access.AccessPolicy.ListPredicate;
import org.vcell.access.AccessPolicy.ListScope;
import org.vcell.api.dto.dictionary.DictionaryCompounds;
import org.vcell.api.dto.dictionary.DictionaryEnzymes;
import org.vcell.api.dto.dictionary.DictionaryProteins;
import org.vcell.api.dto.dictionary.ModelReactions;
import org.vcell.api.dto.dictionary.ReactionSources;
import org.vcell.api.dto.dictionary.SpeciesNameMatches;
import org.vcell.api.dto.problem.FieldError;
import org.vcell.api.dto.problem.ProblemType;
import org.vcell.api.mapping.dictionary.DictionaryRequests;
import org.vcell.api.mapping.dictionary.DictionarySpeciesMapper;
import org.vcell.api.mapping.dictionary.SpeciesNameMatchesMapper;
import org.vcell.api.mapping.dictionary.ModelReactionMapper;
import org.vcell.api.mapping.dictionary.ReactionSearchMapper;
import org.vcell.api.mapping.dictionary.ReactionSearchMapper.ReactionSearch;
import org.vcell.api.mapping.dictionary.ReactionSourceMapper;
import org.vcell.api.mapping.simulations.SimulationIds;
import org.vcell.restq.db.AgroalConnectionFactory;
import org.vcell.restq.v2.problems.ProblemException;
import org.vcell.util.DataAccessException;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.SpecialUser;
import org.vcell.util.document.User;
import org.vcell.util.document.VersionableType;

/**
 * The species and reaction dictionary, thin v2 (docs/api-v2-database-families-design.md §2.9): the RPC methods
 * {@code getDatabaseSpecies} (B9, both its dictionary search and its species-name search of BioModels),
 * {@code getUserReactionDescriptions} (B18), {@code getReactionStepInfos} (B13) and {@code getReactionStepAsModel}
 * (B12), with the same semantics, through the same server code where it is usable on both databases.
 *
 * <ul>
 *   <li><b>Callers:</b> signed in with a linked VCell account, as RPC (none of these is in its guest allowlist). The
 *       searches act as that user with the claims the database gives it ({@link AccessPolicy#rolesOf}), as RPC's
 *       {@code SpecialUser} does, so support staff see what RPC shows them.</li>
 *   <li><b>Reactions</b> (B18, B13) are those in BioModel versions the caller can read, by the version's own access
 *       ({@code DatabasePolicySQL.enforceOwnershipSelect}, as RPC). An administrator's search is a user's search.</li>
 *   <li><b>A reaction's model</b> (B12) is readable when the caller can read a BioModel version that links it
 *       ({@link AccessPolicy#canReadPhysiology}), never by the model row's own privacy, which is not maintained when
 *       a BioModel is shared or published.</li>
 *   <li><b>Species-name matches</b> (B9 b) list only the BioModel versions the caller can read
 *       ({@link AccessPolicy#listPredicate}); RPC listed every matching version, readable or not. The patterns match
 *       case-insensitively: RPC lowered the names but not the patterns, so a pattern with a capital matched nothing.</li>
 *   <li><b>Bounds:</b> every result is capped ({@code limit}) and says when it was cut ({@code truncated}). The
 *       dictionary search's {@code limit} counts names, as RPC's {@code rowLimit} does.</li>
 * </ul>
 */
@ApplicationScoped
public class DictionaryService {

    private static final Logger lg = LogManager.getLogger(DictionaryService.class);

    /** Longest name pattern, in characters (the stored names are at most 255). */
    static final int MAX_PATTERN = 255;
    static final int SPECIES_LIMIT_DEFAULT = 200, SPECIES_LIMIT_MAX = 1000;
    static final int MATCHES_LIMIT_DEFAULT = 1000, MATCHES_LIMIT_MAX = 10_000;
    static final int MAX_SPECIES_NAMES = 20;
    static final int REACTIONS_LIMIT_DEFAULT = 1000, REACTIONS_LIMIT_MAX = 5000;
    static final int MAX_REACTION_IDS = 200;
    /** Rows fetched per round trip by the reaction search. */
    private static final int REACTION_FETCH_SIZE = 500;

    private final AgroalConnectionFactory connectionFactory;
    private final DatabaseServerImpl databaseServer;

    @Inject
    AccessPolicy accessPolicy;

    public DictionaryService(AgroalConnectionFactory connectionFactory) throws DataAccessException {
        this.connectionFactory = connectionFactory;
        this.databaseServer = new DatabaseServerImpl(connectionFactory, connectionFactory.getKeyFactory());
    }

    // ------------------------------------------------------------------ B9 a: the dictionary entries

    public DictionaryCompounds compounds(User caller, String pattern, List<String> fields, String scope, String limit)
            throws DataAccessException {
        Search s = search(FormalSpeciesType.compound, pattern, fields, scope, limit);
        DBFormalSpecies[] found = s.run(caller);
        return DictionarySpeciesMapper.compounds(found, s.truncated(found));
    }

    public DictionaryEnzymes enzymes(User caller, String pattern, List<String> fields, String scope, String limit)
            throws DataAccessException {
        Search s = search(FormalSpeciesType.enzyme, pattern, fields, scope, limit);
        DBFormalSpecies[] found = s.run(caller);
        return DictionarySpeciesMapper.enzymes(found, s.truncated(found));
    }

    public DictionaryProteins proteins(User caller, String pattern, List<String> fields, String scope, String limit)
            throws DataAccessException {
        Search s = search(FormalSpeciesType.protein, pattern, fields, scope, limit);
        DBFormalSpecies[] found = s.run(caller);
        return DictionarySpeciesMapper.proteins(found, s.truncated(found));
    }

    /** One validated dictionary search. */
    private static final class Search {
        private final DatabaseServerImpl db;
        private final FormalSpeciesType type;
        private final String pattern;
        private final int restrict;
        private final String scope;
        private final int limit;

        Search(DatabaseServerImpl db, FormalSpeciesType type, String pattern, int restrict, String scope, int limit) {
            this.db = db;
            this.type = type;
            this.pattern = pattern;
            this.restrict = restrict;
            this.scope = scope;
            this.limit = limit;
        }

        DBFormalSpecies[] run(User caller) throws DataAccessException {
            return db.getDatabaseSpecies(caller, pattern, DictionarySpeciesMapper.isBound(scope), type, restrict, limit,
                    DictionarySpeciesMapper.onlyUser(scope));
        }

        /** As the desktop decides it (SpeciesQueryPanel): the names read reached the row limit. */
        boolean truncated(DBFormalSpecies[] found) {
            return DictionarySpeciesMapper.nameCount(found) >= limit;
        }
    }

    private Search search(FormalSpeciesType type, String pattern, List<String> fields, String scope, String limit) {
        List<FieldError> errors = new ArrayList<>();
        checkPattern("pattern", pattern, errors);
        List<String> fieldNames = fields == null || fields.isEmpty()
                ? List.copyOf(DictionarySpeciesMapper.fieldsOf(type).keySet()) : fields;
        for (String f : fieldNames) {
            if (!DictionarySpeciesMapper.fieldsOf(type).containsKey(f)) {
                errors.add(DictionaryRequests.invalid("field", FieldError.INVALID_VALUE, "'" + f + "' is not a " + type.getName()
                        + " field; use one of " + DictionarySpeciesMapper.fieldsOf(type).keySet() + "."));
            }
        }
        String sc = scope == null ? DictionarySpeciesMapper.SCOPE_ALL : scope;
        if (!DictionarySpeciesMapper.SCOPES.contains(sc)) {
            errors.add(DictionaryRequests.invalid("scope", FieldError.INVALID_VALUE, "Use one of " + DictionarySpeciesMapper.SCOPES + "."));
        }
        int lim = limit("limit", limit, SPECIES_LIMIT_DEFAULT, SPECIES_LIMIT_MAX, errors);
        refuse(errors);
        return new Search(databaseServer, type, pattern, DictionarySpeciesMapper.restrictSearch(type, fieldNames), sc, lim);
    }

    // ------------------------------------------------------------------ B9 b: BioModels by species names

    public SpeciesNameMatches speciesNameMatches(User caller, List<String> speciesNames, String limit)
            throws DataAccessException {
        List<FieldError> errors = new ArrayList<>();
        List<String> names = speciesNames == null ? List.of() : speciesNames;
        if (names.isEmpty()) {
            errors.add(DictionaryRequests.invalid("speciesName", FieldError.REQUIRED, "Give at least one species name pattern."));
        } else if (names.size() > MAX_SPECIES_NAMES) {
            errors.add(DictionaryRequests.invalid("speciesName", FieldError.TOO_MANY, "At most " + MAX_SPECIES_NAMES + " patterns."));
        }
        for (String n : names) {
            checkPattern("speciesName", n, errors);
        }
        int lim = limit("limit", limit, MATCHES_LIMIT_DEFAULT, MATCHES_LIMIT_MAX, errors);
        refuse(errors);

        ListPredicate readable = accessPolicy.listPredicate(caller, VersionableType.BioModelMetaData, "d",
                EnumSet.allOf(ListScope.class));
        BioModelTable bm = BioModelTable.table;
        SpeciesContextModelTable sc = SpeciesContextModelTable.table;
        StringBuilder sql = new StringBuilder("SELECT d.").append(bm.id.getUnqualifiedColName())
                .append(" FROM ").append(bm.getTableName()).append(" d WHERE ").append(readable.sql());
        for (int i = 0; i < names.size(); i++) {
            sql.append(" AND EXISTS (SELECT 1 FROM ").append(sc.getTableName()).append(" sc WHERE sc.")
                    .append(sc.modelRef.getUnqualifiedColName()).append(" = d.").append(bm.modelRef.getUnqualifiedColName())
                    .append(" AND LOWER(sc.").append(sc.name.getUnqualifiedColName()).append(") LIKE LOWER(?) ESCAPE '/')");
        }
        sql.append(" ORDER BY d.").append(bm.id.getUnqualifiedColName()).append(" DESC");
        return read(con -> {
            List<String> ids = new ArrayList<>();
            boolean truncated = false;
            try (PreparedStatement ps = con.prepareStatement(sql.toString())) {
                int next = readable.bind(ps, 1);
                for (String n : names) {
                    ps.setString(next++, n);
                }
                ps.setMaxRows(lim + 1);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        if (ids.size() == lim) {
                            truncated = true;
                            break;
                        }
                        ids.add(rs.getBigDecimal(1).toPlainString());
                    }
                }
            }
            return SpeciesNameMatchesMapper.of(ids, truncated);
        });
    }

    // ------------------------------------------------------------------ B18: reactions in readable BioModels

    public ModelReactions reactions(User caller, ReactionSearch search, String limit) throws DataAccessException {
        List<FieldError> errors = new ArrayList<>();
        optionalPattern("participantName", search.participantName(), errors);
        optionalPattern("reactantName", search.reactantName(), errors);
        optionalPattern("catalystName", search.catalystName(), errors);
        optionalPattern("productName", search.productName(), errors);
        optionalId("participantDictionaryId", search.participantDictionaryId(), errors);
        optionalId("reactantDictionaryId", search.reactantDictionaryId(), errors);
        optionalId("catalystDictionaryId", search.catalystDictionaryId(), errors);
        optionalId("productDictionaryId", search.productDictionaryId(), errors);
        if (search.anyParticipant() && search.byRole()) {
            errors.add(DictionaryRequests.invalid(search.participantName() != null ? "participantName" : "participantDictionaryId",
                    FieldError.INVALID_VALUE, "Search any participant, or species by role (reactant, catalyst, "
                    + "product), not both."));
        }
        int lim = limit("limit", limit, REACTIONS_LIMIT_DEFAULT, REACTIONS_LIMIT_MAX, errors);
        refuse(errors);
        ReactionQuerySpec spec = ReactionSearchMapper.toQuerySpec(search);
        User asUser = withClaims(caller);
        String sql = ReactStepTable.table.getSQLUserReactionListQuery(spec, asUser, connectionFactory.getDatabaseSyntax());
        return read(con -> {
            try (Statement stmt = con.createStatement()) {
                // stream the participant rows: PostgreSQL would otherwise read the whole result before the first row
                stmt.setFetchSize(REACTION_FETCH_SIZE);
                ResultSet rs = stmt.executeQuery(sql);
                ReactStepTable.UserReactionList list = ReactStepTable.table.getUserReactionList(rs, lim);
                return ModelReactionMapper.toWire(list.reactions(), list.truncated());
            }
        });
    }

    // ------------------------------------------------------------------ B13: the BioModels that contain reactions

    public ReactionSources reactionSources(User caller, List<String> reactionIds) throws DataAccessException {
        List<FieldError> errors = new ArrayList<>();
        List<String> ids = reactionIds == null ? List.of() : reactionIds;
        if (ids.isEmpty()) {
            errors.add(DictionaryRequests.invalid("reactionId", FieldError.REQUIRED, "Give at least one reaction id."));
        } else if (ids.size() > MAX_REACTION_IDS) {
            errors.add(DictionaryRequests.invalid("reactionId", FieldError.TOO_MANY, "At most " + MAX_REACTION_IDS
                    + " reaction ids; split the request."));
        }
        for (String id : ids) {
            optionalId("reactionId", id == null ? "" : id, errors);
        }
        refuse(errors);
        KeyValue[] keys = ids.stream().distinct().map(KeyValue::new).toArray(KeyValue[]::new);
        ReactionStepInfo[] infos = databaseServer.getReactionStepInfos(withClaims(caller), keys);
        return ReactionSourceMapper.toWire(infos);
    }

    // ------------------------------------------------------------------ B12: a reaction's model, as VCML

    /** The VCML {@code <Model>} of the physiology that contains reaction {@code reactionId}. */
    public String reactionModelVcml(User caller, String reactionId) throws DataAccessException {
        List<FieldError> errors = SimulationIds.validate("reactionId", reactionId);
        refuse(errors);
        long key = Long.parseLong(reactionId);
        Object[] found = read(con -> {
            ReactStepTable rs = ReactStepTable.table;
            ModelTable m = ModelTable.table;
            UserTable u = UserTable.table;
            String sql = "SELECT r." + rs.modelRef.getUnqualifiedColName() + ", m." + m.ownerRef.getUnqualifiedColName()
                    + ", u." + u.userid.getUnqualifiedColName()
                    + " FROM " + rs.getTableName() + " r, " + m.getTableName() + " m, " + u.getTableName() + " u"
                    + " WHERE r." + rs.id.getUnqualifiedColName() + " = ? AND m." + m.id.getUnqualifiedColName()
                    + " = r." + rs.modelRef.getUnqualifiedColName() + " AND u." + u.id.getUnqualifiedColName()
                    + " = m." + m.ownerRef.getUnqualifiedColName();
            try (PreparedStatement ps = con.prepareStatement(sql)) {
                ps.setLong(1, key);
                try (ResultSet r = ps.executeQuery()) {
                    if (!r.next()) {
                        return null;
                    }
                    // the model's key and its owner
                    return new Object[]{new KeyValue(r.getBigDecimal(1)),
                            new User(r.getString(3), new KeyValue(r.getBigDecimal(2)))};
                }
            }
        });
        if (found == null || !accessPolicy.canReadPhysiology(caller, (KeyValue) found[0])) {
            throw new ProblemException(ProblemType.NOT_FOUND, "No reaction " + reactionId + " that you can read.");
        }
        // the access was decided above, by reach; the model is loaded as its owner
        return databaseServer.getReactionStepAsModel((User) found[1], new KeyValue(reactionId));
    }

    // ------------------------------------------------------------------ helpers

    /** The caller with the claims the database gives it, as RPC's {@code SpecialUser}. */
    private User withClaims(User caller) throws DataAccessException {
        Set<SpecialUser.SPECIAL_CLAIM> roles = accessPolicy.rolesOf(caller);
        return new SpecialUser(caller.getName(), caller.getID(), roles.toArray(new SpecialUser.SPECIAL_CLAIM[0]));
    }

    private static void checkPattern(String name, String pattern, List<FieldError> errors) {
        if (pattern == null || pattern.isEmpty()) {
            errors.add(DictionaryRequests.invalid(name, FieldError.REQUIRED, "Give a name pattern."));
        } else if (pattern.length() > MAX_PATTERN) {
            errors.add(DictionaryRequests.invalid(name, FieldError.TOO_LONG, "At most " + MAX_PATTERN + " characters."));
        } else if (!escapesAreValid(pattern)) {
            errors.add(DictionaryRequests.invalid(name, FieldError.INVALID_VALUE,
                    "'/' escapes the next character, which must be '%', '_' or '/'; write '//' for a slash."));
        }
    }

    /**
     * Whether every {@code /} in a pattern of the searches that use {@code ESCAPE '/'} (the dictionary entries and
     * the species-name matches) precedes {@code %}, {@code _} or {@code /}: Oracle refuses any other escape
     * (ORA-01424), PostgreSQL a trailing one. Reaction names have no escape character, so a slash there is literal.
     */
    static boolean escapesAreValid(String pattern) {
        for (int i = 0; i < pattern.length(); i++) {
            if (pattern.charAt(i) == '/') {
                if (i + 1 >= pattern.length() || "%_/".indexOf(pattern.charAt(i + 1)) < 0) {
                    return false;
                }
                i++;
            }
        }
        return true;
    }

    private static void optionalPattern(String name, String pattern, List<FieldError> errors) {
        if (pattern != null && pattern.length() > MAX_PATTERN) {
            errors.add(DictionaryRequests.invalid(name, FieldError.TOO_LONG, "At most " + MAX_PATTERN + " characters."));
        }
    }

    private static void optionalId(String name, String id, List<FieldError> errors) {
        if (id != null && !SimulationIds.isKey(id)) {
            errors.add(DictionaryRequests.invalid(name, FieldError.INVALID_ID, "Not an id: a positive whole number."));
        }
    }

    private static int limit(String name, String value, int dflt, int max, List<FieldError> errors) {
        if (value == null) {
            return dflt;
        }
        int n;
        try {
            n = Integer.parseInt(value.trim());
        } catch (NumberFormatException e) {
            errors.add(DictionaryRequests.invalid(name, FieldError.INVALID_VALUE, "Not a whole number."));
            return dflt;
        }
        if (n < 1 || n > max) {
            errors.add(DictionaryRequests.invalid(name, FieldError.OUT_OF_RANGE, "From 1 to " + max + "."));
            return dflt;
        }
        return n;
    }

    private static void refuse(List<FieldError> errors) {
        if (!errors.isEmpty()) {
            throw new ProblemException(ProblemType.VALIDATION_FAILED, "The search is not valid.", errors);
        }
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
            throw new DataAccessException("reading the dictionary failed: " + e.getMessage(), e);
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
}
