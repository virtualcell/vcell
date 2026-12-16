package cbit.vcell.client.desktop;

import org.vcell.util.gui.DialogUtils;

import javax.swing.*;
import java.awt.*;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.function.Consumer;

/**
 * VCell's administrators' notice (a change to signing in, a workshop, planned downtime): a page on vcell.org that is up
 * only while there is something to say. While it is up, it is a warning among the {@link Notices}, titled as the page
 * is, that opens the page in the browser.
 */
public final class AdminNotice {
	private static final String NOTIFICATIONS_URL = "https://vcell.org/webstart/VCell_alert/VCell_Alert.html";
	private static final String DEFAULT_TITLE = "Administrator Notification";
	/** Connect and read timeout of both requests: {@link #check} runs on the shared SwingWorker pool at each window open. */
	private static final int TIMEOUT_MS = 5000;
	/** The administrators' notice: its key in {@link Notices}. */
	public static final String KEY = "admin-notice";

	private AdminNotice() {}

	/**
	 * Looks for the notice, away from the event thread: posts it while the page is up, withdraws it once it is not.
	 * Each window that opens checks again, so a notice put up during a long session still shows.
	 */
	public static void check() {
		AdminNotice.lookUp(title -> {
			if (null == title) {
				Notices.withdraw(KEY);
				return;
			}
			Notices.post(new Notice(KEY, Notice.Level.WARNING, title,
					"A notice from VCell's administrators, such as a change to signing in, a workshop or planned downtime of the VCell servers.",
					"Open the notice", AdminNotice::openNotice, null));
		});
	}

	// opens the notice page in the browser, any failure told over the window in front
	private static void openNotice() {
		Window requester = KeyboardFocusManager.getCurrentKeyboardFocusManager().getActiveWindow();
		DialogUtils.browserLauncher(requester, NOTIFICATIONS_URL,
				"Please visit '" + NOTIFICATIONS_URL + "' for server administrator notifications.");
	}

	/**
	 * Looks for the administrators' notice away from the event thread, then tells {@code whenLookedUp}, on the event
	 * thread, its page's title if one is up ("Administrator Notification" if the page has none), or null if none is.
	 */
	private static void lookUp(Consumer<String> whenLookedUp) {
		new SwingWorker<String, Void>() {
			@Override
			protected String doInBackground() {
				try {
					HttpURLConnection connection = (HttpURLConnection) new URL(NOTIFICATIONS_URL).openConnection();
					connection.setRequestMethod("HEAD");
					connection.setConnectTimeout(TIMEOUT_MS);
					connection.setReadTimeout(TIMEOUT_MS);
					connection.connect();
					if (HttpURLConnection.HTTP_OK != connection.getResponseCode()) return null;
				} catch (IOException e) {
					return null;
				}
				String fetched = AdminNotice.fetchTitle();
				return null == fetched || fetched.isEmpty() ? DEFAULT_TITLE : fetched;
			}

			@Override
			protected void done() {
				String title;
				try {
					title = this.get();
				} catch (Exception e) {
					title = null;
				}
				whenLookedUp.accept(title);
			}
		}.execute();
	}

	/** Opens the administrators' notice in the browser. */
	public static void openNotice(Component requester) {
		DialogUtils.browserLauncher(requester, NOTIFICATIONS_URL,
				"Please visit '" + NOTIFICATIONS_URL + "' for server administrator notifications.");
	}

	// the notice page's title, or null (away from the event thread)
	private static String fetchTitle() {
		try {
			HttpURLConnection connection = (HttpURLConnection) new URL(NOTIFICATIONS_URL).openConnection();
			connection.setRequestMethod("GET"); // the body, for its title
			connection.setConnectTimeout(TIMEOUT_MS);
			connection.setReadTimeout(TIMEOUT_MS);
			try (BufferedReader reader = new BufferedReader(new InputStreamReader(connection.getInputStream()))) {
				StringBuilder html = new StringBuilder();
				String line;
				while (null != (line = reader.readLine())) html.append(line);
				return AdminNotice.extractTitle(html.toString());
			}
		} catch (Exception ignored) {
			return null; // the default title
		}
	}

	private static String extractTitle(String html) {
		if (null == html) return null;
		String lower = html.toLowerCase();
		int start = lower.indexOf("<title>");
		int end = lower.indexOf("</title>");
		if (-1 == start || -1 == end || end <= start) return null;
		return html.substring(start + "<title>".length(), end).trim();
	}
}
