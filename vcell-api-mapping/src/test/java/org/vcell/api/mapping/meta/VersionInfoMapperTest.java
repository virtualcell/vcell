package org.vcell.api.mapping.meta;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.vcell.api.dto.meta.VersionInfo;

/** DB-free tests for {@link VersionInfoMapper} (docs/api-style-guide.md §2.1 rule 4). */
@Tag("Fast")
public class VersionInfoMapperTest {

    static final String SERVER = "Rel_Version_8.3.7_build_07";

    @Test
    public void settingsAreReportedAsConfigured() {
        assertEquals(new VersionInfo(SERVER, "Rel_Version_8.3.7_build_01", "Rel_Version_8.3.7_build_03", "Rel_Version_8.3.7_build_06", "https://example.org/dl"),
                VersionInfoMapper.toDto(SERVER, " Rel_Version_8.3.7_build_01 ", " Rel_Version_8.3.7_build_03 ", "Rel_Version_8.3.7_build_06", "https://example.org/dl"));
        // the dotted form is accepted as it is written
        assertEquals("8.3.7.01", VersionInfoMapper.toDto(SERVER, "8.3.7.01", null, null, null).minimumClientVersion());
    }

    @Test
    public void unsetMeansNoMinimumTheServersVersionAsCurrentAndVcellOrg() {
        assertEquals(new VersionInfo(SERVER, null, null, SERVER, "https://vcell.org"), VersionInfoMapper.toDto(SERVER, null, null, null, null));
        assertEquals(new VersionInfo(SERVER, null, null, SERVER, "https://vcell.org"), VersionInfoMapper.toDto(SERVER, " ", " ", "", "  "));
    }

    @Test
    public void aMistypedSettingRefusesNobody() {
        VersionInfo v = VersionInfoMapper.toDto(SERVER, "8.3.7", "newest", "latest", null);
        assertEquals(null, v.minimumClientVersion());
        assertEquals(null, v.minimumRecommendedClientVersion());
        assertEquals(SERVER, v.currentClientVersion());
    }

    @Test
    public void noServerVersionIsNull() {
        assertEquals(new VersionInfo(null, null, null, null, "https://vcell.org"), VersionInfoMapper.toDto(null, null, null, null, null));
        assertEquals(new VersionInfo(null, null, null, null, "https://vcell.org"), VersionInfoMapper.toDto("  ", null, null, null, null));
    }

    @Test
    public void theRecommendedVersionIsNeverAboveTheCurrentOne() {
        assertEquals("8.3.7.06", VersionInfoMapper.toDto(SERVER, null, "8.3.8.01", "8.3.7.06", null).minimumRecommendedClientVersion());
        assertEquals(SERVER, VersionInfoMapper.toDto(SERVER, null, "9.0.0.01", null, null).minimumRecommendedClientVersion());
        assertEquals("8.3.7.06", VersionInfoMapper.toDto(SERVER, null, "8.3.7.06", null, null).minimumRecommendedClientVersion());
    }
}
