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
import org.vcell.restq.TestEndpointUtils;
import org.vcell.restq.config.CDIVCellConfigProvider;
import org.vcell.util.BigString;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.SpecialUser;
import org.vcell.util.document.User;
import org.vcell.util.document.VersionableType;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.EnumSet;
import java.util.Set;
import java.util.TreeSet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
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
        assertFalse(p.canReadBioModel(SUPPORT, bm),
                "the reach-granting read (run statuses, geometries of the version) leaves Q-12 out");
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
        // Q-12 is on the version's own row: the geometry, private itself, is not readable through it
        assertTrue(p.canReadVersion(OWNER, VersionableType.Geometry, geometry), "owner, own geometry");
        assertFalse(p.canReadVersion(SUPPORT, VersionableType.Geometry, geometry), "support staff, the geometry of a version shared with support");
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
        assertFalse(list(p, SUPPORT, type, "vc_biomodel", all).contains(id(bm)), "without the claim, not listed");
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
