package org.vcell.restq.limits;

import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.notNullValue;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.vcell.restq.limits.LimitsTestSupport.BURST;
import static org.vcell.restq.limits.LimitsTestSupport.HOLD;
import static org.vcell.restq.limits.LimitsTestSupport.HOURLY;
import static org.vcell.restq.limits.LimitsTestSupport.MATCHES_THE_SPEC;
import static org.vcell.restq.limits.LimitsTestSupport.PER_CLIENT;
import static org.vcell.restq.limits.LimitsTestSupport.POD;
import static org.vcell.restq.limits.LimitsTestSupport.V1;
import static org.vcell.restq.limits.LimitsTestSupport.V2;
import static org.vcell.restq.limits.LimitsTestSupport.VERSION;
import static org.vcell.restq.limits.LimitsTestSupport.from;
import static org.vcell.restq.limits.LimitsTestSupport.limited;
import static org.vcell.restq.limits.LimitsTestSupport.newAddress;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import cbit.vcell.resource.PropertyLoader;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.TestProfile;
import io.quarkus.test.keycloak.client.KeycloakTestClient;
import io.restassured.response.Response;
import jakarta.inject.Inject;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.eclipse.microprofile.metrics.MetricRegistry;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.vcell.api.dto.problem.Problem;
import org.vcell.api.dto.problem.ProblemType;
import org.vcell.restclient.ApiClient;
import org.vcell.restclient.ApiException;
import org.vcell.restclient.CustomApiClientCode;
import org.vcell.restclient.api.ServerApi;
import org.vcell.restq.TestEndpointUtils;
import org.vcell.restq.TestEndpointUtils.TestOIDCUsers;
import org.vcell.restq.config.CDIVCellConfigProvider;
import org.vcell.restq.db.AgroalConnectionFactory;

/**
 * The anonymous limiter through real requests (docs/api-v2-anonymous-limits-design.md §3.2, §3.5, §6.1 row 1), with
 * small numbers ({@link LimitsTestSupport}: burst 10 at 1/s, hourly 15, 2 at once per address, 4 per pod). Each test
 * uses its own client addresses ({@code X-Real-IP}). Every refusal has its control: a linked user at the same rate,
 * another address, the cache's second request, the lookup restored. The {@code 429} and {@code 503} bodies and headers
 * are validated against tools/openapi.yaml, and the generated Java client ({@code RetryAfterHttpClient} inside it) is run
 * against the real filter.
 *
 * <p>Callers: alice linked to vcellNagios (a linked VCell user), bob with no linked account.
 */
@QuarkusTest
@TestProfile(LimitsTestSupport.Enforce.class)
public class AnonymousLimitFilterTest {

    @ConfigProperty(name = "quarkus.http.test-port")
    Integer testPort;

    @Inject
    AgroalConnectionFactory agroalConnectionFactory;

    @Inject
    CallerKinds callerKinds;

    @Inject
    MetricRegistry metrics;

    @Inject
    AnonymousLimits limits;

    final KeycloakTestClient keycloakClient = new KeycloakTestClient();

    static boolean aliceLinked = false;

    @BeforeAll
    public static void setupConfig() {
        PropertyLoader.setConfigProvider(new CDIVCellConfigProvider());
    }

    @BeforeEach
    public void linkAliceOnce() throws Exception {
        if (!aliceLinked) {
            TestEndpointUtils.removeAllMappings(agroalConnectionFactory);
            TestEndpointUtils.mapApiClientToNagios(TestEndpointUtils.createAuthenticatedAPIClient(keycloakClient, testPort, TestOIDCUsers.alice));
            aliceLinked = true;
        }
        callerKinds.replaceLookupForTests(null);   // the database, and an empty cache (alice was unlinked a moment ago)
        LimiterTestResource.resetHold();
    }

    @AfterEach
    public void releaseHolds() {
        LimiterTestResource.release();
        callerKinds.replaceLookupForTests(null);
    }

    private String alice() {
        return keycloakClient.getAccessToken(TestOIDCUsers.alice.name());
    }

    private String bob() {
        return keycloakClient.getAccessToken(TestOIDCUsers.bob.name());
    }

    private static void spendTheBurst(String address, String token) {
        for (int i = 0; i < BURST; i++) {
            (token == null ? from(address) : from(address).auth().oauth2(token)).filter(MATCHES_THE_SPEC)
                    .get(V2).then().statusCode(200);
        }
    }

    private static void assertTooMany(Response r, String reason, String retryAfter) {
        r.then().statusCode(429).contentType(Problem.MEDIA_TYPE)
                .header("Retry-After", retryAfter)
                .header("X-Request-Id", notNullValue())
                .body("type", equalTo(ProblemType.TOO_MANY_REQUESTS.type()))
                .body("title", equalTo(ProblemType.TOO_MANY_REQUESTS.title()))
                .body("status", equalTo(429))
                .body("detail", equalTo(AnonymousLimitFilter.TOO_MANY_DETAIL))
                .body("reason", equalTo(reason))
                .body("requestId", notNullValue());
    }

    @Test
    public void anAnonymousCallerOverTheBurstGets429WithTheProblemAndRetryAfter() {
        String a = newAddress();
        long before = limited(metrics, "rate", "enforce");
        spendTheBurst(a, null);
        Response r = from(a).filter(MATCHES_THE_SPEC).get(V2);
        assertTooMany(r, "rate", "1");
        r.then().body("instance", equalTo(V2));
        assertEquals(before + 1, limited(metrics, "rate", "enforce"));
    }

    @Test
    public void theControlALinkedUserAtTheSameRateIsNotLimited() {
        String a = newAddress();
        String token = alice();
        for (int i = 0; i < 3 * BURST; i++) {
            from(a).auth().oauth2(token).get(V2).then().statusCode(200);
        }
    }

    @Test
    public void twoAddressesAreLimitedSeparately() {
        String a = newAddress();
        String b = newAddress();
        spendTheBurst(a, null);
        assertTooMany(from(a).get(V2), "rate", "1");
        // the control: the other address still has its whole burst
        spendTheBurst(b, null);
        assertTooMany(from(b).get(V2), "rate", "1");
    }

    @Test
    public void aLoginWithNoLinkedAccountIsLimitedLikeNoToken() {
        String a = newAddress();
        spendTheBurst(a, bob());
        assertTooMany(from(a).auth().oauth2(bob()).get(V2), "rate", "1");
        // it shares the address's buckets with token-less requests from that address
        assertTooMany(from(a).get(V2), "rate", "1");
    }

    @Test
    public void theLinkedAccountLookupIsCachedPerLogin() {
        String a = newAddress();
        String bob = bob();
        String alice = alice();
        long start = callerKinds.lookups();
        from(a).auth().oauth2(bob).get(V2).then().statusCode(200);
        assertEquals(start + 1, callerKinds.lookups(), "the first request with a token asks the identity mapping");
        from(a).auth().oauth2(bob).get(V2).then().statusCode(200);
        from(a).auth().oauth2(bob()).get(V2).then().statusCode(200);   // a new token for the same login
        assertEquals(start + 1, callerKinds.lookups(), "later requests of the same login use the cache");
        from(a).auth().oauth2(alice).get(V2).then().statusCode(200);
        assertEquals(start + 2, callerKinds.lookups(), "another login is asked for once");
        from(a).auth().oauth2(alice).get(V2).then().statusCode(200);
        from(a).get(V2).then().statusCode(200);   // no token: no lookup
        assertEquals(start + 2, callerKinds.lookups());
    }

    @Test
    public void aFailingLookupTreatsTheCallerAsSignedIn() {
        String a = newAddress();
        String bob = bob();
        callerKinds.replaceLookupForTests(identity -> {
            throw new IllegalStateException("identity mapping unreadable");
        });
        long start = callerKinds.lookups();
        for (int i = 0; i < 2 * BURST; i++) {
            from(a).auth().oauth2(bob).get(V2).then().statusCode(200);
        }
        assertEquals(start + 2 * BURST, callerKinds.lookups(), "a failed lookup is not cached");
        // the control: with the identity mapping readable again, bob is limited as anonymous
        callerKinds.replaceLookupForTests(null);
        String b = newAddress();
        spendTheBurst(b, bob);
        assertTooMany(from(b).auth().oauth2(bob).get(V2), "rate", "1");
    }

    private static List<CompletableFuture<Integer>> hold(List<String> addresses) throws InterruptedException {
        List<CompletableFuture<Integer>> held = new ArrayList<>();
        for (String address : addresses) {
            held.add(CompletableFuture.supplyAsync(() -> from(address).get(HOLD).statusCode()));
        }
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(20);
        while (LimiterTestResource.holding.get() < addresses.size() && System.nanoTime() < deadline) {
            Thread.sleep(20);
        }
        assertEquals(addresses.size(), LimiterTestResource.holding.get(), "requests in progress");
        return held;
    }

    private static void releaseAndWait(List<CompletableFuture<Integer>> held) throws Exception {
        LimiterTestResource.release();
        for (CompletableFuture<Integer> f : held) {
            assertEquals(200, f.get(20, TimeUnit.SECONDS));
        }
    }

    /** Waits until the pod's anonymous slots are back (released from the response's end handler, just after the client returns). */
    private void awaitNoAnonymousInProgress() throws InterruptedException {
        for (int i = 0; i < 100 && anonymousInProgress() > 0; i++) {
            Thread.sleep(20);
        }
        assertEquals(0, anonymousInProgress());
    }

    private long anonymousInProgress() {
        return limits.limiter().inProgress();
    }

    @Test
    public void perAddressConcurrencyIsRefusedWith429AndTheSlotsComeBack() throws Exception {
        String a = newAddress();
        List<CompletableFuture<Integer>> held = hold(List.of(a, a));
        assertTooMany(from(a).get(V1), "concurrency", "1");
        assertTooMany(from(a).filter(MATCHES_THE_SPEC).get(V2), "concurrency", "1");
        // the control: another address is not affected
        from(newAddress()).get(V1).then().statusCode(200);
        releaseAndWait(held);
        awaitNoAnonymousInProgress();
        from(a).get(V1).then().statusCode(200);
    }

    @Test
    public void thePodsAnonymousCapacityIsRefusedWith503AndALinkedUserIsServed() throws Exception {
        List<String> addresses = new ArrayList<>();
        for (int i = 0; i < POD; i++) {
            addresses.add(newAddress());
        }
        assertTrue(POD > PER_CLIENT);
        List<CompletableFuture<Integer>> held = hold(addresses);
        from(newAddress()).filter(MATCHES_THE_SPEC).get(V2).then().statusCode(503).contentType(Problem.MEDIA_TYPE)
                .header("Retry-After", "2")
                .body("type", equalTo(ProblemType.SERVICE_UNAVAILABLE.type()))
                .body("status", equalTo(503))
                .body("detail", equalTo(AnonymousLimitFilter.CAPACITY_DETAIL));
        // the control: a linked user does not count against the anonymous capacity
        from(newAddress()).auth().oauth2(alice()).get(V2).then().statusCode(200);
        releaseAndWait(held);
        awaitNoAnonymousInProgress();
        from(newAddress()).filter(MATCHES_THE_SPEC).get(V2).then().statusCode(200);
    }

    @Test
    public void theVersionEndpointIsNeverRefused() throws Exception {
        String a = newAddress();
        spendTheBurst(a, null);
        assertTooMany(from(a).get(V2), "rate", "1");
        for (int i = 0; i < 3 * BURST; i++) {
            from(a).filter(MATCHES_THE_SPEC).get(VERSION).then().statusCode(200);
        }
        // nor while the pod's anonymous capacity is full
        List<String> addresses = new ArrayList<>();
        for (int i = 0; i < POD; i++) {
            addresses.add(newAddress());
        }
        List<CompletableFuture<Integer>> held = hold(addresses);
        from(newAddress()).get(V2).then().statusCode(503);
        from(newAddress()).get(VERSION).then().statusCode(200);
        releaseAndWait(held);
    }

    /** The generated Java client as the desktop builds it ({@code RetryAfterHttpClient}), from {@code address}. */
    private ServerApi generatedClient(String address) {
        ApiClient apiClient = TestEndpointUtils.createUnAuthenticatedAPIClient(testPort);
        apiClient.setHttpClientBuilder(CustomApiClientCode.createHttpClientBuilder(false));
        apiClient.setRequestInterceptor(request -> request.header("X-Real-IP", address));
        return new ServerApi(apiClient);
    }

    @Test
    public void theGeneratedClientWaitsRetryAfterAndSucceeds() throws Exception {
        String a = newAddress();
        spendTheBurst(a, null);
        long refusedBefore = limited(metrics, "rate", "enforce");
        long start = System.nanoTime();
        assertEquals(1, generatedClient(a).getCapabilities() == null ? 0 : 1);
        long millis = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
        assertTrue(millis >= 900, "waited Retry-After (1 s) before the retry: " + millis + " ms");
        assertEquals(refusedBefore + 1, limited(metrics, "rate", "enforce"), "one 429, then the retry was served");
    }

    @Test
    public void theControlTheGeneratedClientDoesNotRetryARetryAfterOverTenSeconds() throws Exception {
        String a = newAddress();
        // spend the hourly bucket (15): the burst at once, the rest as the burst bucket refills
        spendTheBurst(a, null);
        for (int i = BURST; i < HOURLY; i++) {
            Thread.sleep(1100);
            from(a).get(V2).then().statusCode(200);
        }
        Response refused = from(a).filter(MATCHES_THE_SPEC).get(V2);
        refused.then().statusCode(429).body("reason", equalTo("hourly"));
        int retryAfter = Integer.parseInt(refused.header("Retry-After"));
        assertTrue(retryAfter > 10, "an hourly refusal waits for the hourly refill: " + retryAfter + " s");
        long refusedBefore = limited(metrics, "hourly", "enforce");
        long start = System.nanoTime();
        ApiException e = assertThrows(ApiException.class, () -> generatedClient(a).getCapabilities());
        long millis = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
        assertEquals(429, e.getCode());
        assertTrue(millis < 5000, "no wait: " + millis + " ms");
        assertEquals(refusedBefore + 1, limited(metrics, "hourly", "enforce"), "sent once, not retried");
    }
}
