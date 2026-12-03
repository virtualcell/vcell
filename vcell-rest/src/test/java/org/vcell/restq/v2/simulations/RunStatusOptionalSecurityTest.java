package org.vcell.restq.v2.simulations;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.Operation;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.parser.OpenAPIV3Parser;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * The public status reads (run-control design #2, #4, #5, #6) declare <b>optional</b> sign-in,
 * {@code security: [{openId: []}, {}]}, in the committed spec, and the generated Python client therefore sends the
 * caller's token on them. Without it the Python and Angular clients never send a token, and an owner polling their own
 * private simulation gets 404 (review of #2326, finding 1). The committed spec is checked against the code by CI
 * ({@code tools/validate-openapi-spec.sh}); this checks what the clients are generated from.
 */
@Tag("Fast")
public class RunStatusOptionalSecurityTest {

    static final Path SPEC = Path.of("../tools/openapi.yaml");
    static final Path PYTHON_CLIENT = Path.of("../python-restclient/vcell_client/api/simulations_api.py");

    @ParameterizedTest(name = "{0}")
    @CsvSource({
            "/api/v2/simulations/{simulationId}/runs/{runId}, get_simulation_run",
            "/api/v2/simulations/{simulationId}/run-status, get_simulation_run_status",
            "/api/v2/biomodels/{bioModelId}/simulation-run-statuses, list_bio_model_simulation_run_statuses",
            "/api/v2/mathmodels/{mathModelId}/simulation-run-statuses, list_math_model_simulation_run_statuses"})
    public void aPublicStatusReadDeclaresOptionalSignInAndTheClientSendsTheToken(String path, String pythonOperation) throws Exception {
        OpenAPI spec = new OpenAPIV3Parser().read(SPEC.toAbsolutePath().toString());
        Operation get = spec.getPaths().get(path).getGet();
        assertNotNull(get, path);
        List<SecurityRequirement> security = get.getSecurity();
        assertNotNull(security, path + " declares no security: generated clients would never send a token");
        assertEquals(2, security.size(), path + ": " + security);
        assertEquals(List.of(), security.get(0).get("openId"), path + ": the first alternative is openId");
        assertTrue(security.get(1).isEmpty(), path + ": the second alternative, {}, keeps anonymous calls allowed");

        String python = Files.readString(PYTHON_CLIENT);
        Matcher serializer = Pattern.compile("def _" + pythonOperation + "_serialize\\((?s:.*?)_auth_settings: List\\[str\\] = \\[(.*?)\\]",
                Pattern.DOTALL).matcher(python);
        assertTrue(serializer.find(), "no serializer for " + pythonOperation);
        assertTrue(serializer.group(1).contains("'openId'"), pythonOperation + " sends no token: " + serializer.group(1).trim());
    }

    /** Guards the parse: the spec has the paths this test names (a renamed path must not pass vacuously). */
    @org.junit.jupiter.api.Test
    public void theSpecHasTheStatusReads() {
        Map<String, ?> paths = new OpenAPIV3Parser().read(SPEC.toAbsolutePath().toString()).getPaths();
        assertTrue(paths.containsKey("/api/v2/simulations/{simulationId}/run-status"));
    }
}
