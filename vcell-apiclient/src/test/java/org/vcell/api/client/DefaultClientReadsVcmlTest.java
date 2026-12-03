package org.vcell.api.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.vcell.restclient.ApiClient;
import org.vcell.restclient.ApiException;
import org.vcell.restclient.api.BioModelResourceApi;

/**
 * The REST client built without credentials (the session that is not signed in) reads a model's VCML, which the server
 * answers as {@code text/xml} (as dev does). It failed before, with the generated default JSON mapper, so a public
 * model could neither be opened nor drawn as a reaction diagram without signing in (anonymous-access design §7 step 3,
 * "check why BioModelLoader refuses a guest").
 */
@Tag("Fast")
public class DefaultClientReadsVcmlTest {

    private static final String VCML = "<vcml xmlns=\"http://sourceforge.net/projects/vcell/vcml\"><BioModel Name=\"m\"/></vcml>";
    private HttpServer server;

    @BeforeEach
    public void start() throws Exception {
        server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        server.createContext("/", exchange -> {
            exchange.getRequestBody().readAllBytes();
            byte[] body = VCML.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "text/xml;charset=UTF-8");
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

    @Test
    public void theClientWithNoCredentialsReadsVcml() throws Exception {
        VCellApiClient api = new VCellApiClient("localhost", server.getAddress().getPort(), "/api/v0", true, true, true);
        api.createDefaultQuarkusClient(true);
        assertEquals(VCML, api.getBioModelApi().getBioModelVCML("42"));
    }

    @Test
    public void theGeneratedDefaultMapperCannot() {
        // the control: a client with the generated default mapper fails on the same answer
        ApiClient plain = new ApiClient();
        plain.setScheme("http");
        plain.setHost("localhost");
        plain.setPort(server.getAddress().getPort());
        plain.setBasePath("");
        assertThrows(ApiException.class, () -> new BioModelResourceApi(plain).getBioModelVCML("42"));
    }
}
