package cbit.vcell.client.desktop;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.vcell.api.server.ClientServerManager.VersionMismatch;
import org.vcell.util.document.VCellSoftwareVersion;

/** How loudly the welcome window says that a newer VCell is available. */
@Tag("Fast")
public class UpdateNoticeTest {

	private static Notice notice(boolean recommended) {
		return notice(recommended, true, () -> {});
	}

	private static Notice notice(boolean recommended, boolean installed, Runnable updateNow) {
		return WelcomePanel.updateNotice(new VersionMismatch(VCellSoftwareVersion.fromString("Rel_Version_9.0.0_build_01"),
				VCellSoftwareVersion.fromString("Rel_Version_9.0.1_build_02"), recommended), installed, updateNow);
	}

	@Test
	public void anOrdinaryUpdateIsOnlyANotification() {
		assertEquals(Notice.Level.NOTIFICATION, notice(false).level());
		assertTrue(notice(false).detail().contains("9.0.1 (build 02)"), notice(false).detail());
	}

	@Test
	public void anInstalledVCellUpdatesWithOneButton() {
		boolean[] updated = {false};
		Notice notice = notice(false, true, () -> updated[0] = true);
		assertEquals("Update Now...", notice.actionLabel());
		notice.action().run();
		assertTrue(updated[0]);
		// a source build has no updater
		assertEquals("Open Download Page", notice(true, false, () -> {}).actionLabel());
	}

	@Test
	public void aRecommendedUpdateIsAWarning() {
		assertEquals(Notice.Level.WARNING, notice(true).level());
	}
}
