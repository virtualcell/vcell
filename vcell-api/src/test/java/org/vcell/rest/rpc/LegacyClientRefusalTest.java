package org.vcell.rest.rpc;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/** The decision and the cleaning of the message, without a server; {@link RpcLegacyClientRefusalTest} runs it end to end. */
@Tag("Fast")
public class LegacyClientRefusalTest {

	private static final String MESSAGE = "This version of VCell is no longer supported. Please download the current version from https://vcell.org.";

	@Test
	public void unsetOrBlankIsOff() {
		assertNull(LegacyClientRefusal.clean(null));
		assertNull(LegacyClientRefusal.clean(""));
		assertNull(LegacyClientRefusal.clean("   \t \r\n  "));
		assertNull(LegacyClientRefusal.refusalFor(null, "getPreferences", null));
	}

	@Test
	public void theMessageIsCleaned() {
		assertEquals(MESSAGE, LegacyClientRefusal.clean("  " + MESSAGE + "  "));
		assertEquals("line one\nline two", LegacyClientRefusal.clean("line one\r\nline two"));
		assertEquals("ab\ncd", LegacyClientRefusal.clean("a\u0000b\u001b\rc\u007fd\u0085"));
		String longText = "x".repeat(2000);
		assertEquals(LegacyClientRefusal.MAX_MESSAGE_LENGTH, LegacyClientRefusal.clean(longText).length());
	}

	@Test
	public void onlyGetPreferencesIsRefused() {
		assertEquals(MESSAGE, LegacyClientRefusal.refusalFor(MESSAGE, "getPreferences", null));
		for (String method : new String[]{"getBioModelXML", "saveBioModel", "getSimulationStatus", "replacePreferences",
				"getpreferences", "", null}) {
			assertNull(LegacyClientRefusal.refusalFor(MESSAGE, method, null), String.valueOf(method));
		}
	}

	@Test
	public void desktopsOf83AndLaterAreNotRefused() {
		for (String version : new String[]{"Rel_Version_8.3.5_build_2", "Alpha_Version_8.3.6_build_1", "8.3.5.02",
				"Rel_Version_8.4.0_build_1", "Rel_Version_9.0.0_build_1", "Rel_Version_10.1.0_build_1"}) {
			assertTrue(LegacyClientRefusal.isCurrentClient(version), version);
			assertNull(LegacyClientRefusal.refusalFor(MESSAGE, "getPreferences", version), version);
		}
	}

	@Test
	public void olderOrUnreadableVersionsAreRefused() {
		for (String version : new String[]{"Rel_Version_8.1.9_build_3", "8.2.0.01", "Rel_Version_7.7.0_build_76",
				"unknown", "", "garbage", null}) {
			assertFalse(LegacyClientRefusal.isCurrentClient(version), String.valueOf(version));
			assertEquals(MESSAGE, LegacyClientRefusal.refusalFor(MESSAGE, "getPreferences", version), String.valueOf(version));
		}
	}

	@Test
	public void theExceptionIsAPlainJdkClassWithoutAStackTrace() {
		RuntimeException e = LegacyClientRefusal.exceptionFor(MESSAGE);
		assertEquals(RuntimeException.class, e.getClass());
		assertEquals(MESSAGE, e.getMessage());
		assertEquals(0, e.getStackTrace().length);
		assertNull(e.getCause());
	}
}
