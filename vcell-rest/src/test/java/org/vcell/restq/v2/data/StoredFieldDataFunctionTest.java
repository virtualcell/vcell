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
import org.vcell.api.dto.data.FunctionDefinition;
import org.vcell.api.dto.data.VariableKind;
import org.vcell.api.dto.problem.ProblemType;
import org.vcell.api.mapping.arrow.ArrowStream;
import org.vcell.api.mapping.data.ClientFunctions;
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
     * variable type, name, time), with no RPC call. A desktop function using it goes over #8 and is RPC's block too
     * (decision A, 2026-12-03); one writing {@code vcField} itself is still #8's {@code 400 expression-rejected},
     * reported as a {@code DataAccessException} without RPC.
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
        // a desktop function using it (decision A): over #8, RPC's block at every saved time
        OutputContext context = new OutputContext(new AnnotatedFunction[]{FieldValuesQueryResourceTest.outputFunction(
                "twice", FUNCTION + " * 2", fn.domain(), fn.kind())});
        for (int ti = 0; ti < times.length; ti++) {
            String what = "twice = " + FUNCTION + " * 2 at time index " + ti;
            cbit.vcell.simdata.SimDataBlock expected = rpc.getSimDataBlock(context, OWNER, storage.fixtureId, "twice", times[ti]);
            cbit.vcell.simdata.SimDataBlock got = facade.getSimDataBlock(context, id, "twice", times[ti]);
            assertEquals(null, FieldValuesResourceTest.difference(expected.getData(), got.getData(), outside), what);
            assertEquals(expected.getVariableType(), got.getVariableType(), what + ": variable type");
            assertEquals(expected.getPDEDataInfo().getVarName(), got.getPDEDataInfo().getVarName(), what + ": name");
        }
        // vcField written in the desktop function itself is still refused by #8 (400), reported without RPC
        OutputContext direct = new OutputContext(new AnnotatedFunction[]{FieldValuesQueryResourceTest.outputFunction(
                "direct", "vcField('" + FIELD_NAME + "','" + VARIABLE + "',0.0,'Volume') + 1", fn.domain(), fn.kind())});
        org.vcell.util.DataAccessException refused = org.junit.jupiter.api.Assertions.assertThrows(
                org.vcell.util.DataAccessException.class, () -> facade.getSimDataBlock(direct, id, "direct", times[1]));
        assertTrue(refused.getMessage().contains("expression-rejected"), refused.getMessage());
        assertEquals(List.of(), legacy.calls, "no RPC call");
        assertReservationsReleased();
    }

    // ------------------------------------------------------------------ a query's functions (decision A, 2026-12-03)

    /** The desktop's output functions using {@value #FUNCTION}: directly, through another, and twice. */
    static OutputContext clientContext(String factor) throws Exception {
        return new OutputContext(new AnnotatedFunction[]{
                FieldValuesQueryResourceTest.outputFunction("h", FUNCTION + " * " + factor, null, VariableKind.VOLUME),
                FieldValuesQueryResourceTest.outputFunction("k", "h + " + VARIABLE, null, VariableKind.VOLUME),
                FieldValuesQueryResourceTest.outputFunction("twice", "(" + FUNCTION + " + h) / 3", null, VariableKind.VOLUME)});
    }

    private Response postQuery(KeyValue sim, FieldValuesQuery q, String accept) throws Exception {
        return bob(!ARROW.equals(accept)).contentType("application/json").accept(accept)
                .body(objectMapper.writeValueAsString(q)).post(FieldValuesQueryResourceTest.query(sim, 0));
    }

    /**
     * Decision A: a query's function using the stored function that reads field data ({@code h = fieldFn * 2}), one
     * using that function ({@code k = h + RanC_cyt}) and one using the stored function twice, at every saved time,
     * JSON and Arrow, are what RPC {@code getSimDataBlock} answers with the same {@code OutputContext}, and {@code h} is
     * 2 (2 RanC_cyt(0) + RanC_cyt(1) + RanC_cyt(t)). Another body defining {@code h} differently is not served from the
     * cache entry of the first (the cache key hashes the expansion).
     */
    @Test
    public void aQueryFunctionUsingTheStoredFieldDataFunctionIsWhatRpcAnswers() throws Exception {
        KeyValue sim = bobsSimulation();
        DatasetInfo info = info(sim);
        CartesianMesh mesh = storage.real.mesh(storage.fixtureId);
        OutputContext context = clientContext("2");
        DataServerImpl rpc = rpc();
        double fill = FieldValuesMapper.fillFor(info.format());
        int compared = 0;
        for (int ti = 0; ti < info.times().size(); ti++) {
            double time = info.times().get(ti);
            store.clearCachesForTesting();
            for (AnnotatedFunction f : context.getOutputFunctions()) {
                FieldValuesQuery q = FieldValuesMapper.queryOf(f.getName(), ti, null, context);
                double[] expected = rpc.getSimDataBlock(context, OWNER, storage.fixtureId, f.getName(), time).getData();
                BitSet outside = FieldValuesMapper.outsideDomain(mesh, VariableKind.VOLUME, null);
                for (String accept : new String[]{"application/json", ARROW}) {
                    String what = f.getName() + " = " + f.getExpression().infix() + ", " + accept + " at time index " + ti;
                    Response r = postQuery(sim, q, accept);
                    assertEquals(200, r.statusCode(), what + ": " + r.asString());
                    FieldValues v = values(r, accept);
                    assertEquals(f.getName(), v.variable(), what);
                    double[] answer = FieldValuesMapper.toSimDataBlock(v, OWNER, storage.fixtureId.getID(), 1L, fill).getData();
                    assertEquals(null, FieldValuesResourceTest.difference(expected, answer, outside), what);
                    compared++;
                }
            }
            // not vacuous: h is twice the stored function, whose values are known without RPC
            double[] h = rpc.getSimDataBlock(context, OWNER, storage.fixtureId, "h", time).getData();
            double[] at0 = rpc.getSimDataBlock(NONE, OWNER, storage.fixtureId, VARIABLE, info.times().get(0)).getData();
            double[] at1 = rpc.getSimDataBlock(NONE, OWNER, storage.fixtureId, VARIABLE, 1.0).getData();
            double[] atT = rpc.getSimDataBlock(NONE, OWNER, storage.fixtureId, VARIABLE, time).getData();
            for (int i = 0; i < h.length; i++) {
                double known = 2 * (2.0 * at0[i] + at1[i] + atT[i]);
                assertEquals(known, h[i], 1e-12 * Math.max(1, Math.abs(known)), "h at element " + i);
            }
            // the same name, another body: its own values, never the cache entry of the first
            OutputContext thrice = clientContext("3");
            double[] expected3 = rpc.getSimDataBlock(thrice, OWNER, storage.fixtureId, "h", time).getData();
            FieldValues v3 = values(postQuery(sim, FieldValuesMapper.queryOf("h", ti, null, thrice), ARROW), ARROW);
            assertEquals(null, FieldValuesResourceTest.difference(expected3,
                    FieldValuesMapper.toSimDataBlock(v3, OWNER, storage.fixtureId.getID(), 1L, fill).getData(), new BitSet()),
                    "h = fieldFn * 3 at time index " + ti);
        }
        assertEquals(3 * 2 * info.times().size(), compared);
        assertEquals(2, resampledFiles(), "one resampled file per distinct vcField call");
        assertReservationsReleased();
    }

    /**
     * Decision A keeps the step 7 rule for the body: {@code vcField} (or {@code field}) written in a function of the
     * request is {@code 400 expression-rejected} on that function, directly, through another of the body's functions,
     * and beside the stored function. The field data named is the owner's own, so the refusal is the rule, not a
     * missing field. Negative controls: RPC evaluates the same function (so v2 refuses what it could answer), and the
     * same bodies with the call replaced by the stored function are {@code 200}.
     */
    @Test
    public void vcFieldWrittenInTheBodyIsStill400() throws Exception {
        KeyValue sim = bobsSimulation();
        String call = "vcField('" + FIELD_NAME + "','" + VARIABLE + "',0.0,'Volume')";
        List<Object[]> cases = List.of(
                new Object[]{new FieldValuesQuery("g", 1, null, List.of(new FunctionDefinition("g", call + " * 2"))),
                        "functions[0].expression"},
                new Object[]{new FieldValuesQuery("h", 1, null, List.of(new FunctionDefinition("h", "g * 2"),
                        new FunctionDefinition("g", call))), "functions[1].expression"},
                new Object[]{new FieldValuesQuery("g", 1, null, List.of(new FunctionDefinition("g", FUNCTION + " + " + call))),
                        "functions[0].expression"},
                new Object[]{new FieldValuesQuery("g", 1, null, List.of(new FunctionDefinition("g",
                        "field(" + FIELD_NAME + ", " + VARIABLE + ", 0.0) * 2"))), "functions[0].expression"});
        for (Object[] c : cases) {
            FieldValuesQuery q = (FieldValuesQuery) c[0];
            Response r = postQuery(sim, q, "application/json");
            FieldValuesResourceTest.assertProblem(r, 400, ProblemType.VALIDATION_FAILED);
            FieldValuesResourceTest.assertFieldError(r, (String) c[1], ClientFunctions.EXPRESSION_REJECTED);
            // control: the stored function in place of the call
            List<FunctionDefinition> replaced = q.functions().stream().map(d -> new FunctionDefinition(d.name(),
                    d.expression().replace(call, FUNCTION).replace("field(" + FIELD_NAME + ", " + VARIABLE + ", 0.0)", FUNCTION)))
                    .toList();
            Response control = postQuery(sim, new FieldValuesQuery(q.variable(), 1, null, replaced), "application/json");
            assertEquals(200, control.statusCode(), replaced + ": " + control.asString());
        }
        // control: RPC evaluates vcField written in an output function (the owner's field data, as it reads for anyone)
        OutputContext direct = new OutputContext(new AnnotatedFunction[]{
                FieldValuesQueryResourceTest.outputFunction("g", call + " * 2", null, VariableKind.VOLUME)});
        double[] g = rpc().getSimDataBlock(direct, OWNER, storage.fixtureId, "g", 1.0).getData();
        double[] at0 = rpc().getSimDataBlock(NONE, OWNER, storage.fixtureId, VARIABLE, 0.0).getData();
        assertEquals(at0.length, g.length);
        for (int i = 0; i < g.length; i++) {
            assertEquals(2 * at0[i], g[i], 1e-12 * Math.max(1, Math.abs(at0[i])), "RPC's g at element " + i);
        }
        assertReservationsReleased();
    }

    /**
     * §4.3 on the query path: a query's function using the stored field data function reserves the field data arrays
     * its evaluation holds (the probe), resampling and reading the resampled files, for {@code h} and for {@code k},
     * which reaches them through {@code h}.
     */
    @Test
    public void theReservationCoversAQueryFunctionsFieldDataArrays() throws Exception {
        KeyValue sim = bobsSimulation();
        long elements = storage.real.mesh(storage.fixtureId).getNumVolumeElements();
        OutputContext context = clientContext("2");
        for (String variable : new String[]{"h", "k"}) {
            for (String pass : new String[]{"resampling", "reading the resampled files"}) {
                if (pass.equals("resampling")) {
                    deleteResampledFiles();
                }
                store.clearCachesForTesting();
                assertReservationsReleased();
                reservations.resetPeak();
                FunctionEvaluationProbe.start();
                long peak;
                try {
                    values(postQuery(sim, FieldValuesMapper.queryOf(variable, 1, null, context), ARROW), ARROW);
                } finally {
                    peak = FunctionEvaluationProbe.stop();
                }
                assertReservationsReleased();
                String what = variable + ", " + pass;
                // the result, RanC_cyt and the two field data arrays, each of the volume's size
                assertTrue(peak >= 3 * 8 * elements, what + ": the probe saw the field data arrays (" + peak + " bytes)");
                assertTrue(peak <= reservations.peakBytes(), what + ": evaluation held " + peak
                        + " bytes; the read reserved " + reservations.peakBytes());
            }
        }
    }

    /**
     * {@code function-max-work} on the query path counts the field data reads: the expanded {@code h} has three
     * argument arrays (RanC_cyt and the two distinct {@code vcField} calls), each read counted at the volume's size; the
     * query fits a limit of exactly its work, is {@code too-many} one below it, and is refused at the work less the
     * field data reads (negative control: an estimate that ignored them would let it through).
     */
    @Test
    public void theWorkLimitCountsTheFieldDataReads() throws Exception {
        KeyValue sim = bobsSimulation();
        DatasetInfo info = info(sim);
        CartesianMesh mesh = storage.real.mesh(storage.fixtureId);
        int elements = mesh.getNumVolumeElements();
        FieldValuesQuery q = FieldValuesMapper.queryOf("h", 1, null, clientContext("2"));
        ClientFunctions.Resolved resolved = ClientFunctions.resolve(info, q);
        assertEquals(List.of(), resolved.errors());
        DatasetVariable h = resolved.info().variables().stream().filter(x -> x.name().equals("h")).findFirst().orElseThrow();
        long[] arguments = FieldReader.argumentSizes(resolved.info(), h, mesh, elements);
        assertEquals(3, arguments.length, "RanC_cyt and two field data arrays: " + java.util.Arrays.toString(arguments));
        long work = FieldReader.evaluationWork(resolved, "h", VariableKind.VOLUME, elements, arguments, mesh);
        long withoutFieldData = FieldReader.evaluationWork(resolved, "h", VariableKind.VOLUME, elements,
                new long[]{elements}, mesh);
        assertTrue(work >= withoutFieldData + 2L * elements, work + " counts both field data reads beyond " + withoutFieldData);
        for (long limit : new long[]{withoutFieldData, work - 1}) {
            reservations = store.setFieldLimitsForTesting(256L << 20, 64L << 20, 1L << 24, 100_000L,
                    ArrowStream.DEFAULT_BATCH_VALUES, limit).reservations();
            store.clearCachesForTesting();
            Response refused = postQuery(sim, q, "application/json");
            FieldValuesResourceTest.assertProblem(refused, 400, ProblemType.VALIDATION_FAILED);
            FieldValuesResourceTest.assertFieldError(refused, "functions", ClientFunctions.TOO_MANY);
        }
        reservations = store.setFieldLimitsForTesting(256L << 20, 64L << 20, 1L << 24, 100_000L,
                ArrowStream.DEFAULT_BATCH_VALUES, work).reservations();
        store.clearCachesForTesting();
        assertEquals(200, postQuery(sim, q, "application/json").statusCode(), "at exactly its work");
        assertReservationsReleased();
    }

    // ------------------------------------------------------------------ CD-19: the field data's memory and version

    static final String BIG_FIELD = "bigField";
    static final String BIG_FUNCTION = "bigFieldFn";
    static final String SWAP_FIELD = "swapField";
    static final String SWAP_FUNCTION = "swapFieldFn";

    private Path userDir() {
        return root.resolve("primary").resolve(OWNER.getName());
    }

    private void appendFunction(String simKey, String line) throws Exception {
        Files.writeString(userDir().resolve("SimID_" + simKey + "_0_.functions"), line, StandardCharsets.UTF_8,
                StandardOpenOption.APPEND);
    }

    /**
     * The FV_2D_15 results (a 15 × 15 mesh) beside the others, with {@value #BIG_FUNCTION} reading {@value #BIG_FIELD},
     * served for every dataset from now on.
     */
    private MeshResourceTest.FixtureStorage installSmallResults() throws Exception {
        String[] fixture = MeshResourceTest.FV_2D_15;
        try (Stream<Path> files = Files.list(Paths.get(fixture[0]))) {
            for (Path p : (Iterable<Path>) files::iterator) {
                String name = p.getFileName().toString();
                if (Files.isRegularFile(p) && name.startsWith("SimID_" + fixture[1] + "_")) {
                    Files.copy(p, userDir().resolve(name));
                }
            }
        }
        appendFunction(fixture[1], "Cyt::" + BIG_FUNCTION + "; (2.0 * vcField('" + BIG_FIELD + "','" + VARIABLE
                + "',0.0,'Volume')); ; Volume_VariableType; false\n");
        MeshResourceTest.FixtureStorage small = new MeshResourceTest.FixtureStorage(storage.primary, fixture[1]);
        store.setStorageForTesting(small);
        return small;
    }

    private Response get(KeyValue sim, String variable, int timeIndex, String accept) throws Exception {
        return bob(!ARROW.equals(accept)).accept(accept)
                .get(FieldValuesResourceTest.fieldValues(sim, 0, variable, Integer.toString(timeIndex), null));
    }

    /**
     * CD-19 (1): a function reading a field data set larger than the mesh, whose resampled file is missing, resamples
     * it: the set's own block (here about 290 times the mesh's) is held beside the resampled one. GET, the query POST and a
     * time series each reserve it, by the probe; reading the resampled file afterwards holds no such block. Negative
     * control: before the fix the probe's peak (the set's block) was over every one of these reservations.
     */
    @Test
    public void resamplingAFieldDataSetLargerThanTheMeshIsReserved() throws Exception {
        KeyValue sim = bobsSimulation();
        FieldDataFixtures fixtures = new FieldDataFixtures(agroalConnectionFactory, storage.primary);
        try {
            // 256 x 256: a block (512 KB) over the time series' fixed allowance (256 KB), so every path's control is real
            org.vcell.util.ISize setSize = new org.vcell.util.ISize(256, 256, 1);
            fixtures.uniform(OWNER, BIG_FIELD, VARIABLE, List.of(0.0), setSize, new org.vcell.util.Extent(22.0, 22.0, 1.0), 3.0);
            long setElements = setSize.getXYZ();
            MeshResourceTest.FixtureStorage small = installSmallResults();
            long meshElements = small.real.mesh(small.fixtureId).getNumVolumeElements();
            assertTrue(setElements > 100 * meshElements, setElements + " field data values, " + meshElements + " on the mesh");
            OutputContext context = new OutputContext(new AnnotatedFunction[]{
                    FieldValuesQueryResourceTest.outputFunction("h", BIG_FUNCTION + " * 2", null, VariableKind.VOLUME)});
            var series = new org.vcell.api.dto.data.TimeSeriesQuery(org.vcell.api.mapping.data.MeshMapper.MESH_ID,
                    new org.vcell.api.dto.data.TimeWindow(0, 2, 1), List.of(new org.vcell.api.dto.data.TimeSeriesRequest(
                    BIG_FUNCTION, new org.vcell.api.dto.data.IndexPoints(org.vcell.api.dto.data.IndexPoints.KIND,
                    List.of(111, 112, 113), null))), null);
            // every pass is checked, so the negative control shows each path failing on its own
            List<String> failures = new java.util.ArrayList<>();
            for (String pass : new String[]{"GET resampling", "GET reading the resampled file", "POST query resampling",
                    "time series resampling", "line scan resampling"}) {
                boolean resampling = pass.endsWith("resampling");
                if (resampling) {
                    deleteResampledFiles();
                }
                store.clearCachesForTesting();
                assertReservationsReleased();
                reservations.resetPeak();
                FunctionEvaluationProbe.start();
                long peak;
                try {
                    if (pass.startsWith("GET")) {
                        values(get(sim, BIG_FUNCTION, 1, ARROW), ARROW);
                    } else if (pass.startsWith("POST")) {
                        values(postQuery(sim, FieldValuesMapper.queryOf("h", 1, null, context), ARROW), ARROW);
                    } else if (pass.startsWith("time series")) {
                        Response r = bob(true).contentType("application/json").body(objectMapper.writeValueAsString(series))
                                .post("/api/v2/data/simulations/" + sim + "/jobs/0/time-series/query");
                        assertEquals(200, r.statusCode(), pass + ": " + r.asString());
                    } else {
                        var scan = new org.vcell.api.dto.data.LineScanQuery(org.vcell.api.mapping.data.MeshMapper.MESH_ID, 1,
                                BIG_FUNCTION, org.vcell.api.dto.data.LineScanSelection.VOLUME,
                                new org.vcell.api.dto.data.IndexPoints(org.vcell.api.dto.data.IndexPoints.KIND,
                                        List.of(111, 112, 113), null), null);
                        Response r = bob(true).contentType("application/json").body(objectMapper.writeValueAsString(scan))
                                .post("/api/v2/data/simulations/" + sim + "/jobs/0/line-scan/query");
                        assertEquals(200, r.statusCode(), pass + ": " + r.asString());
                    }
                } finally {
                    peak = FunctionEvaluationProbe.stop();
                }
                assertReservationsReleased();
                if (resampling) {
                    assertTrue(peak >= 8 * setElements, pass + ": the probe saw the field data set's own block ("
                            + peak + " bytes)");
                } else {
                    assertTrue(peak < 8 * setElements, pass + ": no resampling (" + peak + " bytes)");
                }
                if (peak > reservations.peakBytes()) {
                    failures.add(pass + ": evaluation held " + peak + " bytes; the read reserved " + reservations.peakBytes());
                }
            }
            assertEquals(List.of(), failures);
        } finally {
            fixtures.deleteRows();
        }
    }

    /**
     * CD-19 (2): a field data set replaced under the same name (deleted, and another saved with its name: a new key) is
     * read anew, not served from the field cache, once its resampled files are gone; the {@code ETag} changes, so a
     * conditional GET with the first is answered in full. Negative control: before the fix the second read was the
     * first's cached values and {@code ETag} (a {@code 304}).
     */
    @Test
    public void aFieldDataSetReplacedUnderTheSameNameIsNotServedFromTheCache() throws Exception {
        KeyValue sim = bobsSimulation();
        FieldDataFixtures fixtures = new FieldDataFixtures(agroalConnectionFactory, storage.primary);
        try {
            org.vcell.util.document.ExternalDataIdentifier first = fixtures.copied(OWNER, MeshResourceTest.FV_2D_101, SWAP_FIELD);
            appendFunction(storage.fixtureId.getSimulationKey().toString(), "subdomain1::" + SWAP_FUNCTION + "; (vcField('"
                    + SWAP_FIELD + "','" + VARIABLE + "',0.0,'Volume') + " + VARIABLE + "); ; Volume_VariableType; false\n");
            store.clearCachesForTesting();
            DatasetInfo info = info(sim);
            DatasetVariable fn = info.variables().stream().filter(v -> v.name().equals(SWAP_FUNCTION)).findFirst()
                    .orElseThrow(() -> new AssertionError(SWAP_FUNCTION + " is listed by info"));
            BitSet outside = FieldValuesMapper.outsideDomain(storage.real.mesh(storage.fixtureId), fn.kind(), fn.domain());
            double fill = FieldValuesMapper.fillFor(info.format());
            double time = info.times().get(1);

            Response r1 = get(sim, SWAP_FUNCTION, 1, ARROW);
            double[] v1 = FieldValuesMapper.toSimDataBlock(values(r1, ARROW), OWNER, storage.fixtureId.getID(), 1L, fill).getData();
            String etag1 = r1.header("ETag");
            assertTrue(etag1 != null, "an ETag");
            assertEquals(304, bob(false).accept(ARROW).header("If-None-Match", etag1)
                    .get(FieldValuesResourceTest.fieldValues(sim, 0, SWAP_FUNCTION, "1", null)).statusCode(), "unchanged");

            // replaced under the same name, and its resampled files gone (as a cleanup leaves them); the caches kept
            update("DELETE FROM vc_externaldata WHERE id = ?", Long.parseLong(first.getKey().toString()));
            fixtures.uniform(OWNER, SWAP_FIELD, VARIABLE, List.of(0.0), new org.vcell.util.ISize(7, 5, 1),
                    new org.vcell.util.Extent(10.0, 10.0, 1.0), 5.0);
            deleteResampledFiles();

            Response r2 = get(sim, SWAP_FUNCTION, 1, ARROW);
            double[] v2 = FieldValuesMapper.toSimDataBlock(values(r2, ARROW), OWNER, storage.fixtureId.getID(), 1L, fill).getData();
            double[] expected = rpc().getSimDataBlock(NONE, OWNER, storage.fixtureId, SWAP_FUNCTION, time).getData();
            assertTrue(FieldValuesResourceTest.difference(expected, v1, outside) != null,
                    "not vacuous: the replacement changes the values");
            assertEquals(null, FieldValuesResourceTest.difference(expected, v2, outside), "the replacement's values");
            assertFalse(etag1.equals(r2.header("ETag")), "a new ETag");
            assertEquals(200, bob(false).accept(ARROW).header("If-None-Match", etag1)
                    .get(FieldValuesResourceTest.fieldValues(sim, 0, SWAP_FUNCTION, "1", null)).statusCode(),
                    "the first version no longer matches");
            assertReservationsReleased();
        } finally {
            fixtures.deleteRows();
        }
    }

    private void deleteResampledFiles() throws Exception {
        try (Stream<Path> files = Files.list(root.resolve("primary").resolve(OWNER.getName()))) {
            for (Path p : (Iterable<Path>) files::iterator) {
                if (p.getFileName().toString().endsWith(".fdat")) {
                    Files.delete(p);
                }
            }
        }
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
