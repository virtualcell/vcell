package org.vcell.restq.v2;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.util.Map;

import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.QuarkusTestProfile;
import io.quarkus.test.junit.TestProfile;
import org.junit.jupiter.api.Test;

/**
 * The control of {@link AreaGatePathNormalizationTest}: on a pod serving both areas, every spelling in
 * {@link AreaGatePathNormalizationTest#RESOLVED_TO_DATA} reaches the data-area probe (so the core pod's refusals
 * are the gate's doing, not a spelling that routes nowhere), with the {@value ApiAreas#HEADER} header, and none of
 * {@link AreaGatePathNormalizationTest#NEVER_DATA} does. Likewise every spelling in
 * {@link AreaGateDataPodPathNormalizationTest#RESOLVED_TO_CAPABILITIES} reaches {@code GET /api/v2/capabilities}, so
 * the data pod's refusals of them are the gate's doing too.
 */
@QuarkusTest
@TestProfile(AreaGatePathNormalizationControlTest.BothAreasWithProbe.class)
public class AreaGatePathNormalizationControlTest {

    public static class BothAreasWithProbe implements QuarkusTestProfile {
        @Override
        public Map<String, String> getConfigOverrides() {
            return Map.of(ApiAreas.SETTING, "core,data", AreaGateProbeResource.BUILD_PROPERTY, "true");
        }
    }

    @Test
    public void everySpellingReachesTheProbeWhenTheDataAreaIsServed() throws IOException {
        for (String target : AreaGatePathNormalizationTest.RESOLVED_TO_DATA) {
            AreaGatePathNormalizationTest.Raw r = AreaGatePathNormalizationTest.send(target);
            assertEquals(200, r.status(), target + ": " + r.body());
            assertEquals(AreaGateProbeResource.REACHED, r.body(), target);
            assertEquals("core,data", r.areasHeader(), target + ": the " + ApiAreas.HEADER + " header");
        }
    }

    @Test
    public void everyCoreSpellingReachesCapabilitiesWhenTheCoreAreaIsServed() throws IOException {
        for (String target : AreaGateDataPodPathNormalizationTest.RESOLVED_TO_CAPABILITIES) {
            AreaGatePathNormalizationTest.Raw r = AreaGatePathNormalizationTest.send(target);
            assertEquals(200, r.status(), target + ": " + r.body());
            assertTrue(r.body().contains("\"areas\""), target + ": " + r.body());
            assertEquals("core,data", r.areasHeader(), target + ": the " + ApiAreas.HEADER + " header");
        }
    }

    @Test
    public void theOtherSpellingsDoNotReachIt() throws IOException {
        for (String target : AreaGatePathNormalizationTest.NEVER_DATA) {
            assertNotEquals(AreaGateProbeResource.REACHED, AreaGatePathNormalizationTest.send(target).body(), target);
        }
    }
}
