package org.vcell.restq.db;

import cbit.vcell.message.server.dispatcher.SimulationDatabaseDirect;
import cbit.vcell.modeldb.DatabaseServerImpl;
import cbit.vcell.resource.PropertyLoader;
import cbit.vcell.solver.Simulation;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.vcell.restq.TestEndpointUtils;
import org.vcell.restq.config.CDIVCellConfigProvider;
import org.vcell.util.BigString;
import org.vcell.util.ObjectNotFoundException;
import org.vcell.util.PermissionException;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.User;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;

/**
 * {@link DatabaseServerImpl#getSimulationXML} on the real schema (init.sql): limited to administrators (from
 * {@code vc_specialusers}) and the VCell test account, and only for a simulation the caller can read, through a
 * BioModel or MathModel version that links it (owner, shared group, public). The in-process path the simulation
 * dispatcher uses ({@link DatabaseServerImpl#loadSimulationXML}, {@link SimulationDatabaseDirect#getSimulation})
 * makes no such check.
 *
 * <p>The simulation is the FRAP fixture (597714292), owned by Administrator (2, an admin in init.sql). Each scenario
 * uses a fresh {@link DatabaseServerImpl}: access decisions are cached per instance.
 */
@QuarkusTest
public class SimulationXmlAccessDbTest {

    private static final KeyValue SIM = new KeyValue("597714292");
    private static final User ADMIN = TestEndpointUtils.administratorUser;   // 2, admins
    private static final User NON_ADMIN = TestEndpointUtils.randomUser;      // 5, no claim
    private static final User TEST_ACCOUNT = new User(User.VCellTestAccountName, new KeyValue("920001"));
    private static final long MATHMODEL = 920101;
    private static final long LINK = 920201;
    private static final long GROUP = 920301;
    private static final long GROUP_ROW = 920302;

    @Inject
    AgroalConnectionFactory agroalConnectionFactory;

    @BeforeAll
    public static void setupConfig() {
        PropertyLoader.setConfigProvider(new CDIVCellConfigProvider());
    }

    @BeforeEach
    public void setup() throws Exception {
        removeFixture();
        TestEndpointUtils.clearAllBioModelEntries(agroalConnectionFactory);
        TestEndpointUtils.insertAdminsSimulation(newServer(), agroalConnectionFactory);
        execute("INSERT INTO vc_userinfo VALUES ( " + TEST_ACCOUNT.getID() + ",'" + TEST_ACCOUNT.getName() + "','x','t@example.com',"
                + "'empty','empty','empty','empty','empty','empty','empty','empty','empty','empty','empty',CURRENT_TIMESTAMP,'x' )");
    }

    @AfterEach
    public void cleanup() throws Exception {
        removeFixture();
        TestEndpointUtils.clearAllBioModelEntries(agroalConnectionFactory);
    }

    private void removeFixture() throws Exception {
        execute("DELETE FROM vc_mathmodelsim WHERE id = " + LINK);
        execute("DELETE FROM vc_mathmodel WHERE id = " + MATHMODEL);
        execute("DELETE FROM vc_group WHERE id = " + GROUP_ROW);
        execute("DELETE FROM vc_userinfo WHERE id = " + TEST_ACCOUNT.getID());
    }

    private DatabaseServerImpl newServer() throws Exception {
        return new DatabaseServerImpl(agroalConnectionFactory, agroalConnectionFactory.getKeyFactory());
    }

    private void execute(String sql) throws Exception {
        Object lock = new Object();
        Connection con = agroalConnectionFactory.getConnection(lock);
        try (Statement s = con.createStatement()) {
            s.executeUpdate(sql);
            con.commit();
        } finally {
            agroalConnectionFactory.release(con, lock);
        }
    }

    /** A MathModel version owned by Administrator, with the given privacy, linking the simulation. */
    private void linkFromMathModel(long privacy) throws Exception {
        long mathRef;
        Object lock = new Object();
        Connection con = agroalConnectionFactory.getConnection(lock);
        try (Statement s = con.createStatement(); ResultSet rs = s.executeQuery("SELECT mathRef FROM vc_simulation WHERE id = " + SIM)) {
            Assertions.assertTrue(rs.next(), "the fixture simulation is saved");
            mathRef = rs.getLong(1);
        } finally {
            agroalConnectionFactory.release(con, lock);
        }
        execute("INSERT INTO vc_mathmodel (id, name, ownerRef, privacy, versionDate, versionFlag, versionBranchID, mathRef)"
                + " VALUES (" + MATHMODEL + ", 'linking', " + ADMIN.getID() + ", " + privacy + ", CURRENT_TIMESTAMP, 0, " + MATHMODEL + ", " + mathRef + ")");
        execute("INSERT INTO vc_mathmodelsim (id, mathmodelRef, simRef) VALUES (" + LINK + ", " + MATHMODEL + ", " + SIM + ")");
    }

    @Test
    public void adminReadsAnExistingSimulation() throws Exception {
        BigString xml = newServer().getSimulationXML(ADMIN, SIM);
        Assertions.assertTrue(xml.toString().contains("FRAP"), "the simulation's VCML");
    }

    @Test
    public void adminGetsNotFoundForAMissingSimulation() throws Exception {
        Assertions.assertThrows(ObjectNotFoundException.class, () -> newServer().getSimulationXML(ADMIN, new KeyValue("987654321")));
    }

    @Test
    public void nonAdminCallerIsRefused() throws Exception {
        linkFromMathModel(0);   // even a public simulation
        PermissionException e = Assertions.assertThrows(PermissionException.class, () -> newServer().getSimulationXML(NON_ADMIN, SIM));
        Assertions.assertTrue(e.getMessage().contains("not authorized"), e.getMessage());
    }

    @Test
    public void readCheckRefusesAPrivateSimulation() throws Exception {
        Assertions.assertThrows(ObjectNotFoundException.class, () -> newServer().getSimulationXML(TEST_ACCOUNT, SIM));   // no document
        linkFromMathModel(1);   // a private document
        Assertions.assertThrows(ObjectNotFoundException.class, () -> newServer().getSimulationXML(TEST_ACCOUNT, SIM));
    }

    @Test
    public void readCheckAllowsAPublicSimulation() throws Exception {
        linkFromMathModel(0);
        Assertions.assertTrue(newServer().getSimulationXML(TEST_ACCOUNT, SIM).toString().contains("FRAP"));
    }

    @Test
    public void readCheckFollowsGroupSharing() throws Exception {
        linkFromMathModel(GROUP);   // shared with a group that does not yet include the test account
        Assertions.assertThrows(ObjectNotFoundException.class, () -> newServer().getSimulationXML(TEST_ACCOUNT, SIM));
        execute("INSERT INTO vc_group (id, groupid, userRef, isHiddenFromOwner, groupMemberHash) VALUES ("
                + GROUP_ROW + ", " + GROUP + ", " + TEST_ACCOUNT.getID() + ", 0, 0)");
        Assertions.assertTrue(newServer().getSimulationXML(TEST_ACCOUNT, SIM).toString().contains("FRAP"));
    }

    @Test
    public void inProcessLoadMakesNoAccessCheck() throws Exception {
        DatabaseServerImpl server = newServer();
        Assertions.assertTrue(server.loadSimulationXML(NON_ADMIN, SIM).toString().contains("FRAP"));
        Simulation sim = new SimulationDatabaseDirect(server.getAdminDBTopLevel(), server, false).getSimulation(NON_ADMIN, SIM);
        Assertions.assertEquals(SIM, sim.getVersion().getVersionKey());
    }
}
