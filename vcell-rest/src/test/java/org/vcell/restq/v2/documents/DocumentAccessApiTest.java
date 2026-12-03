package org.vcell.restq.v2.documents;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.Timestamp;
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
import org.vcell.api.dto.documents.AccessVisibility;
import org.vcell.api.dto.documents.DocumentAccess;
import org.vcell.api.dto.documents.SharedUser;
import org.vcell.restclient.ApiClient;
import org.vcell.restclient.ApiException;
import org.vcell.restclient.ApiResponse;
import org.vcell.restclient.api.BioModelsApi;
import org.vcell.restclient.api.GeometriesApi;
import org.vcell.restclient.api.ImagesApi;
import org.vcell.restclient.api.MathModelsApi;
import org.vcell.restq.TestEndpointUtils;
import org.vcell.restq.TestEndpointUtils.TestOIDCUsers;
import org.vcell.restq.config.CDIVCellConfigProvider;
import org.vcell.restq.db.AgroalConnectionFactory;
import org.vcell.restq.services.BioModelRestService;
import org.vcell.util.BigString;
import org.vcell.util.document.User;

/**
 * The access endpoints (#1-#8) through the generated Java client (docs/api-style-guide.md §3.1.1), which works on the
 * vcell-api-dto records (§2.2): the {@code ETag} read and sent back as {@code If-Match}, a stale one refused, and the
 * optional sign-in the committed spec declares on the reads.
 */
@QuarkusTest
public class DocumentAccessApiTest {

    static final User NAGIOS = TestEndpointUtils.vcellNagiosUser;
    static final SharedUser RANDOM = new SharedUser(null, TestEndpointUtils.randomUser.getName());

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

    @Test
    public void theOwnerSharesABioModelWithIfMatchAndAnAnonymousClientReadsItOncePublic() throws Exception {
        BioModel model = TestEndpointUtils.getTestBioModel();
        model.setName("DocumentAccessApi " + System.nanoTime());
        String id = bioModelRestService.save(NAGIOS, XmlHelper.bioModelToXML(model), null, null).getVersion().getVersionKey().toString();
        BioModelsApi owner = new BioModelsApi(bob());

        ApiResponse<DocumentAccess> read = owner.getBioModelAccessWithHttpInfo(id);
        assertEquals(new DocumentAccess(AccessVisibility.PRIVATE, List.of()), read.getData());
        String etag = read.getHeaders().get("etag").get(0);
        assertNotNull(etag);

        ApiResponse<DocumentAccess> shared = owner.replaceBioModelAccessWithHttpInfo(id,
                new DocumentAccess(AccessVisibility.SHARED, List.of(RANDOM)), etag);
        assertEquals(AccessVisibility.SHARED, shared.getData().visibility());
        assertEquals(List.of(new SharedUser(TestEndpointUtils.randomUser.getID().toString(), RANDOM.userName())),
                shared.getData().sharedWith(), "the response fills the id");

        ApiException stale = assertThrows(ApiException.class, () -> owner.replaceBioModelAccess(id,
                new DocumentAccess(AccessVisibility.PUBLIC, null), etag));
        assertEquals(412, stale.getCode());
        assertTrue(stale.getResponseBody().contains("precondition-failed"), stale.getResponseBody());

        assertEquals(AccessVisibility.PUBLIC, owner.replaceBioModelAccess(id, new DocumentAccess(AccessVisibility.PUBLIC, null),
                shared.getHeaders().get("etag").get(0)).visibility());
        // (the 404 an anonymous caller gets while it is private is DocumentAccessResourceTest's; asking here first
        // would leave AccessPolicy's cached decision in place for its TTL)
        DocumentAccess anonymous = new BioModelsApi(TestEndpointUtils.createUnAuthenticatedAPIClient(testPort)).getBioModelAccess(id);
        assertEquals(AccessVisibility.PUBLIC, anonymous.visibility());
        assertNull(anonymous.sharedWith(), "readers other than the owner see the visibility only");
    }

    @Test
    public void theOwnerSharesAMathModelAGeometryAndAnImage() throws Exception {
        MathModel model = TestEndpointUtils.getTestMathModel();
        model.setName("DocumentAccessApi " + System.nanoTime());
        String mm = XmlHelper.XMLToMathModel(new XMLSource(new DatabaseServerImpl(agroalConnectionFactory,
                agroalConnectionFactory.getKeyFactory()).saveMathModel(NAGIOS, new BigString(XmlHelper.mathModelToXML(model)), null)
                .toString())).getVersion().getVersionKey().toString();
        long extent = newKey();
        exec("INSERT INTO vc_geomextent (id, extentX, extentY, extentZ) VALUES (?, 1, 1, 1)", extent);
        long image = newKey();
        exec("INSERT INTO vc_image (id, name, ownerRef, privacy, versionDate, versionFlag, versionBranchID, numX, numY, numZ, extentRef)"
                + " VALUES (?, 'img', 3, 1, ?, 0, ?, 1, 1, 1, ?)", image, new Timestamp(System.currentTimeMillis()), image, extent);
        long geometry = newKey();
        exec("INSERT INTO vc_geometry (id, name, ownerRef, privacy, versionDate, versionFlag, versionBranchID, dimension, originX,"
                + " originY, originZ, extentRef) VALUES (?, 'geom', 3, 1, ?, 0, ?, 2, 0, 0, 0, ?)",
                geometry, new Timestamp(System.currentTimeMillis()), geometry, extent);
        ApiClient bob = bob();
        DocumentAccess shared = new DocumentAccess(AccessVisibility.SHARED, List.of(RANDOM));

        assertEquals(AccessVisibility.SHARED, new MathModelsApi(bob).replaceMathModelAccess(mm, shared, null).visibility());
        assertEquals(AccessVisibility.SHARED, new GeometriesApi(bob).replaceGeometryAccess(Long.toString(geometry), shared, null).visibility());
        assertEquals(AccessVisibility.SHARED, new ImagesApi(bob).replaceImageAccess(Long.toString(image), shared, null).visibility());
        assertEquals(List.of(RANDOM.userName()), new ImagesApi(bob).getImageAccess(Long.toString(image)).sharedWith().stream()
                .map(SharedUser::userName).toList());
        ApiException invalid = assertThrows(ApiException.class, () -> new GeometriesApi(bob).replaceGeometryAccess(Long.toString(geometry),
                new DocumentAccess(AccessVisibility.SHARED, List.of(new SharedUser(null, "noSuchVCellUser"))), null));
        assertEquals(400, invalid.getCode());
        assertTrue(invalid.getResponseBody().contains("unknown-user"), invalid.getResponseBody());
    }

    /** The reads declare optional sign-in, {@code security: [{openId: []}, {}]}; the writes require it and take If-Match. */
    @Test
    public void theReadsDeclareOptionalSignInAndTheWritesRequireIt() {
        OpenAPI spec = new OpenAPIV3Parser().read(Path.of("../tools/openapi.yaml").toAbsolutePath().toString());
        for (String path : List.of("/api/v2/biomodels/{bioModelId}/access", "/api/v2/mathmodels/{mathModelId}/access",
                "/api/v2/geometries/{geometryId}/access", "/api/v2/images/{imageId}/access")) {
            List<SecurityRequirement> read = spec.getPaths().get(path).getGet().getSecurity();
            assertEquals(2, read.size(), path + ": " + read);
            assertEquals(List.of(), read.get(0).get("openId"), path);
            assertTrue(read.get(1).isEmpty(), path + ": {} keeps anonymous reads allowed");
            assertEquals(1, spec.getPaths().get(path).getPut().getSecurity().size(), path);
            assertTrue(spec.getPaths().get(path).getPut().getParameters().stream()
                    .anyMatch(p -> p.getName().equals("If-Match") && p.getIn().equals("header")), path + ": If-Match");
            assertNotNull(spec.getPaths().get(path).getGet().getResponses().get("200").getHeaders().get("ETag"), path + ": ETag");
        }
    }

    private long newKey() throws Exception {
        Object lock = new Object();
        Connection con = agroalConnectionFactory.getConnection(lock);
        try {
            long key = Long.parseLong(agroalConnectionFactory.getKeyFactory().getNewKey(con).toString());
            con.commit();
            return key;
        } finally {
            agroalConnectionFactory.release(con, lock);
        }
    }

    private void exec(String sql, Object... params) throws Exception {
        Object lock = new Object();
        Connection con = agroalConnectionFactory.getConnection(lock);
        try (PreparedStatement ps = con.prepareStatement(sql)) {
            for (int i = 0; i < params.length; i++) {
                ps.setObject(i + 1, params[i]);
            }
            ps.executeUpdate();
            con.commit();
        } finally {
            agroalConnectionFactory.release(con, lock);
        }
    }
}
