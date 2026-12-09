package org.vcell.restq.apiclient.documents;

import cbit.image.VCImage;
import cbit.vcell.geometry.Geometry;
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
import org.vcell.restclient.api.GeometryResourceApi;
import org.vcell.restclient.api.MathModelResourceApi;
import org.vcell.restclient.api.VcImageResourceApi;
import org.vcell.restq.TestEndpointUtils;
import org.vcell.restq.config.CDIVCellConfigProvider;
import org.vcell.restq.db.AgroalConnectionFactory;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.sql.Connection;
import java.sql.PreparedStatement;

/**
 * Anonymous v1 reads of BioModel, MathModel, Geometry and Image summaries. They answered 500: the anonymous caller
 * reached {@code DbDriver.getVersionableInfos} as a null user, which it refuses, and the image XML read reached
 * {@code DatabasePolicySQL.enforceOwnershipSelect} as null. Each test checks both sides: a private document is
 * neither listed nor readable without a login, and the same document once public is.
 */
@QuarkusTest
public class V1AnonymousSummariesTest {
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

    /**
     * An anonymous GET: no Authorization header. Summary reads ask for JSON, as the generated clients do (the image
     * summary endpoints declare no media type); document reads send no Accept header.
     */
    private HttpResponse<String> anonymousGet(String path) throws Exception {
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create("http://localhost:" + testPort + path));
        if (path.contains("summar")) {
            request.header("Accept", "application/json");
        }
        return http.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    private void setPublic(String table, String id) throws Exception {
        try (Connection c = agroalConnectionFactory.getConnection(new Object());
             PreparedStatement ps = c.prepareStatement("UPDATE " + table + " SET privacy = 0 WHERE id = ?")) {
            ps.setLong(1, Long.parseLong(id));
            Assertions.assertEquals(1, ps.executeUpdate());
            c.commit();
        }
    }

    private static String versionKeyJson(String id) {
        return "\"versionKey\":\"" + id + "\"";
    }

    private static void assertRefused(HttpResponse<String> response, String what) {
        int status = response.statusCode();
        Assertions.assertTrue(status == 401 || status == 403 || status == 404,
                what + ": expected 401/403/404, got " + status + " " + response.body());
    }

    private static void assertListed(boolean expected, HttpResponse<String> list, String id, String what) {
        Assertions.assertEquals(200, list.statusCode(), what + ": " + list.body());
        Assertions.assertEquals(expected, list.body().contains(versionKeyJson(id)), what + ": " + list.body());
    }

    @Test
    public void bioModel() throws Exception {
        String vcml = new BioModelResourceApi(aliceAPIClient)
                .saveBioModel(XmlHelper.bioModelToXML(TestEndpointUtils.getTestBioModel()), null, null);
        String id = XmlHelper.XMLToBioModel(new XMLSource(vcml)).getVersion().getVersionKey().toString();
        // the owner sees it: the anonymous checks below are about access, not about a missing row
        Assertions.assertTrue(new BioModelResourceApi(aliceAPIClient).getBioModelSummaries(true).stream()
                .anyMatch(s -> id.equals(s.getVersion().getVersionKey())));

        // private: not listed, not readable
        assertListed(false, anonymousGet("/api/v1/bioModel/summaries"), id, "private, summaries");
        assertListed(false, anonymousGet("/api/v1/bioModel/summaries?includePublicAndShared=false"), id, "private, own summaries");
        assertRefused(anonymousGet("/api/v1/bioModel/" + id + "/summary"), "private, summary");
        assertRefused(anonymousGet("/api/v1/bioModel/" + id + "/vcml_download"), "private, vcml");

        setPublic("vc_biomodel", id);
        assertListed(true, anonymousGet("/api/v1/bioModel/summaries"), id, "public, summaries");
        HttpResponse<String> summary = anonymousGet("/api/v1/bioModel/" + id + "/summary");
        Assertions.assertEquals(200, summary.statusCode(), summary.body());
        Assertions.assertTrue(summary.body().contains(versionKeyJson(id)), summary.body());
        // an anonymous caller owns nothing
        assertListed(false, anonymousGet("/api/v1/bioModel/summaries?includePublicAndShared=false"), id, "public, own summaries");
    }

    @Test
    public void mathModel() throws Exception {
        String vcml = new MathModelResourceApi(aliceAPIClient)
                .saveMathModel(TestEndpointUtils.getResourceString("/TestMath.vcml"), "AnonSummaries", null);
        MathModel mathModel = XmlHelper.XMLToMathModel(new XMLSource(vcml));
        String id = mathModel.getVersion().getVersionKey().toString();

        assertListed(false, anonymousGet("/api/v1/mathModel/summaries"), id, "private, summaries");
        assertRefused(anonymousGet("/api/v1/mathModel/summary/" + id), "private, summary");
        assertRefused(anonymousGet("/api/v1/mathModel/" + id), "private, vcml");

        setPublic("vc_mathmodel", id);
        assertListed(true, anonymousGet("/api/v1/mathModel/summaries"), id, "public, summaries");
        HttpResponse<String> summary = anonymousGet("/api/v1/mathModel/summary/" + id);
        Assertions.assertEquals(200, summary.statusCode(), summary.body());
        Assertions.assertEquals(200, anonymousGet("/api/v1/mathModel/" + id).statusCode());
    }

    @Test
    public void geometry() throws Exception {
        String vcml = new GeometryResourceApi(aliceAPIClient)
                .saveGeometry(TestEndpointUtils.getResourceString("/TestGeometry.vcml"), "AnonSummaries");
        Geometry geometry = XmlHelper.XMLToGeometry(new XMLSource(vcml));
        String id = geometry.getVersion().getVersionKey().toString();

        assertListed(false, anonymousGet("/api/v1/geometry/summaries"), id, "private, summaries");
        assertRefused(anonymousGet("/api/v1/geometry/summary/" + id), "private, summary");
        assertRefused(anonymousGet("/api/v1/geometry/" + id), "private, vcml");

        setPublic("vc_geometry", id);
        assertListed(true, anonymousGet("/api/v1/geometry/summaries"), id, "public, summaries");
        HttpResponse<String> xml = anonymousGet("/api/v1/geometry/" + id);
        Assertions.assertEquals(200, xml.statusCode(), xml.body());
        // GET /geometry/summary/{id} reads the owner's own geometries only (DatabaseServerImpl.getGeometryInfo),
        // for a signed-in non-owner too; for an anonymous caller that is a 404, never a 500
        Assertions.assertNotEquals(500, anonymousGet("/api/v1/geometry/summary/" + id).statusCode());
    }

    @Test
    public void image() throws Exception {
        String vcml = new VcImageResourceApi(aliceAPIClient)
                .saveImageVCML(TestEndpointUtils.getResourceString("/TestVCImage.vcml"), "AnonSummaries");
        VCImage image = XmlHelper.XMLToImage(vcml);
        String id = image.getVersion().getVersionKey().toString();

        assertListed(false, anonymousGet("/api/v1/image/summaries"), id, "private, summaries");
        assertRefused(anonymousGet("/api/v1/image/summary/" + id), "private, summary");
        assertRefused(anonymousGet("/api/v1/image/" + id), "private, vcml");

        setPublic("vc_image", id);
        assertListed(true, anonymousGet("/api/v1/image/summaries"), id, "public, summaries");
        HttpResponse<String> xml = anonymousGet("/api/v1/image/" + id);
        Assertions.assertEquals(200, xml.statusCode(), xml.body());
        // as for geometries, GET /image/summary/{id} reads the owner's own images only
        Assertions.assertNotEquals(500, anonymousGet("/api/v1/image/summary/" + id).statusCode());
    }
}
