package org.vcell.restq;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import cbit.vcell.biomodel.BioModel;
import cbit.vcell.mathmodel.MathModel;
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
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.vcell.restq.config.CDIVCellConfigProvider;
import org.vcell.restq.db.AgroalConnectionFactory;
import org.vcell.restq.services.BioModelRestService;
import org.vcell.util.BigString;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.User;
import org.vcell.util.document.VersionFlag;
import org.vcell.util.document.VersionableType;

/**
 * The owner-side race with a curator's publish (API v2 step 4b review): the RPC sharing calls
 * ({@code DbDriver.groupSetPrivate}, {@code groupSetPublic}, {@code groupAddUser}, {@code groupRemoveUser}) refuse a
 * published version in {@code permissionInit}, at read time. A publish that commits between that read and the call's
 * {@code UPDATE … SET privacy} must not leave the version published with changed access: the update's
 * {@code AND versionFlag <> Published} matches no row, and the call is refused as {@code permissionInit} refuses it.
 *
 * <p>A transaction holds the version's row with an uncommitted {@code versionFlag = Published}; the sharing call reads
 * the committed (unpublished) flag, passes {@code permissionInit}, and its update waits for the row lock (seen in
 * PostgreSQL's pg_stat_activity); the publish commits; the update re-checks its condition and changes nothing.
 */
@QuarkusTest
public class SharingPublishRaceTest {

    static final User OWNER = TestEndpointUtils.randomUser;
    static final User MEMBER = TestEndpointUtils.vcellNagiosUser;

    @Inject
    AgroalConnectionFactory agroalConnectionFactory;

    @Inject
    BioModelRestService bioModelRestService;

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
    @AfterEach
    public void cleanup() throws Exception {
        TestEndpointUtils.clearAllBioModelEntries(agroalConnectionFactory);
    }

    /** The sharing call, and how the version is shared before it (so that the call is allowed and changes privacy). */
    enum Call { SET_PRIVATE, SET_PUBLIC, ADD_USER, REMOVE_USER }

    private DatabaseServerImpl databaseServer() throws Exception {
        return new DatabaseServerImpl(agroalConnectionFactory, agroalConnectionFactory.getKeyFactory());
    }

    private KeyValue document(VersionableType type) throws Exception {
        String name = "SharingRace " + System.nanoTime();
        if (type == VersionableType.BioModelMetaData) {
            BioModel model = TestEndpointUtils.getTestBioModel();
            model.setName(name);
            return bioModelRestService.save(OWNER, XmlHelper.bioModelToXML(model), null, null).getVersion().getVersionKey();
        }
        MathModel model = TestEndpointUtils.getTestMathModel();
        model.setName(name);
        return XmlHelper.XMLToMathModel(new XMLSource(databaseServer().saveMathModel(OWNER,
                new BigString(XmlHelper.mathModelToXML(model)), null).toString())).getVersion().getVersionKey();
    }

    private static String table(VersionableType type) {
        return type == VersionableType.BioModelMetaData ? "vc_biomodel" : "vc_mathmodel";
    }

    @ParameterizedTest
    @EnumSource(Call.class)
    public void aSharingChangeThatLosesTheRaceToAPublishChangesNothing(Call call) throws Exception {
        for (VersionableType type : new VersionableType[]{VersionableType.BioModelMetaData, VersionableType.MathModelMetaData}) {
            KeyValue key = document(type);
            DatabaseServerImpl db = databaseServer();
            switch (call) {
                case SET_PRIVATE -> db.groupSetPublic(OWNER, type, key);
                case REMOVE_USER -> db.groupAddUser(OWNER, type, key, MEMBER.getName(), false);
                default -> { }   // private: SET_PUBLIC and ADD_USER change it
            }
            long privacyBefore = queryLong("SELECT privacy FROM " + table(type) + " WHERE id = ?", key);

            Throwable refused = runWhileAPublishHoldsTheRow(type, key, () -> {
                DatabaseServerImpl caller = databaseServer();
                switch (call) {
                    case SET_PRIVATE -> caller.groupSetPrivate(OWNER, type, key);
                    case SET_PUBLIC -> caller.groupSetPublic(OWNER, type, key);
                    case ADD_USER -> caller.groupAddUser(OWNER, type, key, MEMBER.getName(), false);
                    case REMOVE_USER -> caller.groupRemoveUser(OWNER, type, key, MEMBER.getName(), false);
                }
                return null;
            });
            assertTrue(refused != null && String.valueOf(refused.getMessage()).contains("PUBLISHED"),
                    call + " " + type + ": refused as permissionInit refuses a published version, got " + refused);
            assertEquals(VersionFlag.Published.getIntValue(), queryLong("SELECT versionFlag FROM " + table(type) + " WHERE id = ?", key));
            assertEquals(privacyBefore, queryLong("SELECT privacy FROM " + table(type) + " WHERE id = ?", key),
                    call + " " + type + ": a published version keeps its access");
        }
    }

    /**
     * Runs {@code sharing} while another transaction holds the version's row with an uncommitted
     * {@code versionFlag = Published}, commits that transaction once the call's update waits for the row lock, and
     * returns what the call threw (null if it returned).
     */
    private Throwable runWhileAPublishHoldsTheRow(VersionableType type, KeyValue key, java.util.concurrent.Callable<Void> sharing) throws Exception {
        Object lock = new Object();
        Connection publisher = agroalConnectionFactory.getConnection(lock);
        ExecutorService pool = Executors.newSingleThreadExecutor();
        try {
            publisher.setAutoCommit(false);
            try (PreparedStatement ps = publisher.prepareStatement("UPDATE " + table(type) + " SET versionFlag = ? WHERE id = ?")) {
                ps.setInt(1, VersionFlag.Published.getIntValue());
                ps.setLong(2, Long.parseLong(key.toString()));
                assertEquals(1, ps.executeUpdate());
            }
            Future<Void> call = pool.submit(sharing);
            long deadline = System.currentTimeMillis() + 30_000;
            while (!aSharingUpdateWaitsForARowLock()) {
                if (call.isDone()) {
                    publisher.rollback();
                    try {
                        call.get();
                        throw new AssertionError("the sharing call finished without waiting for the row");
                    } catch (ExecutionException e) {
                        throw new AssertionError("the sharing call failed without waiting for the row", e.getCause());
                    }
                }
                if (System.currentTimeMillis() > deadline) {
                    publisher.rollback();
                    throw new AssertionError("the sharing call's update never waited for the row lock");
                }
                Thread.sleep(50);
            }
            publisher.commit();
            try {
                call.get(60, TimeUnit.SECONDS);
                return null;
            } catch (ExecutionException e) {
                return e.getCause();
            }
        } finally {
            pool.shutdownNow();
            agroalConnectionFactory.release(publisher, lock);
        }
    }

    private boolean aSharingUpdateWaitsForARowLock() throws SQLException {
        Object lock = new Object();
        Connection con = agroalConnectionFactory.getConnection(lock);
        try (PreparedStatement ps = con.prepareStatement(
                "SELECT COUNT(*) FROM pg_stat_activity WHERE wait_event_type = 'Lock' AND query ILIKE 'UPDATE%privacy%'")) {
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                int waiting = rs.getInt(1);
                con.commit();
                return waiting > 0;
            }
        } finally {
            agroalConnectionFactory.release(con, lock);
        }
    }

    private long queryLong(String sql, KeyValue key) throws SQLException {
        Object lock = new Object();
        Connection con = agroalConnectionFactory.getConnection(lock);
        try (PreparedStatement ps = con.prepareStatement(sql)) {
            ps.setLong(1, Long.parseLong(key.toString()));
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
}
