package org.vcell.restclient;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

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
        // the control: a 500 is the caller's to handle, even with a Retry-After
        answers.add(new Object[]{500, "0"});
        assertEquals(500, send());
        assertEquals(1, requests.get());
    }

    // ------------------------------------------------------------------ 503 with Retry-After (amended 2026-12-04)

    @AfterEach
    public void restoreJitterAndCap() {
        RetryAfterHttpClient.jitterSource = () -> java.util.concurrent.ThreadLocalRandom.current().nextDouble();
        for (String p : new String[]{RetryAfterHttpClient.MAX_WAIT_PROPERTY, RetryAfterHttpClient.ATTEMPTS_503_PROPERTY,
                RetryAfterHttpClient.MAX_TOTAL_WAIT_PROPERTY, RetryAfterHttpClient.JITTER_PROPERTY}) {
            System.clearProperty(p);
        }
    }

    @Test
    public void a503WithRetryAfterIsSentAgainAndSucceeds() throws Exception {
        // the server's anonymous capacity or data share stayed full through its own wait
        answers.add(new Object[]{503, "0"});
        answers.add(new Object[]{503, "0"});
        answers.add(new Object[]{200, null});
        assertEquals(200, send());
        assertEquals(3, requests.get(), "two retries");
    }

    @Test
    public void a503GivesUpAfterThreeAttempts() throws Exception {
        answers.add(new Object[]{503, "0"});
        assertEquals(503, send());
        assertEquals(3, requests.get(), "three attempts in all, then the caller reports the server busy");
    }

    @Test
    public void the503WaitsItsRetryAfter() throws Exception {
        answers.add(new Object[]{503, "1"});
        answers.add(new Object[]{200, null});
        long start = System.nanoTime();
        assertEquals(200, send());
        long millis = java.util.concurrent.TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
        assertTrue(millis >= 790, "waited about Retry-After (1 s, less at most 20%): " + millis + " ms");
        assertEquals(2, requests.get());
    }

    @Test
    public void a503WithoutRetryAfterIsNotRetried() throws Exception {
        // the control: a 503 that does not say it is transient (a fault, a proxy's) is returned at once
        answers.add(new Object[]{503, null});
        answers.add(new Object[]{200, null});
        assertEquals(503, send());
        assertEquals(1, requests.get());
    }

    @Test
    public void a503WithALongerRetryAfterIsNotRetried() throws Exception {
        answers.add(new Object[]{503, "30"});   // the storage pool's 503: not a short wait
        assertEquals(503, send());
        assertEquals(1, requests.get());
    }

    @Test
    public void a503WithAStreamedBodyIsNotSentAgain() throws Exception {
        answers.add(new Object[]{503, "0"});
        answers.add(new Object[]{200, null});
        assertEquals(503, send(HttpRequest.BodyPublishers.ofInputStream(() -> new java.io.ByteArrayInputStream("part".getBytes()))));
        assertEquals(1, requests.get());
    }

    @Test
    public void onTheEventThreadA503IsNotWaitedFor() throws Exception {
        answers.add(new Object[]{503, "0"});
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
        assertEquals(503, status[0], "the Swing event thread never sleeps for a Retry-After");
        assertEquals(1, requests.get());
    }

    @Test
    public void eachWaitVariesByAtMostTwentyPercent() {
        RetryAfterHttpClient.jitterSource = () -> 0.0;
        assertEquals(800, RetryAfterHttpClient.jittered(1000));
        RetryAfterHttpClient.jitterSource = () -> 0.5;
        assertEquals(1000, RetryAfterHttpClient.jittered(1000));
        RetryAfterHttpClient.jitterSource = () -> 0.9999999;
        assertEquals(1200, RetryAfterHttpClient.jittered(1000));
        RetryAfterHttpClient.jitterSource = () -> java.util.concurrent.ThreadLocalRandom.current().nextDouble();
        for (int i = 0; i < 1000; i++) {
            long w = RetryAfterHttpClient.jittered(5000);
            assertTrue(w >= 4000 && w <= 6000, "within 20%: " + w);
        }
    }

    @Test
    public void the503RetriesStopAtTheTotalWait() throws Exception {
        RetryAfterHttpClient.jitterSource = () -> 0.5;          // exactly Retry-After
        System.setProperty(RetryAfterHttpClient.MAX_TOTAL_WAIT_PROPERTY, "1");
        answers.add(new Object[]{503, "1"});
        assertEquals(503, send());
        assertEquals(2, requests.get(), "1 s waited; a second 1 s would pass the 1 s total: given up");
    }

    @Test
    public void a429IsStillRetriedOnlyOnce() throws Exception {
        answers.add(new Object[]{429, "0"});
        answers.add(new Object[]{429, "0"});
        answers.add(new Object[]{200, null});
        assertEquals(429, send());
        assertEquals(2, requests.get());
    }

    @Test
    public void aRetried503IsRecognisedForTheServerBusyMessage() {
        java.net.http.HttpHeaders transient503 = java.net.http.HttpHeaders.of(java.util.Map.of("Retry-After", java.util.List.of("5")), (a, b) -> true);
        java.net.http.HttpHeaders long503 = java.net.http.HttpHeaders.of(java.util.Map.of("Retry-After", java.util.List.of("30")), (a, b) -> true);
        java.net.http.HttpHeaders none = java.net.http.HttpHeaders.of(java.util.Map.of(), (a, b) -> true);
        assertTrue(RetryAfterHttpClient.isRetriedServiceUnavailable(503, transient503));
        assertFalse(RetryAfterHttpClient.isRetriedServiceUnavailable(503, long503));
        assertFalse(RetryAfterHttpClient.isRetriedServiceUnavailable(503, none));
        assertFalse(RetryAfterHttpClient.isRetriedServiceUnavailable(503, null));
        assertFalse(RetryAfterHttpClient.isRetriedServiceUnavailable(500, transient503));
    }

    /** The client's numbers are system properties an install can set (they cannot come from vcell-fluxcd). */
    @Test
    public void theRetryNumbersAreSystemProperties() throws Exception {
        System.setProperty(RetryAfterHttpClient.ATTEMPTS_503_PROPERTY, "1");
        answers.add(new Object[]{503, "0"});
        answers.add(new Object[]{200, null});
        assertEquals(503, send());
        assertEquals(1, requests.get(), "503-attempts=1: no retry");
        System.setProperty(RetryAfterHttpClient.ATTEMPTS_503_PROPERTY, "2");
        System.setProperty(RetryAfterHttpClient.MAX_WAIT_PROPERTY, "0");
        answers.clear();
        requests.set(0);
        answers.add(new Object[]{503, "1"});
        answers.add(new Object[]{200, null});
        assertEquals(503, send());
        assertEquals(1, requests.get(), "max-wait-seconds=0: a Retry-After of 1 s is too long");
        System.setProperty(RetryAfterHttpClient.JITTER_PROPERTY, "0");
        RetryAfterHttpClient.jitterSource = () -> 0.0;
        assertEquals(1000, RetryAfterHttpClient.jittered(1000), "jitter=0");
        // the control: a value out of range is the default
        System.setProperty(RetryAfterHttpClient.ATTEMPTS_503_PROPERTY, "zero");
        System.setProperty(RetryAfterHttpClient.JITTER_PROPERTY, "0.9");
        assertEquals(3, RetryAfterHttpClient.attempts503());
        assertEquals(800, RetryAfterHttpClient.jittered(1000));
    }
}
