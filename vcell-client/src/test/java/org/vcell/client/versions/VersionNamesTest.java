package org.vcell.client.versions;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;

@Tag("Fast")
public class VersionNamesTest {
	private static final LocalDateTime WHEN = LocalDateTime.of(2026, 12, 21, 14, 5, 59);

	@Test
	public void suggestionsNameTheMinute(){
		Assertions.assertEquals("Saved 21 Dec 2026, 14:05", VersionNames.forNewVersion(VersionNamesTest.WHEN));
		Assertions.assertEquals("Results of 21 Dec 2026, 14:05", VersionNames.forKeptResults(VersionNamesTest.WHEN));
		Assertions.assertEquals("Latest until 21 Dec 2026, 14:05", VersionNames.forPreviousLatest(VersionNamesTest.WHEN));
		Assertions.assertEquals("Saved 1 Jan 2027, 09:00", VersionNames.forNewVersion(LocalDateTime.of(2027, 1, 1, 9, 0)));
	}

	@Test
	public void aBlankNameIsNoName(){
		Assertions.assertNull(VersionNames.toStored(null));
		Assertions.assertNull(VersionNames.toStored(""));
		Assertions.assertNull(VersionNames.toStored("   "));
		Assertions.assertEquals(" Figure 3 ", VersionNames.toStored(" Figure 3 ")); // stored as typed, as the server does
		Assertions.assertEquals("Enter a name.", VersionNames.findProblem("")); // a name is needed wherever one is asked
		Assertions.assertEquals("Enter a name.", VersionNames.findProblem("  "));
		Assertions.assertEquals("Enter a name.", VersionNames.findProblem(null));
		// only a no-break space and a zero-width space: the server calls it blank, so the desktop does
		Assertions.assertEquals("Enter a name.", VersionNames.findProblem("\u00A0\u200B"));
		Assertions.assertNull(VersionNames.toStored("\u00A0\u200B"));
	}

	@Test
	public void lengthIsCountedInUtf16Units(){
		Assertions.assertNull(VersionNames.findProblem("a".repeat(VersionNames.MAX_LENGTH)));
		Assertions.assertEquals("Too long: shorten it by 1 character or more.", VersionNames.findProblem("a".repeat(VersionNames.MAX_LENGTH + 1)));
		String emoji = "\uD83E\uDDEA"; // one character, two UTF-16 units
		Assertions.assertNull(VersionNames.findProblem(emoji.repeat(127) + "a"));
		Assertions.assertNotNull(VersionNames.findProblem(emoji.repeat(128)));
	}

	@Test
	public void controlCharactersAreRefused(){
		Assertions.assertNotNull(VersionNames.findProblem("Figure\t3"));
		Assertions.assertNotNull(VersionNames.findProblem("Figure 3\n"));
		Assertions.assertNotNull(VersionNames.findProblem("Figure\u20283")); // a line separator
		Assertions.assertNull(VersionNames.findProblem("Figure 3 – größer, 図"));
	}
}
