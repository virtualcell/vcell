package org.vcell.restq.v2.data;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import cbit.vcell.simdata.Cachetable;
import cbit.vcell.simdata.DataSetControllerImpl;
import cbit.vcell.solver.VCSimulationDataIdentifier;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.vcell.api.dto.data.FenicsLocatedSamplesQuery;
import org.vcell.restq.v2.problems.ProblemException;
import org.vcell.restq.v2.problems.ServiceUnavailableException;
import org.vcell.solver.fenics.FenicsBundle;
import org.vcell.solver.fenics.FenicsLocatedSamples;
import org.vcell.util.document.KeyValue;
import org.vcell.vis.vtk.VtuGridParser;

/**
 * B4's mesh cache ({@link FenicsBundleReader}, {@link RetainedCache}): the dev soak of 2026-12-09 found B4
 * ({@code located-samples/query}) slower than RPC D10 (p50 96 vs 56 ms) on a 3D moving FEniCSx run because every
 * request read and DOM-parsed the segment's 1.4 MB VTU mesh. Over {@link SimulationStorage} and a real
 * {@link DataSetControllerImpl} (RPC's) on the same files:
 * <ul>
 *   <li>re-reads are answered from the cache, each equal to RPC's answer, for the moving fixture and a synthetic 3D
 *       mesh of the soak's size (negative control: a reader without the cache parses every read, equally right);</li>
 *   <li>a mesh whose file changes is a new key and is parsed again (negative control: a change that keeps its
 *       {@code stat} is not seen, so the key is the stat);</li>
 *   <li>D-20 accounting: the meshes' bytes are retained from {@code inflight-bytes}; a read that needs them evicts the
 *       cache (negative control: without the cache's reclaimer the read is refused); two caches reclaim in turn;</li>
 *   <li>an absent mesh is refused exactly as without the cache and nothing is kept; a mesh over a quarter of the cache
 *       is answered and not kept;</li>
 *   <li>single flight, and a failed load's waiters reading for themselves;</li>
 *   <li>a micro-measurement: time and heap allocated per B4 read, cached against uncached, on the synthetic mesh.</li>
 * </ul>
 */
@Tag("Fast")
public class FenicsMeshCacheTest {

    static final long MB = 1L << 20;

    @TempDir
    Path root;

    /** A bundle under {@code root/<name>/primary/schaff}, a cached and an uncached B4 reader, and RPC's controller. */
    final class Rig {
        final Path primary;
        final Path bundle;
        final String simKey;
        final SimulationStorage storage;
        final DataStorageWorkers workers = new DataStorageWorkers(16, 4, Duration.ofSeconds(60), 30);
        final ByteReservations reservations;
        final FenicsBundleReader cached;
        final FenicsBundleReader uncached;
        final DataSetControllerImpl rpc;
        final ResolvedDataset dataset;

        Rig(Path primary, String simKey, long inflight, long meshCacheBytes) throws Exception {
            this.primary = primary;
            this.simKey = simKey;
            this.bundle = primary.resolve(ViewerDataStorageTest.OWNER.getName()).resolve("SimID_" + simKey + "_0_.fenics");
            storage = new SimulationStorage(primary.toFile(), null, new Cachetable(20 * Cachetable.minute, 10_000_000L));
            reservations = new ByteReservations(inflight, Duration.ofMinutes(5), SimulationDataStore.FIELD_RETRY_AFTER_SECONDS);
            cached = new FenicsBundleReader(() -> storage, () -> workers, () -> reservations, 128 * MB, 100_000L,
                    meshCacheBytes);
            uncached = new FenicsBundleReader(() -> storage, () -> workers, () -> reservations, 128 * MB, 100_000L, 0);
            rpc = new DataSetControllerImpl(new Cachetable(20 * Cachetable.minute, 10_000_000L), primary.toFile(),
                    primary.toFile(), false);
            dataset = new ResolvedDataset(new KeyValue(simKey), 0, new KeyValue(simKey), ViewerDataStorageTest.OWNER, 1, true);
        }

        FenicsLocatedSamples read(FenicsBundleReader reader, FenicsLocatedSamplesQuery q) throws Exception {
            try (HeldRead<FenicsLocatedSamples> read = reader.located(dataset, q)) {
                return read.value();
            }
        }

        FenicsLocatedSamples rpc(FenicsLocatedSamplesQuery q) throws Exception {
            VCSimulationDataIdentifier id = ViewerDataStorageTest.id(simKey);
            return ViewerDataStorageTest.overRpc(rpc.getFenicsBundleLocatedSamples(id, q.meshPath(), q.coordsPath(),
                    q.arrays().toArray(new String[0]), doubles(q.points()), Boolean.TRUE.equals(q.snap()),
                    q.rows().stream().mapToInt(Integer::intValue).toArray(), 100_000L, FenicsBundle.MAX_LOCATE_WORK));
        }

        RetainedCache<VtuGridParser.VtuGrid, IOException> cache() {
            return cached.meshCache();
        }
    }

    /** Waits for {@code gate} in a loader, which may throw only {@link IOException}. */
    static void open(CountDownLatch gate) throws IOException {
        try {
            assertTrue(gate.await(30, TimeUnit.SECONDS), "the gate opened");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("interrupted", e);
        }
    }

    static double[] doubles(List<Double> l) {
        return l.stream().mapToDouble(Double::doubleValue).toArray();
    }

    static List<Double> list(double[] a) {
        return Arrays.stream(a).boxed().toList();
    }

    static List<Integer> rows(int... rows) {
        return Arrays.stream(rows).boxed().toList();
    }

    /** The moving 2D fixture B4's storage test locates in (ViewerDataStorageTest). */
    Rig translate(long inflight, long meshCacheBytes) throws Exception {
        Path primary = ViewerDataStorageTest.installBundle("moving_translate", "9101", root.resolve("translate"));
        return new Rig(primary, "9101", inflight, meshCacheBytes);
    }

    static FenicsLocatedSamplesQuery translateQuery(boolean snap, int... rows) {
        double[] points = new double[3 * 41];
        for (int i = 0; i <= 40; i++) {
            points[3 * i] = 0.5 + 9.3 * i / 40;
            points[3 * i + 1] = 5.01 + 0.07 * (i % 5);
        }
        return new FenicsLocatedSamplesQuery("mesh/cell.vtu", "cell/_coords", List.of("cell/RanC_cyt", "cell/C_cyt"),
                list(points), snap, rows(rows));
    }

    // ------------------------------------------------------------------ a synthetic 3D bundle of the soak's size

    /** Cubes per side of {@link #box}: 16³ cubes, 6 tetrahedra each, 24,576 cells on 4,913 points (the soak: 23,205 on 5,188). */
    static final int BOX = 16;

    /**
     * A moving 3D FEniCSx bundle of one segment under {@code primary}: {@code mesh/box.vtu} (binary, Float64 points,
     * like the solver's), {@code box/_coords} translating by 0.01 a row, and one array {@code box/u}, uncompressed.
     */
    static void box(Path primary, String simKey, int rowCount) throws IOException {
        Path b = Files.createDirectories(primary.resolve(ViewerDataStorageTest.OWNER.getName())
                .resolve("SimID_" + simKey + "_0_.fenics"));
        int side = BOX + 1;
        int n = side * side * side;
        double[] xyz = new double[3 * n];
        for (int k = 0; k < side; k++) {
            for (int j = 0; j < side; j++) {
                for (int i = 0; i < side; i++) {
                    int p = i + side * (j + side * k);
                    xyz[3 * p] = 0.3 * i;
                    xyz[3 * p + 1] = 0.3 * j;
                    xyz[3 * p + 2] = 0.3 * k;
                }
            }
        }
        int[][] kuhn = {{0, 1, 3, 7}, {0, 1, 5, 7}, {0, 2, 3, 7}, {0, 2, 6, 7}, {0, 4, 5, 7}, {0, 4, 6, 7}};
        List<int[]> tets = new ArrayList<>();
        for (int k = 0; k < BOX; k++) {
            for (int j = 0; j < BOX; j++) {
                for (int i = 0; i < BOX; i++) {
                    int[] v = new int[8];
                    for (int c = 0; c < 8; c++) {
                        v[c] = (i + (c & 1)) + side * ((j + ((c >> 1) & 1)) + side * (k + ((c >> 2) & 1)));
                    }
                    for (int[] t : kuhn) {
                        tets.add(new int[]{v[t[0]], v[t[1]], v[t[2]], v[t[3]]});
                    }
                }
            }
        }
        ByteBuffer points = le(8 * xyz.length);
        for (double d : xyz) points.putDouble(d);
        ByteBuffer conn = le(4 * 4 * tets.size());
        ByteBuffer offsets = le(4 * tets.size());
        ByteBuffer types = le(tets.size());
        for (int c = 0; c < tets.size(); c++) {
            for (int v : tets.get(c)) conn.putInt(v);
            offsets.putInt(4 * (c + 1));
            types.put((byte) 10);
        }
        String vtu = "<?xml version=\"1.0\"?>\n<VTKFile type=\"UnstructuredGrid\" version=\"0.1\" byte_order=\"LittleEndian\""
                + " header_type=\"UInt32\">\n  <UnstructuredGrid>\n    <Piece NumberOfPoints=\"" + n + "\" NumberOfCells=\""
                + tets.size() + "\">\n      <Points>\n" + array("Float64", "Points", 3, points)
                + "      </Points>\n      <Cells>\n" + array("Int32", "connectivity", 1, conn)
                + array("Int32", "offsets", 1, offsets) + array("UInt8", "types", 1, types)
                + "      </Cells>\n    </Piece>\n  </UnstructuredGrid>\n</VTKFile>\n";
        Files.createDirectories(b.resolve("mesh"));
        Files.writeString(b.resolve("mesh/box.vtu"), vtu, StandardCharsets.US_ASCII);
        Files.writeString(b.resolve(".zgroup"), "{\"zarr_format\": 2}");
        Path coords = Files.createDirectories(b.resolve("box/_coords"));
        Files.writeString(coords.resolve(".zarray"), zarray("[" + rowCount + ", " + n + ", 3]", "[1, " + n + ", 3]"));
        Path u = Files.createDirectories(b.resolve("box/u"));
        Files.writeString(u.resolve(".zarray"), zarray("[" + rowCount + ", " + n + "]", "[1, " + n + "]"));
        for (int r = 0; r < rowCount; r++) {
            ByteBuffer row = le(8 * 3 * n);
            ByteBuffer values = le(8 * n);
            for (int p = 0; p < n; p++) {
                row.putDouble(xyz[3 * p] + 0.01 * r).putDouble(xyz[3 * p + 1]).putDouble(xyz[3 * p + 2]);
                values.putDouble(xyz[3 * p] + xyz[3 * p + 1] + xyz[3 * p + 2] + r);
            }
            Files.write(coords.resolve(r + ".0.0"), row.array());
            Files.write(u.resolve(r + ".0"), values.array());
        }
    }

    private static ByteBuffer le(int bytes) {
        return ByteBuffer.allocate(bytes).order(ByteOrder.LITTLE_ENDIAN);
    }

    private static String array(String type, String name, int components, ByteBuffer data) {
        ByteBuffer withHeader = le(4 + data.capacity()).putInt(data.capacity()).put(data.array());
        return "        <DataArray type=\"" + type + "\" Name=\"" + name + "\" NumberOfComponents=\"" + components
                + "\" format=\"binary\">\n          " + Base64.getEncoder().encodeToString(withHeader.array())
                + "\n        </DataArray>\n";
    }

    private static String zarray(String shape, String chunks) {
        return "{\"shape\": " + shape + ", \"chunks\": " + chunks + ", \"dtype\": \"<f8\", \"fill_value\": \"NaN\","
                + " \"order\": \"C\", \"filters\": null, \"dimension_separator\": \".\", \"compressor\": null,"
                + " \"zarr_format\": 2}";
    }

    Rig box(long inflight, long meshCacheBytes) throws Exception {
        Path primary = Files.createDirectories(root.resolve("box").resolve("primary"));
        box(primary, "9102", 2);
        return new Rig(primary, "9102", inflight, meshCacheBytes);
    }

    /** As the soak asks: 64 points at the first mesh points (on the mesh), snapped, both rows of the segment. */
    static FenicsLocatedSamplesQuery boxQuery() {
        double[] points = new double[3 * 64];
        for (int p = 0; p < 64; p++) {
            points[3 * p] = 0.3 * (p % 17) + 0.05;
            points[3 * p + 1] = 0.3 * (p / 17) + 0.07;
            points[3 * p + 2] = 0.11 * (p % 7);
        }
        points[0] = -1;   // one point off the mesh: snapped
        return new FenicsLocatedSamplesQuery("mesh/box.vtu", "box/_coords", List.of("box/u"), list(points), true,
                rows(0, 1));
    }

    // ------------------------------------------------------------------ tests

    @Test
    public void reReadsAreAnsweredFromTheCacheAndEqualRpc() throws Exception {
        for (Rig rig : List.of(translate(256 * MB, 64 * MB), box(256 * MB, 64 * MB))) {
            List<FenicsLocatedSamplesQuery> queries = rig.simKey.equals("9101")
                    ? List.of(translateQuery(false, 0, 3, 7), translateQuery(true, 0, 3, 7), translateQuery(true, 10))
                    : List.of(boxQuery());
            for (FenicsLocatedSamplesQuery q : queries) {
                FenicsLocatedSamples expected = rig.rpc(q);
                for (int i = 0; i < 3; i++) {
                    ViewerDataStorageTest.assertSameLocated(expected, rig.read(rig.cached, q));
                    // negative control: no cache, the same answer, parsed each time
                    ViewerDataStorageTest.assertSameLocated(expected, rig.read(rig.uncached, q));
                }
            }
            int reads = 3 * queries.size();
            assertEquals(1, rig.cache().loads(), rig.simKey + ": one parse of the one mesh");
            assertEquals(reads - 1, rig.cache().hits(), rig.simKey + ": every other read a hit");
            assertEquals(reads, rig.uncached.meshCache().loads(), rig.simKey + ": without the cache, every read parses");
            assertEquals(0, rig.uncached.meshCache().size(), "nothing kept by a cache of 0 bytes");
            assertEquals(1, rig.cache().size());
            assertTrue(rig.cache().bytes() > 0);
            assertEquals(0, rig.reservations.reservedBytes(), "every read released");
        }
    }

    @Test
    public void aChangedMeshIsANewKey() throws Exception {
        Rig rig = translate(256 * MB, 64 * MB);
        FenicsLocatedSamplesQuery q = translateQuery(true, 0, 3);
        Path mesh = rig.bundle.resolve("mesh/cell.vtu");
        FenicsLocatedSamples first = rig.read(rig.cached, q);
        assertEquals(1, rig.cache().loads());

        // negative control: the file's bytes change but its stat does not (same length, mtime put back): not seen
        FileTime mtime = Files.getLastModifiedTime(mesh);
        byte[] bytes = Files.readAllBytes(mesh);
        String text = new String(bytes, StandardCharsets.US_ASCII);
        String changed = text.replace("<?xml version=\"1.0\"?>", "<?xml version=\"1.0\"?>".replace(' ', '\t'));
        assertTrue(!changed.equals(text) && changed.length() == text.length(), "a same-length change");
        Files.writeString(mesh, changed, StandardCharsets.US_ASCII);
        Files.setLastModifiedTime(mesh, mtime);
        ViewerDataStorageTest.assertSameLocated(first, rig.read(rig.cached, q));
        assertEquals(1, rig.cache().loads(), "the key is the stat: a change that keeps it is not seen");

        // a change the stat shows: parsed again, still RPC's answer
        Files.setLastModifiedTime(mesh, FileTime.fromMillis(mtime.toMillis() + 5_000));
        ViewerDataStorageTest.assertSameLocated(rig.rpc(q), rig.read(rig.cached, q));
        assertEquals(2, rig.cache().loads(), "a new modification time is a new key");
        // a re-run that rewrites the mesh with other content: new length, new key, the new mesh's answer
        Files.writeString(mesh, text + "\n", StandardCharsets.US_ASCII);
        ViewerDataStorageTest.assertSameLocated(rig.rpc(q), rig.read(rig.cached, q));
        assertEquals(3, rig.cache().loads());
    }

    @Test
    public void meshesAreRetainedFromTheReadBudgetAndGiveWayToReads() throws Exception {
        long inflight = 64 * MB;
        Rig rig = box(inflight, 32 * MB);
        rig.read(rig.cached, boxQuery());
        long held = rig.cache().bytes();
        assertTrue(held > 1 * MB, "the soak-size mesh weighs about a megabyte: " + held);
        assertEquals(held, rig.reservations.retainedBytes(), "the cache's bytes are retained from inflight-bytes");
        assertEquals(0, rig.reservations.reservedBytes());

        // a read that needs the whole budget evicts the mesh instead of being refused
        try (ByteReservations.Reservation r = rig.reservations.open("a big read", rig.dataset.share())) {
            r.resize(inflight);
            assertEquals(0, rig.cache().size(), "the mesh evicted for the read");
            assertEquals(0, rig.reservations.retainedBytes());
        }
        assertEquals(1, rig.cache().evictions());

        // negative control: without the cache's reclaimer the same read is refused while the mesh is retained
        rig.read(rig.cached, boxQuery());
        assertEquals(held, rig.reservations.retainedBytes());
        rig.reservations.setReclaimer("fenics-meshes", null);
        try (ByteReservations.Reservation r = rig.reservations.open("a big read", rig.dataset.share())) {
            assertThrows(ServiceUnavailableException.class, () -> r.resize(inflight));
        }
        rig.cached.clearMeshCache();
        assertEquals(0, rig.reservations.retainedBytes(), "clearing gives the bytes back");
    }

    @Test
    public void twoCachesReclaimInTurnForWhatIsStillMissing() {
        ByteReservations budget = new ByteReservations(100, Duration.ofMinutes(5), 1);
        assertTrue(budget.retain(40));
        assertTrue(budget.retain(40));
        AtomicInteger firstAsked = new AtomicInteger();
        AtomicInteger secondAsked = new AtomicInteger();
        long[] first = {40};
        long[] second = {40};
        budget.setReclaimer("tables", needed -> {
            firstAsked.incrementAndGet();
            long give = Math.min(first[0], needed);
            first[0] -= give;
            budget.release(give);
        });
        budget.setReclaimer("fenics-meshes", needed -> {
            secondAsked.incrementAndGet();
            long give = Math.min(second[0], needed);
            second[0] -= give;
            budget.release(give);
        });
        try (ByteReservations.Reservation r = budget.open("needs 30")) {
            r.resize(30);   // 20 free, 10 missing: one cache gives 10, the other is not asked
        }
        assertEquals(1, firstAsked.get() + secondAsked.get(), "only one cache asked");
        assertEquals(70, first[0] + second[0], "10 bytes given back in all");
        try (ByteReservations.Reservation r = budget.open("needs 90")) {
            r.resize(90);   // 30 free: 60 missing, more than either holds alone, so both are asked
        }
        assertEquals(10, first[0] + second[0]);
        assertTrue(firstAsked.get() >= 1 && secondAsked.get() >= 1, "both caches asked");
    }

    @Test
    public void anAbsentMeshIsRefusedAsWithoutTheCacheAndNotKept() throws Exception {
        Rig rig = translate(256 * MB, 64 * MB);
        FenicsLocatedSamplesQuery q = new FenicsLocatedSamplesQuery("mesh/none.vtu", "cell/_coords",
                List.of("cell/C_cyt"), List.of(1.0, 5.0, 0.0), false, rows(0));
        ProblemException withCache = assertThrows(ProblemException.class, () -> rig.read(rig.cached, q));
        ProblemException without = assertThrows(ProblemException.class, () -> rig.read(rig.uncached, q));
        assertEquals(without.type(), withCache.type());
        assertEquals(without.detail(), withCache.detail());
        assertEquals(String.valueOf(without.errors()), String.valueOf(withCache.errors()));
        assertEquals(0, rig.cache().size());
        assertEquals(0, rig.cache().loads(), "no version, no cache: read as RPC reads it");
        assertEquals(0, rig.reservations.reservedBytes());
    }

    @Test
    public void aMeshOverAQuarterOfTheCacheIsAnsweredAndNotKept() throws Exception {
        Rig rig = box(256 * MB, 1 * MB);   // the mesh weighs more than 256 kB
        FenicsLocatedSamplesQuery q = boxQuery();
        ViewerDataStorageTest.assertSameLocated(rig.rpc(q), rig.read(rig.cached, q));
        rig.read(rig.cached, q);
        assertEquals(2, rig.cache().loads());
        assertEquals(2, rig.cache().notKept());
        assertEquals(0, rig.reservations.retainedBytes());
    }

    @Test
    public void concurrentMissesOfOneKeyLoadOnceAndShareFailures() throws Exception {
        RetainedCache<String, IOException> cache = new RetainedCache<>("test", 1 << 20, s -> 100);
        ByteReservations budget = new ByteReservations(1 << 20, Duration.ofMinutes(5), 1);
        CountDownLatch gate = new CountDownLatch(1);
        AtomicInteger loads = new AtomicInteger();
        ExecutorService pool = Executors.newFixedThreadPool(8);
        try {
            List<Future<RetainedCache.Lookup<String>>> got = new ArrayList<>();
            for (int i = 0; i < 8; i++) {
                got.add(pool.submit(() -> cache.getOrLoad("k", () -> {
                    loads.incrementAndGet();
                    open(gate);
                    return new RetainedCache.Loaded<>("mesh", true);
                }, budget)));
            }
            Thread.sleep(200);
            gate.countDown();
            String first = null;
            for (Future<RetainedCache.Lookup<String>> f : got) {
                String v = f.get(30, TimeUnit.SECONDS).value;
                first = first == null ? v : first;
                assertSame(first, v, "one value shared");
            }
            assertEquals(1, loads.get(), "one load for concurrent misses of one key");

            // a load that fails (a passing NFS error) is not handed to its waiters: each reads for itself, as without
            // the cache, so a waiter whose own read works gets the value
            CountDownLatch failGate = new CountDownLatch(1);
            AtomicInteger attempts = new AtomicInteger();
            List<Future<RetainedCache.Lookup<String>>> racing = new ArrayList<>();
            for (int i = 0; i < 4; i++) {
                racing.add(pool.submit(() -> cache.getOrLoad("flaky", () -> {
                    if (attempts.incrementAndGet() == 1) {
                        open(failGate);
                        throw new IOException("stale NFS handle");
                    }
                    return new RetainedCache.Loaded<>("read", true);
                }, budget)));
            }
            Thread.sleep(200);
            failGate.countDown();
            int failed = 0;
            for (Future<RetainedCache.Lookup<String>> f : racing) {
                try {
                    assertEquals("read", f.get(30, TimeUnit.SECONDS).value);
                } catch (java.util.concurrent.ExecutionException e) {
                    assertTrue(e.getCause() instanceof IOException, String.valueOf(e.getCause()));
                    failed++;
                }
            }
            assertEquals(1, failed, "only the caller whose own read failed fails");
            assertEquals(2, cache.size());

            // a load whose files changed while read is answered to its caller and not kept or shared
            RetainedCache.Lookup<String> stale = cache.getOrLoad("stale", () -> new RetainedCache.Loaded<>("old", false),
                    budget);
            assertEquals("old", stale.value);
            assertEquals(2, cache.size());
            assertNotNull(cache.getOrLoad("stale", () -> new RetainedCache.Loaded<>("new", true), budget).value);
            assertEquals(3, cache.size());
        } finally {
            pool.shutdownNow();
        }
    }

    /**
     * A micro-measurement on the soak-size mesh: the time of a whole B4 read through each reader (storage worker,
     * reservation, locate), and the heap one locate allocates with each reader's mesh loader on this thread (the dev pod
     * runs ParallelGC with a heap kept small, so garbage there is pause time). Allocation is asserted. Measured 2026-12-09 on an M-series Mac:
     * uncached p50 13.4 ms and 18.3 MB allocated, cached 6.1 ms and 8.1 MB.
     */
    @Test
    public void microMeasurementOfAReReadOnASoakSizeMesh() throws Exception {
        Rig rig = box(256 * MB, 64 * MB);
        FenicsLocatedSamplesQuery q = boxQuery();
        com.sun.management.ThreadMXBean threads = (com.sun.management.ThreadMXBean) ManagementFactory.getThreadMXBean();
        long me = Thread.currentThread().getId();
        VCSimulationDataIdentifier id = ViewerDataStorageTest.id(rig.simKey);
        FenicsBundle.MeshLoader[] loaders = {FenicsBundle::readMesh, rig.cached.meshLoaderForTesting(rig.dataset)};
        FenicsBundleReader[] readers = {rig.uncached, rig.cached};
        int reps = 25;
        long[][] ms = new long[2][reps];
        long[][] allocated = new long[2][reps];
        for (int warm = 0; warm < 10; warm++) {
            for (FenicsBundleReader r : readers) {
                rig.read(r, q);
            }
        }
        for (int i = 0; i < reps; i++) {
            for (int c = 0; c < 2; c++) {
                long t0 = System.nanoTime();
                rig.read(readers[c], q);
                ms[c][i] = System.nanoTime() - t0;
                long a0 = threads.getThreadAllocatedBytes(me);
                rig.storage.fenicsBundleLocatedSamples(id, loaders[c], q.meshPath(), q.coordsPath(),
                        q.arrays().toArray(new String[0]), doubles(q.points()), true, new int[]{0, 1}, 100_000L,
                        FenicsBundle.MAX_LOCATE_WORK);
                allocated[c][i] = threads.getThreadAllocatedBytes(me) - a0;
            }
        }
        for (long[] a : ms) Arrays.sort(a);
        for (long[] a : allocated) Arrays.sort(a);
        System.out.printf("B4 on a %d-tetrahedron mesh, 64 points x 2 rows: uncached p50 %.1f ms, %.1f MB allocated;"
                        + " cached p50 %.1f ms, %.1f MB allocated%n", 6 * BOX * BOX * BOX, ms[0][reps / 2] / 1e6,
                allocated[0][reps / 2] / 1e6, ms[1][reps / 2] / 1e6, allocated[1][reps / 2] / 1e6);
        // what remains is the per-row work (positions decoded, a cell locator built on each row's moved mesh)
        long saved = allocated[0][reps / 2] - allocated[1][reps / 2];
        assertTrue(saved > 4 * rig.cache().bytes(), "a cached read allocates less than an uncached one by more than"
                + " four times the mesh it keeps: " + saved + " bytes saved, " + rig.cache().bytes() + " kept");
        // time is printed, not asserted: the Fast group runs classes in parallel
    }
}
