package org.vcell.restq.v0;

import jakarta.ws.rs.core.UriInfo;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.vcell.restq.v0.rep.BiomodelRepresentation;
import org.vcell.restq.v0.rep.PublicationRepresentation;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.User;

import java.lang.reflect.Proxy;
import java.net.URI;
import java.util.Arrays;
import java.util.Date;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * vcell-api's templates, rendered by {@link V0Pages} from the data models the ported routes build (#2658 step 2),
 * without a server: FreeMarker fails on a value a template needs and the model lacks, so this catches a data model
 * that differs from vcell-api's.
 */
@Tag("Fast")
public class V0PagesTest {

	private V0Pages pages;
	private UriInfo uriInfo;

	@BeforeEach
	public void setUp() {
		pages = new V0Pages();
		pages.pathPrefix = "/api/v0";
		URI requestUri = URI.create("https://vcell.example/api/v0/biomodel?bmName=x&maxRows=5");
		uriInfo = (UriInfo) Proxy.newProxyInstance(UriInfo.class.getClassLoader(), new Class<?>[]{UriInfo.class},
				(proxy, method, args) -> {
					if (method.getName().equals("getRequestUri")) return requestUri;
					throw new UnsupportedOperationException(method.getName());
				});
	}

	private static BiomodelRepresentation biomodel() {
		BiomodelRepresentation bm = new BiomodelRepresentation();
		bm.bmKey = "1234";
		bm.name = "Fixture & Model";
		bm.ownerName = "vcellNagios";
		bm.ownerKey = "3";
		bm.savedDate = 1786161600123L;
		return bm;
	}

	private static PublicationRepresentation publication() {
		PublicationRepresentation pub = new PublicationRepresentation();
		pub.pubKey = "77";
		pub.title = "A Fixture Publication";
		pub.authors = new String[]{"Smith J"};
		pub.year = 2026;
		pub.citation = "J. Fixtures 1:1";
		pub.date = new Date(1786161600123L);
		return pub;
	}

	@Test
	public void baseModel_asVcellApi() {
		Map<String, Object> signedIn = pages.baseModel(new User("alice", new KeyValue("9")), uriInfo, true);
		assertEquals("/api/v0/loginform", signedIn.get("loginurl"));
		assertEquals("/api/v0/logout?redirecturl=https%3A%2F%2Fvcell.example%2Fapi%2Fv0%2Fbiomodel%3FbmName%3Dx%26maxRows%3D5",
				signedIn.get("logouturl"));
		assertEquals("alice", signedIn.get("userid"));
		assertEquals("/api/v0", signedIn.get("pathPrefix"));
		Map<String, Object> anonymous = pages.baseModel(null, uriInfo, false);
		assertFalse(anonymous.containsKey("userid"));
		assertEquals("/loginform", anonymous.get("loginurl"));   // the job-values page's unprefixed links
	}

	@Test
	public void biomodels_page() {
		Map<String, Object> model = pages.baseModel(null, uriInfo, true);
		V0Pages.putRows(model, V0Query.of(Map.of()));
		model.put("biomodels", List.of(biomodel()));
		model.put("jsonResponse", V0Pages.jsonResponse(new BiomodelRepresentation[]{biomodel()}));
		String html = pages.render("biomodels.ftl", model);
		assertTrue(html.contains("Fixture &amp; Model"), html);
		assertTrue(html.contains("/api/v0/biomodel/1234"), html);
		assertEquals(1, model.get("startRow"));
		assertEquals(10, model.get("maxRows"));
	}

	@Test
	public void biomodels_page_withDateError() {
		Map<String, Object> model = pages.baseModel(null, uriInfo, true);
		V0Pages.putRows(model, V0Query.of(Map.of("startRow", "3", "maxRows", "x")));
		model.put("savedLow", "Error");
		model.put("biomodels", List.of());
		model.put("jsonResponse", "[]");
		String html = pages.render("biomodels.ftl", model);
		assertTrue(html.contains("Error"), html);
		assertEquals(3L, model.get("startRow"));
		assertEquals(10, model.get("maxRows"));   // a malformed number is no number, as in vcell-api
	}

	@Test
	public void biomodel_page() {
		Map<String, Object> model = pages.baseModel(null, uriInfo, true);
		model.put("biomodel", biomodel());
		model.put("jsonResponse", V0Pages.jsonResponse(biomodel()));
		String html = pages.render("biomodel.ftl", model);
		assertTrue(html.contains("name: &quot;Fixture &amp; Model&quot;"), html);
		assertTrue(html.contains("/api/v0/biomodel/1234/diagram"), html);
		// vcell-api's jsonResponse is a plain Gson (& for &), shown as page text: its quotes are escaped too
		assertTrue(html.contains("&quot;name&quot;:&quot;Fixture \\u0026 Model&quot;"), html);
	}

	static final String MARKUP = "'><b>x</b>";
	static final String MARKUP_ESCAPED = "&#39;&gt;&lt;b&gt;x&lt;/b&gt;";

	/** Values from the model and from the request are written as text, not as markup. */
	@Test
	public void pages_escapeMarkup() {
		BiomodelRepresentation bm = biomodel();
		bm.name = MARKUP;
		bm.ownerName = MARKUP;
		Map<String, Object> one = pages.baseModel(null, uriInfo, true);
		one.put("biomodel", bm);
		one.put("jsonResponse", V0Pages.jsonResponse(bm));
		String oneHtml = pages.render("biomodel.ftl", one);
		assertTrue(oneHtml.contains(MARKUP_ESCAPED), oneHtml);
		assertFalse(oneHtml.contains("<b>x</b>"), oneHtml);

		// a request parameter echoed into the list page's form
		Map<String, Object> list = pages.baseModel(null, uriInfo, true);
		V0Pages.putRows(list, V0Query.of(Map.of()));
		list.put("bmName", MARKUP);
		list.put("biomodels", List.of(bm));
		list.put("jsonResponse", V0Pages.jsonResponse(new BiomodelRepresentation[]{bm}));
		String listHtml = pages.render("biomodels.ftl", list);
		assertTrue(listHtml.contains("value='" + MARKUP_ESCAPED + "'"), listHtml);
		assertFalse(listHtml.contains("<b>x</b>"), listHtml);
	}

	/** Negative control: the same template without the HTML output format writes the value as markup. */
	@Test
	@SuppressWarnings("deprecation")
	public void pages_escapeMarkup_negativeControl() throws Exception {
		freemarker.template.Configuration plain = new freemarker.template.Configuration(freemarker.template.Configuration.VERSION_2_3_0);
		plain.setClassForTemplateLoading(V0Pages.class, "/v0-templates");
		BiomodelRepresentation bm = biomodel();
		bm.name = MARKUP;
		Map<String, Object> model = pages.baseModel(null, uriInfo, true);
		model.put("biomodel", bm);
		model.put("jsonResponse", V0Pages.jsonResponse(bm));
		java.io.StringWriter out = new java.io.StringWriter();
		plain.getTemplate("biomodel.ftl").process(model, out);
		assertTrue(out.toString().contains("<b>x</b>"), out.toString());
	}

	@Test
	public void jsStringContent_escapes() {
		assertEquals("a\\u0022\\u003cb\\u003e\\u005c\\u000a", V0SimDataResource.jsStringContent("a\"<b>\\\n"));
		assertEquals("plain_name", V0SimDataResource.jsStringContent("plain_name"));
	}

	@Test
	public void publication_pages() {
		Map<String, Object> list = pages.baseModel(null, uriInfo, true);
		list.put("publications", Arrays.asList(publication()));
		list.put("jsonResponse", V0Pages.jsonResponse(new PublicationRepresentation[]{publication()}));
		String listHtml = pages.render("publications.ftl", list);
		assertTrue(listHtml.contains("A Fixture Publication"), listHtml);
		assertTrue(listHtml.contains("/api/v0/publication/77"), listHtml);

		Map<String, Object> one = pages.baseModel(null, uriInfo, true);
		one.put("publication", publication());
		one.put("jsonResponse", V0Pages.jsonResponse(publication()));
		String oneHtml = pages.render("publication.ftl", one);
		assertTrue(oneHtml.contains("A Fixture Publication"), oneHtml);
	}

	@Test
	public void job_pages_empty() {
		for (Map<String, String> params : List.of(Map.<String, String>of(), Map.of("simId", "55", "completed", "on", "submitLow", "1"))) {
			V0Query query = V0Query.of(params);
			Map<String, Object> status = pages.baseModel(new User("alice", new KeyValue("9")), uriInfo, true);
			V0SimulationStatusResource.putStatusQuery(status, query);
			status.put("simStatuses", List.of());
			status.put("jsonResponse", "[]");
			assertTrue(pages.render("simulationStatus.ftl", status).contains("<html>"));

			Map<String, Object> tasks = pages.baseModel(null, uriInfo, true);
			V0SimulationTasksResource.putTaskQuery(tasks, query);
			tasks.put("simTasks", List.of());
			tasks.put("jsonResponse", "[]");
			assertTrue(pages.render("simulationTasks.ftl", tasks).contains("<html>"));
		}
	}

	@Test
	public void simdata_page_withoutResults() {
		Map<String, Object> model = pages.baseModel(null, uriInfo, true);
		V0Pages.putRows(model, V0Query.of(Map.of()));
		model.put("simdata", null);
		model.put("jsonResponse", V0Pages.jsonResponse(null));
		assertEquals("null", model.get("jsonResponse"));
		String html = pages.render("simdata.ftl", model);
		assertTrue(html.contains("No Data"), html);
	}

	/** Negative control: a model without what the template needs fails, as a 500 (so the tests above mean something). */
	@Test
	public void missingValue_fails() {
		Map<String, Object> model = pages.baseModel(null, uriInfo, true);
		V0Error error = assertThrows(V0Error.class, () -> pages.render("biomodel.ftl", model));
		assertEquals(500, error.status());
	}

	@Test
	public void csvData_asVcellApi() {
		org.vcell.restq.v0.rep.SimDataValuesRepresentation values = V0PagesTestValues.of(
				new String[]{"t", "x"}, new double[][]{{0.0, 1.0}, {2.0, 3.5}});
		assertEquals("\"t,x\\n\" + \n\"0.0,2.0\\n\" + \n\"1.0,3.5\\n\"", V0SimDataResource.csvData(values));
		assertNull(V0SimDataResource.csvData(V0PagesTestValues.of(new String[]{"t"}, new double[][]{{0.0}})));

		Map<String, Object> model = pages.baseModel(null, uriInfo, false);
		V0Pages.putRows(model, V0Query.of(Map.of()));
		model.put("simdatavalues", values);
		model.put("csvdata", V0SimDataResource.csvData(values));
		model.put("jsonResponse", V0Pages.jsonResponse(values));
		String html = pages.render("simdatavalues.ftl", model);
		assertTrue(html.contains("return \"t,x\\n\""), html);   // the script's string is written as is, not HTML-escaped
	}
}
