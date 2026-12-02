package org.vcell.restclient;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.concurrent.atomic.AtomicInteger;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/**
 * A {@code 429} is sent again once, after its {@code Retry-After} (docs/api-v2-anonymous-access-design.md §4.3): the
 * clients every VCell ApiClient builds ({@link CustomApiClientCode#createHttpClientBuilder}) do it.
 */
@Tag("Fast")
public class RetryAfterHttpClientTest {

    private HttpServer server;
    private final AtomicInteger requests = new AtomicInteger();
    /** Each answer: status, Retry-After (or null). The last one repeats. */
    private final Deque<Object[]> answers = new ArrayDeque<>();

    @BeforeEach
    public void start() throws Exception {
        server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        server.createContext("/", exchange -> {
            requests.incrementAndGet();
            exchange.getRequestBody().readAllBytes();
            Object[] answer = answers.size() > 1 ? answers.removeFirst() : answers.peekFirst();
            if (answer[1] != null) {
                exchange.getResponseHeaders().add("Retry-After", (String) answer[1]);
            }
            byte[] body = "{}".getBytes();
            exchange.sendResponseHeaders((Integer) answer[0], body.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(body);
            }
            exchange.close();
        });
        server.start();
    }

    @AfterEach
    public void stop() {
        server.stop(0);
    }

    private int send() throws Exception {
        return send(HttpRequest.BodyPublishers.ofString("{}"));
    }

    private int send(HttpRequest.BodyPublisher body) throws Exception {
        HttpClient client = CustomApiClientCode.createHttpClientBuilder(false).build();
        HttpRequest request = HttpRequest.newBuilder(URI.create("http://localhost:" + server.getAddress().getPort() + "/api/v2/x"))
                .POST(body).build();
        HttpResponse<InputStream> response = client.send(request, HttpResponse.BodyHandlers.ofInputStream());
        response.body().close();
        return response.statusCode();
    }

    @Test
    public void aStreamedBodyIsNotSentAgain() throws Exception {
        // a multipart upload over a pipe (field data, solver input) is consumed by the first send
        answers.add(new Object[]{429, "0"});
        answers.add(new Object[]{200, null});
        assertEquals(429, send(HttpRequest.BodyPublishers.ofInputStream(() -> new java.io.ByteArrayInputStream("part".getBytes()))));
        assertEquals(1, requests.get(), "returned as the server's 429, not sent again");
    }

    @Test
    public void aBodyWithNoContentIsSentAgain() throws Exception {
        answers.add(new Object[]{429, "0"});
        answers.add(new Object[]{200, null});
        assertEquals(200, send(HttpRequest.BodyPublishers.noBody()));
        assertEquals(2, requests.get());
    }

    @Test
    public void onTheEventThreadNothingWaits() throws Exception {
        answers.add(new Object[]{429, "0"});
        answers.add(new Object[]{200, null});
        int[] status = new int[1];
        Exception[] failure = new Exception[1];
        javax.swing.SwingUtilities.invokeAndWait(() -> {
            try {
                status[0] = send();
            } catch (Exception e) {
                failure[0] = e;
            }
        });
        if (failure[0] != null) throw failure[0];
        assertEquals(429, status[0], "the Swing event thread never sleeps for a Retry-After");
        assertEquals(1, requests.get());
    }

    @Test
    public void a429IsSentAgainOnceAfterItsRetryAfter() throws Exception {
        answers.add(new Object[]{429, "0"});
        answers.add(new Object[]{200, null});
        assertEquals(200, send());
        assertEquals(2, requests.get());
    }

    @Test
    public void aSecond429IsReturned() throws Exception {
        answers.add(new Object[]{429, "0"});
        assertEquals(429, send());
        assertEquals(2, requests.get(), "one retry, not more");
    }

    @Test
    public void aLongerWaitIsNotWaitedFor() throws Exception {
        answers.add(new Object[]{429, "60"});
        assertEquals(429, send());
        assertEquals(1, requests.get());
    }

    @Test
    public void otherFailuresAreNotRetried() throws Exception {
        // the control: a 503 is the caller's to handle, as before
        answers.add(new Object[]{503, "0"});
        assertEquals(503, send());
        assertEquals(1, requests.get());
    }
}
