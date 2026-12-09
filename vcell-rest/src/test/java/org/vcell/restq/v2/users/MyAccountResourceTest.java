package org.vcell.restq.v2.users;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.empty;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.hasKey;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.nio.file.Path;
import java.sql.Connection;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.stream.Stream;

import cbit.vcell.resource.PropertyLoader;
import com.atlassian.oai.validator.OpenApiInteractionValidator;
import com.atlassian.oai.validator.report.LevelResolver;
import com.atlassian.oai.validator.report.ValidationReport;
import com.atlassian.oai.validator.restassured.OpenApiValidationFilter;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.keycloak.client.KeycloakTestClient;
import io.quarkus.test.security.TestSecurity;
import io.quarkus.test.security.jwt.Claim;
import io.quarkus.test.security.jwt.ClaimType;
import io.quarkus.test.security.jwt.JwtSecurity;
import io.restassured.response.Response;
import io.restassured.specification.RequestSpecification;
import jakarta.inject.Inject;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.vcell.access.AccessPolicy;
import org.vcell.api.dto.problem.Problem;
import org.vcell.api.dto.problem.ProblemType;
import org.vcell.restclient.ApiException;
import org.vcell.restq.TestEndpointUtils;
import org.vcell.restq.TestEndpointUtils.TestOIDCUsers;
import org.vcell.restq.config.CDIVCellConfigProvider;
import org.vcell.restq.db.AgroalConnectionFactory;
import org.vcell.util.document.User;

/**
 * HTTP-level tests of {@code GET /api/v2/users/me} (docs/api-v2-identity-events-design.md §4, §7; style guide §3.1):
 * the access matrix, roles from the database and never from the token, and every response validated against the
 * committed spec, tools/openapi.yaml.
 *
 * <p>Fixtures (init.sql): {@code Administrator} (key 2) holds all four claims; {@code vcellNagios} (key 3) holds none,
 * and the tests add and remove its claims (rows 9101..), telling {@link AccessPolicy#rolesChanged} so the 60 s cache
 * does not hide the change. alice's Keycloak token carries the roles {@code admin}, {@code curator} and {@code owner}
 * (application.properties), so every alice row is also a check that token roles are not read.
 */
@QuarkusTest
public class MyAccountResourceTest {

    static final String PATH = "/api/v2/users/me";
    static final User NAGIOS = TestEndpointUtils.vcellNagiosUser;
    static final User ADMIN = TestEndpointUtils.administratorUser;

    /** The issuer and subject of the forged-token tests' identity row (no real identity provider issues them). */
    static final String FORGED_ISSUER = "https://forged.example.org/";
    static final String FORGED_SUBJECT = "forged|nagios";

    /** Responses only. */
    static final OpenApiValidationFilter RESPONSES_MATCH_THE_SPEC = new OpenApiValidationFilter(
            OpenApiInteractionValidator.createForSpecificationUrl(Path.of("../tools/openapi.yaml").toAbsolutePath().toString())
                    .withLevelResolver(LevelResolver.create().withLevel("validation.request", ValidationReport.Level.IGNORE).build())
                    .build());

    @ConfigProperty(name = "quarkus.http.test-port")
    Integer testPort;

    @Inject
    AgroalConnectionFactory agroalConnectionFactory;

    @Inject
    AccessPolicy accessPolicy;

    final KeycloakTestClient keycloakClient = new KeycloakTestClient();

    @BeforeAll
    public static void setupConfig() {
        PropertyLoader.setConfigProvider(new CDIVCellConfigProvider());
    }

    @BeforeEach
    @AfterEach
    public void cleanup() throws Exception {
        TestEndpointUtils.removeAllMappings(agroalConnectionFactory);
        execute("DELETE FROM vc_specialusers WHERE id >= 9101 AND id <= 9199");
        accessPolicy.rolesChanged(NAGIOS);
        accessPolicy.rolesChanged(ADMIN);
    }

    // ------------------------------------------------------------------ callers

    enum Caller { ANONYMOUS, INVALID_TOKEN, UNLINKED_LOGIN, LINKED_USER, LINKED_ADMIN }

    private RequestSpecification as(Caller caller) throws ApiException {
        RequestSpecification spec = given().filter(RESPONSES_MATCH_THE_SPEC);
        return switch (caller) {
            case ANONYMOUS -> spec;
            case INVALID_TOKEN -> spec.auth().oauth2("not-a-valid-token");
            case UNLINKED_LOGIN -> spec.auth().oauth2(keycloakClient.getAccessToken(TestOIDCUsers.bob.name()));
            case LINKED_USER -> {
                TestEndpointUtils.mapApiClientToNagios(TestEndpointUtils.createAuthenticatedAPIClient(keycloakClient, testPort, TestOIDCUsers.alice));
                yield spec.auth().oauth2(keycloakClient.getAccessToken(TestOIDCUsers.alice.name()));
            }
            case LINKED_ADMIN -> {
                TestEndpointUtils.mapApiClientToAdmin(TestEndpointUtils.createAuthenticatedAPIClient(keycloakClient, testPort, TestOIDCUsers.bob));
                yield spec.auth().oauth2(keycloakClient.getAccessToken(TestOIDCUsers.bob.name()));
            }
        };
    }

    /** alice's token, after {@code as(Caller.LINKED_USER)} has linked her login. */
    private RequestSpecification alice() {
        return given().filter(RESPONSES_MATCH_THE_SPEC).auth().oauth2(keycloakClient.getAccessToken(TestOIDCUsers.alice.name()));
    }

    // ------------------------------------------------------------------ the access matrix

    static Stream<Arguments> accessMatrix() {
        return Stream.of(
                Arguments.of(Caller.ANONYMOUS, 401, ProblemType.NOT_AUTHENTICATED),
                Arguments.of(Caller.INVALID_TOKEN, 401, ProblemType.NOT_AUTHENTICATED),
                Arguments.of(Caller.UNLINKED_LOGIN, 200, null),
                Arguments.of(Caller.LINKED_USER, 200, null),
                Arguments.of(Caller.LINKED_ADMIN, 200, null));
        // "another user" has no row: the path names no user. A login linked to several users: its own test below.
    }

    @ParameterizedTest(name = "{0} -> {1}")
    @MethodSource("accessMatrix")
    public void accessMatrix(Caller caller, int status, ProblemType problem) throws ApiException {
        Response response = as(caller).get(PATH);
        response.then().statusCode(status);
        if (problem != null) {
            response.then().contentType(Problem.MEDIA_TYPE).body("type", equalTo(problem.type())).body("status", equalTo(status));
        }
    }

    /** ID-4: not linked yet is the answer, not a refusal; nothing else is said. */
    @Test
    public void anUnlinkedLoginIsLinkedFalseWithNoRoles() throws ApiException {
        as(Caller.UNLINKED_LOGIN).get(PATH).then().statusCode(200)
                .body("linked", equalTo(false))
                .body("roles", empty())
                .body("$", not(hasKey("userId")))
                .body("$", not(hasKey("userName")))
                .body("$", not(hasKey("linkedAt")));
    }

    /** alice's token says admin and curator; vcellNagios holds no claim in the database, so there are no roles. */
    @Test
    public void aLinkedUserGetsTheirAccountAndNoTokenRoles() throws Exception {
        as(Caller.LINKED_USER).get(PATH).then().statusCode(200)
                .header("Cache-Control", "no-cache")
                .body("linked", equalTo(true))
                .body("userId", equalTo(NAGIOS.getID().toString()))
                .body("userName", equalTo(NAGIOS.getName()))
                .body("roles", empty())
                .body("$", hasKey("linkedAt"));   // its value: linkedAtIsTheMappingRowsTime
    }

    @Test
    public void anAdminGetsEveryRoleTheDatabaseHolds() throws ApiException {
        as(Caller.LINKED_ADMIN).get(PATH).then().statusCode(200)
                .body("userId", equalTo(ADMIN.getID().toString()))
                .body("userName", equalTo(ADMIN.getName()))
                .body("roles", contains("admin", "power-user", "publication-editor", "support"));
    }

    /**
     * Each claim alone, and the old database values. An unknown claim value is left out by {@code AccessPolicy.rolesOf}
     * (AccessPolicySqlTest); it cannot be checked here, because the identity lookup before it
     * ({@code UserDbDriver.getUserIdentitiesFromSubjectAndIssuer}) already refuses such a row.
     */
    @Test
    public void eachClaimShowsAsItsRole() throws Exception {
        String[][] cases = {
                {"admins", "admin"}, {"special0", "admin"},
                {"powerUsers", "power-user"}, {"special1", "power-user"},
                {"publicationEditors", "publication-editor"}, {"publication", "publication-editor"},
                {"vcellSupport", "support"}};
        as(Caller.LINKED_USER);
        for (String[] c : cases) {
            execute("INSERT INTO vc_specialusers VALUES (9101, '" + c[0] + "', " + NAGIOS.getID() + ", NULL)");
            accessPolicy.rolesChanged(NAGIOS);
            alice().get(PATH).then().statusCode(200).body("roles", contains(c[1]));
            execute("DELETE FROM vc_specialusers WHERE id = 9101");
            accessPolicy.rolesChanged(NAGIOS);
        }
        alice().get(PATH).then().statusCode(200).body("roles", empty());
    }

    /** Within the cache's TTL a revoked claim still shows (style §10.7: within 60 s); rolesChanged is what forgets it. */
    @Test
    public void rolesAreCachedLikeIsAdmin() throws Exception {
        execute("INSERT INTO vc_specialusers VALUES (9101, 'admins', " + NAGIOS.getID() + ", NULL)");
        accessPolicy.rolesChanged(NAGIOS);
        as(Caller.LINKED_USER).get(PATH).then().statusCode(200).body("roles", contains("admin"));
        assertEquals(true, accessPolicy.isAdmin(NAGIOS), "the same cache entry as isAdmin");
        execute("DELETE FROM vc_specialusers WHERE id = 9101");
        alice().get(PATH).then().statusCode(200).body("roles", contains("admin"));
        accessPolicy.rolesChanged(NAGIOS);
        alice().get(PATH).then().statusCode(200).body("roles", empty());
    }

    /** #2321: a login linked to two users is a 403 with v2's detail, not v1's 409. */
    @Test
    public void aLoginLinkedToSeveralUsersIsForbidden() throws Exception {
        as(Caller.LINKED_USER);
        execute("INSERT INTO vc_useridentity (id, userRef, authSubject, authIssuer, insertDate) "
                + "SELECT id + 1000000, " + TestEndpointUtils.randomUser.getID() + ", authSubject, authIssuer, insertDate "
                + "FROM vc_useridentity WHERE userRef = " + NAGIOS.getID());
        alice().get(PATH).then().statusCode(403).contentType(Problem.MEDIA_TYPE)
                .body("type", equalTo(ProblemType.FORBIDDEN.type()));
    }

    // ------------------------------------------------------------------ roles never come from the token

    /**
     * A token that carries the Auth0 roles claim with {@code admin} and {@code curator}, and whose identity holds those
     * roles (as {@code CustomSecurityIdentityAugmentor} would put them there), for a user with no claim in the
     * database: no roles. The control is {@link #theForgedTokenIdentityIsResolved}: the same identity with a database
     * claim shows it.
     */
    @Test
    @TestSecurity(user = "forged", roles = {"user", "admin", "curator", "owner"})
    @JwtSecurity(claims = {
            @Claim(key = "sub", value = FORGED_SUBJECT),
            @Claim(key = "iss", value = FORGED_ISSUER),
            @Claim(key = "vcellapi.cam.uchc.edu/roles", value = "[\"admin\",\"curator\",\"owner\"]", type = ClaimType.JSON_ARRAY)})
    public void aForgedRolesClaimIsIgnored() throws Exception {
        linkForgedIdentityToNagios();
        given().filter(RESPONSES_MATCH_THE_SPEC).get(PATH).then().statusCode(200)
                .body("linked", equalTo(true))
                .body("userName", equalTo(NAGIOS.getName()))
                .body("roles", empty());
    }

    @Test
    @TestSecurity(user = "forged", roles = {"user", "admin", "curator", "owner"})
    @JwtSecurity(claims = {
            @Claim(key = "sub", value = FORGED_SUBJECT),
            @Claim(key = "iss", value = FORGED_ISSUER),
            @Claim(key = "vcellapi.cam.uchc.edu/roles", value = "[\"admin\",\"curator\",\"owner\"]", type = ClaimType.JSON_ARRAY)})
    public void theForgedTokenIdentityIsResolved() throws Exception {
        linkForgedIdentityToNagios();
        execute("INSERT INTO vc_specialusers VALUES (9101, 'publicationEditors', " + NAGIOS.getID() + ", NULL)");
        accessPolicy.rolesChanged(NAGIOS);
        given().filter(RESPONSES_MATCH_THE_SPEC).get(PATH).then().statusCode(200)
                .body("userName", equalTo(NAGIOS.getName()))
                .body("roles", contains("publication-editor"));
    }

    /** {@code linkedAt} is the identity row's insertDate, a local time in the database, read in this JVM's zone. */
    @Test
    @TestSecurity(user = "forged", roles = {"user"})
    @JwtSecurity(claims = {@Claim(key = "sub", value = FORGED_SUBJECT), @Claim(key = "iss", value = FORGED_ISSUER)})
    public void linkedAtIsTheMappingRowsTime() throws Exception {
        linkForgedIdentityToNagios();
        Response response = given().filter(RESPONSES_MATCH_THE_SPEC).get(PATH);
        response.then().statusCode(200);
        assertEquals(LocalDateTime.of(2024, 3, 5, 14, 15, 16).atZone(ZoneId.systemDefault()).toInstant(),
                OffsetDateTime.parse(response.path("linkedAt")).toInstant());
    }

    private void linkForgedIdentityToNagios() throws Exception {
        execute("INSERT INTO vc_useridentity (id, userRef, authSubject, authIssuer, insertDate) VALUES (9101, "
                + NAGIOS.getID() + ", '" + FORGED_SUBJECT + "', '" + FORGED_ISSUER + "', TIMESTAMP '2024-03-05 14:15:16')");
    }

    private void execute(String sql) throws Exception {
        try (Connection con = agroalConnectionFactory.getConnection(new Object())) {
            con.prepareStatement(sql).executeUpdate();
            con.commit();
        }
    }
}
