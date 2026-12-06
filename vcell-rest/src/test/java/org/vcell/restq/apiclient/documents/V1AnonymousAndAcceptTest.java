package org.vcell.restq.apiclient.documents;

import cbit.vcell.mathmodel.MathModel;
import cbit.vcell.resource.PropertyLoader;
import cbit.vcell.xml.XMLSource;
import cbit.vcell.xml.XmlHelper;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.keycloak.client.KeycloakTestClient;
import jakarta.inject.Inject;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.junit.jupiter.api.*;
import org.vcell.restclient.ApiClient;
import org.vcell.restclient.api.BioModelResourceApi;
import org.vcell.restclient.api.MathModelResourceApi;
import org.vcell.restq.TestEndpointUtils;
import org.vcell.restq.config.CDIVCellConfigProvider;
import org.vcell.restq.db.AgroalConnectionFactory;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.sql.Connection;

/**
 * Two v1 500s: an anonymous GET of a MathModel (null user reached DbDriver, #2458), and an unsupported
 * {@code Accept} header (NotAcceptableException turned into 500 by the catch-all mapper, #2459).
 */
@QuarkusTest
public class V1AnonymousAndAcceptTest {
    @ConfigProperty(name = "quarkus.http.test-port")
    Integer testPort;

    @Inject
    AgroalConnectionFactory agroalConnectionFactory;

    KeycloakTestClient keycloakClient = new KeycloakTestClient();
    private ApiClient aliceAPIClient;
    private final HttpClient http = HttpClient.newHttpClient();

    @BeforeAll
    public static void setupConfig() {
        PropertyLoader.setConfigProvider(new CDIVCellConfigProvider());
    }

    @BeforeEach
    public void createClient() throws Exception {
        aliceAPIClient = TestEndpointUtils.createAuthenticatedAPIClient(keycloakClient, testPort, TestEndpointUtils.TestOIDCUsers.alice);
        TestEndpointUtils.mapApiClientToAdmin(aliceAPIClient);
    }

    @AfterEach
    public void cleanup() throws Exception {
        TestEndpointUtils.removeAllMappings(agroalConnectionFactory);
        TestEndpointUtils.clearAllBioModelEntries(agroalConnectionFactory);
    }

    private HttpResponse<String> get(String path, String accept) throws Exception {
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create("http://localhost:" + testPort + path));
        if (accept != null) b.header("Accept", accept);
        return http.send(b.build(), HttpResponse.BodyHandlers.ofString());
    }

    private String saveMathModel() throws Exception {
        String vcml = new MathModelResourceApi(aliceAPIClient)
                .saveMathModel(TestEndpointUtils.getResourceString("/TestMath.vcml"), "AnonTest", null);
        MathModel m = XmlHelper.XMLToMathModel(new XMLSource(vcml));
        return m.getVersion().getVersionKey().toString();
    }

    private void setPublic(String table, String id) throws Exception {
        try (Connection c = agroalConnectionFactory.getConnection(new Object())) {
            c.prepareStatement("UPDATE " + table + " SET privacy = 0 WHERE id = " + id).executeUpdate();
            c.commit();
        }
    }

    @Test
    public void anonymousMathModelGet() throws Exception {
        String id = saveMathModel();

        // private model: never a 500, and no content
        HttpResponse<String> priv = get("/api/v1/mathModel/" + id, "application/xml");
        Assertions.assertTrue(priv.statusCode() == 401 || priv.statusCode() == 403 || priv.statusCode() == 404,
                "private model, anonymous: " + priv.statusCode() + " " + priv.body());
        HttpResponse<String> privSummary = get("/api/v1/mathModel/summary/" + id, "application/json");
        Assertions.assertTrue(privSummary.statusCode() >= 401 && privSummary.statusCode() <= 404,
                "private summary, anonymous: " + privSummary.statusCode());

        setPublic("vc_mathmodel", id);
        HttpResponse<String> pub = get("/api/v1/mathModel/" + id, "application/xml");
        Assertions.assertEquals(200, pub.statusCode(), pub.body());
        Assertions.assertTrue(pub.body().contains("MathModel"));
        Assertions.assertEquals(200, get("/api/v1/mathModel/summary/" + id, "application/json").statusCode());
        Assertions.assertEquals(200, get("/api/v1/mathModel/summaries", "application/json").statusCode());
    }

    @Test
    public void unsupportedAcceptIs406() throws Exception {
        String bioVcml = new BioModelResourceApi(aliceAPIClient)
                .saveBioModel(XmlHelper.bioModelToXML(TestEndpointUtils.getTestBioModel()), null, null);
        String id = XmlHelper.XMLToBioModel(new XMLSource(bioVcml)).getVersion().getVersionKey().toString();
        setPublic("vc_biomodel", id);

        String path = "/api/v1/bioModel/" + id + "/vcml_download";
        Assertions.assertEquals(200, get(path, null).statusCode());
        Assertions.assertEquals(200, get(path, "*/*").statusCode());
        for (String accept : new String[]{"application/xml", "application/json", "text/plain"}) {
            Assertions.assertEquals(406, get(path, accept).statusCode(), "Accept: " + accept);
        }
    }
}
