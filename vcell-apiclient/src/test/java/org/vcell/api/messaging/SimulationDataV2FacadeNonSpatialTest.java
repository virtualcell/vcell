package org.vcell.api.messaging;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Function;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.vcell.api.dto.data.DatasetInfo;
import org.vcell.api.dto.data.DatasetOutputs;
import org.vcell.api.dto.data.NfsimSpecies;
import org.vcell.api.dto.data.NonSpatialTableId;
import org.vcell.api.dto.data.ResultsFormat;
import org.vcell.api.mapping.data.NfsimSpeciesMapper;
import org.vcell.api.mapping.data.NonSpatialTableMapper;
import org.vcell.restclient.ApiException;
import org.vcell.solver.nfsim.NFSimMolecularConfigurations;
import org.vcell.util.DataAccessException;
import org.vcell.util.ObjectNotFoundException;
import org.vcell.util.document.VCDataIdentifier;

import cbit.vcell.math.ODESolverResultSetColumnDescription;
import cbit.vcell.math.FunctionColumnDescription;
import cbit.vcell.parser.Expression;
import cbit.vcell.simdata.LangevinBatchResultSet;
import cbit.vcell.simdata.SpringSaladTrajectory;
import cbit.vcell.solver.ode.ODESimData;
import cbit.vcell.solver.ode.ODESolverResultSet;

/**
 * The non-spatial results group of the desktop's results facade (docs/api-v2-nonspatial-results-design.md §6, build
 * step 6): against fakes of the v2 client and of RPC, D6, D7, D8 and D25 go to RPC with the group switch off (the
 * default) and to their v2 endpoints with it on, each deciding from {@code info.outputs} which requests to make (an
 * ODE open is {@code info} and one table), with RPC's answers rebuilt from the wire. Failures are reported and never go
 * to RPC (D-25). The equality with {@code DataServerImpl} on the repository's fixtures is vcell-rest's
 * {@code DesktopNonSpatialFacadeEquivalenceTest}.
 */
@Tag("Fast")
@ResourceLock("arrowAllocator")
public class SimulationDataV2FacadeNonSpatialTest {

    static final VCDataIdentifier ID = SimulationDataV2FacadeTest.ID;   // simulation 123, job 2
    static final Path TRAJECTORY = Path.of("../vcell-core/src/test/resources/springsalad/sim_VIEW_Run0.txt");
    static final Path SITE_IDS = Path.of("../vcell-core/src/test/resources/springsalad/SiteIDs.csv");

    /** RPC, recording each call, answering fixed objects. */
    static final class Rpc extends SimulationDataV2FacadeTest.FakeRpc {
        final List<String> nonSpatialCalls = new ArrayList<>();
        final ODESimData ode = new ODESimData(ID, new ODESolverResultSet());
        final LangevinBatchResultSet batch = new LangevinBatchResultSet(null);
        final SpringSaladTrajectory trajectory = null;
        final NFSimMolecularConfigurations species = new NFSimMolecularConfigurations();

        @Override
        public ODESimData getODEData(VCDataIdentifier id) {
            nonSpatialCalls.add("getODEData");
            return ode;
        }

        @Override
        public LangevinBatchResultSet getLangevinBatchResultSet(VCDataIdentifier id) {
            nonSpatialCalls.add("getLangevinBatchResultSet");
            return batch;
        }

        @Override
        public SpringSaladTrajectory getLangevinTrajectory(VCDataIdentifier id) {
            nonSpatialCalls.add("getLangevinTrajectory");
            return trajectory;
        }

        @Override
        public NFSimMolecularConfigurations getNFSimMolecularConfigurations(VCDataIdentifier id) {
            nonSpatialCalls.add("getNFSimMolecularConfigurations");
            return species;
        }
    }

    /** The v2 client: info and the non-spatial endpoints, each request recorded, each answered by its function. */
    static final class V2 extends SimulationDataV2FacadeTest.FakeV2 {
        final List<String> nonSpatialRequests = new CopyOnWriteArrayList<>();
        Function<String, SimulationDataV2FacadeTest.Reply> tables = r -> fail(r);
        Function<String, SimulationDataV2FacadeTest.Reply> files = r -> fail(r);
        Function<String, SimulationDataV2FacadeTest.Reply> species = r -> fail(r);

        static SimulationDataV2FacadeTest.Reply fail(String r) {
            return SimulationDataV2FacadeTest.Reply.fail(new ApiException(0, "no answer set for " + r));
        }

        @SuppressWarnings("unchecked")
        private <T> Answer<T> reply(String request, Function<String, SimulationDataV2FacadeTest.Reply> f, Decoder<T> decoder)
                throws ApiException {
            nonSpatialRequests.add(request);
            SimulationDataV2FacadeTest.Reply r = f.apply(request);
            if (r.error() != null) {
                throw r.error();
            }
            if (r.body() instanceof byte[] bytes && decoder != null) {
                try {
                    return new Answer<>(decoder.read(new ByteArrayInputStream(bytes)), r.eTag(), bytes.length);
                } catch (IOException e) {
                    throw new ApiException(0, "unreadable: " + e.getMessage());
                }
            }
            return new Answer<>((T) r.body(), r.eTag(), 100);
        }

        @Override
        public <T> Answer<T> getNonSpatialTable(String sim, int job, String table, Decoder<T> arrow) throws ApiException {
            return reply("tables/" + table + " " + sim + "/" + job, tables, arrow);
        }

        @Override
        public <T> Answer<T> getLangevinTrajectory(String sim, int job, Decoder<T> file) throws ApiException {
            return reply("langevin-trajectory " + sim + "/" + job, files, file);
        }

        @Override
        public <T> Answer<T> getLangevinSiteIds(String sim, int job, Decoder<T> file) throws ApiException {
            return reply("langevin-trajectory/site-ids " + sim + "/" + job, files, file);
        }

        @Override
        public Answer<NfsimSpecies> getNfsimSpecies(String sim, int job) throws ApiException {
            return reply("nfsim-species " + sim + "/" + job, species, null);
        }
    }

    final Rpc rpc = new Rpc();
    final V2 v2 = new V2();
    final AtomicLong now = new AtomicLong(1_000_000);
    boolean arrow = true;
    boolean enabled = true;
    boolean nonSpatial = true;

    SimulationDataV2Facade facade() {
        return new SimulationDataV2Facade(rpc, v2, () -> arrow, () -> enabled, () -> false, () -> nonSpatial, now::get);
    }

    /** A non-spatial dataset's info with these outputs. */
    static DatasetInfo info(List<NonSpatialTableId> tables, boolean species, boolean trajectory, boolean siteIds) {
        return new DatasetInfo("123", 2, "123", "rv", true, ResultsFormat.NONSPATIAL, List.of(0.0, 1.0), List.of(),
                new DatasetOutputs(false, species, tables, trajectory, siteIds, false), 0, null, null, null, List.of());
    }

    static final DatasetInfo ODE_INFO = info(List.of(NonSpatialTableId.VALUES), false, false, false);

    /** A table of two data columns and a function of them, with a NaN and a -0.0, as Arrow. */
    static byte[] table(NonSpatialTableId id, long modified) throws Exception {
        ODESolverResultSet rs = new ODESolverResultSet();
        rs.addDataColumn(new ODESolverResultSetColumnDescription("t"));
        rs.addDataColumn(new ODESolverResultSetColumnDescription("A", null, "A display"));
        rs.addRow(new double[]{0, 1});
        rs.addRow(new double[]{0.5, Double.NaN});
        rs.addRow(new double[]{1, -0.0});
        ODESimData data = new ODESimData(ID, rs);
        data.addFunctionColumn(new FunctionColumnDescription(new Expression("2.0 * A"), "twiceA", null, "twiceA", false));
        return SimulationDataV2FacadeTest.bytes(NonSpatialTableMapper.toArrow(data, id, "tv-" + id.value(), modified, 1 << 20));
    }

    /** {@code info} answers {@code i}; each table its own Arrow form. */
    void serve(DatasetInfo i) {
        v2.info = req -> SimulationDataV2FacadeTest.Reply.ok(i, "\"i\"");
        v2.tables = r -> {
            try {
                String name = r.substring("tables/".length(), r.indexOf(' '));
                return SimulationDataV2FacadeTest.Reply.ok(table(NonSpatialTableId.fromValue(name), 4242L), null);
            } catch (Exception e) {
                throw new AssertionError(e);
            }
        };
    }

    // ------------------------------------------------------------------ the switch

    @Test
    public void theGroupSwitchIsOffByDefaultAndReadOnEachCall() throws Exception {
        String previous = System.getProperty(SimulationDataV2Facade.NON_SPATIAL_PROPERTY);
        try {
            System.clearProperty(SimulationDataV2Facade.NON_SPATIAL_PROPERTY);
            SimulationDataV2Facade f = new SimulationDataV2Facade(rpc, v2);
            assertDoesNotReachV2(f);
            System.setProperty(SimulationDataV2Facade.NON_SPATIAL_PROPERTY, "true");
            serve(ODE_INFO);
            f.getODEData(ID);
            assertEquals(List.of("tables/values 123/2"), v2.nonSpatialRequests, "read on each call: on once the property is");
        } finally {
            if (previous == null) {
                System.clearProperty(SimulationDataV2Facade.NON_SPATIAL_PROPERTY);
            } else {
                System.setProperty(SimulationDataV2Facade.NON_SPATIAL_PROPERTY, previous);
            }
        }
    }

    @Test
    public void withTheGroupSwitchOffEveryMethodIsRpc() {
        nonSpatial = false;
        assertDoesNotReachV2(facade());
    }

    @Test
    public void theMeasurementSwitchOffTurnsTheGroupOffToo() {
        enabled = false;   // vcell.desktop.dataV2=false
        assertDoesNotReachV2(facade());
    }

    @Test
    public void otherIdentifiersStayOnRpc() throws Exception {
        VCDataIdentifier merged = new cbit.vcell.simdata.MergedDataInfo(SimulationDataV2FacadeTest.OWNER,
                new VCDataIdentifier[]{ID}, new String[]{"a"});
        VCDataIdentifier oldStyle = cbit.vcell.solver.VCSimulationDataIdentifierOldStyle
                .createVCSimulationDataIdentifierOldStyle(SimulationDataV2FacadeTest.ID);
        SimulationDataV2Facade f = facade();
        for (VCDataIdentifier id : List.of(merged, oldStyle)) {
            assertSame(rpc.ode, f.getODEData(id));
            assertSame(rpc.batch, f.getLangevinBatchResultSet(id));
            assertSame(rpc.species, f.getNFSimMolecularConfigurations(id));
            f.getLangevinTrajectory(id);
        }
        assertEquals(8, rpc.nonSpatialCalls.size());
        // field data has no non-spatial results: refused with the group on, no RPC call (2026-12-16)
        VCDataIdentifier fd = SimulationDataV2FacadeTest.FD;
        for (org.junit.jupiter.api.function.Executable call : List.<org.junit.jupiter.api.function.Executable>of(
                () -> f.getODEData(fd), () -> f.getLangevinBatchResultSet(fd), () -> f.getNFSimMolecularConfigurations(fd),
                () -> f.getLangevinTrajectory(fd))) {
            assertEquals(SimulationDataV2Facade.FIELD_DATA_NON_SPATIAL_REFUSED,
                    org.junit.jupiter.api.Assertions.assertThrows(DataAccessException.class, call).getMessage());
        }
        assertEquals(8, rpc.nonSpatialCalls.size(), "field data: no RPC call");
        assertEquals(List.of(), v2.requests, "no info request either");
        assertEquals(List.of(), v2.nonSpatialRequests);
    }

    private void assertDoesNotReachV2(SimulationDataV2Facade f) {
        try {
            assertSame(rpc.ode, f.getODEData(ID));
            assertSame(rpc.batch, f.getLangevinBatchResultSet(ID));
            assertSame(rpc.species, f.getNFSimMolecularConfigurations(ID));
            assertNull(f.getLangevinTrajectory(ID));
        } catch (DataAccessException e) {
            throw new AssertionError(e);
        }
        assertEquals(List.of("getODEData", "getLangevinBatchResultSet", "getNFSimMolecularConfigurations",
                "getLangevinTrajectory"), rpc.nonSpatialCalls);
        assertEquals(List.of(), v2.requests, "no info request");
        assertEquals(List.of(), v2.nonSpatialRequests, "no non-spatial request");
    }

    // ------------------------------------------------------------------ an ODE open (ODEDataManager.connect's order)

    @Test
    public void anOdeOpenIsInfoAndOneTable() throws Exception {
        serve(ODE_INFO);
        SimulationDataV2Facade f = facade();
        assertNull(f.getLangevinBatchResultSet(ID), "no batch tables listed: null, as ODEDataManager takes RPC's empty set");
        ODESimData data = f.getODEData(ID);
        assertNull(f.getNFSimMolecularConfigurations(ID), "no species listed");
        assertNull(f.getLangevinTrajectory(ID), "no trajectory listed");
        assertEquals(List.of("info 123/2"), v2.requests, "one info for the four calls");
        assertEquals(List.of("tables/values 123/2"), v2.nonSpatialRequests);
        assertEquals(List.of(), rpc.nonSpatialCalls, "nothing over RPC");

        assertEquals(3, data.getRowCount());
        assertEquals(List.of("t", "A", "twiceA"), names(data));
        assertEquals("A display", data.getColumnDescriptions(1).getDisplayName());
        assertInstanceOf(FunctionColumnDescription.class, data.getColumnDescriptions(2));
        assertEquals(ID.getID(), data.getMathName(), "RPC's mathName");
        assertNull(data.getHdf5FileBytes(), "dropped (NS-4)");
        double[] a = data.extractColumn(1);
        assertTrue(Double.isNaN(a[1]));
        assertEquals(Double.doubleToRawLongBits(-0.0), Double.doubleToRawLongBits(a[2]), "-0.0 kept");
        double[] twice = data.extractColumn(2);
        assertEquals(2.0, twice[0], "functions evaluated on the client (NS-1)");
        assertTrue(Double.isNaN(twice[1]));
    }

    @Test
    public void theInfoIsRevalidatedOnceStale() throws Exception {
        serve(ODE_INFO);
        SimulationDataV2Facade f = facade();
        f.getLangevinBatchResultSet(ID);
        now.addAndGet(SimulationDataV2Facade.INFO_FRESH_MILLIS);
        f.getNFSimMolecularConfigurations(ID);
        assertEquals(List.of("info 123/2", "info 123/2 If-None-Match=\"i\""), v2.requests);
    }

    @Test
    public void withoutArrowATableReadFailsBeforeAnyRequest() {
        arrow = false;
        serve(ODE_INFO);
        DataAccessException e = assertThrows(DataAccessException.class, () -> facade().getODEData(ID));
        assertEquals(SimulationDataV2Facade.ARROW_MISSING, e.getMessage());
        assertEquals(List.of(), v2.nonSpatialRequests);
        assertEquals(List.of(), rpc.nonSpatialCalls, "not RPC either (D-25)");
    }

    // ------------------------------------------------------------------ D7, the batch

    @Test
    public void aBatchIsEachListedTableBuiltAsRpcsSet() throws Exception {
        List<NonSpatialTableId> tables = new ArrayList<>(List.of(NonSpatialTableId.VALUES));
        tables.addAll(NonSpatialTableMapper.BATCH_TABLES);
        serve(info(tables, false, false, false));
        LangevinBatchResultSet batch = facade().getLangevinBatchResultSet(ID);
        assertNotNull(batch);
        assertEquals(7, v2.nonSpatialRequests.size());
        for (NonSpatialTableId t : NonSpatialTableMapper.BATCH_TABLES) {
            assertTrue(v2.nonSpatialRequests.contains("tables/" + t.value() + " 123/2"), t.value());
        }
        assertFalse(v2.nonSpatialRequests.contains("tables/values 123/2"), "values is D6's, not D7's");
        assertNotNull(batch.getOdeSimDataAvg());
        assertNotNull(batch.getOdeSimDataMin());
        assertNotNull(batch.getOdeSimDataMax());
        assertNotNull(batch.getOdeSimDataStd());
        assertNotNull(batch.getOdeSimDataClusterCounts());
        assertNotNull(batch.getOdeSimDataClusterMean());
        assertNotNull(batch.getOdeSimDataClusterOverall());
        assertEquals(4242L, batch.getOdeDataInfo().getTimeStamp(), "RPC's ODEDataInfo: the data file's time");
        assertEquals(ID.getOwner(), batch.getOdeDataInfo().getUser());
        assertEquals(ID.getID(), batch.getOdeDataInfo().getSimID());
        assertEquals(List.of(), rpc.nonSpatialCalls);
    }

    @Test
    public void aBatchWithSomeTablesHasOnlyThose() throws Exception {
        serve(info(List.of(NonSpatialTableId.VALUES, NonSpatialTableId.MEAN, NonSpatialTableId.CLUSTER_COUNTS), false, false, false));
        LangevinBatchResultSet batch = facade().getLangevinBatchResultSet(ID);
        assertNotNull(batch.getOdeSimDataAvg());
        assertNotNull(batch.getOdeSimDataClusterCounts());
        assertNull(batch.getOdeSimDataMin());
        assertNull(batch.getOdeSimDataClusterOverall());
        assertEquals(2, v2.nonSpatialRequests.size());
    }

    @Test
    public void aBatchTableFailingFailsTheBatchAndNeverGoesToRpc() {
        serve(info(List.of(NonSpatialTableId.VALUES, NonSpatialTableId.MEAN, NonSpatialTableId.MAX), false, false, false));
        v2.tables = r -> r.startsWith("tables/max")
                ? SimulationDataV2FacadeTest.Reply.fail(SimulationDataV2FacadeTest.problem(500, "internal-error"))
                : SimulationDataV2FacadeTest.Reply.ok(uncheckedTable(NonSpatialTableId.MEAN), null);
        DataAccessException e = assertThrows(DataAccessException.class, () -> facade().getLangevinBatchResultSet(ID));
        assertTrue(e.getMessage().contains("max"), e.getMessage());
        assertEquals(List.of(), rpc.nonSpatialCalls, "no RPC fallback (D-25)");
    }

    @Test
    public void aTableAnswerOfAnotherTableIsAFailure() {
        serve(ODE_INFO);
        v2.tables = r -> SimulationDataV2FacadeTest.Reply.ok(uncheckedTable(NonSpatialTableId.MEAN), null);
        DataAccessException e = assertThrows(DataAccessException.class, () -> facade().getODEData(ID));
        assertTrue(e.getMessage().contains("answered the mean table"), e.getMessage());
    }

    static byte[] uncheckedTable(NonSpatialTableId id) {
        try {
            return table(id, 1L);
        } catch (Exception e) {
            throw new AssertionError(e);
        }
    }

    // ------------------------------------------------------------------ D25, NFSim species

    @Test
    public void nfsimSpeciesAreTheMapInOrder() throws Exception {
        serve(info(List.of(NonSpatialTableId.VALUES), true, false, false));
        Map<String, Integer> map = new LinkedHashMap<>();
        map.put("B()", 3);
        map.put("A(x)", 7);
        map.put("A(x!1).B(y!1)", 1);
        v2.species = r -> SimulationDataV2FacadeTest.Reply.ok(NfsimSpeciesMapper.toDto(map, "sv"), null);
        NFSimMolecularConfigurations c = facade().getNFSimMolecularConfigurations(ID);
        assertEquals(new ArrayList<>(map.entrySet()), new ArrayList<>(c.getMolecularConfigurations().entrySet()));
        assertEquals(List.of("nfsim-species 123/2"), v2.nonSpatialRequests);
    }

    // ------------------------------------------------------------------ D8, the trajectory

    @Test
    public void aTrajectoryIsParsedWithItsSiteNames() throws Exception {
        serve(info(List.of(NonSpatialTableId.VALUES), false, true, true));
        byte[] trajectory = Files.readAllBytes(TRAJECTORY);
        byte[] siteIds = Files.readAllBytes(SITE_IDS);
        v2.files = r -> SimulationDataV2FacadeTest.Reply.ok(r.contains("site-ids") ? siteIds : trajectory, null);
        SpringSaladTrajectory t = facade().getLangevinTrajectory(ID);
        SpringSaladTrajectory expected;
        try (var in = Files.newInputStream(TRAJECTORY); var ids = Files.newInputStream(SITE_IDS)) {
            expected = org.vcell.api.mapping.data.LangevinTrajectoryMapper.toTrajectory(in, ids);
        }
        assertEquals(expected.getFrames().size(), t.getFrames().size());
        assertFalse(t.getSiteIdentities().isEmpty(), "named");
        assertEquals(expected.getSiteIdentities().keySet(), t.getSiteIdentities().keySet());
        assertEquals(List.of("langevin-trajectory/site-ids 123/2", "langevin-trajectory 123/2"), v2.nonSpatialRequests);
    }

    @Test
    public void aTrajectoryWithoutListedSiteNamesAsksOnlyForTheFile() throws Exception {
        serve(info(List.of(NonSpatialTableId.VALUES), false, true, false));
        byte[] trajectory = Files.readAllBytes(TRAJECTORY);
        v2.files = r -> SimulationDataV2FacadeTest.Reply.ok(trajectory, null);
        SpringSaladTrajectory t = facade().getLangevinTrajectory(ID);
        assertTrue(t.getSiteIdentities().isEmpty());
        assertEquals(List.of("langevin-trajectory 123/2"), v2.nonSpatialRequests);
    }

    @Test
    public void siteNamesGoneSinceInfoCostOnlyTheNamesButOtherFailuresFail() throws Exception {
        serve(info(List.of(NonSpatialTableId.VALUES), false, true, true));
        byte[] trajectory = Files.readAllBytes(TRAJECTORY);
        v2.files = r -> r.contains("site-ids")
                ? SimulationDataV2FacadeTest.Reply.fail(SimulationDataV2FacadeTest.problem(404, "not-found"))
                : SimulationDataV2FacadeTest.Reply.ok(trajectory, null);
        assertTrue(facade().getLangevinTrajectory(ID).getSiteIdentities().isEmpty());

        v2.files = r -> r.contains("site-ids")
                ? SimulationDataV2FacadeTest.Reply.fail(SimulationDataV2FacadeTest.problem(500, "internal-error"))
                : SimulationDataV2FacadeTest.Reply.ok(trajectory, null);
        assertThrows(DataAccessException.class, () -> facade().getLangevinTrajectory(ID));
        assertEquals(List.of(), rpc.nonSpatialCalls);
    }

    // ------------------------------------------------------------------ failures (D-25: never RPC)

    @Test
    public void failuresAreReportedAndNeverRepeatedOverRpc() {
        serve(ODE_INFO);
        v2.tables = r -> SimulationDataV2FacadeTest.Reply.fail(SimulationDataV2FacadeTest.problem(404, "not-found"));
        assertThrows(ObjectNotFoundException.class, () -> facade().getODEData(ID));
        v2.tables = r -> SimulationDataV2FacadeTest.Reply.fail(SimulationDataV2FacadeTest.problem(404, "no-results"));
        DataAccessException noResults = assertThrows(DataAccessException.class, () -> facade().getODEData(ID));
        assertFalse(noResults instanceof ObjectNotFoundException);
        v2.tables = r -> SimulationDataV2FacadeTest.Reply.fail(SimulationDataV2FacadeTest.problem(503, "service-unavailable"));
        assertThrows(DataAccessException.class, () -> facade().getODEData(ID));
        v2.tables = r -> SimulationDataV2FacadeTest.Reply.fail(new ApiException(0, "connection reset"));
        assertThrows(DataAccessException.class, () -> facade().getODEData(ID));
        v2.tables = r -> SimulationDataV2FacadeTest.Reply.ok(new byte[]{1, 2, 3}, null);   // not Arrow
        assertThrows(DataAccessException.class, () -> facade().getODEData(ID));

        v2.info = r -> SimulationDataV2FacadeTest.Reply.fail(SimulationDataV2FacadeTest.problem(401, "not-authenticated"));
        assertThrows(DataAccessException.class, () -> facade().getLangevinBatchResultSet(ID));
        assertThrows(DataAccessException.class, () -> facade().getNFSimMolecularConfigurations(ID));
        assertThrows(DataAccessException.class, () -> facade().getLangevinTrajectory(ID));

        serve(info(List.of(NonSpatialTableId.VALUES), true, false, false));
        v2.species = r -> SimulationDataV2FacadeTest.Reply.fail(SimulationDataV2FacadeTest.problem(500, "internal-error"));
        assertThrows(DataAccessException.class, () -> facade().getNFSimMolecularConfigurations(ID));

        assertEquals(List.of(), rpc.nonSpatialCalls, "no RPC fallback (D-25)");
    }

    static List<String> names(ODESimData data) {
        List<String> names = new ArrayList<>();
        for (int i = 0; i < data.getColumnDescriptionsCount(); i++) {
            names.add(data.getColumnDescriptions(i).getName());
        }
        return names;
    }
}
