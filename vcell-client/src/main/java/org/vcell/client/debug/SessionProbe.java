/*
 * Copyright (C) 1999-2011 University of Connecticut Health Center
 *
 * Licensed under the MIT License (the "License").
 * You may not use this file except in compliance with the License.
 * You may obtain a copy of the License at:
 *
 *  http://www.opensource.org/licenses/mit-license.php
 */

package org.vcell.client.debug;

import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.TimeUnit;

import org.vcell.api.server.ClientServerManager;
import org.vcell.api.server.ConnectionStatus;
import org.vcell.util.document.User;
import org.vcell.util.document.VCellSoftwareVersion;

import cbit.vcell.client.VCellClient;
import cbit.vcell.resource.ClientIdentification;

/**
 * The client's session as the client itself holds it: connected or not, signed in or not and as whom, which server,
 * which version and client name, and the feature switches it runs with.
 *
 * <p>Read from {@link ClientServerManager}, never from the UI. The welcome window's text cannot answer "signed in?":
 * "Signed in" is a substring of "Not signed in", and the user's name is in neither.
 */
final class SessionProbe {

	/** Longest a probe waits for the connection's lock (held while connecting); after that it reports busy. */
	private static final long LOCK_WAIT_MS = 2_000;

	/** One daemon thread for probes: a probe stuck on the manager's lock must not tie up a shared pool. */
	private static final java.util.concurrent.ExecutorService PROBE = java.util.concurrent.Executors.newSingleThreadExecutor(r -> {
		Thread t = new Thread(r, "swing-debug-bridge-session");
		t.setDaemon(true);
		return t;
	});
	/** The probe still waiting for the lock, if any: later reads report busy rather than queue behind it. */
	private static volatile java.util.concurrent.Future<User> pending;

	private SessionProbe() {
	}

	private static final class State {
		boolean started;
		String status = "NOT_CONNECTED";
		boolean signedIn;
		String user;
		String apiHost;
		Integer apiPort;
		boolean busy;
	}

	private static State read() {
		State s = new State();
		VCellClient client = VCellClient.getInstance();
		ClientServerManager csm = client == null ? null : client.getClientServerManager();
		if (csm == null) {
			return s;
		}
		s.started = true;
		ConnectionStatus status = csm.getConnectionStatus();
		int code = status == null ? ConnectionStatus.NOT_CONNECTED : status.getStatus();
		switch (code) {
			case ConnectionStatus.CONNECTED: s.status = "CONNECTED"; break;
			case ConnectionStatus.DISCONNECTED: s.status = "DISCONNECTED"; break;
			case ConnectionStatus.INITIALIZING: s.status = "INITIALIZING"; break;
			default: s.status = "NOT_CONNECTED"; break;
		}
		if (status != null) {
			s.apiHost = status.getApihost();
			s.apiPort = status.getApiport();
		}
		if (code == ConnectionStatus.CONNECTED) {
			// getUser is synchronized on the manager, which connecting holds: don't let a probe hang on it
			try {
				java.util.concurrent.Future<User> probe = pending;
				if (probe == null || probe.isDone()) {
					probe = PROBE.submit(csm::getUser);
					pending = probe;
				}
				User user = probe.get(LOCK_WAIT_MS, TimeUnit.MILLISECONDS);
				s.signedIn = user != null;
				s.user = user == null ? null : user.getName();
			} catch (Exception e) {
				s.busy = true;
			}
		}
		return s;
	}

	/** JSON for {@code /session}. */
	static String json() {
		return json(read());
	}

	/** The state and whether it is {@code want}, from ONE read, so the two always agree. */
	static String[] jsonAndMatch(String want) {
		State s = read();
		return new String[] { json(s), String.valueOf(matches(s, want)) };
	}

	private static String json(State s) {
		StringBuilder sb = new StringBuilder(512);
		sb.append("{\"started\":").append(s.started);
		sb.append(",\"status\":\"").append(s.status).append('"');
		sb.append(",\"connected\":").append("CONNECTED".equals(s.status));
		sb.append(",\"signedIn\":").append(s.signedIn);
		sb.append(",\"user\":").append(str(s.user));
		if (s.busy) {
			sb.append(",\"busy\":true");
		}
		sb.append(",\"apiHost\":").append(str(s.apiHost));
		sb.append(",\"apiPort\":").append(s.apiPort == null ? "null" : s.apiPort.toString());
		String site = null;
		try {
			VCellSoftwareVersion v = VCellSoftwareVersion.fromSystemProperty();
			site = v.getSite() == null ? null : v.getSite().name().toLowerCase();
		} catch (RuntimeException e) {
			// a development run without a version: no site either
		}
		sb.append(",\"site\":").append(str(site));
		sb.append(",\"softwareVersion\":").append(str(ClientIdentification.clientVersion()));
		sb.append(",\"clientName\":").append(str(ClientIdentification.clientName()));
		sb.append(",\"switches\":{");
		boolean first = true;
		for (Map.Entry<String, String> e : switches().entrySet()) {
			sb.append(first ? "" : ",").append(str(e.getKey())).append(':').append(str(e.getValue()));
			first = false;
		}
		return sb.append("}}").toString();
	}

	/**
	 * Whether the session is in a state: {@code signedIn}, {@code signedOut} (connected, nobody signed in),
	 * {@code connected} or {@code offline} (not connected).
	 */
	static boolean matches(String want) {
		return matches(read(), want);
	}

	private static boolean matches(State s, String want) {
		boolean connected = "CONNECTED".equals(s.status);
		switch (want) {
			case "signedIn": return connected && s.signedIn;
			case "signedOut": return connected && !s.signedIn && !s.busy;
			case "connected": return connected;
			case "offline": return !connected;
			default: throw new IllegalArgumentException("session must be signedIn, signedOut, connected or offline");
		}
	}

	static boolean isState(String want) {
		return "signedIn".equals(want) || "signedOut".equals(want) || "connected".equals(want) || "offline".equals(want);
	}

	/** The desktop feature switches the installers set, and any other {@code vcell.desktop.*} property. */
	private static Map<String, String> switches() {
		Map<String, String> out = new TreeMap<>();
		for (String key : System.getProperties().stringPropertyNames()) {
			if (key.startsWith("vcell.desktop.") || key.equals("vcell.fieldViewer.enabled")
					|| key.equals("vcell.fenics.enabled")) {
				out.put(key, System.getProperty(key));
			}
		}
		return out;
	}

	private static String str(String s) {
		return s == null ? "null" : '"' + SwingInspector.escape(s) + '"';
	}
}
