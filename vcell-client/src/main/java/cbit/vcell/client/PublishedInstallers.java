package cbit.vcell.client;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import com.install4j.api.launcher.Variables;
import com.install4j.api.update.ApplicationDisplayMode;
import com.install4j.api.update.UpdateChecker;
import com.install4j.api.update.UpdateDescriptorEntry;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.vcell.api.server.ClientServerManager.PublishedUpdate;

/**
 * Asks, without showing anything, which installers this site has published: the {@code updates.xml} that the installer's
 * own updater reads. It holds the newest installer for each platform, not every version.
 */
final class PublishedInstallers {

	private static final Logger lg = LogManager.getLogger(PublishedInstallers.class);
	private static final int TIMEOUT_SECONDS = 5;

	private PublishedInstallers() {
	}

	/** The newer version published for this platform, if any; unknown for a source build, or if it can't be read. */
	static PublishedUpdate newerForThisPlatform() {
		if (System.getProperty("install4j.launcherId") == null) {
			return PublishedUpdate.UNKNOWN;
		}
		try {
			return CompletableFuture.supplyAsync(PublishedInstallers::read).get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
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
