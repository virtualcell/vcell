package org.vcell.restq.http;

import io.vertx.core.Handler;
import io.vertx.core.MultiMap;
import io.vertx.core.buffer.Buffer;
import io.vertx.core.http.HttpConnection;
import io.vertx.core.http.HttpServerRequest;
import io.vertx.core.http.HttpServerResponse;
import io.vertx.ext.web.RoutingContext;
import jakarta.ws.rs.core.Response;
import org.jboss.resteasy.reactive.common.ResteasyReactiveConfig;
import org.jboss.resteasy.reactive.server.core.Deployment;
import org.jboss.resteasy.reactive.server.core.LazyResponse;
import org.jboss.resteasy.reactive.server.spi.ServerRestHandler;
import org.jboss.resteasy.reactive.server.vertx.ResteasyReactiveOutputStream;
import org.jboss.resteasy.reactive.server.vertx.VertxResteasyReactiveRequestContext;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The race {@link ResponseDrainWakeup} works around, made deterministic: Quarkus 3.5.2's real
 * {@link ResteasyReactiveOutputStream} writes a three-chunk body from a worker thread to a stub Vert.x response, and the
 * connection drains exactly between the stream's {@code writeQueueFull()} check and its registration of its own drain
 * handler. The stub delivers the drain event as Vert.x's HTTP/2 response does ({@code Http2ServerResponse
 * .handlerWritabilityChanged}): to whatever handler is registered at that moment, from another thread, without the
 * connection's monitor, and not at all if there is none.
 * <p>
 * Without the wake-up the event is lost and the writer waits forever (the 30-minute hangs of 2026-12-04); with it the
 * writer is woken and the whole body is written. The negative control is the first test.
 */
@Tag("Fast")
public class ResponseDrainWakeupTest {

    static final int CHUNK = 1024;

    @Test
    public void withoutTheWakeUpAWriterMissesADrainThatComesBeforeItsOwnHandlerAndHangs() throws Exception {
        StubConnection stub = new StubConnection();
        Thread writer = stub.writeBody(3 * CHUNK);
        writer.join(2000);
        try {
            assertTrue(writer.isAlive(), "negative control: the drain event was lost and the writer still waits");
            assertTrue(stub.drainDeliveredToNoHandler.get(), "the drain came while no handler was registered");
            assertEquals(CHUNK, stub.bytesWritten.get(), "only the first chunk reached the client");
        } finally {
            writer.interrupt();   // the stream turns the interrupt into an InterruptedIOException and returns
            writer.join(2000);
        }
    }

    @Test
    public void withTheWakeUpTheWriterIsWokenAndWritesTheWholeBody() throws Exception {
        StubConnection stub = new StubConnection();
        ResponseDrainWakeup.install(stub.request);
        Thread writer = stub.writeBody(3 * CHUNK);
        writer.join(5000);
        try {
            assertFalse(writer.isAlive(), "the writer was woken and finished");
            assertFalse(stub.drainDeliveredToNoHandler.get(), "the wake-up received the drain");
            assertEquals(3 * CHUNK, stub.bytesWritten.get(), "the whole body was written");
            assertTrue(stub.ended.get(), "and the response ended");
            assertEquals(null, stub.writeFailure.get());
        } finally {
            writer.interrupt();   // only if it failed: do not leave it waiting
        }
    }

    /** A Vert.x request, response and connection, enough for the output stream; the connection is the stream's monitor. */
    static final class StubConnection {
        final HttpConnection connection = proxy(HttpConnection.class, (self, name, args) -> null);
        final AtomicReference<Handler<Void>> drainHandler = new AtomicReference<>();
        final AtomicBoolean full = new AtomicBoolean();
        final AtomicBoolean raced = new AtomicBoolean();
        final AtomicBoolean drainDeliveredToNoHandler = new AtomicBoolean();
        final AtomicBoolean ended = new AtomicBoolean();
        final AtomicLong bytesWritten = new AtomicLong();
        final AtomicReference<Throwable> writeFailure = new AtomicReference<>();
        final HttpServerResponse response;
        final HttpServerRequest request;

        StubConnection() {
            MultiMap headers = MultiMap.caseInsensitiveMultiMap();
            response = proxy(HttpServerResponse.class, (self, name, args) -> switch (name) {
                case "drainHandler" -> { drainHandler.set(handler(args[0])); yield self; }
                case "headers" -> headers;
                case "writeQueueFull" -> writeQueueFull();
                case "write" -> { bytesWritten.addAndGet(((Buffer) args[0]).length()); full.set(!raced.get()); yield null; }
                case "end" -> { if (args != null && args.length > 0 && args[0] instanceof Buffer b) bytesWritten.addAndGet(b.length()); ended.set(true); yield null; }
                default -> null;
            });
            request = proxy(HttpServerRequest.class, (self, name, args) -> switch (name) {
                case "response" -> response;
                case "connection" -> connection;
                default -> null;
            });
        }

        /**
         * After the first chunk the queue is full. The first time the writer finds it so, the connection drains before
         * the writer can go on: on another thread, as Vert.x's event loop, the queue empties and the drain event goes to
         * the registered handler, or nowhere. The writer, which holds the connection's monitor, goes on once the event
         * has been handed over (a handler that needs the monitor then waits for it).
         */
        boolean writeQueueFull() {
            if (!full.get()) {
                return false;
            }
            if (raced.compareAndSet(false, true)) {
                CountDownLatch handedOver = new CountDownLatch(1);
                Thread eventLoop = new Thread(() -> {
                    full.set(false);
                    Handler<Void> h = drainHandler.get();
                    if (h == null) {
                        drainDeliveredToNoHandler.set(true);
                    }
                    handedOver.countDown();
                    if (h != null) {
                        h.handle(null);
                    }
                }, "stub-event-loop");
                eventLoop.setDaemon(true);
                eventLoop.start();
                try {
                    handedOver.await(5, TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
            return true;   // as the writer found it
        }

        /** Starts a worker thread that writes {@code size} bytes through a real ResteasyReactiveOutputStream and closes it. */
        Thread writeBody(int size) throws Exception {
            RoutingContext routing = proxy(RoutingContext.class, (self, name, args) -> switch (name) {
                case "request" -> request;
                case "response" -> response;
                case "addHeadersEndHandler", "addEndHandler", "addBodyEndHandler" -> 0;
                default -> null;
            });
            ResteasyReactiveConfig config = new ResteasyReactiveConfig(10_000_000L, 128, CHUNK, false, false);
            Deployment deployment = new Deployment(null, null, null, null, null, null, null, null, null, null, null,
                    null, null, null, null, false, config, null);
            VertxResteasyReactiveRequestContext context = new VertxResteasyReactiveRequestContext(deployment, routing,
                    null, new ServerRestHandler[0], new ServerRestHandler[0], null);
            context.setResponse(new LazyResponse() {
                @Override
                public Response get() {
                    throw new IllegalStateException("not created");
                }

                @Override
                public boolean isCreated() {
                    return false;
                }
            });
            ResteasyReactiveOutputStream out = new ResteasyReactiveOutputStream(context);
            Thread writer = new Thread(() -> {
                try {
                    out.write(new byte[size]);
                    out.close();
                } catch (Throwable t) {
                    writeFailure.set(t);
                }
            }, "stub-worker");
            writer.setDaemon(true);
            writer.start();
            return writer;
        }

        @SuppressWarnings("unchecked")
        static Handler<Void> handler(Object o) {
            return (Handler<Void>) o;
        }
    }

    interface Invocation {
        Object invoke(Object self, String name, Object[] args);
    }

    /** A proxy answering {@code invocation}; a null answer becomes the proxy itself for fluent methods, else a default. */
    @SuppressWarnings("unchecked")
    static <T> T proxy(Class<T> type, Invocation invocation) {
        return (T) Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type}, (self, method, args) -> {
            switch (method.getName()) {
                case "hashCode": return System.identityHashCode(self);
                case "equals": return self == args[0];
                case "toString": return type.getSimpleName() + "@stub";
                default:
            }
            Object answer = invocation.invoke(self, method.getName(), args);
            if (answer != null) {
                return answer;
            }
            Class<?> r = method.getReturnType();
            if (r.isInstance(self)) return self;
            if (r == boolean.class) return false;
            if (r == int.class) return 0;
            if (r == long.class) return 0L;
            return null;
        });
    }
}
