package org.vcell.restq.v0;

import org.joda.time.DateTime;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.vcell.restq.v0.rep.PublicationRepresentation;

import java.util.Date;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The parts of the ported {@code /api/v0} reads (#2658) that decide its bytes, against vcell-api's behaviour. */
@Tag("Fast")
public class V0PartsTest {

	/**
	 * The JSON as Restlet's Gson converter wrote it: its Date serializer is Joda's {@code DateTime.toString()} (the
	 * oracle here), and Gson escapes HTML characters ({@code &} and {@code =} as seen in dev's answers).
	 */
	@Test
	public void json_matchesRestletGsonConverter() {
		Date date = new Date(1786161600123L);
		PublicationRepresentation pub = new PublicationRepresentation();
		pub.pubKey = "123";
		pub.title = "A & B = C";
		pub.authors = new String[]{"Smith J", "Doe A"};
		pub.year = 2026;
		pub.date = date;
		String expected = "{\"pubKey\":\"123\",\"title\":\"A \\u0026 B \\u003d C\",\"authors\":[\"Smith J\",\"Doe A\"],"
				+ "\"year\":2026,\"date\":\"" + new DateTime(date).toString() + "\"}";
		assertEquals(expected, V0Json.toJson(pub));
	}

	/** The offsets the sites and CI run in: Joda writes {@code Z} for UTC and {@code -04:00}/{@code -05:00} in New York. */
	@Test
	public void json_dates_matchJodaInEachZone() {
		Date date = new Date(1786161600123L);
		for (String zone : new String[]{"UTC", "America/New_York", "Asia/Kolkata"}) {
			assertEquals(new DateTime(date, org.joda.time.DateTimeZone.forID(zone)).toString(),
					V0Json.ISO.format(date.toInstant().atZone(java.time.ZoneId.of(zone))), zone);
		}
	}

	@Test
	public void negotiation_jsonUnlessHtmlPreferred() {
		assertFalse(V0Negotiation.prefersHtml(null));
		assertFalse(V0Negotiation.prefersHtml(""));
		assertFalse(V0Negotiation.prefersHtml("*/*"));
		assertFalse(V0Negotiation.prefersHtml("application/json"));
		assertFalse(V0Negotiation.prefersHtml("application/json, text/html"));   // a tie: JSON, declared first
		assertFalse(V0Negotiation.prefersHtml("text/html;q=0.5, application/json"));
		assertFalse(V0Negotiation.prefersHtml("application/xml"));
		assertTrue(V0Negotiation.prefersHtml("text/html"));
		assertTrue(V0Negotiation.prefersHtml("text/*"));
		assertTrue(V0Negotiation.prefersHtml("text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8"));
		assertTrue(V0Negotiation.prefersHtml("application/json;q=0.5, text/html"));
	}

	@Test
	public void query_readsAsAbstractServerResource() {
		V0Query query = V0Query.of(Map.of("n", "12", "bad", "x1", "empty", "", "on", "ON", "yes", "yes", "no", "no"));
		assertEquals(12L, query.longValue("n"));
		assertNull(query.longValue("bad"));     // vcell-api swallowed the NumberFormatException
		assertNull(query.longValue("empty"));
		assertNull(query.longValue("absent"));
		assertTrue(query.booleanValue("on", false));
		assertTrue(query.booleanValue("yes", false));
		assertFalse(query.booleanValue("no", true));
		assertTrue(query.booleanValue("empty", true));
		assertFalse(query.booleanValue("absent", false));
	}

	/** vcell-api's VCellStatusService body, as captured from dev. */
	@Test
	public void errorBody_matchesVCellStatusService() {
		assertEquals("status = (biomodel not found), request = (GET https://vcell-dev.cam.uchc.edu/api/v0/biomodel/1 HTTP/1.1), "
						+ "response = (HTTP/1.1 - Not Found (404) - biomodel not found)",
				V0ErrorMapper.body(404, "biomodel not found", "GET", "https://vcell-dev.cam.uchc.edu/api/v0/biomodel/1"));
	}
}
