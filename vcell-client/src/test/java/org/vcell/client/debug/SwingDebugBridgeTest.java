package org.vcell.client.debug;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

import java.awt.GraphicsEnvironment;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

import javax.swing.DefaultListModel;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JTabbedPane;
import javax.swing.SwingUtilities;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import cbit.vcell.client.data.CheckBoxScrollList;

/**
 * The parts of the debug bridge that need no window on screen: parameter checking, the compact listing, text matching,
 * the action-reply splice, and ticking a check-box list. Everything that needs a showing window is checked against a
 * launched client (see tools/debug-bridge).
 */
@Tag("Fast")
public class SwingDebugBridgeTest {

	@Test
	public void unknownParameterIsNamedWithTheNearestKnownOne() {
		Set<String> allowed = new LinkedHashSet<>(List.of("maxDepth", "depth", "window", "compact"));
		SwingDebugBridge.BadRequest e = assertThrows(SwingDebugBridge.BadRequest.class,
				() -> SwingDebugBridge.checkParams("/tree", Map.of("windw", "c20"), allowed));
		assertTrue(e.getMessage().contains("unknown parameter 'windw' for /tree"), e.getMessage());
		assertTrue(e.getMessage().contains("did you mean 'window'"), e.getMessage());
		// a known one passes
		SwingDebugBridge.checkParams("/tree", Map.of("depth", "4", "window", "c20"), allowed);
	}

	@Test
	public void endpointWithoutParametersSaysSo() {
		SwingDebugBridge.BadRequest e = assertThrows(SwingDebugBridge.BadRequest.class,
				() -> SwingDebugBridge.checkParams("/idle", Map.of("x", "1"), Set.of()));
		assertTrue(e.getMessage().contains("takes no parameters"), e.getMessage());
	}

	@Test
	public void badValuesAreRequestErrorsNamingTheParameter() {
		SwingDebugBridge.BadRequest e = assertThrows(SwingDebugBridge.BadRequest.class,
				() -> SwingDebugBridge.intArg(Map.of("row", "c20"), "row", 0));
		assertTrue(e.getMessage().contains("'row'"), e.getMessage());
		assertThrows(SwingDebugBridge.BadRequest.class,
				() -> SwingDebugBridge.boolArg(Map.of("compact", "maybe"), "compact", false));
		assertTrue(SwingDebugBridge.boolArg(Map.of("compact", ""), "compact", false), "a bare ?compact means yes");
		assertThrows(SwingDebugBridge.BadRequest.class,
				() -> SwingDebugBridge.scopeArg(Map.of("window", "a", "within", "b")));
		assertThrows(SwingDebugBridge.BadRequest.class,
				() -> SwingDebugBridge.criteriaArg(Map.of("textMatches", "(unclosed")));
	}

	@Test
	public void badActionOptionIsRejectedBeforeTheActionRuns() throws Exception {
		java.util.concurrent.atomic.AtomicInteger acted = new java.util.concurrent.atomic.AtomicInteger();
		com.sun.net.httpserver.HttpServer server = com.sun.net.httpserver.HttpServer
				.create(new java.net.InetSocketAddress(java.net.InetAddress.getLoopbackAddress(), 0), 0);
		SwingDebugBridge.route(server, "/act", SwingDebugBridge.ACT, ex -> {
			acted.incrementAndGet();
			return "{\"ok\":true}";
		});
		server.start();
		try {
			String base = "http://127.0.0.1:" + server.getAddress().getPort() + "/act?";
			for (String bad : List.of("wait=bogus", "settleMs=soon", "timeoutMs=x", "wait=%zz")) {
				java.net.HttpURLConnection c = (java.net.HttpURLConnection) new java.net.URL(base + bad).openConnection();
				assertEquals(400, c.getResponseCode(), bad);
				c.disconnect();
			}
			assertEquals(0, acted.get(), "a 400 must mean the action did not run");
		} finally {
			server.stop(0);
		}
	}

	@Test
	public void syspropReadsAndSetsOnlyFeatureSwitchesAndReportsTheOldValue() {
		String key = "vcell.desktop.bridgeTest.switch";
		try {
			for (String refused : List.of("user.home", "vcell.debugBridge", "vcell.apihost", "vcell.desktop.")) {
				SwingDebugBridge.BadRequest e = assertThrows(SwingDebugBridge.BadRequest.class,
						() -> SwingDebugBridge.sysprop(Map.of("key", refused, "value", "x")), refused);
				assertTrue(e.getMessage().contains("not a property"), e.getMessage());
			}
			assertThrows(SwingDebugBridge.BadRequest.class, () -> SwingDebugBridge.sysprop(Map.of("key", "user.home")));
			String set = SwingDebugBridge.sysprop(Map.of("key", key, "value", "true"));
			assertTrue(set.contains("\"old\":null") && set.contains("\"value\":\"true\"") && set.contains("\"changed\":true"), set);
			assertEquals("true", System.getProperty(key));
			String flip = SwingDebugBridge.sysprop(Map.of("key", key, "value", "false"));
			assertTrue(flip.contains("\"old\":\"true\"") && flip.contains("\"value\":\"false\""), flip);
			assertTrue(SwingDebugBridge.sysprop(Map.of()).contains("\"" + key + "\":\"false\""));
			String cleared = SwingDebugBridge.sysprop(Map.of("key", key, "clear", "true"));
			assertTrue(cleared.contains("\"old\":\"false\"") && cleared.contains("\"value\":null"), cleared);
			assertEquals(null, System.getProperty(key));
			assertTrue(SwingDebugBridge.syspropAllowed("vcell.fieldViewer.enabled"));
			assertFalse(SwingDebugBridge.syspropAllowed("vcell.fieldViewer.port"));
		} finally {
			System.clearProperty(key);
		}
	}

	@Test
	public void anEditThatOpensAModalDialogReturnsPendingInsteadOfHanging() throws Exception {
		assumeFalse(GraphicsEnvironment.isHeadless(), "needs a (non-headless) toolkit to show a dialog");
		java.util.concurrent.CountDownLatch modelReturned = new java.util.concurrent.CountDownLatch(1);
		// as BioModelEditorSpeciesTableModel does for a vetoed name: an error dialog from inside setValueAt
		javax.swing.table.DefaultTableModel model = new javax.swing.table.DefaultTableModel(new Object[][] { { "s0" } },
				new Object[] { "Name" }) {
			@Override
			public void setValueAt(Object value, int row, int column) {
				javax.swing.JOptionPane.showMessageDialog(null, "'" + value + "' is not a valid name", "Bridge Test Error",
						javax.swing.JOptionPane.ERROR_MESSAGE);
				modelReturned.countDown();
			}
		};
		javax.swing.JTable table = onEdt(() -> new javax.swing.JTable(model));
		String id = SwingInspector.idFor(table);
		com.sun.net.httpserver.HttpServer server = com.sun.net.httpserver.HttpServer
				.create(new java.net.InetSocketAddress(java.net.InetAddress.getLoopbackAddress(), 0), 0);
		SwingDebugBridge.route(server, "/setCell", SwingDebugBridge.ACT,
				ex -> "{\"set\":" + SwingInspector.setCell(id, 0, 0, "1 bad name") + "}");
		server.setExecutor(java.util.concurrent.Executors.newCachedThreadPool());
		server.start();
		try {
			long t0 = System.nanoTime();
			java.net.HttpURLConnection c = (java.net.HttpURLConnection) new java.net.URL(
					"http://127.0.0.1:" + server.getAddress().getPort() + "/setCell").openConnection();
			c.setReadTimeout(15_000);
			assertEquals(200, c.getResponseCode());
			String body = new String(c.getInputStream().readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
			long ms = (System.nanoTime() - t0) / 1_000_000;
			assertTrue(ms < 5_000, "returned in " + ms + " ms");
			assertTrue(body.startsWith("{\"pending\":true"), body);
			assertTrue(body.contains("\"title\":\"Bridge Test Error\"") && body.contains("is not a valid name")
					&& body.contains("\"text\":\"OK\""), body);
			assertEquals(1, modelReturned.getCount(), "the edit is still inside its dialog");
			// answered, the edit finishes
			javax.swing.AbstractButton ok = onEdt(() -> BridgeDialogs.target("Bridge Test Error", "OK"));
			assertTrue(SwingInspector.click(SwingInspector.idFor(ok)));
			assertTrue(modelReturned.await(5, java.util.concurrent.TimeUnit.SECONDS), "the edit finished once answered");
		} finally {
			server.stop(0);
			onEdt(() -> {
				for (java.awt.Window w : java.awt.Window.getWindows()) {
					if (w instanceof java.awt.Dialog && "Bridge Test Error".equals(((java.awt.Dialog) w).getTitle())) {
						w.dispose();
					}
				}
				return null;
			});
		}
	}

	@Test
	public void aRequestQueuedBehindSomeoneElsesModalIsNotBlamedForIt() throws Exception {
		assumeFalse(GraphicsEnvironment.isHeadless(), "needs a (non-headless) toolkit to show a dialog");
		// as a progress popup does: a modal dialog opens, then slow event-thread work runs inside its loop - and a
		// bridge read queued behind that work must wait for it and run, not report the popup as its own
		javax.swing.JDialog[] modal = new javax.swing.JDialog[1];
		SwingUtilities.invokeLater(() -> {
			modal[0] = new javax.swing.JDialog((java.awt.Frame) null, "Bridge Test Progress", true);
			modal[0].getContentPane().add(new JLabel("working"));
			modal[0].pack();
			modal[0].setVisible(true); // blocks here, pumping the queue
		});
		SwingUtilities.invokeLater(() -> {
			long until = System.currentTimeMillis() + 1_500;
			while (System.currentTimeMillis() < until) {
				Thread.onSpinWait();
			}
		});
		try {
			assertEquals("ran", SwingInspector.onEdt(() -> "ran"));
		} finally {
			onEdt(() -> {
				if (modal[0] != null) {
					modal[0].dispose();
				}
				return null;
			});
		}
	}

	@Test
	public void answerPressesTheButtonOfTheNamedDialogWhenTwoHaveTheSameLabel() throws Exception {
		assumeFalse(GraphicsEnvironment.isHeadless(), "needs a (non-headless) toolkit to show a dialog");
		java.util.concurrent.atomic.AtomicInteger first = new java.util.concurrent.atomic.AtomicInteger();
		java.util.concurrent.atomic.AtomicInteger second = new java.util.concurrent.atomic.AtomicInteger();
		javax.swing.JDialog[] d = onEdt(() -> new javax.swing.JDialog[] { dialog("Confirm", "Delete A?", first),
				dialog("Confirm", "Delete B?", second) });
		try {
			String listed = onEdt(BridgeDialogs::listJson);
			assertTrue(listed.contains("Delete A?") && listed.contains("Delete B?"), listed);
			SwingDebugBridge.BadRequest both = assertThrows(SwingDebugBridge.BadRequest.class,
					() -> onEdt(() -> BridgeDialogs.target("Confirm", "OK")));
			assertTrue(both.getMessage().contains("2 open dialogs match 'Confirm'"), both.getMessage());
			SwingDebugBridge.BadRequest none = assertThrows(SwingDebugBridge.BadRequest.class,
					() -> onEdt(() -> BridgeDialogs.target(SwingInspector.idFor(d[1]), "Yes")));
			assertTrue(none.getMessage().contains("its buttons: [OK, Cancel]"), none.getMessage());
			javax.swing.AbstractButton ok = onEdt(() -> BridgeDialogs.target(SwingInspector.idFor(d[1]), "ok"));
			assertTrue(SwingInspector.click(SwingInspector.idFor(ok)));
			onEdt(() -> null);
			onEdt(() -> null);
			assertEquals(0, first.get());
			assertEquals(1, second.get());
		} finally {
			onEdt(() -> {
				d[0].dispose();
				d[1].dispose();
				return null;
			});
		}
	}

	private static javax.swing.JDialog dialog(String title, String message, java.util.concurrent.atomic.AtomicInteger okCount) {
		javax.swing.JDialog d = new javax.swing.JDialog((java.awt.Frame) null, title, false);
		JPanel buttons = new JPanel();
		JButton ok = new JButton("OK");
		ok.addActionListener(e -> okCount.incrementAndGet());
		buttons.add(ok);
		buttons.add(new JButton("Cancel"));
		d.getContentPane().add(new JLabel(message), java.awt.BorderLayout.CENTER);
		d.getContentPane().add(buttons, java.awt.BorderLayout.SOUTH);
		d.pack();
		d.setVisible(true);
		return d;
	}

	@Test
	public void browserOriginatedRequestsAreRefusedAndCurlStyleOnesPass() throws Exception {
		java.util.concurrent.atomic.AtomicInteger acted = new java.util.concurrent.atomic.AtomicInteger();
		com.sun.net.httpserver.HttpServer server = com.sun.net.httpserver.HttpServer
				.create(new java.net.InetSocketAddress(java.net.InetAddress.getLoopbackAddress(), 0), 0);
		SwingDebugBridge.route(server, "/act", SwingDebugBridge.ACT, ex -> {
			acted.incrementAndGet();
			return "{\"ok\":true}";
		});
		server.start();
		int port = server.getAddress().getPort();
		String host = "127.0.0.1:" + port;
		try {
			// what a page in a browser sends: refused, and the action does not run
			assertEquals(403, status(port, host, "Origin: https://evil.example"));
			assertEquals(403, status(port, host, "Sec-Fetch-Site: cross-site"));
			assertEquals(403, status(port, host, "Sec-Fetch-Site: same-site"));
			// a link opened from chat or mail, or a bookmark: none, and still a browser
			assertEquals(403, status(port, host, "Sec-Fetch-Site: none"));
			assertEquals(403, status(port, host, "sec-fetch-site: same-origin")); // header names are case-blind
			assertEquals(403, status(port, host, "origin: null"));
			assertEquals(403, status(port, "evil.example:" + port)); // a DNS-rebound name
			assertEquals(403, status(port, "127.0.0.1:" + (port + 1)));
			// no Host at all: newer JDK 17 updates refuse it themselves (400) before the guard sees it; older ones
			// leave it to the guard (403). Refused either way - and acted stays 0 below.
			int noHost = status(port, null);
			assertTrue(noHost == 400 || noHost == 403, "no Host: " + noHost);
			assertEquals(0, acted.get(), "a refused request must not act");
			// what curl, replay.py and bridge.sh send: passes
			assertEquals(200, status(port, host));
			assertEquals(200, status(port, "localhost:" + port));
			assertEquals(200, status(port, "LOCALHOST:" + port));
			assertEquals(3, acted.get());
		} finally {
			server.stop(0);
		}
	}

	/** The status of a raw GET /act, sent as curl would, with {@code host} (none if null) and extra header lines. */
	private static int status(int port, String host, String... headers) throws Exception {
		try (java.net.Socket socket = new java.net.Socket(java.net.InetAddress.getLoopbackAddress(), port)) {
			socket.setSoTimeout(10_000);
			StringBuilder req = new StringBuilder("GET /act HTTP/1.1\r\n");
			if (host != null) {
				req.append("Host: ").append(host).append("\r\n");
			}
			req.append("User-Agent: curl/8.7.1\r\nAccept: */*\r\n");
			for (String h : headers) {
				req.append(h).append("\r\n");
			}
			req.append("Connection: close\r\n\r\n");
			socket.getOutputStream().write(req.toString().getBytes(java.nio.charset.StandardCharsets.US_ASCII));
			String statusLine = new java.io.BufferedReader(new java.io.InputStreamReader(socket.getInputStream(),
					java.nio.charset.StandardCharsets.US_ASCII)).readLine();
			return Integer.parseInt(statusLine.split(" ")[1]);
		}
	}

	@Test
	public void regexTellsSignedInFromNotSignedIn() {
		BridgeScope.Criteria signedIn = new BridgeScope.Criteria(null, null, null, null, Pattern.compile("^Signed in as "));
		assertTrue(signedIn.matches(new JLabel("Signed in as schaff")));
		assertFalse(signedIn.matches(new JLabel("Not signed in")));
		// the substring test that could not tell them apart
		BridgeScope.Criteria contains = new BridgeScope.Criteria(null, null, null, "Signed in", null);
		assertTrue(contains.matches(new JLabel("Not signed in")));
	}

	@Test
	public void spliceAddsMembersToAnObjectReplyOnly() {
		assertEquals("{\"clicked\":true,\"newWindows\":[]}", BridgeEvents.splice("{\"clicked\":true}", "\"newWindows\":[]"));
		assertEquals("{\"newWindows\":[]}", BridgeEvents.splice("{}", "\"newWindows\":[]"));
		assertEquals("[1]", BridgeEvents.splice("[1]", "\"newWindows\":[]"));
	}

	@Test
	public void compactListingShowsControlsAndTextOnly() throws Exception {
		String listing = onEdt(() -> {
			JPanel root = new JPanel();
			root.setName("ExportPanel");
			JPanel plain = new JPanel(); // no name, no text: left out, its children kept
			JButton ok = new JButton("OK");
			JButton cancel = new JButton("Cancel");
			cancel.setEnabled(false);
			JCheckBox box = new JCheckBox("Variable values", true);
			JTabbedPane tabs = new JTabbedPane();
			tabs.addTab("Formats", new JPanel());
			tabs.addTab("Variables", new JPanel());
			plain.add(ok);
			plain.add(cancel);
			plain.add(box);
			root.add(plain);
			root.add(tabs);
			return BridgeScope.compactTree(List.of(root), Integer.MAX_VALUE, false);
		});
		String[] lines = listing.split("\n");
		assertTrue(lines[0].matches("c\\d+ JPanel name=ExportPanel hidden"), lines[0]);
		assertTrue(lines[1].matches("  c\\d+ JButton \"OK\" hidden"), lines[1]);
		assertTrue(lines[2].matches("  c\\d+ JButton \"Cancel\" disabled hidden"), lines[2]);
		assertTrue(lines[3].matches("  c\\d+ JCheckBox \"Variable values\" \\[x] hidden"), lines[3]);
		assertTrue(lines[4].matches("  c\\d+ JTabbedPane tabs=\\[\\*Formats\\*\\|Variables] hidden"), lines[4]);
		assertEquals(5, lines.length, listing); // the anonymous panel and the tabs' empty pages are left out
		// showing only: nothing here is on screen
		String hiddenRoot = onEdt(() -> {
			JPanel panel = new JPanel();
			panel.add(new JButton("Inside"));
			return BridgeScope.compactTree(List.of(panel), 5, true);
		});
		assertTrue(hiddenRoot.matches("c\\d+ JPanel hidden\n"), hiddenRoot); // the scope itself, never its hidden insides
	}

	@Test
	public void checkListTicksTheBoxNotTheSelection() throws Exception {
		// a list's own mouse handling asks the toolkit for the menu-shortcut key, which a headless toolkit refuses
		assumeFalse(GraphicsEnvironment.isHeadless(), "needs a (non-headless) toolkit");
		DefaultListModel<String> model = new DefaultListModel<>();
		model.addElement("Arp23_cyt");
		model.addElement("Actin");
		model.addElement("Profilin");
		CheckBoxScrollList checks = onEdt(() -> {
			CheckBoxScrollList c = new CheckBoxScrollList(model);
			c.setSize(200, 120);
			layoutAll(c); // as on screen: the list gets its width, and its rows their bounds
			return c;
		});
		String id = SwingInspector.idFor(checks); // the named wrapper panel resolves to the list inside it
		String reply = SwingInspector.checkListJson(id, "Actin,profilin", true);
		assertTrue(reply.startsWith("{\"ok\":true"), reply);
		assertEquals(List.of("Actin", "Profilin"), onEdt(checks::getCheckedItems));
		// ticking again changes nothing; unticking one leaves the other
		assertTrue(SwingInspector.checkListJson(id, "Actin", true).contains("\"unchanged\":[\"Actin\"]"));
		assertTrue(SwingInspector.checkListJson(id, "Actin", false).startsWith("{\"ok\":true"));
		assertEquals(List.of("Profilin"), onEdt(checks::getCheckedItems));
		// a missing item fails the whole call
		assertTrue(SwingInspector.checkListJson(id, "Myosin", true).contains("\"missing\":[\"Myosin\"]"));
		// selectList on a check-box list ticks too
		assertTrue(SwingInspector.selectList(id, "Arp23_cyt"));
		assertEquals(List.of("Arp23_cyt", "Profilin"), onEdt(checks::getCheckedItems));
		// a position range ticks every box in it, through checkList and selectList alike
		assertTrue(SwingInspector.checkListJson(id, "0-", false).startsWith("{\"ok\":true"));
		assertEquals(List.of(), onEdt(checks::getCheckedItems));
		assertTrue(SwingInspector.selectList(id, "1-2"));
		assertEquals(List.of("Actin", "Profilin"), onEdt(checks::getCheckedItems));
		assertTrue(SwingInspector.checkListJson(id, "2-5", true).contains("outside 0-2"));
		// and a plain list says it is not one
		JList<String> plain = onEdt(() -> new JList<>(new String[] { "a", "b" }));
		assertTrue(SwingInspector.checkListJson(SwingInspector.idFor(plain), "a", true).contains("not check boxes"));
	}

	@Test
	public void anExceptionEscapingTheEventThreadIsReported() throws Exception {
		BridgeEvents.install();
		BridgeEvents.Snapshot before = BridgeEvents.snapshot();
		SwingUtilities.invokeLater(() -> {
			throw new IllegalStateException("thrown by a listener");
		});
		assertTrue(BridgeEvents.idleWithin(5_000));
		String effects = BridgeEvents.effects(before, 0, null, 0);
		assertTrue(effects.contains("\"source\":\"uncaught\",\"exception\":\"java.lang.IllegalStateException: thrown by a listener\""),
				effects);
		assertTrue(effects.contains("\"edt\":true"), effects);
		// an exception logged with its throwable counts too
		org.apache.logging.log4j.LogManager.getLogger("cbit.vcell.client.SomePanel").error("failed", new ArithmeticException("x"));
		assertTrue(BridgeEvents.effects(before, 0, null, 0).contains("\"source\":\"log\",\"exception\":\"java.lang.ArithmeticException: x\""));
		// and one the client caught and only printed, as much of VCell does
		new java.beans.PropertyVetoException("name can't start with a '1'", null).printStackTrace();
		String printed = BridgeEvents.effects(before, 0, null, 0);
		assertTrue(printed.contains("\"source\":\"printed\",\"exception\":\"java.beans.PropertyVetoException: name can't start with a '1'\""),
				printed);
	}

	@Test
	public void printedTraceTapNotesHeaderAndFirstFrameOnly() {
		BridgeEvents.TraceTap tap = new BridgeEvents.TraceTap(new java.io.PrintStream(java.io.OutputStream.nullOutputStream()));
		long seq = BridgeEvents.snapshot().exceptionSeq;
		tap.onLine("java.io.IOException: not a trace, no frame follows");
		tap.onLine("plain output");
		tap.onLine("cbit.vcell.SomeError: a real one");
		tap.onLine("\tat java.base/java.util.Objects.requireNonNull(Objects.java:1)");
		tap.onLine("\tat cbit.vcell.client.Foo.bar(Foo.java:12)");
		tap.onLine("Caused by: java.lang.NullPointerException");
		tap.onLine("\tat cbit.vcell.client.Baz.qux(Baz.java:3)");
		List<BridgeEvents.Caught> seen = BridgeEvents.exceptionsSince(seq);
		assertEquals(1, seen.size());
		assertEquals("cbit.vcell.SomeError: a real one", seen.get(0).summary);
		assertEquals("cbit.vcell.client.Foo.bar(Foo.java:12)", seen.get(0).at); // the first frame in VCell's own code
	}

	private static void layoutAll(java.awt.Container c) {
		c.doLayout();
		for (java.awt.Component kid : c.getComponents()) {
			if (kid instanceof java.awt.Container) {
				layoutAll((java.awt.Container) kid);
			}
		}
	}

	private static <T> T onEdt(java.util.concurrent.Callable<T> task) throws Exception {
		Object[] out = new Object[1];
		Exception[] failure = new Exception[1];
		SwingUtilities.invokeAndWait(() -> {
			try {
				out[0] = task.call();
			} catch (Exception e) {
				failure[0] = e;
			}
		});
		if (failure[0] != null) {
			throw failure[0];
		}
		@SuppressWarnings("unchecked")
		T t = (T) out[0];
		return t;
	}
}
