package org.vcell.restq.legacy;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.io.ObjectInputStream;
import java.nio.charset.StandardCharsets;
import java.util.HexFormat;
import java.util.zip.InflaterInputStream;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.vcell.api.types.utils.DTOModelTransformerV0;

/**
 * The decision, the cleaning of the message and the response body, without a server ({@link LegacyRpcRefusalResourceTest}
 * runs it end to end). Ported from vcell-api's LegacyClientRefusalTest.
 * <p>
 * <b>The oracle for the body.</b> {@code legacy-rpc/refusal-golden.hex} is the Java serialization, before deflating,
 * of what vcell-api's refusal sent for {@link #MESSAGE}: {@code LegacyClientRefusal.exceptionFor(MESSAGE)} on master
 * before RPC was removed (a {@code RuntimeException} with that message and an empty stack trace), captured once. The
 * deflated bytes are compared with vcell-api's own serializer, {@code DTOModelTransformerV0.toCompressedSerialized},
 * which is still on the classpath.
 */
@Tag("Fast")
public class LegacyClientRefusalTest {

	static final String MESSAGE = "This version of VCell is no longer supported. Please download the current version from https://vcell.org.";

	static byte[] golden() throws Exception {
		try (InputStream in = LegacyClientRefusalTest.class.getClassLoader().getResourceAsStream("legacy-rpc/refusal-golden.hex")) {
			return HexFormat.of().parseHex(new String(in.readAllBytes(), StandardCharsets.US_ASCII).strip());
		}
	}

	static byte[] inflate(byte[] deflated) throws Exception {
		try (InputStream in = new InflaterInputStream(new ByteArrayInputStream(deflated))) {
			return in.readAllBytes();
		}
	}

	/** The old serializer applied to the old exception: the bytes vcell-api sent. */
	static byte[] asVcellApiSentIt(String message) throws Exception {
		RuntimeException e = new RuntimeException(message);
		e.setStackTrace(new StackTraceElement[0]);
		return DTOModelTransformerV0.toCompressedSerialized(e);
	}

	@Test
	public void theBodyIsByteForByteWhatVcellApiSent() throws Exception {
		byte[] body = LegacyClientRefusal.bodyFor(MESSAGE);
		assertArrayEquals(asVcellApiSentIt(MESSAGE), body, "deflated, as vcell-api's serializer writes it");
		assertArrayEquals(golden(), inflate(body), "serialized, as captured from vcell-api's refusal");
	}

	@Test
	public void negativeControl_anotherMessageIsNotTheGoldenBody() throws Exception {
		byte[] other = LegacyClientRefusal.bodyFor(MESSAGE + "!");
		assertFalse(java.util.Arrays.equals(golden(), inflate(other)), "the oracle must tell messages apart");
		RuntimeException tracked = new RuntimeException(MESSAGE);   // with its stack trace: not what was sent
		java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
		new java.io.ObjectOutputStream(bos).writeObject(tracked);
		assertFalse(java.util.Arrays.equals(golden(), bos.toByteArray()), "nor a body that carries a stack trace");
	}

	@Test
	public void theBodyReadsAsAn81DesktopReadsIt() throws Exception {
		Object reply;
		try (ObjectInputStream in = new ObjectInputStream(new InflaterInputStream(new ByteArrayInputStream(LegacyClientRefusal.bodyFor(MESSAGE))))) {
			reply = in.readObject();
		}
		assertEquals(RuntimeException.class, reply.getClass());
		assertEquals(MESSAGE, ((RuntimeException) reply).getMessage());
		assertEquals(0, ((RuntimeException) reply).getStackTrace().length);
		assertNull(((RuntimeException) reply).getCause());
	}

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
	public void theTenantResolverMatchesOnlyTheRpcPath() {
		assertTrue(LegacyRpcTenantResolver.isLegacyRpcPath("/api/v0/rpc"));
		assertTrue(LegacyRpcTenantResolver.isLegacyRpcPath("/api/v0/rpc/"));
		for (String path : new String[]{"/api/v0/rpcx", "/api/v0/rpc/x", "/api/v1/users/me", "/api/v0/", "/", ""}) {
			assertFalse(LegacyRpcTenantResolver.isLegacyRpcPath(path), path);
		}
	}
}
