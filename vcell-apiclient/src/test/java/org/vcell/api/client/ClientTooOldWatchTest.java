package org.vcell.api.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.vcell.api.dto.meta.VersionInfo;
import org.vcell.restclient.ApiClient;
import org.vcell.restclient.ApiException;
import org.vcell.restclient.api.HelloWorldApi;
import org.vcell.restclient.api.ServerApi;

/**
 * Over HTTP (migration plan D-16, decision C): the desktop notices a {@code 426} to an {@code /api/v2} request, once
 * until re-armed, and nothing else; and it reads {@code GET /api/v2/version} without a sign-in, identified as the
 * desktop.
 */
@Tag("Fast")
public class ClientTooOldWatchTest {

    private HttpServer server;
    /** Status answered per path; anything else is 200 with the version answer. */
    private volatile int v2Status = 426;
    private volatile int v1Status = 426;
    private volatile int versionStatus = 200;
    private final List<String> versionRequestHeaders = new CopyOnWriteArrayList<>();
    private final AtomicInteger told = new AtomicInteger();
    private final ClientTooOldWatch watch = new ClientTooOldWatch();

    @BeforeEach
    public void start() throws Exception {
        server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        server.createContext("/", exchange -> {
            exchange.getRequestBody().readAllBytes();
            String path = exchange.getRequestURI().getPath();
            int status;
            String body;
            String type = "application/problem+json";
            if (path.equals("/api/v2/version")) {
                versionRequestHeaders.add("client=" + exchange.getRequestHeaders().getFirst("VCell-Client")
                        + " version=" + (exchange.getRequestHeaders().getFirst("VCell-Client-Version") != null)
                        + " auth=" + exchange.getRequestHeaders().getFirst("Authorization"));
                status = versionStatus;
                body = "{\"serverVersion\":\"Rel_Version_8.3.7_build_07\",\"minimumClientVersion\":null,"
                        + "\"currentClientVersion\":\"Rel_Version_8.3.7_build_07\",\"downloadUrl\":\"https://vcell.org\"}";
                type = "application/json";
            } else {
                status = path.startsWith("/api/v2/") ? v2Status : v1Status;
                body = "{\"type\":\"/api/problems/client-too-old\",\"title\":\"t\",\"status\":" + status + "}";
            }
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", type);
            exchange.sendResponseHeaders(status, bytes.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(bytes);
            }
            exchange.close();
        });
        server.start();
        watch.setListener(told::incrementAndGet);
    }

    @AfterEach
    public void stop() {
        server.stop(0);
    }

    private ApiClient client() {
        ApiClient client = new ApiClient();
        client.updateBaseUri("http://localhost:" + server.getAddress().getPort());
        watch.watch(client);
        return client;
    }

    @Test
    public void a426ToAnApiV2RequestIsReportedOnce() {
        ApiClient client = client();
        for (int i = 0; i < 3; i++) {
            ApiException e = assertThrows(ApiException.class, () -> new ServerApi(client).getCapabilities());
            assertEquals(426, e.getCode(), "the call itself fails as before");
        }
        assertEquals(1, told.get(), "once, however many calls are refused");

        watch.rearm();      // a new connection
        assertThrows(ApiException.class, () -> new ServerApi(client).getCapabilities());
        assertEquals(2, told.get());
    }

    @Test
    public void otherAnswersAreNotReported() {
        // negative controls: other statuses on /api/v2, and a 426 on /api/v1
        ApiClient client = client();
        for (int status : new int[]{401, 404, 500, 503}) {
            v2Status = status;
            assertThrows(ApiException.class, () -> new ServerApi(client).getCapabilities());
        }
        assertThrows(ApiException.class, () -> new HelloWorldApi(client).getHelloWorld());
        assertEquals(0, told.get());
    }

    @Test
    public void onlyTheCurrentClientIsHeard() {
        ApiClient earlier = client();
        client();   // a new sign-in replaced it
        assertThrows(ApiException.class, () -> new ServerApi(earlier).getCapabilities());
        assertEquals(0, told.get());
    }

    @Test
    public void theVersionIsReadWithoutASignInAsTheDesktop() throws Exception {
        int port = server.getAddress().getPort();
        try (VCellApiClient api = new VCellApiClient("localhost", port, "/api/v0", "localhost", port, true, false, false)) {
            VersionInfo info = api.getVersionInfo(Duration.ofSeconds(5));
            assertEquals("Rel_Version_8.3.7_build_07", info.serverVersion());
            assertNull(info.minimumClientVersion());
            assertEquals("https://vcell.org", info.downloadUrl());
            assertEquals(List.of("client=vcell-desktop version=true auth=null"), versionRequestHeaders);

            versionStatus = 404;
            ApiException e = assertThrows(ApiException.class, () -> api.getVersionInfo(Duration.ofSeconds(5)));
            assertEquals(404, e.getCode(), "a server without the endpoint");
        }
    }
}
