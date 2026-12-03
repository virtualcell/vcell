package cbit.vcell.client;

import java.util.function.BiConsumer;

import org.vcell.util.gui.DialogUtils;
import org.vcell.util.gui.DialogUtils.ErrorAction;

import cbit.vcell.client.server.SignInRequiredException;

/**
 * The gate on every desktop action that needs a login (docs/api-v2-anonymous-access-design.md §4.5): it reads whether
 * the session is signed in ({@link DocumentWindowManager#isSignedIn()}), never a user name, and refuses before any
 * request is made, telling the user what signing in would allow ({@link cbit.vcell.client.server.SignInRequired}),
 * with a <b>Sign in</b> button (§4.3) that keeps the open models (AA-11).
 */
public final class SignInGate {

	/** What the Sign in button says beside it (§4.4). */
	public static final String KEEPS_OPEN_MODELS = "Signing in keeps your open models.";

	/** Starts a sign-in that keeps the open windows; set by the request manager. */
	private static volatile Runnable signIn = null;

	/** Tells the user that the action needs a sign-in; tests replace it to record the prompts. */
	static BiConsumer<DocumentWindowManager, String> prompt = (window, message) ->
			DialogUtils.showErrorDialog(window.getComponent(), message, null, null, SignInGate.signInAction());

	private SignInGate() {
	}

	/**
	 * True if a VCell user is signed in to {@code documentWindowManager}'s session; otherwise tells the user
	 * {@code message}, with a Sign in button, and returns false, so the caller stops before asking the server.
	 */
	public static boolean signedIn(DocumentWindowManager documentWindowManager, String message) {
		if (documentWindowManager.isSignedIn()) {
			return true;
		}
		prompt.accept(documentWindowManager, message);
		return false;
	}

	/** How the Sign in button signs in (the request manager's sign-in, which keeps the open windows). */
	public static void setSignIn(Runnable signIn) {
		SignInGate.signIn = signIn;
	}

	/** The Sign in button for a dialog, or null before the request manager has set how to sign in. */
	public static ErrorAction signInAction() {
		Runnable r = signIn;
		return r == null ? null : new ErrorAction(KEEPS_OPEN_MODELS, "Sign in", r);
	}

	/**
	 * The Sign in button for an error that is a refusal for want of a sign-in ({@link SignInRequiredException}, from
	 * the desktop's own transport, §4.2), anywhere in its causes; null for any other error.
	 */
	public static ErrorAction signInActionFor(Throwable error) {
		for (Throwable t = error; t != null; t = t.getCause() == t ? null : t.getCause()) {
			if (t instanceof SignInRequiredException) {
				return signInAction();
			}
		}
		return null;
	}
}
