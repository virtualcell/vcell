package org.vcell.restq.v2.auth;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.equalTo;

import java.nio.file.Path;
import java.sql.Connection;

import cbit.vcell.biomodel.BioModel;
import cbit.vcell.modeldb.DatabaseServerImpl;
import cbit.vcell.mongodb.VCMongoMessage;
import cbit.vcell.resource.PropertyLoader;
import cbit.vcell.xml.XmlHelper;
import com.atlassian.oai.validator.OpenApiInteractionValidator;
import com.atlassian.oai.validator.report.LevelResolver;
import com.atlassian.oai.validator.report.ValidationReport;
import com.atlassian.oai.validator.restassured.OpenApiValidationFilter;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.keycloak.client.KeycloakTestClient;
import io.restassured.response.Response;
import io.restassured.specification.RequestSpecification;
import jakarta.inject.Inject;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.vcell.api.dto.problem.Problem;
import org.vcell.api.dto.problem.ProblemType;
import org.vcell.restq.TestEndpointUtils;
import org.vcell.restq.TestEndpointUtils.TestOIDCUsers;
import org.vcell.restq.config.CDIVCellConfigProvider;
import org.vcell.restq.db.AgroalConnectionFactory;
import org.vcell.restq.services.BioModelRestService;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.User;
import org.vcell.util.document.VersionableType;

/**
 * #2321: a login linked to more than one VCell user. {@code UserRestService.getUserOrAnonymousFromIdentity} throws a
 * bare {@code WebApplicationException} for it, which reached {@code /api/v2} as an unexplained {@code 500
 * internal-error}, also on the reads anonymous callers can reach. {@link Callers} now answers {@code 403 forbidden}
 * with a detail that says what is wrong, on both resolution paths: {@code requireLinkedUser} (preferences, a start)
 * and {@code optionalLinkedUser} (the public status reads). Every response is validated against tools/openapi.yaml,
 * so the spec must document the 403 too.
 *
 * <p>bob's login is linked to {@code vcellNagios} through v1's mapping endpoint, then a second mapping row of the same
 * login is written for {@code randomUser} (as v1's {@code /users/newUser} does for a login that is already linked).
 */
@QuarkusTest
public class LoginLinkedToSeveralUsersTest {

    static final OpenApiValidationFilter RESPONSES_MATCH_THE_SPEC = new OpenApiValidationFilter(
            OpenApiInteractionValidator.createForSpecificationUrl(Path.of("../tools/openapi.yaml").toAbsolutePath().toString())
                    .withLevelResolver(LevelResolver.create().withLevel("validation.request", ValidationReport.Level.IGNORE).build())
                    .build());

    static final User NAGIOS = TestEndpointUtils.vcellNagiosUser;
    static final User OTHER = TestEndpointUtils.randomUser;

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

    /** bob's login, linked to vcellNagios and then also to {@code second} (another user). */
    private RequestSpecification bobLinkedTo(User second) throws Exception {
        TestEndpointUtils.mapApiClientToNagios(TestEndpointUtils.createAuthenticatedAPIClient(keycloakClient, testPort, TestOIDCUsers.bob));
        try (Connection con = agroalConnectionFactory.getConnection(new Object())) {
            int rows = con.prepareStatement("INSERT INTO vc_useridentity (id, userRef, authSubject, authIssuer, insertDate) "
                    + "SELECT id + 1000000, " + second.getID() + ", authSubject, authIssuer, insertDate FROM vc_useridentity "
                    + "WHERE userRef = " + NAGIOS.getID()).executeUpdate();
            con.commit();
            if (rows != 1) throw new IllegalStateException("fixture: expected bob's one mapping row, copied " + rows);
        }
        return given().filter(RESPONSES_MATCH_THE_SPEC).auth().oauth2(keycloakClient.getAccessToken(TestOIDCUsers.bob.name()));
    }

    /** A public BioModel of vcellNagios; returns its first simulation. */
    private KeyValue publicSimulation() throws Exception {
        BioModel saved = bioModelRestService.save(NAGIOS, XmlHelper.bioModelToXML(TestEndpointUtils.getTestBioModel()), null, null);
        KeyValue bmKey = saved.getVersion().getVersionKey();
        new DatabaseServerImpl(agroalConnectionFactory, agroalConnectionFactory.getKeyFactory())
                .groupSetPublic(NAGIOS, VersionableType.BioModelMetaData, bmKey);
        return bioModelRestService.getBioModelRep(bmKey, NAGIOS).getSimKeyList()[0];
    }

    private static void assertLinkedToSeveralUsers(Response response) {
        response.then().statusCode(403).contentType(Problem.MEDIA_TYPE)
                .body("type", equalTo(ProblemType.FORBIDDEN.type()))
                .body("status", equalTo(403))
                .body("detail", equalTo(Callers.LINKED_TO_SEVERAL_USERS));
    }

    @Test
    public void anEndpointThatRequiresALinkedUserIsForbiddenWithAClearDetail() throws Exception {
        assertLinkedToSeveralUsers(bobLinkedTo(OTHER).get("/api/v2/users/me/preferences"));
    }

    @Test
    public void aStartIsForbiddenWithAClearDetail() throws Exception {
        KeyValue simKey = publicSimulation();
        assertLinkedToSeveralUsers(bobLinkedTo(OTHER).post("/api/v2/simulations/" + simKey + "/runs"));
    }

    /** The reads anonymous callers reach: such a login is not silently anonymous, and not a 500. */
    @Test
    public void aPublicReadIsForbiddenWithAClearDetail() throws Exception {
        KeyValue simKey = publicSimulation();
        given().filter(RESPONSES_MATCH_THE_SPEC).get("/api/v2/simulations/" + simKey + "/run-status")
                .then().statusCode(200);   // the control: anonymous callers read it
        RequestSpecification bob = bobLinkedTo(OTHER);
        assertLinkedToSeveralUsers(bob.get("/api/v2/simulations/" + simKey + "/run-status"));
    }
}
