package cbit.vcell.client.desktop;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.List;

/**
 * The welcome window's notices: listed most severe first, then by title; the indicator shows the most severe.
 */
@Tag("Fast")
public class NoticesTest {

	private static Notice notice(String key, Notice.Level level, String title) {
		return new Notice(key, level, title, "", null, null, null);
	}

	@Test
	public void noticesAreListedBySeverityThenTitle() {
		List<String> keys = List.of("t-note", "t-warn-b", "t-alert", "t-warn-a");
		try {
			Notices.post(NoticesTest.notice("t-note", Notice.Level.NOTIFICATION, "A notification"));
			Notices.post(NoticesTest.notice("t-warn-b", Notice.Level.WARNING, "beta warning"));
			Notices.post(NoticesTest.notice("t-alert", Notice.Level.ALERT, "Zulu alert"));
			Notices.post(NoticesTest.notice("t-warn-a", Notice.Level.WARNING, "Alpha warning"));
			List<String> titles = Notices.all().stream().filter(notice -> keys.contains(notice.key())).map(Notice::title).toList();
			Assertions.assertEquals(List.of("Zulu alert", "Alpha warning", "beta warning", "A notification"), titles);
			Assertions.assertEquals(Notice.Level.ALERT, Notices.highest());

			Notices.withdraw("t-alert");
			Assertions.assertEquals(Notice.Level.WARNING, Notices.highest(), "the most severe left");
			Notices.post(NoticesTest.notice("t-warn-a", Notice.Level.NOTIFICATION, "Alpha warning"));
			Assertions.assertEquals(Notice.Level.NOTIFICATION, Notices.all().stream().filter(notice -> "t-warn-a".equals(notice.key())).findFirst().orElseThrow().level(),
					"posting again replaces the notice with that key");
		} finally {
			keys.forEach(Notices::withdraw);
		}
	}
}
