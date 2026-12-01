package org.vcell.restq;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import cbit.vcell.biomodel.BioModel;
import cbit.vcell.modeldb.DatabaseServerImpl;
import cbit.vcell.mongodb.VCMongoMessage;
import cbit.vcell.resource.PropertyLoader;
import cbit.vcell.xml.XmlHelper;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.vcell.restq.config.CDIVCellConfigProvider;
import org.vcell.restq.db.AgroalConnectionFactory;
import org.vcell.restq.services.BioModelRestService;
import org.vcell.util.document.GroupAccess;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.User;
import org.vcell.util.document.VersionableType;

/**
 * The RPC sharing calls ({@code DbDriver.groupAddUser}, {@code groupRemoveUser}) reuse a sharing group only when its
 * members match exactly (docs/api-v2-database-families-design.md §2.6). {@code groupMemberHash} (a CRC32 of the
 * members) narrows the search; a group with the same hash and different {@code (userRef, isHiddenFromOwner)} rows is
 * not reused.
 *
 * <p>The group reader ({@code DbDriver.getGroupAccessFromGroupID}) checks every group's stored hash against its
 * members, so the fixtures use member sets whose hashes really are equal: four users whose keys were chosen so that
 * {@code {P}} and {@code {Q}} have the same hash, and {@code {R hidden}} and {@code {S}} have the same hash
 * ({@link #fixtureHashesAreEqual}). Each test first removes the unreferenced groups with the hash it uses, so that the
 * group it inserts is the only other candidate.
 */
@QuarkusTest
public class SharingGroupReuseTest {

    static final User OWNER = TestEndpointUtils.vcellNagiosUser;
    static final User A = TestEndpointUtils.randomUser;
    static final User P = new User("groupReuseP", new KeyValue("715722710132"));
    static final User Q = new User("groupReuseQ", new KeyValue("554998828024"));
    static final User R = new User("groupReuseR", new KeyValue("597367265406"));
    static final User S = new User("groupReuseS", new KeyValue("756792219480"));
    static final List<User> FIXTURE_USERS = List.of(P, Q, R, S);

    record Member(long userRef, boolean hidden) {
        static Member of(User user, boolean hidden) {
            return new Member(Long.parseLong(user.getID().toString()), hidden);
        }
    }

    @Inject
    AgroalConnectionFactory agroalConnectionFactory;

    @Inject
    BioModelRestService bioModelRestService;

    private static boolean previousMongoEnabled;
    private final List<Long> insertedGroups = new ArrayList<>();

    @BeforeAll
    public static void setupConfig() {
        PropertyLoader.setConfigProvider(new CDIVCellConfigProvider());
        previousMongoEnabled = VCMongoMessage.enabled;
        VCMongoMessage.enabled = false;
    }

    @AfterAll
    public static void restoreConfig() {
        VCMongoMessage.enabled = previousMongoEnabled;
    }

    @BeforeEach
    public void setup() throws Exception {
        TestEndpointUtils.clearAllBioModelEntries(agroalConnectionFactory);
        deleteFixtureUsers();
        for (User user : FIXTURE_USERS) {
            update("INSERT INTO vc_userinfo (id, userid, password, email, firstname, notify, insertDate, digestpw)"
                            + " VALUES (?, ?, 'x', 'x@example.com', 'x', 'off', CURRENT_TIMESTAMP, 'x')",
                    Long.parseLong(user.getID().toString()), user.getName());
        }
    }

    @AfterEach
    public void cleanup() throws Exception {
        TestEndpointUtils.clearAllBioModelEntries(agroalConnectionFactory);
        for (long groupId : insertedGroups) {
            update("DELETE FROM vc_group WHERE groupid = ?", groupId);
        }
        insertedGroups.clear();
        deleteFixtureUsers();
    }

    /**
     * Deletes every group with a fixture user as a whole (a cascade would delete only that user's row and leave the
     * group's other rows with a hash that no longer matches them), then the fixture users.
     */
    private void deleteFixtureUsers() throws SQLException {
        for (User user : FIXTURE_USERS) {
            update("DELETE FROM vc_group WHERE groupid IN (SELECT groupid FROM vc_group WHERE userRef = ?)",
                    Long.parseLong(user.getID().toString()));
        }
        for (User user : FIXTURE_USERS) {
            update("DELETE FROM vc_userinfo WHERE id = ?", Long.parseLong(user.getID().toString()));
        }
    }

    private DatabaseServerImpl databaseServer() throws Exception {
        return new DatabaseServerImpl(agroalConnectionFactory, agroalConnectionFactory.getKeyFactory());
    }

    private KeyValue document() throws Exception {
        BioModel model = TestEndpointUtils.getTestBioModel();
        model.setName("SharingGroupReuse " + System.nanoTime());
        return bioModelRestService.save(OWNER, XmlHelper.bioModelToXML(model), null, null).getVersion().getVersionKey();
    }

    private static BigDecimal hash(Member... members) {
        KeyValue[] refs = new KeyValue[members.length];
        boolean[] hidden = new boolean[members.length];
        for (int i = 0; i < members.length; i++) {
            refs[i] = new KeyValue(Long.toString(members[i].userRef()));
            hidden[i] = members[i].hidden();
        }
        return GroupAccess.calculateHash(refs, hidden);
    }

    @Test
    public void fixtureHashesAreEqual() {
        assertEquals(hash(Member.of(P, false)), hash(Member.of(Q, false)));
        assertEquals(hash(Member.of(R, true)), hash(Member.of(S, false)));
    }

    @Test
    public void addingAUserDoesNotReuseAGroupWithTheSameHashAndOtherMembers() throws Exception {
        long other = insertGroup(Member.of(Q, false));

        KeyValue doc1 = document();
        databaseServer().groupAddUser(OWNER, VersionableType.BioModelMetaData, doc1, P.getName(), false);
        long group1 = privacy(doc1);
        assertNotEquals(other, group1, "a group with the same hash and other members is not reused");
        assertEquals(Set.of(Member.of(P, false)), members(group1), "the document's group has exactly the requested members");
        assertEquals(Set.of(Member.of(Q, false)), members(other), "the other group is unchanged");

        // an exact match is still reused
        KeyValue doc2 = document();
        databaseServer().groupAddUser(OWNER, VersionableType.BioModelMetaData, doc2, P.getName(), false);
        assertEquals(group1, privacy(doc2), "a group with exactly the requested members is reused");
    }

    @Test
    public void hiddenMembersArePartOfTheComparison() throws Exception {
        // {R hidden} has the hash of {S}. The {S} group is created first, so it has the lower group id and is the
        // first group with that hash.
        KeyValue doc1 = document();
        databaseServer().groupAddUser(OWNER, VersionableType.BioModelMetaData, doc1, S.getName(), false);
        long normalGroup = privacy(doc1);
        assertEquals(Set.of(Member.of(S, false)), members(normalGroup));
        long hiddenGroup = insertGroup(Member.of(R, true));   // doc1 references {S}, so it is kept
        assertEquals(hash(Member.of(S, false)), hash(Member.of(R, true)));
        assertEquals(true, normalGroup < hiddenGroup, "the {S} group comes first by group id");

        // R added as a hidden member: the {S} group is not reused, the exact match {R hidden} is
        KeyValue doc2 = document();
        databaseServer().groupAddUser(OWNER, VersionableType.BioModelMetaData, doc2, R.getName(), true);
        assertEquals(hiddenGroup, privacy(doc2), "the group with exactly the hidden member is reused");
        assertEquals(Set.of(Member.of(R, true)), members(hiddenGroup));

        // S added as a normal member: the {R hidden} group is not reused, the exact match {S} is
        KeyValue doc3 = document();
        databaseServer().groupAddUser(OWNER, VersionableType.BioModelMetaData, doc3, S.getName(), false);
        assertEquals(normalGroup, privacy(doc3), "the group with exactly the normal member is reused");
        assertEquals(Set.of(Member.of(S, false)), members(normalGroup));
    }

    @Test
    public void removingAUserDoesNotReuseAGroupWithTheSameHashAndOtherMembers() throws Exception {
        KeyValue doc = document();
        databaseServer().groupAddUser(OWNER, VersionableType.BioModelMetaData, doc, A.getName(), false);
        databaseServer().groupAddUser(OWNER, VersionableType.BioModelMetaData, doc, P.getName(), false);
        assertEquals(Set.of(Member.of(A, false), Member.of(P, false)), members(privacy(doc)));

        long other = insertGroup(Member.of(Q, false));
        databaseServer().groupRemoveUser(OWNER, VersionableType.BioModelMetaData, doc, A.getName(), false);
        long group = privacy(doc);
        assertNotEquals(other, group, "a group with the same hash and other members is not reused");
        assertEquals(Set.of(Member.of(P, false)), members(group), "the document's group has exactly the remaining members");

        // an exact match is still reused: a second document shared with A and P, then A removed, gets the same group
        KeyValue doc2 = document();
        databaseServer().groupAddUser(OWNER, VersionableType.BioModelMetaData, doc2, A.getName(), false);
        databaseServer().groupAddUser(OWNER, VersionableType.BioModelMetaData, doc2, P.getName(), false);
        databaseServer().groupRemoveUser(OWNER, VersionableType.BioModelMetaData, doc2, A.getName(), false);
        assertEquals(group, privacy(doc2));
    }

    /**
     * Removes the unreferenced groups that carry the hash of {@code members} (left by other runs), then inserts a new
     * group whose rows are {@code members}, with their hash. Returns its group id.
     */
    private long insertGroup(Member... members) throws Exception {
        BigDecimal hash = hash(members);
        update("DELETE FROM vc_group WHERE groupMemberHash = ? AND groupid NOT IN (0, 1)"
                + " AND groupid NOT IN (SELECT privacy FROM vc_biomodel UNION SELECT privacy FROM vc_mathmodel"
                + " UNION SELECT privacy FROM vc_geometry UNION SELECT privacy FROM vc_image)", hash);
        Object lock = new Object();
        Connection con = agroalConnectionFactory.getConnection(lock);
        try {
            long groupId = Long.parseLong(agroalConnectionFactory.getKeyFactory().getNewKey(con).toString());
            for (Member member : members) {
                long id = Long.parseLong(agroalConnectionFactory.getKeyFactory().getNewKey(con).toString());
                try (PreparedStatement ps = con.prepareStatement("INSERT INTO vc_group VALUES (?, ?, ?, ?, ?)")) {
                    ps.setLong(1, id);
                    ps.setLong(2, groupId);
                    ps.setLong(3, member.userRef());
                    ps.setLong(4, member.hidden() ? 1 : 0);
                    ps.setBigDecimal(5, hash);
                    ps.executeUpdate();
                }
            }
            con.commit();
            insertedGroups.add(groupId);
            return groupId;
        } finally {
            agroalConnectionFactory.release(con, lock);
        }
    }

    private long privacy(KeyValue doc) throws SQLException {
        Object lock = new Object();
        Connection con = agroalConnectionFactory.getConnection(lock);
        try (PreparedStatement ps = con.prepareStatement("SELECT privacy FROM vc_biomodel WHERE id = ?")) {
            ps.setLong(1, Long.parseLong(doc.toString()));
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                long value = rs.getLong(1);
                con.commit();
                return value;
            }
        } finally {
            agroalConnectionFactory.release(con, lock);
        }
    }

    private Set<Member> members(long groupId) throws SQLException {
        Object lock = new Object();
        Connection con = agroalConnectionFactory.getConnection(lock);
        try (PreparedStatement ps = con.prepareStatement("SELECT userRef, isHiddenFromOwner FROM vc_group WHERE groupid = ?")) {
            ps.setLong(1, groupId);
            Set<Member> members = new HashSet<>();
            int rows = 0;
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    members.add(new Member(rs.getLong(1), rs.getLong(2) != 0));
                    rows++;
                }
            }
            con.commit();
            assertEquals(members.size(), rows, "group " + groupId + " has no duplicate rows");
            return members;
        } finally {
            agroalConnectionFactory.release(con, lock);
        }
    }

    private void update(String sql, Object... params) throws SQLException {
        Object lock = new Object();
        Connection con = agroalConnectionFactory.getConnection(lock);
        try (PreparedStatement ps = con.prepareStatement(sql)) {
            for (int i = 0; i < params.length; i++) {
                ps.setObject(i + 1, params[i]);
            }
            ps.executeUpdate();
            con.commit();
        } finally {
            agroalConnectionFactory.release(con, lock);
        }
    }
}
