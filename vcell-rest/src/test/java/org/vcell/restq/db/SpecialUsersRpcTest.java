package org.vcell.restq.db;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Set;
import java.util.TreeMap;

import cbit.vcell.message.server.dispatcher.SimulationDatabaseDirect;
import cbit.vcell.modeldb.DatabaseServerImpl;
import cbit.vcell.modeldb.LocalUserMetaDbServer;
import cbit.vcell.resource.PropertyLoader;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.vcell.restq.TestEndpointUtils;
import org.vcell.restq.config.CDIVCellConfigProvider;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.SpecialUser.SPECIAL_CLAIM;
import org.vcell.util.document.User;

/**
 * RPC B1 {@code getSpecialUsers} against the database (init.sql: Administrator, key 2, holds all four claims; dev0,
 * key 20, holds three; vcellNagios, key 3, none): the answer holds only the caller's own entries
 * (docs/api-v2-identity-events-design.md ID-3). {@link DatabaseServerImpl#getSpecialUsers} is what both RPC paths call
 * (the api pod's {@code RpcRestlet} through {@code RestDatabaseService}, and a dispatched RPC request with the caller
 * bound), and {@link LocalUserMetaDbServer} is the in-process {@code UserMetaDbServer}. sched's whole-table read
 * ({@link SimulationDatabaseDirect#getSpecialUsers}) is the control: it still sees every user.
 */
@QuarkusTest
public class SpecialUsersRpcTest {

    static final User ADMIN = TestEndpointUtils.administratorUser;
    static final User NAGIOS = TestEndpointUtils.vcellNagiosUser;
    static final User DEV0 = new User("dev0", new KeyValue("20"));

    @Inject
    AgroalConnectionFactory agroalConnectionFactory;

    DatabaseServerImpl server;

    @BeforeAll
    public static void setupConfig() {
        PropertyLoader.setConfigProvider(new CDIVCellConfigProvider());
    }

    @BeforeEach
    public void setup() throws Exception {
        server = new DatabaseServerImpl(agroalConnectionFactory, agroalConnectionFactory.getKeyFactory());
    }

    @Test
    public void theRpcAnswerHoldsOnlyTheCallersEntries() throws Exception {
        TreeMap<SPECIAL_CLAIM, TreeMap<User, String>> admin = server.getSpecialUsers(ADMIN);
        assertEquals(Set.of(SPECIAL_CLAIM.values()), admin.keySet(), "every claim the caller holds");
        for (TreeMap<User, String> holders : admin.values()) {
            assertEquals(List.of(ADMIN.getName()), holders.keySet().stream().map(User::getName).toList(), "only the caller");
        }

        TreeMap<SPECIAL_CLAIM, TreeMap<User, String>> dev0 = server.getSpecialUsers(DEV0);
        assertEquals(Set.of(SPECIAL_CLAIM.admins, SPECIAL_CLAIM.powerUsers, SPECIAL_CLAIM.publicationEditors), dev0.keySet());
        for (TreeMap<User, String> holders : dev0.values()) {
            assertEquals(List.of(DEV0.getName()), holders.keySet().stream().map(User::getName).toList(), "only the caller");
        }

        assertTrue(server.getSpecialUsers(NAGIOS).isEmpty(), "a user with no claim gets an empty map");
        assertTrue(server.getSpecialUsers(null).isEmpty(), "no caller, no entries");
    }

    /** The desktop's question, answered from the narrowed map, as from the whole table. */
    @Test
    public void theDesktopsPowerUserCheckIsUnchanged() throws Exception {
        TreeMap<SPECIAL_CLAIM, TreeMap<User, String>> all = server.getAllSpecialUsers();
        for (User login : new User[]{ADMIN, DEV0, NAGIOS}) {
            TreeMap<User, String> before = all.get(SPECIAL_CLAIM.powerUsers);
            TreeMap<User, String> after = server.getSpecialUsers(login).get(SPECIAL_CLAIM.powerUsers);
            assertEquals(before != null && before.containsKey(login), after != null && after.containsKey(login), login.getName());
        }
    }

    @Test
    public void theInProcessUserMetaDbServerAnswersTheSame() throws Exception {
        LocalUserMetaDbServer local = new LocalUserMetaDbServer(agroalConnectionFactory, agroalConnectionFactory.getKeyFactory(), DEV0);
        assertEquals(server.getSpecialUsers(DEV0), local.getSpecialUsers());
    }

    /** The control: server code that needs every user (sched, vcell-admin) still reads the whole table. */
    @Test
    public void schedStillReadsTheWholeTable() throws Exception {
        TreeMap<SPECIAL_CLAIM, TreeMap<User, String>> all = new SimulationDatabaseDirect(server.getAdminDBTopLevel(), server, false)
                .getSpecialUsers();
        assertEquals(Set.of(ADMIN.getName(), DEV0.getName()),
                Set.copyOf(all.get(SPECIAL_CLAIM.admins).keySet().stream().map(User::getName).toList()));
        assertEquals(all, server.getAllSpecialUsers());
    }
}
