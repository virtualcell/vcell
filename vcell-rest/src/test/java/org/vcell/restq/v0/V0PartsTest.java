package org.vcell.restq.v0;

import org.joda.time.DateTime;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.vcell.restq.v0.rep.PublicationRepresentation;
import org.vcell.util.document.KeyValue;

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
		assertTrue(V0Negotiation.prefersHtml("application/json;Q=0.5, text/html"));   // the parameter name is case-insensitive
		assertFalse(V0Negotiation.prefersHtml("text/html;Q=0.5, application/json"));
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

	@Test
	public void maxRows_defaultAndCap() {
		assertEquals(10, V0DatabaseService.maxRows(null));
		assertEquals(10, V0DatabaseService.maxRows(0L));     // not unlimited
		assertEquals(10, V0DatabaseService.maxRows(-5L));
		assertEquals(25, V0DatabaseService.maxRows(25L));
		assertEquals(1000, V0DatabaseService.maxRows(1000L)); // what vcell-ai asks for
		assertEquals(1000, V0DatabaseService.maxRows(1_000_000L));
	}

	@Test
	public void lru_isBounded() {
		V0Lru<Integer, String> lru = new V0Lru<>(3);
		for (int i = 0; i < 10; i++) {
			lru.put(i, "v" + i);
		}
		assertEquals(3, lru.size());
		assertNull(lru.get(0));
		assertEquals("v9", lru.get(9));
	}

	@Test
	public void simulationOfBioModel() {
		KeyValue[] simKeys = {new KeyValue("21"), new KeyValue("22")};
		KeyValue[] applicationKeys = {new KeyValue("11")};
		cbit.vcell.modeldb.BioModelRep rep = new cbit.vcell.modeldb.BioModelRep(new KeyValue("1"), "m", 0, 0, null,
				new Date(), null, null, null, new org.vcell.util.document.User("o", new KeyValue("3")), simKeys, applicationKeys);
		assertTrue(V0DatabaseService.isSimulationOf(rep, new KeyValue("22")));
		assertFalse(V0DatabaseService.isSimulationOf(rep, new KeyValue("23")));
		assertFalse(V0DatabaseService.isSimulationOf(rep, new KeyValue("11")));   // an application, not a simulation
	}

	/** No v0 class at bare /api/v0: RESTEasy Reactive would route /api/v0 and /api/v0/swversion to it (#2660). */
	@Test
	public void noClassAtBareV0() {
		for (Class<?> resource : new Class<?>[]{V0BioModelResource.class, V0PublicationResource.class,
				V0SimulationStatusResource.class, V0SimulationTasksResource.class, V0SimDataResource.class,
				V0ModelBrickResource.class}) {
			String path = resource.getAnnotation(jakarta.ws.rs.Path.class).value();
			assertTrue(path.startsWith("/api/v0/") && path.length() > "/api/v0/".length(), resource + " " + path);
		}
	}

	/** vcell-api's VCellStatusService body, as captured from dev. */
	@Test
	public void errorBody_matchesVCellStatusService() {
		assertEquals("status = (biomodel not found), request = (GET https://vcell-dev.cam.uchc.edu/api/v0/biomodel/1 HTTP/1.1), "
						+ "response = (HTTP/1.1 - Not Found (404) - biomodel not found)",
				V0ErrorMapper.body(404, "biomodel not found", "GET", "https://vcell-dev.cam.uchc.edu/api/v0/biomodel/1"));
	}
}
