package org.vcell.restq.limits;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;
import java.util.logging.Handler;
import java.util.logging.LogRecord;

import org.jboss.logmanager.ExtLogRecord;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/**
 * The smaller parts of the anonymous limiter (docs/api-v2-anonymous-limits-design.md §3.1, §3.2, §4.1, §5.2): the client
 * address and its key, the route weights, the mode and the settings' checks, and the windowed refusal log.
 */
@Tag("Fast")
public class LimiterPartsTest {

    @Test
    public void theAddressIsTheHeaderIfItIsAnIpLiteralOtherwiseThePeer() {
        assertEquals(new ClientAddress("203.0.113.7", "203.0.113.7"), ClientAddress.of("203.0.113.7", "10.42.0.15"));
        assertEquals("203.0.113.7", ClientAddress.of(" 203.0.113.7 ", "10.42.0.15").ip());
        // no header (tests, local runs): the peer
        assertEquals("10.42.0.15", ClientAddress.of(null, "10.42.0.15").ip());
        // not an IP literal: the peer, and the value is never looked up as a host name
        assertEquals("10.42.0.15", ClientAddress.of("evil.example.org", "10.42.0.15").ip());
        assertEquals("10.42.0.15", ClientAddress.of("203.0.113.7, 198.51.100.1", "10.42.0.15").ip());
        assertEquals("10.42.0.15", ClientAddress.of("", "10.42.0.15").ip());
        assertEquals("unknown", ClientAddress.of(null, null).key());
    }

    @Test
    public void anIpv6AddressIsKeyedByItsSlash64() {
        ClientAddress a = ClientAddress.of("2001:db8:1:2:aaaa:bbbb:cccc:dddd", null);
        ClientAddress b = ClientAddress.of("[2001:db8:1:2::1]", null);
        assertEquals("2001:db8:1:2:aaaa:bbbb:cccc:dddd", a.ip());
        assertEquals("2001:db8:1:2::/64", a.key());
        assertEquals(a.key(), b.key());
        // the control: another /64 is another key
        assertTrue(!a.key().equals(ClientAddress.of("2001:db8:1:3::1", null).key()));
        // an IPv4-mapped address is its IPv4 address
        assertEquals("192.0.2.1", ClientAddress.of("::ffff:192.0.2.1", null).key());
    }

    @Test
    public void heavyV1RoutesCostTenAndEverythingElseOne() {
        assertEquals(10, RouteWeights.weight("GET", "/api/v1/bioModel/{bioModelID}"));
        assertEquals(10, RouteWeights.weight("GET", "/api/v1/bioModel/{bioModelID}/vcml_download"));
        assertEquals(10, RouteWeights.weight("GET", "/api/v1/vcInfoContainer"));
        assertEquals(10, RouteWeights.weight("GET", "/api/v0/biomodel/{biomodelid}/biomodel.sbml"));
        assertEquals(10, RouteWeights.weight("GET", "/api/v0/biomodel/{biomodelid}/biomodel.bngl"));
        assertEquals(10, RouteWeights.weight("GET", "/api/v0/biomodel/{biomodelid}/biomodel.omex"));
        assertEquals(10, RouteWeights.weight("GET", "/api/v0/biomodel/{biomodelid}/diagram"));
        assertEquals(10, RouteWeights.weight("GET", "/api/v0/biomodel/{biomodelid}/biomodel.vcml"));
        assertEquals(10, RouteWeights.weight("GET", "/api/v0/biomodel/{biomodelid}/simulation/{simulationid}"));
        assertEquals(10, RouteWeights.weight("GET", "/api/v0/modelbrick"));
        assertEquals(10, RouteWeights.weight("GET", "/api/v0/simdata/{simdataid}/jobindex/{jobindex}"));
        assertEquals(1, RouteWeights.weight("GET", "/api/v0/biomodel/{biomodelid}"));
        assertEquals(1, RouteWeights.weight("GET", "/api/v0/simdata/{simdataid}"));
        assertEquals(10, RouteWeights.weight("POST", "/api/v1/solver/getFVSolverInput"));
        assertEquals(10, RouteWeights.weight("POST", "/api/v1/solver/getFVSolverInputFromVCML"));
        // each error report is an email to VCell support (CD-118)
        assertEquals(10, RouteWeights.weight("POST", "/api/v2/support/error-reports"));
        // HEAD runs the GET method in full (review of #2436, item 1)
        assertEquals(10, RouteWeights.weight("HEAD", "/api/v1/vcInfoContainer"));
        assertEquals(10, RouteWeights.weight("HEAD", "/api/v1/bioModel/{bioModelID}/vcml_download"));
        assertEquals(1, RouteWeights.weight("HEAD", "/api/v1/bioModel/summaries"));
        assertEquals(1, RouteWeights.weight("GET", "/api/v1/bioModel/{bioModelID}/summary"));
        assertEquals(1, RouteWeights.weight("GET", "/api/v1/bioModel/summaries"));
        assertEquals(1, RouteWeights.weight("DELETE", "/api/v1/bioModel/{bioModelID}"));
        assertEquals(1, RouteWeights.weight("GET", "/api/v2/data/simulations/{simulationId}/jobs/{jobIndex}/info"));
        assertEquals(1, RouteWeights.weight("GET", null));
        // the signed-out desktop's heartbeat costs nothing, for HEAD as for GET (D20-5 as amended 2026-12-04)
        assertEquals(0, RouteWeights.weight("GET", "/api/v2/announcement"));
        assertEquals(0, RouteWeights.weight("HEAD", "/api/v2/announcement"));
        assertEquals(1, RouteWeights.weight("PUT", "/api/v2/admin/announcement"));
        assertEquals(1, RouteWeights.weight("GET", "/api/v2/users/me/events"));
        assertTrue(!RouteWeights.isExempt("/api/v2/announcement"), "still admitted: concurrency, counting, the log");
        assertTrue(RouteWeights.isExempt("/api/v2/version"));
        assertTrue(RouteWeights.isExempt("/api/v2/version/"));
        assertTrue(!RouteWeights.isExempt("/api/v2/capabilities"));
    }

    @Test
    public void theLimiterCoversV1AndV2PathsByArea() {
        assertEquals("v1", AnonymousLimitFilter.areaOf("/api/v1/bioModel/1"));
        assertEquals("core", AnonymousLimitFilter.areaOf("/api/v2/capabilities"));
        assertEquals("data", AnonymousLimitFilter.areaOf("/api/v2/data/simulations/1/jobs/0/info"));
        assertEquals("v0", AnonymousLimitFilter.areaOf("/api/v0/biomodel"));   // the ported vcell-api reads (#2658)
        assertEquals("v0", AnonymousLimitFilter.areaOf("/api/v0/simdata/1/jobindex/0"));
        assertNull(AnonymousLimitFilter.areaOf("/api/v0/rpc"));   // only refuses; not limited
        assertNull(AnonymousLimitFilter.areaOf("/api/v0/rpc/x"));
        assertNull(AnonymousLimitFilter.areaOf("/api/v0rpc"));
        assertNull(AnonymousLimitFilter.areaOf("/q/health"));
        assertNull(AnonymousLimitFilter.areaOf("/api/v10/x"));
    }

    @Test
    public void theModeIsEnforceObserveOrOff() {
        assertEquals(LimitMode.ENFORCE, LimitMode.parse("enforce"));
        assertEquals(LimitMode.OBSERVE, LimitMode.parse(" Observe "));
        assertEquals(LimitMode.OFF, LimitMode.parse("OFF"));
        assertThrows(IllegalArgumentException.class, () -> LimitMode.parse("on"));
        assertThrows(IllegalArgumentException.class, () -> LimitMode.parse(null));
    }

    @Test
    public void theDefaultsAreTheDesignsAndOutOfRangeValuesStopStartup() {
        AnonymousLimitSettings s = new AnonymousLimitSettings("enforce", 120, 3, 3000, 16, 10, 50_000, 8_388_608, "X-Real-IP");
        assertEquals(LimitMode.ENFORCE, s.mode());
        assertEquals("X-Real-IP", s.clientAddressHeader());
        assertTrue(s.describe().contains("vcell.api.anonymous.limits=enforce"), s.describe());
        assertThrows(IllegalStateException.class, () -> new AnonymousLimitSettings.Numbers(0, 3, 3000, 4, 10, 50_000, 1));
        assertThrows(IllegalStateException.class, () -> new AnonymousLimitSettings.Numbers(120, 0, 3000, 4, 10, 50_000, 1));
        assertThrows(IllegalStateException.class, () -> new AnonymousLimitSettings.Numbers(120, 3, 3000, 0, 10, 50_000, 1));
        assertThrows(IllegalStateException.class, () -> new AnonymousLimitSettings.Numbers(120, 3, 3000, 4, 0, 50_000, 1));
        assertThrows(IllegalArgumentException.class,
                () -> new AnonymousLimitSettings("maybe", 120, 3, 3000, 4, 10, 50_000, 8_388_608, "X-Real-IP"));
        assertNull(new AnonymousLimitSettings("off", 120, 3, 3000, 4, 10, 50_000, 8_388_608, " ").clientAddressHeader());
        // the capacity wait (amended 2026-12-04): 10 s and 50 by default, 0 to 20 s, a queue of at least 0
        assertEquals(java.time.Duration.ofSeconds(10), s.capacityWait());
        assertEquals(50, s.capacityQueueMax());
        assertTrue(s.describe().contains("vcell.api.anonymous.capacity-wait=10000ms"), s.describe());
        assertThrows(IllegalStateException.class, () -> new AnonymousLimitSettings("enforce", 120, 3, 3000, 16, 10, 50_000,
                8_388_608, "X-Real-IP", java.time.Duration.ofSeconds(21), 50));
        assertThrows(IllegalStateException.class, () -> new AnonymousLimitSettings("enforce", 120, 3, 3000, 16, 10, 50_000,
                8_388_608, "X-Real-IP", java.time.Duration.ofSeconds(-1), 50));
        assertThrows(IllegalStateException.class, () -> new AnonymousLimitSettings("enforce", 120, 3, 3000, 16, 10, 50_000,
                8_388_608, "X-Real-IP", java.time.Duration.ofSeconds(10), -1));
        assertEquals(0, new AnonymousLimitSettings("enforce", 120, 3, 3000, 16, 10, 50_000, 8_388_608, "X-Real-IP",
                java.time.Duration.ZERO, 0).capacityWait().toMillis(), "0 refuses at once, as before");
    }

    @Test
    public void theCodeDefaultPerAddressConcurrencyIsSixtyFour() throws Exception {
        // amended 2026-12-05 (4, then 16) after the D-20 trial: 20 desktops opening together from one address hold ~60 in flight
        // the constructor CDI uses (its parameters carry the settings' code defaults)
        java.lang.reflect.Constructor<?> c = java.util.Arrays.stream(AnonymousLimitSettings.class.getConstructors())
                .filter(k -> k.isAnnotationPresent(jakarta.inject.Inject.class)).findFirst().orElseThrow();
        java.util.Map<String, String> defaults = new java.util.HashMap<>();
        for (java.lang.reflect.Parameter p : c.getParameters()) {
            org.eclipse.microprofile.config.inject.ConfigProperty cp =
                    p.getAnnotation(org.eclipse.microprofile.config.inject.ConfigProperty.class);
            defaults.put(cp.name(), cp.defaultValue());
        }
        assertEquals("64", defaults.get(AnonymousLimitSettings.CONCURRENT_PER_CLIENT));
        // and the capacity wait's (amended 2026-12-04)
        assertEquals("10s", defaults.get(AnonymousLimitSettings.CAPACITY_WAIT));
        assertEquals("50", defaults.get(AnonymousLimitSettings.CAPACITY_QUEUE_MAX));
    }

    @Test
    public void refusalsAreLoggedOnceAWindowPerAddressAndReason() {
        AtomicLong now = new AtomicLong(1_700_000_000_000L);
        List<ExtLogRecord> lines = new ArrayList<>();
        Handler capture = capture(lines);
        java.util.logging.Logger logger = java.util.logging.Logger.getLogger(RefusalLog.class.getName());
        logger.addHandler(capture);
        try {
            RefusalLog log = new RefusalLog(LimitMode.ENFORCE, now::get);
            ClientAddress a = ClientAddress.of("203.0.113.7", null);
            for (int i = 0; i < 1000; i++) {
                log.record(a, AnonymousLimiter.Reason.RATE, "curl/8", "/api/v2/capabilities");
            }
            log.record(a, AnonymousLimiter.Reason.HOURLY, "curl/8", "/api/v2/capabilities");
            assertEquals(0, lines.size(), "nothing written while the windows are open");
            assertEquals(0, log.flushClosed());
            now.addAndGet(RefusalLog.WINDOW_MILLIS);
            assertEquals(2, log.flushClosed());
            assertEquals(2, lines.size());
            ExtLogRecord rate = lines.stream().filter(r -> "rate".equals(r.getMdc("event.reason"))).findFirst().orElseThrow();
            assertEquals("1000", rate.getMdc("event.count"));
            assertEquals("anonymous-limit", rate.getMdc("event.action"));
            assertEquals("203.0.113.7", rate.getMdc("client.ip"));
            assertEquals("enforce", rate.getMdc("mode"));
            assertEquals("curl/8", rate.getMdc("user_agent.original"));
            assertTrue(rate.getMdc("event.start") != null && rate.getMdc("event.end") != null);
            // a refusal after the window closed writes the closed window first
            log.record(a, AnonymousLimiter.Reason.RATE, null, null);
            now.addAndGet(RefusalLog.WINDOW_MILLIS);
            log.record(a, AnonymousLimiter.Reason.RATE, null, null);
            assertEquals(3, lines.size());
            assertEquals(1, log.openWindows());
        } finally {
            logger.removeHandler(capture);
        }
    }

    @Test
    public void atMostAThousandWindowsAreOpenPastThatRefusalsAreOnlyCounted() {
        RefusalLog log = new RefusalLog(LimitMode.OBSERVE, () -> 0L);
        for (int i = 0; i < RefusalLog.MAX_WINDOWS + 500; i++) {
            log.record(ClientAddress.of("10.0." + (i / 256) + "." + (i % 256), null), AnonymousLimiter.Reason.CAPACITY, null, null);
        }
        assertEquals(RefusalLog.MAX_WINDOWS, log.openWindows());
    }

    static Handler capture(List<ExtLogRecord> into) {
        return new Handler() {
            @Override
            public void publish(LogRecord r) {
                if (r instanceof ExtLogRecord e) {
                    e.copyAll();   // the MDC as it is now, while the line is written
                    synchronized (into) {
                        into.add(e);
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
    }

    @Test
    public void theRouteWeightsAndRetryAftersAreSettings() {
        // amended 2026-12-04: tunable per site, with the design's values as defaults
        AnonymousLimitSettings tuned = new AnonymousLimitSettings("enforce", 120, 3, 3000, 16, 10, 50_000, 8_388_608,
                "X-Real-IP", java.time.Duration.ofSeconds(10), 50, 4, 3, 7,
                "GET /api/v1/vcInfoContainer, POST /api/v1/solver/*", "none");
        assertEquals(7, tuned.routeWeights().weightOf("GET", "/api/v1/vcInfoContainer"));
        assertEquals(7, tuned.routeWeights().weightOf("HEAD", "/api/v1/vcInfoContainer"));
        assertEquals(7, tuned.routeWeights().weightOf("POST", "/api/v1/solver/getFVSolverInput"), "a prefix route");
        assertEquals(1, tuned.routeWeights().weightOf("GET", "/api/v1/bioModel/{bioModelID}"), "no longer heavy here");
        assertEquals(1, tuned.routeWeights().weightOf("GET", "/api/v2/announcement"), "no free routes");
        assertEquals(4, tuned.capacityRetryAfter());
        assertEquals(3, tuned.concurrencyRetryAfter());
        assertTrue(tuned.describe().contains("vcell.api.anonymous.free-routes=none"), tuned.describe());
        // the control: the defaults are the design's
        AnonymousLimitSettings defaults = new AnonymousLimitSettings("enforce", 120, 3, 3000, 16, 10, 50_000, 8_388_608, "X-Real-IP");
        assertEquals(10, defaults.routeWeights().weightOf("GET", "/api/v1/bioModel/{bioModelID}"));
        assertEquals(0, defaults.routeWeights().weightOf("GET", "/api/v2/announcement"));
        assertEquals(2, defaults.capacityRetryAfter());
        assertEquals(1, defaults.concurrencyRetryAfter());
        // out of range stops startup: a Retry-After the desktop would not wait for, a weight below 1, a malformed route
        assertThrows(IllegalStateException.class, () -> new AnonymousLimitSettings("enforce", 120, 3, 3000, 16, 10, 50_000,
                8_388_608, "X-Real-IP", java.time.Duration.ofSeconds(10), 50, 11, 1, 10, "GET /x", "none"));
        assertThrows(IllegalStateException.class, () -> new AnonymousLimitSettings("enforce", 120, 3, 3000, 16, 10, 50_000,
                8_388_608, "X-Real-IP", java.time.Duration.ofSeconds(10), 50, 2, 0, 10, "GET /x", "none"));
        assertThrows(IllegalStateException.class, () -> new AnonymousLimitSettings("enforce", 120, 3, 3000, 16, 10, 50_000,
                8_388_608, "X-Real-IP", java.time.Duration.ofSeconds(10), 50, 2, 1, 0, "GET /x", "none"));
        assertThrows(IllegalStateException.class, () -> new AnonymousLimitSettings("enforce", 120, 3, 3000, 16, 10, 50_000,
                8_388_608, "X-Real-IP", java.time.Duration.ofSeconds(10), 50, 2, 1, 10, "/api/v1/vcInfoContainer", "none"));
        // the limiter refuses with the configured Retry-Afters
        AnonymousLimiter l = new AnonymousLimiter(new AnonymousLimitSettings.Numbers(100, 3, 3000, 1, 1, 100, 8 << 20), 0, 3, 4,
                System::nanoTime);
        AnonymousLimiter.Admission a = l.admit("a", 1);
        assertEquals(3, l.admit("a", 1).retryAfterSeconds(), "concurrency");
        assertEquals(4, l.admit("b", 1).retryAfterSeconds(), "capacity");
        a.release();
    }
}
