package org.vcell.rest.server;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Set;
import java.util.TreeMap;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.SpecialUser.SPECIAL_CLAIM;
import org.vcell.util.document.User;

/**
 * RPC B1 {@code getSpecialUsers} as the api pod answers it ({@code RpcRestlet} → {@link RestDatabaseService#getSpecialUsers}):
 * the caller's own entries only (docs/api-v2-identity-events-design.md ID-3), in the same type. The whole table stays
 * what {@code DatabaseServerImpl} answers in-process (sched, vcell-admin): see vcell-rest's SpecialUsersRpcTest.
 */
@Tag("Fast")
public class RestDatabaseServiceSpecialUsersTest {

	static final User ADMIN = new User("Administrator", new KeyValue("2"));
	static final User POWER = new User("powerUser", new KeyValue("20"));
	static final User NOBODY = new User("nobody", new KeyValue("22"));

	/** A service whose database answers this whole table, as DbDriver.getSpecialUsers builds it. */
	static RestDatabaseService serviceWithWholeTable() {
		return new RestDatabaseService() {
			@Override
			protected TreeMap<SPECIAL_CLAIM, TreeMap<User, String>> allSpecialUsers(User user) {
				TreeMap<SPECIAL_CLAIM, TreeMap<User, String>> all = new TreeMap<>();
				for (SPECIAL_CLAIM c : SPECIAL_CLAIM.values()) {
					all.computeIfAbsent(c, k -> new TreeMap<>(new User.UserNameComparator())).put(ADMIN, null);
				}
				all.get(SPECIAL_CLAIM.powerUsers).put(POWER, "long runs");
				return all;
			}
		};
	}

	@Test
	public void theCallerGetsOnlyTheirOwnEntries() throws Exception {
		RestDatabaseService service = serviceWithWholeTable();
		TreeMap<SPECIAL_CLAIM, TreeMap<User, String>> power = service.getSpecialUsers(POWER);
		assertEquals(Set.of(SPECIAL_CLAIM.powerUsers), power.keySet());
		assertEquals(List.of(POWER.getName()), power.get(SPECIAL_CLAIM.powerUsers).keySet().stream().map(User::getName).toList());
		assertEquals("long runs", power.get(SPECIAL_CLAIM.powerUsers).get(POWER));

		TreeMap<SPECIAL_CLAIM, TreeMap<User, String>> admin = service.getSpecialUsers(ADMIN);
		assertEquals(Set.of(SPECIAL_CLAIM.values()), admin.keySet());
		for (TreeMap<User, String> holders : admin.values()) {
			assertEquals(List.of(ADMIN.getName()), holders.keySet().stream().map(User::getName).toList(), "only the caller");
		}
		assertTrue(service.getSpecialUsers(NOBODY).isEmpty());
		assertTrue(service.getSpecialUsers(null).isEmpty());
	}

	/** What the desktop asks ({@code get(powerUsers).containsKey(loginUser)}) is answered as from the whole table. */
	@Test
	public void theDesktopsPowerUserCheckIsUnchanged() throws Exception {
		RestDatabaseService service = serviceWithWholeTable();
		TreeMap<SPECIAL_CLAIM, TreeMap<User, String>> all = service.allSpecialUsers(null);
		for (User login : new User[]{ADMIN, POWER, NOBODY}) {
			User desktopUser = new User(login.getName(), new KeyValue(login.getID().toString()));
			TreeMap<User, String> after = service.getSpecialUsers(login).get(SPECIAL_CLAIM.powerUsers);
			assertEquals(all.get(SPECIAL_CLAIM.powerUsers).containsKey(desktopUser),
					after != null && after.containsKey(desktopUser), login.getName());
		}
	}
}
