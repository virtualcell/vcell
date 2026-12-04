package org.vcell.restq.limits;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.vcell.restq.limits.LimitsTestSupport.BURST;
import static org.vcell.restq.limits.LimitsTestSupport.MARKED_REFUSAL;
import static org.vcell.restq.limits.LimitsTestSupport.V2;
import static org.vcell.restq.limits.LimitsTestSupport.from;
import static org.vcell.restq.limits.LimitsTestSupport.newAddress;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;

import cbit.vcell.resource.PropertyLoader;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.TestProfile;
import io.quarkus.test.keycloak.client.KeycloakTestClient;
import jakarta.inject.Inject;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.jboss.logmanager.ExtLogRecord;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.vcell.restq.TestEndpointUtils;
import org.vcell.restq.TestEndpointUtils.TestOIDCUsers;
import org.vcell.restq.config.CDIVCellConfigProvider;
import org.vcell.restq.db.AgroalConnectionFactory;
import org.vcell.restq.telemetry.RequestLogFilter;

/**
 * No flood of log lines, whatever the request flood (docs/api-v2-anonymous-limits-design.md §2.1, §5.2, D20-11): a
 * refusal flood of 1,000 requests writes one line in total, counting every line at {@code INFO} and above
 * (prod's level) of the limiter, the request log and the problem responses, request lines included. The negative control: with the request log filter's skip of refused requests
 * removed, 1,000 refusals that reach that filter write 1,000 request lines. Also: an anonymous request's line carries
 * {@code client.ip} and {@code url.path}; a linked user's does not.
 */
@QuarkusTest
@TestProfile(LimitsTestSupport.Enforce.class)
public class AnonymousRefusalLogTest {

    static final int FLOOD = 1000;

    @ConfigProperty(name = "quarkus.http.test-port")
    Integer testPort;

    @Inject
    AgroalConnectionFactory agroalConnectionFactory;

    @Inject
    CallerKinds callerKinds;

    @Inject
    AnonymousLimits limits;

    final KeycloakTestClient keycloakClient = new KeycloakTestClient();

    static boolean aliceLinked = false;

    private final List<ExtLogRecord> records = new ArrayList<>();
    private final Handler capture = new Handler() {
        @Override
        public void publish(LogRecord r) {
            if (r instanceof ExtLogRecord e && r.getLevel().intValue() >= Level.INFO.intValue() && isOurs(r.getLoggerName())) {
                e.copyAll();
                synchronized (records) {
                    records.add(e);
                }
            }
        }

        @Override
        public void flush() {
        }

        @Override
        public void close() {
        }
    };
    /**
     * The categories counted: the limiter's (its refusal log) and the request log's. Every other category is left out,
     * so an unrelated INFO line written meanwhile (a scheduler, the broker) cannot fail the test (review of #2436, item 6).
     */
    static boolean isOurs(String loggerName) {
        return loggerName != null && (loggerName.startsWith("org.vcell.restq.limits.")
                || loggerName.startsWith("org.vcell.restq.telemetry.")
                || loggerName.startsWith("org.vcell.restq.v2.problems."));
    }

    /** The root logger: every line passes through it; {@link #isOurs} picks the counted ones. */
    private final java.util.logging.Logger root = java.util.logging.Logger.getLogger("");

    @BeforeAll
    public static void setupConfig() {
        PropertyLoader.setConfigProvider(new CDIVCellConfigProvider());
    }

    @BeforeEach
    public void linkAliceOnce() throws Exception {
        if (!aliceLinked) {
            TestEndpointUtils.removeAllMappings(agroalConnectionFactory);
            TestEndpointUtils.mapApiClientToNagios(TestEndpointUtils.createAuthenticatedAPIClient(keycloakClient, testPort, TestOIDCUsers.alice));
            aliceLinked = true;
        }
        callerKinds.replaceLookupForTests(null);
    }

    @AfterEach
    public void detach() throws Exception {
        root.removeHandler(capture);
        setSkipRefused(true);
    }

    private static void setSkipRefused(boolean skip) throws Exception {
        Field f = RequestLogFilter.class.getDeclaredField("skipRefused");
        f.setAccessible(true);
        f.setBoolean(null, skip);
    }

    private List<ExtLogRecord> captured() {
        synchronized (records) {
            return new ArrayList<>(records);
        }
    }

    private void startCapture() {
        synchronized (records) {
            records.clear();
        }
        root.removeHandler(capture);   // added once, however often a test starts capturing
        root.addHandler(capture);
    }

    /** Waits for the lines of responses that have just ended (written from their end handlers). */
    private List<ExtLogRecord> settled(int atLeast) throws InterruptedException {
        List<ExtLogRecord> lines = captured();
        for (int i = 0; i < 100 && lines.size() < atLeast; i++) {
            Thread.sleep(20);
            lines = captured();
        }
        Thread.sleep(300);
        return captured();
    }

    private static String describe(List<ExtLogRecord> lines) {
        StringBuilder b = new StringBuilder();
        lines.stream().limit(5).forEach(r -> b.append("\n  ").append(r.getLoggerName()).append(": ").append(r.getFormattedMessage()));
        return b.toString();
    }

    @Test
    public void aRefusalFloodOfAThousandRequestsWritesOneLineInTotal() throws Exception {
        String a = newAddress();
        // spend the address's burst; at 0.01 tokens/s no request of the flood is admitted
        for (int i = 0; i < BURST; i++) {
            from(a).get(V2).then().statusCode(200);
        }
        limits.refusalLog().flushAll();   // windows of earlier tests in this application are not this test's
        startCapture();
        for (int i = 0; i < FLOOD; i++) {
            from(a).get(V2).then().statusCode(429);
        }
        List<ExtLogRecord> during = settled(0);
        assertEquals(0, during.size(), "nothing is written during the flood:" + describe(during));
        assertEquals(1, limits.refusalLog().flushAll());
        List<ExtLogRecord> lines = settled(1);
        assertEquals(1, lines.size(), "one line in total:" + describe(lines));
        ExtLogRecord line = lines.get(0);
        assertEquals("anonymous-limit", line.getMdc("event.action"));
        assertEquals("rate", line.getMdc("event.reason"));
        assertEquals(Integer.toString(FLOOD), line.getMdc("event.count"));
        assertEquals(a, line.getMdc("client.ip"));
        assertEquals("enforce", line.getMdc("mode"));
    }

    @Test
    public void theNegativeControlWithoutTheSkipEveryRefusalThatReachesTheRequestLogWritesALine() throws Exception {
        // refusals marked after the request log filter ran, as if the filters' order had changed (design §5.2 rule 2);
        // alice is a linked user, so the limiter itself charges and refuses nothing here
        String token = keycloakClient.getAccessToken(TestOIDCUsers.alice.name());
        startCapture();
        for (int i = 0; i < FLOOD; i++) {
            from(newAddress()).auth().oauth2(token).get(MARKED_REFUSAL).then().statusCode(429);
        }
        List<ExtLogRecord> withSkip = settled(0);
        assertEquals(0, withSkip.size(), "with the skip: no request line:" + describe(withSkip));

        setSkipRefused(false);
        startCapture();
        for (int i = 0; i < FLOOD; i++) {
            from(newAddress()).auth().oauth2(token).get(MARKED_REFUSAL).then().statusCode(429);
        }
        List<ExtLogRecord> withoutSkip = settled(FLOOD);
        long requestLines = withoutSkip.stream().filter(r -> "http request".equals(r.getMessage())).count();
        assertEquals(FLOOD, requestLines, "without the skip: one request line per refusal");
    }

    @Test
    public void anAnonymousRequestLineCarriesTheAddressAndPathALinkedUsersDoesNot() throws Exception {
        String a = newAddress();
        startCapture();
        from(a).header("X-Request-Id", "anon-line-0001").get(V2 + "?x=1").then().statusCode(200);
        from(a).header("X-Request-Id", "alice-line-0001").auth().oauth2(keycloakClient.getAccessToken(TestOIDCUsers.alice.name()))
                .get(V2).then().statusCode(200);
        List<ExtLogRecord> lines = settled(2);
        ExtLogRecord anonymous = lines.stream().filter(r -> "anon-line-0001".equals(r.getMdc("http.request.id"))).findFirst().orElse(null);
        ExtLogRecord linked = lines.stream().filter(r -> "alice-line-0001".equals(r.getMdc("http.request.id"))).findFirst().orElse(null);
        assertNotNull(anonymous, describe(lines));
        assertNotNull(linked, describe(lines));
        assertEquals(a, anonymous.getMdc("client.ip"));
        assertEquals(V2, anonymous.getMdc("url.path"), "the raw path, without the query");
        assertEquals("/api/v2/capabilities", anonymous.getMdc("http.route"));
        assertNull(linked.getMdc("client.ip"));
        assertNull(linked.getMdc("url.path"));
        assertTrue(linked.getMdc("user.id") != null);
    }
}
