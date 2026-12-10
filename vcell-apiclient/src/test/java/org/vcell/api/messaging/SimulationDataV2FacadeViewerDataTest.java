package org.vcell.api.messaging;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Function;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.vcell.api.dto.data.DatasetInfo;
import org.vcell.api.dto.data.FenicsBundleFilesQuery;
import org.vcell.api.dto.data.FenicsLocatedSamplesQuery;
import org.vcell.api.dto.data.FenicsSamplesQuery;
import org.vcell.api.dto.data.MeshKind;
import org.vcell.api.dto.data.ResultsFormat;
import org.vcell.api.dto.data.VtuVariables;
import org.vcell.api.mapping.data.FenicsBundleMapper;
import org.vcell.api.mapping.data.FieldValuesMapper;
import org.vcell.api.mapping.data.VtuMapper;
import org.vcell.restclient.ApiException;
import org.vcell.solver.fenics.FenicsLocatedSamples;
import org.vcell.solver.fenics.FenicsSamples;
import org.vcell.util.DataAccessException;
import org.vcell.util.ObjectNotFoundException;
import org.vcell.util.document.VCDataIdentifier;
import org.vcell.vis.io.VtuFileContainer;
import org.vcell.vis.io.VtuVarInfo;

import cbit.vcell.math.VariableType;
import cbit.vcell.parser.Expression;
import cbit.vcell.simdata.OutputContext;
import cbit.vcell.solver.AnnotatedFunction;
import cbit.vcell.solvers.CartesianMesh;
import cbit.vcell.solvers.CartesianMeshChombo;

/**
 * The 3D viewer data group of the desktop's results facade (docs/api-v2-3d-viewer-data-design.md §8 item 4): against
 * fakes of the v2 client and of RPC, each of D9-D12, D21-D23 and Chombo's D5 goes to RPC with the group switch off (the
 * default) and to its v2 endpoint with it on, with RPC's semantics where v2 answers differently: {@code 404} and
 * {@code 400 unsupported-format} of a bundle file are RPC's {@code null}, a non-empty {@code OutputContext} is refused
 * before any request, a time not in the dataset is RPC's message. Failures never go to RPC (D-25). The equality with
 * {@code DataServerImpl} on the repository's fixtures is vcell-rest's {@code DesktopViewerDataFacadeEquivalenceTest}.
 */
@Tag("Fast")
@ResourceLock("arrowAllocator")
public class SimulationDataV2FacadeViewerDataTest {

    static final VCDataIdentifier ID = SimulationDataV2FacadeTest.ID;
    static final OutputContext NONE = new OutputContext(new AnnotatedFunction[0]);
    static final VtuVarInfo VAR = new VtuVarInfo("C", "C", "subdomain1", null, null, VtuVarInfo.DataType.CellData, false);
    static final Path CHOMBO_MESH = Path.of("../vcell-core/src/test/resources/org/vcell/vis/chombo/SimID_104116603_0_.mesh.hdf5");

    /** RPC, recording each call, answering fixed values. */
    static final class Rpc extends SimulationDataV2FacadeTest.FakeRpc {
        final List<String> calls3d = new ArrayList<>();
        final VtuVarInfo[] infos = {VAR};
        final VtuFileContainer meshes = new VtuFileContainer();
        final double[] values = {7};
        final byte[] file = {1, 2};
        final byte[][] files = {{3}};
        final FenicsSamples samples = new FenicsSamples(new int[]{0}, new double[][][]{{{1}}}, new boolean[][]{{true}});

        @Override
        public VtuVarInfo[] getVtuVarInfos(OutputContext oc, VCDataIdentifier id) {
            calls3d.add("getVtuVarInfos");
            return infos;
        }

        @Override
        public VtuFileContainer getEmptyVtuMeshFiles(VCDataIdentifier id, int timeIndex) {
            calls3d.add("getEmptyVtuMeshFiles");
            return meshes;
        }

        @Override
        public double[] getVtuMeshData(OutputContext oc, VCDataIdentifier id, VtuVarInfo variable, double time) {
            calls3d.add("getVtuMeshData");
            return values;
        }

        @Override
        public byte[] getFenicsBundleFile(VCDataIdentifier id, String relativePath) {
            calls3d.add("getFenicsBundleFile");
            return file;
        }

        @Override
        public byte[][] getFenicsBundleFiles(VCDataIdentifier id, String[] relativePaths) {
            calls3d.add("getFenicsBundleFiles");
            return files;
        }

        @Override
        public FenicsSamples getFenicsBundleSamples(VCDataIdentifier id, String[] arrayPaths, int[] indices, int[] rows) {
            calls3d.add("getFenicsBundleSamples");
            return samples;
        }

        @Override
        public FenicsLocatedSamples getFenicsBundleLocatedSamples(VCDataIdentifier id, String meshPath, String coordsPath,
                                                                  String[] arrayPaths, double[] points, boolean snap, int[] rows) {
            calls3d.add("getFenicsBundleLocatedSamples");
            return null;
        }
    }

    /** The v2 client: info and the 3D viewer data endpoints, each request recorded, each answered by its function. */
    static final class V2 extends SimulationDataV2FacadeTest.FakeV2 {
        final List<String> requests3d = new CopyOnWriteArrayList<>();
        Function<String, SimulationDataV2FacadeTest.Reply> vtu = r -> fail(r);
        Function<String, SimulationDataV2FacadeTest.Reply> bundle = r -> fail(r);
        Function<String, SimulationDataV2FacadeTest.Reply> chombo = r -> fail(r);

        static SimulationDataV2FacadeTest.Reply fail(String r) {
            return SimulationDataV2FacadeTest.Reply.fail(new ApiException(0, "no answer set for " + r));
        }

        @SuppressWarnings("unchecked")
        private <T> Answer<T> reply(String request, Function<String, SimulationDataV2FacadeTest.Reply> f,
                                    SimulationDataClient.Decoder<T> decoder) throws ApiException {
            requests3d.add(request);
            SimulationDataV2FacadeTest.Reply r = f.apply(request);
            if (r.error() != null) {
                throw r.error();
            }
            if (r.body() == null) {
                return new Answer<>(null, r.eTag(), 0);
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
        public Answer<VtuVariables> getVtuVariables(String sim, int job) throws ApiException {
            return reply("vtu/variables " + sim + "/" + job, vtu, null);
        }

        @Override
        public <T> Answer<T> getVtuMeshes(String sim, int job, int timeIndex, Decoder<T> arrow) throws ApiException {
            return reply("vtu/meshes " + sim + "/" + job + "@" + timeIndex, vtu, arrow);
        }

        @Override
        public <T> Answer<T> getVtuFieldValues(String sim, int job, String variable, String domain, int timeIndex,
                                               Decoder<T> arrow) throws ApiException {
            return reply("vtu/field-values " + sim + "/" + job + " " + variable + "@" + domain + "@" + timeIndex, vtu, arrow);
        }

        @Override
        public <T> Answer<T> getChomboMeshFile(String sim, int job, String meshId, String ifNoneMatch, Decoder<T> file)
                throws ApiException {
            return reply("chombo-file " + sim + "/" + job + "/" + meshId + (ifNoneMatch == null ? "" : " If-None-Match=" + ifNoneMatch),
                    chombo, file);
        }

        @Override
        public <T> Answer<T> getFenicsBundleFile(String sim, int job, String path, Decoder<T> file) throws ApiException {
            return reply("bundle/file " + sim + "/" + job + " " + path, bundle, file);
        }

        @Override
        public <T> Answer<T> queryFenicsBundleFiles(String sim, int job, FenicsBundleFilesQuery q, Decoder<T> arrow)
                throws ApiException {
            return reply("bundle/files " + sim + "/" + job + " " + q.paths(), bundle, arrow);
        }

        @Override
        public <T> Answer<T> queryFenicsBundleSamples(String sim, int job, FenicsSamplesQuery q, Decoder<T> arrow)
                throws ApiException {
            return reply("bundle/samples " + sim + "/" + job + " " + q.arrays() + " " + q.indices() + " " + q.rows(), bundle, arrow);
        }

        @Override
        public Answer<org.vcell.api.dto.data.FenicsLocatedSamples> queryFenicsBundleLocatedSamples(String sim, int job,
                FenicsLocatedSamplesQuery q) throws ApiException {
            return reply("bundle/located " + sim + "/" + job + " " + q.meshPath() + " " + q.points() + " " + q.rows(), bundle, null);
        }
    }

    final Rpc rpc = new Rpc();
    final V2 v2 = new V2();
    final AtomicLong now = new AtomicLong(1_000_000);
    boolean viewerData = true;

    SimulationDataV2Facade facade() {
        return new SimulationDataV2Facade(rpc, v2, () -> true, () -> true, () -> viewerData, now::get);
    }

    static DatasetInfo info(ResultsFormat format) {
        return SimulationDataV2FacadeTest.info(format, SimulationDataV2FacadeTest.TIMES, MeshKind.CARTESIAN);
    }

    static ApiException unsupportedFormat() {
        String body = "{\"type\":\"/api/problems/validation-failed\",\"title\":\"The request failed validation\","
                + "\"status\":400,\"errors\":[{\"field\":\"simulationId\",\"code\":\"" + VtuMapper.UNSUPPORTED_FORMAT
                + "\",\"message\":\"These results have no FEniCSx bundle.\"}]}";
        return new ApiException(400, "HTTP 400", null, body);
    }

    // ------------------------------------------------------------------ the switch

    @Test
    public void theGroupSwitchIsOffByDefault() throws Exception {
        String previous = System.getProperty(SimulationDataV2Facade.VIEWER_DATA_PROPERTY);
        try {
            System.clearProperty(SimulationDataV2Facade.VIEWER_DATA_PROPERTY);
            SimulationDataV2Facade f = new SimulationDataV2Facade(rpc, v2);
            assertDoesNotReachV2(f);
            System.setProperty(SimulationDataV2Facade.VIEWER_DATA_PROPERTY, "true");
            v2.vtu = r -> SimulationDataV2FacadeTest.Reply.ok(VtuMapper.toDto("rv", new VtuVarInfo[]{VAR}), null);
            f.getVtuVarInfos(NONE, ID);
            assertEquals(List.of("vtu/variables 123/2"), v2.requests3d, "read on each call: on once the property is");
        } finally {
            if (previous == null) {
                System.clearProperty(SimulationDataV2Facade.VIEWER_DATA_PROPERTY);
            } else {
                System.setProperty(SimulationDataV2Facade.VIEWER_DATA_PROPERTY, previous);
            }
        }
    }

    @Test
    public void withTheSwitchOffEveryMethodIsRpc() throws Exception {
        viewerData = false;
        assertDoesNotReachV2(facade());
    }

    private void assertDoesNotReachV2(SimulationDataV2Facade f) {
        try {
            assertSame(rpc.infos, f.getVtuVarInfos(NONE, ID));
            assertSame(rpc.meshes, f.getEmptyVtuMeshFiles(ID, 0));
            assertSame(rpc.values, f.getVtuMeshData(NONE, ID, VAR, 0.5));
            assertSame(rpc.file, f.getFenicsBundleFile(ID, ".zattrs"));
            assertSame(rpc.files, f.getFenicsBundleFiles(ID, new String[]{".zattrs"}));
            assertSame(rpc.samples, f.getFenicsBundleSamples(ID, new String[]{"a"}, new int[]{0}, new int[]{0}));
            f.getFenicsBundleLocatedSamples(ID, "m.vtu", "c", new String[0], new double[3], false, new int[]{0});
        } catch (DataAccessException e) {
            throw new AssertionError(e);
        }
        assertEquals(List.of("getVtuVarInfos", "getEmptyVtuMeshFiles", "getVtuMeshData", "getFenicsBundleFile",
                "getFenicsBundleFiles", "getFenicsBundleSamples", "getFenicsBundleLocatedSamples"), rpc.calls3d);
        assertEquals(List.of(), v2.requests3d, "no 3D viewer data request");
    }

    // ------------------------------------------------------------------ Chombo's D5, outside the group

    /** Lead architect, 2026-12-09: a Chombo mesh is M1 whatever the group switch says (signed-out desktops, 8.1's D5). */
    @Test
    public void withTheGroupSwitchOffAChomboMeshIsStillM1() throws Exception {
        byte[] file = Files.readAllBytes(CHOMBO_MESH);
        viewerData = false;
        SimulationDataV2Facade f = facade();
        v2.info = req -> SimulationDataV2FacadeTest.Reply.ok(info(ResultsFormat.CHOMBO), "\"i\"");
        v2.chombo = r -> SimulationDataV2FacadeTest.Reply.ok(file, "\"m1\"");
        assertTrue(f.getMesh(ID) instanceof CartesianMeshChombo);
        assertEquals(List.of("chombo-file 123/2/0"), v2.requests3d);
        assertEquals(List.of(), rpc.calls, "no RPC getMesh");
        // ... while the group's own methods stay on RPC
        f.getVtuVarInfos(NONE, ID);
        assertEquals(List.of("getVtuVarInfos"), rpc.calls3d);
        assertEquals(List.of("chombo-file 123/2/0"), v2.requests3d);
    }

    /** Negative control: the master switch {@value SimulationDataV2Facade#SWITCH_PROPERTY} still sends it to RPC. */
    @Test
    public void withTheMasterSwitchOffAChomboMeshIsRpcs() throws Exception {
        for (boolean group : new boolean[]{true, false}) {
            Rpc r = new Rpc();
            V2 c = new V2();
            c.info = req -> SimulationDataV2FacadeTest.Reply.ok(info(ResultsFormat.CHOMBO), "\"i\"");
            new SimulationDataV2Facade(r, c, () -> true, () -> false, () -> group, now::get).getMesh(ID);
            assertEquals(List.of("getMesh"), r.calls, "group switch " + group);
            assertEquals(List.of(), c.requests, "no description asked for");
            assertEquals(List.of(), c.requests3d, "no chombo-file");
        }
    }

    // ------------------------------------------------------------------ VTU (V1-V3)

    @Test
    public void vtuReadsAreTheirEndpoints() throws Exception {
        SimulationDataV2Facade f = facade();
        v2.info = req -> SimulationDataV2FacadeTest.Reply.ok(info(ResultsFormat.CHOMBO), "\"i\"");
        VtuFileContainer container = new VtuFileContainer();
        container.addVtuMesh(new VtuFileContainer.VtuMesh("subdomain1", 0.5, new byte[]{9, 8, 7}));
        double[] stored = {1.5, FieldValuesMapper.CHOMBO_SENTINEL, 3};
        v2.vtu = r -> {
            if (r.startsWith("vtu/variables")) {
                return SimulationDataV2FacadeTest.Reply.ok(VtuMapper.toDto("rv", new VtuVarInfo[]{VAR}), null);
            }
            if (r.startsWith("vtu/meshes")) {
                return SimulationDataV2FacadeTest.Reply.ok(bytes(VtuMapper.meshesToArrow(container, 1, "mv")), null);
            }
            return SimulationDataV2FacadeTest.Reply.ok(bytes(VtuMapper.fieldToArrow("C", "subdomain1", 1, 0.5, "vv", stored,
                    VtuMapper.missingOf(stored, ResultsFormat.CHOMBO), 1 << 20)), null);
        };
        VtuVarInfo[] infos = f.getVtuVarInfos(NONE, ID);
        assertEquals(1, infos.length);
        assertEquals("C", infos[0].name);
        assertEquals("subdomain1", infos[0].domainName);
        VtuFileContainer meshes = f.getEmptyVtuMeshFiles(ID, 1);
        assertArrayEquals(new byte[]{9, 8, 7}, meshes.getVtuMeshes().get(0).vtuMeshContents);
        double[] values = f.getVtuMeshData(NONE, ID, VAR, 0.5);
        assertArrayEquals(stored, values, "Chombo's sentinel, missing on the wire, filled back as RPC answered it");
        assertEquals(List.of("vtu/variables 123/2", "vtu/meshes 123/2@1", "vtu/field-values 123/2 C@subdomain1@1"),
                v2.requests3d, "the time is its index in info.times");
        assertEquals(List.of(), rpc.calls3d);
    }

    @Test
    public void vtuReadsRefuseOutputContextFunctionsBeforeAnyRequest() throws Exception {
        SimulationDataV2Facade f = facade();
        OutputContext withFunction = new OutputContext(new AnnotatedFunction[]{new AnnotatedFunction("f", new Expression("1.0"),
                null, "f", null, VariableType.VOLUME, AnnotatedFunction.FunctionCategory.OUTPUTFUNCTION)});
        assertThrows(DataAccessException.class, () -> f.getVtuVarInfos(withFunction, ID));
        assertThrows(DataAccessException.class, () -> f.getVtuMeshData(withFunction, ID, VAR, 0.5));
        assertEquals(List.of(), v2.requests3d);
        assertEquals(List.of(), rpc.calls3d, "not RPC either (D-25)");
        // a null OutputContext is empty
        v2.vtu = r -> SimulationDataV2FacadeTest.Reply.ok(VtuMapper.toDto("rv", new VtuVarInfo[]{VAR}), null);
        f.getVtuVarInfos(null, ID);
    }

    @Test
    public void aVtuTimeTheResultsDoNotHaveIsRpcsMessageAfterOneRevalidation() {
        SimulationDataV2Facade f = facade();
        DataAccessException e = assertThrows(DataAccessException.class, () -> f.getVtuMeshData(NONE, ID, VAR, 0.25));
        assertEquals("data for dataset " + ID + " not found at time 0.25", e.getMessage());
        assertEquals(2, v2.requests.stream().filter(r -> r.startsWith("info")).count(), "read, then read again");
        assertEquals(List.of(), v2.requests3d);
    }

    @Test
    public void aVtuAnswerOfAnotherTimeIsLookedUpAgainOnceThenAFailure() throws Exception {
        SimulationDataV2Facade f = facade();
        v2.info = req -> SimulationDataV2FacadeTest.Reply.ok(info(ResultsFormat.CHOMBO), "\"i\"");
        double[] stored = {1, 2};
        java.util.concurrent.atomic.AtomicInteger asked = new java.util.concurrent.atomic.AtomicInteger();
        // the results changed under a cached info: the first answer is of another time, the second of the right one
        v2.vtu = r -> SimulationDataV2FacadeTest.Reply.ok(bytes(VtuMapper.fieldToArrow("C", "subdomain1", 1,
                asked.getAndIncrement() == 0 ? 0.75 : 0.5, "vv", stored, new java.util.BitSet(), 1 << 20)), null);
        assertArrayEquals(stored, f.getVtuMeshData(NONE, ID, VAR, 0.5));
        assertEquals(2, asked.get(), "asked again after the wrong time");
        assertEquals(2, v2.requests.stream().filter(r -> r.startsWith("info")).count(), "info read, then read again");
        // never the right time: a failure, not values of another time (negative control of the check)
        v2.vtu = r -> SimulationDataV2FacadeTest.Reply.ok(bytes(VtuMapper.fieldToArrow("C", "subdomain1", 1, 0.75, "vv",
                stored, new java.util.BitSet(), 1 << 20)), null);
        DataAccessException e = assertThrows(DataAccessException.class, () -> f.getVtuMeshData(NONE, ID, VAR, 0.5));
        assertTrue(e.getMessage().contains("changed while reading"), e.getMessage());
        assertEquals(List.of(), rpc.calls3d);
    }

    /**
     * A function the server does not evaluate on the VTU mesh (a size function, a Chombo membrane function) is a
     * {@code 400 unsupported-variable} whose detail says why; the desktop's message carries that reason (the viewer
     * shows it), not a server error.
     */
    @Test
    public void aVtuFunctionTheServerDoesNotEvaluateSaysWhy() {
        SimulationDataV2Facade f = facade();
        v2.info = req -> SimulationDataV2FacadeTest.Reply.ok(info(ResultsFormat.CHOMBO), "\"i\"");
        String reason = "Function 'C' has no values on the VTU mesh of subdomain1: function 'C' calls vcRegionVolume(),"
                + " which is not evaluated on Chombo VTU meshes.";
        String body = "{\"type\":\"/api/problems/validation-failed\",\"title\":\"The request failed validation\","
                + "\"status\":400,\"detail\":\"" + reason + "\",\"errors\":[{\"field\":\"variable\",\"code\":\""
                + FieldValuesMapper.UNSUPPORTED_VARIABLE + "\",\"message\":\"" + reason + "\"}]}";
        v2.vtu = r -> SimulationDataV2FacadeTest.Reply.fail(new ApiException(400, "HTTP 400", null, body));
        DataAccessException e = assertThrows(DataAccessException.class, () -> f.getVtuMeshData(NONE, ID, VAR, 0.5));
        assertTrue(e.getMessage().contains("calls vcRegionVolume(), which is not evaluated on Chombo VTU meshes"), e.getMessage());
        assertTrue(e.getMessage().startsWith("Reading C of "), e.getMessage());
        assertFalse(e.getMessage().toLowerCase(java.util.Locale.ROOT).contains("internal"), e.getMessage());
        assertEquals(List.of(), rpc.calls3d, "never RPC");
    }

    @Test
    public void vtuFailuresAreDataAccessExceptionsAndNeverRpc() {
        SimulationDataV2Facade f = facade();
        for (ApiException failure : List.of(unsupportedFormat(), SimulationDataV2FacadeTest.problem(413, "too-large"),
                SimulationDataV2FacadeTest.problem(500, "internal-error"), new ApiException(new IOException("reset")))) {
            v2.vtu = r -> SimulationDataV2FacadeTest.Reply.fail(failure);
            DataAccessException e = assertThrows(DataAccessException.class, () -> f.getVtuVarInfos(NONE, ID));
            assertThrows(DataAccessException.class, () -> f.getEmptyVtuMeshFiles(ID, 0));
            assertThrows(DataAccessException.class, () -> f.getVtuMeshData(NONE, ID, VAR, 0.5));
            assertFalse(e instanceof ObjectNotFoundException, failure.getCode() + "");
        }
        assertEquals(List.of(), rpc.calls3d);
    }

    // ------------------------------------------------------------------ FEniCSx bundles (B1-B4)

    @Test
    public void aBundleFileIsItsBytesAndAnAbsentOneIsNull() throws Exception {
        SimulationDataV2Facade f = facade();
        v2.bundle = r -> SimulationDataV2FacadeTest.Reply.ok(new byte[]{4, 5, 6}, "\"f\"");
        assertArrayEquals(new byte[]{4, 5, 6}, f.getFenicsBundleFile(ID, "cyto/u/3.0"));
        // an absent file of readable results: RPC's null (B2 confirms: a null row, not the simulation's 404)
        v2.bundle = r -> r.startsWith("bundle/file ") ? SimulationDataV2FacadeTest.Reply.fail(SimulationDataV2FacadeTest.problem(404, "not-found"))
                : SimulationDataV2FacadeTest.Reply.ok(bytes(FenicsBundleMapper.filesToArrow(List.of("cyto/u/4.0"), new byte[][]{null})), null);
        v2.requests3d.clear();
        assertNull(f.getFenicsBundleFile(ID, "cyto/u/4.0"));
        assertEquals(List.of("bundle/file 123/2 cyto/u/4.0", "bundle/files 123/2 [cyto/u/4.0]"), v2.requests3d);
        // written in between: B2's answer is the file
        v2.bundle = r -> r.startsWith("bundle/file ") ? SimulationDataV2FacadeTest.Reply.fail(SimulationDataV2FacadeTest.problem(404, "not-found"))
                : SimulationDataV2FacadeTest.Reply.ok(bytes(FenicsBundleMapper.filesToArrow(List.of("cyto/u/4.0"), new byte[][]{{8}})), null);
        assertArrayEquals(new byte[]{8}, f.getFenicsBundleFile(ID, "cyto/u/4.0"));
        // no results written yet, or no bundle at all: RPC's null too
        v2.bundle = r -> SimulationDataV2FacadeTest.Reply.fail(SimulationDataV2FacadeTest.problem(404, "no-results"));
        assertNull(f.getFenicsBundleFile(ID, ".zattrs"));
        v2.bundle = r -> SimulationDataV2FacadeTest.Reply.fail(unsupportedFormat());
        assertNull(f.getFenicsBundleFile(ID, ".zattrs"));
        assertEquals(List.of(), rpc.calls3d);
    }

    @Test
    public void aBundleGoneBetweenB1AndB2IsNullAndWithoutArrowAMissingFileIsAFailure() throws Exception {
        SimulationDataV2Facade f = facade();
        v2.bundle = r -> r.startsWith("bundle/file ") ? SimulationDataV2FacadeTest.Reply.fail(SimulationDataV2FacadeTest.problem(404, "not-found"))
                : SimulationDataV2FacadeTest.Reply.fail(unsupportedFormat());
        assertNull(f.getFenicsBundleFile(ID, "cyto/u/4.0"), "no bundle by the time B2 asked: RPC's null");
        // without Arrow, B1 still reads a file; a 404 cannot be confirmed, so it fails as the other Arrow reads do
        SimulationDataV2Facade noArrow = new SimulationDataV2Facade(rpc, v2, () -> false, () -> true, () -> true, now::get);
        v2.bundle = r -> SimulationDataV2FacadeTest.Reply.ok(new byte[]{4}, null);
        assertArrayEquals(new byte[]{4}, noArrow.getFenicsBundleFile(ID, ".zattrs"));
        v2.bundle = r -> SimulationDataV2FacadeTest.Reply.fail(SimulationDataV2FacadeTest.problem(404, "not-found"));
        v2.requests3d.clear();
        DataAccessException e = assertThrows(DataAccessException.class, () -> noArrow.getFenicsBundleFile(ID, "cyto/u/4.0"));
        assertFalse(e instanceof ObjectNotFoundException, "not the simulation's not-found: " + e.getMessage());
        assertEquals(List.of("bundle/file 123/2 cyto/u/4.0"), v2.requests3d);
        assertEquals(List.of(), rpc.calls3d);
    }

    @Test
    public void aBundleFileOfResultsTheCallerCannotReadIsNotNull() {
        // negative control of the null above: 404 not-found where B2 is 404 too is the simulation, not the file
        SimulationDataV2Facade f = facade();
        v2.bundle = r -> SimulationDataV2FacadeTest.Reply.fail(SimulationDataV2FacadeTest.problem(404, "not-found"));
        assertThrows(ObjectNotFoundException.class, () -> f.getFenicsBundleFile(ID, ".zattrs"));
        // other failures are failures: an invalid path, a file over the cap, a server error, no answer
        for (ApiException failure : List.of(SimulationDataV2FacadeTest.validation("invalid-value"),
                SimulationDataV2FacadeTest.problem(413, "too-large"), SimulationDataV2FacadeTest.problem(500, "internal-error"),
                SimulationDataV2FacadeTest.problem(429, "too-many-requests"), new ApiException(new IOException("reset")))) {
            v2.bundle = r -> SimulationDataV2FacadeTest.Reply.fail(failure);
            assertThrows(DataAccessException.class, () -> f.getFenicsBundleFile(ID, ".zattrs"), failure.getCode() + "");
        }
        assertEquals(List.of(), rpc.calls3d);
    }

    @Test
    public void bundleFilesAreAPrefixAsRpcAnswers() throws Exception {
        SimulationDataV2Facade f = facade();
        assertEquals(0, f.getFenicsBundleFiles(ID, new String[0]).length);
        assertEquals(List.of(), v2.requests3d, "no paths: no request (B2 takes 1 to 256)");
        // the server answers the first two of three: a prefix, the second absent
        v2.bundle = r -> SimulationDataV2FacadeTest.Reply.ok(bytes(FenicsBundleMapper.filesToArrow(List.of("a", "b", "c"),
                new byte[][]{{1}, null})), null);
        byte[][] got = f.getFenicsBundleFiles(ID, new String[]{"a", "b", "c"});
        assertEquals(2, got.length);
        assertArrayEquals(new byte[]{1}, got[0]);
        assertNull(got[1]);
        // no bundle: every file absent, as RPC answers
        v2.bundle = r -> SimulationDataV2FacadeTest.Reply.fail(unsupportedFormat());
        byte[][] none = f.getFenicsBundleFiles(ID, new String[]{"a", "b"});
        assertEquals(2, none.length);
        assertNull(none[0]);
        assertNull(none[1]);
        // a refusal is a failure (DataServerBundleStore then reads file by file)
        v2.bundle = r -> SimulationDataV2FacadeTest.Reply.fail(SimulationDataV2FacadeTest.validation("too-many"));
        assertThrows(DataAccessException.class, () -> f.getFenicsBundleFiles(ID, new String[]{"a"}));
        assertEquals(List.of(), rpc.calls3d);
    }

    @Test
    public void samplesAndLocatedSamplesAreTheirEndpointsAndAPrefix() throws Exception {
        SimulationDataV2Facade f = facade();
        FenicsSamples prefix = new FenicsSamples(new int[]{4}, new double[][][]{{{1.5, 2.5}}}, new boolean[][]{{true}});
        v2.bundle = r -> SimulationDataV2FacadeTest.Reply.ok(bytes(FenicsBundleMapper.samplesToArrow(prefix, 1, 2)), null);
        FenicsSamples got = f.getFenicsBundleSamples(ID, new String[]{"cyto/u"}, new int[]{0, 9}, new int[]{4, 5});
        assertArrayEquals(new int[]{4}, got.rows, "one row of two: the prefix, for the caller to ask again");
        assertArrayEquals(new double[]{1.5, 2.5}, got.values[0][0]);
        assertTrue(got.written[0][0]);
        FenicsLocatedSamples located = new FenicsLocatedSamples(new int[]{0}, new int[][]{{-1}}, new int[][][]{{null}},
                new int[][]{{0}}, new double[][]{null}, new int[][]{{}}, new double[][]{{}}, new boolean[]{true},
                new double[0][][], new boolean[0][]);
        v2.bundle = r -> SimulationDataV2FacadeTest.Reply.ok(FenicsBundleMapper.locatedToDto(located), null);
        FenicsLocatedSamples back = f.getFenicsBundleLocatedSamples(ID, "mesh/cell.vtu", "cell/_coords", new String[0],
                new double[]{0.5, 1.5, 0}, true, new int[]{0, 1});
        assertArrayEquals(new int[]{0}, back.rows);
        assertEquals(List.of("bundle/samples 123/2 [cyto/u] [0, 9] [4, 5]",
                "bundle/located 123/2 mesh/cell.vtu [0.5, 1.5, 0.0] [0, 1]"), v2.requests3d);
        // failures are failures, never RPC: DataServerBundleStore reads whole rows instead
        v2.bundle = r -> SimulationDataV2FacadeTest.Reply.fail(SimulationDataV2FacadeTest.problem(413, "too-large"));
        assertThrows(DataAccessException.class,
                () -> f.getFenicsBundleSamples(ID, new String[]{"cyto/u"}, new int[]{0}, new int[]{4}));
        assertThrows(DataAccessException.class, () -> f.getFenicsBundleLocatedSamples(ID, "m", "c", new String[0],
                new double[3], false, new int[]{0}));
        assertEquals(List.of(), rpc.calls3d);
    }

    // ------------------------------------------------------------------ M1

    @Test
    public void aChomboMeshIsItsFileReadByTheServersReaderAndRevalidated() throws Exception {
        assertTrue(Files.isRegularFile(CHOMBO_MESH), CHOMBO_MESH.toAbsolutePath().toString());
        byte[] file = Files.readAllBytes(CHOMBO_MESH);
        SimulationDataV2Facade f = facade();
        v2.info = req -> SimulationDataV2FacadeTest.Reply.ok(info(ResultsFormat.CHOMBO), "\"i\"");
        v2.chombo = r -> SimulationDataV2FacadeTest.Reply.ok(file, "\"m1\"");
        CartesianMesh mesh = f.getMesh(ID);
        assertTrue(mesh instanceof CartesianMeshChombo);
        // equal to what the server's reader makes of the same file
        java.io.ByteArrayOutputStream a = new java.io.ByteArrayOutputStream(), b = new java.io.ByteArrayOutputStream();
        try (java.io.ObjectOutputStream oa = new java.io.ObjectOutputStream(a); java.io.ObjectOutputStream ob = new java.io.ObjectOutputStream(b)) {
            oa.writeObject(CartesianMeshChombo.readMeshFile(CHOMBO_MESH.toFile()));
            ob.writeObject(mesh);
        }
        assertArrayEquals(a.toByteArray(), b.toByteArray());
        v2.chombo = r -> SimulationDataV2FacadeTest.Reply.notModified("\"m1\"");
        assertSame(mesh, f.getMesh(ID), "304: the cached mesh");
        assertEquals(List.of("chombo-file 123/2/0", "chombo-file 123/2/0 If-None-Match=\"m1\""), v2.requests3d);
        assertEquals(List.of(), rpc.calls, "no RPC getMesh");
        // a failure is a failure
        SimulationDataV2Facade fresh = facade();
        v2.chombo = r -> SimulationDataV2FacadeTest.Reply.fail(SimulationDataV2FacadeTest.problem(413, "too-large"));
        assertThrows(DataAccessException.class, () -> fresh.getMesh(ID));
        // an unreadable file too, not a half-read mesh
        v2.chombo = r -> SimulationDataV2FacadeTest.Reply.ok(new byte[]{1, 2, 3}, "\"bad\"");
        assertThrows(DataAccessException.class, () -> fresh.getMesh(ID));
        assertEquals(List.of(), rpc.calls);
    }

    static byte[] bytes(org.vcell.api.mapping.arrow.ArrowStream stream) {
        try {
            return SimulationDataV2FacadeTest.bytes(stream);
        } catch (IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }
}
