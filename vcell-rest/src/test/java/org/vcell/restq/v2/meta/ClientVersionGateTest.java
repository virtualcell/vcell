package org.vcell.restq.v2.meta;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.equalTo;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.Map;

import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.QuarkusTestProfile;
import io.quarkus.test.junit.TestProfile;
import io.restassured.response.ValidatableResponse;
import io.restassured.specification.RequestSpecification;
import jakarta.inject.Inject;
import org.eclipse.microprofile.metrics.Counter;
import org.eclipse.microprofile.metrics.MetricID;
import org.eclipse.microprofile.metrics.MetricRegistry;
import org.junit.jupiter.api.Test;
import org.vcell.api.dto.problem.Problem;
import org.vcell.api.dto.problem.ProblemType;

/**
 * The forced update of migration plan D-16 (decision C) on a site that sets its client versions: {@code GET
 * /api/v2/version} reports them, and a VCell desktop below the minimum gets {@code 426 client-too-old} on every other
 * {@code /api/v2} path. At and above the minimum, other clients, missing or unreadable versions, {@code /api/v2/version}
 * itself and {@code /api/v1} are not refused (each the negative control of the refusal). Validated against the spec.
 */
@QuarkusTest
@TestProfile(ClientVersionGateTest.MinimumSet.class)
public class ClientVersionGateTest {

    static final String MINIMUM = "Rel_Version_8.3.7_build_05";
    static final String RECOMMENDED = "8.3.7.07";
    static final String CURRENT = "8.3.7.09";
    static final String DOWNLOAD = "https://vcell.example.org/download";
    static final String V2 = "/api/v2/capabilities";

    public static class MinimumSet implements QuarkusTestProfile {
        @Override
        public Map<String, String> getConfigOverrides() {
            return Map.of(ClientVersionSettings.MINIMUM, MINIMUM, ClientVersionSettings.MINIMUM_RECOMMENDED, RECOMMENDED,
                    ClientVersionSettings.CURRENT, CURRENT,
                    ClientVersionSettings.DOWNLOAD_URL, DOWNLOAD);
        }
    }

    @Inject
    MetricRegistry metrics;

    private static RequestSpecification client(String name, String version) {
        RequestSpecification spec = given().filter(VersionResourceTest.MATCHES_THE_SPEC);
        if (name != null) {
            spec = spec.header("VCell-Client", name);
        }
        if (version != null) {
            spec = spec.header("VCell-Client-Version", version);
        }
        return spec;
    }

    private long refused() {
        Counter c = metrics.getCounter(new MetricID(ClientVersionGate.REFUSED_METRIC));
        return c == null ? 0 : c.getCount();
    }

    private static void assertTooOld(ValidatableResponse response, String path) {
        response.statusCode(426).contentType(Problem.MEDIA_TYPE)
                .body("type", equalTo(ProblemType.CLIENT_TOO_OLD.type()))
                .body("title", equalTo(ProblemType.CLIENT_TOO_OLD.title()))
                .body("status", equalTo(426))
                .body("detail", equalTo("This version of VCell is no longer supported. Please download the current "
                        + "version from " + DOWNLOAD + "."))
                .body("instance", equalTo(path));
    }

    @Test
    public void theVersionEndpointReportsTheSettings() {
        client(null, null).get(VersionResource.PATH).then().statusCode(200)
                .body("serverVersion", equalTo("8.0.0"))
                .body("minimumClientVersion", equalTo(MINIMUM))
                .body("minimumRecommendedClientVersion", equalTo(RECOMMENDED))
                .body("currentClientVersion", equalTo(CURRENT))
                .body("downloadUrl", equalTo(DOWNLOAD));
    }

    @Test
    public void aDesktopBelowTheMinimumIsRefused() {
        long before = refused();
        assertTooOld(client("vcell-desktop", "Rel_Version_8.3.7_build_04").get(V2).then(), V2);
        assertTooOld(client("vcell-desktop", "Alpha_Version_8.2.9_build_99").get(V2).then(), V2);
        assertTooOld(client("vcell-desktop", "8.3.6.10").get(V2).then(), V2);
        assertEquals(before + 3, refused());
    }

    @Test
    public void anyV2PathIsRefusedEvenOneThatDoesNotExist() {
        assertTooOld(client("vcell-desktop", "Rel_Version_8.3.7_build_04").get("/api/v2/announcement").then(), "/api/v2/announcement");
        // before routing: the desktop is told to update, not that a path is missing
        given().header("VCell-Client", "vcell-desktop").header("VCell-Client-Version", "Rel_Version_8.3.7_build_04")
                .get("/api/v2/no-such-path").then().statusCode(426);
    }

    @Test
    public void aDesktopAtOrAboveTheMinimumIsNotRefused() {
        long before = refused();
        client("vcell-desktop", MINIMUM).get(V2).then().statusCode(200);
        client("vcell-desktop", "Rel_Version_8.3.7_build_06").get(V2).then().statusCode(200);
        client("vcell-desktop", "Alpha_Version_8.4.0_build_01").get(V2).then().statusCode(200);
        assertEquals(before, refused());
    }

    @Test
    public void otherClientsAreNotRefused() {
        client("pyvcell", "Rel_Version_8.3.7_build_04").get(V2).then().statusCode(200);
        client("vcell-cli", "Rel_Version_1.0.0_build_01").get(V2).then().statusCode(200);
        client("vcell-desktop-ish", "Rel_Version_1.0.0_build_01").get(V2).then().statusCode(200);
    }

    @Test
    public void missingOrUnreadableVersionsAreNotRefused() {
        client(null, null).get(V2).then().statusCode(200);
        client(null, "Rel_Version_1.0.0_build_01").get(V2).then().statusCode(200);
        client("vcell-desktop", null).get(V2).then().statusCode(200);
        client("vcell-desktop", "unknown").get(V2).then().statusCode(200);
        client("vcell-desktop", "not a version").get(V2).then().statusCode(200);
        client("vcell-desktop", "Rel_Version_8.3_build_01").get(V2).then().statusCode(200);
        client("vcell-desktop", "8.3.7").get(V2).then().statusCode(200);
    }

    @Test
    public void theVersionEndpointIsExempt() {
        client("vcell-desktop", "Rel_Version_1.0.0_build_01").get(VersionResource.PATH).then().statusCode(200)
                .body("minimumClientVersion", equalTo(MINIMUM));
    }

    @Test
    public void v1IsNotGated() {
        given().header("VCell-Client", "vcell-desktop").header("VCell-Client-Version", "Rel_Version_1.0.0_build_01")
                .get("/api/v1/helloworld").then().statusCode(200);
    }
}
