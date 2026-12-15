package cbit.vcell.desktop;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Hashtable;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.Isolated;
import org.vcell.api.client.VCellApiClient;
import org.vcell.api.utils.Auth0ConnectionUtils;
import org.vcell.util.UserCancelException;

import cbit.vcell.client.server.ClientServerInfo;
import cbit.vcell.client.task.AsynchClientTask;
import cbit.vcell.client.task.ClientTaskDispatcher;

/**
 * VCell's start, signing in again through the browser: the wait for the browser holds no dispatch, so
 * {@link ClientTaskDispatcher#isBusy()} is false while the browser is open (a results viewer, which defers its set-up
 * while the dispatcher is busy, sets up at once). Continuing without signing in cancels the wait, which ends quietly,
 * and connects without signing in; a browser coming back signed in goes on to the rest of the sign-in.
 * <p>
 * Isolated: {@link ClientTaskDispatcher#isBusy()} is global, so no other test may dispatch meanwhile.
 */
@Tag("Fast")
@Isolated
public class BackgroundSignInTest {

	private final List<String> happened = new CopyOnWriteArrayList<>();

	/** A browser left open: it comes back only when told to, and a cancel ends the wait. */
	private final class OpenBrowser implements BackgroundSignIn.BrowserWait {
		final CountDownLatch waiting = new CountDownLatch(1);
		final CountDownLatch ended = new CountDownLatch(1);
		volatile boolean cancelled = false;
		volatile RuntimeException failure = null;

		@Override
		public void await() throws Exception {
			this.waiting.countDown();
			// never longer than the test: a wait that holds the dispatcher must not hang the build
			this.ended.await(20, TimeUnit.SECONDS);
			if (this.cancelled) throw UserCancelException.CANCEL_GENERIC;
			if (this.failure != null) throw this.failure;
		}

		@Override
		public void cancel() {
			BackgroundSignInTest.this.happened.add("cancelled");
			this.cancelled = true;
			this.ended.countDown();
		}

		void comeBackSignedIn() {
			this.ended.countDown();
		}
	}

	private BackgroundSignIn backgroundSignIn(OpenBrowser browser) {
		return new BackgroundSignIn(browser, () -> this.happened.add("signed in"),
				() -> this.happened.add("connected without signing in"), failure -> this.happened.add("failed: " + failure.getMessage()));
	}

	private static void await(BooleanSupplier condition, String what) throws InterruptedException {
		long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
		while (!condition.getAsBoolean()) {
			if (System.nanoTime() > deadline) throw new AssertionError("timed out waiting until " + what);
			Thread.sleep(20);
		}
	}

	/** VCell's start, from the step that chooses how to connect: as VCellClient.startClient dispatches it. */
	private static Hashtable<String, Object> dispatchStart(boolean notSignedIn, AsynchClientTask signInInBackground) throws Exception {
		Hashtable<String, Object> hash = new Hashtable<>();
		hash.put("login", true);
		hash.put(ClientLogin.NOT_SIGNED_IN, notSignedIn);
		// no server is asked: the sign-in and connection steps after the background sign-in do nothing
		Auth0ConnectionUtils auth0 = new Auth0ConnectionUtils(new VCellApiClient("localhost", 1, "/api/v0", true, false, false));
		ClientServerInfo clientServerInfo = ClientServerInfo.createRemoteServerInfo("localhost", 1, "/api/v0", null);
		ClientTaskDispatcher.dispatch(null, hash, new AsynchClientTask[] { signInInBackground,
				ClientLogin.loginWithAuth0(auth0), ClientLogin.connectToServer(auth0, clientServerInfo) });
		return hash;
	}

	@Test
	public void theWaitForTheBrowserHoldsNoDispatchAndContinuingCancelsIt() throws Exception {
		OpenBrowser browser = new OpenBrowser();
		Hashtable<String, Object> hash = dispatchStart(false, ClientLogin.signInInBackground(requester -> this.backgroundSignIn(browser)));

		assertTrue(browser.waiting.await(10, TimeUnit.SECONDS), "the browser sign-in started");
		await(() -> !ClientTaskDispatcher.isBusy(), "the dispatch has finished");
		BackgroundSignIn signIn = (BackgroundSignIn) hash.get(ClientLogin.BACKGROUND_SIGN_IN);
		assertTrue(signIn.isWaiting(), "still waiting for the browser");
		assertEquals(1, browser.ended.getCount(), "the browser has not come back");
		assertFalse(ClientTaskDispatcher.isBusy(), "nothing waits behind the browser");
		assertEquals(false, hash.get("login"), "the dispatch's own sign-in steps were skipped");
		assertFalse(hash.containsKey(ClientTaskDispatcher.TASK_ABORTED_BY_ERROR));

		signIn.continueWithoutSigningIn();

		assertTrue(signIn.awaitEnd(5, TimeUnit.SECONDS), "the wait for the browser ended");
		assertFalse(signIn.isWaiting());
		assertEquals(List.of("cancelled", "connected without signing in"), this.happened, "quietly: no sign-in, no failure");
		signIn.continueWithoutSigningIn();   // again: the sign-in has ended, nothing more happens
		assertEquals(2, this.happened.size());
	}

	@Test
	public void theBrowserComingBackGoesOnWithTheSignIn() throws Exception {
		OpenBrowser browser = new OpenBrowser();
		Hashtable<String, Object> hash = dispatchStart(false, ClientLogin.signInInBackground(requester -> this.backgroundSignIn(browser)));
		assertTrue(browser.waiting.await(10, TimeUnit.SECONDS));
		BackgroundSignIn signIn = (BackgroundSignIn) hash.get(ClientLogin.BACKGROUND_SIGN_IN);

		browser.comeBackSignedIn();

		assertTrue(signIn.awaitEnd(5, TimeUnit.SECONDS));
		assertEquals(List.of("signed in"), this.happened);
		signIn.continueWithoutSigningIn();   // too late to continue without: the sign-in has ended
		assertEquals(List.of("signed in"), this.happened);
	}

	@Test
	public void theWelcomeWindowHearsTheWaitStartAndStop() throws Exception {
		// what another test's sign-in said as it ended, still on its way to the event thread, is not heard
		List<Object> heard = new java.util.concurrent.CopyOnWriteArrayList<>();
		java.util.function.Consumer<BackgroundSignIn> listener = heard::add;
		BackgroundSignIn.addWaitingListener(listener);
		try {
			OpenBrowser browser = new OpenBrowser();
			BackgroundSignIn signIn = this.backgroundSignIn(browser);
			signIn.start();
			assertTrue(browser.waiting.await(10, TimeUnit.SECONDS));
			javax.swing.SwingUtilities.invokeAndWait(() -> { });
			assertEquals(java.util.Collections.singletonList(signIn), heard, "waiting: its Cancel shows");
			signIn.continueWithoutSigningIn();
			assertTrue(signIn.awaitEnd(5, TimeUnit.SECONDS));
			javax.swing.SwingUtilities.invokeAndWait(() -> { });
			assertEquals(java.util.Arrays.asList(signIn, null), heard, "stopped once, though both the button and the thread end it");
		} finally {
			BackgroundSignIn.removeWaitingListener(listener);
		}
	}

	@Test
	public void cancelledFromElsewhereTheWaitEndsQuietly() throws Exception {
		// the user signed in again, or logged out: that cancels the browser sign-in (cancelPendingSignIn), and does
		// what comes next itself
		OpenBrowser browser = new OpenBrowser();
		BackgroundSignIn signIn = this.backgroundSignIn(browser);
		signIn.start();
		assertTrue(browser.waiting.await(10, TimeUnit.SECONDS));

		browser.cancel();

		assertTrue(signIn.awaitEnd(5, TimeUnit.SECONDS));
		assertFalse(signIn.isWaiting());
		assertEquals(List.of("cancelled"), this.happened, "no connection, no failure reported");
	}

	@Test
	public void aFailedSignInIsReported() throws Exception {
		OpenBrowser browser = new OpenBrowser();
		BackgroundSignIn signIn = this.backgroundSignIn(browser);
		signIn.start();
		assertTrue(browser.waiting.await(10, TimeUnit.SECONDS));

		browser.failure = new IllegalStateException("no callback port");
		browser.comeBackSignedIn();

		assertTrue(signIn.awaitEnd(5, TimeUnit.SECONDS));
		assertEquals(List.of("failed: no callback port"), this.happened);
	}

	@Test
	public void notSigningInStartsNoBrowserSignIn() throws Exception {
		Hashtable<String, Object> hash = new Hashtable<>();
		hash.put("login", true);
		hash.put(ClientLogin.NOT_SIGNED_IN, true);
		// only the background step: connecting without signing in is left to the steps after it, as before
		ClientTaskDispatcher.dispatch(null, hash, new AsynchClientTask[] { ClientLogin.signInInBackground(requester -> {
			throw new AssertionError("no browser sign-in");
		}) });
		await(() -> !ClientTaskDispatcher.isBusy(), "the dispatch has finished");
		assertNull(hash.get(ClientLogin.BACKGROUND_SIGN_IN));
		assertEquals(true, hash.get("login"), "the steps after it still connect");
		assertFalse(hash.containsKey(ClientTaskDispatcher.TASK_ABORTED_BY_ERROR));
	}
}
