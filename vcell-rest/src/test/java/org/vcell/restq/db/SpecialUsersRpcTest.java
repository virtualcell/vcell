package org.vcell.restq.db;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Set;
import java.util.TreeMap;

import cbit.vcell.message.server.dispatcher.SimulationDatabaseDirect;
import cbit.vcell.modeldb.DatabaseServerImpl;
import cbit.vcell.modeldb.DbDriver;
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
 * key 20, holds three; vcellNagios, key 3, none). The api pod's RPC answer ({@code RestDatabaseService.getSpecialUsers},
 * vcell-api's RestDatabaseServiceSpecialUsersTest) is {@link DbDriver#onlyEntriesOf} of the whole table: here, on real
 * rows, it holds only the caller. The control: in-process readers ({@link DatabaseServerImpl#getSpecialUsers}, and
 * sched's {@link SimulationDatabaseDirect#getSpecialUsers}, which vcell-admin also uses) still see every user.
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
        TreeMap<SPECIAL_CLAIM, TreeMap<User, String>> all = server.getSpecialUsers(ADMIN);

        TreeMap<SPECIAL_CLAIM, TreeMap<User, String>> admin = DbDriver.onlyEntriesOf(all, ADMIN);
        assertEquals(Set.of(SPECIAL_CLAIM.values()), admin.keySet(), "every claim the caller holds");
        for (TreeMap<User, String> holders : admin.values()) {
            assertEquals(List.of(ADMIN.getName()), holders.keySet().stream().map(User::getName).toList(), "only the caller");
        }

        TreeMap<SPECIAL_CLAIM, TreeMap<User, String>> dev0 = DbDriver.onlyEntriesOf(all, DEV0);
        assertEquals(Set.of(SPECIAL_CLAIM.admins, SPECIAL_CLAIM.powerUsers, SPECIAL_CLAIM.publicationEditors), dev0.keySet());
        for (TreeMap<User, String> holders : dev0.values()) {
            assertEquals(List.of(DEV0.getName()), holders.keySet().stream().map(User::getName).toList(), "only the caller");
        }
        assertTrue(DbDriver.onlyEntriesOf(all, NAGIOS).isEmpty(), "a user with no claim gets an empty map");
    }

    /** The control: in-process readers (sched, vcell-admin, DatabaseServerImpl) still read the whole table. */
    @Test
    public void inProcessReadersStillSeeEveryUser() throws Exception {
        TreeMap<SPECIAL_CLAIM, TreeMap<User, String>> sched = new SimulationDatabaseDirect(server.getAdminDBTopLevel(), server, false)
                .getSpecialUsers();
        assertEquals(Set.of(ADMIN.getName(), DEV0.getName()),
                Set.copyOf(sched.get(SPECIAL_CLAIM.admins).keySet().stream().map(User::getName).toList()));
        assertEquals(sched, server.getSpecialUsers(NAGIOS), "DatabaseServerImpl answers the whole table whoever asks");
    }
}
