package cbit.vcell.client.desktop;

import org.vcell.api.server.ConnectionStatus;

import javax.swing.*;

/**
 * The welcome window's connection, as it greets its user: "Welcome, name" signed in, "Not signed in" connected without,
 * and otherwise "Connecting...", "Disconnected", or "Offline" ("Working offline" if chosen); the server in its tooltip.
 * A model window shows the same connection as a status bar ({@link ConnectionBar}).
 */
@SuppressWarnings("serial")
public class ConnectionGreeting extends JLabel {

	public ConnectionGreeting() {
		this.setName("WelcomeGreeting");
		this.setHorizontalAlignment(SwingConstants.TRAILING);
		this.showGreeting(null, false, false);
	}

	public void showGreeting(ConnectionStatus status, boolean signedIn, boolean offlineChosen) {
		int state = null == status ? ConnectionStatus.NOT_CONNECTED : status.getStatus();
		this.setText(switch (state) {
			case ConnectionStatus.CONNECTED -> signedIn ? "Welcome, " + status.getUserName() : "Not signed in";
			case ConnectionStatus.INITIALIZING -> "Connecting...";
			case ConnectionStatus.DISCONNECTED -> "Disconnected";
			default -> offlineChosen ? "Working offline" : "Offline";
		});
		this.setToolTipText(ConnectionStatus.NOT_CONNECTED == state || null == status ? null
				: "Server: " + status.getApihost() + ":" + status.getApiport());
	}
}
