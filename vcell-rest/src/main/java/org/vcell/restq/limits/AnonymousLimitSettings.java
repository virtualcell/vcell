package org.vcell.restq.limits;

import java.time.Duration;

import io.quarkus.runtime.StartupEvent;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;
import jakarta.inject.Inject;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.eclipse.microprofile.config.inject.ConfigProperty;

/**
 * The settings of the anonymous limiter (docs/api-v2-anonymous-limits-design.md §4.1, D20-4, D20-12), all per pod. Each
 * is set per site by its UPPER_SNAKE environment variable. Checked, and logged in one line, at startup: a value out of
 * range stops vcell-rest from starting.
 */
@ApplicationScoped
public class AnonymousLimitSettings {

    private static final Logger lg = LogManager.getLogger(AnonymousLimitSettings.class);

    public static final String MODE = "vcell.api.anonymous.limits";
    public static final String BURST = "vcell.api.anonymous.burst";
    public static final String RATE = "vcell.api.anonymous.rate";
    public static final String HOURLY = "vcell.api.anonymous.hourly";
    public static final String CONCURRENT_PER_CLIENT = "vcell.api.anonymous.concurrent-per-client";
    public static final String CONCURRENT = "vcell.api.anonymous.concurrent";
    public static final String TRACKED_CLIENTS = "vcell.api.anonymous.tracked-clients";
    public static final String BYTES_PER_TOKEN = "vcell.api.anonymous.bytes-per-token";
    public static final String CLIENT_ADDRESS_HEADER = "vcell.api.client-address-header";
    public static final String CAPACITY_WAIT = "vcell.api.anonymous.capacity-wait";
    public static final String CAPACITY_QUEUE_MAX = "vcell.api.anonymous.capacity-queue-max";
    public static final String CAPACITY_RETRY_AFTER = "vcell.api.anonymous.capacity-retry-after";
    public static final String CONCURRENCY_RETRY_AFTER = "vcell.api.anonymous.concurrency-retry-after";
    public static final String HEAVY_WEIGHT = "vcell.api.anonymous.heavy-weight";
    public static final String HEAVY_ROUTES = "vcell.api.anonymous.heavy-routes";
    public static final String FREE_ROUTES = "vcell.api.anonymous.free-routes";

    /** The longest {@code Retry-After} these settings may give: the desktop waits for at most 10 s. */
    static final int MAX_RETRY_AFTER = 10;

    /** The longest {@code capacity-wait} may be: the desktop's metadata reads give up after 30 s. */
    static final Duration MAX_CAPACITY_WAIT = Duration.ofSeconds(20);

    /** The numbers, as the limiter's core takes them. */
    public record Numbers(double burst, double ratePerSecond, double hourly, int concurrentPerClient, int concurrent,
                          int trackedClients, long bytesPerToken) {

        /** @throws IllegalStateException for a value out of range */
        public Numbers {
            check(burst >= 1, BURST, "at least 1", burst);
            check(ratePerSecond > 0, RATE, "above 0", ratePerSecond);
            check(hourly >= 1, HOURLY, "at least 1", hourly);
            check(concurrentPerClient >= 1, CONCURRENT_PER_CLIENT, "at least 1", concurrentPerClient);
            check(concurrent >= 1, CONCURRENT, "at least 1", concurrent);
            check(trackedClients >= 1, TRACKED_CLIENTS, "at least 1", trackedClients);
            check(bytesPerToken >= 1, BYTES_PER_TOKEN, "at least 1", bytesPerToken);
        }

        private static void check(boolean ok, String name, String rule, Object value) {
            if (!ok) {
                throw new IllegalStateException(name + " must be " + rule + ", not " + value
                        + " (docs/api-v2-anonymous-limits-design.md §4.1)");
            }
        }
    }

    private final LimitMode mode;
    private final Numbers numbers;
    private final String clientAddressHeader;
    private final Duration capacityWait;
    private final int capacityQueueMax;
    private final int capacityRetryAfter;
    private final int concurrencyRetryAfter;
    private final RouteWeights routeWeights;

    /** With the code defaults of {@code capacity-wait} (10 s) and {@code capacity-queue-max} (50). */
    public AnonymousLimitSettings(String mode, double burst, double rate, double hourly, int concurrentPerClient,
                                  int concurrent, int trackedClients, long bytesPerToken, String clientAddressHeader) {
        this(mode, burst, rate, hourly, concurrentPerClient, concurrent, trackedClients, bytesPerToken, clientAddressHeader,
                Duration.ofSeconds(10), 50);
    }

    /** With the code defaults of the {@code Retry-After}s and the route weights. */
    public AnonymousLimitSettings(String mode, double burst, double rate, double hourly, int concurrentPerClient,
                                  int concurrent, int trackedClients, long bytesPerToken, String clientAddressHeader,
                                  Duration capacityWait, int capacityQueueMax) {
        this(mode, burst, rate, hourly, concurrentPerClient, concurrent, trackedClients, bytesPerToken, clientAddressHeader,
                capacityWait, capacityQueueMax, AnonymousLimiter.DEFAULT_CAPACITY_RETRY_AFTER,
                AnonymousLimiter.DEFAULT_CONCURRENCY_RETRY_AFTER, RouteWeights.HEAVY, RouteWeights.DEFAULT_HEAVY_ROUTES,
                RouteWeights.DEFAULT_FREE_ROUTES);
    }

    /**
     * Every setting is read here, at runtime, when the bean is created (MicroProfile Config: the environment variable,
     * then {@code application.properties}): a site changes one in vcell-fluxcd's {@code rest.env} / {@code rest-data.env}
     * and rolls the deployment, with no new build (amended 2026-12-04, design §4.1).
     */
    @Inject
    public AnonymousLimitSettings(
            @ConfigProperty(name = MODE, defaultValue = "enforce") String mode,
            @ConfigProperty(name = BURST, defaultValue = "120") double burst,
            @ConfigProperty(name = RATE, defaultValue = "3") double rate,
            @ConfigProperty(name = HOURLY, defaultValue = "3000") double hourly,
            @ConfigProperty(name = CONCURRENT_PER_CLIENT, defaultValue = "64") int concurrentPerClient,
            @ConfigProperty(name = CONCURRENT, defaultValue = "10") int concurrent,
            @ConfigProperty(name = TRACKED_CLIENTS, defaultValue = "50000") int trackedClients,
            @ConfigProperty(name = BYTES_PER_TOKEN, defaultValue = "8388608") long bytesPerToken,
            @ConfigProperty(name = CLIENT_ADDRESS_HEADER, defaultValue = "X-Real-IP") String clientAddressHeader,
            @ConfigProperty(name = CAPACITY_WAIT, defaultValue = "10s") Duration capacityWait,
            @ConfigProperty(name = CAPACITY_QUEUE_MAX, defaultValue = "50") int capacityQueueMax,
            @ConfigProperty(name = CAPACITY_RETRY_AFTER, defaultValue = "2") int capacityRetryAfter,
            @ConfigProperty(name = CONCURRENCY_RETRY_AFTER, defaultValue = "1") int concurrencyRetryAfter,
            @ConfigProperty(name = HEAVY_WEIGHT, defaultValue = "10") int heavyWeight,
            @ConfigProperty(name = HEAVY_ROUTES, defaultValue = RouteWeights.DEFAULT_HEAVY_ROUTES) String heavyRoutes,
            @ConfigProperty(name = FREE_ROUTES, defaultValue = RouteWeights.DEFAULT_FREE_ROUTES) String freeRoutes) {
        this.mode = LimitMode.parse(mode);
        this.numbers = new Numbers(burst, rate, hourly, concurrentPerClient, concurrent, trackedClients, bytesPerToken);
        this.clientAddressHeader = clientAddressHeader == null || clientAddressHeader.isBlank() ? null : clientAddressHeader.trim();
        if (capacityWait == null || capacityWait.isNegative() || capacityWait.compareTo(MAX_CAPACITY_WAIT) > 0) {
            throw new IllegalStateException(CAPACITY_WAIT + " must be 0 to " + MAX_CAPACITY_WAIT.toSeconds() + " s, not "
                    + capacityWait + " (docs/api-v2-anonymous-limits-design.md §4.1)");
        }
        if (capacityQueueMax < 0) {
            throw new IllegalStateException(CAPACITY_QUEUE_MAX + " must be at least 0, not " + capacityQueueMax
                    + " (docs/api-v2-anonymous-limits-design.md §4.1)");
        }
        this.capacityWait = capacityWait;
        this.capacityQueueMax = capacityQueueMax;
        checkRetryAfter(CAPACITY_RETRY_AFTER, capacityRetryAfter);
        checkRetryAfter(CONCURRENCY_RETRY_AFTER, concurrencyRetryAfter);
        this.capacityRetryAfter = capacityRetryAfter;
        this.concurrencyRetryAfter = concurrencyRetryAfter;
        if (heavyWeight < 1) {
            throw new IllegalStateException(HEAVY_WEIGHT + " must be at least 1, not " + heavyWeight
                    + " (docs/api-v2-anonymous-limits-design.md §4.1)");
        }
        this.routeWeights = new RouteWeights(heavyWeight, RouteWeights.parse(heavyRoutes), RouteWeights.parse(freeRoutes));
    }

    private static void checkRetryAfter(String name, int seconds) {
        if (seconds < 1 || seconds > MAX_RETRY_AFTER) {
            throw new IllegalStateException(name + " must be 1 to " + MAX_RETRY_AFTER + " s (the desktop waits for at most "
                    + MAX_RETRY_AFTER + "), not " + seconds + " (docs/api-v2-anonymous-limits-design.md §4.1)");
        }
    }

    /** {@code capacity-retry-after}: the {@code Retry-After} of the pod's capacity {@code 503} (2 s). */
    public int capacityRetryAfter() {
        return capacityRetryAfter;
    }

    /** {@code concurrency-retry-after}: the {@code Retry-After} of a per-address concurrency {@code 429} (1 s). */
    public int concurrencyRetryAfter() {
        return concurrencyRetryAfter;
    }

    /** The up-front weights: {@code heavy-weight}, {@code heavy-routes}, {@code free-routes}. */
    RouteWeights routeWeights() {
        return routeWeights;
    }

    /**
     * {@code capacity-wait} (amended 2026-12-04, design §4.1): how long an anonymous request within its address's share
     * waits for the pod's anonymous capacity before it is refused {@code 503}. Zero: refused at once, as before.
     */
    public Duration capacityWait() {
        return capacityWait;
    }

    /** {@code capacity-queue-max}: the most anonymous requests that wait for the pod's capacity at once (0: none). */
    public int capacityQueueMax() {
        return capacityQueueMax;
    }

    public LimitMode mode() {
        LimitMode override = modeForTesting;
        return override != null ? override : mode;
    }

    private volatile LimitMode modeForTesting;

    /**
     * Replaces the mode (null: the setting again); for tests in the default test profile, whose mode is {@code observe},
     * that must see a refusal ({@code enforce}) without a profile of their own (a Quarkus restart).
     */
    public void setModeForTesting(LimitMode replacement) {
        modeForTesting = replacement;
    }

    public Numbers numbers() {
        return numbers;
    }

    /** The header holding the client's address, set by the ingress ({@code X-Real-IP}); null: always the peer. */
    public String clientAddressHeader() {
        return clientAddressHeader;
    }

    void onStart(@Observes StartupEvent event) {
        lg.info(describe());
    }

    /** The startup line: the mode and the numbers (design §5.2). */
    String describe() {
        return "anonymous limits: " + MODE + "=" + mode.value() + ", " + BURST + "=" + numbers.burst() + ", " + RATE + "="
                + numbers.ratePerSecond() + "/s, " + HOURLY + "=" + numbers.hourly() + "/h, " + CONCURRENT_PER_CLIENT + "="
                + numbers.concurrentPerClient() + ", " + CONCURRENT + "=" + numbers.concurrent() + ", " + TRACKED_CLIENTS
                + "=" + numbers.trackedClients() + ", " + BYTES_PER_TOKEN + "=" + numbers.bytesPerToken() + ", "
                + CLIENT_ADDRESS_HEADER + "=" + (clientAddressHeader == null ? "(peer address)" : clientAddressHeader)
                + ", " + CAPACITY_WAIT + "=" + capacityWait.toMillis() + "ms, " + CAPACITY_QUEUE_MAX + "=" + capacityQueueMax
                + ", " + CAPACITY_RETRY_AFTER + "=" + capacityRetryAfter + "s, " + CONCURRENCY_RETRY_AFTER + "="
                + concurrencyRetryAfter + "s, " + HEAVY_WEIGHT + "=" + routeWeights.heavyWeight() + ", " + HEAVY_ROUTES + "="
                + String.join(",", routeWeights.heavyRoutes()) + ", " + FREE_ROUTES + "="
                + (routeWeights.freeRoutes().isEmpty() ? "none" : String.join(",", routeWeights.freeRoutes()));
    }
}
