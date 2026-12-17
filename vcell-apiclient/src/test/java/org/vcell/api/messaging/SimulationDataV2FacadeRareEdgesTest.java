package org.vcell.api.messaging;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;
import java.util.stream.Stream;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.vcell.api.dto.data.DatasetInfo;
import org.vcell.api.dto.data.DatasetOutputs;
import org.vcell.api.dto.data.DatasetVariable;
import org.vcell.api.dto.data.FunctionOrigin;
import org.vcell.api.dto.data.MeshKind;
import org.vcell.api.dto.data.MeshSummary;
import org.vcell.api.dto.data.ResultsFormat;
import org.vcell.api.dto.data.VariableKind;
import org.vcell.api.mapping.data.MeshMapper;
import org.vcell.api.messaging.SimulationDataV2FacadeTest.FakeRpc;
import org.vcell.api.messaging.SimulationDataV2FacadeTest.FakeV2;
import org.vcell.api.messaging.SimulationDataV2FacadeTest.Reply;
import org.vcell.util.Coordinate;
import org.vcell.util.DataAccessException;

import cbit.vcell.geometry.CurveSelectionInfo;
import cbit.vcell.geometry.PolyLine;
import cbit.vcell.math.VariableType;
import cbit.vcell.simdata.SpatialSelection;
import cbit.vcell.simdata.SpatialSelectionContour;
import cbit.vcell.simdata.SpatialSelectionVolume;
import cbit.vcell.solvers.CartesianMesh;

/**
 * The last rare data edges, refused locally (lead architect, 2026-12-16; supersedes CD-20): with every switch on, each
 * case below is a {@link DataAccessException} with its own message and no RPC call; with its switch off, it is RPC's, as
 * before. One sweep drives the facade through every case with every switch on and finds the RPC fake never called.
 * Each case's test fails on master, where the case went to RPC (or, for the D4 line scan of a nonspatial variable, failed
 * with a {@code RuntimeException} or a server {@code 400} instead of the D15/D16 refusal).
 */
@Tag("Fast")
@ResourceLock("arrowAllocator")
public class SimulationDataV2FacadeRareEdgesTest {

    static final List<Double> TIMES = SimulationDataV2FacadeTest.TIMES;
    static final String TAG = SimulationDataV2FacadeTest.INFO_TAG;

    // ------------------------------------------------------------------ fixtures

    /** A finite volume result's variables, with one of each kind that has no field values here. */
    static final List<DatasetVariable> VARIABLES = List.of(
            SimulationDataV2FacadeTest.variable("C", VariableKind.VOLUME, "cyt"),
            SimulationDataV2FacadeTest.variable("R", VariableKind.VOLUME_REGION, "cyt"),
            SimulationDataV2FacadeTest.variable("contourV", VariableKind.CONTOUR, null),
            SimulationDataV2FacadeTest.variable("contourR", VariableKind.CONTOUR_REGION, null),
            SimulationDataV2FacadeTest.variable("newKind", VariableKind.UNKNOWN, "cyt"),
            SimulationDataV2FacadeTest.function("posFn", VariableKind.POINT, null, "(2.0 * C)", FunctionOrigin.PREDEFINED),
            SimulationDataV2FacadeTest.function("ppFn", VariableKind.VOLUME, "cyt", "C", FunctionOrigin.POST_PROCESSING),
            SimulationDataV2FacadeTest.function("nsV", VariableKind.NONSPATIAL, "cyt", "(3.0 * C)", FunctionOrigin.PREDEFINED),
            SimulationDataV2FacadeTest.function("undV", VariableKind.UNDETERMINED, "cyt", "(4.0 * C)", FunctionOrigin.PREDEFINED));

    static DatasetInfo info(ResultsFormat format, MeshKind meshKind, List<DatasetVariable> variables) {
        return new DatasetInfo("123", 2, "123", "rv", true, format, TIMES, variables, new DatasetOutputs(true, false), 2,
                List.of(0.0, 0.0, 0.0), List.of(3.0, 1.0, 1.0), "um",
                meshKind == null ? List.of() : List.of(new MeshSummary("0", meshKind, 0, TIMES.size() - 1)));
    }

    static DatasetInfo fieldDataInfo(ResultsFormat format, MeshKind meshKind, List<DatasetVariable> variables) {
        return new DatasetInfo("77", 0, "77", "fdrv", true, format, TIMES, variables, new DatasetOutputs(false, false), 2,
                List.of(0.0, 0.0, 0.0), List.of(3.0, 1.0, 1.0), "um", List.of(new MeshSummary("0", meshKind, 0, TIMES.size() - 1)));
    }

    /** The finite volume result above, its mesh served by v2 (#4-#6). */
    static void finiteVolume(FakeV2 v2) {
        v2.info = req -> Reply.ok(info(ResultsFormat.FINITE_VOLUME, MeshKind.CARTESIAN, VARIABLES), TAG);
        try {
            serveMesh(v2, SimulationDataV2FacadeTest.mesh());
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    /** {@link SimulationDataV2FacadeTest#serveMesh}'s answers, on this fake. */
    static void serveMesh(FakeV2 v2, CartesianMesh mesh) {
        SimulationDataV2FacadeTest t = new SimulationDataV2FacadeTest();
        t.serveMesh(mesh, "mv1");
        v2.mesh = t.v2.mesh;
        v2.volume = t.v2.volume;
        v2.membrane = t.v2.membrane;
    }

    static void format(FakeV2 v2, ResultsFormat format) {
        v2.info = req -> Reply.ok(info(format, null, VARIABLES), TAG);
    }

    /** A line along the mesh's first row, from volume element 0 to 3: it crosses a membrane (element 0, between 0 and 1). */
    static SpatialSelectionVolume crossingLine(VariableType type) {
        try {
            CartesianMesh mesh = SimulationDataV2FacadeTest.mesh();
            return new SpatialSelectionVolume(new CurveSelectionInfo(new PolyLine(new Coordinate[]{
                    mesh.getCoordinateFromVolumeIndex(0), mesh.getCoordinateFromVolumeIndex(3)})), type, mesh);
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    static SpatialSelectionContour contour() {
        try {
            return new SpatialSelectionContour(new CurveSelectionInfo(new PolyLine(new Coordinate[]{
                    new Coordinate(0, 0, 0), new Coordinate(1, 0, 0)})), VariableType.CONTOUR,
                    SimulationDataV2FacadeTest.mesh(), new int[]{0, 1});
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    static org.vcell.util.document.TimeSeriesJobSpec series(String variable, int[][] crossings) {
        return new org.vcell.util.document.TimeSeriesJobSpec(new String[]{variable}, new int[][]{{0, 1}}, crossings, 0.0,
                1, 1.0, SimulationDataV2FacadeTest.BACKGROUND);
    }

    // ------------------------------------------------------------------ the cases

    interface Call {
        Object on(SimulationDataV2Facade facade) throws Exception;
    }

    /** The switch whose being off sends a case to RPC: the master switch (D5/D15/D13), or the case's group switch. */
    enum Switch { MASTER, TIME_SERIES, VIEWER_DATA, NON_SPATIAL }

    /**
     * One rare edge: what v2 answers, the call, the message it is refused with, the RPC call it was before (and is with
     * {@code off} off).
     */
    record Case(String name, Consumer<FakeV2> serve, Call call, String message, String rpcCall, Switch off) {
        @Override
        public String toString() {
            return name;
        }
    }

    static DatasetVariable stored(String name) {
        return VARIABLES.stream().filter(v -> v.name().equals(name)).findFirst().orElseThrow();
    }

    static Stream<Case> cases() {
        List<Case> cases = new ArrayList<>();
        // 1. a finite volume mesh the server answers 400 unsupported-mesh (D5), and D15 of contour variables (CD-20's two)
        cases.add(new Case("D5 unsupported-mesh", v2 -> {
            finiteVolume(v2);
            v2.mesh = req -> Reply.fail(SimulationDataV2FacadeTest.validation(MeshMapper.UNSUPPORTED_MESH));
        }, f -> f.getMesh(SimulationDataV2FacadeTest.ID), SimulationDataV2Facade.UNSUPPORTED_MESH_REFUSED, "getMesh",
                Switch.MASTER));
        for (String v : List.of("contourV", "contourR")) {
            cases.add(new Case("D15 " + stored(v).kind().value(), SimulationDataV2FacadeRareEdgesTest::finiteVolume,
                    f -> f.getSimDataBlock(null, SimulationDataV2FacadeTest.ID, v, 0.5),
                    SimulationDataV2Facade.refusedVariable(v, stored(v), false), "getSimDataBlock " + v, Switch.MASTER));
        }
        // the rest of D15's RPC residuals (kinds outside FIELD_KINDS, post-processing functions of another kind)
        for (String v : List.of("newKind", "ppFn")) {
            cases.add(new Case("D15 " + v, SimulationDataV2FacadeRareEdgesTest::finiteVolume,
                    f -> f.getSimDataBlock(null, SimulationDataV2FacadeTest.ID, v, 0.5),
                    SimulationDataV2Facade.refusedVariable(v, stored(v), false), "getSimDataBlock " + v, Switch.MASTER));
        }
        DatasetVariable fdPostProcessing = SimulationDataV2FacadeTest.variable("pp", VariableKind.POST_PROCESSING, null);
        cases.add(new Case("D15 field data post-processing variable",
                v2 -> v2.fdInfo = req -> Reply.ok(fieldDataInfo(ResultsFormat.FINITE_VOLUME, MeshKind.CARTESIAN,
                        List.of(fdPostProcessing)), TAG),
                f -> f.getSimDataBlock(null, SimulationDataV2FacadeTest.FD, "pp", 0.5),
                SimulationDataV2Facade.refusedVariable("pp", fdPostProcessing, true), "getSimDataBlock pp", Switch.MASTER));
        // 2. D5 of a mesh kind other than cartesian or moving-boundary, and of field data made from Chombo results
        for (MeshKind kind : List.of(MeshKind.UNKNOWN)) {
            cases.add(new Case("D5 a mesh of a kind this client does not know",
                    v2 -> v2.info = req -> Reply.ok(info(ResultsFormat.FINITE_VOLUME, kind, VARIABLES), TAG),
                    f -> f.getMesh(SimulationDataV2FacadeTest.ID), SimulationDataV2Facade.refusedMeshKind(kind), "getMesh",
                    Switch.MASTER));
        }
        cases.add(new Case("D5 Chombo field data",
                v2 -> v2.fdInfo = req -> Reply.ok(fieldDataInfo(ResultsFormat.CHOMBO, MeshKind.CHOMBO, List.of()), TAG),
                f -> f.getMesh(SimulationDataV2FacadeTest.FD), SimulationDataV2Facade.CHOMBO_FIELD_DATA_MESH_REFUSED,
                "getMesh", Switch.MASTER));
        // 3. a results format this client does not know: D5, D15, D13, D16, D4
        cases.add(new Case("D5 unknown format", v2 -> format(v2, ResultsFormat.UNKNOWN),
                f -> f.getMesh(SimulationDataV2FacadeTest.ID),
                SimulationDataV2Facade.refusedUnknownFormat(SimulationDataV2Facade.MESH_OF_THESE_RESULTS), "getMesh",
                Switch.MASTER));
        cases.add(new Case("D15 unknown format", v2 -> format(v2, ResultsFormat.UNKNOWN),
                f -> f.getSimDataBlock(null, SimulationDataV2FacadeTest.ID, "C", 0.5),
                SimulationDataV2Facade.refusedUnknownFormat(SimulationDataV2Facade.FIELD_VALUES_OF_THESE_RESULTS),
                "getSimDataBlock C", Switch.MASTER));
        cases.add(new Case("D13 unknown format", v2 -> format(v2, ResultsFormat.UNKNOWN),
                f -> f.getParticleDataBlock(SimulationDataV2FacadeTest.ID, 0.5),
                SimulationDataV2Facade.refusedUnknownFormat(SimulationDataV2Facade.PARTICLES_OF_THESE_RESULTS),
                "getParticleDataBlock", Switch.MASTER));
        // D16 and D4 of every format v2 has no time series of: unknown, and COMSOL and non-spatial (G5 "other formats")
        for (ResultsFormat format : List.of(ResultsFormat.UNKNOWN, ResultsFormat.COMSOL, ResultsFormat.NONSPATIAL)) {
            cases.add(new Case("D16 " + format.value() + " format", v2 -> format(v2, format),
                    f -> f.getTimeSeriesValues(null, SimulationDataV2FacadeTest.ID, series("C", null)),
                    SimulationDataV2Facade.refusedSeriesFormat(format, SimulationDataV2Facade.TIME_SERIES_OF_THESE_RESULTS),
                    "getTimeSeriesValues", Switch.TIME_SERIES));
            cases.add(new Case("D4 " + format.value() + " format", v2 -> format(v2, format),
                    f -> f.getLineScan(null, SimulationDataV2FacadeTest.ID, "C", 0.5, crossingLine(VariableType.VOLUME)),
                    SimulationDataV2Facade.refusedSeriesFormat(format, SimulationDataV2Facade.LINE_SCANS_OF_THESE_RESULTS),
                    "getLineScan C", Switch.TIME_SERIES));
        }
        // 4. crossings on a volume-region variable: served from v2, unadjusted (option A; tests below)
        cases.add(new Case("D4 a contour selection", SimulationDataV2FacadeRareEdgesTest::finiteVolume,
                f -> f.getLineScan(null, SimulationDataV2FacadeTest.ID, "C", 0.5, contour()),
                SimulationDataV2Facade.CONTOUR_SELECTION_REFUSED, "getLineScan C", Switch.TIME_SERIES));
        // 5. point functions (D15), and D4 line scans of a nonspatial (or undetermined) variable
        cases.add(new Case("D15 a point function", SimulationDataV2FacadeRareEdgesTest::finiteVolume,
                f -> f.getSimDataBlock(null, SimulationDataV2FacadeTest.ID, "posFn", 0.5),
                SimulationDataV2Facade.refusedVariable("posFn", stored("posFn"), false), "getSimDataBlock posFn",
                Switch.MASTER));
        for (String v : List.of("nsV", "undV")) {
            cases.add(new Case("D4 a " + stored(v).kind().value() + " variable", SimulationDataV2FacadeRareEdgesTest::finiteVolume,
                    f -> f.getLineScan(null, SimulationDataV2FacadeTest.ID, v, 0.5, crossingLine(VariableType.VOLUME)),
                    SimulationDataV2Facade.refusedKind(v, stored(v).kind()), "getLineScan " + v, Switch.TIME_SERIES));
        }
        // field data with the 3D viewer data or non-spatial group on (no endpoints under {fd}; review of this change)
        org.vcell.util.document.ExternalDataIdentifier fd = SimulationDataV2FacadeTest.FD;
        String viewer = SimulationDataV2Facade.FIELD_DATA_VIEWER_DATA_REFUSED;
        cases.add(new Case("D23 field data", v2 -> { }, f -> f.getVtuVarInfos(null, fd), viewer, "getVtuVarInfos",
                Switch.VIEWER_DATA));
        cases.add(new Case("D21 field data", v2 -> { }, f -> f.getEmptyVtuMeshFiles(fd, 0), viewer,
                "getEmptyVtuMeshFiles", Switch.VIEWER_DATA));
        cases.add(new Case("D22 field data", v2 -> { }, f -> f.getVtuMeshData(null, fd, null, 0.5), viewer,
                "getVtuMeshData", Switch.VIEWER_DATA));
        cases.add(new Case("D9 field data", v2 -> { }, f -> f.getFenicsBundleFile(fd, "a"), viewer,
                "getFenicsBundleFile", Switch.VIEWER_DATA));
        cases.add(new Case("D12 field data", v2 -> { }, f -> f.getFenicsBundleFiles(fd, new String[]{"a"}), viewer,
                "getFenicsBundleFiles", Switch.VIEWER_DATA));
        cases.add(new Case("D11 field data", v2 -> { },
                f -> f.getFenicsBundleSamples(fd, new String[]{"a"}, new int[]{0}, new int[]{0}), viewer,
                "getFenicsBundleSamples", Switch.VIEWER_DATA));
        cases.add(new Case("D10 field data", v2 -> { },
                f -> f.getFenicsBundleLocatedSamples(fd, "m", "c", new String[0], new double[3], false, new int[]{0}),
                viewer, "getFenicsBundleLocatedSamples", Switch.VIEWER_DATA));
        String nonSpatial = SimulationDataV2Facade.FIELD_DATA_NON_SPATIAL_REFUSED;
        cases.add(new Case("D6 field data", v2 -> { }, f -> f.getODEData(fd), nonSpatial, "getODEData", Switch.NON_SPATIAL));
        cases.add(new Case("D7 field data", v2 -> { }, f -> f.getLangevinBatchResultSet(fd), nonSpatial,
                "getLangevinBatchResultSet", Switch.NON_SPATIAL));
        cases.add(new Case("D25 field data", v2 -> { }, f -> f.getNFSimMolecularConfigurations(fd), nonSpatial,
                "getNFSimMolecularConfigurations", Switch.NON_SPATIAL));
        cases.add(new Case("D8 field data", v2 -> { }, f -> f.getLangevinTrajectory(fd), nonSpatial,
                "getLangevinTrajectory", Switch.NON_SPATIAL));
        return cases.stream();
    }

    /** {@link FakeRpc}, recording the 3D viewer data and non-spatial calls too (its defaults throw). */
    static class Rpc extends FakeRpc {
        private Object record(String call) {
            calls.add(call);
            return null;
        }

        @Override
        public org.vcell.vis.io.VtuVarInfo[] getVtuVarInfos(cbit.vcell.simdata.OutputContext oc,
                org.vcell.util.document.VCDataIdentifier id) {
            return (org.vcell.vis.io.VtuVarInfo[]) record("getVtuVarInfos");
        }

        @Override
        public org.vcell.vis.io.VtuFileContainer getEmptyVtuMeshFiles(org.vcell.util.document.VCDataIdentifier id, int t) {
            return (org.vcell.vis.io.VtuFileContainer) record("getEmptyVtuMeshFiles");
        }

        @Override
        public double[] getVtuMeshData(cbit.vcell.simdata.OutputContext oc, org.vcell.util.document.VCDataIdentifier id,
                org.vcell.vis.io.VtuVarInfo v, double time) {
            return (double[]) record("getVtuMeshData");
        }

        @Override
        public byte[] getFenicsBundleFile(org.vcell.util.document.VCDataIdentifier id, String path) {
            return (byte[]) record("getFenicsBundleFile");
        }

        @Override
        public byte[][] getFenicsBundleFiles(org.vcell.util.document.VCDataIdentifier id, String[] paths) {
            return (byte[][]) record("getFenicsBundleFiles");
        }

        @Override
        public org.vcell.solver.fenics.FenicsSamples getFenicsBundleSamples(org.vcell.util.document.VCDataIdentifier id,
                String[] arrayPaths, int[] indices, int[] rows) {
            return (org.vcell.solver.fenics.FenicsSamples) record("getFenicsBundleSamples");
        }

        @Override
        public org.vcell.solver.fenics.FenicsLocatedSamples getFenicsBundleLocatedSamples(
                org.vcell.util.document.VCDataIdentifier id, String meshPath, String coordsPath, String[] arrayPaths,
                double[] points, boolean snap, int[] rows) {
            return (org.vcell.solver.fenics.FenicsLocatedSamples) record("getFenicsBundleLocatedSamples");
        }

        @Override
        public cbit.vcell.solver.ode.ODESimData getODEData(org.vcell.util.document.VCDataIdentifier id) {
            return (cbit.vcell.solver.ode.ODESimData) record("getODEData");
        }

        @Override
        public cbit.vcell.simdata.LangevinBatchResultSet getLangevinBatchResultSet(org.vcell.util.document.VCDataIdentifier id) {
            return (cbit.vcell.simdata.LangevinBatchResultSet) record("getLangevinBatchResultSet");
        }

        @Override
        public org.vcell.solver.nfsim.NFSimMolecularConfigurations getNFSimMolecularConfigurations(
                org.vcell.util.document.VCDataIdentifier id) {
            return (org.vcell.solver.nfsim.NFSimMolecularConfigurations) record("getNFSimMolecularConfigurations");
        }

        @Override
        public cbit.vcell.simdata.SpringSaladTrajectory getLangevinTrajectory(org.vcell.util.document.VCDataIdentifier id) {
            return (cbit.vcell.simdata.SpringSaladTrajectory) record("getLangevinTrajectory");
        }
    }

    final AtomicLong now = new AtomicLong(1_000_000);

    /** The facade with every switch on (master, 3D viewer data, non-spatial, time series), Arrow available. */
    SimulationDataV2Facade everySwitchOn(FakeRpc rpc, FakeV2 v2) {
        SimulationDataV2Facade f = new SimulationDataV2Facade(rpc, v2, () -> true, () -> true, () -> true, () -> true, now::get);
        f.setTimeSeriesEnabledForTesting(() -> true);
        return f;
    }

    // ------------------------------------------------------------------ tests

    /** Each case: refused with its message, no RPC call. */
    @ParameterizedTest(name = "{0}")
    @MethodSource("cases")
    public void refusedWithItsMessageAndNoRpcCall(Case c) {
        Rpc rpc = new Rpc();
        FakeV2 v2 = new FakeV2();
        c.serve().accept(v2);
        SimulationDataV2Facade f = everySwitchOn(rpc, v2);
        DataAccessException e = assertThrows(DataAccessException.class, () -> c.call().on(f), c.name());
        assertEquals(c.message(), e.getMessage(), c.name());
        assertEquals(List.of(), rpc.calls, c.name() + ": no RPC call");
    }

    /** Each case with its switch off: the RPC call, as on master, and no v2 request. */
    @ParameterizedTest(name = "{0}")
    @MethodSource("cases")
    public void withItsSwitchOffItIsRpcAsBefore(Case c) throws Exception {
        Rpc rpc = new Rpc();
        FakeV2 v2 = new FakeV2();
        c.serve().accept(v2);
        boolean master = c.off() != Switch.MASTER;
        boolean viewer = c.off() != Switch.VIEWER_DATA;
        boolean nonSpatial = c.off() != Switch.NON_SPATIAL;
        SimulationDataV2Facade f = new SimulationDataV2Facade(rpc, v2, () -> true, () -> master, () -> viewer,
                () -> nonSpatial, now::get);
        f.setTimeSeriesEnabledForTesting(() -> c.off() != Switch.TIME_SERIES);
        c.call().on(f);
        assertEquals(List.of(c.rpcCall()), rpc.calls, c.name());
        assertEquals(List.of(), v2.requests, c.name() + ": no v2 request");
        if (c.off() != Switch.MASTER) {
            // and with the master switch off too
            Rpc rpc2 = new Rpc();
            FakeV2 v22 = new FakeV2();
            c.serve().accept(v22);
            SimulationDataV2Facade g = new SimulationDataV2Facade(rpc2, v22, () -> true, () -> false, () -> true,
                    () -> true, now::get);
            g.setTimeSeriesEnabledForTesting(() -> true);
            c.call().on(g);
            assertEquals(List.of(c.rpcCall()), rpc2.calls, c.name() + ", master switch off");
        }
    }

    /** The finite volume result with every switch on, its v2 time series answering 100 * index + time index. */
    SimulationDataV2Facade servedRegion(Rpc rpc, FakeV2 v2) {
        finiteVolume(v2);
        SimulationDataV2FacadeTest t = new SimulationDataV2FacadeTest();
        t.serveTimeSeries();
        v2.timeSeries = t.v2.timeSeries;
        return everySwitchOn(rpc, v2);
    }

    /**
     * Option A (lead architect, 2026-12-16): a kymograph (D16) of a volume-region variable across a membrane is the
     * region values over v2, its crossings not sent, no RPC call. Hand-computed: the fake answers 100 * index + time
     * index, so region 0 is 0, 1, 2 and region 1 is 100, 101, 102 at t = 0, 0.5, 1.
     */
    @Test
    public void aKymographOfAVolumeRegionVariableAcrossAMembraneIsItsRegionValues() throws Exception {
        Rpc rpc = new Rpc();
        FakeV2 v2 = new FakeV2();
        SimulationDataV2Facade f = servedRegion(rpc, v2);
        org.vcell.util.document.TSJobResultsNoStats r = (org.vcell.util.document.TSJobResultsNoStats)
                f.getTimeSeriesValues(null, SimulationDataV2FacadeTest.ID, series("R", new int[][]{{-1, 0}}));
        org.junit.jupiter.api.Assertions.assertArrayEquals(
                new double[][]{{0.0, 0.5, 1.0}, {0, 1, 2}, {100, 101, 102}}, r.getTimesAndValues(0));
        org.vcell.api.dto.data.TimeSeriesQuery q = (org.vcell.api.dto.data.TimeSeriesQuery) v2.timeSeriesQueries.get(0);
        org.junit.jupiter.api.Assertions.assertNull(
                ((org.vcell.api.dto.data.IndexPoints) q.series().get(0).points()).crossingMembraneIndices());
        assertEquals(List.of(), rpc.calls);
    }

    /**
     * Option A: a line scan (D4) of a volume-region variable across a membrane is the region values at the sampled
     * region indexes, its crossings not sent, no RPC call. Hand-computed: the fake answers 10 * index per sample.
     */
    @Test
    public void aLineScanOfAVolumeRegionVariableAcrossAMembraneIsItsRegionValues() throws Exception {
        Rpc rpc = new Rpc();
        FakeV2 v2 = new FakeV2();
        finiteVolume(v2);
        v2.timeSeries = q -> {
            org.vcell.api.dto.data.LineScanQuery query = (org.vcell.api.dto.data.LineScanQuery) q;
            return Reply.ok(new org.vcell.api.dto.data.LineScan(query.variable(), VariableKind.VOLUME_REGION,
                    query.timeIndex(), TIMES.get(query.timeIndex()),
                    query.samples().indices().stream().map(i -> 10.0 * i).toList()), null);
        };
        SpatialSelectionVolume line = crossingLine(VariableType.VOLUME_REGION);
        line.setMesh(SimulationDataV2FacadeTest.mesh());
        SpatialSelection.SSHelper h = line.getIndexSamples(0.0, 1.0);
        cbit.plot.PlotData plot = everySwitchOn(rpc, v2).getLineScan(null, SimulationDataV2FacadeTest.ID, "R", 0.5,
                crossingLine(VariableType.VOLUME_REGION));
        org.vcell.api.dto.data.LineScanQuery q = (org.vcell.api.dto.data.LineScanQuery) v2.timeSeriesQueries.get(0);
        assertEquals(Arrays.stream(h.getSampledIndexes()).boxed().toList(), q.samples().indices(), "region indexes");
        org.junit.jupiter.api.Assertions.assertNull(q.samples().crossingMembraneIndices(), "no crossings sent");
        org.junit.jupiter.api.Assertions.assertArrayEquals(Arrays.stream(h.getSampledIndexes()).mapToDouble(i -> 10.0 * i)
                .toArray(), plot.getDependent());
        org.junit.jupiter.api.Assertions.assertArrayEquals(h.getWorldCoordinateLengths(), plot.getIndependent());
        assertEquals(List.of(), rpc.calls);
    }

    /** The precondition of the crossing cases: the line does cross a membrane of the mesh. */
    @Test
    public void theCrossingLineCrossesAMembrane() throws Exception {
        SpatialSelection.SSHelper h = crossingLine(VariableType.VOLUME_REGION).getIndexSamples(0.0, 1.0);
        assertTrue(h.getMembraneIndexesInOut() != null && Arrays.stream(h.getMembraneIndexesInOut()).anyMatch(i -> i >= 0),
                Arrays.toString(h.getMembraneIndexesInOut()));
    }

    /**
     * The sweep: one facade per dataset with every switch on, driven through every case above, never calls RPC; each
     * call is a refusal. Negative control: the same facade with the master switch off makes the RPC calls.
     */
    @Test
    public void withEverySwitchOnNoCaseReachesRpc() throws Exception {
        Rpc rpc = new Rpc();
        List<String> refused = new ArrayList<>();
        for (Case c : cases().toList()) {
            FakeV2 v2 = new FakeV2();
            c.serve().accept(v2);
            SimulationDataV2Facade f = everySwitchOn(rpc, v2);
            DataAccessException e = assertThrows(DataAccessException.class, () -> c.call().on(f), c.name());
            assertFalse(e.getMessage().contains("RPC") || e.getMessage().contains("/api/"), c.name() + ": " + e.getMessage());
            refused.add(c.name());
        }
        assertEquals(List.of(), rpc.calls, "with every switch on, no case reaches RPC");
        assertEquals(cases().count(), refused.size());

        Rpc control = new Rpc();
        for (Case c : cases().toList()) {
            FakeV2 v2 = new FakeV2();
            c.serve().accept(v2);
            SimulationDataV2Facade f = new SimulationDataV2Facade(control, v2, () -> true, () -> false, () -> true,
                    () -> true, now::get);
            c.call().on(f);
        }
        assertEquals(cases().map(Case::rpcCall).toList(), control.calls, "control: the master switch off is RPC's");
    }
}
