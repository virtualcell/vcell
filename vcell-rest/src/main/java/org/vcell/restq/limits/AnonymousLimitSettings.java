package org.vcell.restq.limits;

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

    @Inject
    public AnonymousLimitSettings(
            @ConfigProperty(name = MODE, defaultValue = "enforce") String mode,
            @ConfigProperty(name = BURST, defaultValue = "120") double burst,
            @ConfigProperty(name = RATE, defaultValue = "3") double rate,
            @ConfigProperty(name = HOURLY, defaultValue = "3000") double hourly,
            @ConfigProperty(name = CONCURRENT_PER_CLIENT, defaultValue = "16") int concurrentPerClient,
            @ConfigProperty(name = CONCURRENT, defaultValue = "10") int concurrent,
            @ConfigProperty(name = TRACKED_CLIENTS, defaultValue = "50000") int trackedClients,
            @ConfigProperty(name = BYTES_PER_TOKEN, defaultValue = "8388608") long bytesPerToken,
            @ConfigProperty(name = CLIENT_ADDRESS_HEADER, defaultValue = "X-Real-IP") String clientAddressHeader) {
        this.mode = LimitMode.parse(mode);
        this.numbers = new Numbers(burst, rate, hourly, concurrentPerClient, concurrent, trackedClients, bytesPerToken);
        this.clientAddressHeader = clientAddressHeader == null || clientAddressHeader.isBlank() ? null : clientAddressHeader.trim();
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
                + CLIENT_ADDRESS_HEADER + "=" + (clientAddressHeader == null ? "(peer address)" : clientAddressHeader);
    }
}
