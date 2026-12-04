package org.vcell.restq.limits;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import io.vertx.ext.web.RoutingContext;
import jakarta.annotation.security.PermitAll;
import jakarta.inject.Inject;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import org.vcell.restq.telemetry.RequestLogFilter;

/**
 * Test-only endpoints for the anonymous limiter's tests (in test sources, so never in the built application or in
 * {@code tools/openapi.yaml}). Under {@code /api/v1}, so the limiter covers them.
 *
 * <p>{@code GET .../hold} stays in progress until the test {@linkplain #release() releases} it, so a test can hold
 * concurrency slots. {@code GET .../marked-refusal} marks its request as refused by the limiter and answers {@code 429}:
 * a refusal that reaches the request log filter, as it would if the filters' order changed (design §5.2, rule 2).
 */
@Path("/api/v1/test-only/limits")
@PermitAll
public class LimiterTestResource {

    static volatile CountDownLatch released = new CountDownLatch(1);
    static final AtomicInteger holding = new AtomicInteger();

    static void resetHold() {
        released = new CountDownLatch(1);
        holding.set(0);
    }

    static void release() {
        released.countDown();
    }

    @Inject
    RoutingContext routingContext;

    @GET
    @Path("hold")
    @Produces(MediaType.TEXT_PLAIN)
    public String hold() throws InterruptedException {
        holding.incrementAndGet();
        try {
            return released.await(30, TimeUnit.SECONDS) ? "released" : "timed out";
        } finally {
            holding.decrementAndGet();
        }
    }

    @GET
    @Path("marked-refusal")
    @Produces(MediaType.TEXT_PLAIN)
    public Response markedRefusal() {
        routingContext.put(RequestLogFilter.REFUSED_KEY, Boolean.TRUE);
        return Response.status(429).entity("refused").build();
    }
}
