package org.vcell.restq.v2.dictionary;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

import cbit.vcell.biomodel.BioModel;
import cbit.vcell.model.DBFormalSpecies;
import cbit.vcell.model.FormalSpeciesType;
import cbit.vcell.modeldb.DatabaseServerImpl;
import cbit.vcell.mongodb.VCMongoMessage;
import cbit.vcell.resource.PropertyLoader;
import cbit.vcell.xml.XMLSource;
import cbit.vcell.xml.XmlHelper;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.vcell.restq.TestEndpointUtils;
import org.vcell.restq.config.CDIVCellConfigProvider;
import org.vcell.restq.db.AgroalConnectionFactory;
import org.vcell.util.BigString;
import org.vcell.util.DataAccessException;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.SpecialUser;
import org.vcell.util.document.User;
import org.vcell.util.document.VCDocumentInfo;
import org.vcell.util.document.VersionableType;

/**
 * The RPC dictionary methods that return saved model content, called as the RPC database service calls them
 * ({@link DatabaseServerImpl}, with the caller as {@code RpcRestlet} binds it): {@code getReactionStepAsModel} and the
 * species-name search of {@code getDatabaseSpecies} answer by the same read rules as {@code /api/v2}
 * (docs/api-v2-database-families-design.md §2.9): owner, a user the version is shared with, a public version, an
 * unrelated user, an admin and support staff. On PostgreSQL ({@code init.sql}), through the real save path.
 *
 * <p>Fixtures: four saves of the test BioModel by randomUser: private, public, shared with vcellNagios, and shared
 * with the support account; vcellguest is given the {@code vcellSupport} claim (a {@code vc_specialusers} row, removed
 * afterwards). Administrator is in {@code admins} (and, in init.sql, {@code vcellSupport}).
 */
@QuarkusTest
public class RpcDictionaryReadAccessTest {

    static final User OWNER = TestEndpointUtils.randomUser;
    static final User BOB = TestEndpointUtils.vcellNagiosUser;
    static final User ADMIN = TestEndpointUtils.administratorUser;
    static final User SUPPORT = new User("vcellguest", new KeyValue("140220477"));
    private static final long SUPPORT_CLAIM_ROW = 910950;

    private static final AtomicLong NEXT = new AtomicLong(System.currentTimeMillis() % 1_000_000);

    @Inject
    AgroalConnectionFactory agroalConnectionFactory;

    private DatabaseServerImpl db;
    private String tag;
    private KeyValue privateModel, publicModel, sharedModel, supportModel;
    private final List<KeyValue> saved = new ArrayList<>();

    private static boolean previousMongoEnabled;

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
    public void setUp() throws Exception {
        // a server of its own for each test, so no decision cached by its access policy answers for another test
        db = new DatabaseServerImpl(agroalConnectionFactory, agroalConnectionFactory.getKeyFactory());
        tag = "rd" + NEXT.incrementAndGet();
        privateModel = save(tag + "-private");
        publicModel = save(tag + "-public");
        db.groupSetPublic(OWNER, VersionableType.BioModelMetaData, publicModel);
        sharedModel = save(tag + "-shared");
        db.groupAddUser(OWNER, VersionableType.BioModelMetaData, sharedModel, BOB.getName(), false);
        supportModel = save(tag + "-support");
        db.groupAddUser(OWNER, VersionableType.BioModelMetaData, supportModel, PropertyLoader.VCELL_SUPPORT_USERID, false);
        update("DELETE FROM vc_specialusers WHERE id = ?", SUPPORT_CLAIM_ROW);
        update("INSERT INTO vc_specialusers (id, special, userRef) VALUES (?, 'vcellSupport', ?)",
                SUPPORT_CLAIM_ROW, Long.parseLong(SUPPORT.getID().toString()));
    }

    @AfterEach
    public void tearDown() throws Exception {
        update("DELETE FROM vc_specialusers WHERE id = ?", SUPPORT_CLAIM_ROW);
        for (KeyValue key : saved) {
            try {
                db.deleteBioModel(OWNER, key);
            } catch (DataAccessException e) {
                // left for the database's own cleanup
            }
        }
        saved.clear();
    }

    // ------------------------------------------------------------------ fixtures

    private KeyValue save(String name) throws Exception {
        BioModel bm = TestEndpointUtils.getTestBioModel();
        bm.setName(name);
        String xml = db.saveBioModel(OWNER, new BigString(XmlHelper.bioModelToXML(bm)), null).toString();
        KeyValue key = XmlHelper.XMLToBioModel(new XMLSource(xml)).getVersion().getVersionKey();
        saved.add(key);
        return key;
    }

    private void update(String sql, Object... values) throws Exception {
        Object lock = new Object();
        Connection con = agroalConnectionFactory.getConnection(lock);
        try (PreparedStatement ps = con.prepareStatement(sql)) {
            for (int i = 0; i < values.length; i++) {
                ps.setObject(i + 1, values[i]);
            }
            ps.executeUpdate();
            con.commit();
        } finally {
            agroalConnectionFactory.release(con, lock);
        }
    }

    /** A reaction of a BioModel version, by name. */
    private KeyValue reaction(KeyValue bioModel, String name) throws Exception {
        Object lock = new Object();
        Connection con = agroalConnectionFactory.getConnection(lock);
        try (PreparedStatement ps = con.prepareStatement("SELECT r.id FROM vc_reactstep r, vc_biomodel b"
                + " WHERE b.id = ? AND r.modelRef = b.modelRef AND r.name = ?")) {
            ps.setLong(1, Long.parseLong(bioModel.toString()));
            ps.setString(2, name);
            try (ResultSet rs = ps.executeQuery()) {
                assertTrue(rs.next(), "no reaction " + name);
                return new KeyValue(rs.getBigDecimal(1));
            }
        } finally {
            agroalConnectionFactory.release(con, lock);
        }
    }

    /** As RpcRestlet binds the caller: the user with its database claims. */
    private static User rpc(User user, SpecialUser.SPECIAL_CLAIM... claims) {
        return new SpecialUser(user.getName(), user.getID(), claims);
    }

    private static User support() {
        return rpc(SUPPORT, SpecialUser.SPECIAL_CLAIM.vcellSupport);
    }

    private static User admin() {
        return rpc(ADMIN, SpecialUser.SPECIAL_CLAIM.admins, SpecialUser.SPECIAL_CLAIM.vcellSupport);
    }

    // ------------------------------------------------------------------ getReactionStepAsModel

    private String model(User caller, KeyValue bioModel) throws Exception {
        return db.getReactionStepAsModel(caller, reaction(bioModel, "flux0"));
    }

    private static void assertModel(String vcml) {
        assertNotNull(vcml);
        assertTrue(vcml.contains("flux0"), vcml.substring(0, Math.min(200, vcml.length())));
    }

    @Test
    public void theOwnerReadsAReactionsModel() throws Exception {
        assertModel(model(rpc(OWNER), privateModel));
    }

    @Test
    public void aUserTheVersionIsSharedWithReadsIt() throws Exception {
        assertModel(model(rpc(BOB), sharedModel));
    }

    @Test
    public void anyoneReadsAPublicVersionsReaction() throws Exception {
        assertModel(model(rpc(BOB), publicModel));
        assertModel(model(support(), publicModel));
    }

    @Test
    public void anAdminReadsAnyReactionsModel() throws Exception {
        assertModel(model(admin(), privateModel));
    }

    @Test
    public void supportStaffReadAVersionSharedWithSupport() throws Exception {
        assertModel(model(support(), supportModel));
    }

    @Test
    public void anUnreadableReactionIsAnsweredAsAnUnknownOne() throws Exception {
        String unknown = assertThrows(DataAccessException.class,
                () -> db.getReactionStepAsModel(rpc(BOB), new KeyValue("999999999999"))).getMessage();
        for (Object[] refused : new Object[][]{{rpc(BOB), privateModel}, {rpc(BOB), supportModel},
                {support(), privateModel}, {support(), sharedModel}}) {
            KeyValue reaction = reaction((KeyValue) refused[1], "flux0");
            DataAccessException e = assertThrows(DataAccessException.class,
                    () -> db.getReactionStepAsModel((User) refused[0], reaction),
                    ((User) refused[0]).getName() + " read the model of " + refused[1]);
            assertEquals(unknown, e.getMessage(), "a refusal must read as an unknown reaction");
        }
        // a call with no user reads nothing, not even a public version's reaction
        KeyValue shown = reaction(publicModel, "flux0");
        assertEquals(unknown, assertThrows(DataAccessException.class, () -> db.getReactionStepAsModel(null, shown)).getMessage());
    }

    @Test
    public void theV2PathLoadsAfterItsOwnDecision() throws Exception {
        // the in-process method for callers that decided access themselves returns what the checked one returns
        KeyValue own = reaction(privateModel, "flux0");
        assertEquals(db.getReactionStepAsModel(rpc(OWNER), own), db.getReactionStepAsModelAccessDecided(OWNER, own));
    }

    // ------------------------------------------------------------------ getDatabaseSpecies, species-name search

    private List<String> matches(User caller, String... patterns) throws Exception {
        FormalSpeciesType.MatchSearchFormalSpeciesType search = new FormalSpeciesType.MatchSearchFormalSpeciesType();
        search.setSQLMatchCriteria(patterns);
        DBFormalSpecies[] found = db.getDatabaseSpecies(caller, null, false, search, 0, -1, true);
        List<String> ids = new ArrayList<>();
        if (found != null) {
            assertEquals(1, found.length);
            for (VCDocumentInfo info : ((DBFormalSpecies.MatchedVCDocumentsFromSearch) found[0]).getMatchedVCDocumentInfos()) {
                ids.add(info.getVersion().getVersionKey().toString());
            }
        }
        return ids;
    }

    private void assertListed(List<String> ids, boolean listed, KeyValue... versions) {
        for (KeyValue v : versions) {
            assertEquals(listed, ids.contains(v.toString()), v + (listed ? " missing" : " listed"));
        }
    }

    @Test
    public void speciesNameMatchesListOnlyReadableVersions() throws Exception {
        assertListed(matches(rpc(OWNER), "%ranc_cyt%"), true, privateModel, publicModel, sharedModel, supportModel);

        List<String> bob = matches(rpc(BOB), "%ranc_cyt%");
        assertListed(bob, true, publicModel, sharedModel);
        assertListed(bob, false, privateModel, supportModel);

        List<String> support = matches(support(), "%ranc_cyt%");
        assertListed(support, true, publicModel, supportModel);
        assertListed(support, false, privateModel, sharedModel);

        // an admin's list is a user's list, as in v2 (init.sql's Administrator also holds vcellSupport)
        List<String> admin = matches(rpc(ADMIN, SpecialUser.SPECIAL_CLAIM.admins, SpecialUser.SPECIAL_CLAIM.vcellSupport), "%ranc_cyt%");
        assertListed(admin, true, publicModel, supportModel);
        assertListed(admin, false, privateModel, sharedModel);
    }

    @Test
    public void speciesNameMatchesKeepTheirShape() throws Exception {
        // every pattern must match; the patterns are used as given; no match and no criteria answer null
        assertListed(matches(rpc(OWNER), "%ranc_cyt%", "%ranc_nuc%"), true, privateModel);
        assertFalse(matches(rpc(OWNER), "%RANC_CYT%").contains(privateModel.toString()));
        FormalSpeciesType.MatchSearchFormalSpeciesType none = new FormalSpeciesType.MatchSearchFormalSpeciesType();
        none.setSQLMatchCriteria(new String[]{"%" + tag + "nosuchspecies%"});
        assertNull(db.getDatabaseSpecies(rpc(OWNER), null, false, none, 0, -1, true));
        assertNull(db.getDatabaseSpecies(rpc(OWNER), null, false, new FormalSpeciesType.MatchSearchFormalSpeciesType(), 0, -1, true));
    }
}
