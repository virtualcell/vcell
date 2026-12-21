package org.vcell.api.mapping.data;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.vcell.api.dto.data.NfsimSpecies;
import org.vcell.api.dto.data.NonSpatialColumn;
import org.vcell.api.dto.data.NonSpatialColumnKind;
import org.vcell.api.dto.data.NonSpatialTable;
import org.vcell.api.dto.data.NonSpatialTableId;
import org.vcell.api.mapping.arrow.ArrowStream;
import org.vcell.api.mapping.arrow.ShortArrowStreamException;
import org.vcell.api.mapping.events.WireJson;
import org.vcell.solver.nfsim.NFSimMolecularConfigurations;
import org.vcell.util.document.KeyValue;

import cbit.vcell.math.FunctionColumnDescription;
import cbit.vcell.math.ODESolverResultSetColumnDescription;
import cbit.vcell.parser.Expression;
import cbit.vcell.simdata.LangevinBatchResultSet;
import cbit.vcell.simdata.SpringSaladTrajectory;
import cbit.vcell.solver.VCSimulationDataIdentifier;
import cbit.vcell.solver.VCSimulationIdentifier;
import cbit.vcell.solver.ode.ODESimData;
import cbit.vcell.solver.ode.ODESolverResultSet;
import cbit.vcell.util.ColumnDescription;

/**
 * Round trips of the non-spatial mappers (docs/api-v2-nonspatial-results-design.md §3, §7.2; build step 2): for every
 * table RPC answers on the repository's non-spatial fixtures (ODE {@code .ode}, IDA scan jobs, NFSim, a Langevin batch's
 * seven tables) and on synthetic tables (functions on functions, functions that evaluate to NaN, sensitivity columns,
 * the multi-trial histogram form), the table through JSON and through Arrow, mapped back to {@code ODESimData}, has the
 * same columns in the same order, the same function expressions, and every column's {@code extractColumn} bit-equal to
 * RPC's (after Java serialization, what the desktop holds); with the same user function added on both sides, equal
 * too. The NFSim species and the trajectory likewise.
 */
@Tag("Fast")
public class NonSpatialMapperTest {

    private static final Path CORE = Paths.get("../vcell-core/src/test/resources");

    @TempDir
    Path root;

    // ------------------------------------------------------------------ the comparison

    /** The difference between two tables as the desktop reads them, or null when equal (bit for bit). */
    static String difference(ODESimData expected, ODESimData actual) throws Exception {
        if (expected.getRowCount() != actual.getRowCount()) {
            return "rows " + actual.getRowCount() + " vs RPC " + expected.getRowCount();
        }
        if (expected.getDataColumnCount() != actual.getDataColumnCount()) {
            return "data columns " + actual.getDataColumnCount() + " vs RPC " + expected.getDataColumnCount();
        }
        ColumnDescription[] e = expected.getColumnDescriptions(), a = actual.getColumnDescriptions();
        if (e.length != a.length) {
            return "columns " + a.length + " vs RPC " + e.length;
        }
        for (int c = 0; c < e.length; c++) {
            if (e[c].getClass() != a[c].getClass() || !e[c].getName().equals(a[c].getName())
                    || !java.util.Objects.equals(e[c].getDisplayName(), a[c].getDisplayName())
                    || !java.util.Objects.equals(e[c].getParameterName(), a[c].getParameterName())) {
                return "column " + c + ": " + a[c].getClass().getSimpleName() + " " + a[c].getName() + "/"
                        + a[c].getDisplayName() + "/" + a[c].getParameterName() + " vs RPC " + e[c].getClass().getSimpleName()
                        + " " + e[c].getName() + "/" + e[c].getDisplayName() + "/" + e[c].getParameterName();
            }
            if (e[c] instanceof FunctionColumnDescription ef) {
                String ei = ef.getExpression().infix(), ai = ((FunctionColumnDescription) a[c]).getExpression().infix();
                if (!ei.equals(ai)) {
                    return "function " + e[c].getName() + ": " + ai + " vs RPC " + ei;
                }
            }
            double[] ev = expected.extractColumn(c), av = actual.extractColumn(c);
            if ((ev == null) != (av == null)) {
                return "column " + e[c].getName() + ": values " + (av == null ? "none" : av.length) + " vs RPC "
                        + (ev == null ? "none" : ev.length);
            }
            for (int r = 0; ev != null && r < ev.length; r++) {
                if (Double.doubleToRawLongBits(ev[r]) != Double.doubleToRawLongBits(av[r])) {
                    return "column " + e[c].getName() + " row " + r + ": " + av[r] + " vs RPC " + ev[r];
                }
            }
        }
        if (!java.util.Objects.equals(expected.getMathName(), actual.getMathName())) {
            return "mathName " + actual.getMathName() + " vs RPC " + expected.getMathName();
        }
        return null;
    }

    /** Every field of a trajectory, in order, as text: two trajectories are equal when their descriptions are. */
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

    // ------------------------------------------------------------------ the tables of the fixtures

    record Fixture(String name, Path files, String simKey, int job) {
        @Override
        public String toString() {
            return name;
        }
    }

    static final Fixture ODE = new Fixture("ode_303690651 (.ode)", CORE.resolve("cbit/vcell/simdata/langevin/euler"), "303690651", 0);
    static final Fixture SCAN_0 = new Fixture("scan_284673710 job 0 (IDA)", CORE.resolve("cbit/vcell/simdata"), "284673710", 0);
    static final Fixture SCAN_2 = new Fixture("scan_284673710 job 2 (IDA)", CORE.resolve("cbit/vcell/simdata"), "284673710", 2);
    static final Fixture NFSIM = new Fixture("nfsim_274642453 (.gdat)", CORE.resolve("cbit/vcell/simdata/nfsim"), "274642453", 0);
    static final Fixture BATCH = new Fixture("langevin_batch_303404574 (IDA)", CORE.resolve("cbit/vcell/simdata/langevin/batch"), "303404574", 0);

    /** The fixture's files under {@code root/<name>/primary/<owner>}, and RPC's server over them. */
    private DataFixtures.Server install(Fixture f) throws IOException {
        Path base = Files.createDirectories(root.resolve(f.simKey() + "_" + f.job()));
        Path userDir = Files.createDirectories(base.resolve("primary").resolve(DataFixtures.OWNER.getName()));
        String prefix = "SimID_" + f.simKey() + "_";
        try (Stream<Path> files = Files.list(f.files())) {
            for (Path p : (Iterable<Path>) files::iterator) {
                if (Files.isRegularFile(p) && p.getFileName().toString().startsWith(prefix)) {
                    Files.copy(p, userDir.resolve(p.getFileName().toString()));
                }
            }
        }
        cbit.vcell.simdata.DataSetControllerImpl dsc = new cbit.vcell.simdata.DataSetControllerImpl(
                new cbit.vcell.simdata.Cachetable(20 * cbit.vcell.simdata.Cachetable.minute, 10_000_000L),
                base.resolve("primary").toFile(), base.resolve("primary").toFile());
        VCSimulationDataIdentifier id = new VCSimulationDataIdentifier(
                new VCSimulationIdentifier(new KeyValue(f.simKey()), DataFixtures.OWNER), f.job());
        return new DataFixtures.Server(new cbit.vcell.simdata.DataServerImpl(dsc, null), dsc, id);
    }

    static Stream<Fixture> valuesFixtures() {
        return Stream.of(ODE, SCAN_0, SCAN_2, NFSIM, BATCH);
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("valuesFixtures")
    public void theValuesTableRoundTripsThroughJsonAndArrow(Fixture f) throws Exception {
        DataFixtures.Server server = install(f);
        ODESimData rpc = DataFixtures.overRpc(server.rpc().getODEData(DataFixtures.OWNER, server.id()));
        assertTrue(rpc.getRowCount() > 1, f + ": the fixture has rows");
        assertBothFormsEqual(rpc, NonSpatialTableId.VALUES, server.id(), f.toString());
    }

    @Test
    public void everyTableOfTheBatchRoundTrips() throws Exception {
        DataFixtures.Server server = install(BATCH);
        LangevinBatchResultSet batch = DataFixtures.overRpc(server.rpc().getLangevinBatchResultSet(DataFixtures.OWNER, server.id()));
        Map<NonSpatialTableId, ODESimData> tables = new LinkedHashMap<>();
        tables.put(NonSpatialTableId.MEAN, batch.getOdeSimDataAvg());
        tables.put(NonSpatialTableId.MIN, batch.getOdeSimDataMin());
        tables.put(NonSpatialTableId.MAX, batch.getOdeSimDataMax());
        tables.put(NonSpatialTableId.STD_DEV, batch.getOdeSimDataStd());
        tables.put(NonSpatialTableId.CLUSTER_COUNTS, batch.getOdeSimDataClusterCounts());
        tables.put(NonSpatialTableId.CLUSTER_MEAN, batch.getOdeSimDataClusterMean());
        tables.put(NonSpatialTableId.CLUSTER_OVERALL, batch.getOdeSimDataClusterOverall());
        assertEquals(NonSpatialTableMapper.BATCH_TABLES, List.copyOf(tables.keySet()));
        for (Map.Entry<NonSpatialTableId, ODESimData> e : tables.entrySet()) {
            assertNotNull(e.getValue(), e.getKey() + ": the fixture has it");
            assertBothFormsEqual(e.getValue(), e.getKey(), server.id(), e.getKey().value());
            assertEquals(e.getKey(), NonSpatialTableId.fromValue(e.getKey().value()));
            assertNotNull(NonSpatialTableMapper.batchFileOf(e.getKey()));
        }
        // the cluster tables never carry functions (as RPC reads them); the fixture's .functions lists none
        assertEquals(0, batch.getOdeSimDataClusterCounts().getFunctionColumnCount());
    }

    // ------------------------------------------------------------------ synthetic tables (cases from the removed RPC wire gate's samples)

    private static final VCSimulationDataIdentifier SYNTHETIC = new VCSimulationDataIdentifier(
            new VCSimulationIdentifier(new KeyValue("301234567"), DataFixtures.OWNER), 0);

    /** The RPC wire gate's ODESimData-functions without its user-defined function: stored functions, one on another. */
    static ODESimData functionsOnFunctions() throws Exception {
        ODESolverResultSet rs = new ODESolverResultSet();
        for (String col : new String[]{"t", "A", "B", "C"}) rs.addDataColumn(new ODESolverResultSetColumnDescription(col));
        for (int r = 0; r < 6; r++) {
            rs.addRow(new double[]{0.5 * r, 1.0 + 0.25 * r, 3.0 - 0.5 * r, (r % 2 == 0) ? 0.0 : 1.5});
        }
        rs.addFunctionColumn(new FunctionColumnDescription(new Expression("2.0 * A - B ^ 2"), "J_net", null, "J_net", false));
        rs.addFunctionColumn(new FunctionColumnDescription(new Expression("(A > B) * J_net + exp(-t / 2.0) * ((C <= 1.0) || (A >= 2.0))"),
                "J_switch", null, "J switch", false));
        return new ODESimData(SYNTHETIC, rs);
    }

    /** The RPC wire gate's ODESimData-domain-errors: functions that evaluate to NaN in some rows. */
    static ODESimData domainErrors() throws Exception {
        ODESolverResultSet rs = new ODESolverResultSet();
        for (String col : new String[]{"t", "A", "B"}) rs.addDataColumn(new ODESolverResultSetColumnDescription(col));
        for (int r = 0; r < 4; r++) rs.addRow(new double[]{r, (r % 2 == 0) ? 0.0 : 2.0, 3.0 - 2.0 * r});
        rs.addFunctionColumn(new FunctionColumnDescription(new Expression("1.0 / A"), "inv_A", null, "inv_A", false));
        rs.addFunctionColumn(new FunctionColumnDescription(new Expression("log(B) + sqrt(B)"), "logsqrt_B", null, "logsqrt_B", false));
        return new ODESimData(SYNTHETIC, rs);
    }

    /** A sensitivity result: columns with a parameter name, a display name of their own, and stored NaN/±Infinity/-0.0. */
    static ODESimData sensitivity() throws Exception {
        ODESolverResultSet rs = new ODESolverResultSet();
        rs.addDataColumn(new ODESolverResultSetColumnDescription("t"));
        rs.addDataColumn(new ODESolverResultSetColumnDescription("A"));
        rs.addDataColumn(new ODESolverResultSetColumnDescription("sens_A_wrt_Kf", "Kf", "dA/dKf"));
        rs.addRow(new double[]{0.0, 1.0, 0.0});
        rs.addRow(new double[]{0.1, Double.NaN, Double.POSITIVE_INFINITY});
        rs.addRow(new double[]{0.2, -0.0, Double.NEGATIVE_INFINITY});
        rs.addFunctionColumn(new FunctionColumnDescription(new Expression("A * 2"), "twoA", "Kf", "2A", false));
        return new ODESimData(SYNTHETIC, rs);
    }

    /** The histogram form of multi-trial stochastic results: TrialNo first, one row per trial, no functions. */
    static ODESimData multiTrial() throws Exception {
        ODESolverResultSet rs = new ODESolverResultSet();
        for (String col : new String[]{"TrialNo", "X", "Y"}) rs.addDataColumn(new ODESolverResultSetColumnDescription(col));
        for (int r = 0; r < 5; r++) rs.addRow(new double[]{r + 1, 10 + r, 20 - r});
        return new ODESimData(SYNTHETIC, rs);
    }

    static Stream<Arguments> synthetic() throws Exception {
        return Stream.of(Arguments.of("functions on functions", functionsOnFunctions()),
                Arguments.of("domain errors (NaN)", domainErrors()),
                Arguments.of("sensitivity", sensitivity()),
                Arguments.of("multi-trial (TrialNo)", multiTrial()));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("synthetic")
    public void syntheticTablesRoundTrip(String name, ODESimData data) throws Exception {
        assertBothFormsEqual(DataFixtures.overRpc(data), NonSpatialTableId.VALUES, SYNTHETIC, name);
    }

    @Test
    public void theDomainErrorsAreNaNOnBothSides() throws Exception {
        ODESimData v2 = NonSpatialTableMapper.toODESimData(NonSpatialTableMapper.toDto(domainErrors(),
                NonSpatialTableId.VALUES, "v", 1L), SYNTHETIC);
        double[] inv = v2.extractColumn(v2.findColumn("inv_A"));
        assertTrue(Double.isInfinite(inv[0]) || Double.isNaN(inv[0]), "1/0 is not a number: " + inv[0]);
        assertTrue(Double.isNaN(v2.extractColumn(v2.findColumn("logsqrt_B"))[3]), "log of a negative number is NaN");
    }

    @Test
    public void theComparisonCatchesADifferentValueAndExpression() throws Exception {
        ODESimData a = functionsOnFunctions();
        ODESimData b = functionsOnFunctions();
        b.setValue(3, 2, b.getRow(3)[2] + Math.ulp(b.getRow(3)[2]));
        assertNotNull(difference(a, b), "one ulp in one value");
        ODESimData c = new ODESimData(SYNTHETIC, functionsOnFunctions());
        c.removeFunctionColumn((FunctionColumnDescription) c.getColumnDescriptions(5));
        c.addFunctionColumn(new FunctionColumnDescription(new Expression("A + 1"), "J_switch", null, "J switch", false));
        assertNotNull(difference(a, c), "another expression of the same name");
        assertNull(difference(a, functionsOnFunctions()));
    }

    /**
     * The table through JSON (serialized and read back as the client reads it) and through Arrow, each mapped back to
     * {@code ODESimData}: equal to {@code rpc}, also with the same user function added on both sides.
     */
    private void assertBothFormsEqual(ODESimData rpc, NonSpatialTableId table, VCSimulationDataIdentifier id, String what)
            throws Exception {
        NonSpatialTable dto = NonSpatialTableMapper.toDto(rpc, table, "v1", 1_733_500_000_000L);
        assertEquals(rpc.getRowCount(), dto.rowCount());
        assertEquals(rpc.getColumnDescriptionsCount(), dto.columns().size());
        for (NonSpatialColumn c : dto.columns()) {
            if (c.kind() == NonSpatialColumnKind.DATA) {
                assertEquals(dto.rowCount(), c.values().size(), what + ": " + c.name());
                assertNull(c.expression());
            } else {
                assertNull(c.values(), what + ": a function has no values (NS-1)");
                assertNotNull(c.expression());
            }
        }
        NonSpatialTable fromJson = WireJson.MAPPER.readValue(WireJson.MAPPER.writeValueAsString(dto), NonSpatialTable.class);
        ByteArrayOutputStream arrow = new ByteArrayOutputStream();
        NonSpatialTableMapper.toArrow(rpc, table, "v1", 1_733_500_000_000L, 64).writeTo(arrow);
        NonSpatialTable fromArrow = NonSpatialTableMapper.fromArrow(new ByteArrayInputStream(arrow.toByteArray()));
        assertTables(dto, fromJson, what + " (JSON)");
        assertTables(dto, fromArrow, what + " (Arrow)");
        for (NonSpatialTable wire : List.of(fromJson, fromArrow)) {
            ODESimData desktop = NonSpatialTableMapper.toODESimData(wire, id);
            assertNull(difference(rpc, desktop), what);
            // the client's own function (OutputContext) on both sides: client-side on both (§4)
            String firstVariable = null;
            for (ColumnDescription c : rpc.getDataColumnDescriptions()) {
                if (c.getName().matches("[A-Za-z_][A-Za-z0-9_]*") && !c.getName().equals("t")) {
                    firstVariable = c.getName();
                    break;
                }
            }
            if (firstVariable == null) {
                continue;   // cluster tables name their columns by number: no expression can name them
            }
            ODESimData rpcCopy = DataFixtures.overRpc(rpc);
            for (ODESimData d : List.of(rpcCopy, desktop)) {
                d.addFunctionColumn(new FunctionColumnDescription(new Expression("2.5 * " + firstVariable + " - 1"),
                        "user_fn", null, "user_fn", true));
            }
            assertNull(difference(rpcCopy, desktop), what + " with a user function");
        }
    }

    /** Equal tables, the values bit for bit (records compare doubles by value, which NaN would pass anyway). */
    private static void assertTables(NonSpatialTable expected, NonSpatialTable actual, String what) {
        assertEquals(expected.table(), actual.table(), what);
        assertEquals(expected.tableVersion(), actual.tableVersion(), what);
        assertEquals(expected.modified(), actual.modified(), what);
        assertEquals(expected.rowCount(), actual.rowCount(), what);
        assertEquals(expected.columns().size(), actual.columns().size(), what);
        for (int c = 0; c < expected.columns().size(); c++) {
            NonSpatialColumn e = expected.columns().get(c), a = actual.columns().get(c);
            assertEquals(new NonSpatialColumn(e.name(), e.displayName(), e.kind(), e.parameterName(), e.expression(), null),
                    new NonSpatialColumn(a.name(), a.displayName(), a.kind(), a.parameterName(), a.expression(), null), what);
            if (e.values() != null) {
                for (int r = 0; r < e.values().size(); r++) {
                    assertEquals(Double.doubleToRawLongBits(e.values().get(r)), Double.doubleToRawLongBits(a.values().get(r)),
                            what + ": " + e.name() + " row " + r);
                }
            }
        }
    }

    // ------------------------------------------------------------------ the Arrow form

    @Test
    public void theArrowFormDescribesItselfAndIsBatched() throws Exception {
        ODESimData data = sensitivity();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        NonSpatialTableMapper.toArrow(data, NonSpatialTableId.VALUES, "tv", 7L, 3).writeTo(out);
        List<Integer> batches = new ArrayList<>();
        org.apache.arrow.vector.types.pojo.Schema schema = ArrowStream.read(new ByteArrayInputStream(out.toByteArray()),
                batch -> batches.add(batch.getRowCount()));
        assertEquals(List.of(1, 1, 1), batches, "3 values a batch, 3 data columns: one row a batch");
        assertEquals(3, schema.getFields().size(), "data columns only: the function is not a field");
        assertEquals("values", schema.getCustomMetadata().get(NonSpatialTableMapper.META_TABLE));
        assertEquals("tv", schema.getCustomMetadata().get(NonSpatialTableMapper.META_TABLE_VERSION));
        assertEquals("7", schema.getCustomMetadata().get(NonSpatialTableMapper.META_MODIFIED));
        assertEquals("3", schema.getCustomMetadata().get(ArrowStream.ROW_COUNT_KEY));
        assertEquals("Kf", schema.getFields().get(2).getMetadata().get(NonSpatialTableMapper.META_PARAMETER_NAME));
        assertEquals("dA/dKf", schema.getFields().get(2).getMetadata().get(NonSpatialTableMapper.META_DISPLAY_NAME));
        assertTrue(!schema.getFields().get(0).isNullable(), "a stored table has no missing value");
        assertTrue(schema.getCustomMetadata().get(NonSpatialTableMapper.META_COLUMNS).contains("\"expression\""));
    }

    @Test
    public void aShortArrowStreamIsRefused() throws Exception {
        // a writer aborted before its third batch (an upstream failure): two whole batches, no end-of-stream marker
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        int[] batches = {0};
        try {
            NonSpatialTableMapper.toArrow(functionsOnFunctions(), NonSpatialTableId.VALUES, "tv", 7L, 4)
                    .guardedBy(new ArrowStream.WriteGuard() {
                        @Override
                        public void beforeBatch() throws IOException {
                            if (++batches[0] == 3) {
                                throw new IOException("aborted");
                            }
                        }

                        @Override
                        public void finished(boolean complete) {
                        }
                    }).writeTo(out);
        } catch (IOException expected) {
            // the stream is left unterminated
        }
        assertTrue(out.size() > 0);
        assertThrows(ShortArrowStreamException.class,
                () -> NonSpatialTableMapper.fromArrow(new ByteArrayInputStream(out.toByteArray())));
    }

    @Test
    public void aTableIdIsOneOfTheEnum() {
        assertEquals(NonSpatialTableId.STD_DEV, NonSpatialTableMapper.tableOf("std-dev"));
        assertNull(NonSpatialTableMapper.tableOf("unknown"));
        assertNull(NonSpatialTableMapper.tableOf("Values"));
        assertNotNull(NonSpatialTableMapper.validateTable("bogus"));
        assertNull(NonSpatialTableMapper.validateTable("cluster-overall"));
    }

    // ------------------------------------------------------------------ NFSim species and the trajectory

    @Test
    public void theNfsimSpeciesRoundTripInOrder() throws Exception {
        DataFixtures.Server server = install(NFSIM);
        NFSimMolecularConfigurations rpc = DataFixtures.overRpc(server.rpc().getNFSimMolecularConfigurations(DataFixtures.OWNER, server.id()));
        Map<String, Integer> read = NFSimMolecularConfigurations.getTimePointMap(
                root.resolve("274642453_0/primary/schaff/SimID_274642453_0_.species").toFile());
        NfsimSpecies dto = NfsimSpeciesMapper.toDto(read, "sv");
        NfsimSpecies json = WireJson.MAPPER.readValue(WireJson.MAPPER.writeValueAsString(dto), NfsimSpecies.class);
        assertEquals(dto, json);
        NFSimMolecularConfigurations desktop = NfsimSpeciesMapper.toMolecularConfigurations(json);
        assertEquals(new ArrayList<>(rpc.getMolecularConfigurations().entrySet()),
                new ArrayList<>(desktop.getMolecularConfigurations().entrySet()), "equal maps, in order");
        assertEquals(3, desktop.getMolecularConfigurations().size(), "the fixture's three species");
    }

    @Test
    public void theTrajectoryFilesParseToWhatRpcAnswers() throws Exception {
        DataFixtures.Server server = install(BATCH);
        Path userDir = root.resolve("303404574_0/primary/schaff");
        Path viewer = userDir.resolve("SimID_303404574_0__VIEW_Run0.txt");
        Path siteIds = userDir.resolve("SimID_303404574_0__SiteIDs_Run0.csv");
        Files.copy(CORE.resolve("springsalad/sim_VIEW_Run0.txt"), viewer);
        Files.copy(CORE.resolve("springsalad/SiteIDs.csv"), siteIds);
        SpringSaladTrajectory rpc = DataFixtures.overRpc(server.rpc().getLangevinTrajectory(DataFixtures.OWNER, server.id()));
        assertTrue(rpc.hasSiteIdentities(), "the fixture names its sites");
        SpringSaladTrajectory v2 = LangevinTrajectoryMapper.toTrajectory(Files.newInputStream(viewer), Files.newInputStream(siteIds));
        assertEquals(describe(rpc), describe(v2));
        SpringSaladTrajectory unnamed = LangevinTrajectoryMapper.toTrajectory(Files.newInputStream(viewer), null);
        assertNotEquals(describe(rpc), describe(unnamed), "the names are part of the comparison");
        // a site-ids file that cannot be read costs only the names, as on the server
        SpringSaladTrajectory broken = LangevinTrajectoryMapper.toTrajectory(Files.newInputStream(viewer),
                new java.io.InputStream() {
                    @Override
                    public int read() throws IOException {
                        throw new IOException("unreadable");
                    }
                });
        assertEquals(describe(unnamed), describe(broken));
    }

    @Test
    public void infoListsValuesAndTheBatchTablesInOrder() {
        org.vcell.api.dto.data.DatasetInfo info = DatasetInfoMapper.toDto("1", 0, "1", "rv", true,
                org.vcell.api.dto.data.ResultsFormat.NONSPATIAL, new double[]{0.0}, new cbit.vcell.simdata.DataIdentifier[0],
                new cbit.vcell.solver.AnnotatedFunction[0], false, false,
                java.util.Set.of(NonSpatialTableId.CLUSTER_MEAN, NonSpatialTableId.MEAN), true, false);
        assertEquals(List.of(NonSpatialTableId.VALUES, NonSpatialTableId.MEAN, NonSpatialTableId.CLUSTER_MEAN),
                info.outputs().tables());
        assertTrue(info.outputs().langevinTrajectory());
        org.vcell.api.dto.data.DatasetInfo spatial = DatasetInfoMapper.toDto("1", 0, "1", "rv", true,
                org.vcell.api.dto.data.ResultsFormat.FINITE_VOLUME, new double[]{0.0}, new cbit.vcell.simdata.DataIdentifier[0],
                new cbit.vcell.solver.AnnotatedFunction[0], true, false);
        assertEquals(List.of(), spatial.outputs().tables(), "spatial results have no tables");
    }
}
