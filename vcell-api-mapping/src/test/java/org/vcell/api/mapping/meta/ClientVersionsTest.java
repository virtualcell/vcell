package org.vcell.api.mapping.meta;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;
import java.util.Optional;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.vcell.api.mapping.meta.ClientVersions.Version;

/** The version comparison of migration plan D-16, decision C (both the 426 filter and the desktop check use it). */
@Tag("Fast")
public class ClientVersionsTest {

    @Test
    public void vcellVersionStringsAreParsedWithTheirFourParts() {
        assertEquals(Optional.of(new Version(8, 3, 7, 7)), ClientVersions.parse("Rel_Version_8.3.7_build_07"));
        assertEquals(Optional.of(new Version(8, 3, 7, 7)), ClientVersions.parse("Alpha_Version_8.3.7_build_07"));
        assertEquals(Optional.of(new Version(8, 3, 7, 7)), ClientVersions.parse(" 8.3.7.07 "));
        assertEquals(Optional.of(new Version(10, 0, 12, 101)), ClientVersions.parse("Rel_Version_10.0.12_build_101"));
    }

    @Test
    public void theDottedFormReadsAsAVcellVersionString() {
        assertEquals("Rel_Version_8.3.7_build_07", ClientVersions.softwareVersionString(" 8.3.7.07 "));
        assertEquals("Alpha_Version_8.3.7_build_07", ClientVersions.softwareVersionString("Alpha_Version_8.3.7_build_07"));
        assertEquals("garbage", ClientVersions.softwareVersionString("garbage"));
        assertEquals(null, ClientVersions.softwareVersionString(null));
    }

    @Test
    public void unreadableVersionsAreNotKnown() {
        for (String bad : Arrays.asList(null, "", "  ", "unknown", "8.0.0", "8.3.7", "8.3.7.x", "8.3.7.07.1",
                "Rel_Version_8.3_build_07", "Rel_Version_8.3.7_build_devel", "Alpha_Version_devel_build_1",
                "Rel_Version_8.3.7", "Rel_8.3.7_build_07", "SOFTWARE-VERSION-NOT-SET", "Rel_Version_8.3.7.1_build_07",
                "Rel_Version_8.3.7_build_" + "9".repeat(80))) {
            assertFalse(ClientVersions.isKnown(bad), String.valueOf(bad));
        }
    }

    @Test
    public void belowComparesAllFourParts() {
        String min = "Rel_Version_8.3.7_build_05";
        assertTrue(ClientVersions.isBelow("Alpha_Version_8.3.7_build_04", min));
        assertTrue(ClientVersions.isBelow("Rel_Version_8.3.6_build_99", min));
        assertTrue(ClientVersions.isBelow("Rel_Version_8.2.9_build_99", min));
        assertTrue(ClientVersions.isBelow("Rel_Version_7.9.9_build_99", min));
        // negative controls: at and above the minimum
        assertFalse(ClientVersions.isBelow("Rel_Version_8.3.7_build_05", min));
        assertFalse(ClientVersions.isBelow("Rel_Version_8.3.7_build_06", min));
        assertFalse(ClientVersions.isBelow("Rel_Version_8.3.8_build_01", min));
        assertFalse(ClientVersions.isBelow("Rel_Version_9.0.0_build_01", min));
    }

    @Test
    public void numbersCompareAsNumbersNotText() {
        assertTrue(ClientVersions.isBelow("Rel_Version_8.3.9_build_01", "Rel_Version_8.3.10_build_01"));
        assertTrue(ClientVersions.isBelow("Rel_Version_8.3.7_build_9", "Rel_Version_8.3.7_build_10"));
        assertFalse(ClientVersions.isBelow("Rel_Version_8.3.7_build_10", "Rel_Version_8.3.7_build_9"));
    }

    @Test
    public void anUnknownVersionIsNeverBelowAndNoMinimumRefusesNobody() {
        assertFalse(ClientVersions.isBelow("unknown", "Rel_Version_8.3.7_build_05"));
        assertFalse(ClientVersions.isBelow(null, "Rel_Version_8.3.7_build_05"));
        assertFalse(ClientVersions.isBelow("garbage", "Rel_Version_8.3.7_build_05"));
        assertFalse(ClientVersions.isBelow("Rel_Version_1.0.0_build_01", null));
        assertFalse(ClientVersions.isBelow("Rel_Version_1.0.0_build_01", "not a version"));
    }

    @Test
    public void olderReleaseIgnoresTheBuild() {
        assertTrue(ClientVersions.isOlderRelease("Rel_Version_8.3.6_build_99", "Rel_Version_8.3.7_build_01"));
        assertTrue(ClientVersions.isOlderRelease("Rel_Version_8.2.9_build_01", "Rel_Version_8.3.0_build_01"));
        // negative controls: the same release with an older build, or a newer release
        assertFalse(ClientVersions.isOlderRelease("Rel_Version_8.3.7_build_01", "Rel_Version_8.3.7_build_09"));
        assertFalse(ClientVersions.isOlderRelease("Rel_Version_8.3.8_build_01", "Rel_Version_8.3.7_build_09"));
        assertFalse(ClientVersions.isOlderRelease("unknown", "Rel_Version_8.3.7_build_09"));
        assertFalse(ClientVersions.isOlderRelease("Rel_Version_8.3.6_build_01", null));
    }
}
