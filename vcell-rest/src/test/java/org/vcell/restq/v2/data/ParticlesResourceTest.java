package org.vcell.restq.v2.data;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.emptyString;
import static org.hamcrest.Matchers.equalTo;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.stream.Stream;

import cbit.vcell.biomodel.BioModel;
import cbit.vcell.modeldb.DatabaseServerImpl;
import cbit.vcell.mongodb.VCMongoMessage;
import cbit.vcell.resource.PropertyLoader;
import cbit.vcell.server.SimulationJobStatus.SchedulerStatus;
import cbit.vcell.simdata.Cachetable;
import cbit.vcell.simdata.DataServerImpl;
import cbit.vcell.simdata.DataSetControllerImpl;
import cbit.vcell.simdata.ParticleDataBlock;
import cbit.vcell.xml.XmlHelper;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.keycloak.client.KeycloakTestClient;
import io.restassured.response.Response;
import io.restassured.specification.RequestSpecification;
import jakarta.inject.Inject;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.vcell.api.dto.data.DatasetInfo;
import org.vcell.api.dto.data.ParticleSpecies;
import org.vcell.api.dto.data.Particles;
import org.vcell.api.dto.problem.FieldError;
import org.vcell.api.dto.problem.ProblemType;
import org.vcell.api.mapping.arrow.ArrowStream;
import org.vcell.api.mapping.data.FieldValuesMapper;
import org.vcell.api.mapping.data.ParticlesMapper;
import org.vcell.restq.TestEndpointUtils;
import org.vcell.restq.TestEndpointUtils.TestOIDCUsers;
import org.vcell.restq.config.CDIVCellConfigProvider;
import org.vcell.restq.db.AgroalConnectionFactory;
import org.vcell.restq.services.BioModelRestService;
import org.vcell.restq.v2.arrow.BulkRepresentations;
import org.vcell.restq.v2.arrow.BulkRepresentationsTest;
import org.vcell.restq.v2.simulations.SimulationJobRows;
import org.vcell.util.Coordinate;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.User;
import org.vcell.util.document.VersionableType;

/**
 * HTTP-level tests of {@code GET …/jobs/{jobIndex}/particles} (docs/api-v2-field-values-mesh-design.md §2.1 #9, §2.3,
 * §7.2, §7.3 D13; build step 8): the access matrix of the first design (§2.5); every error with its problem type and
 * code, including results without particles (non-spatial, and spatial without particle positions); {@code ETag}
 * revalidation per representation and species, without reading the file; both representations, Arrow read back
 * through {@link ParticlesMapper#fromArrow} with its row-count check; the {@code Accept} matrix; the memory reservation
 * released when each response ends, also for a client that leaves during the read; and, over HTTP, the particles of
 * every saved time, mapped back by the desktop's mapper, equal to what RPC {@code getParticleDataBlock} answers
 * through {@code DataServerImpl}, on the particle fixture and on a copy with three interleaved species. Every response
 * but an Arrow body is validated against tools/openapi.yaml.
 *
 * <p>Storage is the repository's result fixtures through {@link MeshResourceTest.FixtureStorage}.
 */
@QuarkusTest
@ResourceLock("arrowAllocator")
public class ParticlesResourceTest {

    static final User NAGIOS = TestEndpointUtils.vcellNagiosUser;
    static final User OTHER_OWNER = TestEndpointUtils.randomUser;
    static final String SITE = "TEST2";
    static final String ARROW = ArrowStream.MEDIA_TYPE;
    /** The particle fixture's one species; 196 particles at its first saved time. */
    static final String SPECIES = "A(solution)";

    @ConfigProperty(name = "quarkus.http.test-port")
    Integer testPort;

    @Inject
    AgroalConnectionFactory agroalConnectionFactory;

    @Inject
    BioModelRestService bioModelRestService;

    @Inject
    SimulationDataStore store;

    @Inject
    ObjectMapper objectMapper;

    final KeycloakTestClient keycloakClient = new KeycloakTestClient();

    private Path root;

    private static String previousServerID;
    private static boolean previousMongoEnabled;

    private SimulationJobRows rows;
    private DatasetStorage previousStorage;
    private MeshResourceTest.FixtureStorage storage;
    private ByteReservations reservations;
    private int documents;

    @BeforeAll
    public static void setupConfig() {
        PropertyLoader.setConfigProvider(new CDIVCellConfigProvider());
        previousServerID = PropertyLoader.getProperty(PropertyLoader.vcellServerIDProperty, null);
        PropertyLoader.setProperty(PropertyLoader.vcellServerIDProperty, SITE);
        previousMongoEnabled = VCMongoMessage.enabled;
        VCMongoMessage.enabled = false;
    }

    @AfterAll
    public static void restoreConfig() {
        if (previousServerID != null) PropertyLoader.setProperty(PropertyLoader.vcellServerIDProperty, previousServerID);
        VCMongoMessage.enabled = previousMongoEnabled;
    }

    @BeforeEach
    public void setup() throws Exception {
        root = Files.createTempDirectory("particles-resource-test");
        cleanupData();
        rows = new SimulationJobRows(agroalConnectionFactory);
        store.clearCachesForTesting();
        reservations = limits(1L << 24, 100_000L);
        storage = install(MeshResourceTest.FV_3D_PARTICLES);
        previousStorage = store.setStorageForTesting(storage);
    }

    @AfterEach
    public void cleanup() throws Exception {
        store.setStorageForTesting(previousStorage);
        store.setFieldLimitsForTesting(null, null, null, null);
        store.setParticleLimitsForTesting(null, null, null);
        store.clearCachesForTesting();
        cleanupData();
        try (Stream<Path> files = Files.walk(root)) {
            files.sorted(java.util.Comparator.reverseOrder()).map(Path::toFile).forEach(File::delete);
        }
    }

    private void cleanupData() throws Exception {
        TestEndpointUtils.removeAllMappings(agroalConnectionFactory);
        TestEndpointUtils.clearAllBioModelEntries(agroalConnectionFactory);
    }

    /** Reservations of 256 MB, and a particle reader of these limits (batches of 1 M), so the test watches them. */
    private ByteReservations limits(long maxParticles, long jsonMaxValues) {
        ByteReservations r = store.setFieldLimitsForTesting(256L << 20, 64L << 20, 1L << 24, 100_000L,
                ArrowStream.DEFAULT_BATCH_VALUES).reservations();
        store.setParticleLimitsForTesting(maxParticles, jsonMaxValues, ArrowStream.DEFAULT_BATCH_VALUES);
        return r;
    }

    // ------------------------------------------------------------------ fixtures

    /** A fixture's files under {@code root/<n>/primary/schaff}, answered for every dataset. */
    private MeshResourceTest.FixtureStorage install(String[] fixture) throws Exception {
        Path base = Files.createDirectories(root.resolve("s" + (++documents)));
        Path primary = Files.createDirectories(base.resolve("primary"));
        Path userDir = Files.createDirectories(primary.resolve(MeshResourceTest.FIXTURE_OWNER.getName()));
        try (Stream<Path> files = Files.list(Paths.get(fixture[0]))) {
            for (Path p : (Iterable<Path>) files::iterator) {
                if (Files.isRegularFile(p) && p.getFileName().toString().startsWith("SimID_" + fixture[1] + "_")) {
                    Files.copy(p, userDir.resolve(p.getFileName().toString()));
                }
            }
        }
        return new MeshResourceTest.FixtureStorage(primary.toFile(), fixture[1]);
    }

    private void use(MeshResourceTest.FixtureStorage s) {
        storage = s;
        store.setStorageForTesting(s);
        store.clearCachesForTesting();
    }

    /**
     * The particle fixture with every saved time rewritten as three species, interleaved and first seen out of name
     * order, so the answer's regrouping and sorting are exercised.
     */
    private MeshResourceTest.FixtureStorage threeSpecies() throws Exception {
        MeshResourceTest.FixtureStorage s = install(MeshResourceTest.FV_3D_PARTICLES);
        File userDir = new File(s.primary, MeshResourceTest.FIXTURE_OWNER.getName());
        for (File f : userDir.listFiles((d, n) -> n.endsWith(".smoldynOutput"))) {
            List<String> lines = Files.readAllLines(f.toPath());
            List<String> rewritten = new ArrayList<>();
            for (int i = 0; i < lines.size(); i++) {
                String[] w = lines.get(i).split(" ", 2);
                rewritten.add((i % 5 == 0 ? "Z_first" : i % 3 == 0 ? "B" : w[0]) + " " + w[1]);
            }
            Files.write(f.toPath(), rewritten);
        }
        return s;
    }

    /** The data service's answers over the fixture's files: its own controller and cache, as a separate pod. */
    private DataServerImpl rpc() throws Exception {
        File primary = storage.primary;
        return new DataServerImpl(new DataSetControllerImpl(new Cachetable(20 * Cachetable.minute, 10_000_000L),
                primary, primary), null);
    }

    // ------------------------------------------------------------------ callers and documents

    enum Caller { ANONYMOUS, UNLINKED_LOGIN, BOB, ALICE }

    private RequestSpecification as(Caller caller) throws Exception {
        return as(caller, true);
    }

    /** A request as {@code caller}; {@code validated} adds the OpenAPI filter (not for an Arrow body: it reads text). */
    private RequestSpecification as(Caller caller, boolean validated) throws Exception {
        RequestSpecification spec = validated ? given().filter(DatasetInfoResourceTest.RESPONSES_MATCH_THE_SPEC) : given();
        return switch (caller) {
            case ANONYMOUS -> spec;
            case UNLINKED_LOGIN -> spec.auth().oauth2(keycloakClient.getAccessToken(TestOIDCUsers.bob.name()));
            case BOB -> {
                TestEndpointUtils.mapApiClientToNagios(TestEndpointUtils.createAuthenticatedAPIClient(keycloakClient, testPort, TestOIDCUsers.bob));
                yield spec.auth().oauth2(keycloakClient.getAccessToken(TestOIDCUsers.bob.name()));
            }
            case ALICE -> {
                TestEndpointUtils.mapApiClientToAdmin(TestEndpointUtils.createAuthenticatedAPIClient(keycloakClient, testPort, TestOIDCUsers.alice));
                yield spec.auth().oauth2(keycloakClient.getAccessToken(TestOIDCUsers.alice.name()));
            }
        };
    }

    record Doc(KeyValue docKey, KeyValue simKey, User owner) {
    }

    private DatabaseServerImpl databaseServer() throws Exception {
        return new DatabaseServerImpl(agroalConnectionFactory, agroalConnectionFactory.getKeyFactory());
    }

    private Doc bioModel(User owner) throws Exception {
        BioModel model = TestEndpointUtils.getTestBioModel();
        model.setName("ParticleModel" + (++documents));
        BioModel saved = bioModelRestService.save(owner, XmlHelper.bioModelToXML(model), null, null);
        KeyValue[] sims = bioModelRestService.getBioModelRep(saved.getVersion().getVersionKey(), owner).getSimKeyList();
        return new Doc(saved.getVersion().getVersionKey(), sims[0], owner);
    }

    private void execute(String sql, KeyValue a, KeyValue b) throws Exception {
        try (Connection con = agroalConnectionFactory.getConnection(new Object());
             PreparedStatement ps = con.prepareStatement(sql)) {
            ps.setLong(1, Long.parseLong(a.toString()));
            if (b != null) ps.setLong(2, Long.parseLong(b.toString()));
            assertEquals(1, ps.executeUpdate());
            con.commit();
        }
    }

    /** As {@code DatasetInfoResourceTest}'s rows: the simulation the path names, reached as the row says. */
    private KeyValue simulation(DatasetInfoResourceTest.Reach reach) throws Exception {
        boolean own = reach == DatasetInfoResourceTest.Reach.OWN_PRIVATE || reach == DatasetInfoResourceTest.Reach.OWN_UNLINKED;
        Doc doc = bioModel(own ? NAGIOS : OTHER_OWNER);
        switch (reach) {
            case OWN_UNLINKED -> execute("DELETE FROM vc_biomodelsim WHERE simRef = ?", doc.simKey(), null);
            case OTHER_SHARED_WITH_BOB -> databaseServer().groupAddUser(doc.owner(), VersionableType.BioModelMetaData,
                    doc.docKey(), NAGIOS.getName(), false);
            case OTHER_PUBLIC -> databaseServer().groupSetPublic(doc.owner(), VersionableType.BioModelMetaData, doc.docKey());
            case OTHER_PARENT_OF_PUBLIC_CHILD, OTHER_PARENT_OF_CROSS_OWNER_PUBLIC_CHILD -> {
                Doc child = bioModel(reach == DatasetInfoResourceTest.Reach.OTHER_PARENT_OF_PUBLIC_CHILD ? OTHER_OWNER : NAGIOS);
                databaseServer().groupSetPublic(child.owner(), VersionableType.BioModelMetaData, child.docKey());
                execute("UPDATE vc_simulation SET parentSimRef = ? WHERE id = ?", doc.simKey(), child.simKey());
            }
            default -> { }
        }
        rows.insert(doc.owner(), doc.simKey(), 0, 16, SimulationJobRows.DAY1, SchedulerStatus.COMPLETED, SITE, "nodeA", true);
        return doc.simKey();
    }

    private KeyValue bobsSimulation() throws Exception {
        return simulation(DatasetInfoResourceTest.Reach.OWN_PRIVATE);
    }

    /** The path of a particles request; a null parameter is left out. */
    static String particles(Object sim, Object job, String timeIndex, String species) {
        StringBuilder query = new StringBuilder();
        for (String[] p : new String[][]{{ParticlesMapper.TIME_INDEX_PARAM, timeIndex}, {ParticlesMapper.SPECIES_PARAM, species}}) {
            if (p[1] != null) {
                query.append(query.length() == 0 ? "?" : "&").append(p[0]).append('=')
                        .append(p[1]);   // RestAssured encodes the path itself
            }
        }
        return "/api/v2/data/simulations/" + sim + "/jobs/" + job + "/particles" + query;
    }

    static void assertProblem(Response response, int status, ProblemType type) {
        DatasetInfoResourceTest.assertProblem(response, status, type);
    }

    static void assertFieldError(Response response, String field, String code) {
        response.then().body("errors[0].field", equalTo(field)).body("errors[0].code", equalTo(code));
    }

    /** Every reservation is released once the responses have ended (the end handler runs just after the last byte). */
    private void assertReservationsReleased() throws InterruptedException {
        long deadline = System.nanoTime() + Duration.ofSeconds(5).toNanos();
        while ((reservations.reservedBytes() != 0 || reservations.openCount() != 0) && System.nanoTime() < deadline) {
            Thread.sleep(20);
        }
        assertEquals(0, reservations.reservedBytes(), "reserved bytes after the responses ended");
        assertEquals(0, reservations.openCount(), "open reservations after the responses ended");
    }

    private Particles json(Response r) throws Exception {
        r.then().statusCode(200).contentType("application/json");
        return objectMapper.readValue(r.asString(), Particles.class);
    }

    /** An Arrow response's particles, read without the validation filter, through the row-count-checking reader. */
    private Particles arrow(Caller caller, String path) throws Exception {
        Response r = as(caller, false).accept(ARROW).get(path);
        r.then().statusCode(200).contentType(ARROW);
        return ParticlesMapper.fromArrow(new ByteArrayInputStream(r.asByteArray()));
    }

    private DatasetInfo info(KeyValue sim) throws Exception {
        return objectMapper.readValue(as(Caller.BOB).get(DatasetInfoResourceTest.info(sim, 0)).then().statusCode(200)
                .extract().asString(), DatasetInfo.class);
    }

    /** The positions of every species, bit for bit (as {@code ParticlesMapperTest.assertSameBlock}); null when equal. */
    static String difference(ParticleDataBlock expected, ParticleDataBlock actual) {
        if (!expected.getSpecies().equals(actual.getSpecies())) {
            return "species " + actual.getSpecies() + " vs RPC " + expected.getSpecies();
        }
        for (String s : expected.getSpecies()) {
            List<Coordinate> e = expected.getCoordinates(s), a = actual.getCoordinates(s);
            if (e.size() != a.size()) {
                return s + ": " + a.size() + " particles vs RPC " + e.size();
            }
            for (int i = 0; i < e.size(); i++) {
                if (Double.doubleToRawLongBits(e.get(i).getX()) != Double.doubleToRawLongBits(a.get(i).getX())
                        || Double.doubleToRawLongBits(e.get(i).getY()) != Double.doubleToRawLongBits(a.get(i).getY())
                        || Double.doubleToRawLongBits(e.get(i).getZ()) != Double.doubleToRawLongBits(a.get(i).getZ())) {
                    return s + " particle " + i + ": " + a.get(i) + " vs RPC " + e.get(i);
                }
            }
        }
        if (Double.doubleToRawLongBits(expected.getParticleDataInfo().getSimTime())
                != Double.doubleToRawLongBits(actual.getParticleDataInfo().getSimTime())) {
            return "time " + actual.getParticleDataInfo().getSimTime() + " vs RPC " + expected.getParticleDataInfo().getSimTime();
        }
        return null;
    }

    private ParticleDataBlock desktop(Particles p) {
        return ParticlesMapper.toParticleDataBlock(p, MeshResourceTest.FIXTURE_OWNER, storage.fixtureId.getID(), 1L);
    }

    // ------------------------------------------------------------------ the access matrix (first design §2.5)

    static Stream<Arguments> accessMatrix() {
        return DatasetInfoResourceTest.accessMatrix();
    }

    @ParameterizedTest(name = "{0} -> {3}")
    @MethodSource("accessMatrix")
    public void accessMatrix(String row, DatasetInfoResourceTest.Caller caller, DatasetInfoResourceTest.Reach reach,
                             int status) throws Exception {
        KeyValue sim = simulation(reach);
        Caller c = Caller.valueOf(caller.name());
        String path = particles(sim, 0, "0", null);
        Response response = as(c).get(path);
        if (status == 404) {
            assertProblem(response, 404, ProblemType.NOT_FOUND);
            assertEquals(0, storage.touched.get(), row + ": a refused read never touches storage");
        } else {
            response.then().statusCode(200).contentType("application/json")
                    .header("Cache-Control", equalTo(DatasetInfoResource.CACHE_CONTROL))
                    .header("Vary", equalTo(MeshResource.VARY))
                    .body("timeIndex", equalTo(0)).body("species[0].name", equalTo(SPECIES))
                    .body("species[0].count", equalTo(196));
            assertEquals(196, arrow(c, path).species().get(0).count(), row + ": the Arrow form too");
        }
        assertReservationsReleased();
    }

    // ------------------------------------------------------------------ the answers

    @Test
    public void theJsonAndArrowFormsAreTheSameParticles() throws Exception {
        KeyValue sim = bobsSimulation();
        String path = particles(sim, 0, "1", null);
        Response jsonResponse = as(Caller.BOB).accept("application/json").get(path);
        Particles fromJson = json(jsonResponse);
        assertEquals(fromJson, arrow(Caller.BOB, path));
        Response arrowResponse = as(Caller.BOB, false).accept(ARROW).get(path);
        assertNotEquals(jsonResponse.header("ETag"), arrowResponse.header("ETag"), "one URL, two representations");
        arrowResponse.then().header("Vary", equalTo(MeshResource.VARY))
                .header("Cache-Control", equalTo(DatasetInfoResource.CACHE_CONTROL));
        assertEquals(1, fromJson.timeIndex());
        assertEquals(info(sim).times().get(1), fromJson.time());
        for (String type : List.of("application/json", ARROW)) {
            as(Caller.BOB, false).accept(type).header("Accept-Encoding", "gzip").get(path).then().statusCode(200)
                    .header("Content-Encoding", equalTo("gzip"));
        }
        assertReservationsReleased();
    }

    /** For every {@code Accept}, the body is what its {@code Content-Type} says, or the answer is 406. */
    @Test
    public void everyAcceptGetsTheBodyItsContentTypeSays() throws Exception {
        KeyValue sim = bobsSimulation();
        String path = particles(sim, 0, "0", null);
        for (String accept : BulkRepresentationsTest.HEADERS) {
            RequestSpecification spec = as(Caller.BOB, false);
            Response r = accept.isEmpty() ? spec.get(path) : spec.header("Accept", accept).get(path);
            BulkRepresentations.Form form = BulkRepresentations.choose(accept);
            String what = "Accept: " + accept;
            if (form == null) {
                assertEquals(406, r.statusCode(), what);
                continue;
            }
            assertEquals(200, r.statusCode(), what);
            byte[] body = r.asByteArray();
            if (form == BulkRepresentations.Form.ARROW) {
                assertTrue(r.contentType().startsWith(ARROW), what + ": " + r.contentType());
                assertEquals(196, ParticlesMapper.fromArrow(new ByteArrayInputStream(body)).species().get(0).count(), what);
            } else {
                assertTrue(r.contentType().startsWith("application/json"), what + ": " + r.contentType());
                assertEquals(196, objectMapper.readValue(body, Particles.class).species().get(0).count(), what);
            }
        }
        assertReservationsReleased();
    }

    // ------------------------------------------------------------------ equivalence with RPC over HTTP (§7.3 D13)

    /**
     * §7.3 D13: at every saved time, both representations over HTTP, mapped back by the desktop's mapper, have the same
     * species and the same positions in the same order as RPC's {@code getParticleDataBlock}; one species is the whole
     * answer's. On the fixture and on a copy with three interleaved species. Not vacuous: the positions change over
     * time (serving one time for every index fails it, {@link #theComparisonCatchesTheWrongTime}).
     */
    @Test
    public void everySavedTimeOverHttpIsWhatRpcAnswers() throws Exception {
        for (boolean three : new boolean[]{false, true}) {
            if (three) {
                use(threeSpecies());
            }
            KeyValue sim = bobsSimulation();
            DatasetInfo info = info(sim);
            assertTrue(info.outputs().particles(), "the fixture saved particles");
            DataServerImpl rpc = rpc();
            for (int ti = 0; ti < info.times().size(); ti++) {
                String what = (three ? "three species" : "fixture") + " at " + ti;
                ParticleDataBlock expected = rpc.getParticleDataBlock(MeshResourceTest.FIXTURE_OWNER, storage.fixtureId,
                        info.times().get(ti));
                String path = particles(sim, 0, Integer.toString(ti), null);
                Particles fromJson = json(as(Caller.BOB).accept("application/json").get(path));
                Particles fromArrow = arrow(Caller.BOB, path);
                assertEquals(fromJson, fromArrow, what + ": JSON and Arrow");
                assertEquals(null, difference(expected, desktop(fromJson)), what + " (JSON)");
                assertEquals(null, difference(expected, desktop(fromArrow)), what + " (Arrow)");
                if (three) {
                    assertEquals(List.of("A(solution)", "B", "Z_first"),
                            fromJson.species().stream().map(ParticleSpecies::name).toList(), what + ": sorted by name");
                }
                for (ParticleSpecies sp : fromJson.species()) {
                    String one = particles(sim, 0, Integer.toString(ti), sp.name());
                    Particles only = new Particles(ti, fromJson.time(), List.of(sp));
                    assertEquals(only, json(as(Caller.BOB).get(one)), what + " " + sp.name());
                    assertEquals(only, arrow(Caller.BOB, one), what + " " + sp.name() + " (Arrow)");
                }
            }
        }
        assertReservationsReleased();
    }

    /** Negative control of the comparison: serving the last time for every index differs from RPC's first time. */
    @Test
    public void theComparisonCatchesTheWrongTime() throws Exception {
        KeyValue sim = bobsSimulation();
        DatasetInfo info = info(sim);
        int last = info.times().size() - 1;
        Particles lastParticles = arrow(Caller.BOB, particles(sim, 0, Integer.toString(last), null));
        ParticleDataBlock rpcFirst = rpc().getParticleDataBlock(MeshResourceTest.FIXTURE_OWNER, storage.fixtureId,
                info.times().get(0));
        assertNotEquals(null, difference(rpcFirst, desktop(new Particles(0, info.times().get(0), lastParticles.species()))));
        assertReservationsReleased();
    }

    /** A species with no particles at that time is not an error: the answer has no species. */
    @Test
    public void aSpeciesWithNoParticlesThereIsEmpty() throws Exception {
        KeyValue sim = bobsSimulation();
        String path = particles(sim, 0, "0", "no_such_species");
        assertEquals(List.of(), json(as(Caller.BOB).get(path)).species());
        assertEquals(List.of(), arrow(Caller.BOB, path).species());
        assertReservationsReleased();
    }

    // ------------------------------------------------------------------ errors (§2.6)

    @Test
    public void malformedQueriesAre400WithoutTouchingStorage() throws Exception {
        KeyValue sim = bobsSimulation();
        Object[][] cases = {
                {particles(sim, 0, null, null), ParticlesMapper.TIME_INDEX_PARAM, FieldError.REQUIRED},
                {particles(sim, 0, "", null), ParticlesMapper.TIME_INDEX_PARAM, FieldError.REQUIRED},
                {particles(sim, 0, "first", null), ParticlesMapper.TIME_INDEX_PARAM, FieldError.INVALID_VALUE},
                {particles(sim, 0, "0.5", null), ParticlesMapper.TIME_INDEX_PARAM, FieldError.INVALID_VALUE},
                {particles(sim, 0, "0", ""), ParticlesMapper.SPECIES_PARAM, FieldError.INVALID_VALUE},
                {particles("abc", 0, "0", null), "simulationId", FieldError.INVALID_ID},
                {particles(sim, "-1", "0", null), "jobIndex", FieldError.INVALID_ID},
                // a single-valued parameter sent twice is ambiguous, even with the same value
                {particles(sim, 0, "0", null) + "&timeIndex=0", ParticlesMapper.TIME_INDEX_PARAM, FieldError.INVALID_VALUE},
                {particles(sim, 0, "0", "A") + "&species=B", ParticlesMapper.SPECIES_PARAM, FieldError.INVALID_VALUE},
        };
        for (Object[] c : cases) {
            Response r = as(Caller.BOB).get((String) c[0]);
            assertProblem(r, 400, ProblemType.VALIDATION_FAILED);
            assertFieldError(r, (String) c[1], (String) c[2]);
        }
        assertEquals(0, storage.touched.get(), "a malformed request never touches storage");
    }

    /**
     * Requests the dataset cannot answer: a time it does not have, and results without particles, answered as
     * {@code field-values} answers non-spatial results (400): {@code not-spatial}, and {@code no-particles} for
     * spatial results that saved no positions. No particle file is read for any of them.
     */
    @Test
    public void requestsTheDatasetCannotAnswerAre400() throws Exception {
        KeyValue sim = bobsSimulation();
        String times = Integer.toString(info(sim).times().size());
        for (String t : List.of(times, "-1")) {
            for (String type : List.of("application/json", ARROW)) {
                Response r = as(Caller.BOB).accept(type).get(particles(sim, 0, t, null));
                assertProblem(r, 400, ProblemType.VALIDATION_FAILED);
                assertFieldError(r, ParticlesMapper.TIME_INDEX_PARAM, FieldError.OUT_OF_RANGE);
            }
        }
        // spatial results without particle positions: the field values fixture
        use(install(MeshResourceTest.FV_2D_101));
        assertTrue(!info(sim).outputs().particles() && info(sim).meshes() != null, "spatial, without particles");
        Response none = as(Caller.BOB).get(particles(sim, 0, "0", null));
        assertProblem(none, 400, ProblemType.VALIDATION_FAILED);
        assertFieldError(none, ParticlesMapper.TIME_INDEX_PARAM, ParticlesMapper.NO_PARTICLES);
        assertEquals(0, storage.particleReads.get(), "refused before any particle file is read");
        // non-spatial results
        store.setStorageForTesting(new DatasetInfoResourceTest.FixedStorage());
        store.clearCachesForTesting();
        Response nonSpatial = as(Caller.BOB).get(particles(sim, 0, "0", null));
        assertProblem(nonSpatial, 400, ProblemType.VALIDATION_FAILED);
        assertFieldError(nonSpatial, ParticlesMapper.TIME_INDEX_PARAM, FieldValuesMapper.NOT_SPATIAL);
        // as the field values endpoint answers the same results
        Response field = as(Caller.BOB).get(FieldValuesResourceTest.fieldValues(sim, 0, "A", "0", null));
        assertFieldError(field, FieldValuesMapper.VARIABLE_PARAM, FieldValuesMapper.NOT_SPATIAL);
        assertReservationsReleased();
    }

    @Test
    public void noJobRowIsNoResultsWithoutTouchingStorage() throws Exception {
        Doc doc = bioModel(NAGIOS);
        store.setStorageForTesting(new SimulationDataStoreTest.UntouchableStorage());
        assertProblem(as(Caller.BOB).get(particles(doc.simKey(), 0, "0", null)), 404, ProblemType.NO_RESULTS);
    }

    @Test
    public void anUnacceptableTypeIs406() throws Exception {
        KeyValue sim = bobsSimulation();
        as(Caller.BOB).accept("text/csv").get(particles(sim, 0, "0", null)).then().statusCode(406)
                .contentType(org.vcell.api.dto.problem.Problem.MEDIA_TYPE).body("type", equalTo(ProblemType.ABOUT_BLANK));
    }

    @Test
    public void anInvalidTokenIs401() throws Exception {
        KeyValue sim = simulation(DatasetInfoResourceTest.Reach.OTHER_PUBLIC);
        assertProblem(given().filter(DatasetInfoResourceTest.RESPONSES_MATCH_THE_SPEC).auth().oauth2("not-a-valid-token")
                .get(particles(sim, 0, "0", null)), 401, ProblemType.NOT_AUTHENTICATED);
    }

    /** The JSON form over its cap (3 values a particle) is 413 naming Arrow; Arrow answers; one species fits. */
    @Test
    public void theJsonFormOverItsCapIs413AndArrowAnswers() throws Exception {
        reservations = limits(1L << 24, 300L);   // 196 particles: 588 values
        KeyValue sim = bobsSimulation();
        String path = particles(sim, 0, "0", null);
        Response json = as(Caller.BOB).get(path);
        assertProblem(json, 413, ProblemType.TOO_LARGE);
        assertTrue(json.path("detail").toString().contains(ARROW), "names the Arrow media type");
        as(Caller.BOB, false).accept(ARROW).get(path).then().statusCode(200).contentType(ARROW);
        assertReservationsReleased();
    }

    /** A set over {@code field-max-values} is 413 for either form, found while the file is read. */
    @Test
    public void aSetOverTheLimitIs413() throws Exception {
        reservations = limits(100L, 100_000L);   // 196 particles
        KeyValue sim = bobsSimulation();
        for (String type : List.of("application/json", ARROW)) {
            Response r = as(Caller.BOB).accept(type).get(particles(sim, 0, "0", null));
            assertProblem(r, 413, ProblemType.TOO_LARGE);
        }
        // the limit counts the species asked for: none here
        as(Caller.BOB).get(particles(sim, 0, "0", "nothing")).then().statusCode(200);
        assertReservationsReleased();
    }

    @Test
    public void aStalledStorageIs503WithRetryAfter() throws Exception {
        KeyValue sim = bobsSimulation();
        CountDownLatch storageAnswers = new CountDownLatch(1);
        DataStorageWorkers one = new DataStorageWorkers(1, 1, Duration.ofMillis(300), SimulationDataStore.RETRY_AFTER_SECONDS);
        DataStorageWorkers previousWorkers = store.setWorkersForTesting(one);
        store.setStorageForTesting(new SimulationDataStoreTest.StalledStorage(storageAnswers));
        try {
            Response timedOut = as(Caller.BOB).get(particles(sim, 0, "0", null));
            assertProblem(timedOut, 503, ProblemType.SERVICE_UNAVAILABLE);
            timedOut.then().header("Retry-After", equalTo("30"));
        } finally {
            storageAnswers.countDown();
            store.setWorkersForTesting(previousWorkers);
            one.close();
        }
        assertReservationsReleased();
    }

    /** §4.3: no byte reservation free is 503 at once, with the field reads' Retry-After; free again afterwards. */
    @Test
    public void noReservationFreeIs503() throws Exception {
        KeyValue sim = bobsSimulation();
        String path = particles(sim, 0, "0", null);
        ByteReservations.Reservation others = reservations.open("other reads");
        others.resize(reservations.capacity() - 1024);
        try {
            for (String type : List.of("application/json", ARROW)) {
                Response r = as(Caller.BOB).accept(type).get(path);
                assertProblem(r, 503, ProblemType.SERVICE_UNAVAILABLE);
                r.then().header("Retry-After", equalTo(Integer.toString(SimulationDataStore.FIELD_RETRY_AFTER_SECONDS)));
            }
            assertEquals(reservations.capacity() - 1024, reservations.reservedBytes(), "the refused reads hold nothing");
            assertEquals(0, storage.particleReads.get(), "refused before the file is read");
        } finally {
            others.close();
        }
        as(Caller.BOB).get(path).then().statusCode(200);
        assertReservationsReleased();
    }

    // ------------------------------------------------------------------ ETag revalidation (§5.2, DM-13)

    /** {@code 304} per representation (and per species), without reading the file or reserving memory. */
    @Test
    public void eachRepresentationAnswers304ForItsETagWithoutReadingTheFile() throws Exception {
        KeyValue sim = bobsSimulation();
        for (String species : java.util.Arrays.asList(null, SPECIES)) {
            String path = particles(sim, 0, "1", species);
            for (String type : List.of("application/json", ARROW)) {
                String etag = as(Caller.BOB, false).accept(type).get(path).then().statusCode(200).extract().header("ETag");
                int reads = storage.particleReads.get();
                as(Caller.BOB).accept(type).header("If-None-Match", etag).get(path).then().statusCode(304)
                        .header("ETag", equalTo(etag)).header("Cache-Control", equalTo(DatasetInfoResource.CACHE_CONTROL))
                        .header("Vary", equalTo(MeshResource.VARY)).body(emptyString());
                as(Caller.BOB).accept(type).header("If-None-Match", "\"other\", " + etag).get(path).then().statusCode(304);
                assertEquals(reads, storage.particleReads.get(), path + " " + type + ": a 304 reads no file");
                String other = type.equals(ARROW) ? "application/json" : ARROW;
                as(Caller.BOB, false).accept(other).header("If-None-Match", etag).get(path).then().statusCode(200);
                as(Caller.BOB, false).accept(type).header("If-None-Match", etag)
                        .get(particles(sim, 0, "0", species)).then().statusCode(200);
            }
        }
        assertReservationsReleased();
    }

    /** {@code If-None-Match: *} matches only particles that exist: it takes the read path. */
    @Test
    public void ifNoneMatchStarMatchesOnlyExistingParticles() throws Exception {
        KeyValue sim = bobsSimulation();
        for (String type : List.of("application/json", ARROW)) {
            as(Caller.BOB).accept(type).header("If-None-Match", "*").get(particles(sim, 0, "0", null))
                    .then().statusCode(304).header("ETag", org.hamcrest.Matchers.notNullValue());
        }
        assertProblem(as(Caller.BOB).header("If-None-Match", "*").get(particles(sim, 0, "999", null)), 400,
                ProblemType.VALIDATION_FAILED);
        use(install(MeshResourceTest.FV_2D_101));
        Response none = as(Caller.BOB).header("If-None-Match", "*").get(particles(sim, 0, "0", null));
        assertProblem(none, 400, ProblemType.VALIDATION_FAILED);
        assertFieldError(none, ParticlesMapper.TIME_INDEX_PARAM, ParticlesMapper.NO_PARTICLES);
        assertReservationsReleased();
    }

    /** An ETag issued while particles were served does not revalidate once they are not (the served checks first). */
    @Test
    public void anEarlierETagDoesNotRevalidateParticlesNoLongerServed() throws Exception {
        KeyValue sim = bobsSimulation();
        String path = particles(sim, 0, "0", null);
        String etag = as(Caller.BOB).get(path).then().statusCode(200).extract().header("ETag");
        storage.noSavedTimes = true;   // the same files (the same version), but info lists no saved time
        store.clearCachesForTesting();
        Response r = as(Caller.BOB).header("If-None-Match", etag).get(path);
        assertProblem(r, 400, ProblemType.VALIDATION_FAILED);
        assertFieldError(r, ParticlesMapper.TIME_INDEX_PARAM, FieldError.OUT_OF_RANGE);
        assertReservationsReleased();
    }

    /** §7.3 negative control: that time's file rewritten changes the version; the old ETag is not 304. */
    @Test
    public void theETagChangesWhenThatTimesFileChanges() throws Exception {
        KeyValue sim = bobsSimulation();
        String path = particles(sim, 0, "0", null);
        String later = particles(sim, 0, "1", null);
        String etag = as(Caller.BOB).get(path).then().statusCode(200).extract().header("ETag");
        String laterEtag = as(Caller.BOB).get(later).then().statusCode(200).extract().header("ETag");
        as(Caller.BOB).header("If-None-Match", etag).get(path).then().statusCode(304);
        File userDir = new File(storage.primary, MeshResourceTest.FIXTURE_OWNER.getName());
        File first = new File(userDir, "SimID_1000_0__001.smoldynOutput");
        assertTrue(first.setLastModified(first.lastModified() + 10_000));
        Response r = as(Caller.BOB).header("If-None-Match", etag).get(path);
        r.then().statusCode(200);
        assertNotEquals(etag, r.header("ETag"));
        as(Caller.BOB).header("If-None-Match", laterEtag).get(later).then().statusCode(304);   // another time's file
        assertReservationsReleased();
    }

    @Test
    public void revalidationRunsTheAccessCheck() throws Exception {
        KeyValue sim = simulation(DatasetInfoResourceTest.Reach.OTHER_PRIVATE);
        String path = particles(sim, 0, "0", null);
        String etag = as(Caller.ALICE).get(path).then().statusCode(200).extract().header("ETag");
        assertProblem(as(Caller.BOB).header("If-None-Match", etag).get(path), 404, ProblemType.NOT_FOUND);
        assertProblem(as(Caller.BOB).header("If-None-Match", "*").get(path), 404, ProblemType.NOT_FOUND);
        assertReservationsReleased();
    }

    // ------------------------------------------------------------------ memory (§4.3; build plan rows 5 and 6)

    /**
     * A client that leaves while its particles are read (a slow storage) has already ended its response; the read's
     * reservation must still be released at once, not at the write deadline.
     */
    @Test
    public void aClientGoneDuringTheReadDoesNotKeepItsReservation() throws Exception {
        KeyValue sim = simulation(DatasetInfoResourceTest.Reach.OTHER_PUBLIC);   // anonymous: no token on the socket
        String path = particles(sim, 0, "0", null);
        for (String type : List.of("application/json", ARROW)) {
            CountDownLatch gate = new CountDownLatch(1);
            MeshResourceTest.FixtureStorage s = install(MeshResourceTest.FV_3D_PARTICLES);
            use(s);
            s.particleGate = gate;
            try (java.net.Socket socket = new java.net.Socket("localhost", testPort)) {
                socket.getOutputStream().write(("GET " + path + " HTTP/1.1\r\nHost: localhost\r\nAccept: " + type + "\r\n\r\n")
                        .getBytes(StandardCharsets.US_ASCII));
                socket.getOutputStream().flush();
                assertTrue(s.particleWaiting.await(10, java.util.concurrent.TimeUnit.SECONDS), "the read reached storage");
            }   // the client leaves
            Thread.sleep(500);   // the server sees the connection close
            s.particleGate = null;
            gate.countDown();    // storage answers; the read reserves the particles' memory
            assertReservationsReleased();
            assertEquals(1, s.particleReads.get(), type + ": the file was read once");
        }
    }

    /** The reader's reservation before the read is bounded by the file and the limits, never more than a quarter. */
    @Test
    public void theReservationBeforeTheReadIsBoundedByTheFile() {
        ParticleReader reader = new ParticleReader(() -> storage, () -> null, () -> reservations, d -> null, 1L << 24,
                100_000L, ArrowStream.DEFAULT_BATCH_VALUES);
        long arrow = reader.responseBytes(1_000, BulkRepresentations.Form.ARROW, 0);
        assertTrue(arrow >= 1_000 * (4 + 3 * 8), "the Arrow batch holds an int32 and three float64 a particle: " + arrow);
        assertEquals(ParticleReader.JSON_BYTES_PER_PARTICLE * 1_000,
                reader.responseBytes(1_000, BulkRepresentations.Form.JSON, 0));
        assertThrows(IllegalArgumentException.class, () -> new ParticleReader(() -> storage, () -> null,
                () -> reservations, d -> null, 0, 1, 1));
    }
}
