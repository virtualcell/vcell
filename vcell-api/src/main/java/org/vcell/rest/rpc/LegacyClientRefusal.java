package org.vcell.rest.rpc;

import java.util.concurrent.atomic.AtomicLong;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import cbit.vcell.resource.ClientIdentification;
import cbit.vcell.resource.PropertyLoader;

/**
 * A site switch that makes the v0 API turn legacy desktops away with one short message, so that they update.
 * <p>
 * <b>Why {@code getPreferences}.</b> Every 8.1-line desktop login, the guest's included, calls the RPC
 * {@code getPreferences} right after connecting (8.1.9.03 {@code ClientServerManager.changeConnection}). When that call
 * answers HTTP 500 with a compressed, serialized exception as the body, the 8.1 client takes the exception's message
 * and shows "Server connection failed:" followed by that message, with no stack trace, and stays disconnected.
 * Current master-line desktops do not call this RPC: a signed-in session reads its preferences from {@code /api/v2}
 * and a guest's are local (#2387 AA-10). Master-line builds before 8.3.5.02 still call it and send no
 * {@code VCell-Client-Version} header, so they are refused like 8.1 (dev and stage installs only). Builds from
 * 8.3.5.02 send the header and are exempt. Every other RPC is left alone.
 * <p>
 * <b>The setting.</b> {@link PropertyLoader#legacyClientRefusalMessage}, in a container
 * {@code VCELL_LEGACY_CLIENT_REFUSAL_MESSAGE}. Unset or blank means off. The text is cleaned ({@link #clean}).
 * <p>
 * <b>8.3 and later are never refused.</b> A desktop that names its version in {@code VCell-Client-Version}
 * ({@link ClientIdentification}, sent since 8.3.5.02) of 8.3 or later is let through, so a development desktop that still
 * calls the RPC is not turned away. 8.1 desktops send no such header.
 */
final class LegacyClientRefusal {

	private static final Logger lg = LogManager.getLogger(LegacyClientRefusal.class);

	/** The one RPC method that is refused. */
	static final String REFUSED_METHOD = "getPreferences";
	/** Longest message kept. 8.1 shows it in a dialog; a short one reads best. */
	static final int MAX_MESSAGE_LENGTH = 500;
	/** The {@code error.type} written in the RPC call's telemetry line for a refused call. */
	static final String TELEMETRY_ERROR_TYPE = "LegacyClientRefused";
	/** The first {@code major.minor} in the version header, e.g. {@code Rel_Version_8.3.5_build_2} or {@code 8.3.5.02}. */
	private static final Pattern MAJOR_MINOR = Pattern.compile("(\\d{1,4})\\.(\\d{1,4})");

	private static final AtomicLong refusals = new AtomicLong();

	private LegacyClientRefusal() { }

	/** The configured message, cleaned, or null when the switch is off. */
	static String configuredMessage() {
		return clean(PropertyLoader.getProperty(PropertyLoader.legacyClientRefusalMessage, null));
	}

	/**
	 * The text a site set, made fit to show: line breaks become {@code \n}, every other control character is dropped,
	 * surrounding white space is trimmed and the text is cut to {@value #MAX_MESSAGE_LENGTH} characters. Null for a
	 * null or blank setting (the switch is off).
	 */
	static String clean(String raw) {
		if (raw == null) {
			return null;
		}
		String s = raw.replace("\r\n", "\n").replace('\r', '\n');
		StringBuilder sb = new StringBuilder(Math.min(s.length(), MAX_MESSAGE_LENGTH));
		for (int i = 0; i < s.length(); i++) {
			char c = s.charAt(i);
			if (c == '\n' || !Character.isISOControl(c)) {
				sb.append(c);
			}
		}
		String cleaned = sb.toString().strip();
		if (cleaned.length() > MAX_MESSAGE_LENGTH) {
			cleaned = cleaned.substring(0, MAX_MESSAGE_LENGTH).strip();
		}
		return cleaned.isEmpty() ? null : cleaned;
	}

	/** True when {@code clientVersion} (the {@code VCell-Client-Version} header) names 8.3 or later. */
	static boolean isCurrentClient(String clientVersion) {
		if (clientVersion == null) {
			return false;
		}
		Matcher m = MAJOR_MINOR.matcher(clientVersion);
		if (!m.find()) {
			return false;
		}
		int major = Integer.parseInt(m.group(1));
		int minor = Integer.parseInt(m.group(2));
		return major > 8 || (major == 8 && minor >= 3);
	}

	/**
	 * The message to refuse this call with, or null if it goes on as usual: the switch must be on ({@code message}
	 * not null), the call must be {@value #REFUSED_METHOD}, and the client must not name a version of 8.3 or later.
	 */
	static String refusalFor(String message, String method, String clientVersion) {
		if (message == null || !REFUSED_METHOD.equals(method) || isCurrentClient(clientVersion)) {
			return null;
		}
		return message;
	}

	/**
	 * The response body that 8.1 turns into a clean message: a plain JDK exception (so the old client can read it) with
	 * no stack trace (nothing about the server is sent).
	 */
	static RuntimeException exceptionFor(String message) {
		RuntimeException e = new RuntimeException(message);
		e.setStackTrace(new StackTraceElement[0]);
		return e;
	}

	/** One INFO line per refusal, with a running count. No token, no message text. */
	static void logRefusal(String userName, String clientVersion) {
		long n = refusals.incrementAndGet();
		String version = ClientIdentification.clean(clientVersion, ClientIdentification.MAX_NAME_LENGTH);
		lg.info("refused legacy desktop login (" + REFUSED_METHOD + "): user=" + userName
				+ ", client version=" + (version == null ? "not sent" : version) + "; refusals since start: " + n);
	}

	/** Refusals since the service started. */
	static long refusalCount() {
		return refusals.get();
	}
}
