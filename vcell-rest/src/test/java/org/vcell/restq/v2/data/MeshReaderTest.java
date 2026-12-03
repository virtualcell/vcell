package org.vcell.restq.v2.data;

import org.junit.jupiter.api.parallel.ResourceLock;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.ObjectOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

import cbit.vcell.simdata.Cachetable;
import cbit.vcell.simdata.DataServerImpl;
import cbit.vcell.simdata.DataSetControllerImpl;
import cbit.vcell.solvers.CartesianMesh;
import cbit.vcell.solvers.CartesianMeshFactory;
import cbit.vcell.solvers.CartesianMeshMovingBoundary;
import cbit.vcell.solvers.MembraneElement;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.vcell.api.dto.data.DatasetInfo;
import org.vcell.api.dto.data.ElementCenters;
import org.vcell.api.dto.data.Mesh;
import org.vcell.api.dto.data.MeshKind;
import org.vcell.api.dto.data.MeshMembraneElements;
import org.vcell.api.dto.data.MeshSummary;
import org.vcell.api.dto.data.MeshVolumeElements;
import org.vcell.api.dto.data.ResultsFormat;
import org.vcell.api.dto.data.VariableKind;
import org.vcell.api.dto.problem.FieldError;
import org.vcell.api.dto.problem.ProblemType;
import org.vcell.api.mapping.arrow.ArrowStream;
import org.vcell.api.mapping.data.FieldValuesMapper;
import org.vcell.api.mapping.data.MeshMapper;
import org.vcell.restq.v2.arrow.BulkRepresentations.Form;
import org.vcell.restq.v2.problems.ProblemException;
import org.vcell.restq.v2.problems.ServiceUnavailableException;
import org.vcell.util.DataAccessException;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.User;

/**
 * {@link MeshReader} and {@code info}'s spatial fields (docs/api-v2-field-values-mesh-design.md §2.1 #3-#6, §4.3, §5.2,
 * build step 5) on the repository's result fixtures over a real {@link SimulationStorage}, compared with what RPC
 * ({@link DataServerImpl}, the data service's path) answers for the same files: the mesh rebuilt from the v2 structure
 * and tables (both representations) is RPC's (§7.3 D5); moving boundary's four fields; which meshes are served; versions
 * from {@code stat}s, changing with the mesh files; limits checked before anything is built; memory reservations held
 * and released; and the cached mesh left unchanged. Each rule has a negative control.
 */
@Tag("Fast")
@ResourceLock("arrowAllocator")
public class MeshReaderTest {

    static final User OWNER = new User("schaff", new KeyValue("17"));

    private static final Path CORE = Paths.get("../vcell-core/src/test/resources");
    private static final Path CLIENT = Paths.get("../vcell-client/src/test/resources/org/vcell/client/viz");

    static final String[] FV_2D_15 = {CORE.resolve("simdata/n5/ezequiel23").toString(), "597714292"};
    static final String[] FV_2D_101 = {CORE.resolve("simdata/temp").toString(), "1771409053"};
    static final String[] FV_3D_MEMBRANE = {CORE.resolve("simdata/MembraneFrap3D").toString(), "956955326"};
    static final String[] FV_3D_PARTICLES = {CLIENT.resolve("fv").toString(), "1000"};
    static final String[] CHOMBO = {CORE.resolve("org/vcell/vis/chombo").toString(), "104116603"};
    static final String[] MOVING_BOUNDARY = {CLIENT.resolve("mb").toString(), "1737498523"};
    static final String[] NON_SPATIAL = {CORE.resolve("cbit/vcell/simdata").toString(), "284673710"};
    static final String[] NFSIM = {CORE.resolve("cbit/vcell/simdata/nfsim").toString(), "274642453"};

    static final long BIG = 1L << 30;

    static Stream<String> finiteVolume() {
        return Stream.of("FV_2D_15", "FV_2D_101", "FV_3D_MEMBRANE", "FV_3D_PARTICLES");
    }

    static String[] fixture(String name) {
        return switch (name) {
            case "FV_2D_15" -> FV_2D_15;
            case "FV_2D_101" -> FV_2D_101;
            case "FV_3D_MEMBRANE" -> FV_3D_MEMBRANE;
            case "FV_3D_PARTICLES" -> FV_3D_PARTICLES;
            default -> throw new IllegalArgumentException(name);
        };
    }

    @TempDir
    Path root;

    private final List<Rig> rigs = new ArrayList<>();

    @AfterEach
    public void closeRigs() {
        rigs.forEach(Rig::close);
    }

    // ------------------------------------------------------------------ the rig

    /** A fixture installed under {@code root/rigN/primary/schaff}, read by a mesh reader and by RPC. */
    final class Rig {
        final File userDir;
        final String simKey;
        final Cachetable cachetable = new Cachetable(20 * Cachetable.minute, 10_000_000L);
        final SimulationStorage storage;
        final DataStorageWorkers workers;
        final ByteReservations reservations;
        final MeshReader reader;
        final ResolvedDataset dataset;
        final DataServerImpl rpc;

        Rig(String[] fixture, long inflight, long maxRows, long jsonMax, int batch) throws Exception {
            simKey = fixture[1];
            Path base = Files.createDirectories(root.resolve("rig" + rigs.size()));
            Path primary = Files.createDirectories(base.resolve("primary"));
            Path secondary = Files.createDirectories(base.resolve("secondary"));
            userDir = Files.createDirectories(primary.resolve(OWNER.getName())).toFile();
            try (Stream<Path> files = Files.list(Paths.get(fixture[0]))) {
                for (Path p : (Iterable<Path>) files::iterator) {
                    if (Files.isRegularFile(p) && p.getFileName().toString().startsWith("SimID_" + simKey + "_")) {
                        Files.copy(p, new File(userDir, p.getFileName().toString()).toPath());
                    }
                }
            }
            storage = new SimulationStorage(primary.toFile(), secondary.toFile(), cachetable);
            workers = new DataStorageWorkers(8, 2, Duration.ofSeconds(30), 30);
            reservations = new ByteReservations(inflight, Duration.ofMinutes(5), SimulationDataStore.FIELD_RETRY_AFTER_SECONDS);
            reader = new MeshReader(() -> storage, () -> workers, () -> reservations, this::info, maxRows, jsonMax, batch);
            dataset = new ResolvedDataset(new KeyValue(simKey), 0, new KeyValue(simKey), OWNER, 1, true);
            rpc = new DataServerImpl(new DataSetControllerImpl(cachetable, primary.toFile(), secondary.toFile()), null);
            rigs.add(this);
        }

        /** {@code info} as the store reads it, spatial fields included. */
        DatasetInfo info(ResolvedDataset d) throws DataAccessException {
            return SimulationDataStore.readInfo(storage, d, d.resultsVersion(storage.fingerprint(d.dataIdentifier())));
        }

        /** What the desktop holds after D5 today: the answer serialized and read back. */
        CartesianMesh rpcMesh() throws Exception {
            CartesianMesh served = rpc.getMesh(OWNER, dataset.dataIdentifier());
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            try (ObjectOutputStream oos = new ObjectOutputStream(bos)) {
                oos.writeObject(served);
            }
            try (var ois = new java.io.ObjectInputStream(new ByteArrayInputStream(bos.toByteArray()))) {
                CartesianMesh mesh = (CartesianMesh) ois.readObject();
                mesh.getMembraneElements();   // inflate the copy, as the desktop's first use does
                return mesh;
            }
        }

        Mesh mesh() throws DataAccessException {
            return reader.mesh(dataset, MeshMapper.MESH_ID);
        }

        MeshTableRead volume(Form form) throws DataAccessException {
            return reader.table(dataset, MeshMapper.MESH_ID, MeshReader.Table.VOLUME, Set.of(), form);
        }

        MeshTableRead membrane(Form form, List<String> columns) throws DataAccessException {
            return reader.table(dataset, MeshMapper.MESH_ID, MeshReader.Table.MEMBRANE, new LinkedHashSet<>(columns), form);
        }

        File file(String suffix) {
            return new File(userDir, "SimID_" + simKey + "_0_" + suffix);
        }

        void close() {
            workers.close();
        }
    }

    private Rig rig(String[] fixture) throws Exception {
        return new Rig(fixture, BIG, 1L << 24, 100_000, ArrowStream.DEFAULT_BATCH_VALUES);
    }

    static <T> T viaJson(T value, Class<T> type) throws Exception {
        var json = org.vcell.api.mapping.events.WireJson.MAPPER;
        return json.readValue(json.writeValueAsString(value), type);
    }

    static byte[] written(MeshTableRead read) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        read.toArrow().writeTo(out);
        return out.toByteArray();
    }

    /** The desktop's rebuild from the three v2 answers, the tables in {@code form}. */
    static CartesianMesh overV2(Rig r, Form form) throws Exception {
        Mesh mesh = viaJson(r.mesh(), Mesh.class);
        MeshVolumeElements volume;
        MeshMembraneElements membrane;
        try (MeshTableRead v = r.volume(form); MeshTableRead m = r.membrane(form, MeshMapper.MEMBRANE_COLUMNS)) {
            if (form == Form.JSON) {
                volume = viaJson(v.toVolumeDto(), MeshVolumeElements.class);
                membrane = viaJson(m.toMembraneDto(), MeshMembraneElements.class);
            } else {
                volume = MeshMapper.volumeElementsFromArrow(new ByteArrayInputStream(written(v)));
                membrane = MeshMapper.membraneElementsFromArrow(new ByteArrayInputStream(written(m)));
            }
        }
        return MeshMapper.toCartesianMesh(mesh, volume, membrane);
    }

    private static ProblemException problem(org.junit.jupiter.api.function.Executable call, ProblemType type) {
        ProblemException e = assertThrows(ProblemException.class, call);
        assertEquals(type, e.type());
        return e;
    }

    // ------------------------------------------------------------------ equivalence with RPC (§7.3 D5)

    @ParameterizedTest
    @MethodSource("finiteVolume")
    public void theMeshRebuiltFromV2IsTheMeshRpcAnswers(String name) throws Exception {
        Rig r = rig(fixture(name));
        CartesianMesh rpc = r.rpcMesh();
        for (Form form : Form.values()) {
            CartesianMesh v2 = overV2(r, form);
            assertEquals(CartesianMeshFactory.describe(rpc), CartesianMeshFactory.describe(v2), name + " " + form);
            assertTrue(rpc.compareEqual(v2), name + " " + form + ": compareEqual");
        }
        assertEquals(0, r.reservations.reservedBytes(), "every table's reservation released");
    }

    @Test
    public void aMovingBoundaryMeshIsItsFourFields() throws Exception {
        Rig r = rig(MOVING_BOUNDARY);
        CartesianMeshMovingBoundary rpc = (CartesianMeshMovingBoundary) r.rpcMesh();
        Mesh mesh = viaJson(r.mesh(), Mesh.class);
        assertEquals(MeshKind.MOVING_BOUNDARY, mesh.kind());
        assertEquals(ElementCenters.CELL_CENTERS, mesh.elementCenters());
        CartesianMeshMovingBoundary v2 = (CartesianMeshMovingBoundary) MeshMapper.toCartesianMesh(mesh, null, null);
        assertEquals(rpc.getDimension(), v2.getDimension());
        assertEquals(rpc.getISize().toString(), v2.getISize().toString());   // ISize has no equals
        assertEquals(List.of(rpc.getOrigin().getX(), rpc.getOrigin().getY(), rpc.getOrigin().getZ()),
                List.of(v2.getOrigin().getX(), v2.getOrigin().getY(), v2.getOrigin().getZ()));
        assertEquals(List.of(rpc.getExtent().getX(), rpc.getExtent().getY(), rpc.getExtent().getZ()),
                List.of(v2.getExtent().getX(), v2.getExtent().getY(), v2.getExtent().getZ()));
        assertEquals(144, v2.getISize().getXYZ());
        // it has no element tables
        assertEquals(MeshMapper.UNSUPPORTED_MESH, problem(() -> r.volume(Form.ARROW), ProblemType.VALIDATION_FAILED)
                .errors().get(0).code());
        problem(() -> r.membrane(Form.JSON, List.of("inside")), ProblemType.VALIDATION_FAILED);
        assertEquals(0, r.reservations.reservedBytes(), "a refused table holds nothing");
    }

    @Test
    public void aChomboMeshStaysOnRpc() throws Exception {
        Rig r = rig(CHOMBO);
        assertEquals(MeshKind.CHOMBO, r.info(r.dataset).meshes().get(0).kind(), "info lists it");
        for (org.junit.jupiter.api.function.Executable call : List.<org.junit.jupiter.api.function.Executable>of(
                r::mesh, () -> r.volume(Form.JSON), () -> r.membrane(Form.ARROW, List.of("region")))) {
            ProblemException e = problem(call, ProblemType.VALIDATION_FAILED);
            assertEquals(MeshMapper.UNSUPPORTED_MESH, e.errors().get(0).code());
            assertEquals("meshId", e.errors().get(0).field());
        }
    }

    @Test
    public void aMeshTheDatasetDoesNotListIsNotFound() throws Exception {
        Rig r = rig(FV_2D_101);
        problem(() -> r.reader.mesh(r.dataset, "1"), ProblemType.NOT_FOUND);
        problem(() -> r.reader.table(r.dataset, "1", MeshReader.Table.VOLUME, Set.of(), Form.JSON), ProblemType.NOT_FOUND);
        assertNull(r.reader.meshVersion(r.dataset, "1"), "no version for a mesh that cannot exist");
        Rig nonSpatial = rig(NON_SPATIAL);
        assertNull(nonSpatial.info(nonSpatial.dataset).meshes());
        problem(nonSpatial::mesh, ProblemType.NOT_FOUND);
        problem(() -> nonSpatial.volume(Form.JSON), ProblemType.NOT_FOUND);
        assertEquals(0, nonSpatial.reservations.reservedBytes());
    }

    // ------------------------------------------------------------------ info's spatial fields (§2.2)

    @ParameterizedTest
    @MethodSource("finiteVolume")
    public void infosSpatialFieldsAreTheRpcMeshs(String name) throws Exception {
        Rig r = rig(fixture(name));
        assertSpatialFields(r, MeshKind.CARTESIAN);
    }

    @Test
    public void infosSpatialFieldsOfMovingBoundaryAndChombo() throws Exception {
        assertSpatialFields(rig(MOVING_BOUNDARY), MeshKind.MOVING_BOUNDARY);
        assertSpatialFields(rig(CHOMBO), MeshKind.CHOMBO);
        DatasetInfo nonSpatial = rig(NON_SPATIAL).info(rig(NON_SPATIAL).dataset);
        assertNull(nonSpatial.dimension());
        assertNull(nonSpatial.origin());
        assertNull(nonSpatial.extent());
        assertNull(nonSpatial.lengthUnit());
        assertNull(nonSpatial.meshes());
    }

    /**
     * NFSim results are non-spatial (decision 2026-12-03, dataset-metadata design §2.2): the format ODE results have,
     * no spatial fields, their outputs listed (the molecular configurations), the mesh endpoints answering as for ODE
     * results, and field reads refused as not spatial. Negative control: classified by {@code getIsODEData} alone
     * (the behaviour before), they read as {@code finite-volume} and the first assertion fails.
     */
    @Test
    public void nfsimResultsAreNonSpatial() throws Exception {
        Rig nfsim = rig(NFSIM);
        DatasetInfo info = viaJson(nfsim.info(nfsim.dataset), DatasetInfo.class);
        assertEquals(ResultsFormat.NONSPATIAL, info.format());
        assertNull(info.dimension());
        assertNull(info.origin());
        assertNull(info.extent());
        assertNull(info.lengthUnit());
        assertNull(info.meshes());
        assertTrue(info.outputs().nfsimMolecularConfigurations(), "the .species output is listed");
        assertFalse(info.outputs().particles());
        assertFalse(info.times().isEmpty());
        assertFalse(info.variables().isEmpty());
        assertTrue(info.variables().stream().filter(v -> !v.function()).allMatch(v -> v.kind() == VariableKind.NONSPATIAL),
                "every stored variable is non-spatial");

        // the mesh endpoints answer as they do for ODE results
        Rig ode = rig(NON_SPATIAL);
        String odeDetail = problem(ode::mesh, ProblemType.NOT_FOUND).detail();
        assertEquals(odeDetail, problem(nfsim::mesh, ProblemType.NOT_FOUND).detail());
        assertEquals(odeDetail, problem(() -> nfsim.volume(Form.JSON), ProblemType.NOT_FOUND).detail());
        assertEquals(odeDetail, problem(() -> nfsim.reader.meshVersion(nfsim.dataset, MeshMapper.MESH_ID),
                ProblemType.NOT_FOUND).detail(), "a conditional request is refused as the read is");
        assertEquals(0, nfsim.reservations.reservedBytes());

        // a field read is refused as not spatial, for any variable
        String variable = info.variables().get(0).name();
        List<FieldError> errors = FieldValuesMapper.validate(info, variable, 0);
        assertEquals(1, errors.size());
        assertEquals(FieldValuesMapper.NOT_SPATIAL, errors.get(0).code());
    }

    private static void assertSpatialFields(Rig r, MeshKind kind) throws Exception {
        DatasetInfo info = viaJson(r.info(r.dataset), DatasetInfo.class);
        CartesianMesh rpc = r.rpcMesh();
        assertEquals(rpc.getGeometryDimension(), info.dimension());
        assertEquals(List.of(rpc.getOrigin().getX(), rpc.getOrigin().getY(), rpc.getOrigin().getZ()), info.origin());
        assertEquals(List.of(rpc.getExtent().getX(), rpc.getExtent().getY(), rpc.getExtent().getZ()), info.extent());
        assertEquals("um", info.lengthUnit());
        assertEquals(List.of(new MeshSummary("0", kind, 0, info.times().size() - 1)), info.meshes());
    }

    /** #2407 review, risk 4: a mesh that cannot be read leaves info without spatial fields, not a 500. */
    @Test
    public void infoWithAnUnreadableMeshHasNoSpatialFields() throws Exception {
        Rig r = rig(FV_2D_101);
        boolean[] fail = {true};
        DatasetStorage failingMesh = new DatasetStorage() {
            @Override
            public boolean onPrimary(cbit.vcell.solver.VCSimulationDataIdentifier id) {
                return r.storage.onPrimary(id);
            }

            @Override
            public String fingerprint(cbit.vcell.solver.VCSimulationDataIdentifier id) throws DataAccessException {
                return r.storage.fingerprint(id);
            }

            @Override
            public StoredMetadata read(cbit.vcell.solver.VCSimulationDataIdentifier id) throws DataAccessException {
                return r.storage.read(id);
            }

            @Override
            public CartesianMesh mesh(cbit.vcell.solver.VCSimulationDataIdentifier id) throws DataAccessException {
                if (fail[0]) {
                    throw new DataAccessException("unreadable mesh (test)");
                }
                return r.storage.mesh(id);
            }
        };
        String version = r.dataset.resultsVersion(r.storage.fingerprint(r.dataset.dataIdentifier()));
        DatasetInfo info = SimulationDataStore.readInfo(failingMesh, r.dataset, version);
        assertNull(info.dimension());
        assertNull(info.meshes());
        assertFalse(info.variables().isEmpty(), "the rest of the metadata is there");
        // negative control: the same stand-in with a readable mesh gives the spatial fields
        fail[0] = false;
        assertEquals(2, SimulationDataStore.readInfo(failingMesh, r.dataset, version).dimension());
    }

    /**
     * #2407 review, risk 4, checked: info's read already parsed the mesh before step 5. {@code getDataIdentifiers}
     * reads it into the cached dataset, so a corrupt {@code .mesh} fails the metadata read itself (pre-existing; the
     * same in the data service's D1), and step 5's spatial fields add no parse of their own.
     */
    @Test
    public void infosMetadataReadAlreadyParsesTheMesh() throws Exception {
        Rig r = rig(FV_2D_101);
        Files.writeString(r.file(".mesh").toPath(), "not a mesh\n");
        assertThrows(DataAccessException.class, () -> r.storage.read(r.dataset.dataIdentifier()));
        // negative control: an intact copy reads
        Rig intact = rig(FV_2D_101);
        intact.storage.read(intact.dataset.dataIdentifier());
    }

    /** #2407 review, bug 3: a conditional request's version is answered only for a mesh that is served. */
    @Test
    public void aConditionalVersionIsOnlyForAServedMesh() throws Exception {
        Rig chombo = rig(CHOMBO);
        problem(() -> chombo.reader.meshVersion(chombo.dataset, "0"), ProblemType.VALIDATION_FAILED);
        Rig mb = rig(MOVING_BOUNDARY);
        assertTrue(mb.reader.meshVersion(mb.dataset, "0", false) != null, "its structure is served");
        problem(() -> mb.reader.meshVersion(mb.dataset, "0", true), ProblemType.VALIDATION_FAILED);
        Rig nonSpatial = rig(NON_SPATIAL);
        problem(() -> nonSpatial.reader.meshVersion(nonSpatial.dataset, "0"), ProblemType.NOT_FOUND);
    }

    // ------------------------------------------------------------------ versions (§5.2)

    @Test
    public void theTablesCarryTheStructuresMeshVersionAndTheirOwnETags() throws Exception {
        Rig r = rig(FV_3D_MEMBRANE);
        String meshVersion = r.mesh().meshVersion();
        assertEquals(meshVersion, r.reader.meshVersion(r.dataset, "0"), "the stat-only version is the one answered");
        try (MeshTableRead vj = r.volume(Form.JSON); MeshTableRead va = r.volume(Form.ARROW);
             MeshTableRead m3 = r.membrane(Form.JSON, List.of("inside", "outside", "region"));
             MeshTableRead m3b = r.membrane(Form.JSON, List.of("region", "outside", "inside"));
             MeshTableRead m1 = r.membrane(Form.JSON, List.of("inside"))) {
            for (MeshTableRead t : List.of(vj, va, m3, m1)) {
                assertEquals(meshVersion, t.meshVersion());
            }
            assertEquals(meshVersion, vj.toVolumeDto().meshVersion(), "the body names the mesh's version");
            assertNotEquals(vj.tableVersion(), va.tableVersion(), "one URL, two representations, two ETags");
            assertNotEquals(m3.tableVersion(), m1.tableVersion(), "other columns, another ETag");
            assertEquals(m3.tableVersion(), m3b.tableVersion(), "the columns' order does not matter");
            assertNotEquals(vj.tableVersion(), meshVersion);
            assertEquals(MeshReader.tableVersion(meshVersion, MeshReader.Table.VOLUME, Set.of(), Form.JSON), vj.tableVersion(),
                    "a conditional request computes the same ETag from stats");
        }
    }

    @Test
    public void theMeshVersionChangesWithTheMeshFilesAndNothingElse() throws Exception {
        Rig r = rig(FV_2D_101);
        String v1 = r.mesh().meshVersion();
        assertEquals(v1, r.mesh().meshVersion(), "stable");
        // a live run saving another time changes the log, not the mesh (negative control for the checks below)
        Files.writeString(r.file(".log").toPath(), "\n", java.nio.file.StandardOpenOption.APPEND);
        assertEquals(v1, r.reader.meshVersion(r.dataset, "0"));
        for (String suffix : new String[]{".mesh", ".meshmetrics", ".subdomains"}) {
            String before = r.reader.meshVersion(r.dataset, "0");
            File f = r.file(suffix);
            assertTrue(f.setLastModified(f.lastModified() + 10_000), suffix);
            assertNotEquals(before, r.reader.meshVersion(r.dataset, "0"), suffix + " changes the version");
        }
        // a new run of the simulation (another task id) changes it too
        ResolvedDataset rerun = new ResolvedDataset(r.dataset.simulationKey(), 0, r.dataset.dataSimulationKey(), OWNER, 2, true);
        assertNotEquals(r.reader.meshVersion(r.dataset, "0"), r.reader.meshVersion(rerun, "0"));
    }

    // ------------------------------------------------------------------ limits and reservations (§4.3)

    @Test
    public void aTableOverTheRowLimitIsTooLargeBeforeAnythingIsReserved() throws Exception {
        Rig r = new Rig(FV_2D_101, BIG, 10_000, 100_000, ArrowStream.DEFAULT_BATCH_VALUES);   // 10,201 volume elements
        problem(() -> r.volume(Form.ARROW), ProblemType.TOO_LARGE);
        assertEquals(0, r.reservations.reservedBytes());
        // the membrane table (236 rows) is within the limit; negative control
        try (MeshTableRead m = r.membrane(Form.ARROW, MeshMapper.MEMBRANE_COLUMNS)) {
            assertEquals(236, m.count());
        }
    }

    /** The JSON cap counts values, rows times columns (FM-2); the Arrow form has none below the row limit. */
    @Test
    public void theJsonCapCountsRowsTimesColumns() throws Exception {
        Rig r = new Rig(FV_3D_MEMBRANE, BIG, 1L << 24, 5_000, ArrowStream.DEFAULT_BATCH_VALUES);   // 1,158 membrane rows
        ProblemException e = problem(() -> r.membrane(Form.JSON, MeshMapper.MEMBRANE_COLUMNS), ProblemType.TOO_LARGE);
        assertTrue(e.getMessage().contains(ArrowStream.MEDIA_TYPE), "names the Arrow media type");
        try (MeshTableRead fewer = r.membrane(Form.JSON, List.of("inside", "outside", "region"));   // 3,474 values
             MeshTableRead arrow = r.membrane(Form.ARROW, MeshMapper.MEMBRANE_COLUMNS)) {
            assertEquals(1158, fewer.toMembraneDto().inside().size());
            assertTrue(written(arrow).length > 0);
        }
        problem(() -> r.volume(Form.JSON), ProblemType.TOO_LARGE);   // 9,261 volume elements
        assertEquals(0, r.reservations.reservedBytes());
    }

    @Test
    public void aTableHoldsItsReservationUntilItsResponseEnds() throws Exception {
        Rig r = rig(FV_2D_101);
        MeshTableRead json = r.volume(Form.JSON);
        long expected = MeshReader.reservedBytes(10_201, 1, 0, Form.JSON, ArrowStream.DEFAULT_BATCH_VALUES);
        assertEquals(expected, json.reservedBytes());
        assertEquals(expected, r.reservations.reservedBytes());
        json.toVolumeDto();
        assertThrows(IllegalStateException.class, json::toVolumeDto, "built once");
        json.close();
        assertEquals(0, r.reservations.reservedBytes(), "released by the response's end");

        MeshTableRead arrow = r.membrane(Form.ARROW, MeshMapper.MEMBRANE_COLUMNS);
        assertTrue(arrow.reservedBytes() > 0);
        written(arrow);
        assertTrue(arrow.released(), "an Arrow stream releases its reservation when written");
        assertEquals(0, r.reservations.reservedBytes());
        assertThrows(java.io.IOException.class, () -> written(arrow), "written once");
    }

    /** The Arrow form's off-heap batch is counted: one vector a column, rounded up as Arrow allocates it. */
    @Test
    public void theReservationCountsWhatTheResponseAllocates() throws Exception {
        Rig r = rig(FV_3D_MEMBRANE);
        try (MeshTableRead m = r.membrane(Form.ARROW, MeshMapper.MEMBRANE_COLUMNS)) {
            long[] peak = {0};
            ByteArrayOutputStream out = new ByteArrayOutputStream() {
                @Override
                public void flush() {
                    peak[0] = Math.max(peak[0], ArrowStream.allocatedBytes());
                }
            };
            m.toArrow().writeTo(out);
            long heap = 4L * 1158 * 7 + 8L * 1158 * 7 + 1158 / 8 + 8;
            assertTrue(peak[0] > 0 && peak[0] <= MeshReader.reservedBytes(1158, 7, 7, Form.ARROW,
                    ArrowStream.DEFAULT_BATCH_VALUES) - heap, "off-heap " + peak[0] + " within the reservation");
        }
    }

    @Test
    public void aSpentBudgetIs503AndAReleaseMakesRoom() throws Exception {
        long one = MeshReader.reservedBytes(10_201, 1, 0, Form.ARROW, ArrowStream.DEFAULT_BATCH_VALUES);
        Rig r = new Rig(FV_2D_101, one + one / 2, 1L << 24, 100_000, ArrowStream.DEFAULT_BATCH_VALUES);
        MeshTableRead first = r.volume(Form.ARROW);
        ServiceUnavailableException busy = assertThrows(ServiceUnavailableException.class, () -> r.volume(Form.ARROW));
        assertEquals(SimulationDataStore.FIELD_RETRY_AFTER_SECONDS, busy.retryAfterSeconds());
        assertEquals(one, r.reservations.reservedBytes(), "the refused read holds nothing");
        first.close();
        try (MeshTableRead second = r.volume(Form.ARROW)) {
            assertEquals(one, second.reservedBytes());
        }
        // a table larger than the whole budget could never be read: 413, not 503
        Rig tiny = new Rig(FV_2D_101, 1_000, 1L << 24, 100_000, ArrowStream.DEFAULT_BATCH_VALUES);
        problem(() -> tiny.volume(Form.ARROW), ProblemType.TOO_LARGE);
    }

    // ------------------------------------------------------------------ the shared mesh (row 3 (a))

    /** Every read takes the mesh the Cachetable holds and leaves it as it was, while RPC serializes it. */
    @Test
    public void readsLeaveTheCachedMeshUnchanged() throws Exception {
        Rig r = rig(FV_3D_MEMBRANE);
        r.rpcMesh();   // RPC's writeObject leaves the compressed bytes beside the cached mesh's fields
        CartesianMesh cached = r.storage.mesh(r.dataset.dataIdentifier());
        MembraneElement[] elements = CartesianMeshFactory.membraneElements(cached);
        String described = CartesianMeshFactory.describe(cached);
        overV2(r, Form.ARROW);
        overV2(r, Form.JSON);
        assertSame(cached, r.storage.mesh(r.dataset.dataIdentifier()), "the same cached mesh");
        assertSame(elements, CartesianMeshFactory.membraneElements(cached), "its elements never replaced");
        assertEquals(described, CartesianMeshFactory.describe(cached));
    }

    @Test
    public void aMeshVersionIsNeverAnsweredForAnotherMeshIdEvenWithFiles() throws Exception {
        Rig r = rig(FV_2D_15);
        assertFalse(r.reader.meshVersion(r.dataset, "0") == null);
        assertNull(r.reader.meshVersion(r.dataset, "00"));
    }
}
