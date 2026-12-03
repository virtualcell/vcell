package org.vcell.rest.rpc;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.List;
import java.util.TreeSet;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.vcell.util.document.User;

/**
 * The guest account is read-only over RPC too: the server lets the guest call only the read methods of its allowlist,
 * whatever the destination, and checks this before the request body is read.
 */
@Tag("Fast")
public class RpcGuestAllowlistTest {

	/**
	 * Every one a read. The desktop's own list (RemoteProxyVCellConnectionFactory) is the same less
	 * getVCInfoContainer, which current desktops read over REST and older ones still call here.
	 */
	private static final List<String> READS = List.of("doDataOperation", "getBioModelXML", "getDataIdentifiers",
			"getDataSetTimes", "getMathModelXML", "getMesh", "getNFSimMolecularConfigurations", "getODEData",
			"getParticleDataExists", "getPreferences", "getSimDataBlock", "getSimulationStatus", "getVCInfoContainer");

	@Test
	public void theAllowlistIsTheseReadsOnly() {
		assertEquals(new TreeSet<>(READS), new TreeSet<>(RpcRestlet.vcellguestAllowed));
	}

	@Test
	public void theGuestMayCallTheReads() {
		for (String method : READS) {
			assertNull(RpcRestlet.refusal(User.VCELL_GUEST_NAME, method), method);
		}
	}

	@Test
	public void theGuestIsRefusedEverythingElse() {
		for (String method : new String[]{"saveBioModel", "saveBioModelAs", "saveMathModel", "deleteBioModel",
				"deleteMathModel", "groupAddUser", "groupSetPublic", "startSimulation", "stopSimulation",
				"makeRemoteFile", "replacePreferences", "saveSimulation", "curate", "getSpecialUsers", "getvcinfocontainer", ""}) {
			assertNotNull(RpcRestlet.refusal(User.VCELL_GUEST_NAME, method), method);
		}
		assertNotNull(RpcRestlet.refusal(User.VCELL_GUEST_NAME, null));
	}

	@Test
	public void aNormalUserIsNotLimitedByTheGuestAllowlist() {
		assertNull(RpcRestlet.refusal("alice", "saveBioModel"));
		assertNotNull(RpcRestlet.refusal("alice", null), "a call must name its method");
	}
}
