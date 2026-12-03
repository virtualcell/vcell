package org.vcell.restq.v2.data;

import static io.restassured.RestAssured.given;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import cbit.vcell.math.InsideVariable;
import cbit.vcell.math.OutsideVariable;
import cbit.vcell.modeldb.DatabaseServerImpl;
import cbit.vcell.mongodb.VCMongoMessage;
import cbit.vcell.resource.PropertyLoader;
import cbit.vcell.server.SimulationJobStatus.SchedulerStatus;
import cbit.vcell.simdata.DataIdentifier;
import cbit.vcell.solver.AnnotatedFunction;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.keycloak.client.KeycloakTestClient;
import jakarta.inject.Inject;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.vcell.api.dto.data.DatasetInfo;
import org.vcell.api.mapping.data.DatasetInfoMapper;
import org.vcell.restq.TestEndpointUtils;
import org.vcell.restq.TestEndpointUtils.TestOIDCUsers;
import org.vcell.restq.config.CDIVCellConfigProvider;
import org.vcell.restq.db.AgroalConnectionFactory;
import org.vcell.restq.v2.simulations.SimulationJobRows;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.User;

/**
 * Equivalence with RPC (docs/api-v2-dataset-metadata-design.md §6.2; style §3.2.6): for each fixture of #2343's
 * characterization, {@code info} mapped back by the desktop's mapper ({@code DatasetInfoMapper}) gives what the legacy
 * data service answered, as recorded by {@code DataServerAnswers} in
 * {@code vcell-core/src/test/resources/cbit/vcell/simdata/answers/} (section "empty OutputContext, fresh cache"):
 * <ul>
 *   <li>D2 and D24: the times, bit for bit ({@link Double#toString} parses back to the same bits);</li>
 *   <li>D1: the same identifiers in the same order (name, display name, type, domain, function flag);</li>
 *   <li>D3: the same functions (name, infix expression, domain, type, category, error), in any order, with step 4's one
 *       known difference: a function D3 stores with type {@code Unknown} carries D1's resolved type (§8 step 4, "a
 *       function's kind is D1's type"); D3's {@code _INSIDE}/{@code _OUTSIDE} names, which D1 drops, are not listed;</li>
 *   <li>D14: equal;</li>
 *   <li>D19, on the non-spatial fixtures: {@code varNames} are {@code info}'s non-function names, after the time
 *       column {@code t} ({@link #d19VarNamesAreInfosNonFunctionNames}).</li>
 * </ul>
 * One fixture goes through the endpoint over HTTP (the finite volume one, whose simulation the test database can hold
 * under its real key); every fixture, that one included, also goes through {@link SimulationDataStore#datasetInfo} and a
 * JSON round trip with the application's {@code ObjectMapper}, the same serialization the endpoint uses. The FEniCSx
 * bundle is left out: what {@code info} says about bundles is open question Q-2 (D1/D2 fail on it today).
 */
@QuarkusTest
public class DatasetInfoEquivalenceTest {

    /** The recordings of #2343 (DataServerAnswersTest), read from vcell-core's sources. */
    static final Path RECORDINGS = Path.of("../vcell-core/src/test/resources/cbit/vcell/simdata/answers");

    /** DataServerAnswers.OWNER: the user directory the fixtures are installed under. */
    static final User OWNER = new User("schaff", new KeyValue("17"));

    /** A fixture of DataServerAnswers.fixtures(): its files, relative to vcell-rest. */
    record Fixture(String name, Path files, String simKey, int jobCount) {
        @Override
        public String toString() {
            return name;
        }
    }

    static List<Fixture> fixtures() {
        Path core = Path.of("../vcell-core/src/test/resources");
        Path client = Path.of("../vcell-client/src/test/resources/org/vcell/client/viz");
        return List.of(
                new Fixture("fv_597714292", core.resolve("simdata/n5/ezequiel23"), "597714292", 1),
                new Fixture("fv_membrane_956955326", core.resolve("simdata/MembraneFrap3D"), "956955326", 1),
                new Fixture("fv_particles_1000", client.resolve("fv"), "1000", 1),
                new Fixture("chombo_104116603", core.resolve("org/vcell/vis/chombo"), "104116603", 1),
                new Fixture("mb_1737498523", client.resolve("mb"), "1737498523", 1),
                new Fixture("scan_284673710", core.resolve("cbit/vcell/simdata"), "284673710", 3),
                new Fixture("nfsim_274642453", core.resolve("cbit/vcell/simdata/nfsim"), "274642453", 1),
                new Fixture("langevin_batch_303404574", core.resolve("cbit/vcell/simdata/langevin/batch"), "303404574", 1));
    }

    static Stream<Arguments> jobs() {
        List<Arguments> jobs = new ArrayList<>();
        for (Fixture f : fixtures()) {
            for (int job = 0; job < f.jobCount(); job++) {
                jobs.add(Arguments.of(f.name(), job));   // a name: Quarkus copies arguments with XStream, which cannot build records
            }
        }
        return jobs.stream();
    }

    @ConfigProperty(name = "quarkus.http.test-port")
    Integer testPort;

    @Inject
    SimulationDataStore store;

    @Inject
    ObjectMapper objectMapper;

    @Inject
    AgroalConnectionFactory agroalConnectionFactory;

    final KeycloakTestClient keycloakClient = new KeycloakTestClient();

    private static boolean previousMongoEnabled;
    private DatasetStorage previousStorage;

    @BeforeAll
    public static void setupConfig() {
        PropertyLoader.setConfigProvider(new CDIVCellConfigProvider());
        previousMongoEnabled = VCMongoMessage.enabled;
        VCMongoMessage.enabled = false;
    }

    @AfterAll
    public static void restoreConfig() {
        VCMongoMessage.enabled = previousMongoEnabled;
    }

    @BeforeEach
    public void setup() throws Exception {
        store.clearCachesForTesting();
        previousStorage = store.setStorageForTesting(null);
        cleanupData();
    }

    @AfterEach
    public void cleanup() throws Exception {
        store.setStorageForTesting(previousStorage);
        store.clearCachesForTesting();
        cleanupData();
    }

    private void cleanupData() throws Exception {
        TestEndpointUtils.removeAllMappings(agroalConnectionFactory);
        TestEndpointUtils.clearAllBioModelEntries(agroalConnectionFactory);
    }

    // ------------------------------------------------------------------ the tests

    @ParameterizedTest(name = "{0} job {1}")
    @MethodSource("jobs")
    public void infoMappedBackEqualsTheRecordedRpcAnswers(String name, int job, @TempDir Path root) throws Exception {
        Fixture fixture = fixtures().stream().filter(f -> f.name().equals(name)).findFirst().orElseThrow();
        install(fixture, root);
        store.setStorageForTesting(new SimulationStorage(root.toFile(), null, 500_000));
        KeyValue key = new KeyValue(fixture.simKey());
        ResolvedDataset dataset = new ResolvedDataset(key, job, key, OWNER, 16, true);
        DatasetInfo info = objectMapper.readValue(objectMapper.writeValueAsString(store.datasetInfo(dataset)), DatasetInfo.class);
        assertEquivalent(recording(fixture, job), info, fixture + " job " + job);
    }

    @Test
    public void theEndpointsAnswerOverHttpEqualsTheRecordedRpcAnswers() throws Exception {
        DatabaseServerImpl db = new DatabaseServerImpl(agroalConnectionFactory, agroalConnectionFactory.getKeyFactory());
        TestEndpointUtils.insertAdminsSimulation(db, agroalConnectionFactory);   // simulation 597714292, Administrator's
        new SimulationJobRows(agroalConnectionFactory).insert(TestEndpointUtils.administratorUser, new KeyValue("597714292"),
                0, 16, SimulationJobRows.DAY1, SchedulerStatus.COMPLETED, "TEST2", "nodeA", true);
        Path simdata = Path.of(DatasetInfoEquivalenceTest.class.getResource("/simdata").toURI());   // the same files
        store.setStorageForTesting(new SimulationStorage(simdata.toFile(), null, 500_000));
        TestEndpointUtils.mapApiClientToAdmin(TestEndpointUtils.createAuthenticatedAPIClient(keycloakClient, testPort, TestOIDCUsers.alice));

        String json = given().filter(DatasetInfoResourceTest.RESPONSES_MATCH_THE_SPEC)
                .auth().oauth2(keycloakClient.getAccessToken(TestOIDCUsers.alice.name()))
                .get(DatasetInfoResourceTest.info("597714292", 0)).then().statusCode(200).extract().asString();
        Fixture fv = fixtures().get(0);
        assertEquivalent(recording(fv, 0), objectMapper.readValue(json, DatasetInfo.class), "over HTTP");
    }

    /** The non-spatial fixtures: an ODE parameter scan, NFSim and a Langevin batch. Their D19 reads the non-spatial data block. */
    static final List<String> NON_SPATIAL = List.of("scan_284673710", "nfsim_274642453", "langevin_batch_303404574");

    static Stream<Arguments> nonSpatialJobs() {
        return jobs().filter(a -> NON_SPATIAL.contains((String) a.get()[0]));
    }

    /**
     * D19 (design §6.2): on the non-spatial fixtures, the recorded {@code getDataSetMetadata} {@code varNames} are
     * {@code info}'s variables that are not functions, in the same order, after the data block's time column
     * {@code t}, which {@code info} gives as {@code times} rather than as a variable.
     */
    @ParameterizedTest(name = "{0} job {1}")
    @MethodSource("nonSpatialJobs")
    public void d19VarNamesAreInfosNonFunctionNames(String name, int job, @TempDir Path root) throws Exception {
        Fixture fixture = fixtures().stream().filter(f -> f.name().equals(name)).findFirst().orElseThrow();
        install(fixture, root);
        store.setStorageForTesting(new SimulationStorage(root.toFile(), null, 500_000));
        KeyValue key = new KeyValue(fixture.simKey());
        DatasetInfo info = objectMapper.readValue(objectMapper.writeValueAsString(
                store.datasetInfo(new ResolvedDataset(key, job, key, OWNER, 16, true))), DatasetInfo.class);
        List<String> d19 = recording(fixture, job).get("D19 getDataSetMetadata");
        assertNotNull(d19, fixture + ": no D19");
        assertFalse(d19.get(0).startsWith("!"), fixture + ": RPC failed D19: " + d19.get(0));
        List<String> varNames = d19.subList(1, d19.size());
        assertEquals(d19.get(0), varNames.size() + " varNames", fixture + ": D19 count line");
        List<String> expected = new ArrayList<>();
        expected.add("t");
        info.variables().stream().filter(v -> !v.function()).map(v -> v.name()).forEach(expected::add);
        assertTrue(varNames.size() > 1, fixture + ": D19 names more than the time column");
        assertEquals(expected, varNames, fixture + " job " + job + ": D19");
    }

    /** The D3 allowance accepts D1's type for a function D3 stores as Unknown, and nothing else. */
    @Test
    public void theOnlyToleratedD3DifferenceIsAnUnknownTypeResolvedByD1() {
        Map<String, String> d1Types = Map.of("f", "Volume");
        assertEquals("f | x | Cyt | Volume | PREDEFINED | ", expectedD3("f | x | Cyt | Unknown | PREDEFINED | ", d1Types));
        assertEquals("f | x | Cyt | Membrane | PREDEFINED | ", expectedD3("f | x | Cyt | Membrane | PREDEFINED | ", d1Types));
        assertEquals("g | x | Cyt | Unknown | PREDEFINED | ", expectedD3("g | x | Cyt | Unknown | PREDEFINED | ", d1Types),
                "a function D1 does not list keeps its type");
    }

    @Test
    public void everyRecordingButTheFenicsBundleIsCompared() throws IOException {
        List<String> compared = jobs().map(a -> a.get()[0] + "_job" + a.get()[1] + ".txt").sorted().toList();
        List<String> recorded;
        try (Stream<Path> files = Files.list(RECORDINGS)) {
            recorded = files.map(p -> p.getFileName().toString()).filter(n -> !n.startsWith("fenicsx_")).sorted().toList();
        }
        assertEquals(recorded, compared);
    }

    // ------------------------------------------------------------------ comparison

    private static void assertEquivalent(Map<String, List<String>> rpc, DatasetInfo info, String what) throws Exception {
        // D2 and D24, bit for bit
        assertEquals(rpc.get("D2 getDataSetTimes (first call)"), times(DatasetInfoMapper.toTimes(info)), what + ": D2");
        assertEquals(rpc.get("D24 getVtuTimes"), times(DatasetInfoMapper.toTimes(info)), what + ": D24");
        // D1, in order
        List<String> d1 = rpc.get("D1 getDataIdentifiers");
        assertEquals(d1, identifiers(DatasetInfoMapper.toDataIdentifiers(info)), what + ": D1");
        // D3, as a set, with step 4's allowance
        Map<String, String> d1Types = new HashMap<>();
        for (String line : d1.subList(1, d1.size())) {
            String[] f = line.split(" \\| ", -1);
            d1Types.put(f[0], f[2]);
        }
        List<String> d3 = rpc.get("D3 getFunctions");
        List<String> expected = new ArrayList<>();
        for (String line : d3.subList(1, d3.size())) {
            String name = line.substring(0, line.indexOf(" | "));
            if (!name.endsWith(InsideVariable.INSIDE_VARIABLE_SUFFIX) && !name.endsWith(OutsideVariable.OUTSIDE_VARIABLE_SUFFIX)) {
                expected.add(expectedD3(line, d1Types));
            }
        }
        List<String> actual = functions(DatasetInfoMapper.toFunctions(info));
        assertEquals(expected.stream().sorted().toList(), actual.subList(1, actual.size()).stream().sorted().toList(), what + ": D3");
        // D14
        assertEquals(rpc.get("D14 getParticleDataExists"), List.of(String.valueOf(DatasetInfoMapper.particleDataExists(info))), what + ": D14");
    }

    /** A recorded D3 line, with D1's type where D3 stored {@code Unknown} and D1 lists the function. */
    static String expectedD3(String line, Map<String, String> d1Types) {
        String[] f = line.split(" \\| ", -1);
        if (f[3].equals("Unknown") && d1Types.containsKey(f[0])) {
            f[3] = d1Types.get(f[0]);
        }
        return String.join(" | ", f);
    }

    /** The calls of the recording's first section (empty OutputContext), each with its lines (first: the count). */
    static Map<String, List<String>> recording(Fixture fixture, int job) throws IOException {
        List<String> lines = Files.readAllLines(RECORDINGS.resolve(fixture.name() + "_job" + job + ".txt"));
        int first = lines.indexOf("### empty OutputContext, fresh cache");   // the recordings start with a blank line
        assertTrue(first >= 0, fixture + ": no first section");
        Map<String, List<String>> calls = new LinkedHashMap<>();
        List<String> current = null;
        for (String line : lines.subList(first + 1, lines.size())) {
            if (line.startsWith("### ")) {
                break;
            }
            if (line.startsWith("== ")) {
                current = new ArrayList<>();
                calls.put(line.substring(3), current);
            } else if (current != null && !line.isEmpty()) {
                current.add(line);
            }
        }
        for (String call : List.of("D2 getDataSetTimes (first call)", "D1 getDataIdentifiers", "D3 getFunctions",
                "D14 getParticleDataExists", "D24 getVtuTimes")) {
            assertNotNull(calls.get(call), fixture + ": no " + call);
            assertFalse(calls.get(call).get(0).startsWith("!"), fixture + ": RPC failed " + call);
        }
        return calls;
    }

    // the formats of DataServerAnswers (vcell-core tests), line by line

    static List<String> times(double[] times) {
        List<String> lines = new ArrayList<>();
        lines.add(times.length + " times");
        for (double t : times) {
            lines.add(Double.toString(t));
        }
        return lines;
    }

    static List<String> identifiers(DataIdentifier[] ids) {
        List<String> lines = new ArrayList<>();
        lines.add(ids.length + " identifiers (name | displayName | type | domain | function)");
        for (DataIdentifier d : ids) {
            lines.add(d.getName() + " | " + d.getDisplayName()
                    + " | " + (d.getVariableType() == null ? "null" : d.getVariableType().getTypeName())
                    + " | " + (d.getDomain() == null ? "null" : d.getDomain().getName())
                    + " | " + d.isFunction());
        }
        return lines;
    }

    static List<String> functions(AnnotatedFunction[] fns) {
        List<String> lines = new ArrayList<>();
        lines.add(fns.length + " functions (name | expression | domain | type | category | error)");
        for (AnnotatedFunction f : fns) {
            lines.add(f.getName()
                    + " | " + (f.getExpression() == null ? "null" : f.getExpression().infix())
                    + " | " + (f.getDomain() == null ? "null" : f.getDomain().getName())
                    + " | " + (f.getFunctionType() == null ? "null" : f.getFunctionType().getTypeName())
                    + " | " + f.getFunctionCatogery()
                    + " | " + f.getErrorString());
        }
        return lines;
    }

    // ------------------------------------------------------------------ fixtures

    /** As DataServerAnswers.install: the fixture's {@code SimID_<key>_} files under {@code <root>/<owner>/}. */
    static void install(Fixture fixture, Path root) throws IOException {
        Path userDir = Files.createDirectories(root.resolve(OWNER.getName()));
        assertTrue(Files.isDirectory(fixture.files()), "fixture directory missing: " + fixture.files().toAbsolutePath());
        String prefix = "SimID_" + fixture.simKey() + "_";
        try (Stream<Path> files = Files.list(fixture.files())) {
            for (Path p : (Iterable<Path>) files::iterator) {
                if (Files.isRegularFile(p) && p.getFileName().toString().startsWith(prefix)) {
                    Files.copy(p, userDir.resolve(p.getFileName().toString()));
                }
            }
        }
    }

    @Test
    public void aMissingRecordingFailsLoudly() {
        assertThrows(IOException.class, () -> recording(new Fixture("no_such_fixture", Path.of("."), "1", 1), 0));
    }
}
