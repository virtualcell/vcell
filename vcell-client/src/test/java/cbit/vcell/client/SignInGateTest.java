package cbit.vcell.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Component;
import java.io.IOException;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Hashtable;
import java.util.List;
import java.util.function.BiConsumer;
import java.util.stream.Stream;

import javax.swing.JPanel;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.vcell.api.server.ConnectionStatus;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.User;
import org.vcell.util.document.VCDocument;

import cbit.vcell.client.desktop.simulation.SimulationWindow;
import cbit.vcell.client.server.SignInRequired;
import cbit.vcell.client.task.CommonTask;
import cbit.vcell.client.task.NewName;
import cbit.vcell.clientdb.DocumentManager;
import cbit.vcell.solver.VCSimulationIdentifier;

/**
 * Every desktop action that needs a login is gated on whether the session is signed in, before any request
 * (docs/api-v2-anonymous-access-design.md §4.5, step 3): a session that is not signed in is refused and told what
 * signing in allows; a signed-in session goes on (the control). The session's state decides, never a user's name.
 */
@Tag("Fast")
public class SignInGateTest {
	private static final User ME = new User("me", new KeyValue("1"));

	private final BiConsumer<DocumentWindowManager, String> originalPrompt = SignInGate.prompt;
	private final List<String> prompts = new ArrayList<>();

	@AfterEach
	public void restorePrompt() {
		SignInGate.prompt = this.originalPrompt;
	}

	private void recordPrompts() {
		SignInGate.prompt = (window, message) -> this.prompts.add(message);
	}

	@Test
	public void notSignedInIsRefusedAndTold() {
		this.recordPrompts();
		assertFalse(SignInGate.signedIn(new Window(null, false), SignInRequired.SAVE)); // offline: no user
		assertFalse(SignInGate.signedIn(new Window(ME, false), SignInRequired.RUN_ON_SERVER)); // a user, but not signed in
		assertEquals(List.of(SignInRequired.SAVE, SignInRequired.RUN_ON_SERVER), this.prompts);
	}

	@Test
	public void signedInGoesOnWithNoPrompt() {
		this.recordPrompts();
		assertTrue(SignInGate.signedIn(new Window(ME, true), SignInRequired.SAVE));
		assertTrue(SignInGate.signedIn(new Window(ME, true), SignInRequired.RUN_ON_SERVER));
		assertEquals(List.of(), this.prompts);
	}

	@Test
	public void savingANewModelNeedsASignIn() {
		Hashtable<String, Object> notSignedIn = new Hashtable<>();
		notSignedIn.put(CommonTask.DOCUMENT_WINDOW_MANAGER.name, new Window(ME, false));
		RuntimeException refused = assertThrows(cbit.vcell.client.server.SignInRequiredException.class, () -> new NewName().run(notSignedIn));
		assertEquals(SignInRequired.SAVE, refused.getMessage());

		// the control: signed in, the task goes past the gate (to the document, which this stub refuses to give)
		Hashtable<String, Object> signedIn = new Hashtable<>();
		signedIn.put(CommonTask.DOCUMENT_WINDOW_MANAGER.name, new Window(ME, true));
		assertThrows(PastTheGate.class, () -> new NewName().run(signedIn));
	}

	/**
	 * The guest account is gone from the desktop (anonymous-access design §4.1): no code of vcell-client or
	 * vcell-apiclient names it, asks for its token, or shows its message. Each gate reads the session's signed-in state.
	 */
	@Test
	public void noDesktopCodeNamesTheGuestAccount() throws IOException {
		List<String> offenders = new ArrayList<>();
		for (Path main : List.of(Path.of("src", "main", "java"), Path.of("..", "vcell-apiclient", "src", "main", "java"))) {
			assertTrue(Files.isDirectory(main), main.toString());
			try (Stream<Path> files = Files.walk(main)) {
				for (Path file : files.filter(f -> f.toString().endsWith(".java")).toList()) {
					String source = Files.readString(file);
					for (String name : List.of("createGuestErrorMessage", "isGuest(", "VCELL_GUEST", "getGuestLegacy")) {
						if (source.contains(name)) offenders.add(file + ": " + name);
					}
				}
			}
		}
		assertEquals(List.of(), offenders);
	}

	/** A refusal for want of a sign-in offers to sign in, wherever it is shown; any other error does not (the control). */
	@Test
	public void aRefusalOffersToSignIn() {
		List<String> signIns = new ArrayList<>();
		SignInGate.setSignIn(() -> signIns.add("sign in"));
		try {
			RuntimeException wrapped = new RuntimeException("loading failed", new cbit.vcell.client.server.SignInRequiredException(SignInRequired.VIEW_RESULTS));
			org.vcell.util.gui.DialogUtils.ErrorAction action = SignInGate.signInActionFor(wrapped);
			assertEquals("Sign in", action.buttonLabel());
			assertEquals(SignInGate.KEEPS_OPEN_MODELS, action.explanation());
			action.action().run();
			assertEquals(List.of("sign in"), signIns);
			assertEquals(null, SignInGate.signInActionFor(new RuntimeException("something else")));
		} finally {
			SignInGate.setSignIn(null);
		}
	}

	/**
	 * Step 6 (AA-11): signing in from a session that is not signed in replaces the session's connection, which every
	 * window shares, so an open window stays as it is and its model becomes savable: the same window, refused before,
	 * passes the gate after. Nothing closes it.
	 */
	@Test
	public void signingInKeepsTheWindowAndMakesItsModelSavable() throws Exception {
		org.vcell.api.server.ClientServerManager session = new org.vcell.api.server.ClientServerManager(null,
				cbit.vcell.client.server.ClientServerInfo.createRemoteServerInfo("localhost", 1, "/api/v0", null), null, null);
		RequestManager requestManager = (RequestManager) Proxy.newProxyInstance(RequestManager.class.getClassLoader(), new Class<?>[] {RequestManager.class},
				(proxy, method, args) -> switch (method.getName()) {
					case "getDocumentManager" -> session.getDocumentManager();
					case "hashCode" -> System.identityHashCode(proxy);
					case "equals" -> proxy == args[0];
					default -> throw new UnsupportedOperationException(method.getName());
				});
		Window window = new Window(requestManager);
		this.recordPrompts();

		connect(session, null); // not signed in
		assertFalse(SignInGate.signedIn(window, SignInRequired.SAVE), "not signed in: Save is refused");

		connect(session, ME); // signed in, on the same session
		assertTrue(SignInGate.signedIn(window, SignInRequired.SAVE), "the same window's model is now savable");
		assertEquals(List.of(SignInRequired.SAVE), this.prompts);
	}

	/** Replaces the session's connection with one for {@code user} (null: not signed in), as connecting does. */
	private static void connect(org.vcell.api.server.ClientServerManager session, User user) throws Exception {
		cbit.vcell.server.UserMetaDbServer db = (cbit.vcell.server.UserMetaDbServer) Proxy.newProxyInstance(
				cbit.vcell.server.UserMetaDbServer.class.getClassLoader(), new Class<?>[] {cbit.vcell.server.UserMetaDbServer.class},
				(proxy, method, args) -> switch (method.getName()) {
					case "getVCInfoContainer" -> new org.vcell.util.document.VCInfoContainer(user, new cbit.image.VCImageInfo[0],
							new cbit.vcell.geometry.GeometryInfo[0], new org.vcell.util.document.MathModelInfo[0], new org.vcell.util.document.BioModelInfo[0]);
					case "getPreferences" -> new org.vcell.util.Preference[0];
					default -> null;
				});
		org.vcell.util.document.UserLoginInfo login = new org.vcell.util.document.UserLoginInfo(user == null ? null : user.getName());
		if (user != null) login.setUser(user);
		cbit.vcell.server.VCellConnection connection = (cbit.vcell.server.VCellConnection) Proxy.newProxyInstance(
				cbit.vcell.server.VCellConnection.class.getClassLoader(), new Class<?>[] {cbit.vcell.server.VCellConnection.class},
				(proxy, method, args) -> switch (method.getName()) {
					case "getUserMetaDbServer" -> db;
					case "getUserLoginInfo" -> login;
					default -> null;
				});
		cbit.vcell.client.server.InteractiveClientServerContext quiet = new cbit.vcell.client.server.InteractiveClientServerContext() {
			@Override public void showErrorDialog(String errorMessage) { }
			@Override public void showWarningDialog(String warningMessage) { }
			@Override public void clearConnectWarning() { }
			@Override public void showConnectWarning(String message) { }
		};
		java.lang.reflect.Method changeConnection = org.vcell.api.server.ClientServerManager.class.getDeclaredMethod("changeConnection",
				cbit.vcell.client.server.InteractiveClientServerContext.class, cbit.vcell.server.VCellConnection.class);
		changeConnection.setAccessible(true);
		changeConnection.invoke(session, quiet, connection);
	}

	/** Thrown by the stub window when a task asks for its document: the task got past the sign-in gate. */
	private static final class PastTheGate extends RuntimeException {
	}

	/** A document window whose session is, or is not, signed in. */
	private static final class Window extends DocumentWindowManager {
		Window(User user, boolean signedIn) {
			super(new JPanel(), SignInGateTest.requestManager(user, signedIn), null);
		}

		Window(RequestManager requestManager) {
			super(new JPanel(), requestManager, null);
		}

		@Override
		protected void setDocumentID(VCDocument vcDocument) {
		}

		@Override public void addResultsFrame(SimulationWindow simWindow) { }
		@Override public VCDocument getVCDocument() { throw new PastTheGate(); }
		@Override SimulationWindow haveSimulationWindow(VCSimulationIdentifier vcSimulationIdentifier) { return null; }
		@Override public void resetDocument(VCDocument newDocument) { }
		@Override public void updateConnectionStatus(ConnectionStatus connStatus) { }
		@Override public cbit.vcell.client.desktop.biomodel.DocumentEditor getDocumentEditor() { return null; }
		@Override public void actionPerformed(java.awt.event.ActionEvent e) { }
		@Override public void simStatusChanged(cbit.vcell.client.server.SimStatusEvent e) { }
		@Override public boolean isRecyclable() { return false; }
	}

	private static RequestManager requestManager(User user, boolean signedIn) {
		DocumentManager documentManager = (DocumentManager) Proxy.newProxyInstance(DocumentManager.class.getClassLoader(),
				new Class<?>[] {DocumentManager.class}, (proxy, method, args) -> switch (method.getName()) {
					case "getUser" -> user;
					case "isSignedIn" -> signedIn;
					case "hashCode" -> System.identityHashCode(proxy);
					case "equals" -> proxy == args[0];
					default -> throw new UnsupportedOperationException(method.getName());
				});
		return (RequestManager) Proxy.newProxyInstance(RequestManager.class.getClassLoader(), new Class<?>[] {RequestManager.class},
				(proxy, method, args) -> switch (method.getName()) {
					case "getDocumentManager" -> documentManager;
					case "hashCode" -> System.identityHashCode(proxy);
					case "equals" -> proxy == args[0];
					default -> throw new UnsupportedOperationException(method.getName());
				});
	}
}
