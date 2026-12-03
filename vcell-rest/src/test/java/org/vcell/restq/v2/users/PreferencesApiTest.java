package org.vcell.restq.v2.users;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.List;

import cbit.vcell.resource.PropertyLoader;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.keycloak.client.KeycloakTestClient;
import jakarta.inject.Inject;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.vcell.api.dto.problem.Problem;
import org.vcell.api.dto.problem.ProblemType;
import org.vcell.api.dto.users.Preference;
import org.vcell.api.dto.users.Preferences;
import org.vcell.restclient.ApiClient;
import org.vcell.restclient.ApiException;
import org.vcell.restclient.CustomObjectMapper;
import org.vcell.restclient.api.UsersAccountsApi;
import org.vcell.restq.TestEndpointUtils;
import org.vcell.restq.TestEndpointUtils.TestOIDCUsers;
import org.vcell.restq.config.CDIVCellConfigProvider;
import org.vcell.restq.db.AgroalConnectionFactory;
import org.vcell.util.DataAccessException;

/**
 * The preferences endpoints through the generated Java client (docs/api-style-guide.md §3.1.1), which works
 * directly on the vcell-api-dto records (§2.2): no generated model, the same {@link Preferences} type on both
 * ends.
 */
@QuarkusTest
public class PreferencesApiTest {

    @ConfigProperty(name = "quarkus.http.test-port")
    Integer testPort;

    @Inject
    AgroalConnectionFactory agroalConnectionFactory;

    final KeycloakTestClient keycloakClient = new KeycloakTestClient();

    @BeforeAll
    public static void setupConfig() {
        PropertyLoader.setConfigProvider(new CDIVCellConfigProvider());
    }

    /** Also before: a mapping left by another test class would make mapUser refuse to remap alice. */
    @BeforeEach
    @AfterEach
    public void cleanup() throws SQLException, DataAccessException {
        TestEndpointUtils.removeAllMappings(agroalConnectionFactory);
        Connection connection = agroalConnectionFactory.getConnection(new Object());
        connection.prepareStatement("DELETE FROM vc_userpref").execute();
        connection.commit();
        connection.close();
    }

    private UsersAccountsApi linkedAlice() throws ApiException {
        ApiClient alice = TestEndpointUtils.createAuthenticatedAPIClient(keycloakClient, testPort, TestOIDCUsers.alice);
        TestEndpointUtils.mapApiClientToNagios(alice);
        return new UsersAccountsApi(alice);
    }

    @Test
    public void replaceThenGetRoundTripsTheRecords() throws ApiException {
        UsersAccountsApi api = linkedAlice();
        assertEquals(new Preferences(List.of()), api.getMyPreferences());

        Preferences sent = new Preferences(List.of(new Preference("WARN3", "true"), new Preference("GEN_PREF1", "it's \"quoted\"")));
        Preferences stored = api.replaceMyPreferences(sent);

        Preferences sortedByKey = new Preferences(List.of(sent.preferences().get(1), sent.preferences().get(0)));
        assertEquals(sortedByKey, stored);
        assertEquals(sortedByKey, api.getMyPreferences());
    }

    @Test
    public void anAnonymousCallerGetsANotAuthenticatedProblem() throws Exception {
        UsersAccountsApi anonymous = new UsersAccountsApi(TestEndpointUtils.createUnAuthenticatedAPIClient(testPort));
        ApiException e = assertThrows(ApiException.class, anonymous::getMyPreferences);
        assertEquals(401, e.getCode());
        Problem problem = new CustomObjectMapper().readValue(e.getResponseBody(), Problem.class);
        assertEquals(ProblemType.NOT_AUTHENTICATED, ProblemType.fromType(problem.type()));
    }

    @Test
    public void invalidPreferencesGetAValidationProblemNamingTheField() throws Exception {
        UsersAccountsApi api = linkedAlice();
        Preferences duplicate = new Preferences(List.of(new Preference("a", "1"), new Preference("a", "2")));
        ApiException e = assertThrows(ApiException.class, () -> api.replaceMyPreferences(duplicate));
        assertEquals(400, e.getCode());
        Problem problem = new CustomObjectMapper().readValue(e.getResponseBody(), Problem.class);
        assertEquals(ProblemType.VALIDATION_FAILED, ProblemType.fromType(problem.type()));
        assertEquals("preferences[1].key", problem.errors().get(0).field());
    }
}
