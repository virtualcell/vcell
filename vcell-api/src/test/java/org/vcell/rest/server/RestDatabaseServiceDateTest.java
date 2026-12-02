package org.vcell.rest.server;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.text.ParseException;
import java.text.SimpleDateFormat;
import java.util.Locale;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/**
 * The v0 BioModel query's saved-date bounds are parsed strictly: the whole text must be a real date in yyyy/MM/dd.
 * Anything else is refused (BiomodelsServerResource answers 400) instead of being partly read.
 */
@Tag("Fast")
public class RestDatabaseServiceDateTest {

	private static SimpleDateFormat format() {
		SimpleDateFormat df = new SimpleDateFormat("yyyy/MM/dd", Locale.US);
		df.setLenient(false);
		return df;
	}

	@Test
	public void validDatesParse() throws ParseException {
		SimpleDateFormat df = format();
		assertEquals("2024/02/29", df.format(RestDatabaseService.parseWholeDate(df, "2024/02/29")));
		assertEquals("2001/01/05", df.format(RestDatabaseService.parseWholeDate(df, "2001/1/5")));
	}

	@Test
	public void invalidDatesAreRefused() {
		SimpleDateFormat df = format();
		for (String text : new String[]{
				"2024/02/30",                      // no such day (lenient parsing would roll over)
				"2024/13/01",
				"2024/01/01', 'yyyy/mm/dd')) --",  // trailing text after a valid date
				"2024/01/01 ",
				"yesterday",
				""}) {
			assertThrows(ParseException.class, () -> RestDatabaseService.parseWholeDate(df, text), text);
		}
	}
}
