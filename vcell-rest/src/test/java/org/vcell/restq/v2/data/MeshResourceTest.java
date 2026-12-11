package org.vcell.restq.v2.data;

import org.junit.jupiter.api.parallel.ResourceLock;
import org.vcell.util.document.SimResampleInfoProvider;
import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.emptyString;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.nullValue;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;

import cbit.vcell.biomodel.BioModel;
import cbit.vcell.modeldb.DatabaseServerImpl;
import cbit.vcell.mongodb.VCMongoMessage;
import cbit.vcell.resource.PropertyLoader;
import cbit.vcell.server.SimulationJobStatus.SchedulerStatus;
import cbit.vcell.simdata.Cachetable;
import cbit.vcell.simdata.DataServerImpl;
import cbit.vcell.simdata.DataSetControllerImpl;
import cbit.vcell.solver.VCSimulationDataIdentifier;
import cbit.vcell.solver.VCSimulationIdentifier;
import cbit.vcell.solvers.CartesianMesh;
import cbit.vcell.solvers.CartesianMeshFactory;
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
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.vcell.api.dto.data.DatasetInfo;
import org.vcell.api.dto.data.Mesh;
import org.vcell.api.dto.data.MeshMembraneElements;
import org.vcell.api.dto.data.MeshVolumeElements;
import org.vcell.api.dto.problem.FieldError;
import org.vcell.api.dto.problem.ProblemType;
import org.vcell.api.mapping.arrow.ArrowStream;
import org.vcell.api.mapping.data.FieldValuesMapper;
import org.vcell.api.mapping.data.MeshMapper;
import org.vcell.restq.TestEndpointUtils;
import org.vcell.restq.TestEndpointUtils.TestOIDCUsers;
import org.vcell.restq.config.CDIVCellConfigProvider;
import org.vcell.restq.db.AgroalConnectionFactory;
import org.vcell.restq.services.BioModelRestService;
import org.vcell.restq.v2.simulations.SimulationJobRows;
import org.vcell.util.DataAccessException;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.User;
import org.vcell.util.document.VersionableType;

/**
 * HTTP-level tests of the mesh endpoints (docs/api-v2-field-values-mesh-design.md §2.1 #4-#6, §7.2, §7.3; build step 5):
 * {@code GET …/meshes/{meshId}}, {@code …/volume-elements} and {@code …/membrane-elements}: the access matrix of the
 * first design (§2.5) on all three; every error with its problem type; {@code ETag} revalidation; both representations
 * of the tables, Arrow read back through {@code MeshMapper} with its row-count check; the memory reservation released
 * when each response ends; and, over HTTP, the mesh the desktop rebuilds from the three answers equal to what RPC
 * {@code getMesh} answers for every finite volume fixture. Every response is validated against tools/openapi.yaml.
 *
 * <p>Storage is the repository's result fixtures through {@link FixtureStorage}, which answers every dataset with one
 * fixture's files, so the access rows can use the test database's own simulations.
 */
@QuarkusTest
@ResourceLock("arrowAllocator")
public class MeshResourceTest {

    static final User NAGIOS = TestEndpointUtils.vcellNagiosUser;
    static final User OTHER_OWNER = TestEndpointUtils.randomUser;
    static final String SITE = "TEST2";
    static final User FIXTURE_OWNER = new User("schaff", new KeyValue("17"));
    static final String ARROW = ArrowStream.MEDIA_TYPE;

    private static final Path CORE = Paths.get("../vcell-core/src/test/resources");
    private static final Path CLIENT = Paths.get("../vcell-client/src/test/resources/org/vcell/client/viz");

    static final String[] FV_2D_15 = {CORE.resolve("simdata/n5/ezequiel23").toString(), "597714292"};
    static final String[] FV_2D_101 = {CORE.resolve("simdata/temp").toString(), "1771409053"};
    static final String[] FV_3D_MEMBRANE = {CORE.resolve("simdata/MembraneFrap3D").toString(), "956955326"};
    static final String[] FV_3D_PARTICLES = {CLIENT.resolve("fv").toString(), "1000"};
    static final String[] CHOMBO = {CORE.resolve("org/vcell/vis/chombo").toString(), "104116603"};
    static final String[] MOVING_BOUNDARY = {CLIENT.resolve("mb").toString(), "1737498523"};
    /** A moving boundary run with a moving point object (FM-20): point variables posX and posY. */
    static final String[] MOVING_BOUNDARY_POINT = {CORE.resolve("cbit/vcell/simdata/fields/mb_point_1005").toString(), "1005"};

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

    /** Not {@code @TempDir}: Quarkus has not injected one when {@code @BeforeEach} runs. */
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
        root = Files.createTempDirectory("mesh-resource-test");
        cleanupData();
        rows = new SimulationJobRows(agroalConnectionFactory);
        store.clearCachesForTesting();
        // a field reader of the configured limits, so the test can watch the shared reservations
        reservations = store.setFieldLimitsForTesting(256L << 20, 64L << 20, 1L << 24, ArrowStream.DEFAULT_BATCH_VALUES)
                .reservations();
        store.setMeshLimitsForTesting(null, null, null);
        storage = install(FV_3D_MEMBRANE);
        previousStorage = store.setStorageForTesting(storage);
    }

    @AfterEach
    public void cleanup() throws Exception {
        store.setStorageForTesting(previousStorage);
        store.setFieldLimitsForTesting(null, null, null, null);
        store.setMeshLimitsForTesting(null, null, null);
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

    // ------------------------------------------------------------------ fixtures

    /** A fixture's files under {@code root/<n>/primary/schaff}, answered for every dataset. */
    private FixtureStorage install(String[] fixture) throws Exception {
        Path base = Files.createDirectories(root.resolve("s" + (++documents)));
        Path primary = Files.createDirectories(base.resolve("primary"));
        Path userDir = Files.createDirectories(primary.resolve(FIXTURE_OWNER.getName()));
        try (Stream<Path> files = Files.list(Paths.get(fixture[0]))) {
            for (Path p : (Iterable<Path>) files::iterator) {
                if (Files.isRegularFile(p) && p.getFileName().toString().startsWith("SimID_" + fixture[1] + "_")) {
                    Files.copy(p, userDir.resolve(p.getFileName().toString()));
                }
            }
        }
        return new FixtureStorage(primary.toFile(), fixture[1]);
    }

    /**
     * Storage that answers every dataset with one fixture's files (job 0 of the fixture's simulation, under its owner):
     * a real {@link SimulationStorage}, its {@code Cachetable} shared with an RPC controller over the same files.
     */
    static final class FixtureStorage implements DatasetStorage {
        final File primary;
        final VCSimulationDataIdentifier fixtureId;
        final Cachetable cachetable = new Cachetable(20 * Cachetable.minute, 10_000_000L);
        final SimulationStorage real;
        final AtomicInteger touched = new AtomicInteger();
        /** When set, {@link #mesh} waits for it (a slow storage read), uninterruptibly. */
        volatile CountDownLatch meshGate;
        /** Signalled when {@link #mesh} starts waiting on {@link #meshGate}. */
        final CountDownLatch meshWaiting = new CountDownLatch(1);
        /** When set, {@link #mesh} throws it (the mesh file changed between the metadata read and the mesh read). */
        volatile DataAccessException meshFailure;
        /** Answers the results as having no saved time yet. */
        volatile boolean noSavedTimes;
        /** When set, changes the metadata {@link #read} answers (a variable the fixture does not have). */
        volatile java.util.function.UnaryOperator<StoredMetadata> metadataEdit;

        FixtureStorage(File primary, String simKey) throws Exception {
            this.primary = primary;
            this.fixtureId = new VCSimulationDataIdentifier(new VCSimulationIdentifier(new KeyValue(simKey), FIXTURE_OWNER), 0);
            this.real = new SimulationStorage(primary, null, cachetable);
        }

        /** What RPC {@code getMesh} answers for the fixture, after Java serialization: what the desktop holds today. */
        CartesianMesh rpcMesh() throws Exception {
            DataServerImpl rpc = new DataServerImpl(new DataSetControllerImpl(cachetable, primary, primary), null);
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            try (ObjectOutputStream oos = new ObjectOutputStream(bos)) {
                oos.writeObject(rpc.getMesh(FIXTURE_OWNER, fixtureId));
            }
            try (ObjectInputStream ois = new ObjectInputStream(new ByteArrayInputStream(bos.toByteArray()))) {
                CartesianMesh mesh = (CartesianMesh) ois.readObject();
                mesh.getMembraneElements();
                return mesh;
            }
        }

        File file(String suffix) {
            return new File(new File(primary, FIXTURE_OWNER.getName()), "SimID_" + fixtureId.getSimulationKey() + "_0_" + suffix);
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
            StoredMetadata m = real.read(fixtureId);
            m = noSavedTimes ? new StoredMetadata(m.format, new double[0], m.identifiers, m.functions, m.particles,
                    m.nfsimMolecularConfigurations) : m;
            java.util.function.UnaryOperator<StoredMetadata> edit = metadataEdit;
            return edit == null ? m : edit.apply(m);
        }

        @Override
        public CartesianMesh mesh(SimResampleInfoProvider id) throws DataAccessException {
            touched.incrementAndGet();
            CountDownLatch gate = meshGate;
            if (gate != null) {
                meshWaiting.countDown();
                while (true) {
                    try {
                        gate.await();
                        break;
                    } catch (InterruptedException ignored) {
                        // as a hard mount
                    }
                }
            }
            DataAccessException failure = meshFailure;
            if (failure != null) {
                throw failure;
            }
            return real.mesh(fixtureId);
        }

        @Override
        public String meshFingerprint(SimResampleInfoProvider id) {
            touched.incrementAndGet();
            return real.meshFingerprint(fixtureId);
        }

        /** Time series, statistics and line scans read (docs/api-v2-time-series-design.md, build step 4). */
        final AtomicInteger timeSeriesReads = new AtomicInteger();
        /** When set, reading a time series or line scan fails the test's request: the caps come before reading. */
        volatile boolean refuseTimeSeriesReads;

        @Override
        public TimeSeriesPlan timeSeriesPlan(SimResampleInfoProvider id, org.vcell.util.document.TimeSeriesJobSpec spec,
                                             int numTimes, cbit.vcell.solver.AnnotatedFunction[] clientFunctions)
                throws DataAccessException {
            touched.incrementAndGet();
            return real.timeSeriesPlan(fixtureId, spec, numTimes, clientFunctions);
        }

        @Override
        public org.vcell.util.document.TimeSeriesJobResults timeSeries(SimResampleInfoProvider id,
                org.vcell.util.document.TimeSeriesJobSpec spec, cbit.vcell.solver.AnnotatedFunction[] clientFunctions,
                cbit.vcell.simdata.DataSetControllerImpl.TimeSeriesRule rule) throws DataAccessException {
            touched.incrementAndGet();
            timeSeriesReads.incrementAndGet();
            if (refuseTimeSeriesReads) {
                throw new AssertionError("a time series was read");
            }
            return real.timeSeries(fixtureId, spec, clientFunctions, rule);
        }

        @Override
        public double[] lineScan(SimResampleInfoProvider id, String variable, double time, boolean volumeSelection,
                                 cbit.vcell.math.VariableType selectionType, int[] sampledIndexes, int[] crossings,
                                 cbit.vcell.solver.AnnotatedFunction[] clientFunctions) throws DataAccessException {
            touched.incrementAndGet();
            timeSeriesReads.incrementAndGet();
            if (refuseTimeSeriesReads) {
                throw new AssertionError("a line scan was read");
            }
            return real.lineScan(fixtureId, variable, time, volumeSelection, selectionType, sampledIndexes, crossings,
                    clientFunctions);
        }

        /** M1: the Chombo fixture's {@code .mesh.hdf5}, which the desktop reads whatever the 3D viewer data switch says. */
        @Override
        public File chomboMeshFile(SimResampleInfoProvider id) {
            touched.incrementAndGet();
            return real.chomboMeshFile(fixtureId);
        }

        /** Field blocks read (field values, step 6). */
        final AtomicInteger fieldReads = new AtomicInteger();
        /** When set, reading a field block fails the test's request (a storage stand-in that must not be read). */
        volatile boolean refuseFieldReads;

        @Override
        public String timeFingerprint(SimResampleInfoProvider id, double time, boolean function) throws DataAccessException {
            touched.incrementAndGet();
            return real.timeFingerprint(fixtureId, time, function);
        }

        @Override
        public FieldDataInputs fieldDataInputs(SimResampleInfoProvider id,
                                               java.util.List<cbit.vcell.field.FieldFunctionArguments> calls)
                throws DataAccessException {
            touched.incrementAndGet();
            return real.fieldDataInputs(fixtureId, calls);
        }

        @Override
        public DatasetStorage.StoredField readField(SimResampleInfoProvider id, String variable, double time, boolean function)
                throws DataAccessException {
            touched.incrementAndGet();
            fieldReads.incrementAndGet();
            if (refuseFieldReads) {
                throw new AssertionError("the field's block was read: " + variable + " at " + time);
            }
            return real.readField(fixtureId, variable, time, function);
        }

        @Override
        public DatasetStorage.StoredField readField(SimResampleInfoProvider id, String variable, double time,
                                                       cbit.vcell.solver.AnnotatedFunction[] clientFunctions) throws DataAccessException {
            touched.incrementAndGet();
            fieldReads.incrementAndGet();
            if (refuseFieldReads) {
                throw new AssertionError("the field's block was read: " + variable + " at " + time);
            }
            return real.readField(fixtureId, variable, time, clientFunctions);
        }

        /** Particle files read (particles, step 8). */
        final AtomicInteger particleReads = new AtomicInteger();
        /** When set, {@link #readParticles} waits for it (a slow storage read), uninterruptibly. */
        volatile CountDownLatch particleGate;
        /** Signalled when {@link #readParticles} starts waiting on {@link #particleGate}. */
        final CountDownLatch particleWaiting = new CountDownLatch(1);

        @Override
        public ParticleFile particleFile(SimResampleInfoProvider id, double time) throws DataAccessException {
            touched.incrementAndGet();
            return real.particleFile(fixtureId, time);
        }

        @Override
        public void readParticles(SimResampleInfoProvider id, double time,
                                  cbit.vcell.simdata.ParticleDataBlock.ParticleSink sink) throws DataAccessException {
            touched.incrementAndGet();
            particleReads.incrementAndGet();
            CountDownLatch gate = particleGate;
            if (gate != null) {
                particleWaiting.countDown();
                while (true) {
                    try {
                        gate.await();
                        break;
                    } catch (InterruptedException ignored) {
                        // as a hard mount
                    }
                }
            }
            real.readParticles(fixtureId, time, sink);
        }
    }

    // ------------------------------------------------------------------ callers and documents

    enum Caller { ANONYMOUS, UNLINKED_LOGIN, BOB, ALICE }

    /** A request as {@code caller}, its response validated against tools/openapi.yaml. */
    private RequestSpecification as(Caller caller) throws Exception {
        return as(caller, true);
    }

    /**
     * A request as {@code caller}; {@code validated} adds the OpenAPI filter. An Arrow body is read without it: the
     * filter reads the body as text, which mangles binary (its status, type and headers are checked by validated
     * requests of the same URL).
     */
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

    /** The bytes of an Arrow response, read without the validation filter. */
    private byte[] arrowBytes(String path) throws Exception {
        Response r = as(Caller.BOB, false).accept(ARROW).get(path);
        r.then().statusCode(200).contentType(ARROW);
        return r.asByteArray();
    }

    record Doc(KeyValue docKey, KeyValue simKey, User owner) {
    }

    private DatabaseServerImpl databaseServer() throws Exception {
        return new DatabaseServerImpl(agroalConnectionFactory, agroalConnectionFactory.getKeyFactory());
    }

    private Doc bioModel(User owner) throws Exception {
        BioModel model = TestEndpointUtils.getTestBioModel();
        model.setName("MeshModel" + (++documents));
        BioModel saved = bioModelRestService.save(owner, XmlHelper.bioModelToXML(model), null, null);
        KeyValue[] sims = bioModelRestService.getBioModelRep(saved.getVersion().getVersionKey(), owner).getSimKeyList();
        return new Doc(saved.getVersion().getVersionKey(), sims[0], owner);
    }

    private void setParent(KeyValue child, KeyValue parent) throws Exception {
        try (Connection con = agroalConnectionFactory.getConnection(new Object());
             PreparedStatement ps = con.prepareStatement("UPDATE vc_simulation SET parentSimRef = ? WHERE id = ?")) {
            ps.setLong(1, Long.parseLong(parent.toString()));
            ps.setLong(2, Long.parseLong(child.toString()));
            assertEquals(1, ps.executeUpdate());
            con.commit();
        }
    }

    private void unlink(KeyValue sim) throws Exception {
        try (Connection con = agroalConnectionFactory.getConnection(new Object());
             PreparedStatement ps = con.prepareStatement("DELETE FROM vc_biomodelsim WHERE simRef = ?")) {
            ps.setLong(1, Long.parseLong(sim.toString()));
            assertEquals(1, ps.executeUpdate());
            con.commit();
        }
    }

    private void ranWithData(User owner, KeyValue sim) throws Exception {
        rows.insert(owner, sim, 0, 16, SimulationJobRows.DAY1, SchedulerStatus.COMPLETED, SITE, "nodeA", true);
    }

    /** bob's own simulation, in a private BioModel, with a completed job 0 that has data. */
    private KeyValue bobsSimulation() throws Exception {
        return simulation(DatasetInfoResourceTest.Reach.OWN_PRIVATE);
    }

    /** As {@code DatasetInfoResourceTest}'s rows: the simulation the path names, reached as the row says. */
    private KeyValue simulation(DatasetInfoResourceTest.Reach reach) throws Exception {
        boolean own = reach == DatasetInfoResourceTest.Reach.OWN_PRIVATE || reach == DatasetInfoResourceTest.Reach.OWN_UNLINKED;
        Doc doc = bioModel(own ? NAGIOS : OTHER_OWNER);
        switch (reach) {
            case OWN_UNLINKED -> unlink(doc.simKey());
            case OTHER_SHARED_WITH_BOB -> databaseServer().groupAddUser(doc.owner(), VersionableType.BioModelMetaData,
                    doc.docKey(), NAGIOS.getName(), false);
            case OTHER_PUBLIC -> databaseServer().groupSetPublic(doc.owner(), VersionableType.BioModelMetaData, doc.docKey());
            case OTHER_PARENT_OF_PUBLIC_CHILD, OTHER_PARENT_OF_CROSS_OWNER_PUBLIC_CHILD -> {
                Doc child = bioModel(reach == DatasetInfoResourceTest.Reach.OTHER_PARENT_OF_PUBLIC_CHILD ? OTHER_OWNER : NAGIOS);
                databaseServer().groupSetPublic(child.owner(), VersionableType.BioModelMetaData, child.docKey());
                setParent(child.simKey(), doc.simKey());
            }
            default -> { }
        }
        ranWithData(doc.owner(), doc.simKey());
        return doc.simKey();
    }

    static String mesh(Object sim, Object job, String meshId) {
        return "/api/v2/data/simulations/" + sim + "/jobs/" + job + "/meshes/" + meshId;
    }

    static String volume(Object sim) {
        return mesh(sim, 0, "0") + "/volume-elements";
    }

    static String membrane(Object sim, String columns) {
        return mesh(sim, 0, "0") + "/membrane-elements" + (columns == null ? "" : "?columns=" + columns);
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

    // ------------------------------------------------------------------ the access matrix (first design §2.5)

    static Stream<Arguments> accessMatrix() {
        return DatasetInfoResourceTest.accessMatrix();
    }

    /** Each row against all three endpoints: the same resolution answers each, before any storage read. */
    @ParameterizedTest(name = "{0} -> {3}")
    @MethodSource("accessMatrix")
    public void accessMatrix(String row, DatasetInfoResourceTest.Caller caller, DatasetInfoResourceTest.Reach reach,
                             int status) throws Exception {
        KeyValue sim = simulation(reach);
        Caller c = Caller.valueOf(caller.name());
        for (String path : List.of(mesh(sim, 0, "0"), volume(sim), membrane(sim, "inside,outside,region"))) {
            Response response = as(c).get(path);
            if (status == 404) {
                assertProblem(response, 404, ProblemType.NOT_FOUND);
                continue;
            }
            response.then().statusCode(200).contentType("application/json")
                    .header("Cache-Control", equalTo(DatasetInfoResource.CACHE_CONTROL))
                    .header("Vary", equalTo(MeshResource.VARY))
                    .body("meshId", equalTo("0"));
        }
        if (status == 404) {
            assertEquals(0, storage.touched.get(), row + ": a refused read never touches storage");
        }
        assertReservationsReleased();
    }

    /**
     * Row of the access matrix for the anonymous byte share (docs/api-v2-anonymous-limits-design.md §3.3, D20-6): an
     * element table needing more than the anonymous share (here 1,000 bytes; 96 MB by default) is {@code 413 too-large}
     * with "sign in" for an anonymous caller and an unlinked login, and is read by a linked user. The structure reserves
     * no bytes, so it is read by every row.
     */
    @ParameterizedTest(name = "{0}, over the anonymous byte share -> anonymous share {3}")
    @MethodSource("org.vcell.restq.v2.data.DatasetInfoResourceTest#anonymousShareMatrix")
    public void anonymousByteShareMatrix(String row, DatasetInfoResourceTest.Caller caller, DatasetInfoResourceTest.Reach reach,
                                         boolean anonymousShare) throws Exception {
        store.setAnonymousInflightBytesForTesting(1_000L);
        try {
            reservations = store.setFieldLimitsForTesting(256L << 20, 64L << 20, 1L << 24, ArrowStream.DEFAULT_BATCH_VALUES)
                    .reservations();
        } finally {
            store.setAnonymousInflightBytesForTesting(null);
        }
        KeyValue sim = simulation(reach);
        Caller c = Caller.valueOf(caller.name());
        as(c).get(mesh(sim, 0, "0")).then().statusCode(200);
        for (String path : List.of(volume(sim), membrane(sim, "inside,outside,region"))) {
            Response response = as(c).get(path);
            if (anonymousShare) {
                assertProblem(response, 413, ProblemType.TOO_LARGE);
                assertTrue(response.path("detail").toString().contains("Sign in"), row + ": " + response.path("detail"));
            } else {
                response.then().statusCode(200).body("meshId", equalTo("0"));
            }
        }
        assertReservationsReleased();
        assertEquals(0, reservations.anonymousReservedBytes());
    }

    // ------------------------------------------------------------------ the answers

    @Test
    public void theStructureIsTheMeshsRegionsAndGrid() throws Exception {
        KeyValue sim = bobsSimulation();
        Response response = as(Caller.BOB).get(mesh(sim, 0, "0"));
        response.then().statusCode(200).contentType("application/json")
                .body("kind", equalTo("cartesian"))
                .body("dimension", equalTo(3))
                .body("size", equalTo(List.of(21, 21, 21)))
                .body("elementCenters", equalTo("nodes"))
                .body("volumeElementCount", equalTo(9261))
                .body("membraneElementCount", equalTo(1158));
        assertEquals("\"" + response.path("meshVersion") + "\"", response.header("ETag"), "the ETag is the meshVersion");
        // info lists it
        as(Caller.BOB).get(DatasetInfoResourceTest.info(sim, 0)).then().statusCode(200)
                .body("dimension", equalTo(3)).body("lengthUnit", equalTo("um"))
                .body("meshes[0].meshId", equalTo("0")).body("meshes[0].kind", equalTo("cartesian"))
                .body("meshes[0].fromTimeIndex", equalTo(0));
    }

    @Test
    public void theMembraneTableHasOnlyTheColumnsAskedFor() throws Exception {
        KeyValue sim = bobsSimulation();
        Response response = as(Caller.BOB).get(membrane(sim, "region,inside,outside"));
        response.then().statusCode(200)
                .body("count", equalTo(1158)).body("inside.size()", equalTo(1158))
                .body("outside.size()", equalTo(1158)).body("region.size()", equalTo(1158))
                .body("area", nullValue()).body("n0", nullValue()).body("centroidX", nullValue());
        String meshVersion = as(Caller.BOB).get(mesh(sim, 0, "0")).path("meshVersion");
        assertEquals(meshVersion, (String) response.path("meshVersion"), "a table names the mesh's version");
        // the same columns in another order, or in two parameters, are the same representation
        assertEquals(response.header("ETag"), as(Caller.BOB).get(membrane(sim, "inside,outside,region")).header("ETag"));
        assertEquals(response.header("ETag"), as(Caller.BOB).get(membrane(sim, "inside&columns=outside,region")).header("ETag"));
        assertReservationsReleased();
    }

    @Test
    public void theArrowFormIsTheSameTable() throws Exception {
        KeyValue sim = bobsSimulation();
        for (String path : List.of(volume(sim), membrane(sim, String.join(",", MeshMapper.MEMBRANE_COLUMNS)))) {
            Response json = as(Caller.BOB).accept("application/json").get(path);
            Response arrow = as(Caller.BOB).accept(ARROW).get(path);
            arrow.then().statusCode(200).contentType(ARROW).header("Vary", equalTo(MeshResource.VARY));
            assertNotEquals(json.header("ETag"), arrow.header("ETag"), "one URL, two representations");
            byte[] bytes = arrowBytes(path);
            if (path.contains("volume")) {
                assertEquals(objectMapper.readValue(json.asString(), MeshVolumeElements.class),
                        MeshMapper.volumeElementsFromArrow(new ByteArrayInputStream(bytes)));
            } else {
                assertEquals(objectMapper.readValue(json.asString(), MeshMembraneElements.class),
                        MeshMapper.membraneElementsFromArrow(new ByteArrayInputStream(bytes)));
            }
            // gzip when asked
            as(Caller.BOB).accept(ARROW).header("Accept-Encoding", "gzip").get(path).then().statusCode(200)
                    .header("Content-Encoding", equalTo("gzip"));
        }
        assertReservationsReleased();
    }

    /**
     * For every {@code Accept} (ties, wildcards, {@code q=0}, garbage; #2407 review), the body is what its
     * {@code Content-Type} says, in the form {@code BulkRepresentations} chose, or the answer is 406: the endpoint and
     * RESTEasy Reactive's writer selection negotiate alike.
     */
    @Test
    public void everyAcceptGetsTheBodyItsContentTypeSays() throws Exception {
        KeyValue sim = bobsSimulation();
        for (String path : List.of(volume(sim), membrane(sim, "inside,outside,region"))) {
            for (String accept : org.vcell.restq.v2.arrow.BulkRepresentationsTest.HEADERS) {
                RequestSpecification spec = as(Caller.BOB, false);
                Response r = accept.isEmpty() ? spec.get(path) : spec.header("Accept", accept).get(path);
                org.vcell.restq.v2.arrow.BulkRepresentations.Form form = org.vcell.restq.v2.arrow.BulkRepresentations.choose(accept);
                String what = path + " Accept: " + accept;
                if (form == null) {
                    assertEquals(406, r.statusCode(), what);
                    continue;
                }
                assertEquals(200, r.statusCode(), what);
                byte[] body = r.asByteArray();
                if (form == org.vcell.restq.v2.arrow.BulkRepresentations.Form.ARROW) {
                    assertTrue(r.contentType().startsWith(ARROW), what + ": " + r.contentType());
                    int rows = path.contains("volume")
                            ? MeshMapper.volumeElementsFromArrow(new ByteArrayInputStream(body)).count()
                            : MeshMapper.membraneElementsFromArrow(new ByteArrayInputStream(body)).count();
                    assertTrue(rows > 0, what);
                } else {
                    assertTrue(r.contentType().startsWith("application/json"), what + ": " + r.contentType());
                    assertEquals("0", objectMapper.readTree(body).get("meshId").asText(), what);
                }
            }
        }
        assertReservationsReleased();
    }

    // ------------------------------------------------------------------ equivalence with RPC over HTTP (§7.3 D5)

    static Stream<String> finiteVolume() {
        return Stream.of("FV_2D_15", "FV_2D_101", "FV_3D_MEMBRANE", "FV_3D_PARTICLES");
    }

    @ParameterizedTest
    @MethodSource("finiteVolume")
    public void theMeshTheDesktopRebuildsOverHttpIsTheMeshRpcAnswers(String name) throws Exception {
        String[] fixture = switch (name) {
            case "FV_2D_15" -> FV_2D_15;
            case "FV_2D_101" -> FV_2D_101;
            case "FV_3D_MEMBRANE" -> FV_3D_MEMBRANE;
            default -> FV_3D_PARTICLES;
        };
        storage = install(fixture);
        store.setStorageForTesting(storage);
        KeyValue sim = bobsSimulation();
        CartesianMesh rpc = storage.rpcMesh();
        Mesh mesh = objectMapper.readValue(as(Caller.BOB).get(mesh(sim, 0, "0")).then().statusCode(200).extract().asString(), Mesh.class);
        String all = String.join(",", MeshMapper.MEMBRANE_COLUMNS);
        // JSON
        CartesianMesh fromJson = MeshMapper.toCartesianMesh(mesh,
                objectMapper.readValue(as(Caller.BOB).get(volume(sim)).asString(), MeshVolumeElements.class),
                objectMapper.readValue(as(Caller.BOB).get(membrane(sim, all)).asString(), MeshMembraneElements.class));
        // Arrow
        CartesianMesh fromArrow = MeshMapper.toCartesianMesh(mesh,
                MeshMapper.volumeElementsFromArrow(new ByteArrayInputStream(arrowBytes(volume(sim)))),
                MeshMapper.membraneElementsFromArrow(new ByteArrayInputStream(arrowBytes(membrane(sim, all)))));
        for (CartesianMesh v2 : List.of(fromJson, fromArrow)) {
            assertEquals(CartesianMeshFactory.describe(rpc), CartesianMeshFactory.describe(v2), name);
            assertTrue(rpc.compareEqual(v2), name + ": compareEqual");
        }
        // info's spatial fields are the RPC mesh's
        DatasetInfo info = objectMapper.readValue(as(Caller.BOB).get(DatasetInfoResourceTest.info(sim, 0)).asString(), DatasetInfo.class);
        assertEquals(rpc.getGeometryDimension(), info.dimension());
        assertEquals(List.of(rpc.getExtent().getX(), rpc.getExtent().getY(), rpc.getExtent().getZ()), info.extent());
        assertEquals(List.of(rpc.getOrigin().getX(), rpc.getOrigin().getY(), rpc.getOrigin().getZ()), info.origin());
        assertReservationsReleased();
    }

    @Test
    public void aMovingBoundaryMeshIsServedAsItsGridOnly() throws Exception {
        storage = install(MOVING_BOUNDARY);
        store.setStorageForTesting(storage);
        KeyValue sim = bobsSimulation();
        as(Caller.BOB).get(mesh(sim, 0, "0")).then().statusCode(200)
                .body("kind", equalTo("moving-boundary")).body("elementCenters", equalTo("cell-centers"))
                .body("size", equalTo(List.of(12, 12, 1))).body("volumeRegions.size()", equalTo(0));
        for (String path : List.of(volume(sim), membrane(sim, "inside"))) {
            Response r = as(Caller.BOB).get(path);
            assertProblem(r, 400, ProblemType.VALIDATION_FAILED);
            assertFieldError(r, "meshId", MeshMapper.UNSUPPORTED_MESH);
        }
        assertReservationsReleased();
    }

    // ------------------------------------------------------------------ errors (§2.6)

    @Test
    public void aChomboMeshIsUnsupportedMesh() throws Exception {
        storage = install(CHOMBO);
        store.setStorageForTesting(storage);
        KeyValue sim = bobsSimulation();
        as(Caller.BOB).get(DatasetInfoResourceTest.info(sim, 0)).then().statusCode(200)
                .body("meshes[0].kind", equalTo("chombo"));
        for (String path : List.of(mesh(sim, 0, "0"), volume(sim), membrane(sim, "region"))) {
            Response r = as(Caller.BOB).get(path);
            assertProblem(r, 400, ProblemType.VALIDATION_FAILED);
            assertFieldError(r, "meshId", MeshMapper.UNSUPPORTED_MESH);
        }
    }

    @Test
    public void aMeshTheDatasetDoesNotHaveIsNotFound() throws Exception {
        KeyValue sim = bobsSimulation();
        for (String path : List.of(mesh(sim, 0, "1"), mesh(sim, 0, "1") + "/volume-elements",
                mesh(sim, 0, "x") + "/membrane-elements?columns=inside")) {
            assertProblem(as(Caller.BOB).get(path), 404, ProblemType.NOT_FOUND);
        }
        // non-spatial results have no mesh
        store.setStorageForTesting(new DatasetInfoResourceTest.FixedStorage());
        for (String path : List.of(mesh(sim, 0, "0"), volume(sim), membrane(sim, "inside"))) {
            assertProblem(as(Caller.BOB).get(path), 404, ProblemType.NOT_FOUND);
        }
    }

    @Test
    public void theColumnsParameterHasNoDefault() throws Exception {
        KeyValue sim = bobsSimulation();
        for (String path : List.of(membrane(sim, null), membrane(sim, ""), membrane(sim, ","))) {
            Response r = as(Caller.BOB).get(path);
            assertProblem(r, 400, ProblemType.VALIDATION_FAILED);
            assertFieldError(r, "columns", FieldError.REQUIRED);
        }
        Response unknown = as(Caller.BOB).get(membrane(sim, "inside,volume"));
        assertProblem(unknown, 400, ProblemType.VALIDATION_FAILED);
        assertFieldError(unknown, "columns", FieldValuesMapper.UNKNOWN_NAME);
        assertEquals(0, storage.touched.get(), "a malformed request never touches storage");
    }

    @Test
    public void malformedIdsAreInvalidId() throws Exception {
        for (String path : List.of(mesh("abc", 0, "0"), mesh("123", "-1", "0") + "/volume-elements",
                mesh("0123", 0, "0") + "/membrane-elements?columns=inside")) {
            Response r = as(Caller.ANONYMOUS).get(path);
            assertProblem(r, 400, ProblemType.VALIDATION_FAILED);
            r.then().body("errors[0].code", equalTo(FieldError.INVALID_ID));
        }
    }

    @Test
    public void anUnacceptableTypeIs406() throws Exception {
        KeyValue sim = bobsSimulation();
        as(Caller.BOB).accept("text/csv").get(volume(sim)).then().statusCode(406)
                .contentType(org.vcell.api.dto.problem.Problem.MEDIA_TYPE).body("type", equalTo(ProblemType.ABOUT_BLANK));
    }

    @Test
    public void theJsonFormOverItsCapIs413AndArrowAnswers() throws Exception {
        store.setMeshLimitsForTesting(1L << 24, 5_000L, ArrowStream.DEFAULT_BATCH_VALUES);   // 9,261 volume elements
        KeyValue sim = bobsSimulation();
        Response json = as(Caller.BOB).get(volume(sim));
        assertProblem(json, 413, ProblemType.TOO_LARGE);
        assertTrue(json.path("detail").toString().contains(ARROW), "names the Arrow media type");
        as(Caller.BOB).accept(ARROW).get(volume(sim)).then().statusCode(200).contentType(ARROW);
        // rows times columns: 1,158 rows of 3 columns fit, of 14 do not
        as(Caller.BOB).get(membrane(sim, "inside,outside,region")).then().statusCode(200);
        assertProblem(as(Caller.BOB).get(membrane(sim, String.join(",", MeshMapper.MEMBRANE_COLUMNS))), 413, ProblemType.TOO_LARGE);
        assertReservationsReleased();
    }

    @Test
    public void noJobRowIsNoResultsWithoutTouchingStorage() throws Exception {
        Doc doc = bioModel(NAGIOS);
        store.setStorageForTesting(new SimulationDataStoreTest.UntouchableStorage());
        for (String path : List.of(mesh(doc.simKey(), 0, "0"), volume(doc.simKey()), membrane(doc.simKey(), "inside"))) {
            assertProblem(as(Caller.BOB).get(path), 404, ProblemType.NO_RESULTS);
        }
    }

    @Test
    public void aStalledStorageIs503WithRetryAfter() throws Exception {
        KeyValue sim = bobsSimulation();
        CountDownLatch storageAnswers = new CountDownLatch(1);
        DataStorageWorkers one = new DataStorageWorkers(1, 1, Duration.ofMillis(300), SimulationDataStore.RETRY_AFTER_SECONDS);
        DataStorageWorkers previousWorkers = store.setWorkersForTesting(one);
        store.setStorageForTesting(new SimulationDataStoreTest.StalledStorage(storageAnswers));
        try {
            Response timedOut = as(Caller.BOB).get(volume(sim));
            assertProblem(timedOut, 503, ProblemType.SERVICE_UNAVAILABLE);
            timedOut.then().header("Retry-After", equalTo("30"));
        } finally {
            storageAnswers.countDown();
            store.setWorkersForTesting(previousWorkers);
            one.close();
        }
        assertReservationsReleased();
    }

    @Test
    public void anInvalidTokenIs401() throws Exception {
        KeyValue sim = simulation(DatasetInfoResourceTest.Reach.OTHER_PUBLIC);
        assertProblem(given().filter(DatasetInfoResourceTest.RESPONSES_MATCH_THE_SPEC).auth().oauth2("not-a-valid-token")
                .get(mesh(sim, 0, "0")), 401, ProblemType.NOT_AUTHENTICATED);
    }

    // ------------------------------------------------------------------ ETag revalidation (§5.2, DM-13)

    @Test
    public void eachEndpointAnswers304ForItsETagWithoutReadingTheMesh() throws Exception {
        KeyValue sim = bobsSimulation();
        for (String[] request : new String[][]{{mesh(sim, 0, "0"), "application/json"}, {volume(sim), "application/json"},
                {volume(sim), ARROW}, {membrane(sim, "inside,region"), "application/json"}, {membrane(sim, "inside,region"), ARROW}}) {
            String etag = as(Caller.BOB).accept(request[1]).get(request[0]).then().statusCode(200).extract().header("ETag");
            int before = storage.touched.get();
            CartesianMesh cached = storage.real.mesh(storage.fixtureId);
            as(Caller.BOB).accept(request[1]).header("If-None-Match", etag).get(request[0]).then().statusCode(304)
                    .header("ETag", equalTo(etag)).header("Cache-Control", equalTo(DatasetInfoResource.CACHE_CONTROL))
                    .body(emptyString());
            // the served check reads the cached info (one stat of the dataset for its version), then the mesh files' stats
            assertTrue(storage.touched.get() - before <= 3, request[0] + ": a 304 costs stats and the cached info, "
                    + (storage.touched.get() - before) + " storage calls");
            assertTrue(cached == storage.real.mesh(storage.fixtureId));
            // the other representation does not match this ETag
            String other = request[1].equals(ARROW) ? "application/json" : ARROW;
            if (!request[0].equals(mesh(sim, 0, "0"))) {
                as(Caller.BOB).accept(other).header("If-None-Match", etag).get(request[0]).then().statusCode(200);
            }
        }
        assertReservationsReleased();
    }

    /**
     * #2407 review, bug 3: {@code If-None-Match: *} matches only a representation that exists. An unserved or absent
     * mesh answers as without the header; a served one is 304.
     */
    @Test
    public void ifNoneMatchStarMatchesOnlyAnExistingRepresentation() throws Exception {
        KeyValue sim = bobsSimulation();
        // served: 304
        for (String path : List.of(mesh(sim, 0, "0"), volume(sim), membrane(sim, "inside"))) {
            as(Caller.BOB).header("If-None-Match", "*").get(path).then().statusCode(304);
        }
        assertReservationsReleased();
        // no saved time yet: info lists no mesh
        storage.noSavedTimes = true;
        store.clearCachesForTesting();
        for (String path : List.of(mesh(sim, 0, "0"), volume(sim), membrane(sim, "inside"))) {
            assertProblem(as(Caller.BOB).header("If-None-Match", "*").get(path), 404, ProblemType.NOT_FOUND);
        }
        // non-spatial results
        store.setStorageForTesting(new DatasetInfoResourceTest.FixedStorage());
        store.clearCachesForTesting();
        for (String path : List.of(mesh(sim, 0, "0"), volume(sim), membrane(sim, "inside"))) {
            assertProblem(as(Caller.BOB).header("If-None-Match", "*").get(path), 404, ProblemType.NOT_FOUND);
        }
        // Chombo
        store.setStorageForTesting(install(CHOMBO));
        store.clearCachesForTesting();
        for (String path : List.of(mesh(sim, 0, "0"), volume(sim), membrane(sim, "inside"))) {
            assertProblem(as(Caller.BOB).header("If-None-Match", "*").get(path), 400, ProblemType.VALIDATION_FAILED);
        }
        // moving boundary: its structure exists, its tables do not
        store.setStorageForTesting(install(MOVING_BOUNDARY));
        store.clearCachesForTesting();
        as(Caller.BOB).header("If-None-Match", "*").get(mesh(sim, 0, "0")).then().statusCode(304);
        for (String path : List.of(volume(sim), membrane(sim, "inside"))) {
            assertProblem(as(Caller.BOB).header("If-None-Match", "*").get(path), 400, ProblemType.VALIDATION_FAILED);
        }
        assertReservationsReleased();
    }

    /** #2407 review, bug 3: an ETag issued while a mesh was served does not revalidate once it is not. */
    @Test
    public void anEarlierETagDoesNotRevalidateAMeshNoLongerServed() throws Exception {
        KeyValue sim = bobsSimulation();
        String etag = as(Caller.BOB).get(mesh(sim, 0, "0")).then().statusCode(200).extract().header("ETag");
        storage.noSavedTimes = true;   // same mesh files (same version), but info lists no mesh
        store.clearCachesForTesting();
        assertProblem(as(Caller.BOB).header("If-None-Match", etag).get(mesh(sim, 0, "0")), 404, ProblemType.NOT_FOUND);
    }

    /**
     * #2407 review, risk 2: a client that leaves while its table is read (a slow storage) has already ended its
     * response; the read's reservation must still be released at once, not at the write deadline.
     */
    @Test
    public void aClientGoneDuringTheReadDoesNotKeepItsReservation() throws Exception {
        KeyValue sim = simulation(DatasetInfoResourceTest.Reach.OTHER_PUBLIC);   // anonymous: no token on the socket
        CountDownLatch gate = new CountDownLatch(1);
        storage.meshGate = gate;
        try (java.net.Socket socket = new java.net.Socket("localhost", testPort)) {
            socket.getOutputStream().write(("GET " + volume(sim) + " HTTP/1.1\r\nHost: localhost\r\nAccept: application/json\r\n\r\n")
                    .getBytes(java.nio.charset.StandardCharsets.US_ASCII));
            socket.getOutputStream().flush();
            assertTrue(storage.meshWaiting.await(10, java.util.concurrent.TimeUnit.SECONDS), "the read reached storage");
        }   // the client leaves
        Thread.sleep(500);   // the server sees the connection close
        storage.meshGate = null;
        gate.countDown();    // storage answers; the read reserves the table's memory
        assertReservationsReleased();
    }

    @Test
    public void theETagChangesWhenTheMeshFilesChange() throws Exception {
        KeyValue sim = bobsSimulation();
        String meshTag = as(Caller.BOB).get(mesh(sim, 0, "0")).header("ETag");
        String tableTag = as(Caller.BOB).get(volume(sim)).header("ETag");
        File meshFile = storage.file(".mesh");
        assertTrue(meshFile.setLastModified(meshFile.lastModified() + 10_000));
        Response mesh = as(Caller.BOB).header("If-None-Match", meshTag).get(mesh(sim, 0, "0"));
        mesh.then().statusCode(200);
        assertNotEquals(meshTag, mesh.header("ETag"));
        Response table = as(Caller.BOB).header("If-None-Match", tableTag).get(volume(sim));
        table.then().statusCode(200);
        assertNotEquals(tableTag, table.header("ETag"));
        assertEquals((String) mesh.path("meshVersion"), (String) table.path("meshVersion"));
    }

    @Test
    public void revalidationRunsTheAccessCheck() throws Exception {
        KeyValue sim = simulation(DatasetInfoResourceTest.Reach.OTHER_PRIVATE);
        String etag = as(Caller.ALICE).get(volume(sim)).then().statusCode(200).extract().header("ETag");
        assertProblem(as(Caller.BOB).header("If-None-Match", etag).get(volume(sim)), 404, ProblemType.NOT_FOUND);
        assertProblem(as(Caller.BOB).header("If-None-Match", "*").get(mesh(sim, 0, "0")), 404, ProblemType.NOT_FOUND);
        assertReservationsReleased();
    }
}
