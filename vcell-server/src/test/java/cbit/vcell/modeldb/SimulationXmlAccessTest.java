package cbit.vcell.modeldb;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.vcell.access.AccessPolicy;
import org.vcell.db.ConnectionFactory;
import org.vcell.util.ObjectNotFoundException;
import org.vcell.util.PermissionException;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.SpecialUser;
import org.vcell.util.document.User;

import java.lang.reflect.Proxy;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * {@link DatabaseServerImpl#requireSimulationXmlAccess}: who may read a simulation's VCML through the RPC method
 * {@code getSimulationXML}. The database decisions ({@link AccessPolicy#isAdmin}, {@link AccessPolicy#canReadSimulation})
 * are stood in for here; their SQL is covered by {@code AccessPolicySqlTest}.
 */
@Tag("Fast")
public class SimulationXmlAccessTest {

	private static final User ADMIN = new User("admin1", new KeyValue("10"));
	private static final User OWNER = new User("owner1", new KeyValue("20"));
	private static final User MEMBER = new User("member1", new KeyValue("30"));
	private static final User OTHER = new User("other1", new KeyValue("40"));
	private static final User TEST_ACCOUNT = new User(User.VCellTestAccountName, new KeyValue("50"));

	private static final KeyValue PRIVATE_SIM = new KeyValue("1001");   // owned by OWNER, linked by a private document
	private static final KeyValue SHARED_SIM = new KeyValue("1002");    // linked by a document shared with MEMBER
	private static final KeyValue PUBLIC_SIM = new KeyValue("1003");    // linked by a public document
	private static final KeyValue TEST_SIM = new KeyValue("1004");      // owned by TEST_ACCOUNT
	private static final KeyValue MISSING_SIM = new KeyValue("9999");

	/** The decisions the database would make for the fixture above. Admins read every existing simulation. */
	private static final class StandInPolicy extends AccessPolicy {
		private final Set<KeyValue> admins;
		private final Map<KeyValue, Set<KeyValue>> readersBySim;   // caller keys; null key = anyone (public)
		private final Set<KeyValue> existingSims;
		int canReadCalls = 0;

		StandInPolicy(Set<KeyValue> admins, Map<KeyValue, Set<KeyValue>> readersBySim) {
			super(noConnections());
			this.admins = admins;
			this.readersBySim = readersBySim;
			this.existingSims = readersBySim.keySet();
		}

		@Override
		public boolean isAdmin(User caller) {
			return caller != null && admins.contains(caller.getID());
		}

		@Override
		public boolean canReadSimulation(User caller, KeyValue simulationKey) {
			canReadCalls++;
			if (!existingSims.contains(simulationKey)) return false;
			if (isAdmin(caller)) return true;
			Set<KeyValue> readers = readersBySim.get(simulationKey);
			return readers.contains(PUBLIC) || (caller != null && readers.contains(caller.getID()));
		}
	}

	private static final KeyValue PUBLIC = new KeyValue("0");

	private static ConnectionFactory noConnections() {
		return (ConnectionFactory) Proxy.newProxyInstance(ConnectionFactory.class.getClassLoader(),
				new Class<?>[]{ConnectionFactory.class}, (proxy, method, args) -> {
					throw new UnsupportedOperationException("no database in this test");
				});
	}

	private static StandInPolicy policy() {
		return new StandInPolicy(Set.of(ADMIN.getID()), Map.of(
				PRIVATE_SIM, Set.of(OWNER.getID()),
				SHARED_SIM, Set.of(OWNER.getID(), MEMBER.getID()),
				PUBLIC_SIM, Set.of(OWNER.getID(), PUBLIC),
				TEST_SIM, Set.of(TEST_ACCOUNT.getID())));
	}

	@Test
	public void nonAdminCallerIsRefused() {
		StandInPolicy p = policy();
		for (User caller : new User[]{OWNER, MEMBER, OTHER}) {
			for (KeyValue sim : new KeyValue[]{PRIVATE_SIM, SHARED_SIM, PUBLIC_SIM}) {
				PermissionException e = assertThrows(PermissionException.class,
						() -> DatabaseServerImpl.requireSimulationXmlAccess(p, caller, sim), caller + " " + sim);
				assertEquals(true, e.getMessage().contains("not authorized"), e.getMessage());
			}
		}
		assertEquals(0, p.canReadCalls, "refused before the simulation is looked at");
	}

	@Test
	public void callerWithoutIdentityIsRefused() {
		StandInPolicy p = policy();
		assertThrows(PermissionException.class, () -> DatabaseServerImpl.requireSimulationXmlAccess(p, null, PUBLIC_SIM));
		assertThrows(PermissionException.class,
				() -> DatabaseServerImpl.requireSimulationXmlAccess(p, new User("admin1", null), PUBLIC_SIM));
	}

	@Test
	public void adminClaimOnTheUserObjectIsNotUsed() {
		SpecialUser claimsAdmin = new SpecialUser("other1", OTHER.getID(), new SpecialUser.SPECIAL_CLAIM[]{SpecialUser.SPECIAL_CLAIM.admins});
		assertThrows(PermissionException.class,
				() -> DatabaseServerImpl.requireSimulationXmlAccess(policy(), claimsAdmin, PUBLIC_SIM));
	}

	@Test
	public void adminReadsAnExistingSimulation() {
		StandInPolicy p = policy();
		for (KeyValue sim : new KeyValue[]{PRIVATE_SIM, SHARED_SIM, PUBLIC_SIM, TEST_SIM}) {
			assertDoesNotThrow(() -> DatabaseServerImpl.requireSimulationXmlAccess(p, ADMIN, sim), sim.toString());
		}
	}

	@Test
	public void adminGetsNotFoundForAMissingSimulation() {
		assertThrows(ObjectNotFoundException.class,
				() -> DatabaseServerImpl.requireSimulationXmlAccess(policy(), ADMIN, MISSING_SIM));
		assertThrows(ObjectNotFoundException.class,
				() -> DatabaseServerImpl.requireSimulationXmlAccess(policy(), ADMIN, null));
	}

	@Test
	public void testAccountReadsWhatItCanRead() {
		StandInPolicy p = policy();
		assertDoesNotThrow(() -> DatabaseServerImpl.requireSimulationXmlAccess(p, TEST_ACCOUNT, TEST_SIM));   // owner
		assertDoesNotThrow(() -> DatabaseServerImpl.requireSimulationXmlAccess(p, TEST_ACCOUNT, PUBLIC_SIM)); // public
	}

	@Test
	public void readCheckRefusesASimulationTheCallerCannotRead() {
		StandInPolicy p = policy();
		assertThrows(ObjectNotFoundException.class,
				() -> DatabaseServerImpl.requireSimulationXmlAccess(p, TEST_ACCOUNT, PRIVATE_SIM));   // private, not the owner
		assertThrows(ObjectNotFoundException.class,
				() -> DatabaseServerImpl.requireSimulationXmlAccess(p, TEST_ACCOUNT, SHARED_SIM));    // shared, not a member
		assertThrows(ObjectNotFoundException.class,
				() -> DatabaseServerImpl.requireSimulationXmlAccess(p, TEST_ACCOUNT, MISSING_SIM));
	}

	@Test
	public void readCheckFollowsSharing() {
		StandInPolicy p = new StandInPolicy(Set.of(), Map.of(
				SHARED_SIM, Set.of(OWNER.getID(), TEST_ACCOUNT.getID())));   // shared with the test account
		assertDoesNotThrow(() -> DatabaseServerImpl.requireSimulationXmlAccess(p, TEST_ACCOUNT, SHARED_SIM));
	}
}
