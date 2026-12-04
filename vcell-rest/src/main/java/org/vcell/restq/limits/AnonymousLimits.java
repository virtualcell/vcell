package org.vcell.restq.limits;

import java.time.Duration;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

import io.quarkus.runtime.ShutdownEvent;
import io.quarkus.runtime.StartupEvent;
import io.quarkus.scheduler.Scheduled;
import io.vertx.ext.web.RoutingContext;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;
import jakarta.inject.Inject;
import org.eclipse.microprofile.metrics.Metadata;
import org.eclipse.microprofile.metrics.MetricRegistry;
import org.eclipse.microprofile.metrics.Tag;

/**
 * The pod's anonymous limiter (docs/api-v2-anonymous-limits-design.md §3.2, §5): the {@link AnonymousLimiter} on the
 * system clock, its windowed {@link RefusalLog} and its metrics. {@link AnonymousLimitFilter} admits requests through it.
 *
 * <p><b>For D-20 step 2 (the size debit, design §3.2):</b> the data area captures {@link #sizeDebitOfCurrentRequest()}
 * on the request's thread, and once a data read has sized its byte reservation it charges it (from any thread; or
 * {@link #debitReservedBytes(long)} in the request): an anonymous request is charged 1 more token for every
 * {@code bytes-per-token} reserved, after admission and even below zero, so the address's next request waits instead.
 * A request the limiter did not charge (a linked user, {@code off}, an exempt path) is not debited.
 */
@ApplicationScoped
public class AnonymousLimits {

    /** The charged request's address and area, in its {@link RoutingContext}, for {@link #debitReservedBytes}. */
    static final String CHARGED_KEY = "vcell.limits.charged";

    record Charged(ClientAddress address, String area) { }

    static final String REQUESTS_METRIC = "vcell_api_anonymous_requests_total";
    static final String TOKENS_METRIC = "vcell_api_anonymous_tokens_total";
    static final String LIMITED_METRIC = "vcell_api_anonymous_limited_total";
    static final String INFLIGHT_METRIC = "vcell_api_anonymous_inflight";
    static final String TRACKED_METRIC = "vcell_api_anonymous_tracked_clients";

    static final Metadata REQUESTS = Metadata.builder().withName(REQUESTS_METRIC)
            .withDescription("Anonymous requests (no token, or a login with no linked VCell account) the limiter charged, "
                    + "by area (core, data, v1); refusals are not counted here.").build();
    static final Metadata TOKENS = Metadata.builder().withName(TOKENS_METRIC)
            .withDescription("Tokens charged to anonymous requests, up front and by size, by area.").build();
    static final Metadata LIMITED = Metadata.builder().withName(LIMITED_METRIC)
            .withDescription("Anonymous requests refused (mode enforce) or that would have been (mode observe), by reason: "
                    + "rate, hourly, concurrency (429) or capacity (503).").build();
    static final Metadata INFLIGHT = Metadata.builder().withName(INFLIGHT_METRIC)
            .withDescription("Anonymous requests in progress on this pod.").build();
    static final Metadata TRACKED = Metadata.builder().withName(TRACKED_METRIC)
            .withDescription("Client addresses the anonymous limiter tracks on this pod.").build();

    static final String WAITING_METRIC = "vcell_api_anonymous_waiting";
    static final String WAITS_METRIC = "vcell_api_anonymous_waits_total";
    static final String WAIT_MILLIS_METRIC = "vcell_api_anonymous_wait_milliseconds_total";

    static final Metadata WAITING = Metadata.builder().withName(WAITING_METRIC)
            .withDescription("Anonymous requests waiting for this pod's anonymous capacity now (in observe: would-be "
                    + "waits).").build();
    static final Metadata WAITS = Metadata.builder().withName(WAITS_METRIC)
            .withDescription("Anonymous requests that waited (in observe: would have waited) for this pod's anonymous "
                    + "capacity, by mode and outcome: admitted, refused (timed out: also counted as a capacity refusal), "
                    + "abandoned (the client left).").build();
    static final Metadata WAIT_MILLIS = Metadata.builder().withName(WAIT_MILLIS_METRIC)
            .withDescription("Milliseconds waited for this pod's anonymous capacity by the waits that were admitted, by "
                    + "mode; divided by waits_total{outcome=admitted}, the mean wait.").build();

    @Inject
    AnonymousLimitSettings settings;

    @Inject
    MetricRegistry metrics;

    @Inject
    RoutingContext routingContext;

    private volatile AnonymousLimiter limiter;
    private volatile RefusalLog refusalLog;

    void onStart(@Observes StartupEvent event) {
        init();
        metrics.gauge(INFLIGHT, this, l -> l.limiter().inProgress());
        metrics.gauge(TRACKED, this, l -> l.limiter().trackedClients());
        metrics.gauge(WAITING, this, l -> l.limiter().waiting());
    }

    void onStop(@Observes ShutdownEvent event) {
        if (refusalLog != null) {
            refusalLog.flushAll();
        }
        ScheduledExecutorService t = timer;
        if (t != null) {
            t.shutdownNow();
        }
    }

    private synchronized void init() {
        if (limiter == null) {
            limiter = new AnonymousLimiter(settings.numbers(), settings.capacityQueueMax(), settings.concurrencyRetryAfter(),
                    settings.capacityRetryAfter(), System::nanoTime);
            refusalLog = new RefusalLog(settings.mode(), System::currentTimeMillis);
        }
    }

    AnonymousLimiter limiter() {
        if (limiter == null) {
            init();
        }
        return limiter;
    }

    RefusalLog refusalLog() {
        if (refusalLog == null) {
            init();
        }
        return refusalLog;
    }

    LimitMode mode() {
        return settings.mode();
    }

    /**
     * Admits an anonymous request costing {@code tokens}, or refuses it (counted, and logged per window). In
     * {@code observe} a refusal is counted and logged the same way; the caller then lets the request through.
     *
     * <p><b>The pod's capacity full</b> (amended 2026-12-04, design §4.1): when {@code capacity-wait} is above zero, a
     * request within its address's share waits for a slot ({@link AnonymousLimiter.Admission#waiting()}), if fewer than
     * {@code capacity-queue-max} wait already. Its wait is timed here: when {@code capacity-wait} passes without a slot it
     * is {@linkplain AnonymousLimiter.Admission#abandon() abandoned} and only then counted and logged as a
     * {@code capacity} refusal. In {@code enforce} the filter holds the request until then (without blocking a thread);
     * in {@code observe} the request is served at once and the wait goes on beside it, holding, once granted, the slot
     * for what is left of the request. A would-be {@code capacity} refusal is counted when that simulated wait ends
     * without a slot: a lower bound of {@code enforce}'s refusals under sustained load, since a served request ends
     * sooner than a waiting one would and so frees its slot earlier (design §4.1.2; review of #2450, item 5).
     */
    AnonymousLimiter.Admission admit(ClientAddress address, double tokens, String area, String userAgent, String path) {
        LimitMode mode = settings.mode();
        Duration wait = settings.capacityWait();
        boolean mayWait = !wait.isZero() && mode != LimitMode.OFF;
        AnonymousLimiter.Admission admission = limiter().admit(address.key(), tokens, mayWait);
        if (admission.admitted()) {
            counted(area, tokens);
            routingContext.put(CHARGED_KEY, new Charged(address, area));
        } else if (admission.waiting()) {
            routingContext.put(CHARGED_KEY, new Charged(address, area));
            long queuedAt = System.nanoTime();
            ScheduledFuture<?> timeout = timer().schedule(() -> {
                if (admission.abandon()) {
                    waited(mode, "refused");
                    refused(address, AnonymousLimiter.Reason.CAPACITY, mode, userAgent, path);
                }
            }, wait.toNanos(), TimeUnit.NANOSECONDS);
            admission.whenGranted().thenAccept(granted -> {
                if (granted) {
                    timeout.cancel(false);
                    waited(mode, "admitted");
                    waitTime(mode, System.nanoTime() - queuedAt);
                    counted(area, tokens);
                }
            });
        } else {
            refused(address, admission.refused(), mode, userAgent, path);
        }
        return admission;
    }

    /**
     * Ends the wait of a request whose client has gone ({@code enforce}): it leaves the queue holding nothing, and is
     * counted as abandoned, not as a refusal.
     *
     * @return true if it was waiting and has left; false if it had been granted meanwhile (it holds its slots)
     */
    boolean abandonWaiting(AnonymousLimiter.Admission admission) {
        if (!admission.abandon()) {
            return false;
        }
        waited(settings.mode(), "abandoned");
        return true;
    }

    private void counted(String area, double tokens) {
        metrics.counter(REQUESTS, new Tag("area", area)).inc();
        if (tokens > 0) {   // a free route (the announcement) is counted as a request, with no tokens
            metrics.counter(TOKENS, new Tag("area", area)).inc(Math.round(tokens));
        }
    }

    private void refused(ClientAddress address, AnonymousLimiter.Reason reason, LimitMode mode, String userAgent, String path) {
        metrics.counter(LIMITED, new Tag("reason", reason.value()), new Tag("mode", mode.value())).inc();
        refusalLog().record(address, reason, userAgent, path);
    }

    private void waited(LimitMode mode, String outcome) {
        metrics.counter(WAITS, new Tag("mode", mode.value()), new Tag("outcome", outcome)).inc();
    }

    private void waitTime(LimitMode mode, long nanos) {
        metrics.counter(WAIT_MILLIS, new Tag("mode", mode.value())).inc(TimeUnit.NANOSECONDS.toMillis(nanos));
    }

    /** The timer of the waits: one daemon thread, which only abandons waits whose time has passed (never blocks). */
    private ScheduledExecutorService timer() {
        ScheduledExecutorService t = timer;
        if (t == null) {
            synchronized (this) {
                if (timer == null) {
                    timer = Executors.newSingleThreadScheduledExecutor(r -> {
                        Thread thread = new Thread(r, "vcell-anonymous-wait-timer");
                        thread.setDaemon(true);
                        return thread;
                    });
                }
                t = timer;
            }
        }
        return t;
    }

    private volatile ScheduledExecutorService timer;

    /**
     * Charges the current request's address 1 token for every {@code bytes-per-token} bytes its data read reserved
     * (design §3.2), after admission and even below zero. Does nothing for a request the limiter did not charge.
     *
     * @return the tokens debited
     */
    public long debitReservedBytes(long bytes) {
        return sizeDebitOfCurrentRequest().debitReservedBytes(bytes);
    }

    /**
     * Where a request's size is charged (design §3.2), bound to the request's address while it is known. A data read
     * charges it after its reservation was sized, from any thread, after the request's context may have ended.
     */
    @FunctionalInterface
    public interface SizeDebit {
        /**
         * Charges 1 token for every {@code bytes-per-token} of {@code bytes}, even below zero; never throws.
         *
         * @return the tokens debited
         */
        long debitReservedBytes(long bytes);
    }

    /** The size debit of a request the limiter did not charge (a linked user, {@code off}, an exempt path). */
    public static final SizeDebit NO_DEBIT = bytes -> 0;

    /**
     * The current request's {@link SizeDebit}, captured now, on the request's thread: it holds the charged address,
     * not the request, so it may be called later from a storage worker or an I/O thread. {@link #NO_DEBIT} for a
     * request the limiter did not charge, or outside a request.
     */
    public SizeDebit sizeDebitOfCurrentRequest() {
        Object charged;
        try {
            charged = routingContext.get(CHARGED_KEY);
        } catch (RuntimeException e) {
            return NO_DEBIT;   // no active request
        }
        if (!(charged instanceof Charged c)) {
            return NO_DEBIT;
        }
        return bytes -> debit(c, bytes);
    }

    private long debit(Charged c, long bytes) {
        if (bytes <= 0) {
            return 0;
        }
        try {
            long tokens = bytes / bytesPerToken();
            if (tokens > 0) {
                limiter().debit(c.address().key(), tokens);
                metrics.counter(TOKENS, new Tag("area", c.area())).inc(tokens);
            }
            return tokens;
        } catch (RuntimeException e) {
            // the read is done and answered: a failed charge must not fail it (design §3.2)
            return 0;
        }
    }

    /** {@code bytes-per-token}, or a test's own (the fixtures' fields are far below 8 MB). */
    private long bytesPerToken() {
        Long override = bytesPerTokenForTesting;
        return override != null ? override : settings.numbers().bytesPerToken();
    }

    private volatile Long bytesPerTokenForTesting;

    /** Replaces {@code bytes-per-token} for the size debit (null: the setting again); for tests. */
    public void setBytesPerTokenForTesting(Long bytes) {
        bytesPerTokenForTesting = bytes;
    }

    /** The burst balance of the client at {@code address} (an {@code X-Real-IP} value) now; NaN if untracked. For tests. */
    public double burstBalanceForTesting(String address) {
        return limiter().burstBalance(ClientAddress.of(address, address).key());
    }

    /** Charges the client at {@code address} {@code tokens} more, even below zero; for tests. */
    public void debitForTesting(String address, double tokens) {
        limiter().debit(ClientAddress.of(address, address).key(), tokens);
    }

    /** Writes the refusal windows that have closed (design §5.2). */
    @Scheduled(every = "60s", delayed = "60s", concurrentExecution = Scheduled.ConcurrentExecution.SKIP)
    void sweepRefusalLog() {
        refusalLog().flushClosed();
    }
}
