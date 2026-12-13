package org.vcell.restq.v2.support;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.is;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.sql.SQLException;
import java.util.List;
import java.util.stream.Stream;

import cbit.vcell.resource.ErrorUtils;
import cbit.vcell.resource.PropertyLoader;
import com.atlassian.oai.validator.OpenApiInteractionValidator;
import com.atlassian.oai.validator.restassured.OpenApiValidationFilter;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.google.gson.Gson;
import io.quarkus.mailer.Mail;
import io.quarkus.mailer.MockMailbox;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.keycloak.client.KeycloakTestClient;
import io.restassured.response.Response;
import io.restassured.specification.RequestSpecification;
import jakarta.inject.Inject;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.vcell.api.dto.problem.Problem;
import org.vcell.api.dto.problem.ProblemType;
import org.vcell.api.dto.support.ErrorReport;
import org.vcell.restclient.ApiException;
import org.vcell.restq.TestEndpointUtils;
import org.vcell.restq.TestEndpointUtils.TestOIDCUsers;
import org.vcell.restq.config.CDIVCellConfigProvider;
import org.vcell.restq.db.AgroalConnectionFactory;
import org.vcell.restq.v2.problems.ServiceUnavailableException;
import org.vcell.util.DataAccessException;

/**
 * HTTP-level tests of {@code POST /api/v2/support/error-reports} (CD-118; docs/api-style-guide.md §3.1): the access
 * matrix (public, as {@code /api/v0/contactus}), the delivery (the email {@code /api/v0/contactus} sends for the same
 * report, to the same address with the same subject), the refusals (empty report, malformed body, no
 * {@code Content-Length}, over the size limit), and a mail server that cannot take it ({@code 503}). Every request and
 * response that goes through RestAssured is validated against the committed spec, tools/openapi.yaml.
 */
@QuarkusTest
@org.junit.jupiter.api.Timeout(value = 2, unit = java.util.concurrent.TimeUnit.MINUTES)
public class ErrorReportResourceTest {

    static final String PATH = ErrorReportResource.PATH;

    static final OpenApiValidationFilter MATCHES_THE_SPEC = new OpenApiValidationFilter(
            OpenApiInteractionValidator.createForSpecificationUrl(Path.of("../tools/openapi.yaml").toAbsolutePath().toString())
                    .build());

    @ConfigProperty(name = "quarkus.http.test-port")
    Integer testPort;

    @Inject
    AgroalConnectionFactory agroalConnectionFactory;

    @Inject
    MockMailbox mailbox;

    @Inject
    ObjectMapper objectMapper;

    final KeycloakTestClient keycloakClient = new KeycloakTestClient();

    @BeforeAll
    public static void setupConfig() {
        PropertyLoader.setConfigProvider(new CDIVCellConfigProvider());
    }

    @BeforeEach
    @AfterEach
    public void cleanup() throws SQLException, DataAccessException {
        TestEndpointUtils.removeAllMappings(agroalConnectionFactory);
        mailbox.clear();
    }

    enum Caller { ANONYMOUS, INVALID_TOKEN, UNLINKED_LOGIN, LINKED_USER }

    private RequestSpecification as(Caller caller) throws ApiException {
        RequestSpecification spec = given().filter(MATCHES_THE_SPEC);
        return switch (caller) {
            case ANONYMOUS -> spec;
            case INVALID_TOKEN -> spec.auth().oauth2("not-a-valid-token");
            case UNLINKED_LOGIN -> spec.auth().oauth2(keycloakClient.getAccessToken(TestOIDCUsers.bob.name()));
            case LINKED_USER -> {
                TestEndpointUtils.mapApiClientToNagios(TestEndpointUtils.createAuthenticatedAPIClient(keycloakClient, testPort, TestOIDCUsers.alice));
                yield spec.auth().oauth2(keycloakClient.getAccessToken(TestOIDCUsers.alice.name()));
            }
        };
    }

    /** A layout-2 report, as the desktop's {@code ErrorUtils.sendErrorReport(Throwable, …)} builds it. */
    static ErrorReport layout2(String userName) {
        return new ErrorReport(userName, "It crashed when I opened the geometry.",
                "java.lang.NullPointerException: geometry is null",
                "java.lang.NullPointerException: geometry is null\n\tat cbit.vcell.Foo.bar(Foo.java:12)\n",
                "Rel_Version_8.3.11_build_01", "Running under Java 17 on the x86_64 architecture", 2,
                "BioModel 'cell' (application 'app1')", "12:00:01 INFO opened\n12:00:02 ERROR failed\n",
                "click File > Open");
    }

    private Response post(RequestSpecification spec, Object body) throws Exception {
        return spec.contentType("application/json").body(objectMapper.writeValueAsString(body)).post(PATH);
    }

    // ------------------------------------------------------------------ the access matrix (§3.1.2, §10.3)

    static Stream<Arguments> accessMatrix() {
        return Stream.of(
                Arguments.of(Caller.ANONYMOUS, 202, null),
                Arguments.of(Caller.INVALID_TOKEN, 401, ProblemType.NOT_AUTHENTICATED),
                Arguments.of(Caller.UNLINKED_LOGIN, 202, null),
                Arguments.of(Caller.LINKED_USER, 202, null));
    }

    @ParameterizedTest(name = "{0} -> {1}")
    @MethodSource("accessMatrix")
    public void accessMatrix(Caller caller, int status, ProblemType problem) throws Exception {
        Response response = post(as(caller), layout2(null));
        response.then().statusCode(status);
        if (problem != null) {
            response.then().contentType(Problem.MEDIA_TYPE).body("type", equalTo(problem.type())).body("status", equalTo(status));
            assertEquals(0, mailbox.getTotalMessagesSent(), "nothing mailed");
        } else {
            assertEquals(1, mailbox.getTotalMessagesSent(), "one email");
        }
    }

    // ------------------------------------------------------------------ the delivery: what /api/v0/contactus sends

    /**
     * Thin v2: the email is the one {@code ContactUsRestlet} sends for the same report posted to {@code /api/v0/contactus}
     * (its JSON, read by Gson into {@code ErrorUtils.ErrorReport}, rendered by {@code toEmailText}), to VCell support,
     * with the same subject; for a layout-2 report with a user name, and for a layout-1 report without one (the
     * desktop's other sender, {@code sendErrorReport(Throwable, String)}).
     */
    @Test
    public void theEmailIsWhatContactUsSends() throws Exception {
        ErrorUtils.ErrorReport v0Layout2 = ErrorUtils.ErrorReport.version2("jdoe", "It crashed when I opened the geometry.",
                "java.lang.NullPointerException: geometry is null",
                "java.lang.NullPointerException: geometry is null\n\tat cbit.vcell.Foo.bar(Foo.java:12)\n",
                "Rel_Version_8.3.11_build_01", "Running under Java 17 on the x86_64 architecture",
                "BioModel 'cell' (application 'app1')", "12:00:01 INFO opened\n12:00:02 ERROR failed\n", "click File > Open");
        String log = "x".repeat(300);
        ErrorUtils.ErrorReport v0Layout1 = new ErrorUtils.ErrorReport(null, "loading a library", log,
                "java.lang.RuntimeException: " + log + "\n\tat a.b(C.java:1)\n", "Rel_Version_8.3.11_build_01", "Linux");
        List<Object[]> cases = List.of(
                new Object[]{layout2("jdoe"), v0Layout2},
                new Object[]{new ErrorReport(null, "loading a library", log, "java.lang.RuntimeException: " + log
                        + "\n\tat a.b(C.java:1)\n", "Rel_Version_8.3.11_build_01", "Linux", null, null, null, null), v0Layout1});
        for (Object[] c : cases) {
            mailbox.clear();
            post(as(Caller.ANONYMOUS), c[0]).then().statusCode(202);
            // what ContactUsRestlet renders from the same report's v0 JSON
            String v0Json = new Gson().toJson(c[1]);
            String expected = new Gson().fromJson(v0Json, ErrorUtils.ErrorReport.class).toEmailText();
            List<Mail> sent = mailbox.getMailsSentTo("VCell_Support@uchc.edu");
            assertEquals(1, sent.size(), "one email to VCell support");
            assertEquals(ErrorReportMailer.SUBJECT, sent.get(0).getSubject());
            assertEquals("\"vcellserver\" <VCell_Support@uchc.edu>", sent.get(0).getFrom(),
                    "v0's sender name (ContactUsRestlet) on the support address");
            assertEquals(expected, sent.get(0).getText());
        }
        assertTrue(mailbox.getMailsSentTo("VCell_Support@uchc.edu").get(0).getText().contains("Client log"),
                "the layout-1 log is carried");
    }

    /**
     * The desktop's request (CD-118, {@code ErrorUtils.v2Json}, what it posts with {@code vcell.desktop.errorReportsV2}
     * on), against this endpoint and the mock mailbox (no mail is sent): accepted, and mailed as {@code /contactus} mails
     * the v0 JSON of the same report. Both layouts, signed out (no user name) and with one.
     */
    @Test
    public void theDesktopsV2RequestIsMailedAsContactUsMailsIt() {
        List<ErrorUtils.ErrorReport> reports = List.of(
                ErrorUtils.ErrorReport.version2("jdoe", "It crashed.", "java.lang.NullPointerException: x",
                        "java.lang.NullPointerException: x\n\tat a.b(C.java:1)\n", "Rel_Version_8.3.12_build_01",
                        "Running under Java 17", "BioModel 'cell'", "12:00:01 INFO opened\n", "click File > Open"),
                new ErrorUtils.ErrorReport(null, "loading a library", "y".repeat(300),
                        "java.lang.RuntimeException: " + "y".repeat(300) + "\n\tat a.b(C.java:1)\n",
                        "Rel_Version_8.3.12_build_01", "Linux"));
        for (ErrorUtils.ErrorReport report : reports) {
            mailbox.clear();
            given().contentType("application/json").body(ErrorUtils.v2Json(report)).post(PATH).then().statusCode(202);
            String expected = new Gson().fromJson(new Gson().toJson(report), ErrorUtils.ErrorReport.class).toEmailText();
            List<Mail> sent = mailbox.getMailsSentTo("VCell_Support@uchc.edu");
            assertEquals(1, sent.size());
            assertEquals(expected, sent.get(0).getText());
        }
    }

    // ------------------------------------------------------------------ refusals

    @Test
    public void anEmptyReportIs400() throws Exception {
        for (Object body : new Object[]{new ErrorReport(null, null, null, null, null, null, 2, null, null, null),
                new ErrorReport(" ", "", null, null, null, null, null, null, null, null)}) {
            Response r = post(as(Caller.ANONYMOUS), body);
            r.then().statusCode(400).contentType(Problem.MEDIA_TYPE)
                    .body("type", equalTo(ProblemType.VALIDATION_FAILED.type()))
                    .body("errors[0].field", equalTo("body")).body("errors[0].code", equalTo("required"));
        }
        assertEquals(0, mailbox.getTotalMessagesSent());
    }

    @Test
    public void aMalformedBodyIs400() throws Exception {
        Response r = given().contentType("application/json").body("{\"userMessage\": ").post(PATH);
        r.then().statusCode(400);
        assertEquals(0, mailbox.getTotalMessagesSent());
    }

    /**
     * Over the limit by Content-Length is 413 before the body is read (over a raw socket: a client that sends the body
     * would block on a server that never reads it), with errors[] naming the body; negative control: a length at the
     * limit is waited for (read). A report at the limit is accepted and mailed.
     */
    @Test
    public void overTheSizeLimitIs413() throws Exception {
        long max = ErrorReportBodyLimit.DEFAULT_MAX_BYTES;
        String head = "POST " + PATH + " HTTP/1.1\r\nHost: localhost\r\nContent-Type: application/json\r\n";
        String over = rawResponse(head + "Content-Length: " + (max + 1) + "\r\n\r\n");
        assertTrue(over.startsWith("HTTP/1.1 413"), over);
        assertTrue(over.contains(ProblemType.REQUEST_TOO_LARGE.type()) && over.contains("\"too-many\""), over);
        assertEquals("timeout", rawResponse(head + "Content-Length: " + max + "\r\n\r\n"), "a body at the limit is read");

        String start = "{\"userMessage\":\"big\",\"reportVersion\":2,\"clientLog\":\"";
        String end = "\"}";
        String atLimit = start + "a".repeat((int) max - start.length() - end.length()) + end;
        assertEquals(max, atLimit.getBytes(StandardCharsets.UTF_8).length);
        given().contentType("application/json").body(atLimit).post(PATH).then().statusCode(202);
        assertEquals(1, mailbox.getTotalMessagesSent(), "the report at the limit");
    }

    /** What the server answers to {@code request} sent alone on a socket within 3 s (status line and the rest), or "timeout". */
    String rawResponse(String request) throws Exception {
        try (java.net.Socket socket = new java.net.Socket("localhost", testPort)) {
            socket.setSoTimeout(3_000);
            socket.getOutputStream().write(request.getBytes(StandardCharsets.US_ASCII));
            socket.getOutputStream().flush();
            byte[] buffer = new byte[8192];
            StringBuilder answer = new StringBuilder();
            try {
                int n;
                while ((n = socket.getInputStream().read(buffer)) > 0) {
                    answer.append(new String(buffer, 0, n, StandardCharsets.UTF_8));
                    if (answer.indexOf("}") > 0) {
                        break;   // the problem body has arrived
                    }
                }
            } catch (java.net.SocketTimeoutException e) {
                if (answer.length() == 0) {
                    return "timeout";
                }
            }
            return answer.length() == 0 ? "closed" : answer.toString();
        }
    }

    /**
     * A chunked body (no Content-Length) is 411, before it is read: over a raw socket, the head alone with
     * Transfer-Encoding: chunked (a client streaming the body could block on a server that never reads it).
     */
    @Test
    public void withoutContentLengthIs411() throws Exception {
        String answer = rawResponse("POST " + PATH + " HTTP/1.1\r\nHost: localhost\r\nContent-Type: application/json\r\n"
                + "Transfer-Encoding: chunked\r\n\r\n");
        assertTrue(answer.startsWith("HTTP/1.1 411"), answer);
        assertEquals(0, mailbox.getTotalMessagesSent());
    }

    // ------------------------------------------------------------------ the mail server

    /** A mail server that refuses the report is 503 with Retry-After, and the report is not in the exception's message. */
    @Test
    public void aMailFailureIs503() {
        ErrorReportMailer failing = mailerAnswering(io.smallrye.mutiny.Uni.createFrom()
                .failure(new IllegalStateException("connection refused")), java.time.Duration.ofSeconds(30));
        ServiceUnavailableException e = assertThrows(ServiceUnavailableException.class, () -> failing.send(layout2("jdoe")));
        assertEquals(60, e.retryAfterSeconds());
        assertTrue(!e.getMessage().contains("jdoe") && !e.getMessage().contains("geometry"), e.getMessage());
    }

    /** A mail server that never answers is a 503 after the send timeout, not a thread held without end. */
    @Test
    public void aStalledMailServerIs503AfterTheTimeout() {
        ErrorReportMailer stalled = mailerAnswering(io.smallrye.mutiny.Uni.createFrom().nothing(),
                java.time.Duration.ofMillis(300));
        long start = System.nanoTime();
        ServiceUnavailableException e = assertThrows(ServiceUnavailableException.class, () -> stalled.send(layout2("jdoe")));
        long millis = (System.nanoTime() - start) / 1_000_000;
        assertEquals(60, e.retryAfterSeconds());
        assertTrue(millis >= 250 && millis < 5_000, "waited " + millis + " ms");
    }

    static ErrorReportMailer mailerAnswering(io.smallrye.mutiny.Uni<Void> answer, java.time.Duration timeout) {
        ErrorReportMailer m = new ErrorReportMailer();
        m.to = "VCell_Support@uchc.edu";
        m.from = ErrorReportMailer.DEFAULT_FROM;
        m.sendTimeout = timeout;
        m.mailer = mails -> answer;
        return m;
    }

    /** Layout-2 parts without reportVersion 2 would be left out of the email: 400, nothing mailed. */
    @Test
    public void layout2PartsWithoutReportVersion2Are400() {
        for (String body : new String[]{"{\"userMessage\":\"x\",\"clientLog\":\"log\"}",
                "{\"modelInfo\":\"m\",\"reportVersion\":1}", "{\"userEvents\":\"e\"}"}) {
            given().contentType("application/json").body(body).post(PATH).then().statusCode(400)
                    .body("errors[0].field", is("reportVersion"));
        }
        assertEquals(0, mailbox.getTotalMessagesSent());
        given().contentType("application/json").body("{\"userMessage\":\"x\",\"clientLog\":\"log\",\"reportVersion\":2}")
                .post(PATH).then().statusCode(202);
        assertTrue(mailbox.getMailsSentTo("VCell_Support@uchc.edu").get(0).getText().contains("log"));
    }

    /** The forms of the path the router serves get the body limit too (trailing slash, matrix parameters). */
    @Test
    public void pathVariantsGetTheSizeLimit() throws Exception {
        long max = ErrorReportBodyLimit.DEFAULT_MAX_BYTES;
        for (String path : new String[]{PATH + "/", PATH + ";x=1"}) {
            String over = rawResponse("POST " + path + " HTTP/1.1\r\nHost: localhost\r\nContent-Type: application/json\r\n"
                    + "Content-Length: " + (max + 1) + "\r\n\r\n");
            // the router serves a trailing slash (so it must be limited); matrix parameters it may refuse (404)
            assertTrue(over.startsWith("HTTP/1.1 413") || (path.contains(";") && over.startsWith("HTTP/1.1 404")),
                    path + ": " + over);
        }
    }

}
