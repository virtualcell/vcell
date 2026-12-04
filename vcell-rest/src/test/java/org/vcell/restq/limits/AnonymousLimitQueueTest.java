package org.vcell.restq.limits;

import static org.hamcrest.Matchers.equalTo;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.vcell.restq.limits.LimitsTestSupport.BURST;
import static org.vcell.restq.limits.LimitsTestSupport.CAPACITY_RETRY_AFTER;
import static org.vcell.restq.limits.LimitsTestSupport.CAPACITY_WAIT_SECONDS;
import static org.vcell.restq.limits.LimitsTestSupport.HOLD;
import static org.vcell.restq.limits.LimitsTestSupport.MATCHES_THE_SPEC;
import static org.vcell.restq.limits.LimitsTestSupport.POD;
import static org.vcell.restq.limits.LimitsTestSupport.QUEUE_MAX;
import static org.vcell.restq.limits.LimitsTestSupport.V2;
import static org.vcell.restq.limits.LimitsTestSupport.VERSION;
import static org.vcell.restq.limits.LimitsTestSupport.from;
import static org.vcell.restq.limits.LimitsTestSupport.limited;
import static org.vcell.restq.limits.LimitsTestSupport.newAddress;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.TestProfile;
import io.quarkus.test.keycloak.client.KeycloakTestClient;
import io.restassured.config.HttpClientConfig;
import io.restassured.config.RestAssuredConfig;
import io.restassured.response.Response;
import io.vertx.core.Vertx;
import jakarta.inject.Inject;
import org.eclipse.microprofile.metrics.Gauge;
import org.eclipse.microprofile.metrics.MetricID;
import org.eclipse.microprofile.metrics.MetricRegistry;
import org.eclipse.microprofile.metrics.Tag;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.vcell.api.dto.problem.Problem;
import org.vcell.api.dto.problem.ProblemType;
import org.vcell.restq.TestEndpointUtils.TestOIDCUsers;

/**
 * Waiting for the pod's anonymous capacity, through real requests (docs/api-v2-anonymous-limits-design.md §4.1,
 * amended 2026-12-04 after the D-20 trial's classroom burst): in {@code enforce} a request within its address's share
 * that finds the capacity ({@value LimitsTestSupport#POD}) full waits up to {@value LimitsTestSupport#CAPACITY_WAIT_SECONDS}
 * s, at most {@value LimitsTestSupport#QUEUE_MAX} at once, instead of being refused. The controls: with the wait at 0
 * ({@link AnonymousLimitFilterTest#thePodsAnonymousCapacityIsRefusedWith503AndALinkedUserIsServed}, profile
 * {@link LimitsTestSupport.Enforce}) the same request is {@code 503} at once; a full queue is {@code 503} at once here.
 *
 * <p>The profile runs one event loop, so a request that blocked it while waiting would stop every other request; the
 * event-loop test measures that, with its negative control (the loop blocked on purpose).
 */
@QuarkusTest
@TestProfile(LimitsTestSupport.Queue.class)
public class AnonymousLimitQueueTest {

    @Inject
    AnonymousLimits limits;

    @Inject
    MetricRegistry metrics;

    @Inject
    CallerKinds callerKinds;

    @Inject
    Vertx vertx;

    final KeycloakTestClient keycloakClient = new KeycloakTestClient();

    @BeforeEach
    public void reset() {
        LimiterTestResource.resetHold();
        callerKinds.replaceLookupForTests(null);
    }

    @AfterEach
    public void releaseHolds() throws InterruptedException {
        LimiterTestResource.release();
        callerKinds.replaceLookupForTests(null);
        awaitNothingInProgress();
    }

    /** Fills the pod's anonymous capacity with requests that stay in progress until {@link LimiterTestResource#release()}. */
    private List<CompletableFuture<Integer>> fillThePod() throws InterruptedException {
        List<CompletableFuture<Integer>> held = new ArrayList<>();
        for (int i = 0; i < POD; i++) {
            String address = newAddress();
            held.add(LimitsTestSupport.async(() -> from(address).get(HOLD).statusCode()));
        }
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(20);
        while (LimiterTestResource.holding.get() < POD && System.nanoTime() < deadline) {
            Thread.sleep(20);
        }
        assertEquals(POD, LimiterTestResource.holding.get(), "the pod's anonymous capacity is full");
        assertEquals(POD, limits.limiter().inProgress());
        return held;
    }

    private void awaitWaiting(int n) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (limits.limiter().waiting() != n && System.nanoTime() < deadline) {
            Thread.sleep(10);
        }
        assertEquals(n, limits.limiter().waiting(), "requests waiting");
    }

    private void awaitNothingInProgress() throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while ((limits.limiter().inProgress() > 0 || limits.limiter().waiting() > 0) && System.nanoTime() < deadline) {
            Thread.sleep(10);
        }
        assertEquals(0, limits.limiter().inProgress(), "no leaked slot");
        assertEquals(0, limits.limiter().waiting(), "nobody waits");
    }

    /** The gauge {@code vcell_api_anonymous_waiting}, as /q/metrics exports it. */
    private long waitingGauge() {
        Gauge<?> g = metrics.getGauge(new MetricID(AnonymousLimits.WAITING_METRIC));
        return g == null ? -1 : ((Number) g.getValue()).longValue();
    }

    private long waits(String outcome) {
        return LimitsTestSupport.counter(metrics, AnonymousLimits.WAITS_METRIC, new Tag("mode", "enforce"),
                new Tag("outcome", outcome));
    }

    private static void releaseAndWait(List<CompletableFuture<Integer>> held) throws Exception {
        LimiterTestResource.release();
        for (CompletableFuture<Integer> f : held) {
            assertEquals(200, f.get(20, TimeUnit.SECONDS));
        }
    }

    @Test
    public void aRequestThatFindsThePodFullWaitsAndIsServedWhenASlotFrees() throws Exception {
        List<CompletableFuture<Integer>> held = fillThePod();
        long refused = limited(metrics, "capacity", "enforce");
        long admittedAfterWait = waits("admitted");
        String a = newAddress();
        long start = System.nanoTime();
        CompletableFuture<Response> fifth = LimitsTestSupport.async(() -> from(a).filter(MATCHES_THE_SPEC).get(V2));
        awaitWaiting(1);
        assertEquals(1, waitingGauge(), "vcell_api_anonymous_waiting");
        assertFalse(fifth.isDone(), "it waits, it is not refused");
        Thread.sleep(300);
        releaseAndWait(held);
        Response r = fifth.get(20, TimeUnit.SECONDS);
        long millis = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
        r.then().statusCode(200);
        assertTrue(millis >= 300 && millis < CAPACITY_WAIT_SECONDS * 1000L, "served after its wait: " + millis + " ms");
        assertEquals(refused, limited(metrics, "capacity", "enforce"), "a wait that is served is no refusal");
        assertEquals(admittedAfterWait + 1, waits("admitted"));
        assertEquals(0, waitingGauge());
        awaitNothingInProgress();
    }

    @Test
    public void aFullQueueIsRefused503AtOnce() throws Exception {
        List<CompletableFuture<Integer>> held = fillThePod();
        List<CompletableFuture<Response>> waiting = new ArrayList<>();
        for (int i = 0; i < QUEUE_MAX; i++) {
            String address = newAddress();
            waiting.add(LimitsTestSupport.async(() -> from(address).get(V2)));
        }
        awaitWaiting(QUEUE_MAX);
        long refused = limited(metrics, "capacity", "enforce");
        String late = newAddress();
        long start = System.nanoTime();
        from(late).filter(MATCHES_THE_SPEC).get(V2).then().statusCode(503).contentType(Problem.MEDIA_TYPE)
                .header("Retry-After", CAPACITY_RETRY_AFTER)
                .body("type", equalTo(ProblemType.SERVICE_UNAVAILABLE.type()))
                .body("detail", equalTo(AnonymousLimitFilter.CAPACITY_DETAIL));
        assertTrue(TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start) < 1000, "at once");
        assertEquals(refused + 1, limited(metrics, "capacity", "enforce"));
        assertEquals(BURST, limits.burstBalanceForTesting(late), 0.5, "a refused request takes no tokens");
        // the waiters are served once slots free
        releaseAndWait(held);
        for (CompletableFuture<Response> f : waiting) {
            f.get(20, TimeUnit.SECONDS).then().statusCode(200);
        }
        awaitNothingInProgress();
    }

    @Test
    public void aWaitThatTimesOutIs503WithRetryAfterAndTakesNothing() throws Exception {
        List<CompletableFuture<Integer>> held = fillThePod();
        long refused = limited(metrics, "capacity", "enforce");
        long timedOut = waits("refused");
        String a = newAddress();
        long start = System.nanoTime();
        Response r = from(a).filter(MATCHES_THE_SPEC).get(V2);
        long millis = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
        r.then().statusCode(503).contentType(Problem.MEDIA_TYPE).header("Retry-After", CAPACITY_RETRY_AFTER)
                .body("detail", equalTo(AnonymousLimitFilter.CAPACITY_DETAIL));
        assertTrue(millis >= CAPACITY_WAIT_SECONDS * 1000L - 200, "refused only after its wait: " + millis + " ms");
        assertEquals(refused + 1, limited(metrics, "capacity", "enforce"), "counted once, when the wait ended");
        assertEquals(timedOut + 1, waits("refused"));
        assertEquals(BURST, limits.burstBalanceForTesting(a), 0.5, "its token was given back");
        assertEquals(0, limits.limiter().waiting());
        assertEquals(POD, limits.limiter().inProgress(), "it never took a slot");
        releaseAndWait(held);
        awaitNothingInProgress();
    }

    @Test
    public void aClientThatLeavesWhileItWaitsLeaksNoSlotAndTheGaugeReturnsToZero() throws Exception {
        List<CompletableFuture<Integer>> held = fillThePod();
        long abandoned = waits("abandoned");
        long refused = limited(metrics, "capacity", "enforce");
        String a = newAddress();
        RestAssuredConfig impatient = RestAssuredConfig.config()
                .httpClient(HttpClientConfig.httpClientConfig().setParam("http.socket.timeout", 500));
        CompletableFuture<Boolean> gaveUp = LimitsTestSupport.async(() -> {
            try {
                from(a).config(impatient).get(V2);
                return false;
            } catch (Exception e) {   // read timed out: the client closed its connection
                return true;
            }
        });
        assertTrue(gaveUp.get(20, TimeUnit.SECONDS), "the client gave up");
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(CAPACITY_WAIT_SECONDS - 1);
        // the place is given up first, then counted: wait for both
        while ((limits.limiter().waiting() > 0 || waits("abandoned") == abandoned) && System.nanoTime() < deadline) {
            Thread.sleep(10);
        }
        assertEquals(0, limits.limiter().waiting(), "its place was given up when it left, before its wait ended");
        assertEquals(0, waitingGauge());
        assertEquals(abandoned + 1, waits("abandoned"));
        assertEquals(refused, limited(metrics, "capacity", "enforce"), "a client that left is not a refusal");
        assertEquals(POD, limits.limiter().inProgress(), "it never took a slot");
        assertEquals(BURST, limits.burstBalanceForTesting(a), 0.5, "its token was given back");
        // the control: the slots it did not take are all handed back by their own requests
        releaseAndWait(held);
        awaitNothingInProgress();
        from(a).get(V2).then().statusCode(200);
    }

    @Inject
    AnonymousLimitSettings settings;

    @Inject
    org.vcell.restq.v2.data.AnonymousDataSharesCheck dataShares;

    /**
     * Every limit is a runtime setting a site tunes in vcell-fluxcd (amended 2026-12-04): this profile overrides the
     * capacity, its wait and queue, its {@code Retry-After} and the data share's queue and {@code Retry-After}, and the
     * pod reads them (the other tests here show the behaviour follows: a 4 s wait, a queue of 2, {@code Retry-After: 3}).
     * The control, the code defaults without the overrides: {@code AnonymousLimitSettingsDefaultsTest}.
     */
    @Test
    public void theOverriddenSettingsAreTheOnesThePodRuns() {
        assertEquals(POD, settings.numbers().concurrent());
        assertEquals(java.time.Duration.ofSeconds(CAPACITY_WAIT_SECONDS), settings.capacityWait());
        assertEquals(QUEUE_MAX, settings.capacityQueueMax());
        assertEquals(Integer.parseInt(CAPACITY_RETRY_AFTER), settings.capacityRetryAfter());
        String data = dataShares.describe();
        assertTrue(data.contains("vcell.api.data.anonymous-queue-wait=3000ms"), data);
        assertTrue(data.contains("vcell.api.data.anonymous-queue-max=7"), data);
        assertTrue(data.contains("vcell.api.data.anonymous-retry-after=4s"), data);
        assertTrue(settings.describe().contains("vcell.api.anonymous.capacity-retry-after=3s"), settings.describe());
    }

    /** The generated Java client as the desktop builds it ({@code RetryAfterHttpClient}), from {@code address}. */
    private org.vcell.restclient.api.ServerApi generatedClient(String address) {
        org.vcell.restclient.ApiClient apiClient = org.vcell.restq.TestEndpointUtils.createUnAuthenticatedAPIClient(testPort);
        apiClient.setHttpClientBuilder(org.vcell.restclient.CustomApiClientCode.createHttpClientBuilder(false));
        apiClient.setRequestInterceptor(request -> request.header("X-Real-IP", address));
        return new org.vcell.restclient.api.ServerApi(apiClient);
    }

    @org.eclipse.microprofile.config.inject.ConfigProperty(name = "quarkus.http.test-port")
    Integer testPort;

    @Test
    public void theGeneratedClientRetriesA503WithRetryAfterAndSucceeds() throws Exception {
        // the desktop's side (amended 2026-12-04): the queue is full, so the server answers 503 with Retry-After: 3 (this profile's capacity-retry-after) at
        // once; the client waits it and asks again, and by then a slot has freed
        List<CompletableFuture<Integer>> held = fillThePod();
        List<CompletableFuture<Response>> waiting = new ArrayList<>();
        for (int i = 0; i < QUEUE_MAX; i++) {
            String address = newAddress();
            waiting.add(LimitsTestSupport.async(() -> from(address).get(V2)));
        }
        awaitWaiting(QUEUE_MAX);
        long refused = limited(metrics, "capacity", "enforce");
        CompletableFuture<Void> releaser = CompletableFuture.runAsync(() -> {
            try {
                Thread.sleep(500);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            LimiterTestResource.release();
        }, LimitsTestSupport.CLIENTS);
        long start = System.nanoTime();
        org.junit.jupiter.api.Assertions.assertNotNull(generatedClient(newAddress()).getCapabilities());
        long millis = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
        releaser.get(20, TimeUnit.SECONDS);
        assertTrue(millis >= 2300, "waited Retry-After (3 s, less at most 20%) before the retry: " + millis + " ms");
        assertEquals(refused + 1, limited(metrics, "capacity", "enforce"), "one 503, then the retry was served");
        for (CompletableFuture<Integer> f : held) {
            assertEquals(200, f.get(20, TimeUnit.SECONDS));
        }
        for (CompletableFuture<Response> f : waiting) {
            f.get(20, TimeUnit.SECONDS).then().statusCode(200);
        }
        awaitNothingInProgress();
    }

    /** How long {@code GET /api/v2/version} takes now: it needs the (only) event loop. */
    private static long versionMillis() {
        long start = System.nanoTime();
        from(newAddress()).get(VERSION).then().statusCode(200);
        return TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
    }

    @Test
    public void aRequestWaitingOnTheEventLoopNeverBlocksIt() throws Exception {
        // the export status stream is a non-blocking route: its filters run on the event loop (review of #2436, item 5)
        callerKinds.replaceLookupForTests(identity -> false);   // bob: an unlinked login, anonymous
        String bob = keycloakClient.getAccessToken(TestOIDCUsers.bob.name());
        versionMillis();   // warm up
        List<CompletableFuture<Integer>> held = fillThePod();
        String a = newAddress();
        CompletableFuture<Integer> stream = LimitsTestSupport.async(
                () -> from(a).auth().oauth2(bob).get("/api/v1/export/1/status-sse").statusCode());
        awaitWaiting(1);
        // the only event loop still serves other requests while the stream's request waits on it
        long whileWaiting = versionMillis();
        assertTrue(whileWaiting < 1000, "the event loop is free while a request waits: " + whileWaiting + " ms");
        assertEquals(1, limits.limiter().waiting(), "and it still waits");
        // the negative control: with the event loop blocked on purpose, the same probe is held up
        io.vertx.core.Context loop = vertx.getOrCreateContext();
        assertTrue(loop.isEventLoopContext());
        loop.runOnContext(v -> {
            try {
                Thread.sleep(1500);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        });
        long whileBlocked = versionMillis();
        assertTrue(whileBlocked >= 1000, "the probe sees a blocked event loop: " + whileBlocked + " ms");
        // a slot frees: the stream's request is admitted
        releaseAndWait(held);
        int status = stream.get(20, TimeUnit.SECONDS);
        assertNotEquals(503, status, "admitted after its wait");
        assertNotEquals(500, status);
        awaitNothingInProgress();
    }
}
