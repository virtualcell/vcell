package org.vcell.restq.v2.meta;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Optional;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/** The 426 filter's decision and the settings it reads, without a server (migration plan D-16, decision C). */
@Tag("Fast")
public class ClientVersionGateUnitTest {

    static final String MIN = "Rel_Version_8.3.7_build_05";

    @Test
    public void onlyADesktopWithAKnownVersionBelowTheMinimumIsRefused() {
        assertTrue(ClientVersionGate.isRefused("vcell-desktop", "Rel_Version_8.3.7_build_04", MIN));
        assertTrue(ClientVersionGate.isRefused(" vcell-desktop ", "8.3.7.4", MIN));
        // negative controls
        assertFalse(ClientVersionGate.isRefused("vcell-desktop", MIN, MIN));
        assertFalse(ClientVersionGate.isRefused("vcell-desktop", "Rel_Version_8.3.8_build_01", MIN));
        assertFalse(ClientVersionGate.isRefused("pyvcell", "Rel_Version_8.3.7_build_04", MIN));
        assertFalse(ClientVersionGate.isRefused("VCELL-DESKTOP", "Rel_Version_8.3.7_build_04", MIN));
        assertFalse(ClientVersionGate.isRefused(null, "Rel_Version_8.3.7_build_04", MIN));
        assertFalse(ClientVersionGate.isRefused("vcell-desktop", null, MIN));
        assertFalse(ClientVersionGate.isRefused("vcell-desktop", "unknown", MIN));
        assertFalse(ClientVersionGate.isRefused("vcell-desktop", "Rel_Version_8.3.7_build_04", null));
    }

    @Test
    public void onlyTheVersionEndpointIsExempt() {
        assertTrue(ClientVersionGate.isExempt("/api/v2/version"));
        assertTrue(ClientVersionGate.isExempt("/api/v2/version/"));
        assertFalse(ClientVersionGate.isExempt("/api/v2/versions"));
        assertFalse(ClientVersionGate.isExempt("/api/v2/version/x"));
        assertFalse(ClientVersionGate.isExempt("/api/v2/capabilities"));
    }

    @Test
    public void theDetailNamesTheDownload() {
        assertEquals("This version of VCell is no longer supported. Please download the current version from "
                + "https://vcell.org.", ClientVersionGate.detail("https://vcell.org"));
    }

    @Test
    public void mistypedSettingsAreIgnoredNotEnforced() {
        ClientVersionSettings s = new ClientVersionSettings(Optional.of("Rel_Version_8.3.7_build_07"),
                Optional.of("8.3.7"), Optional.of("newest"), Optional.of("latest"), Optional.empty());
        assertNull(s.minimumClientVersion());
        assertNull(s.versionInfo().minimumRecommendedClientVersion());
        assertEquals("Rel_Version_8.3.7_build_07", s.versionInfo().currentClientVersion());
        assertEquals("https://vcell.org", s.downloadUrl());
    }
}
