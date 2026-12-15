package cbit.vcell.client.desktop;

import org.vcell.api.server.ConnectionStatus;

import javax.swing.*;

/** The status bar's connection to the VCell server: NOT CONNECTED, CONNECTED (who), INITIALIZING..., DISCONNECTED. */
@SuppressWarnings("serial")
public class ConnectionBar extends JProgressBar {

	public ConnectionBar() {
		this.setName("JProgressBarConnection");
		this.setString("NOT CONNECTED");
		this.setStringPainted(true);
		// a progress bar only repaints when its text changes; re-measure it, or a longer status (the user name, once
		// connected) is cut off until something else lays the status bar out again
		this.addPropertyChangeListener("string", e -> this.revalidate());
	}

	/**
	 * Shows the connection's state: connected, who is signed in ("not signed in" without one), with the bar full; the
	 * server and user in its tooltip.
	 */
	public void showStatus(ConnectionStatus status, boolean signedIn) {
		int state = null == status ? ConnectionStatus.NOT_CONNECTED : status.getStatus();
		String who = ConnectionStatus.CONNECTED == state && !signedIn ? "not signed in" : null == status ? null : status.getUserName();
		this.setString(switch (state) {
			case ConnectionStatus.CONNECTED -> "CONNECTED (" + who + ")";
			case ConnectionStatus.INITIALIZING -> "INITIALIZING...";
			case ConnectionStatus.DISCONNECTED -> "DISCONNECTED";
			default -> "NOT CONNECTED";
		});
		this.setValue(ConnectionStatus.CONNECTED == state ? 100 : 0);
		this.setToolTipText(ConnectionStatus.NOT_CONNECTED == state || null == status ? ""
				: "Server: " + status.getApihost() + ":" + status.getApiport() + " User: " + who);
	}

	/** While a reconnection counts down. */
	public void showReconnectCountdown(long seconds) {
		if (0 < seconds) this.setString("RECONNECT in " + seconds + " s");
	}
}
