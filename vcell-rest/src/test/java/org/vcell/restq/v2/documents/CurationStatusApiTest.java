package org.vcell.restq.v2.documents;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import cbit.vcell.biomodel.BioModel;
import cbit.vcell.mathmodel.MathModel;
import cbit.vcell.modeldb.DatabaseServerImpl;
import cbit.vcell.mongodb.VCMongoMessage;
import cbit.vcell.resource.PropertyLoader;
import cbit.vcell.xml.XMLSource;
import cbit.vcell.xml.XmlHelper;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.keycloak.client.KeycloakTestClient;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.parser.OpenAPIV3Parser;
import jakarta.inject.Inject;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.vcell.api.dto.documents.CurationState;
import org.vcell.api.dto.documents.CurationStatus;
import org.vcell.restclient.ApiClient;
import org.vcell.restclient.ApiException;
import org.vcell.restclient.api.BioModelsApi;
import org.vcell.restclient.api.MathModelsApi;
import org.vcell.restq.TestEndpointUtils;
import org.vcell.restq.TestEndpointUtils.TestOIDCUsers;
import org.vcell.restq.config.CDIVCellConfigProvider;
import org.vcell.restq.db.AgroalConnectionFactory;
import org.vcell.restq.services.BioModelRestService;
import org.vcell.util.BigString;
import org.vcell.util.document.User;
import org.vcell.util.document.VersionableType;

/**
 * The curation endpoints (#9-#12) through the generated Java client (docs/api-style-guide.md §3.1.1), which works on
 * the vcell-api-dto records (§2.2), and the optional sign-in the committed spec declares on the reads, so generated
 * clients send the owner's token (as {@code RunStatusOptionalSecurityTest} does for the run-status reads).
 */
@QuarkusTest
public class CurationStatusApiTest {

    static final User NAGIOS = TestEndpointUtils.vcellNagiosUser;

    @ConfigProperty(name = "quarkus.http.test-port")
    Integer testPort;

    @Inject
    AgroalConnectionFactory agroalConnectionFactory;

    @Inject
    BioModelRestService bioModelRestService;

    final KeycloakTestClient keycloakClient = new KeycloakTestClient();

    private static boolean previousMongoEnabled;

    @BeforeAll
    public static void setupConfig() {
        PropertyLoader.setConfigProvider(new CDIVCellConfigProvider());
        previousMongoEnabled = VCMongoMessage.enabled;
        VCMongoMessage.enabled = false;
    }

    @AfterAll
    public static void restoreConfig() {
        VCMongoMessage.enabled = previousMongoEnabled;
    }

    @BeforeEach
    @AfterEach
    public void cleanup() throws Exception {
        TestEndpointUtils.removeAllMappings(agroalConnectionFactory);
        TestEndpointUtils.clearAllBioModelEntries(agroalConnectionFactory);
    }

    private ApiClient bob() throws ApiException {
        ApiClient bob = TestEndpointUtils.createAuthenticatedAPIClient(keycloakClient, testPort, TestOIDCUsers.bob);
        TestEndpointUtils.mapApiClientToNagios(bob);
        return bob;
    }

    private DatabaseServerImpl databaseServer() throws Exception {
        return new DatabaseServerImpl(agroalConnectionFactory, agroalConnectionFactory.getKeyFactory());
    }

    @Test
    public void theOwnerArchivesABioModelAndAnAnonymousClientReadsItsState() throws Exception {
        BioModel model = TestEndpointUtils.getTestBioModel();
        model.setName("CurationStatusApi " + System.nanoTime());
        String id = bioModelRestService.save(NAGIOS, XmlHelper.bioModelToXML(model), null, null).getVersion().getVersionKey().toString();
        BioModelsApi owner = new BioModelsApi(bob());

        assertEquals(new CurationStatus(CurationState.CURRENT), owner.getBioModelCurationStatus(id));
        assertEquals(new CurationStatus(CurationState.ARCHIVED), owner.replaceBioModelCurationStatus(id, new CurationStatus(CurationState.ARCHIVED)));
        assertEquals(new CurationStatus(CurationState.ARCHIVED), owner.replaceBioModelCurationStatus(id, new CurationStatus(CurationState.ARCHIVED)));
        ApiException refused = assertThrows(ApiException.class,
                () -> owner.replaceBioModelCurationStatus(id, new CurationStatus(CurationState.PUBLISHED)));
        assertEquals(409, refused.getCode());
        assertTrue(refused.getResponseBody().contains("curation-transition"), refused.getResponseBody());

        // (the 404 an anonymous caller gets while it is private is CurationStatusResourceTest's; asking here first
        // would leave AccessPolicy's cached decision in place for its TTL)
        BioModelsApi anonymous = new BioModelsApi(TestEndpointUtils.createUnAuthenticatedAPIClient(testPort));
        databaseServer().groupSetPublic(NAGIOS, VersionableType.BioModelMetaData, new org.vcell.util.document.KeyValue(id));
        assertEquals(new CurationStatus(CurationState.ARCHIVED), anonymous.getBioModelCurationStatus(id));
    }

    @Test
    public void theOwnerArchivesAMathModel() throws Exception {
        MathModel model = TestEndpointUtils.getTestMathModel();
        model.setName("CurationStatusApi " + System.nanoTime());
        MathModel saved = XmlHelper.XMLToMathModel(new XMLSource(databaseServer().saveMathModel(NAGIOS,
                new BigString(XmlHelper.mathModelToXML(model)), null).toString()));
        String id = saved.getVersion().getVersionKey().toString();
        MathModelsApi owner = new MathModelsApi(bob());

        assertEquals(new CurationStatus(CurationState.CURRENT), owner.getMathModelCurationStatus(id));
        assertEquals(new CurationStatus(CurationState.ARCHIVED), owner.replaceMathModelCurationStatus(id, new CurationStatus(CurationState.ARCHIVED)));
        assertEquals(409, assertThrows(ApiException.class,
                () -> owner.replaceMathModelCurationStatus(id, new CurationStatus(CurationState.CURRENT))).getCode());
    }

    /** The reads declare optional sign-in, {@code security: [{openId: []}, {}]}; the writes require it. */
    @Test
    public void theReadsDeclareOptionalSignInAndTheWritesRequireIt() throws Exception {
        OpenAPI spec = new OpenAPIV3Parser().read(Path.of("../tools/openapi.yaml").toAbsolutePath().toString());
        for (String path : List.of("/api/v2/biomodels/{bioModelId}/curation-status", "/api/v2/mathmodels/{mathModelId}/curation-status")) {
            List<SecurityRequirement> read = spec.getPaths().get(path).getGet().getSecurity();
            assertEquals(2, read.size(), path + ": " + read);
            assertEquals(List.of(), read.get(0).get("openId"), path);
            assertTrue(read.get(1).isEmpty(), path + ": {} keeps anonymous reads allowed");
            List<SecurityRequirement> write = spec.getPaths().get(path).getPut().getSecurity();
            assertEquals(1, write.size(), path + ": " + write);
        }
        String python = Files.readString(Path.of("../python-restclient/vcell_client/api/bio_models_api.py"));
        int serializer = python.indexOf("def _get_bio_model_curation_status_serialize(");
        assertTrue(serializer >= 0, "no serializer for the read");
        int auth = python.indexOf("_auth_settings: List[str] = [", serializer);
        assertTrue(python.substring(auth, python.indexOf("]", auth + 30)).contains("'openId'"),
                "the generated Python client sends the token on the read");
    }
}
