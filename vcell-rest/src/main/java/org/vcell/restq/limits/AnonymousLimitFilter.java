package org.vcell.restq.limits;

import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import io.quarkus.security.identity.SecurityIdentity;
import io.quarkus.vertx.http.runtime.security.QuarkusHttpUser;
import io.smallrye.mutiny.Uni;
import io.smallrye.mutiny.infrastructure.Infrastructure;
import io.vertx.core.Vertx;
import io.vertx.core.http.HttpServerResponse;
import io.vertx.core.net.SocketAddress;
import io.vertx.ext.web.RoutingContext;
import jakarta.inject.Inject;
import jakarta.ws.rs.Priorities;
import jakarta.ws.rs.container.ContainerRequestContext;
import jakarta.ws.rs.core.Response;
import org.jboss.resteasy.reactive.server.ServerRequestFilter;
import org.jboss.resteasy.reactive.server.SimpleResourceInfo;
import org.jboss.resteasy.reactive.server.core.CurrentRequestManager;
import org.jboss.resteasy.reactive.server.core.ResteasyReactiveRequestContext;
import org.vcell.restq.telemetry.RequestLogFilter;
import org.vcell.restq.v2.ApiAreas;
import org.vcell.restq.v2.problems.ProblemResponses;

/**
 * The anonymous limiter in front of every {@code /api/v1} and {@code /api/v2} endpoint
 * (docs/api-v2-anonymous-limits-design.md §3.2, §3.5, §5.2; D20-2 to D20-7, D20-11, D20-12). It runs after a resource
 * method has been matched and after proactive authentication, so it knows whether a valid token was sent, and before
 * the request log filter, so a refusal writes no request line.
 *
 * <p>For an anonymous caller ({@link CallerKinds}: no token, or a login with no linked VCell account) it charges the
 * request's tokens ({@link RouteWeights}) to the client's address ({@link ClientAddress}), and refuses it when the
 * address is over its share ({@code 429 too-many-requests}, {@code reason} and {@code Retry-After}) or the pod's
 * anonymous capacity is full ({@code 503 service-unavailable}, {@code Retry-After: 2}). An admitted request holds its
 * concurrency slots until its response has ended. Linked VCell users and {@code GET /api/v2/version} are never charged;
 * {@code GET /api/v2/announcement} costs 0 tokens but is otherwise admitted like any other request.
 *
 * <p>It also marks the request for the request log: an anonymous request's line gains {@code client.ip} and
 * {@code url.path} ({@link #ANONYMOUS_CLIENT_KEY}); a refused request writes no line at all ({@link #REFUSED_KEY}).
 */
public class AnonymousLimitFilter {

    /** Set in the {@link RoutingContext} of a refused request: the request log writes no line for it (design §5.2). */
    public static final String REFUSED_KEY = RequestLogFilter.REFUSED_KEY;
    /** The {@link ClientAddress} of an anonymous request, in its {@link RoutingContext}, for the request log line. */
    public static final String ANONYMOUS_CLIENT_KEY = RequestLogFilter.ANONYMOUS_CLIENT_IP_KEY;

    /** The {@code too-many-requests} detail: the reason, without the numbers (design §3.5). */
    static final String TOO_MANY_DETAIL = "Too many requests from your address without sign-in. Wait and retry, or sign in.";
    /** The detail of the {@code 503} for the pod's anonymous capacity. */
    static final String CAPACITY_DETAIL = "The server is busy serving visitors who are not signed in. Try again shortly, "
            + "or sign in.";

    static final String V1_PREFIX = "/api/v1";
    static final String AREA_V1 = "v1";
    static final String V0_PREFIX = "/api/v0";
    /** The ported vcell-api routes (#2658); {@code /api/v0/rpc} only refuses, and is not limited. */
    static final String AREA_V0 = "v0";
    static final String V0_RPC_PREFIX = "/api/v0/rpc";

    @Inject
    AnonymousLimits limits;

    @Inject
    AnonymousLimitSettings settings;

    @Inject
    CallerKinds callerKinds;

    @Inject
    ProblemResponses problemResponses;

    @Inject
    RoutingContext routingContext;

    /**
     * On a non-blocking route (one returning {@code Multi} or {@code Uni}, such as v1's export status stream) filters run
     * on the Vert.x event loop, where the linked-account lookup's database query must not run (review of #2436, item 5).
     * There, a caller whose login is not cached is resolved on a worker thread first, and the answer kept in the
     * request's {@link RoutingContext}; {@link #limit} then finds it there and makes no query. On blocking routes (every
     * other one) the filters already run on a worker thread and this does nothing.
     */
    @ServerRequestFilter(priority = Priorities.AUTHENTICATION + 50)
    public Uni<Void> resolveCallerOffTheEventLoop(ContainerRequestContext request) {
        if (settings.mode() == LimitMode.OFF || !io.vertx.core.Context.isOnEventLoopThread()) {
            return DONE;
        }
        String path = request.getUriInfo().getPath();
        if (areaOf(path) == null || RouteWeights.isExempt(path)) {
            return DONE;
        }
        // the real objects, not the request-scoped proxies: the lookup runs where no request context is active
        SecurityIdentity identity = routingContext.user() instanceof QuarkusHttpUser user ? user.getSecurityIdentity() : null;
        if (!callerKinds.needsLookup(identity)) {
            return DONE;
        }
        Map<String, Object> data = routingContext.data();
        io.vertx.core.Context eventLoop = Vertx.currentContext();
        return Uni.createFrom().item(() -> callerKinds.of(identity))
                .runSubscriptionOn(Infrastructure.getDefaultWorkerPool())
                .invoke(kind -> CallerKinds.remember(data, kind))
                .replaceWithVoid()
                .emitOn(task -> eventLoop.runOnContext(ignored -> task.run()));
    }

    private static final Uni<Void> DONE = Uni.createFrom().voidItem();

    /**
     * Charges an anonymous request and admits it, holds it while it waits for the pod's capacity, or refuses it.
     *
     * <p><b>Waiting never blocks a thread</b> (amended 2026-12-04, design §4.1): a request that waits for the pod's
     * anonymous capacity ({@code enforce}) is suspended by returning a {@link Uni} that completes when a slot is handed to
     * it, or with the {@code 503} when its wait ends without one ({@code capacity-wait} passed, or its client left).
     * Neither the event loop (the filters of a non-blocking route run there) nor a worker thread is held meanwhile, and
     * the request holds no database connection: the resource method, and every query it makes, runs only once the slot
     * is granted. RESTEasy Reactive resumes the request where it would have run: a blocking route on a worker thread, a
     * non-blocking one on its event loop. The {@code Uni}'s own step only reads the outcome and picks the response built
     * beforehand, on whatever thread granted or abandoned the wait.
     */
    @ServerRequestFilter(priority = Priorities.AUTHENTICATION + 100)
    public Uni<Response> limit(ContainerRequestContext request, SimpleResourceInfo resource) {
        LimitMode mode = settings.mode();
        if (mode == LimitMode.OFF) {
            return PASS;
        }
        String path = request.getUriInfo().getPath();
        String area = areaOf(path);
        if (area == null || RouteWeights.isExempt(path)) {
            return PASS;
        }
        if (!callerKinds.current().isAnonymous()) {
            return PASS;
        }
        ClientAddress address = ClientAddress.of(
                settings.clientAddressHeader() == null ? null : request.getHeaderString(settings.clientAddressHeader()),
                peer());
        String rawPath = rawPath();
        routingContext.put(ANONYMOUS_CLIENT_KEY, address.ip());
        int tokens = settings.routeWeights().weightOf(request.getMethod(), RequestLogFilter.routeTemplate(resource));
        AnonymousLimiter.Admission admission = limits.admit(address, tokens, area,
                request.getHeaderString("User-Agent"), rawPath);
        if (admission.admitted()) {
            releaseWhenEnded(admission, false);
            return PASS;
        }
        if (admission.waiting()) {
            if (mode == LimitMode.OBSERVE) {
                // served now; its would-be wait goes on in the limiter, and gives back what it holds once granted
                releaseWhenEnded(admission, false);
                return PASS;
            }
            releaseWhenEnded(admission, true);
            // built now, on the request's thread, where the request's context is active
            Response busy = problemResponses.capacityFull(CAPACITY_DETAIL, settings.capacityRetryAfter());
            Map<String, Object> data = routingContext.data();
            return Uni.createFrom().completionStage(admission.whenGranted())
                    .map(granted -> {
                        if (Boolean.TRUE.equals(granted)) {
                            return null;
                        }
                        data.put(REFUSED_KEY, Boolean.TRUE);
                        return busy;
                    });
        }
        if (mode == LimitMode.OBSERVE) {
            return PASS;   // counted and logged as a would-be refusal; served
        }
        routingContext.put(REFUSED_KEY, Boolean.TRUE);
        if (admission.refused() == AnonymousLimiter.Reason.CAPACITY) {
            return Uni.createFrom().item(problemResponses.capacityFull(CAPACITY_DETAIL, admission.retryAfterSeconds()));
        }
        return Uni.createFrom().item(
                problemResponses.tooManyRequests(TOO_MANY_DETAIL, admission.refused().value(), admission.retryAfterSeconds()));
    }

    private static final Uni<Response> PASS = Uni.createFrom().nullItem();

    /**
     * Releases the request's slots once <em>both</em> its processing has finished (the resource method has returned or
     * thrown and its response, streamed or not, has been produced: RESTEasy Reactive's completion callback) <em>and</em>
     * its response has ended or its connection closed (Vert.x's end handler), whichever is later. A client that drops
     * its connection, or an ingress that gives up on a hung request, so does not get the slots back while the server is
     * still working on the request (review of #2436, item 2). Both are registered before any work; a response that has
     * already ended counts as ended at once. Both signals always fire, so a slot is never held for ever.
     *
     * <p>For a request that waits for the pod's capacity ({@code abandonOnEnd}, {@code enforce}), the end of its
     * connection while it still waits also ends the wait: it leaves the queue without ever taking the slot, its tokens
     * and its address's slot are given back, and the request finishes with the {@code 503} nobody reads, which fires the
     * completion callback; {@link AnonymousLimiter.Admission#release()} then has nothing to give back.
     */
    private void releaseWhenEnded(AnonymousLimiter.Admission admission, boolean abandonOnEnd) {
        ResteasyReactiveRequestContext processing = CurrentRequestManager.get();
        AtomicInteger outstanding = new AtomicInteger(processing == null ? 1 : 2);
        AtomicBoolean ended = new AtomicBoolean();
        AtomicBoolean finished = new AtomicBoolean();
        Runnable onEnded = () -> {
            if (abandonOnEnd) {
                limits.abandonWaiting(admission);   // nothing once it was granted
            }
            if (ended.compareAndSet(false, true) && outstanding.decrementAndGet() == 0) {
                admission.release();
            }
        };
        try {
            if (processing != null) {
                processing.registerCompletionCallback(error -> {
                    if (finished.compareAndSet(false, true) && outstanding.decrementAndGet() == 0) {
                        admission.release();
                    }
                });
            }
            HttpServerResponse response = routingContext.response();
            routingContext.addEndHandler(result -> onEnded.run());
            if (response.ended() || response.closed()) {
                onEnded.run();
            }
        } catch (RuntimeException e) {
            admission.release();   // never hold a slot that nothing will give back
            throw e;
        }
    }

    /** {@code v0}, {@code v1}, {@code core} or {@code data} for the paths the limiter covers; null for any other path. */
    static String areaOf(String path) {
        if (path == null) {
            return null;
        }
        if (path.equals(V1_PREFIX) || path.startsWith(V1_PREFIX + "/")) {
            return AREA_V1;
        }
        if ((path.equals(V0_PREFIX) || path.startsWith(V0_PREFIX + "/"))
                && !(path.equals(V0_RPC_PREFIX) || path.startsWith(V0_RPC_PREFIX + "/"))) {
            return AREA_V0;
        }
        return ApiAreas.areaOf(path);
    }

    private String peer() {
        try {
            SocketAddress remote = routingContext.request().remoteAddress();
            return remote == null ? null : remote.hostAddress();
        } catch (RuntimeException e) {
            return null;
        }
    }

    private String rawPath() {
        try {
            return routingContext.request().path();
        } catch (RuntimeException e) {
            return null;
        }
    }
}
