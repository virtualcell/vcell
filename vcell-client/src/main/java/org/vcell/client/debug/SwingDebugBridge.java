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

import java.awt.Point;
import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.vcell.util.logging.ConsoleCapture;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

/**
 * Loopback-only HTTP control surface over {@link SwingInspector} that lets a
 * developer or an automated agent observe and drive the running Swing UI the
 * way a browser's DevTools / Playwright drive a web page.
 *
 * <p><b>Opt-in only.</b> Started only when {@code -Dvcell.debugBridge=true}
 * (or env {@code VCELL_DEBUG_BRIDGE=true}). In a normal production launch
 * {@link #startIfEnabled()} is a no-op, so this has zero runtime footprint.
 *
 * <p>Binds exclusively to the loopback interface (127.0.0.1) so it is never
 * reachable off the machine.
 *
 * <pre>
 *   GET /health                 -&gt; "ok"
 *   GET /windows[?compact=1]    -&gt; JSON, showing top-level windows (depth 0)
 *   GET /tree[?window=&amp;depth=N&amp;compact=1&amp;showing=]  -&gt; JSON (or one line per node), component tree
 *   GET /session                -&gt; JSON, the client's own sign-in state, server, version and switches
 *   GET /screenshot[?window=N&amp;scale=&amp;name=&amp;dir=]  -&gt; JSON {"path": "...png", "bytes": N}
 *   GET /click?path=0/3/2       -&gt; JSON {"clicked": true|false}
 *   GET /setText?path=..&amp;text=..[&amp;enter=true]  -&gt; JSON {"set": true|false}
 *   GET /setSlider?path=..&amp;value=..            -&gt; JSON {"set": true|false}
 *   GET /selectTab?path=..&amp;index=N            -&gt; JSON {"selected": true|false}
 *   GET /listeners?path=0/3/2   -&gt; JSON, registered listeners of the component
 *   GET /log[?lines=N]          -&gt; text/plain tail of the client's real log
 *   GET /find?type=&amp;name=&amp;text=&amp;textContains=&amp;textMatches=&amp;window=&amp;limit=&amp;compact=  -&gt; semantic search
 *   GET /waitFor?{find params}&amp;state=showing|enabled|gone&amp;newWindow=&amp;since=&amp;session=&amp;timeoutMs=  -&gt; JSON, poll until state holds
 *   GET /checkList?path=&amp;items=&amp;checked=true|false  -&gt; tick or untick items of a check-box list
 *   GET /idle                   -&gt; JSON, waits for the EDT to drain
 *   GET /menus                  -&gt; JSON, full menu-bar structure of every window (no popups needed)
 *   GET /menu?path=Account&gt;Login[&amp;window=N]  -&gt; activate a menu item by its visible text
 *   GET /props?path=            -&gt; JSON, extended properties of one component
 *   GET /highlight?path=[&amp;ms=]  -&gt; flash an overlay over the component on screen
 *   GET /glide?path=[&amp;ms=]      -&gt; move the real cursor to the component (watched replay)
 *   GET /robotClick?path=[&amp;glideMs=]  -&gt; native press/release; visible to the recorder
 *   GET /record?action=start|stop|status[&amp;file=]  -&gt; capture real input as a replayable script
 * </pre>
 *
 * Example: {@code curl -s localhost:9123/tree?maxDepth=6 | jq}
 *
 * <p>Every endpoint rejects a parameter it does not know with a 400 that names it, so a misspelt or unsupported
 * parameter is never silently ignored. Every ACTING endpoint (click, menu, setText, ...) also accepts
 * {@code settleMs} (default 250), {@code wait=newWindow|windowClosed} and {@code timeoutMs}, and its reply reports
 * {@code since}, {@code newWindows}, {@code closedWindows} and {@code exceptions}: see {@link BridgeEvents}.
 */
public final class SwingDebugBridge {

	private static final Logger LG = LogManager.getLogger(SwingDebugBridge.class);

	private static final String ENABLE_PROP = "vcell.debugBridge";
	private static final String ENABLE_ENV = "VCELL_DEBUG_BRIDGE";
	private static final String PORT_PROP = "vcell.debugBridge.port";
	private static final String DIR_PROP = "vcell.debugBridge.dir";
	private static final int DEFAULT_PORT = 9123;

	private static HttpServer server;

	private SwingDebugBridge() {
	}

	/** @return true if the bridge is switched on via system property or environment variable. */
	public static boolean isEnabled() {
		if (Boolean.parseBoolean(System.getProperty(ENABLE_PROP, "false"))) {
			return true;
		}
		return Boolean.parseBoolean(System.getenv(ENABLE_ENV));
	}

	/** Screenshot output directory ({@code -Dvcell.debugBridge.dir}, else {@code <tmp>/vcell-debug}). */
	public static File outputDir() {
		String configured = System.getProperty(DIR_PROP);
		if (configured != null && !configured.isEmpty()) {
			return new File(configured);
		}
		return new File(System.getProperty("java.io.tmpdir"), "vcell-debug");
	}

	/**
	 * With {@code -Dvcell.debugBridge.stubBrowser=true}, a browser sign-in opens no browser: the login page's address is
	 * only logged, as if the user had left the page open without signing in (a sign-in abandoned in the browser).
	 */
	private static void stubBrowserIfAsked() {
		if (!Boolean.getBoolean("vcell.debugBridge.stubBrowser")) {
			return;
		}
		org.vcell.restclient.auth.InteractiveLogin.setBrowserOpener(uri -> {
			LG.warn("debug bridge: not opening a browser for " + uri);
			return true;
		});
	}

	/**
	 * Start the bridge if enabled. Safe to call more than once (subsequent calls
	 * are no-ops). Never throws; failures are logged so a debug facility can
	 * never take down the client.
	 */
	public static synchronized void startIfEnabled() {
		if (!isEnabled()) {
			return;
		}
		if (server != null) {
			return;
		}
		stubBrowserIfAsked();
		int port = Integer.getInteger(PORT_PROP, DEFAULT_PORT);
		try {
			HttpServer s = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), port), 0);
			s.createContext("/health", ex -> respond(ex, 200, "text/plain", "ok".getBytes(StandardCharsets.UTF_8)))
					.getFilters().add(BROWSER_GUARD);
			route(s, "/windows", READ, SwingDebugBridge::handleWindows, "compact");
			route(s, "/tree", READ, SwingDebugBridge::handleTree,
					"maxDepth", "depth", "window", "within", "compact", "showing");
			route(s, "/screenshot", READ, SwingDebugBridge::handleScreenshot, "window", "within", "scale", "name", "dir");
			route(s, "/click", ACT, SwingDebugBridge::handleClick, "path");
			route(s, "/setText", ACT, SwingDebugBridge::handleSetText, "path", "text", "enter");
			route(s, "/selectTab", ACT, SwingDebugBridge::handleSelectTab, "path", "index", "title");
			route(s, "/selectTreeRow", ACT, SwingDebugBridge::handleSelectTreeRow, "path", "row");
			route(s, "/rightClickTreeRow", ACT, SwingDebugBridge::handleRightClickTreeRow, "path", "row");
			route(s, "/selectTableRow", ACT, SwingDebugBridge::handleSelectTableRow, "path", "row", "column");
			route(s, "/doubleClickTableRow", ACT, SwingDebugBridge::handleDoubleClickTableRow, "path", "row", "column");
			route(s, "/rightClickTableRow", ACT, SwingDebugBridge::handleRightClickTableRow, "path", "row", "column");
			route(s, "/expandTreeRow", ACT, SwingDebugBridge::handleExpandTreeRow, "path", "row", "expand");
			route(s, "/doubleClickTreeRow", ACT, SwingDebugBridge::handleDoubleClickTreeRow, "path", "row");
			route(s, "/rightClick", ACT, SwingDebugBridge::handleRightClick, "path", "x", "y");
			route(s, "/clickAt", ACT, SwingDebugBridge::handleClickAt, "path", "x", "y");
			route(s, "/moveTo", ACT, SwingDebugBridge::handleMoveTo, "path", "x", "y");
			route(s, "/listeners", READ, SwingDebugBridge::handleListeners, "path");
			route(s, "/find", READ, SwingDebugBridge::handleFind, FIND_PARAMS);
			route(s, "/waitFor", READ, SwingDebugBridge::handleWaitFor, WAIT_PARAMS);
			route(s, "/idle", READ, SwingDebugBridge::handleIdle);
			route(s, "/session", READ, ex -> SessionProbe.json());
			route(s, "/menus", READ, SwingDebugBridge::handleMenus, "window", "within");
			route(s, "/menu", ACT, SwingDebugBridge::handleMenu, "path", "window", "within");
			route(s, "/props", READ, SwingDebugBridge::handleProps, "path");
			route(s, "/highlight", READ, SwingDebugBridge::handleHighlight, "path", "ms");
			route(s, "/glide", READ, SwingDebugBridge::handleGlide, "path", "ms");
			route(s, "/robotClick", ACT, SwingDebugBridge::handleRobotClick, "path", "glideMs", "row");
			route(s, "/record", READ, SwingDebugBridge::handleRecord, "action", "file", "captureBridgeActions");
			route(s, "/findRow", READ, SwingDebugBridge::handleFindRow, "path", "text", "contains", "appType", "inColumn");
			route(s, "/findColumn", READ, SwingDebugBridge::handleFindColumn, "path", "header");
			route(s, "/readCell", READ, SwingDebugBridge::handleReadCell, "path", "row", "column", "columnName");
			route(s, "/setCell", ACT, SwingDebugBridge::handleSetCell, "path", "row", "column", "value");
			route(s, "/selectCombo", ACT, SwingDebugBridge::handleSelectCombo, "path", "item");
			route(s, "/setSlider", ACT, SwingDebugBridge::handleSetSlider, "path", "value");
			route(s, "/selectList", ACT, SwingDebugBridge::handleSelectList, "path", "items");
			route(s, "/checkList", ACT, SwingDebugBridge::handleCheckList, "path", "items", "checked");
			route(s, "/chooseFile", ACT, SwingDebugBridge::handleChooseFile, "path", "file");
			route(s, "/selectPixelRange", ACT, SwingDebugBridge::handleSelectPixelRange, "path", "low", "high");
			route(s, "/popupItem", ACT, SwingDebugBridge::handlePopupItem, "item");
			route(s, "/selectTableRange", ACT, SwingDebugBridge::handleSelectTableRange, "path", "range");
			route(s, "/iconify", ACT, SwingDebugBridge::handleIconify, "path", "iconified");
			route(s, "/windowBounds", ACT, SwingDebugBridge::handleWindowBounds, "path", "x", "y", "w", "h");
			route(s, "/focusOrder", READ, SwingDebugBridge::handleFocusOrder, "window");
			route(s, "/key", ACT, SwingDebugBridge::handleKey, "path", "key");
			route(s, "/log", READ, SwingDebugBridge::handleLog, "lines");
			route(s, "/dialogs", READ, SwingDebugBridge::handleDialogs, "compact");
			route(s, "/answer", ACT, SwingDebugBridge::handleAnswer, "dialog", "button");
			route(s, "/sysprop", READ, SwingDebugBridge::handleSysprop, "key", "value", "clear");
			route(s, "/errorReportDialog", ACT, SwingDebugBridge::handleErrorReportDialog, "message");
			// small pool: a request that blocks on a modal dialog must not wedge /health and /screenshot
			// (8, not 4: a waitFor or an action's wait=newWindow now holds a thread for as long as it waits)
			s.setExecutor(java.util.concurrent.Executors.newFixedThreadPool(8, r -> {
				Thread t = new Thread(r, "swing-debug-bridge");
				t.setDaemon(true);
				return t;
			}));
			s.start();
			server = s;
			BridgeEvents.install();
			LG.warn("Swing debug bridge listening on http://127.0.0.1:{} (screenshots -> {})", port, outputDir());
		} catch (Exception e) {
			LG.error("failed to start Swing debug bridge on port " + port, e);
		}
	}

	/** Stop the bridge if running. */
	public static synchronized void stop() {
		if (server != null) {
			server.stop(0);
			server = null;
		}
	}

	// ---------------------------------------------------------------------
	// Handlers
	// ---------------------------------------------------------------------

	interface ThrowingHandler {
		String handle(HttpExchange ex) throws Exception;
	}

	/** A request the bridge will not act on: a parameter it does not know, or a value it cannot use. HTTP 400. */
	static final class BadRequest extends RuntimeException {
		BadRequest(String message) {
			super(message);
		}
	}

	/** Reads the UI, or waits on it: changes nothing. */
	private static final boolean READ = false;
	/** Acts on the UI: the reply also reports the windows it opened or closed and the exceptions it caused. */
	static final boolean ACT = true;

	/** An acting endpoint's reply saying it did nothing: an error, or its result flag false. */
	private static final java.util.regex.Pattern DID_NOT_ACT = java.util.regex.Pattern.compile(
			"^\\{\"(error\"|(clicked|selected|set|doubleClicked|rightClicked|expanded|chosen|moved|ok|sent)\":false)");

	/** Parameters every acting endpoint takes, besides its own. */
	private static final String[] ACTION_PARAMS = { "settleMs", "wait", "timeoutMs" };
	private static final String[] FIND_PARAMS = { "type", "name", "text", "textContains", "textMatches", "window",
			"within", "limit", "compact", "showing" };
	private static final String[] WAIT_PARAMS = { "type", "name", "text", "textContains", "textMatches", "window",
			"within", "state", "timeoutMs", "intervalMs", "newWindow", "since", "session" };

	static void route(HttpServer s, String context, boolean acts, ThrowingHandler h, String... params) {
		java.util.Set<String> allowed = new java.util.LinkedHashSet<>(java.util.Arrays.asList(params));
		if (acts) {
			allowed.addAll(java.util.Arrays.asList(ACTION_PARAMS));
		}
		s.createContext(context, wrap(context, allowed, acts, h)).getFilters().add(BROWSER_GUARD);
	}

	/**
	 * Refuses (403) a request a web browser made, so a page open on this machine can't drive the client while the
	 * bridge is on. Loopback binding keeps other machines out, but not a local browser: every endpoint is a GET, which
	 * a page can send to 127.0.0.1 without asking. A current browser marks its requests: an {@code Origin} header, or a
	 * {@code Sec-Fetch-Site} of ANY value - even {@code none}, which is not only the address bar but also a link opened
	 * from another app (chat, mail, a terminal) or a bookmark, so one click on a crafted link would otherwise act. And
	 * {@code Host} must be this bridge's own loopback name and port, which a DNS-rebound name is not. curl, Python and
	 * Java clients send no {@code Origin} or {@code Sec-Fetch-*} and name the host they dialled, so they pass.
	 *
	 * <p>Not covered: a requester that sends neither header (a browser older than Fetch Metadata - Chrome 76, Firefox
	 * 90, Safari 16.4 - or an HTML renderer embedded in another app) and the right Host, e.g. via an image tag.
	 */
	static final com.sun.net.httpserver.Filter BROWSER_GUARD = new com.sun.net.httpserver.Filter() {
		@Override
		public void doFilter(HttpExchange ex, Chain chain) throws java.io.IOException {
			String refused = refusal(ex.getRequestHeaders(), ex.getLocalAddress().getPort());
			if (refused != null) {
				long now = System.currentTimeMillis();
				if (now - lastRefusalLogged >= 10_000) { // a page looping requests must not flood the client log
					lastRefusalLogged = now;
					LG.warn("debug bridge refused {} {}: {} (further refusals within 10 s are not logged)",
							ex.getRequestMethod(), ex.getRequestURI().getPath(), refused);
				}
				respond(ex, 403, "application/json", ("{\"error\":\"" + jsonEscape(refused) + "\"}")
						.getBytes(StandardCharsets.UTF_8));
				return;
			}
			chain.doFilter(ex);
		}

		@Override
		public String description() {
			return "refuses browser-originated requests";
		}
	};

	private static volatile long lastRefusalLogged;

	/** Why the guard refuses a request with these headers to a bridge on {@code port}, or null if it doesn't. */
	static String refusal(com.sun.net.httpserver.Headers headers, int port) {
		if (headers.containsKey("Origin")) {
			return "refused: the request carries an Origin header (made by a web page)";
		}
		String site = headers.getFirst("Sec-Fetch-Site");
		if (site != null) {
			return "refused: Sec-Fetch-Site is '" + site + "' (made by a web browser)";
		}
		java.util.List<String> hosts = headers.get("Host");
		String host = hosts == null || hosts.size() != 1 ? null : hosts.get(0).trim();
		if (host == null || !(host.equalsIgnoreCase("127.0.0.1:" + port) || host.equalsIgnoreCase("localhost:" + port))) {
			return "refused: Host must be 127.0.0.1:" + port + " or localhost:" + port + ", not '"
					+ (hosts == null ? "" : String.join(",", hosts)) + "'";
		}
		return null;
	}

	private static com.sun.net.httpserver.HttpHandler wrap(String context, java.util.Set<String> allowed, boolean acts,
			ThrowingHandler h) {
		return ex -> {
			try {
				// HttpServer matches contexts by prefix: /menusX would otherwise reach /menus
				if (!ex.getRequestURI().getPath().equals(context)) {
					respond(ex, 404, "application/json", ("{\"error\":\"no endpoint " + jsonEscape(ex.getRequestURI().getPath())
							+ "\"}").getBytes(StandardCharsets.UTF_8));
					return;
				}
				Map<String, String> q = query(ex);
				checkParams(context, q, allowed);
				// an acting endpoint's own options are checked BEFORE it acts: a 400 must mean nothing happened
				String wait = acts ? emptyToNull(q.get("wait")) : null;
				long settleMs = acts ? longArg(q, "settleMs", 250) : 0;
				long timeoutMs = acts ? longArg(q, "timeoutMs", 30_000) : 0;
				if (wait != null && !wait.equals("newWindow") && !wait.equals("windowClosed")) {
					throw new BadRequest("'wait' must be newWindow or windowClosed");
				}
				BridgeEvents.Snapshot before = acts ? BridgeEvents.snapshot() : null;
				String body;
				try {
					body = h.handle(ex);
				} catch (Exception e) {
					SwingInspector.BlockedByModal blocked = causeOf(e, SwingInspector.BlockedByModal.class);
					if (blocked == null || !acts) {
						throw e;
					}
					// the action is running, inside a modal dialog it opened: say so, with the dialog, and return
					body = pendingJson(blocked.dialog);
				}
				if (acts) {
					// an action that did not happen opens nothing: don't hold the caller for the whole timeout
					if (wait != null && DID_NOT_ACT.matcher(body).find()) {
						wait = null;
					}
					body = BridgeEvents.splice(body, BridgeEvents.effects(before, settleMs, wait, timeoutMs));
				}
				boolean text = "/log".equals(context) || isTrue(q.get("compact"));
				respond(ex, 200, text ? "text/plain; charset=utf-8" : "application/json",
						body.getBytes(StandardCharsets.UTF_8));
			} catch (BadRequest e) {
				respond(ex, 400, "application/json", ("{\"error\":\"" + jsonEscape(e.getMessage()) + "\"}")
						.getBytes(StandardCharsets.UTF_8));
			} catch (Exception e) {
				SwingInspector.EdtBusy busy = causeOf(e, SwingInspector.EdtBusy.class);
				if (busy != null) {
					respond(ex, 503, "application/json", ("{\"error\":\"" + jsonEscape(busy.getMessage()) + "\"}")
							.getBytes(StandardCharsets.UTF_8));
					return;
				}
				SwingInspector.BlockedByModal blocked = causeOf(e, SwingInspector.BlockedByModal.class);
				if (blocked != null) { // a read that ran into app code which opened a modal dialog
					respond(ex, 409, "application/json", ("{\"error\":\"this read is waiting inside a modal dialog it"
							+ " reached; answer it (/dialogs, /answer)\",\"blockedBy\":\""
							+ jsonEscape(BridgeScope.titleOf(blocked.dialog)) + "\"}").getBytes(StandardCharsets.UTF_8));
					return;
				}
				BadRequest bad = badRequestCause(e);
				if (bad != null) {
					respond(ex, 400, "application/json", ("{\"error\":\"" + jsonEscape(bad.getMessage()) + "\"}")
							.getBytes(StandardCharsets.UTF_8));
					return;
				}
				LG.error("debug bridge handler error for " + ex.getRequestURI(), e);
				String msg = e.getClass().getSimpleName() + ": " + String.valueOf(e.getMessage());
				respond(ex, 500, "application/json", ("{\"error\":\"" + jsonEscape(msg) + "\"}").getBytes(StandardCharsets.UTF_8));
			}
		};
	}

	private static <T extends Throwable> T causeOf(Throwable t, Class<T> type) {
		for (Throwable c = t; c != null; c = c.getCause()) {
			if (type.isInstance(c)) {
				return type.cast(c);
			}
		}
		return null;
	}

	/**
	 * The reply for an action still running inside a modal dialog it opened (a vetoed edit's error, a confirmation):
	 * the dialog, read as /dialogs reads it, so the caller can answer it. The action finishes once it is answered.
	 */
	private static String pendingJson(java.awt.Window dialog) {
		String d;
		try {
			d = dialog instanceof java.awt.Dialog ? SwingInspector.onEdt(() -> BridgeDialogs.json((java.awt.Dialog) dialog))
					: "{\"title\":\"" + jsonEscape(BridgeScope.titleOf(dialog)) + "\"}";
		} catch (RuntimeException e) {
			d = "{\"title\":\"" + jsonEscape(BridgeScope.titleOf(dialog)) + "\"}";
		}
		return "{\"pending\":true,\"blockedBy\":" + d + ",\"note\":\"the action opened this modal dialog and waits"
				+ " in it; it finishes when the dialog is answered (/dialogs, /answer)\"}";
	}

	// onEdt wraps whatever the event thread threw
	private static BadRequest badRequestCause(Throwable t) {
		for (Throwable c = t; c != null; c = c.getCause()) {
			if (c instanceof BadRequest) {
				return (BadRequest) c;
			}
		}
		return null;
	}

	/** Reject any parameter the endpoint does not take, naming it and the nearest one it does. */
	static void checkParams(String context, Map<String, String> q, java.util.Set<String> allowed) {
		for (String key : q.keySet()) {
			if (allowed.contains(key)) {
				continue;
			}
			String nearest = null;
			int best = Integer.MAX_VALUE;
			for (String a : allowed) {
				int d = editDistance(key.toLowerCase(), a.toLowerCase());
				if (d < best) {
					best = d;
					nearest = a;
				}
			}
			StringBuilder msg = new StringBuilder("unknown parameter '").append(key).append("' for ").append(context);
			if (nearest != null && best <= Math.max(2, key.length() / 3)) {
				msg.append("; did you mean '").append(nearest).append("'?");
			}
			msg.append(allowed.isEmpty() ? " (it takes no parameters)" : " (takes: " + String.join(", ", allowed) + ")");
			throw new BadRequest(msg.toString());
		}
	}

	static int editDistance(String a, String b) {
		int[] prev = new int[b.length() + 1];
		int[] cur = new int[b.length() + 1];
		for (int j = 0; j <= b.length(); j++) {
			prev[j] = j;
		}
		for (int i = 1; i <= a.length(); i++) {
			cur[0] = i;
			for (int j = 1; j <= b.length(); j++) {
				int cost = a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1;
				cur[j] = Math.min(Math.min(cur[j - 1] + 1, prev[j] + 1), prev[j - 1] + cost);
			}
			int[] t = prev;
			prev = cur;
			cur = t;
		}
		return prev[b.length()];
	}

	static int intArg(Map<String, String> q, String key, int dflt) {
		String v = q.get(key);
		if (v == null || v.isEmpty()) {
			return dflt;
		}
		try {
			return Integer.parseInt(v.trim());
		} catch (NumberFormatException e) {
			throw new BadRequest("'" + key + "' must be an integer, not '" + v + "'");
		}
	}

	static long longArg(Map<String, String> q, String key, long dflt) {
		String v = q.get(key);
		if (v == null || v.isEmpty()) {
			return dflt;
		}
		try {
			return Long.parseLong(v.trim());
		} catch (NumberFormatException e) {
			throw new BadRequest("'" + key + "' must be an integer, not '" + v + "'");
		}
	}

	/** An integer parameter the endpoint cannot do without. */
	static int requiredInt(Map<String, String> q, String key) {
		if (!q.containsKey(key) || q.get(key).isEmpty()) {
			throw new BadRequest("missing '" + key + "' query parameter");
		}
		return intArg(q, key, 0);
	}

	/** {@code 1}, {@code true} or {@code yes}; a bare {@code ?compact} counts as true. */
	static boolean isTrue(String v) {
		return v != null && (v.isEmpty() || v.equals("1") || v.equalsIgnoreCase("true") || v.equalsIgnoreCase("yes"));
	}

	static boolean boolArg(Map<String, String> q, String key, boolean dflt) {
		String v = q.get(key);
		if (v == null) {
			return dflt;
		}
		if (isTrue(v)) {
			return true;
		}
		if (v.equals("0") || v.equalsIgnoreCase("false") || v.equalsIgnoreCase("no")) {
			return false;
		}
		throw new BadRequest("'" + key + "' must be true or false (1 or 0), not '" + v + "'");
	}

	/** The scope parameter: {@code window} or its synonym {@code within}, not both. */
	static String scopeArg(Map<String, String> q) {
		String window = emptyToNull(q.get("window"));
		String within = emptyToNull(q.get("within"));
		if (window != null && within != null) {
			throw new BadRequest("give 'window' or 'within', not both");
		}
		return window != null ? window : within;
	}

	/** The roots a scope names, or a 400 naming the windows there are. */
	private static List<java.awt.Component> scopeRoots(String scope) {
		return SwingInspector.onEdt(() -> {
			if (scope == null) {
				return new java.util.ArrayList<java.awt.Component>(BridgeScope.showingWindows());
			}
			List<java.awt.Component> roots = BridgeScope.resolve(scope);
			if (roots.isEmpty()) {
				StringBuilder open = new StringBuilder();
				for (java.awt.Window w : BridgeScope.showingWindows()) {
					open.append(open.length() == 0 ? "" : ", ").append(SwingInspector.idFor(w)).append(" \"")
							.append(BridgeScope.titleOf(w)).append('"');
				}
				throw new BadRequest("no showing window or component matches '" + scope + "'; showing: " + open);
			}
			return roots;
		});
	}

	static BridgeScope.Criteria criteriaArg(Map<String, String> q) {
		java.util.regex.Pattern regex = null;
		String re = emptyToNull(q.get("textMatches"));
		if (re != null) {
			try {
				regex = java.util.regex.Pattern.compile(re);
			} catch (java.util.regex.PatternSyntaxException e) {
				throw new BadRequest("'textMatches' is not a regular expression: " + e.getDescription());
			}
		}
		return new BridgeScope.Criteria(emptyToNull(q.get("type")), emptyToNull(q.get("name")),
				emptyToNull(q.get("text")), emptyToNull(q.get("textContains")), regex);
	}

	/** A window's tab order, audited: see {@link FocusInspector#focusOrderJson(String)}. */
	private static String handleFocusOrder(HttpExchange ex) {
		return FocusInspector.focusOrderJson(emptyToNull(query(ex).get("window")));
	}

	/** A key sent to a component (or the focus owner) inside the client: see {@link FocusInspector#sendKeyJson}. */
	private static String handleKey(HttpExchange ex) {
		Map<String, String> q = query(ex);
		if (!q.containsKey("key")) {
			return "{\"error\":\"missing 'key' query parameter, e.g. ENTER, shift TAB, ctrl F\"}";
		}
		return FocusInspector.sendKeyJson(emptyToNull(q.get("path")), q.get("key"));
	}

	private static String handleWindows(HttpExchange ex) {
		if (boolArg(query(ex), "compact", false)) {
			return SwingInspector.onEdt(() -> BridgeScope.compactTree(BridgeScope.showingWindows(), 0, true));
		}
		return SwingInspector.dumpWindowsJson(0);
	}

	/**
	 * The component tree: of every showing window, or of what {@code window} names. {@code depth} (or
	 * {@code maxDepth}) counts from there. {@code compact=1} gives one line per node instead of JSON, and then leaves out
	 * what is not showing unless {@code showing=0}; JSON keeps it unless {@code showing=1}.
	 */
	private static String handleTree(HttpExchange ex) {
		Map<String, String> q = query(ex);
		if (q.containsKey("depth") && q.containsKey("maxDepth")) {
			throw new BadRequest("give 'depth' or 'maxDepth' (the same thing), not both");
		}
		int maxDepth = intArg(q, q.containsKey("depth") ? "depth" : "maxDepth", Integer.MAX_VALUE);
		boolean compact = boolArg(q, "compact", false);
		boolean showingOnly = boolArg(q, "showing", compact);
		String scope = scopeArg(q);
		if (scope == null && !compact && !showingOnly) {
			return SwingInspector.dumpWindowsJson(maxDepth);
		}
		List<java.awt.Component> roots = scopeRoots(scope);
		return SwingInspector.onEdt(() -> compact ? BridgeScope.compactTree(roots, maxDepth, showingOnly)
				: SwingInspector.treeJson(roots, maxDepth, showingOnly));
	}

	private static String handleScreenshot(HttpExchange ex) throws Exception {
		Map<String, String> q = query(ex);
		String scope = scopeArg(q);
		double scale;
		try {
			scale = Double.parseDouble(q.getOrDefault("scale", "1.0"));
		} catch (NumberFormatException e) {
			throw new BadRequest("'scale' must be a number, not '" + q.get("scale") + "'");
		}
		String name = emptyToNull(q.get("name"));
		String dir = emptyToNull(q.get("dir"));
		java.awt.Window only = null;
		int windowIndex = -1;
		if (scope != null && scope.matches("\\d+")) {
			windowIndex = Integer.parseInt(scope);
		} else if (scope != null) {
			scopeRoots(scope); // a 400 naming the open windows if it matches none
			only = SwingInspector.onEdt(() -> BridgeScope.resolveWindow(scope));
			if (only == null) {
				throw new BadRequest("'" + scope + "' is not inside a showing window");
			}
			if (name == null) {
				name = "vcell-window-" + SwingInspector.idFor(only);
			}
		}
		File png = SwingInspector.screenshot(windowIndex, only, dir == null ? outputDir() : new File(dir), scale, name);
		return "{\"path\":\"" + jsonEscape(png.getAbsolutePath()) + "\",\"bytes\":" + png.length() + '}';
	}

	private static String handleClick(HttpExchange ex) {
		Map<String, String> q = query(ex);
		String path = q.get("path");
		if (path == null || path.isEmpty()) {
			return "{\"error\":\"missing 'path' query parameter\"}";
		}
		boolean clicked = SwingInspector.click(path);
		return "{\"clicked\":" + clicked + ",\"path\":\"" + jsonEscape(path) + "\"}";
	}

	private static String handleIconify(HttpExchange ex) {
		Map<String, String> q = query(ex);
		String path = q.get("path");
		if (path == null || path.isEmpty()) {
			return "{\"error\":\"missing 'path' query parameter\"}";
		}
		boolean want = boolArg(q, "iconified", true);
		Boolean actual = SwingInspector.iconify(path, want);
		if (actual == null) {
			return "{\"error\":\"no window at path\",\"path\":\"" + jsonEscape(path) + "\"}";
		}
		return "{\"requested\":" + want + ",\"iconified\":" + actual
				+ ",\"path\":\"" + jsonEscape(path) + "\"}";
	}

	private static String handleWindowBounds(HttpExchange ex) {
		Map<String, String> q = query(ex);
		String path = q.get("path");
		if (path == null || path.isEmpty()) {
			return "{\"error\":\"missing 'path' query parameter\"}";
		}
		java.awt.Rectangle r = new java.awt.Rectangle(requiredInt(q, "x"), requiredInt(q, "y"),
				requiredInt(q, "w"), requiredInt(q, "h"));
		java.awt.Rectangle after = SwingInspector.setWindowBounds(path, r);
		if (after == null) {
			return "{\"error\":\"no window at path\",\"path\":\"" + jsonEscape(path) + "\"}";
		}
		return "{\"bounds\":{\"x\":" + after.x + ",\"y\":" + after.y
				+ ",\"w\":" + after.width + ",\"h\":" + after.height + "}}";
	}

	private static String handleSetText(HttpExchange ex) {
		Map<String, String> q = query(ex);
		String path = q.get("path");
		if (path == null || path.isEmpty()) {
			return "{\"error\":\"missing 'path' query parameter\"}";
		}
		String text = q.getOrDefault("text", "");
		boolean commit = boolArg(q, "enter", false);
		boolean ok = SwingInspector.setText(path, text, commit);
		return "{\"set\":" + ok + ",\"path\":\"" + jsonEscape(path) + "\"}";
	}

	/**
	 * Tail of the client's real log. VCellClientMain redirects System.out/err
	 * to {@code <vcellHome>/logs/vcellrun_<site>.log} via {@link ConsoleCapture},
	 * so a launcher that captures the process's stdout only sees pre-redirect
	 * lines — exceptions, login-flow progress, and UNCAUGHT EXCEPTION dumps all
	 * land in the redirected file this endpoint serves.
	 */
	private static String handleDialogs(HttpExchange ex) {
		boolean compact = boolArg(query(ex), "compact", false);
		return SwingInspector.onEdt(() -> compact ? BridgeDialogs.listCompact() : BridgeDialogs.listJson());
	}

	private static String handleAnswer(HttpExchange ex) {
		Map<String, String> q = query(ex);
		String dialog = emptyToNull(q.get("dialog"));
		String button = q.get("button");
		if (dialog == null || button == null || button.trim().isEmpty()) {
			throw new BadRequest("/answer needs dialog=<id or title> and button=<label>");
		}
		String[] target = SwingInspector.onEdt(() -> {
			javax.swing.AbstractButton b = BridgeDialogs.target(dialog, button);
			java.awt.Window w = javax.swing.SwingUtilities.getWindowAncestor(b);
			return new String[] { SwingInspector.idFor(b), SwingInspector.idFor(w), BridgeScope.titleOf(w),
					BridgeDialogs.label(b) };
		});
		boolean ok = SwingInspector.click(target[0]); // fire-and-forget, as /click: the answer may open the next dialog
		return "{\"answered\":" + ok + ",\"dialog\":\"" + target[1] + "\",\"title\":\"" + jsonEscape(target[2])
				+ "\",\"button\":\"" + jsonEscape(target[3]) + "\",\"path\":\"" + target[0] + "\"}";
	}

	/**
	 * The JVM system properties a caller may read and set: the client's feature switches, so a negative control can
	 * flip one in the running client (a relaunch would lose its sign-in). {@code vcell.desktop.} covers the desktop's
	 * tuning properties (the v2 data timing lines, the export poll interval); the other two are the remaining installer feature gates. Nothing else - not
	 * the API host, not paths, not the bridge's own settings.
	 */
	static final String[] SYSPROP_PREFIXES = { "vcell.desktop." };
	static final String[] SYSPROP_KEYS = { "vcell.fieldViewer.enabled", "vcell.fenics.enabled" };

	static boolean syspropAllowed(String key) {
		for (String p : SYSPROP_PREFIXES) {
			if (key.startsWith(p) && key.length() > p.length()) {
				return true;
			}
		}
		return java.util.Arrays.asList(SYSPROP_KEYS).contains(key);
	}

	static String handleSysprop(HttpExchange ex) {
		return sysprop(query(ex));
	}

	static String sysprop(Map<String, String> q) {
		String key = emptyToNull(q.get("key"));
		String allow = "{\"prefixes\":" + SwingInspector.jsonStrings(java.util.Arrays.asList(SYSPROP_PREFIXES))
				+ ",\"keys\":" + SwingInspector.jsonStrings(java.util.Arrays.asList(SYSPROP_KEYS)) + "}";
		if (key == null) {
			if (q.containsKey("value") || q.containsKey("clear")) {
				throw new BadRequest("'value' and 'clear' need a 'key'");
			}
			StringBuilder sb = new StringBuilder("{\"properties\":{");
			boolean first = true;
			for (String k : new java.util.TreeSet<>(System.getProperties().stringPropertyNames())) {
				if (syspropAllowed(k)) {
					sb.append(first ? "" : ",").append('"').append(jsonEscape(k)).append("\":\"")
							.append(jsonEscape(System.getProperty(k))).append('"');
					first = false;
				}
			}
			return sb.append("},\"allowed\":").append(allow).append('}').toString();
		}
		if (!syspropAllowed(key)) {
			throw new BadRequest("'" + key + "' is not a property the bridge reads or sets; allowed: prefixes "
					+ java.util.Arrays.toString(SYSPROP_PREFIXES) + ", keys " + java.util.Arrays.toString(SYSPROP_KEYS));
		}
		boolean clear = boolArg(q, "clear", false);
		String value = q.get("value");
		if (clear && value != null) {
			throw new BadRequest("give 'value' or 'clear', not both");
		}
		String old;
		if (clear) {
			old = System.clearProperty(key);
		} else if (value != null) {
			old = System.setProperty(key, value);
			LG.warn("debug bridge set system property {}={} (was {})", key, value, old);
		} else {
			return "{\"key\":\"" + jsonEscape(key) + "\",\"value\":" + jstr(System.getProperty(key)) + "}";
		}
		if (clear) {
			LG.warn("debug bridge cleared system property {} (was {})", key, old);
		}
		String now = System.getProperty(key);
		return "{\"key\":\"" + jsonEscape(key) + "\",\"old\":" + jstr(old) + ",\"value\":" + jstr(now)
				+ ",\"changed\":" + !java.util.Objects.equals(old, now)
				+ ",\"note\":\"takes effect where the client reads it per use; a switch read once (at connect) needs a"
				+ " reconnect\"}";
	}

	/**
	 * Opens VCell's own error dialog that offers to send an error report ({@code DialogUtils.showErrorReportDialog}),
	 * owned by the newest showing window, with a test exception. Nothing is sent unless its "Yes" is pressed, which a
	 * caller does with {@code /answer}. It exists so a scripted soak can exercise the error-report path, which the
	 * desktop otherwise reaches only through a failure that cannot be caused on purpose
	 * (tools/desktop-soak, scenario error-report). Opened later on the event thread, so the reply comes back at once
	 * and reports the dialog in {@code newWindows}.
	 */
	private static String handleErrorReportDialog(HttpExchange ex) {
		Map<String, String> q = query(ex);
		String message = emptyToNull(q.get("message"));
		String text = message != null ? message : "A test of the error report, raised through the debug bridge.";
		java.awt.Window owner = null;
		for (java.awt.Window w : java.awt.Window.getWindows()) {
			if (w.isShowing() && !(w instanceof java.awt.Dialog && ((java.awt.Dialog) w).isModal())) {
				owner = w;
			}
		}
		if (owner == null) {
			return "{\"error\":\"no showing window to own the dialog\"}";
		}
		final java.awt.Window dialogOwner = owner;
		LG.warn("debug bridge: opening a reportable error dialog ({})", text);
		javax.swing.SwingUtilities.invokeLater(() -> org.vcell.util.gui.DialogUtils.showErrorReportDialog(dialogOwner,
				text, new Exception("debug bridge test error report: " + text), null));
		return "{\"ok\":true,\"message\":\"" + jsonEscape(text) + "\"}";
	}

	private static String jstr(String s) {
		return s == null ? "null" : "\"" + jsonEscape(s) + "\"";
	}

	private static String handleLog(HttpExchange ex) {
		Map<String, String> q = query(ex);
		int lines = intArg(q, "lines", 200);
		ConsoleCapture cc = ConsoleCapture.getInstance();
		if (!cc.isRedirectedStandardOutErr()) {
			return "(stdout/stderr not redirected; nothing captured)";
		}
		ConsoleCapture.CurrentContent content = cc.getLastLines(lines);
		return content.isAvailable ? content.content : "(log content unavailable)";
	}

	/**
	 * Shared selector parameters for /find and /waitFor: {@code type} (simple class name, superclasses included),
	 * {@code name}, {@code text} (exact), {@code textContains} (case-insensitive substring), {@code textMatches} (a
	 * regular expression, found anywhere in the text: anchor it with ^ and $). A window's text is its title.
	 * {@code window} (or {@code within}) limits the search to what it names: see {@link BridgeScope}.
	 */
	private static String handleFind(HttpExchange ex) {
		Map<String, String> q = query(ex);
		BridgeScope.Criteria criteria = criteriaArg(q);
		if (criteria.isEmpty()) {
			throw new BadRequest("require at least one of 'type', 'name', 'text', 'textContains', 'textMatches'");
		}
		int limit = intArg(q, "limit", 25);
		boolean compact = boolArg(q, "compact", false);
		boolean showingOnly = boolArg(q, "showing", false);
		String scope = scopeArg(q);
		if (scope == null && !compact && !showingOnly && criteria.textMatches == null) {
			return SwingInspector.findMatchesJson(criteria.type, criteria.name, criteria.text, criteria.textContains, limit);
		}
		List<java.awt.Component> roots = scopeRoots(scope);
		int max = limit <= 0 ? Integer.MAX_VALUE : limit;
		return SwingInspector.onEdt(() -> {
			List<BridgeScope.Hit> hits = BridgeScope.collect(roots, criteria, showingOnly);
			if (!compact) {
				return SwingInspector.hitsJson(hits, max);
			}
			StringBuilder sb = new StringBuilder();
			for (int i = 0; i < Math.min(hits.size(), max); i++) {
				sb.append(BridgeScope.compactLine(hits.get(i).component)).append('\n');
			}
			return sb.toString();
		});
	}

	/**
	 * Poll until something holds: a component (the /find parameters, optionally within {@code window}), a window
	 * (just {@code window=}), a window shown since {@code since} ({@code newWindow=1}), or the session
	 * ({@code session=signedIn|signedOut|connected|offline}).
	 */
	private static String handleWaitFor(HttpExchange ex) {
		Map<String, String> q = query(ex);
		BridgeScope.Criteria criteria = criteriaArg(q);
		String scope = scopeArg(q);
		boolean newWindow = boolArg(q, "newWindow", false);
		String session = emptyToNull(q.get("session"));
		if (session != null && !SessionProbe.isState(session)) {
			throw new BadRequest("'session' must be one of signedIn, signedOut, connected, offline");
		}
		if (session != null && (!criteria.isEmpty() || scope != null || newWindow)) {
			throw new BadRequest("'session' waits on the session alone; drop the component parameters");
		}
		if (criteria.isEmpty() && scope == null && !newWindow && session == null) {
			throw new BadRequest("require at least one of 'type', 'name', 'text', 'textContains', 'textMatches', "
					+ "'window', 'newWindow', 'session'");
		}
		if (q.containsKey("since") && !newWindow) {
			throw new BadRequest("'since' goes with newWindow=1");
		}
		String state = q.getOrDefault("state", "showing");
		if (!state.equals("showing") && !state.equals("enabled") && !state.equals("gone")) {
			throw new BadRequest("'state' must be one of showing, enabled, gone");
		}
		// capped so a stuck poller can't pin one of the bridge's few worker threads forever; long enough for a person
		// to sign in
		long timeoutMs = Math.min(longArg(q, "timeoutMs", 10000), BridgeEvents.MAX_WAIT_MS);
		long intervalMs = Math.max(longArg(q, "intervalMs", 250), 50L);
		if (scope == null && !newWindow && session == null && criteria.textMatches == null) {
			return SwingInspector.waitFor(criteria.type, criteria.name, criteria.text, criteria.textContains, state,
					timeoutMs, intervalMs);
		}
		long since = longArg(q, "since", BridgeEvents.windowSeq());
		return SwingInspector.waitForScoped(scope, criteria, state, newWindow, since, session, timeoutMs, intervalMs);
	}

	private static String handleIdle(HttpExchange ex) {
		long waitedMs = SwingInspector.waitForIdle();
		return "{\"idle\":true,\"waitedMs\":" + waitedMs + '}';
	}

	private static String emptyToNull(String s) {
		return (s == null || s.isEmpty()) ? null : s;
	}

	private static String handleProps(HttpExchange ex) {
		Map<String, String> q = query(ex);
		String path = q.get("path");
		if (path == null || path.isEmpty()) {
			return "{\"error\":\"missing 'path' query parameter\"}";
		}
		return SwingInspector.propsJson(path);
	}

	private static String handleHighlight(HttpExchange ex) {
		Map<String, String> q = query(ex);
		String path = q.get("path");
		if (path == null || path.isEmpty()) {
			return "{\"error\":\"missing 'path' query parameter\"}";
		}
		int ms = intArg(q, "ms", 2000);
		boolean ok = SwingInspector.highlight(path, ms);
		return "{\"highlighted\":" + ok + ",\"ms\":" + ms + '}';
	}

	private static String handleFindRow(HttpExchange ex) {
		Map<String, String> q = query(ex);
		String path = q.get("path");
		String text = emptyToNull(q.get("text"));
		String contains = emptyToNull(q.get("contains"));
		String appType = emptyToNull(q.get("appType"));
		if (path == null || path.isEmpty() || (text == null && contains == null && appType == null)) {
			return "{\"error\":\"require 'path' and one of 'text', 'contains' or 'appType'\",\"row\":-1}";
		}
		// Optional: which column carries the identity being matched. Named, not indexed,
		// for the usual reason - and resolved here so the caller says "Parameter", not 1.
		String inColumn = emptyToNull(q.get("inColumn"));
		int searchColumn = 0;
		if (inColumn != null) {
			String resolved = SwingInspector.findColumnJson(path, inColumn);
			java.util.regex.Matcher m =
					java.util.regex.Pattern.compile("\"column\":(-?\\d+)").matcher(resolved);
			if (m.find()) {
				searchColumn = Math.max(0, Integer.parseInt(m.group(1)));
			}
		}
		return SwingInspector.findRowJson(path, text != null ? text : contains, text != null,
				appType, searchColumn);
	}

	private static String handleSelectList(HttpExchange ex) {
		Map<String, String> q = query(ex);
		String path = q.get("path");
		String items = emptyToNull(q.get("items"));
		if (path == null || path.isEmpty() || items == null) {
			return "{\"error\":\"require 'path' and 'items'\"}";
		}
		boolean ok = SwingInspector.selectList(path, items);
		return "{\"selected\":" + ok + ",\"path\":\"" + jsonEscape(path) + "\"}";
	}

	/** Tick ({@code checked=true}, the default) or untick items of a list drawn as check boxes. */
	private static String handleCheckList(HttpExchange ex) {
		Map<String, String> q = query(ex);
		String path = q.get("path");
		String items = emptyToNull(q.get("items"));
		if (path == null || path.isEmpty() || items == null) {
			return "{\"error\":\"require 'path' and 'items'\"}";
		}
		return SwingInspector.checkListJson(path, items, boolArg(q, "checked", true));
	}

	private static String handleSelectCombo(HttpExchange ex) {
		Map<String, String> q = query(ex);
		String path = q.get("path");
		String item = emptyToNull(q.get("item"));
		if (path == null || path.isEmpty() || item == null) {
			return "{\"error\":\"require 'path' and 'item'\"}";
		}
		boolean ok = SwingInspector.selectCombo(path, item);
		return "{\"selected\":" + ok + ",\"path\":\"" + jsonEscape(path) + "\"}";
	}

	private static String handleSetSlider(HttpExchange ex) {
		Map<String, String> q = query(ex);
		String path = q.get("path");
		String value = emptyToNull(q.get("value"));
		if (path == null || path.isEmpty() || value == null) {
			return "{\"error\":\"require 'path' and 'value' (an integer, or min/max, or -1 for the end)\"}";
		}
		boolean ok = SwingInspector.setSlider(path, value);
		return "{\"set\":" + ok + ",\"path\":\"" + jsonEscape(path) + "\"}";
	}

	private static String handleSelectTableRange(HttpExchange ex) {
		Map<String, String> q = query(ex);
		String path = q.get("path");
		String range = emptyToNull(q.get("range"));
		if (path == null || path.isEmpty() || range == null) {
			return "{\"error\":\"require 'path' and 'range', e.g. 0-32 or 0-\"}";
		}
		boolean ok = SwingInspector.selectTableRange(path, range);
		return "{\"selected\":" + ok + ",\"path\":\"" + jsonEscape(path) + "\"}";
	}

	private static String handlePopupItem(HttpExchange ex) {
		Map<String, String> q = query(ex);
		String item = emptyToNull(q.get("item"));
		if (item == null) {
			return "{\"error\":\"require 'item', e.g. Copy As>Spatial>Stochastic\"}";
		}
		return SwingInspector.clickPopupItem(item);
	}

	private static String handleSelectPixelRange(HttpExchange ex) {
		Map<String, String> q = query(ex);
		String path = q.get("path");
		if (path == null || path.isEmpty() || !q.containsKey("low") || !q.containsKey("high")) {
			return "{\"error\":\"require 'path', 'low' and 'high'\"}";
		}
		boolean ok = SwingInspector.selectPixelRange(path, requiredInt(q, "low"), requiredInt(q, "high"));
		return "{\"selected\":" + ok + ",\"path\":\"" + jsonEscape(path) + "\"}";
	}

	private static String handleChooseFile(HttpExchange ex) {
		Map<String, String> q = query(ex);
		String path = q.get("path");
		String file = emptyToNull(q.get("file"));
		if (path == null || path.isEmpty() || file == null) {
			return "{\"error\":\"require 'path' and 'file'\"}";
		}
		boolean ok = SwingInspector.chooseFile(path, file);
		return "{\"chosen\":" + ok + ",\"path\":\"" + jsonEscape(path) + "\"}";
	}

	private static String handleSetCell(HttpExchange ex) {
		Map<String, String> q = query(ex);
		String path = q.get("path");
		String value = q.get("value");
		if (path == null || path.isEmpty() || value == null
				|| !q.containsKey("row") || !q.containsKey("column")) {
			return "{\"error\":\"require 'path', 'row', 'column' and 'value'\"}";
		}
		boolean ok = SwingInspector.setCell(path, requiredInt(q, "row"), requiredInt(q, "column"), value);
		return "{\"set\":" + ok + ",\"path\":\"" + jsonEscape(path) + "\"}";
	}

	private static String handleReadCell(HttpExchange ex) {
		Map<String, String> q = query(ex);
		String path = q.get("path");
		if (path == null || path.isEmpty() || !q.containsKey("row")) {
			return "{\"error\":\"require 'path' and 'row' (and 'column' or 'columnName')\"}";
		}
		// Column by header where given, for the usual reason - an index names nothing.
		int column = intArg(q, "column", 0);
		String header = emptyToNull(q.get("columnName"));
		if (header != null) {
			java.util.regex.Matcher m = java.util.regex.Pattern.compile("\"column\":(-?\\d+)")
					.matcher(SwingInspector.findColumnJson(path, header));
			if (m.find()) {
				column = Integer.parseInt(m.group(1));
			}
		}
		return SwingInspector.readCellJson(path, requiredInt(q, "row"), column);
	}

	private static String handleFindColumn(HttpExchange ex) {
		Map<String, String> q = query(ex);
		String path = q.get("path");
		String header = emptyToNull(q.get("header"));
		if (path == null || path.isEmpty() || header == null) {
			return "{\"error\":\"require 'path' and 'header'\",\"column\":-1}";
		}
		return SwingInspector.findColumnJson(path, header);
	}

	private static String handleGlide(HttpExchange ex) {
		Map<String, String> q = query(ex);
		String path = q.get("path");
		if (path == null || path.isEmpty()) {
			return "{\"error\":\"missing 'path' query parameter\"}";
		}
		int ms = intArg(q, "ms", 600);
		boolean ok = SwingInspector.glide(path, ms);
		return "{\"glided\":" + ok + ",\"ms\":" + ms + '}';
	}

	private static String handleRobotClick(HttpExchange ex) {
		Map<String, String> q = query(ex);
		String path = q.get("path");
		if (path == null || path.isEmpty()) {
			return "{\"error\":\"missing 'path' query parameter\"}";
		}
		int glideMs = intArg(q, "glideMs", 0);
		int row = intArg(q, "row", -1);
		boolean ok = SwingInspector.robotClick(path, glideMs, row);
		return "{\"clicked\":" + ok + ",\"path\":\"" + jsonEscape(path) + "\"}";
	}

	/**
	 * Start/stop the UI recorder. The script is flushed to disk after every step, so
	 * {@code file} on {@code start} fixes where that happens; on {@code stop} it names the
	 * final destination. Either way the reply carries the path.
	 */
	private static String handleRecord(HttpExchange ex) throws Exception {
		Map<String, String> q = query(ex);
		String action = q.getOrDefault("action", "status");
		String file = emptyToNull(q.get("file"));
		switch (action) {
			case "start":
				boolean captureBridge = boolArg(q, "captureBridgeActions", true);
				return UiRecorder.start(file == null ? null : new File(file), captureBridge);
			case "stop":
				return UiRecorder.stop(file == null ? null : new File(file));
			case "status":
				return UiRecorder.status();
			default:
				throw new BadRequest("'action' must be one of start, stop, status");
		}
	}

	private static String handleMenus(HttpExchange ex) {
		String scope = scopeArg(query(ex));
		return scope == null ? SwingInspector.menusJson() : SwingInspector.menusJson(scopeWindow(scope));
	}

	/** The one window a scope names (the newest, if it names several), or a 400. */
	private static java.awt.Window scopeWindow(String scope) {
		scopeRoots(scope);
		java.awt.Window w = SwingInspector.onEdt(() -> BridgeScope.resolveWindow(scope));
		if (w == null) {
			throw new BadRequest("'" + scope + "' is not inside a showing window");
		}
		return w;
	}

	private static String handleMenu(HttpExchange ex) {
		Map<String, String> q = query(ex);
		String path = q.get("path");
		if (path == null || path.isEmpty()) {
			return "{\"error\":\"missing 'path' query parameter (e.g. path=Account>Login)\"}";
		}
		// window: an index (as it always took), or any scope - c20, a title, front, newest
		String scope = scopeArg(q);
		return scope == null ? SwingInspector.clickMenu(path, -1)
				: SwingInspector.clickMenu(path, -1, scopeWindow(scope));
	}

	private static String handleListeners(HttpExchange ex) {
		Map<String, String> q = query(ex);
		String path = q.get("path");
		if (path == null || path.isEmpty()) {
			return "{\"error\":\"missing 'path' query parameter\"}";
		}
		return SwingInspector.dumpListenersJson(path);
	}

	private static String handleSelectTab(HttpExchange ex) {
		Map<String, String> q = query(ex);
		String path = q.get("path");
		String title = emptyToNull(q.get("title"));
		if (path == null || path.isEmpty() || (!q.containsKey("index") && title == null)) {
			return "{\"error\":\"require 'path' and one of 'index' or 'title'\"}";
		}
		int index = intArg(q, "index", -1);
		boolean ok = SwingInspector.selectTab(path, index, title);
		return "{\"selected\":" + ok + ",\"path\":\"" + jsonEscape(path) + "\"}";
	}

	private static String handleSelectTreeRow(HttpExchange ex) {
		Map<String, String> q = query(ex);
		String path = q.get("path");
		if (path == null || path.isEmpty() || !q.containsKey("row")) {
			return "{\"error\":\"require 'path' and 'row' query parameters\"}";
		}
		boolean ok = SwingInspector.selectTreeRow(path, intArg(q, "row", 0));
		return "{\"selected\":" + ok + ",\"path\":\"" + jsonEscape(path) + "\"}";
	}

	/** Shared parsing for the table-row endpoints: require path + row, optional column. */
	private interface TableRowAction {
		boolean apply(String path, int row, int column);
	}

	private static String tableRowRequest(HttpExchange ex, String resultKey, TableRowAction action) {
		Map<String, String> q = query(ex);
		String path = q.get("path");
		if (path == null || path.isEmpty() || !q.containsKey("row")) {
			return "{\"error\":\"require 'path' and 'row' query parameters\"}";
		}
		int column = intArg(q, "column", -1);
		boolean ok = action.apply(path, intArg(q, "row", 0), column);
		return "{\"" + resultKey + "\":" + ok + ",\"path\":\"" + jsonEscape(path) + "\"}";
	}

	private static String handleSelectTableRow(HttpExchange ex) {
		return tableRowRequest(ex, "selected", SwingInspector::selectTableRow);
	}

	private static String handleDoubleClickTableRow(HttpExchange ex) {
		return tableRowRequest(ex, "doubleClicked", SwingInspector::doubleClickTableRow);
	}

	private static String handleRightClickTableRow(HttpExchange ex) {
		return tableRowRequest(ex, "rightClicked", SwingInspector::rightClickTableRow);
	}

	private static String handleExpandTreeRow(HttpExchange ex) {
		Map<String, String> q = query(ex);
		String path = q.get("path");
		if (path == null || path.isEmpty() || !q.containsKey("row")) {
			return "{\"error\":\"require 'path' and 'row' query parameters\"}";
		}
		boolean expand = boolArg(q, "expand", true);
		boolean ok = SwingInspector.expandTreeRow(path, intArg(q, "row", 0), expand);
		return "{\"expanded\":" + ok + ",\"path\":\"" + jsonEscape(path) + "\"}";
	}

	private static String handleDoubleClickTreeRow(HttpExchange ex) {
		Map<String, String> q = query(ex);
		String path = q.get("path");
		if (path == null || path.isEmpty() || !q.containsKey("row")) {
			return "{\"error\":\"require 'path' and 'row' query parameters\"}";
		}
		boolean ok = SwingInspector.doubleClickTreeRow(path, intArg(q, "row", 0));
		return "{\"doubleClicked\":" + ok + ",\"path\":\"" + jsonEscape(path) + "\"}";
	}

	private static String handleRightClickTreeRow(HttpExchange ex) {
		Map<String, String> q = query(ex);
		String path = q.get("path");
		if (path == null || path.isEmpty() || !q.containsKey("row")) {
			return "{\"error\":\"require 'path' and 'row' query parameters\"}";
		}
		boolean ok = SwingInspector.rightClickTreeRow(path, intArg(q, "row", 0));
		return "{\"rightClicked\":" + ok + ",\"path\":\"" + jsonEscape(path) + "\"}";
	}

	private static String handleRightClick(HttpExchange ex) {
		Map<String, String> q = query(ex);
		String path = q.get("path");
		if (path == null || path.isEmpty()) {
			return "{\"error\":\"missing 'path' query parameter\"}";
		}
		Point at = SwingDebugBridge.pointOf(q); // optional: x and y in the component's own coordinates; its middle without
		boolean ok = null == at ? SwingInspector.rightClick(path) : SwingInspector.rightClickAt(path, at);
		return "{\"rightClicked\":" + ok + ",\"path\":\"" + jsonEscape(path) + "\"}";
	}

	private static String handleClickAt(HttpExchange ex) {
		Map<String, String> parameters = SwingDebugBridge.query(ex);
		String path = parameters.get("path");
		Point at = SwingDebugBridge.pointOf(parameters);
		if (null == path || path.isEmpty() || null == at) {
			return "{\"error\":\"needs 'path', 'x' and 'y' query parameters\"}";
		}
		return "{\"clicked\":" + SwingInspector.clickAt(path, at) + ",\"path\":\"" + SwingDebugBridge.jsonEscape(path) + "\"}";
	}

	private static String handleMoveTo(HttpExchange ex) {
		Map<String, String> parameters = SwingDebugBridge.query(ex);
		String path = parameters.get("path");
		Point at = SwingDebugBridge.pointOf(parameters);
		if (null == path || path.isEmpty() || null == at) {
			return "{\"error\":\"needs 'path', 'x' and 'y' query parameters\"}";
		}
		return "{\"moved\":" + SwingInspector.moveTo(path, at) + ",\"path\":\"" + SwingDebugBridge.jsonEscape(path) + "\"}";
	}

	// x and y from a query, in the component's own coordinates; null if either is missing
	private static Point pointOf(Map<String, String> parameters) {
		if (!parameters.containsKey("x") || !parameters.containsKey("y")) return null;
		return new Point(intArg(parameters, "x", 0), intArg(parameters, "y", 0));
	}

	// ---------------------------------------------------------------------
	// HTTP helpers
	// ---------------------------------------------------------------------

	private static void respond(HttpExchange ex, int status, String contentType, byte[] body) throws IOException {
		ex.getResponseHeaders().set("Content-Type", contentType);
		ex.sendResponseHeaders(status, body.length);
		try (OutputStream os = ex.getResponseBody()) {
			os.write(body);
		}
	}

	private static Map<String, String> query(HttpExchange ex) {
		Map<String, String> map = new HashMap<>();
		URI uri = ex.getRequestURI();
		String raw = uri.getRawQuery();
		if (raw == null || raw.isEmpty()) {
			return map;
		}
		for (String pair : raw.split("&")) {
			int eq = pair.indexOf('=');
			String key = urlDecode(eq < 0 ? pair : pair.substring(0, eq));
			if (key.isEmpty()) {
				continue;
			}
			if (map.put(key, eq < 0 ? "" : urlDecode(pair.substring(eq + 1))) != null) {
				throw new BadRequest("parameter '" + key + "' given more than once");
			}
		}
		return map;
	}

	private static String urlDecode(String s) {
		try {
			return java.net.URLDecoder.decode(s, StandardCharsets.UTF_8);
		} catch (IllegalArgumentException e) {
			throw new BadRequest("malformed %-escape in '" + s + "'");
		}
	}

	private static String jsonEscape(String s) {
		return SwingInspector.escape(s); // control characters too: messages echo caller values and window titles
	}
}
