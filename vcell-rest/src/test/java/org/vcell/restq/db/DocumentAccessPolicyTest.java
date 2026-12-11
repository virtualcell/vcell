package org.vcell.restq.db;

import cbit.vcell.biomodel.BioModel;
import cbit.vcell.modeldb.DatabaseServerImpl;
import cbit.vcell.resource.PropertyLoader;
import cbit.vcell.xml.XMLSource;
import cbit.vcell.xml.XmlHelper;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.vcell.access.AccessPolicy;
import org.vcell.access.AccessPolicy.ListPredicate;
import org.vcell.access.AccessPolicy.ListScope;
import org.vcell.api.dto.documents.AccessVisibility;
import org.vcell.api.dto.documents.CurationState;
import org.vcell.api.dto.documents.CurationStatus;
import org.vcell.api.dto.documents.DocumentAccess;
import org.vcell.api.dto.problem.ProblemType;
import org.vcell.restq.TestEndpointUtils;
import org.vcell.restq.config.CDIVCellConfigProvider;
import org.vcell.restq.v2.documents.CurationStatusService;
import org.vcell.restq.v2.documents.DocumentAccessService;
import org.vcell.restq.v2.documents.DocumentGeometriesService;
import org.vcell.restq.v2.problems.ProblemException;
import org.vcell.restq.v2.simulations.SimulationRunStatusService;
import org.vcell.restq.v2.simulations.SimulationRunsService;
import org.vcell.util.BigString;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.SpecialUser;
import org.vcell.util.document.User;
import org.vcell.util.document.VersionableType;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@link AccessPolicy}'s document rules (docs/api-v2-documents-design.md §5.3, build step 2) on the real schema
 * (init.sql, PostgreSQL), on a BioModel saved and shared through the path RPC and v1 use ({@link DatabaseServerImpl}
 * {@code saveBioModel}, {@code groupAddUser}, {@code groupSetPublic}): the desktop's "grant support access" adds the
 * support account to the version's group, and Q-12 then lets a support-staff caller read it, never change it. The
 * full matrix for the four types is {@code DocumentAccessSqlTest} in vcell-server, on Oracle and PostgreSQL.
 *
 * <p>Users from init.sql: randomUser (5) owns the document; vcellNagios (3) is given the {@code vcellSupport} claim
 * here (a row in {@code vc_specialusers}, removed afterwards); vcellguest (140220477) is another user; Administrator
 * (2) is an admin; VCellSupport (4) is the support account.
 */
@QuarkusTest
public class DocumentAccessPolicyTest {

    private static final User OWNER = TestEndpointUtils.randomUser;
    private static final User SUPPORT = TestEndpointUtils.vcellNagiosUser;
    private static final User OTHER = new User("vcellguest", new KeyValue("140220477"));
    private static final User ADMIN = TestEndpointUtils.administratorUser;
    private static final User SUPPORT_ACCOUNT = TestEndpointUtils.vcellSupportUser;
    private static final long SUPPORT_CLAIM_ROW = 910900;

    @Inject
    AgroalConnectionFactory agroalConnectionFactory;

    // the application's services and their shared policy, for the reach and no-change checks of Q-12
    @Inject
    AccessPolicy accessPolicy;
    @Inject
    SimulationRunsService runs;
    @Inject
    SimulationRunStatusService runStatuses;
    @Inject
    DocumentGeometriesService documentGeometries;
    @Inject
    DocumentAccessService documentAccess;
    @Inject
    CurationStatusService curation;

    /**
     * Support staff for the services test: a user of its own, made for it, so no decision another test class left in
     * the application's policy cache (TTL 60 s) answers for it.
     */
    private static final User REACH_SUPPORT = new User("q12ReachSupport", new KeyValue("910901"));
    private static final long REACH_SUPPORT_CLAIM_ROW = 910902;
    private static final long REACH_SUPPORT_STRAY_GROUP_ROW = 910903;

    private DatabaseServerImpl server;
    private DocumentRows rows;

    @BeforeAll
    public static void setupConfig() {
        PropertyLoader.setConfigProvider(new CDIVCellConfigProvider());
    }

    @BeforeEach
    public void setup() throws Exception {
        server = new DatabaseServerImpl(agroalConnectionFactory, agroalConnectionFactory.getKeyFactory());
        rows = new DocumentRows(agroalConnectionFactory);
        TestEndpointUtils.clearAllBioModelEntries(agroalConnectionFactory);
        rows.execute("DELETE FROM vc_specialusers WHERE id = ?", SUPPORT_CLAIM_ROW);
        rows.execute("INSERT INTO vc_specialusers (id, special, userRef) VALUES (?, 'vcellSupport', ?)",
                SUPPORT_CLAIM_ROW, Long.parseLong(SUPPORT.getID().toString()));
    }

    @AfterEach
    public void cleanup() throws Exception {
        TestEndpointUtils.clearAllBioModelEntries(agroalConnectionFactory);
        rows.execute("DELETE FROM vc_specialusers WHERE id = ?", SUPPORT_CLAIM_ROW);
        rows.execute("DELETE FROM vc_specialusers WHERE id = ?", REACH_SUPPORT_CLAIM_ROW);
        rows.execute("DELETE FROM vc_userinfo WHERE id = ?", id(REACH_SUPPORT.getID()));
        rows.execute("DELETE FROM vc_group WHERE id = ?", REACH_SUPPORT_STRAY_GROUP_ROW);
    }

    /** A fresh policy for each step, so no cached decision answers. */
    private AccessPolicy policy() {
        return new AccessPolicy(agroalConnectionFactory);
    }

    private BioModel save(User user, String name) throws Exception {
        BioModel bioModel = TestEndpointUtils.defaultBiomodel();
        bioModel.setName(name);
        bioModel.setDescription("");
        BigString saved = server.saveBioModel(user, new BigString(XmlHelper.bioModelToXML(bioModel)), null);
        return XmlHelper.XMLToBioModel(new XMLSource(saved.toString()));
    }

    /** The keys of {@code table}'s rows that the list predicate selects for {@code caller}. */
    private Set<Long> list(AccessPolicy policy, User caller, VersionableType type, String table, Set<ListScope> scopes) throws Exception {
        ListPredicate predicate = policy.listPredicate(caller, type, "d", scopes);
        Set<Long> keys = new TreeSet<>();
        Object lock = new Object();
        Connection con = agroalConnectionFactory.getConnection(lock);
        try (PreparedStatement ps = con.prepareStatement("SELECT d.id FROM " + table + " d WHERE " + predicate.sql() + " ORDER BY d.id")) {
            predicate.bind(ps, 1);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) keys.add(rs.getLong(1));
            }
        } finally {
            agroalConnectionFactory.release(con, lock);
        }
        return keys;
    }

    private static long id(KeyValue key) {
        return Long.parseLong(key.toString());
    }

    @Test
    public void supportStaffReadWhatIsSharedWithTheSupportAccountAndChangeNothing() throws Exception {
        BioModel bioModel = save(OWNER, "documentAccessPolicy");
        KeyValue bm = bioModel.getVersion().getVersionKey();
        KeyValue geometry = bioModel.getSimulationContexts()[0].getGeometry().getVersion().getVersionKey();
        VersionableType type = VersionableType.BioModelMetaData;
        EnumSet<ListScope> all = EnumSet.allOf(ListScope.class);

        // private: the owner only (and admins, by their own read)
        AccessPolicy p = policy();
        assertTrue(p.isVCellSupport(SUPPORT), "the claim row makes vcellNagios support staff");
        assertTrue(p.isOwner(OWNER, type, bm), "owner");
        assertTrue(p.canReadVersion(OWNER, type, bm), "owner reads");
        assertFalse(p.canReadVersion(SUPPORT, type, bm), "support staff, private version");
        assertFalse(p.canReadVersion(OTHER, type, bm), "other user, private version");
        assertTrue(p.canReadVersion(ADMIN, type, bm), "admin reads");
        assertEquals(Set.of(id(bm)), list(p, OWNER, type, "vc_biomodel", EnumSet.of(ListScope.MINE)), "owner's own list");
        assertFalse(list(p, SUPPORT, type, "vc_biomodel", all).contains(id(bm)), "not in support staff's list");
        assertFalse(list(p, ADMIN, type, "vc_biomodel", all).contains(id(bm)), "an admin's list is a user's list");

        // the desktop's "grant support access": the support account joins the version's group
        server.groupAddUser(OWNER, type, bm, PropertyLoader.VCELL_SUPPORT_USERID, false);
        assertTrue(rows.version("vc_biomodel", bm).privacy() > 1, "now shared with a group");

        p = policy();
        assertTrue(p.canReadVersion(SUPPORT, type, bm), "support staff read a version shared with the support account");
        assertTrue(p.canReadBioModel(SUPPORT, bm),
                "the reach-granting read (run statuses, geometries of the version) includes Q-12 (extended 2026-12-09)");
        assertTrue(p.canReadVersion(SUPPORT_ACCOUNT, type, bm), "the support account reads it as a group member");
        assertFalse(p.canReadVersion(OTHER, type, bm), "other user, still not shared with them");
        assertFalse(p.canReadVersion(null, type, bm), "anonymous");
        assertFalse(p.canReadVersion(new SpecialUser("vcellguest", OTHER.getID(),
                new SpecialUser.SPECIAL_CLAIM[]{SpecialUser.SPECIAL_CLAIM.vcellSupport}), type, bm),
                "a vcellSupport claim on the User object is not the database's");
        assertEquals(Set.of(id(bm)), list(p, SUPPORT, type, "vc_biomodel", EnumSet.of(ListScope.SHARED_WITH_ME)),
                "support staff's shared list");
        assertEquals(Set.of(id(bm)), list(p, SUPPORT_ACCOUNT, type, "vc_biomodel", EnumSet.of(ListScope.SHARED_WITH_ME)),
                "the support account's shared list");
        assertEquals(Set.of(), list(p, OTHER, type, "vc_biomodel", all), "other user's list");
        assertEquals(Set.of(), list(p, OWNER, type, "vc_biomodel", EnumSet.of(ListScope.SHARED_WITH_ME)),
                "the owner's own version is not shared with the owner");
        // never a change
        assertFalse(p.isOwner(SUPPORT, type, bm), "support staff do not own it");
        assertFalse(p.isOwner(SUPPORT_ACCOUNT, type, bm), "nor does the support account");
        assertFalse(p.isOwner(ADMIN, type, bm), "nor an admin");
        assertTrue(p.isOwner(OWNER, type, bm), "the owner still does");
        // Q-12 extends to reach (2026-12-09): the geometry, private itself, is readable through the shared version
        assertTrue(p.canReadVersion(OWNER, VersionableType.Geometry, geometry), "owner, own geometry");
        assertTrue(p.canReadVersion(SUPPORT, VersionableType.Geometry, geometry), "support staff, the geometry of a version shared with support");
        assertFalse(p.isOwner(SUPPORT, VersionableType.Geometry, geometry), "support staff do not own the geometry they reach");
        assertTrue(p.canReadVersion(SUPPORT_ACCOUNT, VersionableType.Geometry, geometry), "the support account reaches it as a group member");
        assertEquals(Set.of(id(geometry)), list(p, OWNER, VersionableType.Geometry, "vc_geometry", EnumSet.of(ListScope.MINE)),
                "owner's geometry list");
        assertEquals(Set.of(), list(p, SUPPORT_ACCOUNT, VersionableType.Geometry, "vc_geometry", all),
                "lists have no reach: the geometry is not in the support account's list");

        // published to everyone: anonymous reads and lists it
        server.groupSetPublic(OWNER, type, bm);
        p = policy();
        assertTrue(p.canReadVersion(null, type, bm), "anonymous, public version");
        assertEquals(Set.of(id(bm)), list(p, null, type, "vc_biomodel", all), "anonymous list: public only");
        assertEquals(Set.of(), list(p, null, type, "vc_biomodel", EnumSet.of(ListScope.MINE, ListScope.SHARED_WITH_ME)),
                "anonymous: no own or shared scope");
        assertFalse(p.isOwner(null, type, bm), "anonymous owns nothing");

        // the support claim is read from the database: without its row, vcellNagios is another user
        rows.execute("UPDATE vc_biomodel SET privacy = ? WHERE id = ?", 1L, id(bm));
        server.groupAddUser(OWNER, type, bm, PropertyLoader.VCELL_SUPPORT_USERID, false);
        rows.execute("DELETE FROM vc_specialusers WHERE id = ?", SUPPORT_CLAIM_ROW);
        p = policy();
        assertFalse(p.isVCellSupport(SUPPORT), "no claim row");
        assertFalse(p.canReadVersion(SUPPORT, type, bm), "without the claim, not readable");
        assertFalse(p.canReadGeometry(SUPPORT, geometry), "without the claim, no reach to the geometry");
        assertFalse(list(p, SUPPORT, type, "vc_biomodel", all).contains(id(bm)), "without the claim, not listed");
    }

    /**
     * Q-12 extended to reach (decided 2026-12-09), through the application's services and their shared policy: for a
     * BioModel version shared with the support account, support staff read its run statuses, a simulation's run status,
     * the simulation and its results, and its geometries, and change nothing: start, stop, sharing and curation are
     * refused 403 (they can see it, so not 404), and the access they read has no member list. A user without the claim
     * gets 404 for all of it; a forged claim on the {@link User} object grants nothing; the owner's unshare
     * ({@code PUT …/access}, which calls {@link AccessPolicy#accessChanged}) ends support staff's reach at once.
     */
    @Test
    public void supportStaffReachTheSharedModelsSimulationsAndGeometryAndChangeNothing() throws Exception {
        rows.execute("DELETE FROM vc_specialusers WHERE id = ?", REACH_SUPPORT_CLAIM_ROW);
        rows.execute("DELETE FROM vc_userinfo WHERE id = ?", id(REACH_SUPPORT.getID()));
        rows.execute("DELETE FROM vc_group WHERE id = ?", REACH_SUPPORT_STRAY_GROUP_ROW);
        rows.execute("INSERT INTO vc_userinfo (id, userid, password, email, firstname, notify, insertDate, digestpw) "
                + "VALUES (?, 'q12ReachSupport', 'x', 'q12@example.com', 'x', 'x', CURRENT_TIMESTAMP, 'x')", id(REACH_SUPPORT.getID()));
        rows.execute("INSERT INTO vc_specialusers (id, special, userRef) VALUES (?, 'vcellSupport', ?)",
                REACH_SUPPORT_CLAIM_ROW, id(REACH_SUPPORT.getID()));

        BioModel bioModel = save(OWNER, "documentAccessPolicyReach");
        KeyValue bm = bioModel.getVersion().getVersionKey();
        String bmId = bm.toString();
        KeyValue sim = bioModel.getSimulations()[0].getVersion().getVersionKey();
        String simId = sim.toString();
        KeyValue geometry = bioModel.getSimulationContexts()[0].getGeometry().getVersion().getVersionKey();
        User forged = new SpecialUser("vcellguest", OTHER.getID(), new SpecialUser.SPECIAL_CLAIM[]{SpecialUser.SPECIAL_CLAIM.vcellSupport});

        // private, with a stray row for the support account in the private group (1): support staff reach nothing,
        // and are told it does not exist
        rows.execute("INSERT INTO vc_group (id, groupid, userRef, isHiddenFromOwner, groupMemberHash) VALUES (?, 1, ?, 0, 0)",
                REACH_SUPPORT_STRAY_GROUP_ROW, id(SUPPORT_ACCOUNT.getID()));
        assertFalse(accessPolicy.canReadResults(REACH_SUPPORT, sim), "private: no results");
        assertFalse(accessPolicy.canReadSimulation(REACH_SUPPORT, sim), "private: no simulation");
        assertFalse(accessPolicy.canReadGeometry(REACH_SUPPORT, geometry), "private: no geometry");
        assertProblem(ProblemType.NOT_FOUND, () -> runStatuses.listBioModelRunStatuses(REACH_SUPPORT, bmId), "private: run statuses");
        assertProblem(ProblemType.NOT_FOUND, () -> runs.startRun(REACH_SUPPORT, simId), "private: start");
        rows.execute("DELETE FROM vc_group WHERE id = ?", REACH_SUPPORT_STRAY_GROUP_ROW);   // before any sharing reads group 1

        // another version, shared with another user only, not with the support account: support staff reach nothing
        BioModel otherShared = save(OWNER, "documentAccessPolicyReachOther");
        KeyValue otherBm = otherShared.getVersion().getVersionKey();
        KeyValue otherSim = otherShared.getSimulations()[0].getVersion().getVersionKey();
        KeyValue otherGeometry = otherShared.getSimulationContexts()[0].getGeometry().getVersion().getVersionKey();
        server.groupAddUser(OWNER, VersionableType.BioModelMetaData, otherBm, OTHER.getName(), false);
        accessPolicy.accessChanged(otherBm);
        assertTrue(accessPolicy.canReadResults(OTHER, otherSim), "shared with another user: that user reads the results");
        assertTrue(accessPolicy.canReadGeometry(OTHER, otherGeometry), "shared with another user: that user reads the geometry");
        assertFalse(accessPolicy.canReadBioModel(REACH_SUPPORT, otherBm), "shared with another user: not support staff, the version");
        assertFalse(accessPolicy.canReadResults(REACH_SUPPORT, otherSim), "shared with another user: not support staff, results");
        assertFalse(accessPolicy.canReadSimulation(REACH_SUPPORT, otherSim), "shared with another user: not support staff, simulation");
        assertFalse(accessPolicy.canReadGeometry(REACH_SUPPORT, otherGeometry), "shared with another user: not support staff, geometry");
        assertProblem(ProblemType.NOT_FOUND, () -> runStatuses.listBioModelRunStatuses(REACH_SUPPORT, otherBm.toString()),
                "shared with another user: not support staff, run statuses");

        server.groupAddUser(OWNER, VersionableType.BioModelMetaData, bm, PropertyLoader.VCELL_SUPPORT_USERID, false);
        accessPolicy.accessChanged(bm);   // shared outside the access service: this process's policy is told, as PUT …/access does

        // reach: support staff read what a reader of the version reads
        assertTrue(accessPolicy.isVCellSupport(REACH_SUPPORT), "the claim row makes the user support staff");
        assertTrue(accessPolicy.canReadBioModel(REACH_SUPPORT, bm), "the version");
        assertTrue(accessPolicy.canReadSimulation(REACH_SUPPORT, sim), "the simulation it links");
        assertTrue(accessPolicy.canReadResults(REACH_SUPPORT, sim), "the simulation's results");
        assertTrue(accessPolicy.canReadGeometry(REACH_SUPPORT, geometry), "the geometry it links");
        assertEquals(1, runStatuses.listBioModelRunStatuses(REACH_SUPPORT, bmId).statuses().size(), "its run statuses");
        assertEquals(simId, runStatuses.getRunStatus(REACH_SUPPORT, simId).simulationId(), "a simulation's run status");
        documentGeometries.forBioModel(REACH_SUPPORT, bmId);   // readable: no 404

        // never a change: refused 403 (seen, not acted on)
        assertProblem(ProblemType.FORBIDDEN, () -> runs.startRun(REACH_SUPPORT, simId), "start");
        assertProblem(ProblemType.FORBIDDEN, () -> runs.stopRun(REACH_SUPPORT, simId, "0"), "stop");
        assertProblem(ProblemType.FORBIDDEN, () -> documentAccess.replace(REACH_SUPPORT, DocumentAccessService.DocumentType.BIOMODEL, bmId, null,
                new DocumentAccess(AccessVisibility.PUBLIC, List.of())), "sharing");
        assertProblem(ProblemType.FORBIDDEN, () -> documentAccess.replace(REACH_SUPPORT, DocumentAccessService.DocumentType.GEOMETRY, geometry.toString(), null,
                new DocumentAccess(AccessVisibility.PUBLIC, List.of())), "sharing the reached geometry");
        assertProblem(ProblemType.FORBIDDEN, () -> curation.replace(REACH_SUPPORT, CurationStatusService.DocumentType.BIOMODEL, bmId,
                new CurationStatus(CurationState.ARCHIVED)), "curation");
        assertNull(documentAccess.get(REACH_SUPPORT, DocumentAccessService.DocumentType.BIOMODEL, bmId).getEntity().sharedWith(),
                "the access support staff read has no member list (owner and admins only)");
        assertFalse(accessPolicy.isOwner(REACH_SUPPORT, VersionableType.BioModelMetaData, bm), "not the version's owner");
        assertFalse(accessPolicy.isOwner(REACH_SUPPORT, VersionableType.Geometry, geometry), "not the geometry's owner");
        assertFalse(accessPolicy.isAdmin(REACH_SUPPORT), "not an admin");
        assertEquals(CurationState.CURRENT, curation.get(OWNER, CurationStatusService.DocumentType.BIOMODEL, bmId).state(), "still current");

        // an ordinary user, and a forged claim on the User object: unchanged, nothing
        for (User caller : new User[]{OTHER, forged}) {
            assertFalse(accessPolicy.canReadResults(caller, sim), caller.getName() + ": no results");
            assertFalse(accessPolicy.canReadSimulation(caller, sim), caller.getName() + ": no simulation");
            assertFalse(accessPolicy.canReadGeometry(caller, geometry), caller.getName() + ": no geometry");
            assertProblem(ProblemType.NOT_FOUND, () -> runStatuses.listBioModelRunStatuses(caller, bmId), caller.getName() + ": run statuses");
            assertProblem(ProblemType.NOT_FOUND, () -> runs.startRun(caller, simId), caller.getName() + ": start");
        }
        assertTrue(accessPolicy.canReadResults(SUPPORT_ACCOUNT, sim), "the support account reads it as a group member, as before");

        // the owner unshares it: reach ends at once in this process
        documentAccess.replace(OWNER, DocumentAccessService.DocumentType.BIOMODEL, bmId, null, new DocumentAccess(AccessVisibility.PRIVATE, List.of()));
        assertFalse(accessPolicy.canReadBioModel(REACH_SUPPORT, bm), "unshared: the version");
        assertFalse(accessPolicy.canReadResults(REACH_SUPPORT, sim), "unshared: results");
        assertFalse(accessPolicy.canReadSimulation(REACH_SUPPORT, sim), "unshared: simulation");
        assertFalse(accessPolicy.canReadGeometry(REACH_SUPPORT, geometry), "unshared: geometry");
        assertProblem(ProblemType.NOT_FOUND, () -> runStatuses.listBioModelRunStatuses(REACH_SUPPORT, bmId), "unshared: run statuses");
        assertTrue(accessPolicy.canReadResults(OWNER, sim), "the owner still reads");
    }

    private interface Call {
        void run() throws Exception;
    }

    private static void assertProblem(ProblemType expected, Call call, String message) {
        ProblemException e = assertThrows(ProblemException.class, call::run, message);
        assertEquals(expected, e.type(), message + ": " + e.getMessage());
    }

    @Test
    public void listPredicatesRunOnTheRealSchema() throws Exception {
        AccessPolicy p = policy();
        String[][] types = {{"vc_biomodel"}, {"vc_mathmodel"}, {"vc_geometry"}, {"vc_image"}};
        VersionableType[] versionableTypes = {VersionableType.BioModelMetaData, VersionableType.MathModelMetaData,
                VersionableType.Geometry, VersionableType.VCImage};
        for (int i = 0; i < types.length; i++) {
            for (User caller : new User[]{OWNER, SUPPORT, ADMIN, null}) {
                assertEquals(Set.of(), list(p, caller, versionableTypes[i], types[i][0], EnumSet.allOf(ListScope.class)),
                        types[i][0] + ": an empty table lists nothing");
            }
            assertFalse(p.isOwner(OWNER, versionableTypes[i], new KeyValue("987654321")), types[i][0] + ": unknown key");
        }
    }
}
