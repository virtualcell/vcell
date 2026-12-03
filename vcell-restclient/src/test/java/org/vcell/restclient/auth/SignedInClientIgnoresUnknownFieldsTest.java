package org.vcell.restclient.auth;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.nimbusds.oauth2.sdk.token.BearerAccessToken;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.vcell.api.dto.events.Announcement;
import org.vcell.api.dto.problem.Problem;
import org.vcell.restclient.CustomObjectMapper;
import org.vcell.restclient.api.ServerApi;

/**
 * The signed-in desktop's client ({@link AuthApiClient}, with {@link CustomObjectMapper}) reads a v2 response that
 * carries a field it does not know: new optional response fields are additive and must not break clients (migration
 * plan D-15; style guide §2.2). It failed before, while the generated client's own mapper ignored them.
 */
@Tag("Fast")
public class SignedInClientIgnoresUnknownFieldsTest {

    /** {@code GET /api/v2/announcement}, as a later server might answer it: one field more than this client knows. */
    private static final String WITH_A_NEW_FIELD =
            "{\"message\":\"maintenance at noon\",\"updatedAt\":\"2026-12-02T12:00:00Z\",\"severity\":\"info\"}";

    private HttpServer server;

    @BeforeEach
    public void start() throws Exception {
        server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        server.createContext("/", exchange -> {
            exchange.getRequestBody().readAllBytes();
            byte[] body = WITH_A_NEW_FIELD.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, body.length);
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

    private AuthApiClient signedInClient() throws Exception {
        AuthApiClient client = new AuthApiClient(new URI("http://localhost:" + server.getAddress().getPort()),
                new URI("http://localhost:1/oauth/token"), new BearerAccessToken("token", 3600, null), null, true);
        client.setScheme("http");
        return client;
    }

    @Test
    public void aV2ResponseWithANewFieldIsRead() throws Exception {
        Announcement announcement = new ServerApi(signedInClient()).getAnnouncement();
        assertEquals("maintenance at noon", announcement.message());
    }

    @Test
    public void aProblemWithANewFieldIsRead() throws Exception {
        // the problem bodies the desktop reads with CustomObjectMapper (LocalUserMetaDbServerMessaging, the run-control facade)
        Problem problem = new CustomObjectMapper().readValue(
                "{\"type\":\"/api/problems/not-found\",\"title\":\"Not found\",\"status\":404,\"retryable\":false}", Problem.class);
        assertEquals(404, problem.status());
    }

    @Test
    public void theOldSettingFailsOnTheSameResponse() {
        // the control: Jackson's default, which CustomObjectMapper kept before, refuses this answer, so the tests above
        // read a field the client does not know (removing the setting from CustomObjectMapper makes them fail)
        assertThrows(com.fasterxml.jackson.databind.exc.UnrecognizedPropertyException.class,
                () -> new com.fasterxml.jackson.databind.ObjectMapper().registerModule(new com.fasterxml.jackson.datatype.jsr310.JavaTimeModule())
                        .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, true)
                        .readValue(WITH_A_NEW_FIELD, Announcement.class));
    }
}
