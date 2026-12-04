package org.vcell.restq.http;

import io.vertx.core.http.HttpConnection;
import io.vertx.core.http.HttpServerRequest;
import io.vertx.ext.web.RoutingContext;
import jakarta.inject.Inject;
import org.jboss.logging.Logger;
import org.jboss.resteasy.reactive.server.ServerRequestFilter;

/**
 * Registers a drain handler on every response before the resource method runs, so a response written from a worker
 * thread cannot hang when the connection drains at the wrong moment. A workaround for a race in Quarkus 3.5.2's
 * {@code ResteasyReactiveOutputStream}, fixed upstream in 3.7.2 (quarkusio/quarkus#37807, commit 77ed2d93ed, "Fix
 * request hanging condition"): <b>remove this class at the Quarkus upgrade.</b>
 * <p>
 * The race. A body larger than the output buffer ({@code quarkus.resteasy-reactive.output-buffer-size}, 1 MiB) is
 * written in chunks. Before each chunk but the first, the writing thread holds the connection's monitor, checks
 * {@code writeQueueFull()}, and if it is full registers its drain handler and {@code wait()}s on the monitor for that
 * handler's {@code notifyAll()}. But 3.5.2 registers the handler only <em>after</em> the check, the first time the
 * queue is full. If the connection drains in between, Vert.x delivers the drain event to the handler slot while it is
 * still empty and drops it; the writer then waits for an event that has already happened. Nothing more is written, so
 * no further event comes: the client receives the body up to a chunk boundary and stops, and the connection hangs
 * until {@code quarkus.http.idle-timeout} (30 min) closes it, holding the worker thread all that time. Seen on
 * 2026-12-04 in CI (run 47364382255, FieldDataAPITest: 4 MiB of a 16.8 MB {@code /api/v1/fieldData/analyzeFile} body)
 * and locally. The race existed with the default 8 KB buffer too; 1 MiB chunks (#2432) made it likelier, as the writer
 * then reaches each check about when the client has read the previous chunk and the connection is about to drain.
 * <p>
 * Only HTTP/2 has the window: Vert.x's HTTP/1.1 response updates its writability and reads its drain handler under the
 * connection's monitor, which the writer holds from its check to its {@code wait()}. Behind the ingress, which speaks
 * HTTP/1.1 to the pods, production does not see it; the tests do, as the JDK client upgrades to HTTP/2 (h2c).
 * <p>
 * The handler registered here only notifies the connection's monitor, which is what the output stream waits on. If the
 * drain event arrives between the writer's check and its own registration, this handler receives it, blocks on the
 * monitor the writer holds until the writer waits, and wakes it; the writer re-checks the queue and goes on. The
 * output stream's own handler replaces this one at its first wait, as before. A wake-up with nothing to wake, or one
 * that wakes another stream's writer on a shared HTTP/2 connection, is harmless: every waiter re-checks its queue.
 */
public class ResponseDrainWakeup {

    private static final Logger lg = Logger.getLogger(ResponseDrainWakeup.class);

    @Inject
    RoutingContext routingContext;

    @ServerRequestFilter(preMatching = true)
    public void registerDrainWakeup() {
        install(routingContext.request());
    }

    /** Registers the wake-up on {@code request}'s response. Never fails the request. */
    public static void install(HttpServerRequest request) {
        try {
            HttpConnection connection = request.connection();
            request.response().drainHandler(drained -> {
                synchronized (connection) {
                    connection.notifyAll();
                }
            });
        } catch (RuntimeException e) {
            lg.debug("drain wake-up not registered: " + e.getMessage());
        }
    }
}
