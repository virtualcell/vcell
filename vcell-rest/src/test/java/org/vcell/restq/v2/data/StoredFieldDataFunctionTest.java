package org.vcell.restq.v2.data;

import static io.restassured.RestAssured.given;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardOpenOption;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.time.Duration;
import java.util.BitSet;
import java.util.List;
import java.util.stream.Stream;

import cbit.vcell.biomodel.BioModel;
import cbit.vcell.mongodb.VCMongoMessage;
import cbit.vcell.resource.PropertyLoader;
import cbit.vcell.server.SimulationJobStatus.SchedulerStatus;
import cbit.vcell.simdata.Cachetable;
import cbit.vcell.simdata.DataServerImpl;
import cbit.vcell.simdata.DataSetControllerImpl;
import cbit.vcell.simdata.ExternalDataIdentifierService;
import cbit.vcell.simdata.FunctionEvaluationProbe;
import cbit.vcell.simdata.OutputContext;
import cbit.vcell.solver.AnnotatedFunction;
import cbit.vcell.solvers.CartesianMesh;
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
import org.vcell.api.dto.data.DatasetInfo;
import org.vcell.api.dto.data.DatasetVariable;
import org.vcell.api.dto.data.FieldValues;
import org.vcell.api.dto.data.FieldValuesQuery;
import org.vcell.api.dto.problem.ProblemType;
import org.vcell.api.mapping.arrow.ArrowStream;
import org.vcell.api.mapping.data.FieldValuesMapper;
import org.vcell.restq.TestEndpointUtils;
import org.vcell.restq.TestEndpointUtils.TestOIDCUsers;
import org.vcell.restq.config.CDIVCellConfigProvider;
import org.vcell.restq.db.AgroalConnectionFactory;
import org.vcell.restq.services.BioModelRestService;
import org.vcell.restq.v2.simulations.SimulationJobRows;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.User;

/**
 * A function stored with the results that reads field data ({@code vcField}) through {@code GET …/field-values} (#7)
 * and {@code POST …/field-values/query} (#8): answered, equal to RPC's {@code getSimDataBlock}, within the read's
 * reservation (design §4.3: each distinct {@code vcField} call is one more array). Found in step 7 (#2422, row 7 "Found
 * on the way" (a)): {@code DataSetControllerImpl} looks field data up through a Guice static injection that vcell-rest
 * never made, so these reads were {@code 500}. {@link StoredFieldDataFunctionTest#withoutTheWiringTheReadIs500} is the
 * negative control.
 *
 * <p>The fixture is the 2D finite volume results of {@link MeshResourceTest#FV_2D_101} with one more stored function,
 * {@value #FUNCTION}, reading the results' own {@code RanC_cyt} at times 0 and 1 as field data named
 * {@value #FIELD_NAME}: a {@code vc_externaldata} row of the results' owner whose key is the fixture's simulation key,
 * so the field data's files are the fixture's own. Its values are known without RPC: 2 RanC_cyt(0) + RanC_cyt(1) +
 * RanC_cyt(t) inside {@code subdomain1}.
 */
@QuarkusTest
@ResourceLock("arrowAllocator")
public class StoredFieldDataFunctionTest {

    static final User NAGIOS = TestEndpointUtils.vcellNagiosUser;
    static final User OWNER = MeshResourceTest.FIXTURE_OWNER;
    static final String SITE = "TEST2";
    static final String ARROW = ArrowStream.MEDIA_TYPE;
    static final OutputContext NONE = new OutputContext(new AnnotatedFunction[0]);
    static final String FIELD_NAME = "selfField";
    static final String FUNCTION = "fieldFn";
    static final String VARIABLE = "RanC_cyt";
    static final String FUNCTION_LINE = "subdomain1::" + FUNCTION + "; (((2.0 * vcField('" + FIELD_NAME + "','" + VARIABLE
            + "',0.0,'Volume')) + vcField('" + FIELD_NAME + "','" + VARIABLE + "',1.0,'Volume')) + " + VARIABLE
            + "); ; Volume_VariableType; false\n";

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

    private static String previousServerID;
    private static boolean previousMongoEnabled;

    private Path root;
    private SimulationJobRows rows;
    private DatasetStorage previousStorage;
    private MeshResourceTest.FixtureStorage storage;
    private ByteReservations reservations;
    private boolean ownerInserted;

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
        root = Files.createTempDirectory("stored-field-data-function-test");
        TestEndpointUtils.removeAllMappings(agroalConnectionFactory);
        TestEndpointUtils.clearAllBioModelEntries(agroalConnectionFactory);
        rows = new SimulationJobRows(agroalConnectionFactory);
        store.clearCachesForTesting();
        reservations = store.setFieldLimitsForTesting(256L << 20, 64L << 20, 1L << 24, 100_000L,
                ArrowStream.DEFAULT_BATCH_VALUES).reservations();
        storage = install();
        previousStorage = store.setStorageForTesting(storage);
        // the results' owner and its field data, whose key is the fixture's simulation key (its files are the fixture's)
        ownerInserted = update("INSERT INTO vc_userinfo (id, userid, password, email, firstname, notify, insertDate, digestpw)"
                + " SELECT ?, ?, 'x', 'x@example.com', 'x', 'off', CURRENT_TIMESTAMP, 'x'"
                + " WHERE NOT EXISTS (SELECT 1 FROM vc_userinfo WHERE id = ?)",
                Long.parseLong(OWNER.getID().toString()), OWNER.getName(), Long.parseLong(OWNER.getID().toString())) == 1;
        update("INSERT INTO vc_externaldata (id, ownerRef, externaldataname, annotation) VALUES (?, ?, ?, 'test')",
                Long.parseLong(storage.fixtureId.getSimulationKey().toString()),
                Long.parseLong(OWNER.getID().toString()), FIELD_NAME);
    }

    @AfterEach
    public void cleanup() throws Exception {
        store.setStorageForTesting(previousStorage);
        store.setFieldLimitsForTesting(null, null, null, null);
        store.clearCachesForTesting();
        update("DELETE FROM vc_externaldata WHERE id = ?", Long.parseLong(storage.fixtureId.getSimulationKey().toString()));
        if (ownerInserted) {
            update("DELETE FROM vc_userinfo WHERE id = ?", Long.parseLong(OWNER.getID().toString()));
        }
        TestEndpointUtils.removeAllMappings(agroalConnectionFactory);
        TestEndpointUtils.clearAllBioModelEntries(agroalConnectionFactory);
        try (Stream<Path> files = Files.walk(root)) {
            files.sorted(java.util.Comparator.reverseOrder()).map(Path::toFile).forEach(File::delete);
        }
    }

    private int update(String sql, Object... args) throws Exception {
        try (Connection con = agroalConnectionFactory.getConnection(new Object());
             PreparedStatement ps = con.prepareStatement(sql)) {
            for (int i = 0; i < args.length; i++) {
                ps.setObject(i + 1, args[i]);
            }
            int n = ps.executeUpdate();
            con.commit();
            return n;
        }
    }

    /** The FV_2D_101 fixture's files under {@code root/primary/schaff}, with {@value #FUNCTION} stored beside its functions. */
    private MeshResourceTest.FixtureStorage install() throws Exception {
        String[] fixture = MeshResourceTest.FV_2D_101;
        Path primary = Files.createDirectories(root.resolve("primary"));
        Path userDir = Files.createDirectories(primary.resolve(OWNER.getName()));
        try (Stream<Path> files = Files.list(Paths.get(fixture[0]))) {
            for (Path p : (Iterable<Path>) files::iterator) {
                if (Files.isRegularFile(p) && p.getFileName().toString().startsWith("SimID_" + fixture[1] + "_")) {
                    Files.copy(p, userDir.resolve(p.getFileName().toString()));
                }
            }
        }
        Files.writeString(userDir.resolve("SimID_" + fixture[1] + "_0_.functions"), FUNCTION_LINE,
                StandardCharsets.UTF_8, StandardOpenOption.APPEND);
        return new MeshResourceTest.FixtureStorage(primary.toFile(), fixture[1]);
    }

    /** The resampled field data files evaluation writes beside the results (none in the fixture). */
    private long resampledFiles() throws Exception {
        try (Stream<Path> files = Files.list(root.resolve("primary").resolve(OWNER.getName()))) {
            return files.filter(p -> p.getFileName().toString().endsWith(".fdat")).count();
        }
    }

    /** The data service's answers over the same files: its own controller and cache, as a separate pod. */
    private DataServerImpl rpc() throws Exception {
        File primary = storage.primary;
        return new DataServerImpl(new DataSetControllerImpl(new Cachetable(20 * Cachetable.minute, 10_000_000L),
                primary, primary), null);
    }

    private RequestSpecification bob(boolean validated) throws Exception {
        TestEndpointUtils.mapApiClientToNagios(TestEndpointUtils.createAuthenticatedAPIClient(keycloakClient, testPort, TestOIDCUsers.bob));
        RequestSpecification spec = validated ? given().filter(DatasetInfoResourceTest.RESPONSES_MATCH_THE_SPEC) : given();
        return spec.auth().oauth2(keycloakClient.getAccessToken(TestOIDCUsers.bob.name()));
    }

    /** A simulation of Bob's whose results are the fixture (the storage answers every dataset with it). */
    private KeyValue bobsSimulation() throws Exception {
        BioModel model = TestEndpointUtils.getTestBioModel();
        model.setName("StoredFieldDataFunction");
        BioModel saved = bioModelRestService.save(NAGIOS, XmlHelper.bioModelToXML(model), null, null);
        KeyValue sim = bioModelRestService.getBioModelRep(saved.getVersion().getVersionKey(), NAGIOS).getSimKeyList()[0];
        rows.insert(NAGIOS, sim, 0, 16, SimulationJobRows.DAY1, SchedulerStatus.COMPLETED, SITE, "nodeA", true);
        return sim;
    }

    private DatasetInfo info(KeyValue sim) throws Exception {
        return objectMapper.readValue(bob(true).get(DatasetInfoResourceTest.info(sim, 0)).then().statusCode(200)
                .extract().asString(), DatasetInfo.class);
    }

    private Response get(KeyValue sim, int timeIndex, String accept) throws Exception {
        String path = FieldValuesResourceTest.fieldValues(sim, 0, FUNCTION, Integer.toString(timeIndex), null);
        return bob(!ARROW.equals(accept)).accept(accept).get(path);
    }

    private Response post(KeyValue sim, int timeIndex, String accept) throws Exception {
        FieldValuesQuery q = new FieldValuesQuery(FUNCTION, timeIndex, null, List.of());
        return bob(!ARROW.equals(accept)).contentType("application/json").accept(accept)
                .body(objectMapper.writeValueAsString(q)).post(FieldValuesQueryResourceTest.query(sim, 0));
    }

    private FieldValues values(Response r, String accept) throws Exception {
        r.then().statusCode(200);
        return ARROW.equals(accept)
                ? FieldValuesMapper.fromArrow(new ByteArrayInputStream(r.asByteArray()))
                : objectMapper.readValue(r.asString(), FieldValues.class);
    }

    private void assertReservationsReleased() throws InterruptedException {
        long deadline = System.nanoTime() + Duration.ofSeconds(5).toNanos();
        while ((reservations.reservedBytes() != 0 || reservations.openCount() != 0) && System.nanoTime() < deadline) {
            Thread.sleep(20);
        }
        assertEquals(0, reservations.reservedBytes(), "reserved bytes after the responses ended");
        assertEquals(0, reservations.openCount(), "open reservations after the responses ended");
    }

    // ------------------------------------------------------------------ the answers

    /**
     * #7 and #8, JSON and Arrow, at every saved time: what RPC {@code getSimDataBlock} answers over the same files, and
     * 2 RanC_cyt(0) + RanC_cyt(1) + RanC_cyt(t) inside the function's domain. The first read resamples the field data
     * (writing the resampled files beside the results, as RPC does); later ones read those files.
     */
    @Test
    public void aStoredFunctionReadingFieldDataIsWhatRpcAnswers() throws Exception {
        KeyValue sim = bobsSimulation();
        DatasetInfo info = info(sim);
        DatasetVariable fn = info.variables().stream().filter(v -> v.name().equals(FUNCTION)).findFirst()
                .orElseThrow(() -> new AssertionError(FUNCTION + " is listed by info"));
        assertTrue(fn.function(), FUNCTION + " is a stored function");
        CartesianMesh mesh = storage.real.mesh(storage.fixtureId);
        BitSet outside = FieldValuesMapper.outsideDomain(mesh, fn.kind(), fn.domain());
        double fill = FieldValuesMapper.fillFor(info.format());
        assertEquals(0, resampledFiles(), "the fixture has no resampled field data");
        DataServerImpl rpc = rpc();
        int compared = 0;
        for (int ti = 0; ti < info.times().size(); ti++) {
            double time = info.times().get(ti);
            List<double[]> answers = new java.util.ArrayList<>();
            List<String> whats = new java.util.ArrayList<>();
            for (String accept : new String[]{"application/json", ARROW}) {
                for (boolean query : new boolean[]{false, true}) {
                    store.clearCachesForTesting();
                    String what = (query ? "POST query " : "GET ") + accept + " at time index " + ti;
                    Response r = query ? post(sim, ti, accept) : get(sim, ti, accept);
                    assertEquals(200, r.statusCode(), what + ": " + r.asString());
                    FieldValues v = values(r, accept);
                    assertEquals(FUNCTION, v.variable(), what);
                    answers.add(FieldValuesMapper.toSimDataBlock(v, OWNER, storage.fixtureId.getID(), 1L, fill).getData());
                    whats.add(what);
                }
            }
            double[] expected = rpc.getSimDataBlock(NONE, OWNER, storage.fixtureId, FUNCTION, time).getData();
            double[] at0 = rpc.getSimDataBlock(NONE, OWNER, storage.fixtureId, VARIABLE, info.times().get(0)).getData();
            double[] at1 = rpc.getSimDataBlock(NONE, OWNER, storage.fixtureId, VARIABLE, 1.0).getData();
            double[] atT = rpc.getSimDataBlock(NONE, OWNER, storage.fixtureId, VARIABLE, time).getData();
            int inside = 0;
            for (int i = outside.nextClearBit(0); i < atT.length; i = outside.nextClearBit(i + 1)) {
                double known = 2.0 * at0[i] + at1[i] + atT[i];
                assertEquals(known, expected[i], 1e-12 * Math.max(1, Math.abs(known)), "RPC at element " + i);
                inside++;
            }
            assertTrue(inside > 0, "some elements are inside the function's domain");
            for (int k = 0; k < answers.size(); k++) {
                assertEquals(null, FieldValuesResourceTest.difference(expected, answers.get(k), outside), whats.get(k));
                compared++;
            }
        }
        assertEquals(2, resampledFiles(), "one resampled file per distinct vcField call");
        assertTrue(compared == 4 * info.times().size());
        assertReservationsReleased();
    }

    /**
     * §4.3: each distinct {@code vcField} call is one more array, and the read's reservation covers the value arrays
     * the evaluation holds at its peak ({@code FunctionEvaluationProbe}), both when it resamples the field data and
     * when it reads the resampled files.
     */
    @Test
    public void theReservationCoversTheFieldDataArrays() throws Exception {
        KeyValue sim = bobsSimulation();
        long elements = storage.real.mesh(storage.fixtureId).getNumVolumeElements();
        for (String pass : new String[]{"resampling", "reading the resampled files"}) {
            store.clearCachesForTesting();
            assertReservationsReleased();
            reservations.resetPeak();
            FunctionEvaluationProbe.start();
            long peak;
            try {
                values(get(sim, 1, ARROW), ARROW);
            } finally {
                peak = FunctionEvaluationProbe.stop();
            }
            assertReservationsReleased();
            // the result, RanC_cyt and the two field data arrays, each of the volume's size
            assertTrue(peak >= 3 * 8 * elements, pass + ": the probe saw the field data arrays (" + peak + " bytes)");
            assertTrue(peak <= reservations.peakBytes(), pass + ": evaluation held " + peak + " bytes; the read reserved "
                    + reservations.peakBytes());
        }
        assertReservationsReleased();
    }

    // ------------------------------------------------------------------ the desktop's facade (field values step 9)

    /**
     * The desktop's results facade (vcell-apiclient {@code SimulationDataV2Facade}, #2428) over this server: D1 and D3
     * list {@value #FUNCTION}, and D15 of it at every saved time (over #7) is RPC's block (values inside its domain,
     * variable type, name, time), with no RPC call. A desktop function using it goes over #8, which refuses field data
     * functions of the results (step 7, §2.6: {@code expression-rejected}); the facade reports that, as a
     * {@code DataAccessException}, without RPC, where RPC evaluates it.
     */
    @Test
    public void theDesktopFacadeReadsItAsRpcDoes() throws Exception {
        KeyValue sim = bobsSimulation();
        org.vcell.restclient.ApiClient bob = TestEndpointUtils.createAuthenticatedAPIClient(keycloakClient, testPort, TestOIDCUsers.bob);
        TestEndpointUtils.mapApiClientToNagios(bob);
        DataServerImpl rpc = rpc();
        DesktopDataFacadeEquivalenceTest.RecordingRpc legacy = new DesktopDataFacadeEquivalenceTest.RecordingRpc(rpc, storage.fixtureId);
        org.vcell.api.messaging.SimulationDataV2Facade facade = new org.vcell.api.messaging.SimulationDataV2Facade(legacy,
                org.vcell.api.messaging.SimulationDataClient.over(timeout -> bob, true));
        cbit.vcell.solver.VCSimulationDataIdentifier id = new cbit.vcell.solver.VCSimulationDataIdentifier(
                new cbit.vcell.solver.VCSimulationIdentifier(sim, NAGIOS), 0);

        assertTrue(java.util.Arrays.stream(facade.getDataIdentifiers(NONE, id)).anyMatch(d -> d.getName().equals(FUNCTION)), "D1");
        assertEquals(DesktopDataFacadeEquivalenceTest.describeFunctions(rpc.getFunctions(NONE, OWNER, storage.fixtureId)),
                DesktopDataFacadeEquivalenceTest.describeFunctions(facade.getFunctions(NONE, id)), "D3");

        DatasetInfo info = info(sim);
        DatasetVariable fn = info.variables().stream().filter(v -> v.name().equals(FUNCTION)).findFirst().orElseThrow();
        BitSet outside = FieldValuesMapper.outsideDomain(storage.real.mesh(storage.fixtureId), fn.kind(), fn.domain());
        double[] times = facade.getDataSetTimes(id);
        for (int ti = 0; ti < times.length; ti++) {
            String what = FUNCTION + " at time index " + ti;
            cbit.vcell.simdata.SimDataBlock expected = rpc.getSimDataBlock(NONE, OWNER, storage.fixtureId, FUNCTION, times[ti]);
            cbit.vcell.simdata.SimDataBlock got = facade.getSimDataBlock(NONE, id, FUNCTION, times[ti]);
            assertEquals(null, FieldValuesResourceTest.difference(expected.getData(), got.getData(), outside), what);
            assertEquals(expected.getVariableType(), got.getVariableType(), what + ": variable type");
            assertEquals(expected.getPDEDataInfo().getVarName(), got.getPDEDataInfo().getVarName(), what + ": name");
            assertEquals(expected.getPDEDataInfo().getSimTime(), got.getPDEDataInfo().getSimTime(), what + ": time");
        }
        // a desktop function of it: RPC evaluates it; v2 refuses it (step 7's default), reported without RPC
        OutputContext context = new OutputContext(new AnnotatedFunction[]{FieldValuesQueryResourceTest.outputFunction(
                "twice", FUNCTION + " * 2", fn.domain(), fn.kind())});
        rpc.getSimDataBlock(context, OWNER, storage.fixtureId, "twice", times[1]);
        org.vcell.util.DataAccessException refused = org.junit.jupiter.api.Assertions.assertThrows(
                org.vcell.util.DataAccessException.class, () -> facade.getSimDataBlock(context, id, "twice", times[1]));
        assertTrue(refused.getMessage().contains("expression-rejected"), refused.getMessage());
        assertEquals(List.of(), legacy.calls, "no RPC call");
        assertReservationsReleased();
    }

    // ------------------------------------------------------------------ negative control

    /**
     * Negative control: without the wiring ({@code DataSetControllerImpl}'s field data lookup unset, as before the
     * fix) both reads are {@code 500}.
     */
    @Test
    public void withoutTheWiringTheReadIs500() throws Exception {
        KeyValue sim = bobsSimulation();
        Field service = DataSetControllerImpl.class.getDeclaredField("extDataIDService");
        service.setAccessible(true);
        ExternalDataIdentifierService wired = (ExternalDataIdentifierService) service.get(null);
        service.set(null, null);
        try {
            store.clearCachesForTesting();
            DatasetInfoResourceTest.assertProblem(get(sim, 1, "application/json"), 500, ProblemType.INTERNAL_ERROR);
            store.clearCachesForTesting();
            DatasetInfoResourceTest.assertProblem(post(sim, 1, "application/json"), 500, ProblemType.INTERNAL_ERROR);
        } finally {
            service.set(null, wired);
        }
        assertFalse(wired == null, "the fix wires the lookup");
        store.clearCachesForTesting();
        assertEquals(200, get(sim, 1, "application/json").statusCode(), "wired again");
        assertReservationsReleased();
    }
}
