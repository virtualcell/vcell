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

	private final BiConsumer<Component, String> originalPrompt = SignInGate.prompt;
	private final List<String> prompts = new ArrayList<>();

	@AfterEach
	public void restorePrompt() {
		SignInGate.prompt = this.originalPrompt;
	}

	private void recordPrompts() {
		SignInGate.prompt = (parent, message) -> this.prompts.add(message);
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
		IllegalArgumentException refused = assertThrows(IllegalArgumentException.class, () -> new NewName().run(notSignedIn));
		assertEquals(SignInRequired.SAVE, refused.getMessage());

		// the control: signed in, the task goes past the gate (to the document, which this stub refuses to give)
		Hashtable<String, Object> signedIn = new Hashtable<>();
		signedIn.put(CommonTask.DOCUMENT_WINDOW_MANAGER.name, new Window(ME, true));
		assertThrows(PastTheGate.class, () -> new NewName().run(signedIn));
	}

	/** No gate reads a user's name, or shows the guest message, any more: each reads the session's signed-in state. */
	@Test
	public void noGateReadsTheGuestName() throws IOException {
		Path main = Path.of("src", "main", "java");
		List<String> offenders = new ArrayList<>();
		try (Stream<Path> files = Files.walk(main)) {
			for (Path file : files.filter(f -> f.toString().endsWith(".java")).toList()) {
				String source = Files.readString(file);
				if (source.contains("createGuestErrorMessage")) offenders.add(file + ": createGuestErrorMessage");
			}
		}
		for (String gateFile : List.of("cbit/vcell/client/task/NewName.java", "cbit/vcell/client/desktop/simulation/SimulationListPanel.java",
				"cbit/vcell/desktop/DatabaseModelsPanel.java", "cbit/vcell/desktop/ModelExplorerTree.java", "cbit/vcell/desktop/BioModelLoader.java",
				"cbit/vcell/client/desktop/WelcomePanel.java")) {
			if (Files.readString(main.resolve(gateFile)).contains("isGuest")) offenders.add(gateFile + ": isGuest");
		}
		assertEquals(List.of(), offenders);
	}

	/** Thrown by the stub window when a task asks for its document: the task got past the sign-in gate. */
	private static final class PastTheGate extends RuntimeException {
	}

	/** A document window whose session is, or is not, signed in. */
	private static final class Window extends DocumentWindowManager {
		Window(User user, boolean signedIn) {
			super(new JPanel(), SignInGateTest.requestManager(user, signedIn), null);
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
