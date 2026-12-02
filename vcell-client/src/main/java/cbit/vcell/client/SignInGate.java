package cbit.vcell.client;

import java.awt.Component;
import java.util.function.BiConsumer;

import org.vcell.util.gui.DialogUtils;

/**
 * The gate on every desktop action that needs a login (docs/api-v2-anonymous-access-design.md §4.5): it reads whether
 * the session is signed in ({@link DocumentWindowManager#isSignedIn()}), never a user name, and refuses before any
 * request is made, telling the user what signing in would allow ({@link cbit.vcell.client.server.SignInRequired}).
 */
public final class SignInGate {

	/** Tells the user that the action needs a sign-in; tests replace it to record the prompts. */
	static BiConsumer<Component, String> prompt = DialogUtils::showErrorDialog;

	private SignInGate() {
	}

	/**
	 * True if a VCell user is signed in to {@code documentWindowManager}'s session; otherwise tells the user
	 * {@code message} and returns false, so the caller stops before asking the server.
	 */
	public static boolean signedIn(DocumentWindowManager documentWindowManager, String message) {
		if (documentWindowManager.isSignedIn()) {
			return true;
		}
		prompt.accept(documentWindowManager.getComponent(), message);
		return false;
	}
}
