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

/**
 * Routes that generate rule-based math run BioNetGen (perl and {@code ${vcell.installDir}/bionetgen/BNG2.pl}). Without
 * it the simulation route still answers, but lists the raw math constants with no {@code modelSymbol*} fields, and
 * the SBML route fails on the missing {@code vcell.installDir} instead of naming the reaction rules (#2658). The
 * fixture is the published biomodel_274672138 from vcell-core's tests: Application0 is rule-based.
 */
@QuarkusTest
public class V0RuleBasedTest {

	private static final String RULE_BASED_APP = "Application0";

	@ConfigProperty(name = "quarkus.http.test-port")
	Integer testPort;

	@Inject
	AgroalConnectionFactory agroalConnectionFactory;

	KeycloakTestClient keycloakClient = new KeycloakTestClient();

	private KeyValue bmKey;
	private KeyValue ruleBasedSimKey;

	@BeforeAll
	public static void setupConfig() {
		PropertyLoader.setConfigProvider(new CDIVCellConfigProvider());
	}

	@BeforeEach
	public void saveBioModel() throws Exception {
		ApiClient alice = TestEndpointUtils.createAuthenticatedAPIClient(keycloakClient, testPort, TestEndpointUtils.TestOIDCUsers.alice);
		TestEndpointUtils.mapApiClientToNagios(alice);
		DatabaseServerImpl db = new DatabaseServerImpl(agroalConnectionFactory, agroalConnectionFactory.getKeyFactory());
		// the fixture's SpringSaLaD application fails whole-document validation (its species and molecular types are
		// named differently), which SBML export checks before the application type, so drop it
		BioModel fixture = XmlHelper.XMLToBioModel(new XMLSource(TestEndpointUtils.getResourceString("/RuleBasedVCML.vcml")));
		for (SimulationContext sc : fixture.getSimulationContexts()) {
			if (sc.getApplicationType() == SimulationContext.Application.SPRINGSALAD) {
				for (Simulation sim : sc.getSimulations()) fixture.removeSimulation(sim);
				fixture.removeSimulationContext(sc);
			}
		}
		String vcml = XmlHelper.bioModelToXML(fixture);
		BigString saved = db.saveBioModel(TestEndpointUtils.vcellNagiosUser, new BigString(vcml), null);
		BioModel bioModel = XmlHelper.XMLToBioModel(new XMLSource(saved.toString()));
		bmKey = bioModel.getVersion().getVersionKey();
		Simulation[] sims = bioModel.getSimulationContext(RULE_BASED_APP).getSimulations();
		assertTrue(bioModel.getSimulationContext(RULE_BASED_APP).isRuleBased(), "fixture: " + RULE_BASED_APP + " is rule-based");
		ruleBasedSimKey = sims[0].getVersion().getVersionKey();
	}

	@AfterEach
	public void cleanup() throws Exception {
		TestEndpointUtils.removeAllMappings(agroalConnectionFactory);
		TestEndpointUtils.clearAllBioModelEntries(agroalConnectionFactory);
	}

	private Response owner(String path) {
		return given().auth().oauth2(keycloakClient.getAccessToken("alice")).when().get(path);
	}

	@Test
	public void simulation_ruleBased_parametersNameTheirModelSymbols() {
		Response response = owner("/api/v0/biomodel/" + bmKey + "/simulation/" + ruleBasedSimKey);
		assertEquals(200, response.statusCode(), response.asString());
		JsonObject sim = JsonParser.parseString(response.asString()).getAsJsonObject();
		JsonArray parameters = sim.getAsJsonArray("parameters");
		assertNotNull(parameters, response.asString());
		assertTrue(parameters.size() > 0, response.asString());
		int withModelSymbol = 0;
		for (JsonElement p : parameters) {
			if (p.getAsJsonObject().has("modelSymbolName")) withModelSymbol++;
		}
		// the math was generated (BioNetGen ran), so the parameters map back to the model's symbols
		assertTrue(withModelSymbol > 0, "no parameter names a model symbol: " + parameters);
	}

	@Test
	public void sbml_ruleBased_isRefusedForItsRules() {
		Response response = owner("/api/v0/biomodel/" + bmKey + "/biomodel.sbml?appname="
				+ URLEncoder.encode(RULE_BASED_APP, StandardCharsets.UTF_8));
		assertEquals(500, response.statusCode(), response.asString());
		String body = response.asString();
		assertTrue(body.contains("has reaction rules, SBML Export is not supported"), body);
	}
}
