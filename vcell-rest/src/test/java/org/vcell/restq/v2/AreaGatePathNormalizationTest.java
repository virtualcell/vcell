package org.vcell.restq.v2;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.QuarkusTestProfile;
import io.quarkus.test.junit.TestProfile;
import io.restassured.RestAssured;
import jakarta.inject.Inject;
import org.eclipse.microprofile.metrics.MetricRegistry;
import org.junit.jupiter.api.Test;
import org.vcell.api.dto.problem.ProblemType;

/**
 * The area gate classifies a path exactly as the router resolves it (design §3.2, DM-11): no spelling of a
 * data-area path reaches a data-area resource on a pod serving only {@code core}. The requests are written to the
 * socket as they are, so no client normalizes them first.
 *
 * <p>What the router does with each spelling (RESTEasy Reactive on Quarkus 3.5.2): it matches on Vert.x's
 * normalized path, which removes dot segments ({@code .}, {@code ..}, also percent-encoded), collapses doubled
 * slashes and decodes percent-encoded unreserved characters ({@code %64ata}); before the pre-matching filters
 * run it also drops matrix parameters from every segment ({@code /api/v2;x/data}). The gate reads
 * {@code UriInfo.getPath()}, the same path decoded, so it sees every one of these as the router does. An
 * encoded slash ({@code %2F}) is the one difference: the router does not treat it as a separator (no data route
 * matches), while the gate's decoded path does, so the gate refuses a path that would find no route anyway.
 *
 * <p>{@link AreaGatePathNormalizationControlTest} sends the same spellings to a pod serving both areas, where
 * each of {@link #RESOLVED_TO_DATA} reaches the probe: without the gate, they would reach it here too.
 */
@QuarkusTest
@TestProfile(AreaGatePathNormalizationTest.CoreOnlyWithProbe.class)
public class AreaGatePathNormalizationTest {

    public static class CoreOnlyWithProbe implements QuarkusTestProfile {
        @Override
        public Map<String, String> getConfigOverrides() {
            return Map.of(ApiAreas.SETTING, "core", AreaGateProbeResource.BUILD_PROPERTY, "true");
        }
    }

    static final String PROBE = AreaGateProbeResource.PATH;

    /** Spellings of the probe's path that the router resolves to it (when the pod serves the data area). */
    static final List<String> RESOLVED_TO_DATA = List.of(
            PROBE,
            "/api/v2//data/gate-probe",
            "//api/v2/data/gate-probe",
            "/api//v2/data/gate-probe",
            "/api/v2/data//gate-probe",
            "/api/v2/data/gate-probe/",
            "/api/v2/data;x/gate-probe",
            "/api/v2/data;x=1/gate-probe",
            "/api/v2;x/data/gate-probe",
            "/api;x/v2/data/gate-probe",
            "/api/v2/data/gate-probe;x",
            "/api/v2/%64ata/gate-probe",
            "/%61pi/v2/data/gate-probe",
            "/api/v2/./data/gate-probe",
            "/api/v2/%2e/data/gate-probe",
            "/api/v2/x/../data/gate-probe",
            "/api/x/../v2/data/gate-probe",
            "/x/../api/v2/data/gate-probe",
            "/api/v2/x/%2e%2e/data/gate-probe",
            "/api/v2/x/%2E%2E/data/gate-probe",
            "/api/v2/data/gate-probe?x=1",
            "http://localhost/api/v2/data/gate-probe",
            "http://localhost/api/v2//data/gate-probe");

    /** Spellings the router never resolves to the probe, whatever the pod serves. */
    static final List<String> NEVER_DATA = List.of(
            "/api/v2%2Fdata/gate-probe",
            "/api/v2%2fdata/gate-probe",
            "/api%2Fv2%2Fdata%2Fgate-probe",
            "/api/v2/data%2Fgate-probe",
            "/api/v2/x/..%2Fdata/gate-probe",
            "/api/v2/x/..;/data/gate-probe",
            "/api/v2/data%3Bx/gate-probe",
            "/api/v2/Data/gate-probe",
            "/api/v2\\data/gate-probe");

    @Inject
    MetricRegistry metrics;

    @Test
    public void everySpellingOfADataPathIsRefusedByTheGate() throws IOException {
        for (String target : RESOLVED_TO_DATA) {
            long before = AreaSwitchSupport.refused(metrics, "data");
            AreaSwitchSupport.GateLog log = new AreaSwitchSupport.GateLog().attach();
            Raw r;
            try {
                r = send(target);
            } finally {
                log.detach();
            }
            assertNotEquals(AreaGateProbeResource.REACHED, r.body, target + " reached the data-area resource");
            assertEquals(404, r.status, target);
            assertTrue(r.body.contains("\"type\":\"" + ProblemType.ABOUT_BLANK + "\""), target + ": " + r.body);
            assertEquals("core", r.areasHeader, target + ": the " + ApiAreas.HEADER + " header");
            assertEquals(before + 1, AreaSwitchSupport.refused(metrics, "data"), target + ": the refusal counter");
            assertEquals(1, log.warnings().size(), target + ": one WARN line " + log.warnings());
        }
    }

    @Test
    public void spellingsTheRouterNeverResolvesToDataDoNotReachIt() throws IOException {
        for (String target : NEVER_DATA) {
            Raw r = send(target);
            assertNotEquals(AreaGateProbeResource.REACHED, r.body, target + " reached the data-area resource");
            assertTrue(r.status == 404 || r.status == 400, target + ": " + r.status);
        }
    }

    @Test
    public void theCoreAreaStillPasses() throws IOException {
        assertEquals(200, send("/api/v2/capabilities").status);
        assertEquals(200, send("/api/v2;x/capabilities").status);
    }

    /** A response read off the socket. */
    record Raw(int status, String areasHeader, String body) {
    }

    /** Sends {@code GET target} exactly as written, with no client-side normalization or encoding. */
    static Raw send(String target) throws IOException {
        try (Socket s = new Socket("localhost", RestAssured.port)) {
            s.setSoTimeout(10_000);
            OutputStream o = s.getOutputStream();
            o.write(("GET " + target + " HTTP/1.1\r\nHost: localhost\r\nConnection: close\r\n\r\n")
                    .getBytes(StandardCharsets.ISO_8859_1));
            o.flush();
            InputStream in = s.getInputStream();
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            in.transferTo(b);
            String response = b.toString(StandardCharsets.UTF_8);
            int headEnd = response.indexOf("\r\n\r\n");
            String head = headEnd < 0 ? response : response.substring(0, headEnd);
            String body = headEnd < 0 ? "" : response.substring(headEnd + 4);
            int status = Integer.parseInt(head.split(" ", 3)[1]);
            String header = head.lines()
                    .filter(l -> l.toLowerCase(Locale.ROOT).startsWith(ApiAreas.HEADER.toLowerCase(Locale.ROOT) + ":"))
                    .map(l -> l.substring(l.indexOf(':') + 1).trim())
                    .findFirst().orElse(null);
            return new Raw(status, header, body);
        }
    }
}
