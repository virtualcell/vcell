package org.vcell.restq.v2;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/** DB-free tests of the {@code vcell.api.areas} setting and the path-to-area rule (design §3.2). */
@Tag("Fast")
public class ApiAreasTest {

    @Test
    public void theSettingIsTrimmedLowerCasedSortedAndDeduplicated() {
        assertEquals(List.of("core", "data"), ApiAreas.parse(List.of(" data", "CORE ", "data")));
        assertEquals(List.of("core"), ApiAreas.parse(List.of("core")));
        assertEquals(List.of("data"), ApiAreas.parse(List.of("data")));
        assertEquals("core,data", new ApiAreas(List.of("data", "core")).headerValue());
    }

    @Test
    public void anUnknownAreaFailsStartup() {
        IllegalStateException e = assertThrows(IllegalStateException.class, () -> ApiAreas.parse(List.of("core", "dataserver")));
        assertTrue(e.getMessage().contains("dataserver"), e.getMessage());
    }

    @Test
    public void anEmptySetFailsStartup() {
        assertThrows(IllegalStateException.class, () -> ApiAreas.parse(List.of()));
        assertThrows(IllegalStateException.class, () -> ApiAreas.parse(Arrays.asList(" ", null)));
        assertThrows(IllegalStateException.class, () -> ApiAreas.parse(null));
    }

    @Test
    public void dataIsEveryPathUnderApiV2DataAndCoreEveryOtherV2Path() {
        assertEquals("data", ApiAreas.areaOf("/api/v2/data"));
        assertEquals("data", ApiAreas.areaOf("/api/v2/data/"));
        assertEquals("data", ApiAreas.areaOf("/api/v2/data/simulations/1/jobs/0/info"));
        assertEquals("core", ApiAreas.areaOf("/api/v2/database"));       // a segment, not a string prefix
        assertEquals("core", ApiAreas.areaOf("/api/v2/simulations/1/runs"));
        assertEquals("core", ApiAreas.areaOf("/api/v2/capabilities"));
        assertEquals("core", ApiAreas.areaOf("/api/v2"));
        assertEquals("core", ApiAreas.areaOf("/api/v2/"));
    }

    @Test
    public void v1AndV0PathsBelongToNoArea() {
        assertNull(ApiAreas.areaOf("/api/v1/data"));
        assertNull(ApiAreas.areaOf("/api/v0/simdata/1"));
        assertNull(ApiAreas.areaOf("/api/v2x/data"));
        assertNull(ApiAreas.areaOf("/q/health/ready"));
        assertNull(ApiAreas.areaOf(null));
    }

    @Test
    public void theHeaderIgnoresMatrixParametersAsTheRouterDoes() {
        assertEquals("/api/v2/data/x", ApiAreaHeader.withoutMatrixParameters("/api;a/v2;b=1;c/data/x;d"));
        assertEquals("/api/v2/", ApiAreaHeader.withoutMatrixParameters("/api/v2;x/"));
        assertEquals("/api/v2/capabilities", ApiAreaHeader.withoutMatrixParameters("/api/v2/capabilities"));
        assertNull(ApiAreaHeader.withoutMatrixParameters(null));
    }

    @Test
    public void loggedPathsArePrintableAndCapped() {
        assertEquals("/api/v2/data/a?b", ApiAreaGate.printable("/api/v2/data/a\nb"));
        String longPath = "/api/v2/data/" + "x".repeat(500);
        String logged = ApiAreaGate.printable(longPath);
        assertEquals(ApiAreaGate.MAX_LOGGED_PATH + 3, logged.length());
        assertTrue(logged.endsWith("..."));
    }

    @Test
    public void theSiteAreasDefaultToThePodsOwn() {
        assertEquals(List.of("core"), new ApiAreas(List.of("core")).siteAreas());
        assertEquals(List.of("core", "data"), new ApiAreas(List.of("data", "core")).siteAreas());
        assertEquals(List.of("core"), new ApiAreas(List.of("core"), Optional.of(List.of(" "))).siteAreas());
    }

    @Test
    public void aCorePodOfASplitSiteReportsBothAreasButServesOnlyCore() {
        ApiAreas areas = new ApiAreas(List.of("core"), Optional.of(List.of("data", " CORE")));
        assertEquals(List.of("core", "data"), areas.siteAreas());
        assertEquals(List.of("core"), areas.served());
        assertEquals("core", areas.headerValue());
    }

    @Test
    public void theSiteAreasMustIncludeThePodsAndBeKnown() {
        IllegalStateException e = assertThrows(IllegalStateException.class,
                () -> new ApiAreas(List.of("core", "data"), Optional.of(List.of("core"))));
        assertTrue(e.getMessage().contains(ApiAreas.SITE_SETTING), e.getMessage());
        e = assertThrows(IllegalStateException.class,
                () -> new ApiAreas(List.of("core"), Optional.of(List.of("core", "dataserver"))));
        assertTrue(e.getMessage().contains(ApiAreas.SITE_SETTING) && e.getMessage().contains("dataserver"), e.getMessage());
    }
}
