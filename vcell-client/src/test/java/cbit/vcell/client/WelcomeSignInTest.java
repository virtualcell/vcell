package cbit.vcell.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Component;
import java.awt.Container;
import java.lang.reflect.Proxy;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CopyOnWriteArrayList;

import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JRootPane;
import javax.swing.SwingUtilities;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.vcell.api.server.ConnectionStatus;
import org.vcell.api.server.Reconnector;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.User;

import cbit.vcell.client.desktop.ConnectionGreeting;
import cbit.vcell.client.desktop.WelcomePanel;
import cbit.vcell.clientdb.DocumentManager;

/**
 * The welcome window's account controls: VCell opens straight to the window, with no choice to make first; not signed
 * in, or offline, it shows Sign in (the window's default) and Sign up, and signed in, Log Out; and a Work offline
 * checkbox at the bottom works offline, or online again, signing in or up leaving it.
 */
@Tag("Fast")
public class WelcomeSignInTest {

	private final List<String> asked = new CopyOnWriteArrayList<>();

	private final class Manager extends WelcomeWindowManager {
		@Override
		public void signIn() {
			WelcomeSignInTest.this.asked.add("sign in");
		}

		@Override
		public void signUp() {
			WelcomeSignInTest.this.asked.add("sign up");
		}

		@Override
		public void logOut() {
			WelcomeSignInTest.this.asked.add("log out");
		}

		@Override
		public void setWorkingOffline(boolean offline) {
			WelcomeSignInTest.this.asked.add(offline ? "work offline" : "work online");
		}

		@Override
		public void rememberWorkingOffline(boolean offline) {
			WelcomeSignInTest.this.asked.add("remember working offline: " + offline);
		}

		@Override
		public boolean isWorkingOfflineChosen() {
			return false; // not the configuration of whoever runs the tests
		}
	}

	private static ConnectionStatus status(int state, String userName) {
		return new ConnectionStatus() {
			@Override public String getApihost() { return "localhost"; }
			@Override public Integer getApiport() { return 443; }
			@Override public int getStatus() { return state; }
			@Override public String getUserName() { return userName; }
			@Override public Reconnector getReconnector() { return null; }
		};
	}

	private static DocumentManager documentManager(User user, boolean signedIn) {
		return (DocumentManager) Proxy.newProxyInstance(DocumentManager.class.getClassLoader(), new Class<?>[] {DocumentManager.class},
				(proxy, method, args) -> switch (method.getName()) {
					case "getUser" -> user;
					case "isSignedIn" -> signedIn;
					case "getBioModelInfos" -> new org.vcell.util.document.BioModelInfo[0];
					case "getMathModelInfos" -> new org.vcell.util.document.MathModelInfo[0];
					case "getGeometryInfos" -> new cbit.vcell.geometry.GeometryInfo[0];
					case "addDatabaseListener", "removeDatabaseListener" -> null;
					case "hashCode" -> System.identityHashCode(proxy);
					case "equals" -> proxy == args[0];
					default -> throw new UnsupportedOperationException(method.getName());
				});
	}

	private static <T> T onEdt(Callable<T> work) throws Exception {
		Object[] result = new Object[1];
		Exception[] failure = new Exception[1];
		SwingUtilities.invokeAndWait(() -> {
			try {
				result[0] = work.call();
			} catch (Exception e) {
				failure[0] = e;
			}
		});
		if (failure[0] != null) throw failure[0];
		@SuppressWarnings("unchecked") T value = (T) result[0];
		return value;
	}

	private static <T extends Component> T find(Container in, Class<T> type, String name) {
		for (Component child : in.getComponents()) {
			if (type.isInstance(child) && name.equals(child.getName())) return type.cast(child);
			if (child instanceof Container c) {
				T found = find(c, type, name);
				if (found != null) return found;
			}
		}
		return null;
	}

	/** The welcome panel in a root pane of its own (headless), as the window holds it. */
	private Object[] welcome() throws Exception {
		return onEdt(() -> {
			Manager manager = new Manager();
			WelcomePanel panel = (WelcomePanel) manager.getComponent();
			JRootPane root = new JRootPane();
			root.getContentPane().add(panel);
			panel.updateConnectionStatus(null, null);
			return new Object[] {panel, root};
		});
	}

	@Test
	public void itOpensWithNoChoiceToMake() throws Exception {
		Object[] w = this.welcome();
		WelcomePanel panel = (WelcomePanel) w[0];
		assertEquals(null, find(panel, JButton.class, "WelcomeContinue"), "no Continue without signing in");
		assertEquals(null, find(panel, JButton.class, "WelcomeGuest"), "no guest");
		assertEquals(null, find(panel, JButton.class, "WelcomeNotNow"), "no separate offline button: a checkbox");
		assertTrue(isShowing(find(panel, JButton.class, "WelcomeBIOMODEL")), "the new model buttons, from the start");
		assertTrue(isShowing(find(panel, JCheckBox.class, "WelcomeWorkOffline")));
	}

	@Test
	public void notSignedInOffersSignInAndSignUp() throws Exception {
		Object[] w = this.welcome();
		WelcomePanel panel = (WelcomePanel) w[0];
		JRootPane root = (JRootPane) w[1];
		JButton signIn = find(panel, JButton.class, "WelcomeSignIn");
		JButton signUp = find(panel, JButton.class, "WelcomeSignUp");
		JButton logOut = find(panel, JButton.class, "WelcomeLogOut");

		onEdt(() -> { panel.updateConnectionStatus(status(ConnectionStatus.CONNECTED, null), documentManager(null, false)); return null; });
		assertEquals(WelcomePanel.SIGN_IN, signIn.getText());
		assertEquals(WelcomePanel.SIGN_UP, signUp.getText());
		assertTrue(isShowing(signIn) && signIn.isEnabled() && isShowing(signUp) && signUp.isEnabled());
		assertFalse(isShowing(logOut));
		assertNull(onEdt(root::getDefaultButton), "highlighted only once its window comes to the front");
		onEdt(() -> { panel.highlightNextStep(); return null; });
		assertSame(signUp, onEdt(root::getDefaultButton), "Sign up highlighted: drawn as the one to press");
		assertTrue(onEdt(() -> pressRootPaneEnter(root)), "Enter, while Sign up is highlighted");
		assertEquals(List.of("sign in"), this.asked, "signs in, not up");
		onEdt(() -> { panel.endHighlight(); return null; });
		assertNull(onEdt(root::getDefaultButton), "after a while, no default button: Aqua repaints one 20 times a second");
		assertTrue(onEdt(() -> pressEnter(panel)), "Enter once the highlight ends");
		onEdt(() -> { signUp.doClick(); return null; });
		assertEquals(List.of("sign in", "sign in", "sign up"), this.asked, "signs in again; nothing is logged out first");

		// connecting: the buttons wait
		onEdt(() -> { panel.updateConnectionStatus(status(ConnectionStatus.INITIALIZING, null), null); return null; });
		assertFalse(signIn.isEnabled() || signUp.isEnabled());
	}

	@Test
	public void signedInOffersLogOutOnly() throws Exception {
		Object[] w = this.welcome();
		WelcomePanel panel = (WelcomePanel) w[0];
		JRootPane root = (JRootPane) w[1];
		JButton logOut = find(panel, JButton.class, "WelcomeLogOut");

		onEdt(() -> { panel.updateConnectionStatus(status(ConnectionStatus.CONNECTED, "me"),
				documentManager(new User("me", new KeyValue("1")), true)); return null; });
		assertTrue(isShowing(logOut));
		assertFalse(isShowing(find(panel, JButton.class, "WelcomeSignIn")));
		assertFalse(isShowing(find(panel, JButton.class, "WelcomeSignUp")));
		onEdt(() -> { panel.highlightNextStep(); return null; });
		assertNull(onEdt(root::getDefaultButton), "nothing suggested once signed in");
		assertFalse(onEdt(() -> pressEnter(panel)), "and Enter presses nothing");
		onEdt(() -> { logOut.doClick(); return null; });
		assertEquals(List.of("log out"), this.asked);
	}

	@Test
	public void theGreetingSaysWhoIsSignedIn() throws Exception {
		ConnectionGreeting greeting = onEdt(ConnectionGreeting::new);
		onEdt(() -> { greeting.showGreeting(status(ConnectionStatus.CONNECTED, "me"), true, false); return null; });
		assertEquals("Welcome, me", greeting.getText());
		onEdt(() -> { greeting.showGreeting(status(ConnectionStatus.CONNECTED, null), false, false); return null; });
		assertEquals("Not signed in", greeting.getText(), "never a name when not signed in");
		onEdt(() -> { greeting.showGreeting(status(ConnectionStatus.INITIALIZING, null), false, false); return null; });
		assertEquals("Connecting...", greeting.getText());
		onEdt(() -> { greeting.showGreeting(status(ConnectionStatus.NOT_CONNECTED, null), false, true); return null; });
		assertEquals("Working offline", greeting.getText());
		onEdt(() -> { greeting.showGreeting(null, false, false); return null; });
		assertEquals("Offline", greeting.getText());
	}

	@Test
	public void signingInFromNotSignedInBringsRecentModelsBack() throws Exception {
		Object[] w = this.welcome();
		WelcomePanel panel = (WelcomePanel) w[0];
		javax.swing.JTabbedPane tabs = find(panel, javax.swing.JTabbedPane.class, "WelcomeModelTabs");
		// one session, one document manager: signing in changes its identity, not the manager (AA-11)
		boolean[] signedIn = {false};
		User[] user = {null};
		DocumentManager session = (DocumentManager) Proxy.newProxyInstance(DocumentManager.class.getClassLoader(), new Class<?>[] {DocumentManager.class},
				(proxy, method, args) -> switch (method.getName()) {
					case "getUser" -> user[0];
					case "isSignedIn" -> signedIn[0];
					case "getBioModelInfos" -> new org.vcell.util.document.BioModelInfo[0];
					case "getMathModelInfos" -> new org.vcell.util.document.MathModelInfo[0];
					case "getGeometryInfos" -> new cbit.vcell.geometry.GeometryInfo[0];
					case "addDatabaseListener", "removeDatabaseListener" -> null;
					case "hashCode" -> System.identityHashCode(proxy);
					case "equals" -> proxy == args[0];
					default -> throw new UnsupportedOperationException(method.getName());
				});

		onEdt(() -> { panel.updateConnectionStatus(status(ConnectionStatus.CONNECTED, null), session); return null; });
		assertEquals(-1, (int) onEdt(() -> tabs.indexOfTab(WelcomePanel.RECENT_TITLE)), "not signed in: no Recent tab");
		assertEquals(-1, (int) onEdt(() -> tabs.indexOfTab("Personal")), "nor Personal");

		onEdt(() -> { panel.updateConnectionStatus(status(ConnectionStatus.INITIALIZING, null), session); return null; });
		signedIn[0] = true;
		user[0] = new User("me", new KeyValue("1"));
		onEdt(() -> { panel.updateConnectionStatus(status(ConnectionStatus.CONNECTED, "me"), session); return null; });
		assertEquals(0, (int) onEdt(() -> tabs.indexOfTab(WelcomePanel.RECENT_TITLE)), "signed in on the same session: Recent, first");
		assertEquals(1, (int) onEdt(() -> tabs.indexOfTab("Personal")), "and Personal after it");
		assertEquals(-1, (int) onEdt(() -> tabs.indexOfTab("Tutorials (0)")), "Tutorials has no count");
	}

	@Test
	public void workOfflineGoesOfflineAndSigningInLeavesIt() throws Exception {
		Object[] w = this.welcome();
		WelcomePanel panel = (WelcomePanel) w[0];
		JCheckBox offline = find(panel, JCheckBox.class, "WelcomeWorkOffline");
		JButton signIn = find(panel, JButton.class, "WelcomeSignIn");

		onEdt(() -> { offline.doClick(); return null; });
		onEdt(() -> { panel.updateConnectionStatus(status(ConnectionStatus.NOT_CONNECTED, null), null); return null; });
		assertTrue(isShowing(signIn) && isShowing(find(panel, JButton.class, "WelcomeSignUp")), "offline: sign in or up, all the same");

		onEdt(() -> { signIn.doClick(); return null; });
		assertFalse(offline.isSelected(), "signing in goes online");
		assertEquals(List.of("work offline", "remember working offline: false", "sign in"), this.asked);

		this.asked.clear();
		onEdt(() -> { offline.doClick(); return null; });
		onEdt(() -> { offline.doClick(); return null; });
		assertEquals(List.of("work offline", "work online"), this.asked);
	}

	// Enter, as the panel's window binding takes it; false if nothing takes it
	private static boolean pressEnter(WelcomePanel panel) {
		javax.swing.KeyStroke enter = javax.swing.KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_ENTER, 0);
		Object key = panel.getInputMap(javax.swing.JComponent.WHEN_IN_FOCUSED_WINDOW).get(enter);
		javax.swing.Action action = null == key ? null : panel.getActionMap().get(key);
		if (null == action || !action.isEnabled()) return false;
		action.actionPerformed(new java.awt.event.ActionEvent(panel, java.awt.event.ActionEvent.ACTION_PERFORMED, "enter"));
		return true;
	}

	// Enter, as the root pane's window binding takes it while it has a default button; false if nothing takes it
	private static boolean pressRootPaneEnter(JRootPane root) {
		javax.swing.KeyStroke enter = javax.swing.KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_ENTER, 0);
		Object key = root.getInputMap(javax.swing.JComponent.WHEN_IN_FOCUSED_WINDOW).get(enter);
		javax.swing.Action action = null == key ? null : root.getActionMap().get(key);
		if (null == action || !action.isEnabled()) return false;
		action.actionPerformed(new java.awt.event.ActionEvent(root, java.awt.event.ActionEvent.ACTION_PERFORMED, "enter"));
		return true;
	}

	// a component shows if it and every parent up to the panel is visible
	private static boolean isShowing(Component component) {
		for (Component c = component; c != null && !(c instanceof WelcomePanel); c = c.getParent()) {
			if (!c.isVisible()) return false;
		}
		return true;
	}
}
