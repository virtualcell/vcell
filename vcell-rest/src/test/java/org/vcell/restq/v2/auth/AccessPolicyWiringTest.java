package org.vcell.restq.v2.auth;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cbit.vcell.resource.PropertyLoader;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.vcell.access.AccessPolicy;
import org.vcell.restq.config.CDIVCellConfigProvider;
import org.vcell.restq.db.AgroalConnectionFactory;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.User;

import java.sql.Connection;
import java.sql.Statement;

/**
 * The shared {@link AccessPolicy} is injectable, one instance per process, and its SQL runs against the real
 * schema of {@code init.sql} (all tables and the {@code vc_biomodelsim_simref}, {@code vc_mathmodelsim_simref},
 * {@code vc_simulation_prntsimref} indexes, and for geometries and images {@code geom_imageref}, {@code mathdesc_geomref},
 * {@code vc_simcontext_geometryref}, {@code vc_bmsimcont_simcontextref}, {@code vc_mathmodel_mathref}), including positive reach on real rows, for results and for geometries
 * and images (through a MathModel's math description). The access matrix itself is {@code AccessPolicySqlTest} in vcell-server, on
 * Oracle and PostgreSQL.
 */
@QuarkusTest
public class AccessPolicyWiringTest {

    @Inject
    AccessPolicy accessPolicy;

    @Inject
    AccessPolicy accessPolicyAgain;

    @Inject
    AgroalConnectionFactory connectionFactory;

    @BeforeAll
    public static void setupConfig() {
        PropertyLoader.setConfigProvider(new CDIVCellConfigProvider());
    }

    @Test
    public void oneInstance() {
        assertSame(accessPolicy, accessPolicyAgain);
    }

    @Test
    public void adminComesFromTheSeededSpecialUsers() throws Exception {
        // init.sql seeds 'admins' for Administrator (2) and dev0 (20); randomUser (5) has no claim
        assertTrue(accessPolicy.isAdmin(new User("Administrator", new KeyValue("2"))));
        assertFalse(accessPolicy.isAdmin(new User("randomUser", new KeyValue("5"))));
        assertFalse(accessPolicy.isAdmin(null));
    }

    @Test
    public void queriesRunOnTheRealSchema() throws Exception {
        KeyValue unknown = new KeyValue("987654321");
        User randomUser = new User("randomUser", new KeyValue("5"));
        // a non-admin runs the reach query and the unlinked-owner query; anonymous the public-only reach query
        assertFalse(accessPolicy.canReadResults(randomUser, unknown));
        assertFalse(accessPolicy.canReadResults(null, unknown));
        assertFalse(accessPolicy.canReadBioModel(randomUser, unknown));
        assertFalse(accessPolicy.canReadBioModel(null, unknown));
        assertFalse(accessPolicy.canReadMathModel(randomUser, unknown));
        assertFalse(accessPolicy.canReadMathModel(null, unknown));
        assertFalse(accessPolicy.canReadGeometry(randomUser, unknown));
        assertFalse(accessPolicy.canReadGeometry(null, unknown));
        assertFalse(accessPolicy.canReadImage(randomUser, unknown));
        assertFalse(accessPolicy.canReadImage(null, unknown));
        // an admin runs the existence queries
        User admin = new User("Administrator", new KeyValue("2"));
        assertFalse(accessPolicy.canReadResults(admin, unknown));
        assertFalse(accessPolicy.canReadBioModel(admin, unknown));
        assertFalse(accessPolicy.canReadMathModel(admin, unknown));
        assertFalse(accessPolicy.canReadGeometry(admin, unknown));
        assertFalse(accessPolicy.canReadImage(admin, unknown));
    }

    // ---- reach on the real schema: rows owned by randomUser (5); another user is vcellNagios (3), no special claim

    private static final User OWNER = new User("randomUser", new KeyValue("5"));
    private static final User OTHER = new User("vcellNagios", new KeyValue("3"));
    private static final long PUBLIC_SIM = 910001;   // linked by public MathModel 910101
    private static final long PARENT_SIM = 910002;   // linked by private MathModel 910102; child 910003 by public 910101
    private static final long CHILD_SIM = 910003;
    private static final long PRIVATE_SIM = 910004;  // linked by private MathModel 910102 only

    @BeforeEach
    @AfterEach
    public void removeFixture() throws Exception {
        Object lock = new Object();
        Connection con = connectionFactory.getConnection(lock);
        try (Statement s = con.createStatement()) {
            s.executeUpdate("DELETE FROM vc_mathmodelsim WHERE id BETWEEN 910201 AND 910204");
            s.executeUpdate("DELETE FROM vc_mathmodel WHERE id IN (910101, 910102)");
            s.executeUpdate("DELETE FROM vc_simulation WHERE id IN (910003)");
            s.executeUpdate("DELETE FROM vc_simulation WHERE id IN (910001, 910002, 910004)");
            s.executeUpdate("DELETE FROM vc_math WHERE id = 910301");
            s.executeUpdate("DELETE FROM vc_geometry WHERE id = 910401");
            s.executeUpdate("DELETE FROM vc_image WHERE id = 910601");
            s.executeUpdate("DELETE FROM vc_geomextent WHERE id = 910501");
            con.commit();
        } finally {
            connectionFactory.release(con, lock);
        }
    }

    private void insertFixture() throws Exception {
        Object lock = new Object();
        Connection con = connectionFactory.getConnection(lock);
        try (Statement s = con.createStatement()) {
            s.executeUpdate("INSERT INTO vc_geomextent (id, extentX, extentY, extentZ) VALUES (910501, 1, 1, 1)");
            // a private image used by a private geometry, used by the math of public MathModel 910101
            s.executeUpdate("INSERT INTO vc_image (id, name, ownerRef, privacy, versionDate, versionFlag, versionBranchID,"
                    + " numX, numY, numZ, extentRef) VALUES (910601, 'i', 5, 1, CURRENT_TIMESTAMP, 0, 910601, 1, 1, 1, 910501)");
            s.executeUpdate("INSERT INTO vc_geometry (id, name, ownerRef, privacy, versionDate, versionFlag, versionBranchID,"
                    + " dimension, originX, originY, originZ, extentRef, imageRef) VALUES (910401, 'g', 5, 1, CURRENT_TIMESTAMP, 0, 910401,"
                    + " 0, 0, 0, 0, 910501, 910601)");
            s.executeUpdate("INSERT INTO vc_math (id, name, ownerRef, privacy, versionDate, versionFlag, versionBranchID,"
                    + " geometryRef, language) VALUES (910301, 'm', 5, 1, CURRENT_TIMESTAMP, 0, 910301, 910401, '')");
            for (long[] sim : new long[][]{{PUBLIC_SIM, 0}, {PARENT_SIM, 0}, {CHILD_SIM, PARENT_SIM}, {PRIVATE_SIM, 0}}) {
                s.executeUpdate("INSERT INTO vc_simulation (id, name, ownerRef, privacy, versionDate, versionFlag, versionBranchID,"
                        + " parentSimRef, mathRef) VALUES (" + sim[0] + ", 's', 5, 0, CURRENT_TIMESTAMP, 0, " + sim[0] + ", "
                        + (sim[1] == 0 ? "NULL" : Long.toString(sim[1])) + ", 910301)");
            }
            s.executeUpdate("INSERT INTO vc_mathmodel (id, name, ownerRef, privacy, versionDate, versionFlag, versionBranchID, mathRef)"
                    + " VALUES (910101, 'public', 5, 0, CURRENT_TIMESTAMP, 0, 910101, 910301)");
            s.executeUpdate("INSERT INTO vc_mathmodel (id, name, ownerRef, privacy, versionDate, versionFlag, versionBranchID, mathRef)"
                    + " VALUES (910102, 'private', 5, 1, CURRENT_TIMESTAMP, 0, 910102, 910301)");
            s.executeUpdate("INSERT INTO vc_mathmodelsim (id, mathmodelRef, simRef) VALUES (910201, 910101, " + PUBLIC_SIM + ")");
            s.executeUpdate("INSERT INTO vc_mathmodelsim (id, mathmodelRef, simRef) VALUES (910202, 910102, " + PARENT_SIM + ")");
            s.executeUpdate("INSERT INTO vc_mathmodelsim (id, mathmodelRef, simRef) VALUES (910203, 910101, " + CHILD_SIM + ")");
            s.executeUpdate("INSERT INTO vc_mathmodelsim (id, mathmodelRef, simRef) VALUES (910204, 910102, " + PRIVATE_SIM + ")");
            con.commit();
        } finally {
            connectionFactory.release(con, lock);
        }
    }

    @Test
    public void reachOnTheRealSchema() throws Exception {
        insertFixture();
        // a fresh policy, so no decision cached by another test answers
        AccessPolicy policy = new AccessPolicy(connectionFactory);
        assertTrue(policy.canReadResults(null, new KeyValue(Long.toString(PUBLIC_SIM))), "anonymous, public MathModel");
        assertTrue(policy.canReadResults(OTHER, new KeyValue(Long.toString(PUBLIC_SIM))), "other user, public MathModel");
        assertTrue(policy.canReadResults(null, new KeyValue(Long.toString(PARENT_SIM))), "anonymous, parent through its public child");
        assertTrue(policy.canReadResults(OTHER, new KeyValue(Long.toString(PARENT_SIM))), "other user, parent through its public child");
        assertFalse(policy.canReadResults(null, new KeyValue(Long.toString(PRIVATE_SIM))), "anonymous, private only");
        assertFalse(policy.canReadResults(OTHER, new KeyValue(Long.toString(PRIVATE_SIM))), "other user, private only");
        assertTrue(policy.canReadResults(OWNER, new KeyValue(Long.toString(PRIVATE_SIM))), "owner, private");
        assertTrue(policy.canReadMathModel(null, new KeyValue("910101")), "anonymous, public MathModel document");
        assertFalse(policy.canReadMathModel(OTHER, new KeyValue("910102")), "other user, private MathModel document");
        // geometry and image: private themselves, reached through the public MathModel's math description
        assertTrue(policy.canReadGeometry(null, new KeyValue("910401")), "anonymous, private geometry in a public MathModel");
        assertTrue(policy.canReadGeometry(OTHER, new KeyValue("910401")), "other user, private geometry in a public MathModel");
        assertTrue(policy.canReadImage(null, new KeyValue("910601")), "anonymous, private image of that geometry");
        assertTrue(policy.canReadImage(OTHER, new KeyValue("910601")), "other user, private image of that geometry");
    }

    @Test
    public void geometryAndImageNotReachableThroughAPrivateDocumentOnTheRealSchema() throws Exception {
        insertFixture();
        Object lock = new Object();
        Connection con = connectionFactory.getConnection(lock);
        try (Statement s = con.createStatement()) {
            s.executeUpdate("UPDATE vc_mathmodel SET privacy = 1 WHERE id = 910101"); // both MathModels private now
            con.commit();
        } finally {
            connectionFactory.release(con, lock);
        }
        AccessPolicy policy = new AccessPolicy(connectionFactory);
        assertFalse(policy.canReadGeometry(null, new KeyValue("910401")), "anonymous, geometry in private MathModels only");
        assertFalse(policy.canReadGeometry(OTHER, new KeyValue("910401")), "other user, geometry in private MathModels only");
        assertFalse(policy.canReadImage(OTHER, new KeyValue("910601")), "other user, image of that geometry");
        assertTrue(policy.canReadGeometry(OWNER, new KeyValue("910401")), "owner, own geometry");
        assertTrue(policy.canReadImage(OWNER, new KeyValue("910601")), "owner, own image");
    }
}
