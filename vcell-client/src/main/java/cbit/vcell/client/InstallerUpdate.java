package cbit.vcell.client;

import java.awt.EventQueue;
import java.io.IOException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import com.centerkey.utils.BareBonesBrowserLaunch;
import com.install4j.api.launcher.ApplicationLauncher;
import com.install4j.api.launcher.Variables;
import com.install4j.api.update.ApplicationDisplayMode;
import com.install4j.api.update.UpdateChecker;
import com.install4j.api.update.UpdateDescriptorEntry;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.vcell.api.server.ClientServerManager.PublishedUpdate;

/**
 * An installed VCell's own updater (install4j), which downloads the newest installer for this platform and runs it. Also
 * asks, without showing anything, which installer that is: the {@code updates.xml} that the updater reads.
 * A source build has no updater.
 */
public final class InstallerUpdate {

	private static final Logger lg = LogManager.getLogger(InstallerUpdate.class);
	private static final int TIMEOUT_SECONDS = 5;
	/** install4j id of the "Updater with silent version check" application in VCell.install4j. */
	private static final String UPDATER_APPLICATION_ID = "127";

	private InstallerUpdate() {
	}

	/** Whether this VCell was installed by an installer, and so can update itself. */
	public static boolean isInstalled() {
		return System.getProperty("install4j.launcherId") != null;
	}

	/** Runs the updater and waits until it ends: the user declined, or it is about to run the new installer. */
	static void runAndWait() throws IOException {
		ApplicationLauncher.launchApplication(UPDATER_APPLICATION_ID, null, true, null);
	}

	/**
	 * Updates a running VCell: closes it as Exit does, asking to save changes, and once it really exits opens the
	 * updater. Cancelling leaves VCell as it was. The updater must not run beside VCell: it shuts VCell down to run the
	 * new installer, and nothing could ask to save by then.
	 * With no installer to be had (not published for this platform, or unreachable) it opens the download page instead,
	 * and VCell stays open.
	 */
	public static void updateNow(ClientRequestManager requestManager, String downloadUrl) {
		CompletableFuture.supplyAsync(InstallerUpdate::newerForThisPlatform).thenAccept(published -> EventQueue.invokeLater(() -> {
			if (published.newVersion() == null) {
				lg.warn("no newer installer to run; opening the download page");
				BareBonesBrowserLaunch.openURL(downloadUrl);
				return;
			}
			requestManager.exitApplicationThen(() -> {
				try {
					ApplicationLauncher.launchApplication(UPDATER_APPLICATION_ID, null, false, null);
				} catch (Throwable e) { // VCell is exiting: this is the last chance to help
					lg.error("could not start the updater; opening the download page", e);
					BareBonesBrowserLaunch.openURL(downloadUrl);
				}
			});
		}));
	}

	/** The newer version published for this platform, if any; unknown for a source build, or if it can't be read. */
	static PublishedUpdate newerForThisPlatform() {
		if (!isInstalled()) {
			return PublishedUpdate.UNKNOWN;
		}
		try {
			return CompletableFuture.supplyAsync(InstallerUpdate::read).get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			return PublishedUpdate.UNKNOWN;
		} catch (Exception e) {
			lg.warn("could not read which VCell installers are published: " + e);
			return PublishedUpdate.UNKNOWN;
		}
	}

	private static PublishedUpdate read() {
		try {
			UpdateDescriptorEntry entry = UpdateChecker.getUpdateDescriptor(Variables.getCompilerVariable("sys.updatesUrl"),
					ApplicationDisplayMode.UNATTENDED).getPossibleUpdateEntry();
			return new PublishedUpdate(true, entry == null ? null : entry.getNewVersion());
		} catch (Exception e) {
			throw new IllegalStateException(e);
		}
	}
}
