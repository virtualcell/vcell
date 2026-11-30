package org.vcell.restq.v2.auth;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cbit.vcell.resource.PropertyLoader;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.vcell.access.AccessPolicy;
import org.vcell.restq.config.CDIVCellConfigProvider;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.User;

/**
 * The shared {@link AccessPolicy} is injectable, one instance per process, and its SQL runs against the real
 * schema of {@code init.sql} (all tables and the {@code bmsim_simref}, {@code mmsim_simref},
 * {@code sim_parentsimref} indexes). The access matrix itself is {@code AccessPolicySqlTest} in vcell-server, on
 * Oracle and PostgreSQL.
 */
@QuarkusTest
public class AccessPolicyWiringTest {

    @Inject
    AccessPolicy accessPolicy;

    @Inject
    AccessPolicy accessPolicyAgain;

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
        // an admin runs the existence queries
        User admin = new User("Administrator", new KeyValue("2"));
        assertFalse(accessPolicy.canReadResults(admin, unknown));
        assertFalse(accessPolicy.canReadBioModel(admin, unknown));
        assertFalse(accessPolicy.canReadMathModel(admin, unknown));
    }
}
