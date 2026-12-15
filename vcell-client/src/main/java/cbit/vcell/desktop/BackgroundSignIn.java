package cbit.vcell.desktop;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

import javax.swing.SwingUtilities;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.vcell.util.UserCancelException;

/**
 * A browser sign-in whose wait for the browser runs on a thread of its own, not on the task dispatcher: VCell signing
 * the user in again as it starts. While the browser is open nothing waits behind the sign-in
 * ({@code ClientTaskDispatcher.isBusy()} stays false, so a results viewer, say, sets up at once). It shows no window of
 * its own (the browser comes back within moments as a rule, too soon for a notice to be read): the welcome window,
 * following {@link #addWaitingListener}, offers to cancel it where it offers to sign in. If it comes back signed in,
 * the rest of the sign-in (finding the VCell identity, connecting) goes on as before; cancelled from anywhere (the user
 * signing in or up again, logging out, working offline), the wait ends quietly, with no dialog.
 */
public final class BackgroundSignIn {
	private static final Logger lg = LogManager.getLogger(BackgroundSignIn.class);

	/** The browser sign-in: the wait for the browser, and a way to cancel it from another thread. */
	public interface BrowserWait {
		/** Returns once the browser came back signed in; throws {@link UserCancelException} if cancelled. */
		void await() throws Exception;

		/** Ends {@link #await()} at once with a {@link UserCancelException}. */
		void cancel();
	}

	/** The sign-in waiting for the browser now, if one is. */
	private static final AtomicReference<BackgroundSignIn> waiting = new AtomicReference<>();
	private static final List<Consumer<BackgroundSignIn>> waitingListeners = new CopyOnWriteArrayList<>();

	/**
	 * Hears, on the event thread, each sign-in as it starts waiting for the browser, and {@code null} once it stops
	 * (signed in, continued without, cancelled or failed).
	 */
	public static void addWaitingListener(Consumer<BackgroundSignIn> listener) {
		BackgroundSignIn.waitingListeners.add(listener);
	}

	public static void removeWaitingListener(Consumer<BackgroundSignIn> listener) {
		BackgroundSignIn.waitingListeners.remove(listener);
	}

	// the listeners there are now, not those added before the event thread gets to it: one added meanwhile hears only
	// what happens after it was added
	private static void tellWaitingListeners(BackgroundSignIn signIn) {
		List<Consumer<BackgroundSignIn>> listeners = List.copyOf(BackgroundSignIn.waitingListeners);
		SwingUtilities.invokeLater(() -> {
			for (Consumer<BackgroundSignIn> listener : listeners) listener.accept(signIn);
		});
	}

	private final BrowserWait browserWait;
	private final Runnable whenSignedIn;
	private final Runnable withoutSigningIn;
	private final Consumer<Throwable> whenFailed;
	/** Set once the sign-in has ended one way or another: signed in, continued without, cancelled, failed. */
	private final AtomicBoolean ended = new AtomicBoolean(false);
	private final Thread thread;

	/**
	 * @param browserWait      the wait for the browser
	 * @param whenSignedIn     the rest of the sign-in, once the browser came back signed in (called on the waiting thread)
	 * @param withoutSigningIn connects without signing in, as the user chose (called on the event thread)
	 * @param whenFailed       reports a sign-in that failed, other than by being cancelled (called on the waiting thread)
	 */
	public BackgroundSignIn(BrowserWait browserWait, Runnable whenSignedIn, Runnable withoutSigningIn, Consumer<Throwable> whenFailed) {
		this.browserWait = browserWait;
		this.whenSignedIn = whenSignedIn;
		this.withoutSigningIn = withoutSigningIn;
		this.whenFailed = whenFailed;
		this.thread = new Thread(this::waitForTheBrowser, "Sign in (waiting for the browser)");
		this.thread.setDaemon(true);
	}

	/** Starts waiting for the browser. */
	public void start() {
		BackgroundSignIn.waiting.set(this);
		BackgroundSignIn.tellWaitingListeners(this);
		this.thread.start();
	}

	// no longer waiting: the listeners hear it once
	private void stopWaiting() {
		if (BackgroundSignIn.waiting.compareAndSet(this, null)) BackgroundSignIn.tellWaitingListeners(null);
	}

	/**
	 * Continues without signing in: the wait for the browser is cancelled, and VCell connects without signing in.
	 * Nothing, if the sign-in has already ended.
	 */
	public void continueWithoutSigningIn() {
		if (!this.ended.compareAndSet(false, true)) return;
		this.browserWait.cancel();
		this.stopWaiting();
		this.withoutSigningIn.run();
	}

	/** Whether the sign-in is still waiting for the browser. */
	public boolean isWaiting() {
		return !this.ended.get();
	}

	/** Waits until the thread waiting for the browser has ended (tests); true if it has. */
	public boolean awaitEnd(long timeout, TimeUnit unit) throws InterruptedException {
		this.thread.join(unit.toMillis(timeout));
		return !this.thread.isAlive();
	}

	private void waitForTheBrowser() {
		try {
			this.browserWait.await();
			if (!this.ended.compareAndSet(false, true)) return; // the user continued without signing in meanwhile
			this.whenSignedIn.run();
		} catch (UserCancelException e) {
			// cancelled: the user chose something else, which does what comes next itself
			this.ended.set(true);
			lg.info("The browser sign-in was cancelled");
		} catch (Throwable e) {
			if (!this.ended.compareAndSet(false, true)) return;
			lg.error("The browser sign-in failed", e);
			this.whenFailed.accept(e);
		} finally {
			this.stopWaiting();
		}
	}
}
