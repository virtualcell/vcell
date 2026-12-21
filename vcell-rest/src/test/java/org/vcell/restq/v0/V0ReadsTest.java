package org.vcell.restq.v0;

import cbit.vcell.biomodel.BioModel;
import cbit.vcell.modeldb.DatabaseServerImpl;
import cbit.vcell.resource.PropertyLoader;
import cbit.vcell.xml.XMLSource;
import cbit.vcell.xml.XmlHelper;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.keycloak.client.KeycloakTestClient;
import io.restassured.response.Response;
import jakarta.inject.Inject;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.vcell.restclient.ApiClient;
import org.vcell.restq.TestEndpointUtils;
import org.vcell.restq.config.CDIVCellConfigProvider;
import org.vcell.restq.db.AgroalConnectionFactory;
import org.vcell.restq.v2.simulations.SimulationJobRows;
import org.vcell.util.BigString;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.VersionableType;

import static io.restassured.RestAssured.given;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The ported {@code /api/v0} reads (#2658), end to end: each route's happy path, a private BioModel read anonymously
 * and by its owner, the JSON keys v0 clients read, the downloads' content types and headers, and the refusals.
 */
@QuarkusTest
public class V0ReadsTest {

	@ConfigProperty(name = "quarkus.http.test-port")
	Integer testPort;

	@Inject
	AgroalConnectionFactory agroalConnectionFactory;

	KeycloakTestClient keycloakClient = new KeycloakTestClient();

	private KeyValue bmKey;
	private KeyValue simKey;

	@BeforeAll
	public static void setupConfig() {
		PropertyLoader.setConfigProvider(new CDIVCellConfigProvider());
	}

	/** alice signs in as vcellNagios, who owns one private BioModel; bob signs in as Administrator, who does not. */
	@BeforeEach
	public void saveBioModel() throws Exception {
		ApiClient alice = TestEndpointUtils.createAuthenticatedAPIClient(keycloakClient, testPort, TestEndpointUtils.TestOIDCUsers.alice);
		TestEndpointUtils.mapApiClientToNagios(alice);
		ApiClient bob = TestEndpointUtils.createAuthenticatedAPIClient(keycloakClient, testPort, TestEndpointUtils.TestOIDCUsers.bob);
		TestEndpointUtils.mapApiClientToAdmin(bob);
		DatabaseServerImpl db = new DatabaseServerImpl(agroalConnectionFactory, agroalConnectionFactory.getKeyFactory());
		String vcml = TestEndpointUtils.getResourceString("/TestVCML.vcml");
		BigString saved = db.saveBioModel(TestEndpointUtils.vcellNagiosUser, new BigString(vcml), null);
		BioModel bioModel = XmlHelper.XMLToBioModel(new XMLSource(saved.toString()));
		bmKey = bioModel.getVersion().getVersionKey();
		simKey = bioModel.getSimulations()[0].getVersion().getVersionKey();
	}

	@AfterEach
	public void cleanup() throws Exception {
		TestEndpointUtils.removeAllMappings(agroalConnectionFactory);
		TestEndpointUtils.clearAllBioModelEntries(agroalConnectionFactory);
	}

	private String aliceToken() {
		return keycloakClient.getAccessToken("alice");
	}

	private Response anonymous(String path) {
		return given().when().get(path);
	}

	private Response owner(String path) {
		return given().auth().oauth2(aliceToken()).when().get(path);
	}

	/** bob, signed in as Administrator: not the owner of the fixture BioModel. */
	private Response nonOwner(String path) {
		return given().auth().oauth2(keycloakClient.getAccessToken("bob")).when().get(path);
	}

	private void makePublic() throws Exception {
		new DatabaseServerImpl(agroalConnectionFactory, agroalConnectionFactory.getKeyFactory())
				.groupSetPublic(TestEndpointUtils.vcellNagiosUser, VersionableType.BioModelMetaData, bmKey);
	}

	private static void assertV0Error(Response response, int status, String description) {
		assertEquals(status, response.statusCode(), response.asString());
		assertEquals("text/plain;charset=UTF-8", response.contentType().replace(" ", ""));
		String body = response.asString();
		assertTrue(body.startsWith("status = (" + description + "), request = (GET http"), body);
		assertTrue(body.endsWith(" HTTP/1.1), response = (HTTP/1.1 - " + V0ErrorMapperReason.of(status) + " (" + status + ") - " + description + ")"), body);
	}

	/** Restlet's reason phrases, as the error body names them. */
	private static final class V0ErrorMapperReason {
		static String of(int status) {
			return switch (status) {
				case 400 -> "Bad Request";
				case 401 -> "Unauthorized";
				case 404 -> "Not Found";
				case 406 -> "Not Acceptable";
				case 500 -> "Internal Server Error";
				case 501 -> "Not Implemented";
				default -> "Error";
			};
		}
	}

	// ---------------------------------------------------------------- one BioModel

	@Test
	public void bioModel_owner_readsPrivate_withV0Keys() {
		Response response = owner("/api/v0/biomodel/" + bmKey);
		assertEquals(200, response.statusCode(), response.asString());
		assertEquals("application/json;charset=UTF-8", response.contentType().replace(" ", ""));
		JsonObject bm = JsonParser.parseString(response.asString()).getAsJsonObject();
		assertEquals(bmKey.toString(), bm.get("bmKey").getAsString());
		assertEquals("TestBioModel", bm.get("name").getAsString());
		assertEquals("vcellNagios", bm.get("ownerName").getAsString());
		assertEquals(TestEndpointUtils.userNagiosKey, bm.get("ownerKey").getAsString());
		JsonArray applications = bm.getAsJsonArray("applications");
		assertEquals(1, applications.size());
		assertEquals("non-spatial ODE", applications.get(0).getAsJsonObject().get("name").getAsString());
		JsonArray simulations = bm.getAsJsonArray("simulations");
		assertEquals(1, simulations.size());
		assertEquals(simKey.toString(), simulations.get(0).getAsJsonObject().get("key").getAsString());
		// a Long in milliseconds, as from vcell-api (only java.util.Date fields go through the Joda-style serializer)
		assertTrue(bm.get("savedDate").getAsLong() > 0, bm.toString());
	}

	@Test
	public void bioModel_anonymous_privateIsNotFound_thenPublicIsRead() throws Exception {
		assertV0Error(anonymous("/api/v0/biomodel/" + bmKey), 404, "biomodel not found");
		makePublic();
		Response response = anonymous("/api/v0/biomodel/" + bmKey);
		assertEquals(200, response.statusCode(), response.asString());
		assertEquals("TestBioModel", JsonParser.parseString(response.asString()).getAsJsonObject().get("name").getAsString());
	}

	@Test
	public void bioModel_missing_isNotFound() {
		assertV0Error(owner("/api/v0/biomodel/987654321"), 404, "biomodel not found");
	}

	/** Negotiation: a browser's Accept prefers the HTML page; JSON for the rest. */
	@Test
	public void bioModel_htmlForBrowser_jsonForWildcard() throws Exception {
		makePublic();
		Response html = given().header("Accept", BROWSER)
				.when().get("/api/v0/biomodel/" + bmKey);
		assertEquals(200, html.statusCode(), html.asString());
		assertEquals("text/html;charset=UTF-8", html.contentType().replace(" ", ""));
		assertTrue(html.asString().contains("name: &quot;TestBioModel&quot;"), html.asString());
		Response wildcard = given().header("Accept", "*/*").when().get("/api/v0/biomodel/" + bmKey);
		assertEquals(200, wildcard.statusCode());
		assertTrue(wildcard.contentType().startsWith("application/json"));
		Response json = given().header("Accept", "application/json").when().get("/api/v0/biomodel/" + bmKey);
		assertEquals(200, json.statusCode());
	}

	/** Decided with #2658: only Auth0 tokens are read; a legacy v0 token is refused, not ignored. */
	@Test
	public void bioModel_legacyToken_isRefused() {
		Response response = given().header("Authorization", "Bearer not-a-jwt-legacy-v0-token").when().get("/api/v0/biomodel");
		assertEquals(401, response.statusCode());
	}

	// ---------------------------------------------------------------- the list

	@Test
	public void list_anonymousSeesNoPrivate_ownerSeesMine() {
		Response anon = anonymous("/api/v0/biomodel");
		assertEquals(200, anon.statusCode(), anon.asString());
		assertEquals(0, JsonParser.parseString(anon.asString()).getAsJsonArray().size());

		Response mine = owner("/api/v0/biomodel?category=mine&maxRows=5");
		assertEquals(200, mine.statusCode(), mine.asString());
		JsonArray list = JsonParser.parseString(mine.asString()).getAsJsonArray();
		assertEquals(1, list.size());
		JsonObject bm = list.get(0).getAsJsonObject();
		assertEquals(bmKey.toString(), bm.get("bmKey").getAsString());
		assertEquals("vcellNagios", bm.get("ownerName").getAsString());
		assertEquals(1, bm.getAsJsonArray("applications").size());
		assertEquals(1, bm.getAsJsonArray("simulations").size());

		Response named = owner("/api/v0/biomodel?bmName=TestBio&owner=vcellNagios&orderBy=name_asc");
		assertEquals(1, JsonParser.parseString(named.asString()).getAsJsonArray().size());
		Response none = owner("/api/v0/biomodel?bmName=NoSuchName");
		assertEquals(0, JsonParser.parseString(none.asString()).getAsJsonArray().size());
	}

	@Test
	public void list_badDate_isBadRequest() {
		assertV0Error(anonymous("/api/v0/biomodel?savedLow=bad"), 400, "invalid date 'bad', expecting yyyy/MM/dd");
		assertEquals(200, anonymous("/api/v0/biomodel?savedLow=2020/01/31").statusCode());
	}

	// ---------------------------------------------------------------- downloads

	@Test
	public void vcml_owner_readsPrivate_noContentDisposition() {
		Response response = owner("/api/v0/biomodel/" + bmKey + "/biomodel.vcml");
		assertEquals(200, response.statusCode(), response.asString());
		assertEquals("application/vcml+xml;charset=UTF-8", response.contentType().replace(" ", ""));
		assertTrue(response.asString().contains("<BioModel Name=\"TestBioModel\""));
		// vcell-api never sent one (Restlet's setAttribute is not a header)
		assertNull(response.header("Content-Disposition"));
	}

	@Test
	public void vcml_anonymous_privateIsRefused() {
		Response response = anonymous("/api/v0/biomodel/" + bmKey + "/biomodel.vcml");
		assertTrue(response.statusCode() == 401 || response.statusCode() == 404, response.statusCode() + " " + response.asString());
		assertFalse(response.asString().contains("<BioModel"));
	}

	@Test
	public void sbml_owner() {
		Response response = owner("/api/v0/biomodel/" + bmKey + "/biomodel.sbml");
		assertEquals(200, response.statusCode(), response.asString());
		assertEquals("application/sbml+xml;charset=UTF-8", response.contentType().replace(" ", ""));
		assertTrue(response.asString().contains("<sbml"));
	}

	@Test
	public void bngl_owner() {
		Response response = owner("/api/v0/biomodel/" + bmKey + "/biomodel.bngl");
		assertEquals(200, response.statusCode(), response.asString());
		assertEquals("application/bngl+xml;charset=UTF-8", response.contentType().replace(" ", ""));
		assertTrue(response.asString().contains("begin model"), response.asString());
	}

	@Test
	public void omex_isNotImplemented_asInVcellApi() {
		assertV0Error(owner("/api/v0/biomodel/" + bmKey + "/biomodel.omex"), 501, "biomodel.omex endpoint not implemented");
	}

	@Test
	public void diagram_owner_isPng_anonymousPrivateIsNotFound() {
		Response response = owner("/api/v0/biomodel/" + bmKey + "/diagram");
		assertEquals(200, response.statusCode(), response.asString());
		assertEquals("image/png", response.contentType());
		byte[] png = response.asByteArray();
		assertTrue(png.length > 8 && png[1] == 'P' && png[2] == 'N' && png[3] == 'G');
		Response anon = anonymous("/api/v0/biomodel/" + bmKey + "/diagram");
		assertTrue(anon.statusCode() == 401 || anon.statusCode() == 404, anon.statusCode() + " " + anon.asString());
	}

	// ---------------------------------------------------------------- a simulation

	@Test
	public void simulation_owner_anonymousPrivateIsUnauthorized() {
		Response response = owner("/api/v0/biomodel/" + bmKey + "/simulation/" + simKey);
		assertEquals(200, response.statusCode(), response.asString());
		JsonObject sim = JsonParser.parseString(response.asString()).getAsJsonObject();
		assertEquals(simKey.toString(), sim.get("key").getAsString());
		assertEquals("test", sim.get("name").getAsString());
		assertEquals(bmKey.toString(), sim.get("bioModelLink").getAsJsonObject().get("bioModelKey").getAsString());
		// as vcell-api: a BioModel the caller cannot read is "not authorized", whether or not it exists
		assertV0Error(anonymous("/api/v0/biomodel/" + bmKey + "/simulation/" + simKey), 401, "not authorized");
	}

	// ---------------------------------------------------------------- publications

	@Test
	public void publications_listAndMissing() {
		Response list = anonymous("/api/v0/publication");
		assertEquals(200, list.statusCode(), list.asString());
		assertTrue(JsonParser.parseString(list.asString()).isJsonArray());
		assertV0Error(anonymous("/api/v0/publication/987654321"), 404, "publication not found");
	}

	// ---------------------------------------------------------------- jobs

	/** The job fixtures, which save their own BioModels (vcellNagios's among them): the one saved above goes first. */
	private SimulationJobRows jobRows() throws Exception {
		SimulationJobRows.clear(agroalConnectionFactory);
		return new SimulationJobRows(agroalConnectionFactory).create();
	}

	static final String ALL_TASKS ="?waiting=on&queued=on&dispatched=on&running=on&completed=on&failed=on&stopped=on&maxRows=100";

	@Test
	public void simTasks_eachCallerSeesOwnJobs() throws Exception {
		SimulationJobRows rows = jobRows();
		assertEquals("[]", anonymous("/api/v0/simtask" + ALL_TASKS).asString());

		JsonArray mine = JsonParser.parseString(owner("/api/v0/simtask" + ALL_TASKS).asString()).getAsJsonArray();
		assertEquals(5, mine.size(), mine.toString());   // vcellNagios's five jobs, none of the others'
		java.util.Set<String> statuses = new java.util.HashSet<>();
		for (com.google.gson.JsonElement element : mine) {
			JsonObject task = element.getAsJsonObject();
			assertEquals(rows.nagiosSim.toString(), task.get("simKey").getAsString(), task.toString());
			assertEquals("vcellNagios", task.get("userName").getAsString());
			assertEquals(TestEndpointUtils.userNagiosKey, task.get("userKey").getAsString());
			assertTrue(java.util.Set.of(16, 32, 48).contains(task.get("taskId").getAsInt()), task.toString());
			statuses.add(task.get("schedulerStatus").getAsString());
		}
		assertEquals(4, statuses.size(), statuses.toString());   // completed, running, queued, waiting

		JsonArray bobs = JsonParser.parseString(nonOwner("/api/v0/simtask" + ALL_TASKS).asString()).getAsJsonArray();
		assertEquals(1, bobs.size(), bobs.toString());
		assertEquals(rows.adminSim.toString(), bobs.get(0).getAsJsonObject().get("simKey").getAsString());
		assertEquals("Administrator", bobs.get(0).getAsJsonObject().get("userName").getAsString());

		// maxRows=0 is the default page (10), not "no rows" or "every row"
		assertEquals(5, JsonParser.parseString(owner("/api/v0/simtask" + ALL_TASKS.replace("maxRows=100", "maxRows=0")).asString())
				.getAsJsonArray().size());
	}

	@Test
	public void simStatus_eachCallerSeesOwnSimulations() throws Exception {
		SimulationJobRows rows = jobRows();
		String query = "?active=on&completed=on&failed=on&stopped=on&maxRows=100";
		assertEquals("[]", anonymous("/api/v0/simstatus" + query).asString());

		JsonArray mine = JsonParser.parseString(owner("/api/v0/simstatus" + query).asString()).getAsJsonArray();
		assertEquals(1, mine.size(), mine.toString());   // one simulation, however many jobs
		JsonObject status = mine.get(0).getAsJsonObject();
		assertEquals(rows.nagiosSim.toString(), status.getAsJsonObject("simRep").get("key").getAsString(), status.toString());
		assertEquals("vcellNagios", status.getAsJsonObject("simRep").get("ownerName").getAsString());
		assertTrue(status.has("statusString") && status.has("bStatusActive"), status.toString());

		JsonArray bobs = JsonParser.parseString(nonOwner("/api/v0/simstatus" + query).asString()).getAsJsonArray();
		assertEquals(1, bobs.size(), bobs.toString());
		assertEquals(rows.adminSim.toString(), bobs.get(0).getAsJsonObject().getAsJsonObject("simRep").get("key").getAsString());
	}

	// ---------------------------------------------------------------- a second signed-in user

	@Test
	public void privateModel_notVisibleToNonOwner_untilShared() throws Exception {
		assertV0Error(nonOwner("/api/v0/biomodel/" + bmKey), 404, "biomodel not found");
		assertFalse(nonOwner("/api/v0/biomodel?maxRows=100").asString().contains(bmKey.toString()));
		Response vcml = nonOwner("/api/v0/biomodel/" + bmKey + "/biomodel.vcml");
		assertTrue(vcml.statusCode() == 401 || vcml.statusCode() == 404, vcml.statusCode() + " " + vcml.asString());

		new DatabaseServerImpl(agroalConnectionFactory, agroalConnectionFactory.getKeyFactory()).groupAddUser(
				TestEndpointUtils.vcellNagiosUser, VersionableType.BioModelMetaData, bmKey, TestEndpointUtils.administratorUser.getName(), false);
		Response shared = nonOwner("/api/v0/biomodel/" + bmKey);
		assertEquals(200, shared.statusCode(), shared.asString());
		assertTrue(nonOwner("/api/v0/biomodel?category=shared").asString().contains(bmKey.toString()));
		assertEquals(200, nonOwner("/api/v0/biomodel/" + bmKey + "/biomodel.vcml").statusCode());
		// still not public
		assertV0Error(anonymous("/api/v0/biomodel/" + bmKey), 404, "biomodel not found");
	}

	/** The simulation route reads only the BioModel's own simulations. */
	@Test
	public void simulation_mustBelongToTheBioModel() throws Exception {
		makePublic();
		// another owner's private BioModel, and its simulation
		DatabaseServerImpl db = new DatabaseServerImpl(agroalConnectionFactory, agroalConnectionFactory.getKeyFactory());
		BioModel other = XmlHelper.XMLToBioModel(new XMLSource(db.saveBioModel(TestEndpointUtils.administratorUser,
				new BigString(TestEndpointUtils.getResourceString("/TestVCML.vcml")), null).toString()));
		KeyValue otherSim = other.getSimulations()[0].getVersion().getVersionKey();

		String path = "/api/v0/biomodel/" + bmKey + "/simulation/" + otherSim;
		assertV0Error(anonymous(path), 404, "simulation not found");
		assertV0Error(owner(path), 404, "simulation not found");   // signed in, not the other simulation's owner
		assertV0Error(anonymous("/api/v0/biomodel/" + bmKey + "/simulation/987654321"), 404, "simulation not found");
		// negative control: the BioModel's own simulation is read
		assertEquals(200, anonymous("/api/v0/biomodel/" + bmKey + "/simulation/" + simKey).statusCode());
	}

	@Test
	public void list_maxRowsZero_isDefaultPage() throws Exception {
		makePublic();
		assertEquals(1, JsonParser.parseString(anonymous("/api/v0/biomodel?maxRows=0").asString()).getAsJsonArray().size());
	}

	@Test
	public void modelBrick_malformedId_isV0Error() {
		assertV0Error(anonymous("/api/v0/modelbrick?biomodelid=abc"), 500, "invalid biomodelid 'abc'");
	}

	@Test
	public void simTask_anonymousIsUnauthorized_ownerNoContent() {
		assertV0Error(anonymous("/api/v0/simtask/1"), 401, "Unauthorized (401) - access_token invalid");
		assertEquals(204, owner("/api/v0/simtask/1").statusCode());
	}

	// ---------------------------------------------------------------- results

	@Test
	public void simData_neverRun_isNotFound_anonymousPrivateIsNotFound() {
		// the owner may read it, but it was never submitted
		Response mine = owner("/api/v0/simdata/" + simKey);
		assertEquals(404, mine.statusCode(), mine.asString());
		assertTrue(mine.asString().contains("Simulation with key " + simKey), mine.asString());
		// anonymous: not readable, answered as missing
		assertV0Error(anonymous("/api/v0/simdata/" + simKey), 404, "Simulation with key " + simKey + " not found");
		assertV0Error(anonymous("/api/v0/simdata/" + simKey + "/jobindex/0"), 404, "simulation not found");
	}

	// ---------------------------------------------------------------- ModelBrick

	@Test
	public void modelBrick_noParameters_isServerError_asInVcellApi() {
		Response response = anonymous("/api/v0/modelbrick");
		assertEquals(500, response.statusCode());
		assertTrue(response.asString().contains("expecting 'biomodelid' or 'modelname' in query parameters"), response.asString());
	}

	@Test
	public void modelBrick_publicModel_isHtmlFragment() throws Exception {
		makePublic();
		Response response = anonymous("/api/v0/modelbrick?biomodelid=" + bmKey);
		assertEquals(200, response.statusCode(), response.asString());
		assertTrue(response.contentType().startsWith("text/html"));
		assertTrue(response.asString().startsWith("<strong>Compartments, Species, Reactions</strong><br/>"), response.asString());
	}

	// ---------------------------------------------------------------- the pages (#2658 step 2)

	static final String BROWSER = "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8";

	private Response page(String path, boolean signedIn) {
		return (signedIn ? given().auth().oauth2(aliceToken()) : given()).header("Accept", BROWSER).when().get(path);
	}

	private static String html(Response response, int status) {
		assertEquals(status, response.statusCode(), response.asString());
		assertEquals("text/html;charset=UTF-8", response.contentType().replace(" ", ""));
		return response.asString();
	}

	@Test
	public void pages_bioModels() {
		String list = html(page("/api/v0/biomodel?category=mine", true), 200);
		assertTrue(list.contains("TestBioModel"), list);
		assertTrue(list.contains("/api/v0/biomodel/" + bmKey), list);
		// negative control: anonymous does not see the private BioModel
		assertFalse(html(page("/api/v0/biomodel", false), 200).contains("TestBioModel"));
		// as vcell-api: a malformed date still renders the page, marked, with 400
		assertTrue(html(page("/api/v0/biomodel?savedLow=bad", false), 400).contains("Error"));

		String one = html(page("/api/v0/biomodel/" + bmKey, true), 200);
		assertTrue(one.contains("TestBioModel"), one);
		// errors are vcell-api's text, not a page
		assertV0Error(page("/api/v0/biomodel/" + bmKey, false), 404, "biomodel not found");
	}

	/** A query value the list page echoes into its form is written as text. */
	@Test
	public void pages_escapeMarkup() {
		Response response = given().header("Accept", BROWSER).queryParam("bmName", V0PagesTest.MARKUP).when().get("/api/v0/biomodel");
		String list = html(response, 200);
		assertTrue(list.contains("value='" + V0PagesTest.MARKUP_ESCAPED + "'"), list);
		assertFalse(list.contains("<b>x</b>"), list);
	}

	@Test
	public void pages_simulation() {
		String sim = html(page("/api/v0/biomodel/" + bmKey + "/simulation/" + simKey, true), 200);
		assertTrue(sim.contains(simKey.toString()), sim);
		// the script's JSON is a JavaScript string, not HTML-escaped text
		assertTrue(sim.contains("JSON.parse(\"{\\\""), sim);
		assertFalse(sim.contains("JSON.parse(\"{\\&quot;"), sim);
		assertV0Error(page("/api/v0/biomodel/" + bmKey + "/simulation/" + simKey, false), 401, "not authorized");
	}

	@Test
	public void pages_publications() {
		String list = html(page("/api/v0/publication", false), 200);
		assertTrue(list.contains("<title>Publications</title>"), list);
		assertV0Error(page("/api/v0/publication/987654321", false), 404, "publication not found");
	}

	@Test
	public void pages_jobs() {
		assertTrue(html(page("/api/v0/simstatus?active=on&completed=on", true), 200).contains("<html>"));
		assertTrue(html(page("/api/v0/simtask?completed=on&maxRows=5", false), 200).contains("<html>"));
	}

	/** As vcell-api: a simulation without results renders the page without its data, with 200 (crawlers walk it). */
	@Test
	public void pages_simData_withoutResults() {
		String html = html(page("/api/v0/simdata/" + simKey, false), 200);
		assertTrue(html.contains("<title>Simulation Tasks</title>"), html);   // simdata.ftl's title, as on dev
		assertTrue(html.contains("No Data"), html);   // the template's branch for no results
		// the values page has no such leniency
		assertV0Error(page("/api/v0/simdata/" + simKey + "/jobindex/0", false), 404, "simulation not found");
	}

	// ---------------------------------------------------------------- not in the OpenAPI document

	@Test
	public void openApi_hasNoV0Paths() {
		String spec = given().queryParam("format", "json").when().get("/q/openapi").asString();
		assertTrue(spec.contains("/api/v2/"), "the OpenAPI document was not read");
		assertFalse(spec.contains("\"/api/v0/biomodel"), "a ported v0 route is in the OpenAPI document");
		assertFalse(spec.contains("\"/api/v0/simdata"));
		assertFalse(spec.contains("\"/api/v0/publication"));
	}
}
