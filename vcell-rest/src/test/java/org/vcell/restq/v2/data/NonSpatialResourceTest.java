package org.vcell.restq.v2.data;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.emptyString;
import static org.hamcrest.Matchers.equalTo;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.io.Serializable;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;

import cbit.vcell.biomodel.BioModel;
import cbit.vcell.math.FunctionColumnDescription;
import cbit.vcell.math.RowColumnResultSet;
import cbit.vcell.modeldb.DatabaseServerImpl;
import cbit.vcell.mongodb.VCMongoMessage;
import cbit.vcell.parser.Expression;
import cbit.vcell.resource.PropertyLoader;
import cbit.vcell.server.SimulationJobStatus.SchedulerStatus;
import cbit.vcell.simdata.Cachetable;
import cbit.vcell.simdata.DataServerImpl;
import cbit.vcell.simdata.DataSetControllerImpl;
import cbit.vcell.simdata.LangevinBatchResultSet;
import cbit.vcell.simdata.SpringSaladTrajectory;
import cbit.vcell.solver.VCSimulationDataIdentifier;
import cbit.vcell.solver.VCSimulationIdentifier;
import cbit.vcell.solver.ode.ODESimData;
import cbit.vcell.util.ColumnDescription;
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
import org.vcell.api.dto.data.NfsimSpecies;
import org.vcell.api.dto.data.NonSpatialTable;
import org.vcell.api.dto.data.NonSpatialTableId;
import org.vcell.api.dto.problem.FieldError;
import org.vcell.api.dto.problem.ProblemType;
import org.vcell.api.mapping.arrow.ArrowStream;
import org.vcell.api.mapping.data.LangevinTrajectoryMapper;
import org.vcell.api.mapping.data.NfsimSpeciesMapper;
import org.vcell.api.mapping.data.NonSpatialTableMapper;
import org.vcell.restq.TestEndpointUtils;
import org.vcell.restq.TestEndpointUtils.TestOIDCUsers;
import org.vcell.restq.config.CDIVCellConfigProvider;
import org.vcell.restq.db.AgroalConnectionFactory;
import org.vcell.restq.services.BioModelRestService;
import org.vcell.restq.v2.simulations.SimulationJobRows;
import org.vcell.solver.nfsim.NFSimMolecularConfigurations;
import org.vcell.util.DataAccessException;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.SimResampleInfoProvider;
import org.vcell.util.document.User;
import org.vcell.util.document.VersionableType;

/**
 * HTTP-level tests of the non-spatial results endpoints (docs/api-v2-nonspatial-results-design.md §7.1, §7.2; build
 * steps 3 and 4): {@code …/tables/{table}}, {@code …/langevin-trajectory} with {@code …/site-ids}, and
 * {@code …/nfsim-species}, and {@code info.outputs}' new fields.
 *
 * <ul>
 *   <li><b>Equivalence with RPC</b>: for every fixture (ODE {@code .ode}, IDA scan jobs 0 and 2, NFSim, a Langevin batch
 *       with stored functions, a trajectory and its site names), every table {@code info.outputs.tables} lists, as JSON
 *       and as Arrow, mapped back by the desktop's mapper, equals what {@code DataServerImpl} answers after Java
 *       serialization (columns, kinds, names, function expressions, every column's values bit for bit); the batch's
 *       seven tables equal {@code getLangevinBatchResultSet}'s; the trajectory files parse to
 *       {@code getLangevinTrajectory}'s; the species to {@code getNFSimMolecularConfigurations}'s, in order.</li>
 *   <li><b>Access</b>: the dataset-metadata matrix on the table (owner, group, public signed out, private refused,
 *       admin, unlinked login, parent of a public child), storage untouched on every refusal.</li>
 *   <li><b>Limits</b> (NS-5): the JSON cap and {@code field-max-values} on tables, {@code file-max-bytes} on the files,
 *       the anonymous share on a file, all {@code 413}; reservations released after every response.</li>
 *   <li><b>Errors</b>: every problem of §5.4; {@code 304} and {@code ETag}s.</li>
 * </ul>
 * Every response other than an Arrow body is validated against the committed spec, tools/openapi.yaml.
 */
@QuarkusTest
@ResourceLock("arrowAllocator")
public class NonSpatialResourceTest {

    static final User NAGIOS = TestEndpointUtils.vcellNagiosUser;
    static final User OTHER_OWNER = TestEndpointUtils.randomUser;
    static final User FIXTURE_OWNER = MeshResourceTest.FIXTURE_OWNER;
    static final String SITE = "TEST2";
    static final String ARROW = ArrowStream.MEDIA_TYPE;

    private static final Path CORE = Paths.get("../vcell-core/src/test/resources");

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
    private FixtureStorage storage;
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
        root = Files.createTempDirectory("nonspatial-resource-test");
        cleanupData();
        rows = new SimulationJobRows(agroalConnectionFactory);
        store.clearCachesForTesting();
        reservations = limits(1L << 24, 100_000L, 256L << 20);
        storage = install(BATCH);
        previousStorage = store.setStorageForTesting(storage);
    }

    @AfterEach
    public void cleanup() throws Exception {
        store.setStorageForTesting(previousStorage);
        store.setAnonymousInflightBytesForTesting(null);
        store.setFieldLimitsForTesting(null, null, null, null);
        store.setNonSpatialLimitsForTesting(null, null, null, null);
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

    /** Reservations of 256 MB, and a non-spatial reader of these limits (batches of 1 M values), so the test watches them. */
    private ByteReservations limits(long maxValues, long jsonMaxValues, long fileMaxBytes) {
        ByteReservations r = store.setFieldLimitsForTesting(256L << 20, 64L << 20, 1L << 24, jsonMaxValues,
                ArrowStream.DEFAULT_BATCH_VALUES).reservations();
        store.setNonSpatialLimitsForTesting(maxValues, jsonMaxValues, fileMaxBytes, ArrowStream.DEFAULT_BATCH_VALUES);
        return r;
    }

    // ------------------------------------------------------------------ fixtures

    /** A dataset on disk: {@code files} holds {@code SimID_<simKey>_<job>_…}; the stand-in storage answers it for every dataset. */
    record Fixture(String name, Path files, String simKey, int job) {
        @Override
        public String toString() {
            return name;
        }
    }

    static final Fixture ODE = new Fixture("ode_303690651 (.ode)", CORE.resolve("cbit/vcell/simdata/langevin/euler"), "303690651", 0);
    static final Fixture SCAN_0 = new Fixture("scan_284673710 job 0 (IDA)", CORE.resolve("cbit/vcell/simdata"), "284673710", 0);
    static final Fixture SCAN_2 = new Fixture("scan_284673710 job 2 (IDA)", CORE.resolve("cbit/vcell/simdata"), "284673710", 2);
    static final Fixture NFSIM = new Fixture("nfsim_274642453 (.gdat, .species)", CORE.resolve("cbit/vcell/simdata/nfsim"), "274642453", 0);
    /** The Langevin batch, given stored functions (one on another), a trajectory and its site names when installed. */
    static final Fixture BATCH = new Fixture("langevin_batch_303404574 (IDA, functions, trajectory)",
            CORE.resolve("cbit/vcell/simdata/langevin/batch"), "303404574", 0);
    static final Fixture SPATIAL = new Fixture("fv_1000 (spatial)",
            Paths.get("../vcell-client/src/test/resources/org/vcell/client/viz/fv"), "1000", 0);

    /** The functions the batch fixture is given: stored functions, one built on another, one with domain errors. */
    static final String BATCH_FUNCTIONS = "##---------------------------------------------\n"
            + "##  /simdata/schaff/SimID_303404574_0_.functions\n"
            + "##---------------------------------------------\n\n"
            + "Compartment::twice_bound; (2.0 * BOUND_Substrate); ; Nonspatial_VariableType; false\n"
            + "Compartment::ratio; (twice_bound / FREE_Substrate); ; Nonspatial_VariableType; false\n"
            + "Compartment::log_free; log(FREE_Ligand - 1000.0); ; Nonspatial_VariableType; false\n";

    /** The fixture's files under {@code root/<n>/primary/<owner>}, answered for every dataset. */
    private FixtureStorage install(Fixture f) throws Exception {
        return install(Files.createDirectories(root.resolve("s" + (++documents))), f);
    }

    /** The fixture's files under {@code base/primary/<owner>}, answered for every dataset. */
    static FixtureStorage install(Path base, Fixture f) throws Exception {
        Path userDir = Files.createDirectories(base.resolve("primary").resolve(FIXTURE_OWNER.getName()));
        String prefix = "SimID_" + f.simKey() + "_";
        try (Stream<Path> files = Files.list(f.files())) {
            for (Path p : (Iterable<Path>) files::iterator) {
                if (Files.isRegularFile(p) && p.getFileName().toString().startsWith(prefix)) {
                    Files.copy(p, userDir.resolve(p.getFileName().toString()));
                }
            }
        }
        if (f == BATCH) {
            Files.writeString(userDir.resolve("SimID_303404574_0_.functions"), BATCH_FUNCTIONS);
            Files.copy(CORE.resolve("springsalad/sim_VIEW_Run0.txt"), userDir.resolve("SimID_303404574_0__VIEW_Run0.txt"));
            Files.copy(CORE.resolve("springsalad/SiteIDs.csv"), userDir.resolve("SimID_303404574_0__SiteIDs_Run0.csv"));
        }
        return new FixtureStorage(base.resolve("primary").toFile(), f);
    }

    private void use(FixtureStorage s) {
        storage = s;
        store.setStorageForTesting(s);
        store.clearCachesForTesting();
    }

    /**
     * {@link SimulationStorage} over a fixture, answered for every dataset (the path's simulation is a test document),
     * counting what it reads.
     */
    static final class FixtureStorage implements DatasetStorage {
        final File primary;
        final Fixture fixture;
        final VCSimulationDataIdentifier fixtureId;
        final SimulationStorage real;
        final AtomicInteger touched = new AtomicInteger();
        final AtomicInteger tableReads = new AtomicInteger();
        /** When set, reading a table fails the test's request. */
        volatile boolean refuseTableReads;

        FixtureStorage(File primary, Fixture fixture) throws Exception {
            this.primary = primary;
            this.fixture = fixture;
            this.fixtureId = new VCSimulationDataIdentifier(new VCSimulationIdentifier(new KeyValue(fixture.simKey()),
                    FIXTURE_OWNER), fixture.job());
            this.real = new SimulationStorage(primary, null, new Cachetable(20 * Cachetable.minute, 10_000_000L));
        }

        File file(String suffix) {
            return new File(new File(primary, FIXTURE_OWNER.getName()),
                    "SimID_" + fixture.simKey() + "_" + fixture.job() + "_" + suffix);
        }

        /** The data service's answers over the fixture's files: its own controller and cache, as a separate pod. */
        DataServerImpl rpc() throws Exception {
            return new DataServerImpl(new DataSetControllerImpl(new Cachetable(20 * Cachetable.minute, 10_000_000L),
                    primary, primary), null);
        }

        @Override
        public boolean onPrimary(SimResampleInfoProvider id) {
            touched.incrementAndGet();
            return real.onPrimary(fixtureId);
        }

        @Override
        public String fingerprint(SimResampleInfoProvider id) throws DataAccessException {
            touched.incrementAndGet();
            return real.fingerprint(fixtureId);
        }

        @Override
        public StoredMetadata read(SimResampleInfoProvider id) throws DataAccessException {
            touched.incrementAndGet();
            return real.read(fixtureId);
        }

        @Override
        public cbit.vcell.solvers.CartesianMesh mesh(SimResampleInfoProvider id) throws DataAccessException {
            touched.incrementAndGet();
            return real.mesh(fixtureId);
        }

        @Override
        public TableFile tableFile(SimResampleInfoProvider id, NonSpatialTableId table) throws DataAccessException {
            touched.incrementAndGet();
            return real.tableFile(fixtureId, table);
        }

        @Override
        public RowColumnResultSet readTable(SimResampleInfoProvider id, NonSpatialTableId table) throws DataAccessException {
            touched.incrementAndGet();
            tableReads.incrementAndGet();
            if (refuseTableReads) {
                throw new AssertionError("the table was read: " + table);
            }
            return real.readTable(fixtureId, table);
        }

        @Override
        public StoredFile outputFile(SimResampleInfoProvider id, OutputFile which) throws DataAccessException {
            touched.incrementAndGet();
            return real.outputFile(fixtureId, which);
        }
    }

    /** What the desktop holds after RPC: the answer serialized and read back. */
    @SuppressWarnings("unchecked")
    static <T extends Serializable> T overRpc(T answer) throws Exception {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        try (ObjectOutputStream oos = new ObjectOutputStream(bos)) {
            oos.writeObject(answer);
        }
        try (ObjectInputStream ois = new ObjectInputStream(new ByteArrayInputStream(bos.toByteArray()))) {
            return (T) ois.readObject();
        }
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
        model.setName("NonSpatialModel" + (++documents));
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

    static String jobPath(Object sim, Object job) {
        return "/api/v2/data/simulations/" + sim + "/jobs/" + job;
    }

    static String table(Object sim, Object job, String table) {
        return jobPath(sim, job) + "/tables/" + table;
    }

    static String trajectory(Object sim) {
        return jobPath(sim, 0) + "/langevin-trajectory";
    }

    static String siteIds(Object sim) {
        return jobPath(sim, 0) + "/langevin-trajectory/site-ids";
    }

    static String species(Object sim) {
        return jobPath(sim, 0) + "/nfsim-species";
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

    private DatasetInfo info(KeyValue sim) throws Exception {
        return objectMapper.readValue(as(Caller.BOB).get(DatasetInfoResourceTest.info(sim, 0)).then().statusCode(200)
                .extract().asString(), DatasetInfo.class);
    }

    private NonSpatialTable json(Caller caller, String path) throws Exception {
        Response r = as(caller).accept("application/json").get(path);
        r.then().statusCode(200).contentType("application/json");
        return objectMapper.readValue(r.asString(), NonSpatialTable.class);
    }

    /** An Arrow response's table, read without the validation filter, through the row-count-checking reader. */
    private NonSpatialTable arrow(Caller caller, String path) throws Exception {
        Response r = as(caller, false).accept(ARROW).get(path);
        r.then().statusCode(200).contentType(ARROW);
        return NonSpatialTableMapper.fromArrow(new ByteArrayInputStream(r.asByteArray()));
    }

    // ------------------------------------------------------------------ the comparison (as NonSpatialMapperTest's)

    /** The difference between two tables as the desktop reads them, or null when equal (bit for bit). */
    static String difference(ODESimData expected, ODESimData actual) throws Exception {
        return difference(expected, actual, true);
    }

    /**
     * {@link #difference(ODESimData, ODESimData)}, the {@code mathName} compared only when {@code mathName} (a table read
     * for another dataset id than RPC's, as the desktop facade's over a test document, has that id's).
     */
    static String difference(ODESimData expected, ODESimData actual, boolean mathName) throws Exception {
        if (expected == null || actual == null) {
            return expected == actual ? null : "one table is missing: v2 " + actual + ", RPC " + expected;
        }
        if (expected.getRowCount() != actual.getRowCount()) {
            return "rows " + actual.getRowCount() + " vs RPC " + expected.getRowCount();
        }
        ColumnDescription[] e = expected.getColumnDescriptions(), a = actual.getColumnDescriptions();
        if (e.length != a.length || expected.getDataColumnCount() != actual.getDataColumnCount()) {
            return "columns " + a.length + " vs RPC " + e.length;
        }
        for (int c = 0; c < e.length; c++) {
            if (e[c].getClass() != a[c].getClass() || !e[c].getName().equals(a[c].getName())
                    || !Objects.equals(e[c].getDisplayName(), a[c].getDisplayName())
                    || !Objects.equals(e[c].getParameterName(), a[c].getParameterName())) {
                return "column " + c + ": " + a[c].getName() + " vs RPC " + e[c].getName();
            }
            if (e[c] instanceof FunctionColumnDescription ef
                    && !ef.getExpression().infix().equals(((FunctionColumnDescription) a[c]).getExpression().infix())) {
                return "function " + e[c].getName() + ": " + ((FunctionColumnDescription) a[c]).getExpression().infix()
                        + " vs RPC " + ef.getExpression().infix();
            }
            double[] ev = expected.extractColumn(c), av = actual.extractColumn(c);
            for (int r = 0; ev != null && r < ev.length; r++) {
                if (Double.doubleToRawLongBits(ev[r]) != Double.doubleToRawLongBits(av[r])) {
                    return "column " + e[c].getName() + " row " + r + ": " + av[r] + " vs RPC " + ev[r];
                }
            }
        }
        return !mathName || Objects.equals(expected.getMathName(), actual.getMathName()) ? null
                : "mathName " + actual.getMathName() + " vs RPC " + expected.getMathName();
    }

    /** Every field of a trajectory, in order, as text. */
    static String describe(SpringSaladTrajectory t) {
        StringBuilder s = new StringBuilder();
        s.append(t.getTotalTime()).append(' ').append(t.getDtImage()).append(' ').append(t.getXSize()).append(' ')
                .append(t.getYSize()).append(' ').append(t.getZOutside()).append(' ').append(t.getZInside()).append('\n');
        for (SpringSaladTrajectory.Frame f : t.getFrames()) {
            s.append("frame ").append(f.getSceneNumber()).append(' ').append(f.getTime()).append('\n');
            for (SpringSaladTrajectory.Site site : f.getSites()) {
                s.append(site.getId()).append(' ').append(site.getRadius()).append(' ').append(site.getColor()).append(' ')
                        .append(site.getX()).append(' ').append(site.getY()).append(' ').append(site.getZ()).append('\n');
            }
            for (int[] link : f.getLinks()) {
                s.append("link ").append(java.util.Arrays.toString(link)).append('\n');
            }
        }
        t.getSiteIdentities().forEach((id, si) -> s.append("site ").append(id).append(' ').append(si.getMoleculeName())
                .append(' ').append(si.getSiteIndex()).append(' ').append(si.getSiteTypeName()).append('\n'));
        return s.toString();
    }

    // ------------------------------------------------------------------ the access matrix (DM §2.5)

    static Stream<Arguments> accessMatrix() {
        return DatasetInfoResourceTest.accessMatrix();
    }

    @ParameterizedTest(name = "{0} -> {3}")
    @MethodSource("accessMatrix")
    public void accessMatrix(String row, DatasetInfoResourceTest.Caller caller, DatasetInfoResourceTest.Reach reach,
                             int status) throws Exception {
        KeyValue sim = simulation(reach);
        Caller c = Caller.valueOf(caller.name());
        for (String path : List.of(table(sim, 0, "values"), table(sim, 0, "mean"), trajectory(sim), siteIds(sim))) {
            Response response = as(c).get(path);
            if (status == 404) {
                assertProblem(response, 404, ProblemType.NOT_FOUND);
            } else {
                response.then().statusCode(200).header("Cache-Control", equalTo(DatasetInfoResource.CACHE_CONTROL));
            }
        }
        if (status == 404) {
            assertEquals(0, storage.touched.get(), row + ": a refused read never touches storage");
        } else {
            assertEquals(rpcValuesOf(storage).getRowCount(), arrow(c, table(sim, 0, "values")).rowCount(), row + ": Arrow");
            assertEquals(rpcValuesOf(storage).getRowCount(), json(c, table(sim, 0, "values")).rowCount(), row + ": JSON");
        }
        assertReservationsReleased();
    }

    // ------------------------------------------------------------------ equivalence with RPC (§7.2)

    /** The fixtures by name (a {@code @QuarkusTest} argument must be cloneable: a record holding a path is not). */
    static final Map<String, Fixture> FIXTURES = Stream.of(ODE, SCAN_0, SCAN_2, NFSIM, BATCH)
            .collect(java.util.stream.Collectors.toMap(Fixture::name, f -> f, (a, b) -> a, LinkedHashMap::new));

    static Stream<String> fixtures() {
        return FIXTURES.keySet().stream();
    }

    /**
     * Every table the dataset lists, as JSON and as Arrow, mapped back by the desktop's mapper, equals what RPC answers:
     * {@code values} {@code getODEData}'s, a batch table the matching part of {@code getLangevinBatchResultSet}'s.
     */
    @ParameterizedTest(name = "{0}")
    @MethodSource("fixtures")
    public void everyTableOverHttpIsWhatRpcAnswers(String name) throws Exception {
        Fixture f = FIXTURES.get(name);
        use(install(f));
        KeyValue sim = bobsSimulation();
        DatasetInfo info = info(sim);
        DataServerImpl rpc = storage.rpc();
        List<NonSpatialTableId> expected = new ArrayList<>(List.of(NonSpatialTableId.VALUES));
        LangevinBatchResultSet batch = overRpc(rpc.getLangevinBatchResultSet(FIXTURE_OWNER, storage.fixtureId));
        if (f == BATCH) {
            expected.addAll(NonSpatialTableMapper.BATCH_TABLES);
        }
        assertEquals(expected, info.outputs().tables(), f + ": info lists the tables RPC has");
        assertEquals(f == BATCH, info.outputs().langevinTrajectory());
        assertEquals(f == BATCH, info.outputs().langevinSiteIds());
        assertEquals(f == NFSIM, info.outputs().nfsimMolecularConfigurations());
        int functions = 0;
        for (NonSpatialTableId t : expected) {
            ODESimData answer = t == NonSpatialTableId.VALUES ? overRpc(rpc.getODEData(FIXTURE_OWNER, storage.fixtureId))
                    : partOf(batch, t);
            assertNotNull(answer, f + " " + t + ": RPC has it");
            functions += answer.getFunctionColumnCount();
            NonSpatialTable fromJson = json(Caller.BOB, table(sim, 0, t.value()));
            NonSpatialTable fromArrow = arrow(Caller.BOB, table(sim, 0, t.value()));
            assertEquals(t, fromJson.table());
            assertEquals(fromJson.tableVersion().length(), 16);
            assertNotEquals(fromJson.tableVersion(), fromArrow.tableVersion(), "one URL, two representations");
            for (NonSpatialTable wire : List.of(fromJson, fromArrow)) {
                ODESimData desktop = NonSpatialTableMapper.toODESimData(wire, storage.fixtureId);
                assertNull(difference(answer, desktop), f + " " + t);
            }
        }
        if (f == BATCH || f == NFSIM) {
            assertTrue(functions > 0, f + ": the comparison covers stored functions");
        }
        assertReservationsReleased();
    }

    private static ODESimData partOf(LangevinBatchResultSet batch, NonSpatialTableId t) {
        return switch (t) {
            case MEAN -> batch.getOdeSimDataAvg();
            case MIN -> batch.getOdeSimDataMin();
            case MAX -> batch.getOdeSimDataMax();
            case STD_DEV -> batch.getOdeSimDataStd();
            case CLUSTER_COUNTS -> batch.getOdeSimDataClusterCounts();
            case CLUSTER_MEAN -> batch.getOdeSimDataClusterMean();
            case CLUSTER_OVERALL -> batch.getOdeSimDataClusterOverall();
            default -> throw new IllegalArgumentException(t.toString());
        };
    }

    /**
     * The batch's functions are stored functions of the data columns (one built on another, one that is NaN where its
     * argument leaves log's domain): the values the desktop evaluates from v2's expressions equal RPC's, NaN included;
     * and the same user function added on both sides gives equal columns (it is client-side on both, §4).
     */
    @Test
    public void storedAndUserFunctionsEvaluateAsOverRpc() throws Exception {
        KeyValue sim = bobsSimulation();
        ODESimData rpc = overRpc(storage.rpc().getODEData(FIXTURE_OWNER, storage.fixtureId));
        ODESimData v2 = NonSpatialTableMapper.toODESimData(arrow(Caller.BOB, table(sim, 0, "values")), storage.fixtureId);
        assertEquals(3, v2.getFunctionColumnCount());
        int ratio = v2.findColumn("ratio");
        assertTrue(((FunctionColumnDescription) v2.getColumnDescriptions(ratio)).getExpression().infix().contains("BOUND_Substrate"),
                "a function of a function travels substituted: of data columns only");
        double[] logFree = v2.extractColumn(v2.findColumn("log_free"));
        assertTrue(java.util.Arrays.stream(logFree).anyMatch(Double::isNaN), "the domain error is NaN on the desktop");
        for (ODESimData d : List.of(rpc, v2)) {
            d.addFunctionColumn(new FunctionColumnDescription(new Expression("ratio * 3 - FREE_Ligand"), "user_fn", null,
                    "user_fn", true));
        }
        assertNull(difference(rpc, v2));
        // negative control: the comparison sees a changed function
        v2.removeFunctionColumn((FunctionColumnDescription) v2.getColumnDescriptions(v2.findColumn("user_fn")));
        v2.addFunctionColumn(new FunctionColumnDescription(new Expression("ratio * 3 + FREE_Ligand"), "user_fn", null,
                "user_fn", true));
        assertNotNull(difference(rpc, v2));
    }

    /** The batch's seven tables, read as the facade will (one GET each), rebuild RPC's whole batch. */
    @Test
    public void theBatchTablesRebuildRpcsBatch() throws Exception {
        KeyValue sim = bobsSimulation();
        LangevinBatchResultSet rpc = overRpc(storage.rpc().getLangevinBatchResultSet(FIXTURE_OWNER, storage.fixtureId));
        Map<NonSpatialTableId, NonSpatialTable> v2 = new LinkedHashMap<>();
        for (NonSpatialTableId t : NonSpatialTableMapper.BATCH_TABLES) {
            v2.put(t, arrow(Caller.BOB, table(sim, 0, t.value())));
        }
        assertEquals(rpc.getOdeDataInfo().getTimeStamp(), v2.get(NonSpatialTableId.MEAN).modified(),
                "modified is RPC's ODEDataInfo time stamp (the data file's)");
        for (Map.Entry<NonSpatialTableId, NonSpatialTable> e : v2.entrySet()) {
            assertNull(difference(partOf(rpc, e.getKey()), NonSpatialTableMapper.toODESimData(e.getValue(), storage.fixtureId)),
                    e.getKey().value());
            assertEquals(rpc.getOdeDataInfo().getTimeStamp(), e.getValue().modified());
        }
        // negative control: two tables of the batch differ
        assertNotNull(difference(rpc.getOdeSimDataMin(),
                NonSpatialTableMapper.toODESimData(v2.get(NonSpatialTableId.MAX), storage.fixtureId)));
    }

    /** The trajectory and its site names, served as stored, parse to RPC's trajectory; bytes as on disk; gzip for both. */
    @Test
    public void theTrajectoryFilesParseToWhatRpcAnswers() throws Exception {
        KeyValue sim = bobsSimulation();
        Response viewer = as(Caller.BOB).get(trajectory(sim));
        viewer.then().statusCode(200).contentType("text/plain").header("Cache-Control", equalTo(DatasetInfoResource.CACHE_CONTROL))
                .header("ETag", org.hamcrest.Matchers.notNullValue());
        assertTrue(viewer.contentType().contains("charset=utf-8") || viewer.contentType().contains("charset=UTF-8"),
                viewer.contentType());
        Response ids = as(Caller.BOB).get(siteIds(sim));
        ids.then().statusCode(200).contentType("text/csv");
        assertArrayEquals(Files.readAllBytes(storage.file("_VIEW_Run0.txt").toPath()), viewer.asByteArray(), "as stored");
        assertArrayEquals(Files.readAllBytes(storage.file("_SiteIDs_Run0.csv").toPath()), ids.asByteArray(), "as stored");
        SpringSaladTrajectory rpc = overRpc(storage.rpc().getLangevinTrajectory(FIXTURE_OWNER, storage.fixtureId));
        assertTrue(rpc.hasSiteIdentities());
        SpringSaladTrajectory v2 = LangevinTrajectoryMapper.toTrajectory(new ByteArrayInputStream(viewer.asByteArray()),
                new ByteArrayInputStream(ids.asByteArray()));
        assertEquals(describe(rpc), describe(v2));
        assertNotEquals(describe(rpc), describe(LangevinTrajectoryMapper.toTrajectory(
                new ByteArrayInputStream(viewer.asByteArray()), null)), "negative control: the names count");
        for (String path : List.of(trajectory(sim), siteIds(sim))) {
            as(Caller.BOB, false).header("Accept-Encoding", "gzip").get(path).then().statusCode(200)
                    .header("Content-Encoding", equalTo("gzip"));
        }
        assertReservationsReleased();
    }

    /** A run without site names: the trajectory is served, the names are 404, info says so. */
    @Test
    public void aTrajectoryWithoutSiteNames() throws Exception {
        assertTrue(storage.file("_SiteIDs_Run0.csv").delete());
        store.clearCachesForTesting();
        KeyValue sim = bobsSimulation();
        DatasetInfo info = info(sim);
        assertTrue(info.outputs().langevinTrajectory());
        assertTrue(!info.outputs().langevinSiteIds());
        as(Caller.BOB).get(trajectory(sim)).then().statusCode(200);
        assertProblem(as(Caller.BOB).get(siteIds(sim)), 404, ProblemType.NOT_FOUND);
        assertReservationsReleased();
    }

    /** The species, as JSON, map to RPC's configurations in order. */
    @Test
    public void theNfsimSpeciesAreWhatRpcAnswers() throws Exception {
        use(install(NFSIM));
        KeyValue sim = bobsSimulation();
        Response r = as(Caller.BOB).get(species(sim));
        r.then().statusCode(200).contentType("application/json").header("Cache-Control", equalTo(DatasetInfoResource.CACHE_CONTROL));
        NfsimSpecies dto = objectMapper.readValue(r.asString(), NfsimSpecies.class);
        assertEquals(r.header("ETag"), "\"" + dto.speciesVersion() + "\"");
        NFSimMolecularConfigurations rpc = overRpc(storage.rpc().getNFSimMolecularConfigurations(FIXTURE_OWNER, storage.fixtureId));
        assertEquals(new ArrayList<>(rpc.getMolecularConfigurations().entrySet()),
                new ArrayList<>(NfsimSpeciesMapper.toMolecularConfigurations(dto).getMolecularConfigurations().entrySet()));
        assertEquals(3, dto.species().size());
        assertReservationsReleased();
    }

    // ------------------------------------------------------------------ errors (§5.4)

    @Test
    public void aTableNotInTheEnumIs400WithoutTouchingStorage() throws Exception {
        KeyValue sim = bobsSimulation();
        for (String t : List.of("average", "unknown", "Values", "")) {
            if (t.isEmpty()) {
                continue;   // an empty segment is another path
            }
            Response r = as(Caller.BOB).get(table(sim, 0, t));
            assertProblem(r, 400, ProblemType.VALIDATION_FAILED);
            assertFieldError(r, NonSpatialTableMapper.TABLE_PARAM, FieldError.INVALID_VALUE);
        }
        Response badId = as(Caller.BOB).get(table("abc", 0, "values"));
        assertProblem(badId, 400, ProblemType.VALIDATION_FAILED);
        assertFieldError(badId, "simulationId", FieldError.INVALID_ID);
        assertEquals(0, storage.touched.get(), "refused before storage");
    }

    @Test
    public void spatialResultsHaveNoTablesNoTrajectoryAndNoSpecies() throws Exception {
        use(install(SPATIAL));
        KeyValue sim = bobsSimulation();
        assertEquals(List.of(), info(sim).outputs().tables());
        Response values = as(Caller.BOB).get(table(sim, 0, "values"));
        assertProblem(values, 400, ProblemType.VALIDATION_FAILED);
        assertFieldError(values, NonSpatialTableMapper.TABLE_PARAM, NonSpatialTableMapper.NOT_NONSPATIAL);
        for (String path : List.of(trajectory(sim), siteIds(sim), species(sim))) {
            Response r = as(Caller.BOB).get(path);
            assertProblem(r, 400, ProblemType.VALIDATION_FAILED);
            assertFieldError(r, "jobIndex", NfsimSpeciesMapper.NO_OUTPUT);
        }
        assertEquals(0, storage.tableReads.get());
        assertReservationsReleased();
    }

    @Test
    public void anOdeResultHasOnlyItsValuesTable() throws Exception {
        use(install(ODE));
        KeyValue sim = bobsSimulation();
        for (NonSpatialTableId t : NonSpatialTableMapper.BATCH_TABLES) {
            assertProblem(as(Caller.BOB).get(table(sim, 0, t.value())), 404, ProblemType.NOT_FOUND);
        }
        for (String path : List.of(trajectory(sim), species(sim))) {
            Response r = as(Caller.BOB).get(path);
            assertProblem(r, 400, ProblemType.VALIDATION_FAILED);
            assertFieldError(r, "jobIndex", NfsimSpeciesMapper.NO_OUTPUT);
        }
        assertEquals(0, storage.tableReads.get(), "nothing read for a table the dataset does not have");
        assertReservationsReleased();
    }

    @Test
    public void noJobRowIsNoResultsWithoutTouchingStorage() throws Exception {
        Doc doc = bioModel(NAGIOS);
        store.setStorageForTesting(new SimulationDataStoreTest.UntouchableStorage());
        for (String path : List.of(table(doc.simKey(), 0, "values"), trajectory(doc.simKey()), species(doc.simKey()))) {
            assertProblem(as(Caller.BOB).get(path), 404, ProblemType.NO_RESULTS);
        }
    }

    @Test
    public void anUnacceptableTypeIs406() throws Exception {
        KeyValue sim = bobsSimulation();
        as(Caller.BOB).accept("text/csv").get(table(sim, 0, "values")).then().statusCode(406);
        as(Caller.BOB).accept("application/json").get(trajectory(sim)).then().statusCode(406);
        as(Caller.BOB).accept("text/plain").get(species(sim)).then().statusCode(406);
    }

    @Test
    public void anInvalidTokenIs401() throws Exception {
        KeyValue sim = simulation(DatasetInfoResourceTest.Reach.OTHER_PUBLIC);
        for (String path : List.of(table(sim, 0, "values"), trajectory(sim), species(sim))) {
            assertProblem(given().filter(DatasetInfoResourceTest.RESPONSES_MATCH_THE_SPEC).auth().oauth2("not-a-valid-token")
                    .get(path), 401, ProblemType.NOT_AUTHENTICATED);
        }
    }

    /** A batch table whose file cannot be parsed is 500, never a partial table (§5.4: a deliberate change from RPC). */
    @Test
    public void anUnparsableTableIs500() throws Exception {
        Files.writeString(storage.file("_Avg.ida").toPath(), "t:A\n0.0 not-a-number\n");
        store.clearCachesForTesting();
        KeyValue sim = bobsSimulation();
        for (String type : List.of("application/json", ARROW)) {
            assertProblem(as(Caller.BOB).accept(type).get(table(sim, 0, "mean")), 500, ProblemType.INTERNAL_ERROR);
        }
        as(Caller.BOB).get(table(sim, 0, "min")).then().statusCode(200);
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
            Response timedOut = as(Caller.BOB).get(table(sim, 0, "values"));
            assertProblem(timedOut, 503, ProblemType.SERVICE_UNAVAILABLE);
            timedOut.then().header("Retry-After", equalTo("30"));
        } finally {
            storageAnswers.countDown();
            store.setWorkersForTesting(previousWorkers);
            one.close();
        }
        assertReservationsReleased();
    }

    // ------------------------------------------------------------------ limits (§5.2, NS-5)

    /** The JSON form over its cap is 413 naming Arrow; Arrow answers. */
    @Test
    public void theJsonFormOverItsCapIs413AndArrowAnswers() throws Exception {
        reservations = limits(1L << 24, 1_000L, 256L << 20);
        KeyValue sim = bobsSimulation();
        Response json = as(Caller.BOB).accept("application/json").get(table(sim, 0, "values"));
        assertProblem(json, 413, ProblemType.TOO_LARGE);
        assertTrue(json.path("detail").toString().contains(ARROW), "names the Arrow media type");
        as(Caller.BOB, false).accept(ARROW).get(table(sim, 0, "values")).then().statusCode(200).contentType(ARROW);
        assertReservationsReleased();
    }

    /** A table over {@code field-max-values} is 413 for either form, pointing to the export. */
    @Test
    public void aTableOverTheLimitIs413() throws Exception {
        reservations = limits(100L, 100_000L, 256L << 20);
        KeyValue sim = bobsSimulation();
        for (String type : List.of("application/json", ARROW)) {
            Response r = as(Caller.BOB).accept(type).get(table(sim, 0, "values"));
            assertProblem(r, 413, ProblemType.TOO_LARGE);
            assertTrue(r.path("detail").toString().contains("Export"), r.asString());
        }
        assertReservationsReleased();
    }

    /** A file over {@code file-max-bytes} is 413 from its length, before it is read. */
    @Test
    public void aFileOverTheLimitIs413() throws Exception {
        reservations = limits(1L << 24, 100_000L, 100L);   // the trajectory is 1,429 bytes, the site names 360
        KeyValue sim = bobsSimulation();
        for (String path : List.of(trajectory(sim), siteIds(sim))) {
            assertProblem(as(Caller.BOB).get(path), 413, ProblemType.TOO_LARGE);
        }
        use(install(NFSIM));   // 239 bytes
        KeyValue nfsim = bobsSimulation();
        assertProblem(as(Caller.BOB).get(species(nfsim)), 413, ProblemType.TOO_LARGE);
        reservations = limits(1L << 24, 100_000L, 1_000L);
        as(Caller.BOB).get(species(nfsim)).then().statusCode(200);
        assertReservationsReleased();
    }

    /** An anonymous caller is held to the anonymous share (D20-6): a file over it is 413 "sign in"; signed in, 200. */
    @Test
    public void anAnonymousFileOverTheShareIs413SignIn() throws Exception {
        store.setAnonymousInflightBytesForTesting(1_000L);
        reservations = limits(1L << 24, 100_000L, 256L << 20);
        KeyValue sim = simulation(DatasetInfoResourceTest.Reach.OTHER_PUBLIC);
        Response anonymous = as(Caller.ANONYMOUS).get(trajectory(sim));
        assertProblem(anonymous, 413, ProblemType.TOO_LARGE);
        assertTrue(anonymous.path("detail").toString().contains("Sign in"), anonymous.asString());
        as(Caller.ANONYMOUS).get(siteIds(sim)).then().statusCode(200);   // 360 bytes: within the share
        as(Caller.BOB).get(trajectory(sim)).then().statusCode(200);
        assertReservationsReleased();
    }

    // ------------------------------------------------------------------ ETag revalidation (§5.5)

    /** {@code 304} per representation without reading the table; the other representation does not match. */
    @Test
    public void eachRepresentationAnswers304ForItsETagWithoutReadingTheTable() throws Exception {
        KeyValue sim = bobsSimulation();
        for (String t : List.of("values", "cluster-mean")) {
            String path = table(sim, 0, t);
            for (String type : List.of("application/json", ARROW)) {
                String etag = as(Caller.BOB, false).accept(type).get(path).then().statusCode(200).extract().header("ETag");
                storage.refuseTableReads = true;
                try {
                    as(Caller.BOB).accept(type).header("If-None-Match", etag).get(path).then().statusCode(304)
                            .header("ETag", equalTo(etag)).header("Cache-Control", equalTo(DatasetInfoResource.CACHE_CONTROL))
                            .header("Vary", equalTo(MeshResource.VARY)).body(emptyString());
                } finally {
                    storage.refuseTableReads = false;
                }
                String other = type.equals(ARROW) ? "application/json" : ARROW;
                as(Caller.BOB, false).accept(other).header("If-None-Match", etag).get(path).then().statusCode(200);
            }
        }
        for (String path : List.of(trajectory(sim), siteIds(sim))) {
            String etag = as(Caller.BOB).get(path).then().statusCode(200).extract().header("ETag");
            as(Caller.BOB).header("If-None-Match", etag).get(path).then().statusCode(304).header("ETag", equalTo(etag));
            as(Caller.BOB).header("If-None-Match", "*").get(path).then().statusCode(304);
        }
        as(Caller.BOB).header("If-None-Match", "*").get(table(sim, 0, "values")).then().statusCode(304);
        assertReservationsReleased();
    }

    /** A table's ETag changes when its file or {@code .functions} changes, and only its own table's. */
    @Test
    public void theETagChangesWhenTheTablesFileChanges() throws Exception {
        KeyValue sim = bobsSimulation();
        String values = as(Caller.BOB).get(table(sim, 0, "values")).then().statusCode(200).extract().header("ETag");
        String mean = as(Caller.BOB).get(table(sim, 0, "mean")).then().statusCode(200).extract().header("ETag");
        String viewer = as(Caller.BOB).get(trajectory(sim)).then().statusCode(200).extract().header("ETag");
        File avg = storage.file("_Avg.ida");
        assertTrue(avg.setLastModified(avg.lastModified() + 60_000));
        store.clearCachesForTesting();
        as(Caller.BOB).header("If-None-Match", values).get(table(sim, 0, "values")).then().statusCode(304);
        assertNotEquals(mean, as(Caller.BOB).header("If-None-Match", mean).get(table(sim, 0, "mean")).then().statusCode(200)
                .extract().header("ETag"));
        File functions = storage.file(".functions");
        assertTrue(functions.setLastModified(functions.lastModified() + 60_000));
        store.clearCachesForTesting();
        as(Caller.BOB).header("If-None-Match", values).get(table(sim, 0, "values")).then().statusCode(200);
        as(Caller.BOB).header("If-None-Match", viewer).get(trajectory(sim)).then().statusCode(304);
        File view = storage.file("_VIEW_Run0.txt");
        Files.writeString(view.toPath(), Files.readString(view.toPath()) + "\n");
        as(Caller.BOB).header("If-None-Match", viewer).get(trajectory(sim)).then().statusCode(200);
        assertReservationsReleased();
    }

    /** The batch files are part of the results' version: a batch table appearing changes info's ETag and its list. */
    @Test
    public void infosVersionCoversTheBatchFiles() throws Exception {
        File overall = storage.file("_clusters_overall.csv");
        byte[] content = Files.readAllBytes(overall.toPath());
        assertTrue(overall.delete());
        store.clearCachesForTesting();
        KeyValue sim = bobsSimulation();
        Response before = as(Caller.BOB).get(DatasetInfoResourceTest.info(sim, 0));
        String etag = before.then().statusCode(200).extract().header("ETag");
        assertTrue(!objectMapper.readValue(before.asString(), DatasetInfo.class).outputs().tables()
                .contains(NonSpatialTableId.CLUSTER_OVERALL));
        assertProblem(as(Caller.BOB).get(table(sim, 0, "cluster-overall")), 404, ProblemType.NOT_FOUND);
        Files.write(overall.toPath(), content);
        Response after = as(Caller.BOB).header("If-None-Match", etag).get(DatasetInfoResourceTest.info(sim, 0));
        after.then().statusCode(200);
        assertTrue(objectMapper.readValue(after.asString(), DatasetInfo.class).outputs().tables()
                .contains(NonSpatialTableId.CLUSTER_OVERALL));
        as(Caller.BOB).get(table(sim, 0, "cluster-overall")).then().statusCode(200);
    }

    @Test
    public void aClientsJsonTableReadsNaNAndInfinityAsStrings() throws Exception {
        // the batch's log_free function is NaN in some rows, but functions carry no values: a stored NaN instead
        File ida = storage.file("_Std.ida");
        List<String> lines = new ArrayList<>(Files.readAllLines(ida.toPath()));
        String[] cells = lines.get(1).trim().split("\\s+");
        cells[1] = "NaN";
        cells[2] = "Infinity";
        lines.set(1, String.join(" ", cells));
        Files.write(ida.toPath(), lines);
        store.clearCachesForTesting();
        KeyValue sim = bobsSimulation();
        String body = as(Caller.BOB).accept("application/json").get(table(sim, 0, "std-dev")).then().statusCode(200)
                .extract().asString();
        assertTrue(body.contains("\"NaN\"") && body.contains("\"Infinity\""), "Float64 strings (style §2.3)");
        NonSpatialTable t = objectMapper.readValue(body, NonSpatialTable.class);
        assertTrue(Double.isNaN(t.columns().get(1).values().get(0)));
        ODESimData rpc = overRpc(storage.rpc().getLangevinBatchResultSet(FIXTURE_OWNER, storage.fixtureId)).getOdeSimDataStd();
        assertNull(difference(rpc, NonSpatialTableMapper.toODESimData(t, storage.fixtureId)));
        assertNull(difference(rpc, NonSpatialTableMapper.toODESimData(arrow(Caller.BOB, table(sim, 0, "std-dev")),
                storage.fixtureId)));
    }

    /** The read never puts the table in the shared {@code Cachetable} (§5.2): the data service's own path would. */
    @Test
    public void theTableReadBypassesTheSharedCachetable() throws Exception {
        Cachetable cache = new Cachetable(20 * Cachetable.minute, 10_000_000L);
        SimulationStorage real = new SimulationStorage(storage.primary, null, cache);
        int before = cache.getCacheStatus().getNumObjects();
        real.read(storage.fixtureId);   // info's read: the dataset, at 2,000 bytes
        int dataset = cache.getCacheStatus().getNumObjects();
        RowColumnResultSet t = real.readTable(storage.fixtureId, NonSpatialTableId.VALUES);
        assertTrue(t.getRowCount() > 0);
        real.readTable(storage.fixtureId, NonSpatialTableId.MEAN);
        assertEquals(dataset, cache.getCacheStatus().getNumObjects(), "the tables add nothing to the Cachetable");
        assertTrue(dataset > before);
        // negative control: the data service's getODEDataBlock caches the block in the same Cachetable
        new DataSetControllerImpl(cache, storage.primary, storage.primary).getODEDataBlock(storage.fixtureId);
        assertTrue(cache.getCacheStatus().getNumObjects() > dataset, "RPC's reader caches the block");
    }

    // ------------------------------------------------------------------ helpers for the access matrix

    /** {@code getODEData} over the current fixture. */
    private static ODESimData rpcValuesOf(FixtureStorage s) throws Exception {
        return s.rpc().getODEData(FIXTURE_OWNER, s.fixtureId);
    }
}
