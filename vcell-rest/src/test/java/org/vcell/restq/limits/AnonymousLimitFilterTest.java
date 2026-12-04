package org.vcell.restq.limits;

import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.notNullValue;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.vcell.restq.limits.LimitsTestSupport.BURST;
import static org.vcell.restq.limits.LimitsTestSupport.HOURLY;
import static org.vcell.restq.limits.LimitsTestSupport.HOLD;
import static org.vcell.restq.limits.LimitsTestSupport.MATCHES_THE_SPEC;
import static org.vcell.restq.limits.LimitsTestSupport.PER_CLIENT;
import static org.vcell.restq.limits.LimitsTestSupport.RATE_RETRY_AFTER;
import static org.vcell.restq.limits.LimitsTestSupport.POD;
import static org.vcell.restq.limits.LimitsTestSupport.V1;
import static org.vcell.restq.limits.LimitsTestSupport.V2;
import static org.vcell.restq.limits.LimitsTestSupport.VERSION;
import static org.vcell.restq.limits.LimitsTestSupport.from;
import static org.vcell.restq.limits.LimitsTestSupport.limited;
import static org.vcell.restq.limits.LimitsTestSupport.newAddress;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;

import cbit.vcell.modeldb.AnnouncementDbDriver.AnnouncementEntry;
import cbit.vcell.resource.PropertyLoader;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.TestProfile;
import io.quarkus.test.keycloak.client.KeycloakTestClient;
import io.restassured.config.HttpClientConfig;
import io.restassured.config.RestAssuredConfig;
import io.restassured.response.Response;
import io.vertx.core.Context;
import jakarta.inject.Inject;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.eclipse.microprofile.metrics.MetricRegistry;
import org.eclipse.microprofile.metrics.Tag;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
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
import org.vcell.restq.v2.events.AnnouncementService;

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

    @Inject
    AnnouncementService announcementService;

    /** The signed-out desktop's heartbeat: 0 tokens, still admitted (D20-5 as amended 2026-12-04). */
    static final String ANNOUNCEMENT = "/api/v2/announcement";

    final KeycloakTestClient keycloakClient = new KeycloakTestClient();

    static boolean aliceLinked = false;

    /** This site's id, which the announcement is stored under, set as the announcement's own tests set it; restored. */
    static String previousServerID;

    @BeforeAll
    public static void setupConfig() {
        PropertyLoader.setConfigProvider(new CDIVCellConfigProvider());
        previousServerID = PropertyLoader.getProperty(PropertyLoader.vcellServerIDProperty, null);
        PropertyLoader.setProperty(PropertyLoader.vcellServerIDProperty, "TEST2");
    }

    @org.junit.jupiter.api.AfterAll
    public static void restoreConfig() {
        if (previousServerID != null) {
            PropertyLoader.setProperty(PropertyLoader.vcellServerIDProperty, previousServerID);
        }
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
        assertTooMany(r, reason, equalTo(retryAfter));
    }

    private static void assertTooMany(Response r, String reason, org.hamcrest.Matcher<String> retryAfter) {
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
        assertTooMany(r, "rate", RATE_RETRY_AFTER);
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
        assertTooMany(from(a).get(V2), "rate", RATE_RETRY_AFTER);
        // the control: the other address still has its whole burst
        spendTheBurst(b, null);
        assertTooMany(from(b).get(V2), "rate", RATE_RETRY_AFTER);
    }

    @Test
    public void aLoginWithNoLinkedAccountIsLimitedLikeNoToken() {
        String a = newAddress();
        String bob = bob();
        spendTheBurst(a, bob);
        assertTooMany(from(a).auth().oauth2(bob).get(V2), "rate", RATE_RETRY_AFTER);
        // it shares the address's buckets with token-less requests from that address
        assertTooMany(from(a).get(V2), "rate", RATE_RETRY_AFTER);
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
        assertTooMany(from(b).auth().oauth2(bob).get(V2), "rate", RATE_RETRY_AFTER);
    }

    private static List<CompletableFuture<Integer>> hold(List<String> addresses) throws InterruptedException {
        List<CompletableFuture<Integer>> held = new ArrayList<>();
        for (String address : addresses) {
            held.add(LimitsTestSupport.async(() -> from(address).get(HOLD).statusCode()));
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
        assertTooMany(from(a).get(V2), "rate", RATE_RETRY_AFTER);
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

    @Test
    public void headOnAHeavyRouteCostsAsMuchAsGet() {
        // JAX-RS runs the @GET method in full for HEAD (review of #2436, item 1)
        // measured on the address's own bucket, not a pod-wide counter that other requests may move: HEAD takes the
        // whole burst (10) once, and is not charged a second time for the GET it runs
        String a = newAddress();
        from(a).head("/api/v1/vcInfoContainer").then().statusCode(200);
        assertEquals(BURST - RouteWeights.HEAVY, limits.limiter().burstBalance(ClientAddress.of(a, null).key()), 0.01);
        // the control: GET on the same route costs the same
        String b = newAddress();
        from(b).get("/api/v1/vcInfoContainer").then().statusCode(200);
        assertEquals(BURST - RouteWeights.HEAVY, limits.limiter().burstBalance(ClientAddress.of(b, null).key()), 0.01);
    }

    /** Runs {@code body} with an announcement stored (so reading it is {@code 200}), then restores what was there. */
    private void withAnAnnouncement(Executable body) throws Throwable {
        AnnouncementEntry before = announcementService.get();
        announcementService.replace("The classroom heartbeat test.");
        try {
            body.execute();
        } finally {
            if (before == null) {
                announcementService.delete();
            } else {
                announcementService.replace(before.message());
            }
        }
    }

    private long core(String metric) {
        return LimitsTestSupport.counter(metrics, metric, new Tag("area", "core"));
    }

    @Test
    public void theAnnouncementIsChargedNothingAndServedOnceTheBurstAndHourlyBudgetsAreSpent() throws Throwable {
        // a classroom of signed-out desktops behind one address polls it as its heartbeat (D20-5 as amended 2026-12-04)
        withAnAnnouncement(() -> {
            String a = newAddress();
            String key = ClientAddress.of(a, null).key();
            spendTheBurst(a, null);
            limits.debitForTesting(a, 10 * HOURLY);   // and the hourly bucket: both far below zero
            // the control: a 1-token request from this address is refused
            assertTooMany(from(a).get(V2), "hourly", notNullValue(String.class));
            long requests = core(AnonymousLimits.REQUESTS_METRIC);
            long tokens = core(AnonymousLimits.TOKENS_METRIC);
            double burst = limits.limiter().burstBalance(key);
            for (int i = 0; i < 3 * BURST; i++) {
                from(a).filter(MATCHES_THE_SPEC).get(ANNOUNCEMENT).then().statusCode(200);
            }
            // HEAD runs the GET method in full, and costs what GET costs: nothing (review of #2436, item 1)
            from(a).head(ANNOUNCEMENT).then().statusCode(200);
            assertEquals(requests + 3 * BURST + 1, core(AnonymousLimits.REQUESTS_METRIC),
                    "each is still counted as an anonymous request");
            assertEquals(tokens, core(AnonymousLimits.TOKENS_METRIC), "and charged no tokens");
            assertEquals(burst, limits.limiter().burstBalance(key), 0.5,
                    "the address's burst is not touched (beyond its slow refill)");
            // and the address is still refused everything else
            assertTooMany(from(a).get(V2), "hourly", notNullValue(String.class));
        });
    }

    @Test
    public void theAnnouncementStillCountsTowardTheAddressAndPodConcurrency() throws Throwable {
        withAnAnnouncement(() -> {
            String a = newAddress();
            List<CompletableFuture<Integer>> held = hold(Collections.nCopies(PER_CLIENT, a));
            assertTooMany(from(a).filter(MATCHES_THE_SPEC).get(ANNOUNCEMENT), "concurrency", "1");
            from(a).head(ANNOUNCEMENT).then().statusCode(429).header("Retry-After", "1");
            // the control: another address reads it
            from(newAddress()).get(ANNOUNCEMENT).then().statusCode(200);
            releaseAndWait(held);
            awaitNoAnonymousInProgress();
            from(a).get(ANNOUNCEMENT).then().statusCode(200);
            // the pod's anonymous capacity, full, refuses it too
            LimiterTestResource.resetHold();
            List<String> addresses = new ArrayList<>();
            for (int i = 0; i < POD; i++) {
                addresses.add(newAddress());
            }
            List<CompletableFuture<Integer>> pod = hold(addresses);
            from(newAddress()).filter(MATCHES_THE_SPEC).get(ANNOUNCEMENT).then().statusCode(503).header("Retry-After", "2");
            releaseAndWait(pod);
            awaitNoAnonymousInProgress();
            from(newAddress()).get(ANNOUNCEMENT).then().statusCode(200);
        });
    }

    @Test
    public void anAbortedRequestHoldsItsSlotsUntilItsMethodHasFinished() throws Exception {
        // a client that drops its connection does not get its slots back while the server still works on the request
        // (review of #2436, item 2: the end handler alone fires when the connection closes)
        String a = newAddress();
        RestAssuredConfig impatient = RestAssuredConfig.config()
                .httpClient(HttpClientConfig.httpClientConfig().setParam("http.socket.timeout", 300));
        List<CompletableFuture<Boolean>> aborted = new ArrayList<>();
        for (int i = 0; i < PER_CLIENT; i++) {
            aborted.add(LimitsTestSupport.async(() -> {
                try {
                    from(a).config(impatient).get(HOLD);
                    return false;
                } catch (Exception e) {   // java.net.SocketTimeoutException, thrown unchecked by RestAssured
                    return true;   // read timed out: the client closed its connection
                }
            }));
        }
        for (CompletableFuture<Boolean> f : aborted) {
            assertTrue(f.get(20, TimeUnit.SECONDS), "the client gave up");
        }
        assertEquals(PER_CLIENT, LimiterTestResource.holding.get(), "the server still works on both");
        Thread.sleep(200);
        assertTooMany(from(a).get(V1), "concurrency", "1");
        assertEquals(PER_CLIENT, anonymousInProgress());
        // the control: once the methods have finished, the slots come back
        LimiterTestResource.release();
        awaitNoAnonymousInProgress();
        from(a).get(V1).then().statusCode(200);
    }

    /** Calls a static method of the test-only Arrow spike endpoint (package-private in its own package). */
    private static void arrowSpike(String method) throws Exception {
        java.lang.reflect.Method m = Class.forName("org.vcell.restq.v2.arrow.ArrowSpikeResource").getDeclaredMethod(method);
        m.setAccessible(true);
        m.invoke(null);
    }

    @Test
    public void anAbortedStreamedResponseHoldsItsSlotUntilTheStreamHasEnded() throws Exception {
        // a streamed (Arrow) response goes on after its method returned; a client that leaves mid-stream does not get
        // its slot back while the server still produces it (review of #2436, item 2)
        arrowSpike("resetHold");
        try {
            String a = newAddress();
            RestAssuredConfig impatient = RestAssuredConfig.config()
                    .httpClient(HttpClientConfig.httpClientConfig().setParam("http.socket.timeout", 500));
            boolean gaveUp;
            try {
                from(a).config(impatient).accept("application/vnd.apache.arrow.stream")
                        .get("/api/v2/data/arrow-spike?values=4000&batch=1000&hold=true").asByteArray();
                gaveUp = false;
            } catch (Exception e) {   // read timed out after the first batch
                gaveUp = true;
            }
            assertTrue(gaveUp, "the client left mid-stream");
            Thread.sleep(200);
            assertEquals(1, anonymousInProgress(), "the stream is still being produced");
        } finally {
            arrowSpike("release");
        }
        // the control: once the stream has ended, the slot comes back
        awaitNoAnonymousInProgress();
    }

    @Test
    public void theLinkedAccountLookupNeverRunsOnTheEventLoop() {
        // a Multi endpoint's filters run on the event loop (review of #2436, item 5); the JDBC lookup must not
        List<Boolean> onEventLoop = new CopyOnWriteArrayList<>();
        callerKinds.replaceLookupForTests(identity -> {
            onEventLoop.add(Context.isOnEventLoopThread());
            return false;
        });
        String bob = bob();
        long charged = LimitsTestSupport.counter(metrics, AnonymousLimits.TOKENS_METRIC, new Tag("area", "v1"));
        from(newAddress()).auth().oauth2(bob).get("/api/v1/export/1/status-sse").then().statusCode(not(500));
        assertEquals(charged + 1, LimitsTestSupport.counter(metrics, AnonymousLimits.TOKENS_METRIC, new Tag("area", "v1")),
                "resolved off the loop, the unlinked login is still charged as anonymous");
        // the control: a blocking route
        callerKinds.replaceLookupForTests(identity -> {
            onEventLoop.add(Context.isOnEventLoopThread());
            return false;
        });
        from(newAddress()).auth().oauth2(bob).get(V2).then().statusCode(200);
        assertEquals(List.of(false, false), onEventLoop);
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
        // the address is at its concurrency (429, Retry-After: 1); its requests end while the client waits
        String a = newAddress();
        List<CompletableFuture<Integer>> held = hold(List.of(a, a));
        long refusedBefore = limited(metrics, "concurrency", "enforce");
        CompletableFuture<Void> releaser = CompletableFuture.runAsync(() -> {
            try {
                Thread.sleep(200);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            LimiterTestResource.release();
        }, LimitsTestSupport.CLIENTS);
        long start = System.nanoTime();
        assertNotNull(generatedClient(a).getCapabilities());
        long millis = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
        releaser.get(20, TimeUnit.SECONDS);
        for (CompletableFuture<Integer> f : held) {
            assertEquals(200, f.get(20, TimeUnit.SECONDS));
        }
        assertTrue(millis >= 900, "waited Retry-After (1 s) before the retry: " + millis + " ms");
        assertEquals(refusedBefore + 1, limited(metrics, "concurrency", "enforce"), "one 429, then the retry was served");
    }

    @Test
    public void theControlTheGeneratedClientDoesNotRetryARetryAfterOverTenSeconds() throws Exception {
        String a = newAddress();
        spendTheBurst(a, null);
        Response refused = from(a).filter(MATCHES_THE_SPEC).get(V2);
        refused.then().statusCode(429).body("reason", equalTo("rate"));
        int retryAfter = Integer.parseInt(refused.header("Retry-After"));
        assertTrue(retryAfter > 10, "a rate refusal at 0.01 tokens/s waits about 100 s: " + retryAfter + " s");
        long refusedBefore = limited(metrics, "rate", "enforce");
        long start = System.nanoTime();
        ApiException e = assertThrows(ApiException.class, () -> generatedClient(a).getCapabilities());
        long millis = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
        assertEquals(429, e.getCode());
        assertTrue(millis < 5000, "no wait: " + millis + " ms");
        assertEquals(refusedBefore + 1, limited(metrics, "rate", "enforce"), "sent once, not retried");
    }
}
