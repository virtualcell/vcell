package org.vcell.restq.limits;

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
 * <p><b>For D-20 step 2 (the size debit, design §3.2):</b> once a data read has sized its byte reservation, it calls
 * {@link #debitReservedBytes(long)} in the request: an anonymous request is charged 1 more token for every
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
    }

    void onStop(@Observes ShutdownEvent event) {
        if (refusalLog != null) {
            refusalLog.flushAll();
        }
    }

    private synchronized void init() {
        if (limiter == null) {
            limiter = new AnonymousLimiter(settings.numbers(), System::nanoTime);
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
     */
    AnonymousLimiter.Admission admit(ClientAddress address, double tokens, String area, String userAgent, String path) {
        AnonymousLimiter.Admission admission = limiter().admit(address.key(), tokens);
        if (admission.admitted()) {
            metrics.counter(REQUESTS, new Tag("area", area)).inc();
            metrics.counter(TOKENS, new Tag("area", area)).inc(Math.round(tokens));
            routingContext.put(CHARGED_KEY, new Charged(address, area));
        } else {
            metrics.counter(LIMITED, new Tag("reason", admission.refused().value()), new Tag("mode", settings.mode().value())).inc();
            refusalLog().record(address, admission.refused(), userAgent, path);
        }
        return admission;
    }

    /**
     * Charges the current request's address 1 token for every {@code bytes-per-token} bytes its data read reserved
     * (design §3.2), after admission and even below zero. Does nothing for a request the limiter did not charge.
     *
     * @return the tokens debited
     */
    public long debitReservedBytes(long bytes) {
        Object charged;
        try {
            charged = routingContext.get(CHARGED_KEY);
        } catch (RuntimeException e) {
            return 0;   // no active request
        }
        if (!(charged instanceof Charged c) || bytes <= 0) {
            return 0;
        }
        long tokens = bytes / settings.numbers().bytesPerToken();
        if (tokens > 0) {
            limiter().debit(c.address().key(), tokens);
            metrics.counter(TOKENS, new Tag("area", c.area())).inc(tokens);
        }
        return tokens;
    }

    /** Writes the refusal windows that have closed (design §5.2). */
    @Scheduled(every = "60s", delayed = "60s", concurrentExecution = Scheduled.ConcurrentExecution.SKIP)
    void sweepRefusalLog() {
        refusalLog().flushClosed();
    }
}
