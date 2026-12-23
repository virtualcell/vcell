package org.vcell.restq.v2.meta;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import cbit.vcell.resource.PropertyLoader;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.keycloak.client.KeycloakTestClient;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.vcell.api.dto.meta.Capabilities;
import org.vcell.restclient.ApiClient;
import org.vcell.restclient.api.ServerApi;
import org.vcell.restq.TestEndpointUtils;
import org.vcell.restq.TestEndpointUtils.TestOIDCUsers;
import org.vcell.restq.config.CDIVCellConfigProvider;

/**
 * {@code GET /api/v2/capabilities} through the generated Java client (docs/api-style-guide.md §3.1.1), which
 * returns the vcell-api-dto record itself (§2.2): what the desktop will read once per session (D-16).
 */
@QuarkusTest
public class CapabilitiesApiTest {

    static final Capabilities EXPECTED = new Capabilities("8.0.0", List.of(Capabilities.AREA_CORE, Capabilities.AREA_DATA),
            List.of(Capabilities.FEATURE_DATA_DATASET_INFO, Capabilities.FEATURE_DATA_EXPORTS,
                    Capabilities.FEATURE_DATA_FENICS_BUNDLE,
                    Capabilities.FEATURE_DATA_FIELD_DATA, Capabilities.FEATURE_DATA_FIELD_VALUES,
                    Capabilities.FEATURE_DATA_MESH, Capabilities.FEATURE_DATA_NONSPATIAL,
                    Capabilities.FEATURE_DATA_PARTICLES, Capabilities.FEATURE_DATA_POST_PROCESSING,
                    Capabilities.FEATURE_DATA_TIME_SERIES,
                    Capabilities.FEATURE_DATA_VTU,
                    Capabilities.FEATURE_DICTIONARY_REACTIONS, Capabilities.FEATURE_DICTIONARY_SPECIES,
                    Capabilities.FEATURE_DOCUMENTS_ACCESS,
                    Capabilities.FEATURE_DOCUMENTS_CURATION, Capabilities.FEATURE_DOCUMENTS_GEOMETRIES,
                    Capabilities.FEATURE_DOCUMENTS_REFERENCES, Capabilities.FEATURE_DOCUMENTS_VERSION_NAMES,
                    Capabilities.FEATURE_SIMULATIONS_RUNS,
                    Capabilities.FEATURE_SUPPORT_ERROR_REPORTS, Capabilities.FEATURE_USERS_ME, Capabilities.FEATURE_USERS_PREFERENCES));

    @ConfigProperty(name = "quarkus.http.test-port")
    Integer testPort;

    final KeycloakTestClient keycloakClient = new KeycloakTestClient();

    @BeforeAll
    public static void setupConfig() {
        PropertyLoader.setConfigProvider(new CDIVCellConfigProvider());
    }

    /**
     * The generated client's default Jackson configuration, which the desktop reads responses with
     * ({@code VCellApiClient.createDefaultQuarkusClient}). Not {@link TestEndpointUtils}'s clients: they replace it
     * with {@code CustomObjectMapper}, which fails on unknown fields.
     */
    private static ObjectMapper clientMapper() {
        return new ApiClient().getObjectMapper();
    }

    @Test
    public void anAnonymousClientReadsTheRecord() throws Exception {
        ServerApi anonymous = new ServerApi(TestEndpointUtils.createUnAuthenticatedAPIClient(testPort));
        Capabilities capabilities = anonymous.getCapabilities();
        assertEquals(EXPECTED, capabilities);
        assertTrue(capabilities.servesArea(Capabilities.AREA_CORE));
        assertTrue(capabilities.offersFeatureGroup(Capabilities.FEATURE_USERS_PREFERENCES));
    }

    @Test
    public void aSignedInClientReadsTheSameRecord() throws Exception {
        ServerApi signedIn = new ServerApi(TestEndpointUtils.createAuthenticatedAPIClient(keycloakClient, testPort, TestOIDCUsers.bob));
        assertEquals(EXPECTED, signedIn.getCapabilities());
    }

    @Test
    public void theRecordRoundTripsThroughTheClientsJson() throws Exception {
        ObjectMapper mapper = clientMapper();
        assertEquals(EXPECTED, mapper.readValue(mapper.writeValueAsString(EXPECTED), Capabilities.class));
        Capabilities noVersion = new Capabilities(null, List.of(Capabilities.AREA_CORE), List.of());
        assertEquals(noVersion, mapper.readValue(mapper.writeValueAsString(noVersion), Capabilities.class));
    }

    @Test
    public void aClientIgnoresFieldsAndIdentifiersItDoesNotKnow() throws Exception {
        // additive evolution (§6.1): a newer server's answer still reads in this client
        String newer = "{\"serverVersion\":\"9.0.0\",\"areas\":[\"core\",\"data\"],"
                + "\"featureGroups\":[\"simulations.runs\",\"users.preferences\"],\"somethingNew\":{\"x\":1}}";
        Capabilities c = clientMapper().readValue(newer, Capabilities.class);
        assertTrue(c.offersFeatureGroup(Capabilities.FEATURE_USERS_PREFERENCES));
        assertTrue(c.servesArea(Capabilities.AREA_DATA));
    }
}
