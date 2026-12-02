package org.vcell.api.server;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.vcell.api.dto.meta.VersionInfo;
import org.vcell.api.server.ClientVersionCheck.Outcome;

/** The desktop's decision at connect from {@code GET /api/v2/version} (migration plan D-16, decision C; decision B). */
@Tag("Fast")
public class ClientVersionCheckTest {

    static final String SERVER = "Rel_Version_8.3.7_build_07";
    static final String URL = "https://vcell.org";

    private static VersionInfo info(String server, String minimum, String current) {
        return new VersionInfo(server, minimum, current, URL);
    }

    @Test
    public void belowTheMinimumMustUpdate() {
        assertEquals(Outcome.MUST_UPDATE, ClientVersionCheck.evaluate("Rel_Version_8.3.7_build_04",
                info(SERVER, "Rel_Version_8.3.7_build_05", SERVER)));
        assertEquals(Outcome.MUST_UPDATE, ClientVersionCheck.evaluate("Alpha_Version_8.2.0_build_01",
                info(SERVER, "8.3.0.01", SERVER)));
        // negative control: at the minimum, the same desktop only gets the notice
        assertEquals(Outcome.UPDATE_AVAILABLE, ClientVersionCheck.evaluate("Rel_Version_8.3.6_build_05",
                info(SERVER, "Rel_Version_8.3.6_build_05", SERVER)));
    }

    @Test
    public void anOlderServerIsRefused() {
        // decision B: a lower MAJOR.MINOR.PATCH
        assertEquals(Outcome.SERVER_TOO_OLD, ClientVersionCheck.evaluate("Rel_Version_8.3.8_build_01", info(SERVER, null, SERVER)));
        assertEquals(Outcome.SERVER_TOO_OLD, ClientVersionCheck.evaluate("Rel_Version_9.0.0_build_01", info(SERVER, null, SERVER)));
        // negative controls: an older BUILD of the same release, and the same version
        assertEquals(Outcome.CONNECT, ClientVersionCheck.evaluate("Rel_Version_8.3.7_build_09", info(SERVER, null, SERVER)));
        assertEquals(Outcome.CONNECT, ClientVersionCheck.evaluate(SERVER, info(SERVER, null, SERVER)));
    }

    @Test
    public void betweenTheMinimumAndTheCurrentIsTheNotice() {
        assertEquals(Outcome.UPDATE_AVAILABLE, ClientVersionCheck.evaluate("Rel_Version_8.3.6_build_02",
                info(SERVER, "Rel_Version_8.3.5_build_01", SERVER)));
        // the site's current version, not the server's, decides
        assertEquals(Outcome.UPDATE_AVAILABLE, ClientVersionCheck.evaluate(SERVER, info(SERVER, null, "Rel_Version_8.3.8_build_01")));
        // as the notice always was: BUILD alone is no notice
        assertEquals(Outcome.CONNECT, ClientVersionCheck.evaluate("Rel_Version_8.3.7_build_01", info(SERVER, null, SERVER)));
    }

    @Test
    public void whatCannotBeReadNeverBlocks() {
        assertEquals(Outcome.CONNECT, ClientVersionCheck.evaluate(null, info(SERVER, "Rel_Version_9.0.0_build_01", SERVER)));
        assertEquals(Outcome.CONNECT, ClientVersionCheck.evaluate("unknown", info(SERVER, "Rel_Version_9.0.0_build_01", SERVER)));
        assertEquals(Outcome.CONNECT, ClientVersionCheck.evaluate("Rel_Version_9.0.0_build_01", info(null, null, null)));
        assertEquals(Outcome.CONNECT, ClientVersionCheck.evaluate("Rel_Version_9.0.0_build_01", info("8.0.0", null, "8.0.0")));
        assertEquals(Outcome.CONNECT, ClientVersionCheck.evaluate("Rel_Version_8.3.7_build_07", null));
    }
}
