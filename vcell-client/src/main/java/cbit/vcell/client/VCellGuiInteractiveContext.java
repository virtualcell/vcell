package cbit.vcell.client;

import java.awt.BorderLayout;

import javax.swing.JDialog;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JTextField;

import org.vcell.client.logicalwindow.LWNamespace;
import org.vcell.client.logicalwindow.LWTitledOptionPaneDialog;
import org.vcell.util.gui.DialogUtils;
import org.vcell.util.gui.MessagePanelFactory;
import org.vcell.util.gui.VCSwingFunction;

import com.centerkey.utils.BareBonesBrowserLaunch;

import cbit.vcell.client.server.InteractiveClientServerContext;

public class VCellGuiInteractiveContext implements InteractiveClientServerContext {
	private org.vcell.client.logicalwindow.LWModelessWarning cantConnectWarning = null;
	private final cbit.vcell.client.TopLevelWindowManager topLevelWindowManager;
	
	public VCellGuiInteractiveContext(cbit.vcell.client.TopLevelWindowManager topLevelWindowManager) {
		this.topLevelWindowManager = topLevelWindowManager;
	}
	
	

	@Override
	public void showErrorDialog(String errorMessage) {
		// route through DialogUtils so the dialog is owned by the logical window (see showConnectWarning
		// below, which already does this) instead of a throw-away always-on-top JDialog.
		DialogUtils.showErrorDialog(topLevelWindowManager.getComponent(), errorMessage);
	}

	@Override
	public void showWarningDialog(String warningMessage) {
		DialogUtils.showWarningDialog(topLevelWindowManager.getComponent(), warningMessage);
	}

	/**
	 * The must-update dialog (migration plan D-16, decision C). An installed VCell updates itself with one button; a
	 * source build has no updater, so it gets the download URL, to copy or to open in the browser. Blocks until closed.
	 */
	@Override
	public void showMustUpdateDialog(String message, String downloadUrl) {
		VCSwingFunction.executeAsRuntimeException(() -> {
			boolean installed = InstallerUpdate.isInstalled();
			JPanel panel = new JPanel(new BorderLayout(0, 8));
			panel.add(MessagePanelFactory.createSimple(message + "\n\n" + (installed
					? "To update, VCell closes, asking to save your changes, and the installer opens."
					: "Download the current version from:")), BorderLayout.CENTER);
			if (!installed) {
				JTextField url = new JTextField(downloadUrl);
				url.setName("MustUpdateDownloadUrl");
				url.setEditable(false);
				panel.add(url, BorderLayout.SOUTH);
			}
			String update = "Update Now...";
			String open = "Open Download Page";
			String close = "Close";
			JOptionPane pane = new JOptionPane(panel, JOptionPane.ERROR_MESSAGE, JOptionPane.DEFAULT_OPTION, null,
					new Object[]{installed ? update : open, close}, installed ? update : open);
			JDialog dialog = new LWTitledOptionPaneDialog(LWNamespace.findLWOwner(topLevelWindowManager.getComponent()),
					"Update VCell", pane);
			dialog.setResizable(true);
			try {
				dialog.setVisible(true);
				if (update.equals(pane.getValue())) {
					InstallerUpdate.updateNow((ClientRequestManager) topLevelWindowManager.getRequestManager(), downloadUrl);
				} else if (open.equals(pane.getValue())) {
					BareBonesBrowserLaunch.openURL(downloadUrl);
				}
			} finally {
				dialog.dispose();
			}
		});
	}

	@Override
	public void clearConnectWarning() {
		if (cantConnectWarning != null) { //clear warning message if it is up
			cantConnectWarning.dispose();
			cantConnectWarning = null;
		}
	}

	@Override
	public void showConnectWarning(String message) {
		org.vcell.client.logicalwindow.LWContainerHandle lwParent = org.vcell.client.logicalwindow.LWNamespace.findLWOwner(topLevelWindowManager.getComponent());
		if (cantConnectWarning == null) {
			cantConnectWarning = new org.vcell.client.logicalwindow.LWModelessWarning(lwParent,message);
		}
		else {
			cantConnectWarning.setMessage(message);
		}
		cantConnectWarning.setVisible(true);
	}
	
}