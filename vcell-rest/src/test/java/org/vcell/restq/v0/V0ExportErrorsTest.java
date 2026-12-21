package org.vcell.restq.v0;

import cbit.vcell.biomodel.BioModel;
import cbit.vcell.mapping.SimulationContext;
import cbit.vcell.modeldb.DatabaseServerImpl;
import cbit.vcell.resource.PropertyLoader;
import cbit.vcell.solver.Simulation;
import cbit.vcell.xml.XMLSource;
import cbit.vcell.xml.XmlHelper;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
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
import org.vcell.util.BigString;
import org.vcell.util.document.KeyValue;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import static io.restassured.RestAssured.given;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertFalse;
import java.io.PrintWriter;
import java.io.StringWriter;
import org.vcell.model.rbm.RbmNetworkGenerator;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

/**
 * The model exports' answers for a BioModel or application that isn't there, and BNGL per application (vcell-ai's
 * findings on the v0 port, 2026-12-21). vcell-api answered 500 for a missing or unreadable BioModel on .sbml and .bngl
 * (and named the internal anonymous user), ignored {@code appname} on .bngl (always the first application), and threw
 * a NullPointerException for an unknown {@code appname} on .sbml. The fixture is RuleBasedVCML.vcml, saved private:
 * Application0 is rule-based (BNGL ends in simulate_nf), "Copy of Application0" deterministic (generate_network).
 */
@QuarkusTest
public class V0ExportErrorsTest {

	private static final String FIRST_APP = "Application0";
	private static final String OTHER_APP = "Copy of Application0";

	@ConfigProperty(name = "quarkus.http.test-port")
	Integer testPort;

	@Inject
	AgroalConnectionFactory agroalConnectionFactory;

	KeycloakTestClient keycloakClient = new KeycloakTestClient();

	private KeyValue bmKey;
	private BioModel saved;

	@BeforeAll
	public static void setupConfig() {
		PropertyLoader.setConfigProvider(new CDIVCellConfigProvider());
	}

	@BeforeEach
	public void saveBioModel() throws Exception {
		ApiClient alice = TestEndpointUtils.createAuthenticatedAPIClient(keycloakClient, testPort, TestEndpointUtils.TestOIDCUsers.alice);
		TestEndpointUtils.mapApiClientToNagios(alice);
		DatabaseServerImpl db = new DatabaseServerImpl(agroalConnectionFactory, agroalConnectionFactory.getKeyFactory());
		String vcml = TestEndpointUtils.getResourceString("/RuleBasedVCML.vcml");
		BigString stored = db.saveBioModel(TestEndpointUtils.vcellNagiosUser, new BigString(vcml), null);
		saved = XmlHelper.XMLToBioModel(new XMLSource(stored.toString()));
		bmKey = saved.getVersion().getVersionKey();
		assertEquals(FIRST_APP, saved.getSimulationContext(0).getName(), "fixture: the first application");
	}

	@AfterEach
	public void cleanup() throws Exception {
		TestEndpointUtils.removeAllMappings(agroalConnectionFactory);
		TestEndpointUtils.clearAllBioModelEntries(agroalConnectionFactory);
	}

	private Response owner(String path) {
		return given().auth().oauth2(keycloakClient.getAccessToken("alice")).when().get(path);
	}

	private Response anonymous(String path) {
		return given().when().get(path);
	}

	// appname as a query parameter, so RestAssured encodes it once (a pre-encoded "+" for a space became "%2B")
	private Response owner(String path, String appName) {
		return given().auth().oauth2(keycloakClient.getAccessToken("alice")).queryParam("appname", appName).when().get(path);
	}

	private Response anonymous(String path, String appName) {
		return given().queryParam("appname", appName).when().get(path);
	}

	private String expectedBngl(String appName) {
		StringWriter bngl = new StringWriter();
		RbmNetworkGenerator.writeBngl(saved.getSimulationContext(appName), new PrintWriter(bngl), false, true);
		return bngl.toString();
	}

	@Test
	public void privateBioModel_anonymous_exportsAre404() {
		String base = "/api/v0/biomodel/" + bmKey;
		// control: the VCML of a model the caller can't read was already a 404
		assertEquals(404, anonymous(base + "/biomodel.vcml").statusCode());
		for (String export : new String[] {"/biomodel.sbml", "/biomodel.bngl"}) {
			for (Response response : new Response[] {anonymous(base + export), anonymous(base + export, FIRST_APP)}) {
				assertEquals(404, response.statusCode(), export + ": " + response.asString());
				assertFalse(response.asString().contains("VOID_VCELL_USER"), export + ": " + response.asString());
			}
		}
	}

	@Test
	public void missingBioModel_exportsAre404() {
		for (String export : new String[] {"/biomodel.vcml", "/biomodel.sbml", "/biomodel.bngl"}) {
			Response response = owner("/api/v0/biomodel/999999999" + export);
			assertEquals(404, response.statusCode(), export + ": " + response.asString());
		}
	}

	@Test
	public void bngl_isWrittenForTheNamedApplication() {
		String first = expectedBngl(FIRST_APP);
		String other = expectedBngl(OTHER_APP);
		assertNotEquals(first, other, "fixture: the two applications' BNGL differ");

		Response named = owner("/api/v0/biomodel/" + bmKey + "/biomodel.bngl", OTHER_APP);
		assertEquals(200, named.statusCode(), named.asString());
		assertEquals(other, named.asString());
		// no appname: the first application, as before
		Response unnamed = owner("/api/v0/biomodel/" + bmKey + "/biomodel.bngl");
		assertEquals(200, unnamed.statusCode(), unnamed.asString());
		assertEquals(first, unnamed.asString());
	}

	@Test
	public void unknownApplication_is404() {
		for (String export : new String[] {"/biomodel.sbml", "/biomodel.bngl"}) {
			Response response = owner("/api/v0/biomodel/" + bmKey + export, "No such application");
			assertEquals(404, response.statusCode(), export + ": " + response.asString());
			assertTrue(response.asString().contains("application not found"), export + ": " + response.asString());
		}
	}
}
