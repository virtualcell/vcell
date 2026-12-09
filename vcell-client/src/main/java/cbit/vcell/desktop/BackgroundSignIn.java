package cbit.vcell.desktop;

import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.EventQueue;
import java.awt.FlowLayout;
import java.awt.Window;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

import javax.swing.BorderFactory;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import javax.swing.WindowConstants;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.vcell.util.UserCancelException;

/**
 * A browser sign-in whose wait for the browser runs on a thread of its own, not on the task dispatcher: VCell signing
 * the user in again as it starts. While the browser is open nothing waits behind the sign-in
 * ({@code ClientTaskDispatcher.isBusy()} stays false, so a results viewer, say, sets up at once), and a small non-modal
 * notice says what VCell is waiting for, offering to continue without signing in, which cancels the wait. If the
 * browser comes back signed in, the rest of the sign-in (finding the VCell identity, connecting) goes on as before;
 * cancelled from anywhere (the notice, or the user signing in or up again, logging out, working offline), the wait ends
 * quietly, with no dialog.
 */
public final class BackgroundSignIn {
	private static final Logger lg = LogManager.getLogger(BackgroundSignIn.class);

	/** The notice's and its button's names, for the debug bridge and tests. */
	public static final String NOTICE_NAME = "SignInWaitNotice", CONTINUE_BUTTON_NAME = "SignInWaitContinue";

	/** The browser sign-in: the wait for the browser, and a way to cancel it from another thread. */
	public interface BrowserWait {
		/** Returns once the browser came back signed in; throws {@link UserCancelException} if cancelled. */
		void await() throws Exception;

		/** Ends {@link #await()} at once with a {@link UserCancelException}. */
		void cancel();
	}

	private final BrowserWait browserWait;
	private final Runnable whenSignedIn;
	private final Runnable withoutSigningIn;
	private final Consumer<Throwable> whenFailed;
	/** Set once the sign-in has ended one way or another: signed in, continued without, cancelled, failed. */
	private final AtomicBoolean ended = new AtomicBoolean(false);
	private final Thread thread;
	private volatile JDialog notice = null;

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

	/** Starts waiting for the browser, with the notice (owned by {@code owner}'s window) if {@code showNotice}. */
	public void start(Component owner, boolean showNotice) {
		if (showNotice) {
			Runnable show = () -> {
				if (!this.ended.get()) this.notice = BackgroundSignIn.createNotice(owner, this::continueWithoutSigningIn);
			};
			if (EventQueue.isDispatchThread()) show.run();
			else SwingUtilities.invokeLater(show);
		}
		this.thread.start();
	}

	/**
	 * The user chose to continue without signing in (the notice's button, or closing it): the wait for the browser is
	 * cancelled, and VCell connects without signing in. Nothing, if the sign-in has already ended.
	 */
	public void continueWithoutSigningIn() {
		if (!this.ended.compareAndSet(false, true)) return;
		this.browserWait.cancel();
		this.closeNotice();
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

	/** The notice, while it shows (tests). */
	JDialog getNotice() {
		return this.notice;
	}

	private void waitForTheBrowser() {
		try {
			this.browserWait.await();
			if (!this.ended.compareAndSet(false, true)) return; // the user continued without signing in meanwhile
			this.closeNotice();
			this.whenSignedIn.run();
		} catch (UserCancelException e) {
			// cancelled: the user chose something else, which does what comes next itself
			this.ended.set(true);
			this.closeNotice();
			lg.info("The browser sign-in was cancelled");
		} catch (Throwable e) {
			if (!this.ended.compareAndSet(false, true)) return;
			this.closeNotice();
			lg.error("The browser sign-in failed", e);
			this.whenFailed.accept(e);
		}
	}

	private void closeNotice() {
		SwingUtilities.invokeLater(() -> {
			JDialog showing = this.notice;
			this.notice = null;
			if (showing != null) showing.dispose();
		});
	}

	private static JDialog createNotice(Component owner, Runnable continueWithoutSigningIn) {
		Window ownerWindow = owner == null ? null : owner instanceof Window w ? w : SwingUtilities.getWindowAncestor(owner);
		JDialog notice = new JDialog(ownerWindow, "Signing in to VCell");
		notice.setName(NOTICE_NAME);
		notice.setModal(false);
		notice.setAutoRequestFocus(false); // a notice: it doesn't take the keyboard from the window the user is in
		JPanel message = new JPanel();
		message.setLayout(new BoxLayout(message, BoxLayout.Y_AXIS));
		message.add(new JLabel("Waiting for you to sign in, in your browser."));
		message.add(new JLabel("Without signing in, you can browse and open public models now, and sign in later."));
		JButton continueButton = new JButton(ClientLogin.CONTINUE);
		continueButton.setName(CONTINUE_BUTTON_NAME);
		continueButton.addActionListener(e -> continueWithoutSigningIn.run());
		JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 0, 0));
		buttons.add(continueButton);
		JPanel content = new JPanel(new BorderLayout(0, 12));
		content.setBorder(BorderFactory.createEmptyBorder(12, 16, 12, 16));
		content.add(message, BorderLayout.CENTER);
		content.add(buttons, BorderLayout.SOUTH);
		notice.setContentPane(content);
		// closing the notice continues without signing in, as closing the sign-in dialog does
		notice.setDefaultCloseOperation(WindowConstants.DO_NOTHING_ON_CLOSE);
		notice.addWindowListener(new WindowAdapter() {
			@Override
			public void windowClosing(WindowEvent e) {
				continueWithoutSigningIn.run();
			}
		});
		notice.pack();
		notice.setLocationRelativeTo(ownerWindow);
		notice.setVisible(true);
		return notice;
	}
}
