package cbit.vcell.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Component;
import java.awt.Container;
import java.lang.reflect.Proxy;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CopyOnWriteArrayList;

import javax.swing.JButton;
import javax.swing.JRootPane;
import javax.swing.SwingUtilities;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.vcell.api.server.ConnectionStatus;
import org.vcell.api.server.Reconnector;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.User;

import cbit.vcell.client.desktop.WelcomePanel;
import cbit.vcell.clientdb.DocumentManager;

/**
 * The welcome window's choices and its sign-in control (docs/api-v2-anonymous-access-design.md §4.4, §4.6; step 5):
 * "Sign in / Sign up" is the default button and "Continue without signing in" the other choice; a session that is not
 * signed in, or offline, keeps a sign-in button in view, the window's default, which signs in; once signed in it is
 * gone (the control).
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
		public void continueWithoutSigningIn() {
			WelcomeSignInTest.this.asked.add("continue without signing in");
		}

		@Override
		public void logOut() {
			WelcomeSignInTest.this.asked.add("log out");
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
	public void signInIsTheDefaultChoiceAndContinuingIsTheOther() throws Exception {
		Object[] w = this.welcome();
		WelcomePanel panel = (WelcomePanel) w[0];
		JRootPane root = (JRootPane) w[1];
		JButton signIn = find(panel, JButton.class, "WelcomeLogIn");
		JButton continuing = find(panel, JButton.class, "WelcomeContinue");
		assertEquals(WelcomePanel.SIGN_IN_SIGN_UP, signIn.getText());
		assertEquals(WelcomePanel.CONTINUE_WITHOUT_SIGNING_IN, continuing.getText());
		assertSame(signIn, onEdt(root::getDefaultButton), "Enter signs in");
		assertEquals(null, find(panel, JButton.class, "WelcomeGuest"), "no guest");
		assertEquals(null, find(panel, JButton.class, "WelcomeNotNow"), "no separate offline choice (AA-1)");

		onEdt(() -> { continuing.doClick(); return null; });
		onEdt(() -> { signIn.doClick(); return null; });
		assertEquals(List.of("continue without signing in", "sign in"), this.asked);
	}

	@Test
	public void notSignedInKeepsASignInButtonInViewThatSignsIn() throws Exception {
		Object[] w = this.welcome();
		WelcomePanel panel = (WelcomePanel) w[0];
		JRootPane root = (JRootPane) w[1];
		JButton account = find(panel, JButton.class, "WelcomeAccountButton");

		onEdt(() -> { panel.updateConnectionStatus(status(ConnectionStatus.CONNECTED, null), documentManager(null, false)); return null; });
		assertEquals(WelcomePanel.NOT_SIGNED_IN_SIGN_IN, account.getText());
		assertTrue(account.isVisible() && account.isEnabled());
		assertSame(account, onEdt(root::getDefaultButton));
		onEdt(() -> { account.doClick(); return null; });
		assertEquals(List.of("sign in"), this.asked, "it signs in; nothing is logged out first");

		// the control: signed in, the button logs out, and is not the default
		this.asked.clear();
		onEdt(() -> { panel.updateConnectionStatus(status(ConnectionStatus.CONNECTED, "me"),
				documentManager(new User("me", new KeyValue("1")), true)); return null; });
		assertEquals("Log Out", account.getText());
		assertNotSame(account, onEdt(root::getDefaultButton));
		onEdt(() -> { account.doClick(); return null; });
		assertEquals(List.of("log out"), this.asked);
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
		assertEquals(-1, (int) onEdt(() -> tabs.indexOfTab("Recent Models")), "not signed in: no Recent Models");

		onEdt(() -> { panel.updateConnectionStatus(status(ConnectionStatus.INITIALIZING, null), session); return null; });
		signedIn[0] = true;
		user[0] = new User("me", new KeyValue("1"));
		onEdt(() -> { panel.updateConnectionStatus(status(ConnectionStatus.CONNECTED, "me"), session); return null; });
		assertEquals(0, (int) onEdt(() -> tabs.indexOfTab("Recent Models")), "signed in on the same session: Recent Models, first");
	}

	@Test
	public void offlineAfterContinuingOffersToSignIn() throws Exception {
		Object[] w = this.welcome();
		WelcomePanel panel = (WelcomePanel) w[0];
		JButton continuing = find(panel, JButton.class, "WelcomeContinue");
		JButton account = find(panel, JButton.class, "WelcomeAccountButton");

		onEdt(() -> { continuing.doClick(); return null; });
		// the server can't be reached: the connection never starts
		onEdt(() -> { panel.updateConnectionStatus(status(ConnectionStatus.INITIALIZING, null), null); return null; });
		onEdt(() -> { panel.updateConnectionStatus(status(ConnectionStatus.NOT_CONNECTED, null), null); return null; });
		assertEquals(WelcomePanel.OFFLINE_SIGN_IN, account.getText());
		assertTrue(isOnShownCard(account), "the account card, not the two choices again");
		assertFalse(isOnShownCard(find(panel, JButton.class, "WelcomeLogIn")));
	}

	// a component is on the card shown if it and every parent up to the panel is visible
	private static boolean isOnShownCard(Component component) {
		for (Component c = component; c != null && !(c instanceof WelcomePanel); c = c.getParent()) {
			if (!c.isVisible()) return false;
		}
		return true;
	}
}
