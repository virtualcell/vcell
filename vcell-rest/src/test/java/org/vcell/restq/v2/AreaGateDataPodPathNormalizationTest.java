package org.vcell.restq.v2;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.util.List;
import java.util.Map;

import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.QuarkusTestProfile;
import io.quarkus.test.junit.TestProfile;
import jakarta.inject.Inject;
import org.eclipse.microprofile.metrics.MetricRegistry;
import org.junit.jupiter.api.Test;
import org.vcell.api.dto.problem.ProblemType;

/**
 * The other direction of {@link AreaGatePathNormalizationTest}: on a pod serving only {@code data} ({@code rest-data}
 * in stage B), no spelling of a core path reaches a core resource, in particular a raw path that begins
 * {@code /api/v2/data/} but resolves outside it ({@code /api/v2/data/../capabilities}). The data-area probe still
 * answers every spelling of its own path, including one that begins outside the data area and resolves into it.
 * {@link AreaGatePathNormalizationControlTest} shows that each of {@link #RESOLVED_TO_CAPABILITIES} reaches
 * {@code GET /api/v2/capabilities} on a pod serving both areas.
 */
@QuarkusTest
@TestProfile(AreaGateDataPodPathNormalizationTest.DataOnlyWithProbe.class)
public class AreaGateDataPodPathNormalizationTest {

    public static class DataOnlyWithProbe implements QuarkusTestProfile {
        @Override
        public Map<String, String> getConfigOverrides() {
            return Map.of(ApiAreas.SETTING, "data",
                    "mp.messaging.incoming.subscriber-opt-status.enabled", "false",
                    AreaGateProbeResource.BUILD_PROPERTY, "true");
        }
    }

    /** Spellings that the router resolves to {@code /api/v2/capabilities}, a core resource. */
    static final List<String> RESOLVED_TO_CAPABILITIES = List.of(
            "/api/v2/capabilities",
            "/api/v2//capabilities",
            "/api/v2;x/capabilities",
            "/api/v2/capabilities;x",
            "/api/v2/%63apabilities",
            "/api/v2/data/../capabilities",
            "/api/v2/data/%2e%2e/capabilities",
            "/api/v2/data/x/../../capabilities",
            "/api/v2/data;x/../capabilities",
            "/api/v2//data/../capabilities",
            "http://localhost/api/v2/data/../capabilities");

    /** Spellings of the data-area probe's path that begin outside the data area. */
    static final List<String> RESOLVED_TO_DATA_FROM_OUTSIDE = List.of(
            "/api/v2/capabilities/../data/gate-probe",
            "/api/v2/x/../data/gate-probe",
            "/api/v2;x/data/gate-probe",
            "/api/v2/%64ata/gate-probe");

    @Inject
    MetricRegistry metrics;

    @Test
    public void everySpellingOfACorePathIsRefusedByTheGate() throws IOException {
        for (String target : RESOLVED_TO_CAPABILITIES) {
            long before = AreaSwitchSupport.refused(metrics, "core");
            AreaSwitchSupport.GateLog log = new AreaSwitchSupport.GateLog().attach();
            AreaGatePathNormalizationTest.Raw r;
            try {
                r = AreaGatePathNormalizationTest.send(target);
            } finally {
                log.detach();
            }
            assertEquals(404, r.status(), target + ": " + r.body());
            assertTrue(r.body().contains("\"type\":\"" + ProblemType.ABOUT_BLANK + "\""), target + ": " + r.body());
            assertEquals("data", r.areasHeader(), target + ": the " + ApiAreas.HEADER + " header");
            assertEquals(before + 1, AreaSwitchSupport.refused(metrics, "core"), target + ": the refusal counter");
            assertEquals(1, log.warnings().size(), target + ": one WARN line " + log.warnings());
        }
    }

    @Test
    public void theDataAreaStillPassesHoweverItIsSpelled() throws IOException {
        for (String target : RESOLVED_TO_DATA_FROM_OUTSIDE) {
            AreaGatePathNormalizationTest.Raw r = AreaGatePathNormalizationTest.send(target);
            assertEquals(200, r.status(), target + ": " + r.body());
            assertEquals(AreaGateProbeResource.REACHED, r.body(), target);
            assertEquals("data", r.areasHeader(), target + ": the " + ApiAreas.HEADER + " header");
        }
    }
}
