package org.vcell.restq.v2.data;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.BufferedWriter;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Stream;

import cbit.vcell.math.RowColumnResultSet;
import cbit.vcell.simdata.Cachetable;
import cbit.vcell.simdata.DataServerImpl;
import cbit.vcell.simdata.DataSetControllerImpl;
import cbit.vcell.simdata.LangevinBatchResultSet;
import cbit.vcell.solver.ode.ODESimData;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.vcell.api.dto.data.DatasetInfo;
import org.vcell.api.dto.data.NonSpatialTable;
import org.vcell.api.dto.data.NonSpatialTableId;
import org.vcell.api.mapping.arrow.ArrowStream;
import org.vcell.api.mapping.data.NonSpatialTableMapper;
import org.vcell.restq.v2.arrow.BulkRepresentations.Form;
import org.vcell.restq.v2.problems.ServiceUnavailableException;
import org.vcell.util.DataAccessException;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.SimResampleInfoProvider;
import org.vcell.util.document.User;

/**
 * The per-pod cache of parsed non-spatial tables (docs/api-v2-nonspatial-results-design.md §5.2, NS-7; {@link TableCache}
 * in {@link NonSpatialReader}), over the repository's non-spatial fixtures read by {@link SimulationStorage}, beside the
 * data service ({@code DataServerImpl}) over the same files:
 * <ul>
 *   <li>a re-read is answered without parsing, equal to a parse and to RPC, for every table of every fixture, in both
 *       forms (negative control: a reader without the cache parses every read);</li>
 *   <li>a changed file, or a re-run, is a new key and is parsed again (negative control: a change that keeps the
 *       files' {@code stat}s, the key's whole basis as it is the {@code ETag}'s, is served stale, so the check can
 *       fail);</li>
 *   <li>eviction by bytes, least recently used first; a table over a quarter of the cache is not kept;</li>
 *   <li>D-20 accounting: the cache's bytes are retained from {@code inflight-bytes}, reads and cache together never
 *       pass it, reads evict the cache rather than being refused (negative control: without the reclaimer they are
 *       refused); a hit is charged what its response holds, not the parse's upper bound;</li>
 *   <li>single flight: concurrent reads of one table parse once (negative control: concurrent reads of distinct keys
 *       parse each);</li>
 *   <li>a micro-measurement of the re-read on the largest ODE fixture and on a large synthetic IDA file.</li>
 * </ul>
 */
@Tag("Fast")
public class NonSpatialTableCacheTest {

    static final User OWNER = new User("schaff", new KeyValue("17"));
    static final Path CORE = Paths.get("../vcell-core/src/test/resources");

    static final String[] ODE = {CORE.resolve("cbit/vcell/simdata/langevin/euler").toString(), "303690651", "0"};
    static final String[] SCAN_0 = {CORE.resolve("cbit/vcell/simdata").toString(), "284673710", "0"};
    static final String[] SCAN_2 = {CORE.resolve("cbit/vcell/simdata").toString(), "284673710", "2"};
    static final String[] NFSIM = {CORE.resolve("cbit/vcell/simdata/nfsim").toString(), "274642453", "0"};
    static final String[] BATCH = {CORE.resolve("cbit/vcell/simdata/langevin/batch").toString(), "303404574", "0"};

    static final long MB = 1L << 20;

    @TempDir
    Path root;

    private final List<Rig> rigs = new ArrayList<>();

    /**
     * {@code RowColumnResultSet.trimRows} logs every dropped row at DEBUG, and vcell-rest's tests log at DEBUG (through
     * the JBoss log manager, a {@code java.util.logging} one); production logs at INFO, so the measurement does too.
     */
    private static final java.util.logging.Logger TRIM_LOGGER =
            java.util.logging.Logger.getLogger(RowColumnResultSet.class.getName());
    private static java.util.logging.Level trimLevel;

    @BeforeAll
    public static void quietTrimLogging() {
        trimLevel = TRIM_LOGGER.getLevel();
        TRIM_LOGGER.setLevel(java.util.logging.Level.INFO);
    }

    @AfterAll
    public static void restoreTrimLogging() {
        TRIM_LOGGER.setLevel(trimLevel);
    }

    // ------------------------------------------------------------------ the rig

    /** {@link SimulationStorage} over a fixture, counting (and optionally holding) the table parses. */
    static final class CountingStorage implements DatasetStorage {
        final SimulationStorage real;
        final AtomicInteger tableReads = new AtomicInteger();
        volatile CountDownLatch parseGate;

        CountingStorage(SimulationStorage real) {
            this.real = real;
        }

        @Override
        public boolean onPrimary(SimResampleInfoProvider id) {
            return real.onPrimary(id);
        }

        @Override
        public String fingerprint(SimResampleInfoProvider id) throws DataAccessException {
            return real.fingerprint(id);
        }

        @Override
        public StoredMetadata read(SimResampleInfoProvider id) throws DataAccessException {
            return real.read(id);
        }

        @Override
        public TableFile tableFile(SimResampleInfoProvider id, NonSpatialTableId table) throws DataAccessException {
            return real.tableFile(id, table);
        }

        @Override
        public RowColumnResultSet readTable(SimResampleInfoProvider id, NonSpatialTableId table) throws DataAccessException {
            tableReads.incrementAndGet();
            CountDownLatch gate = parseGate;
            if (gate != null) {
                try {
                    assertTrue(gate.await(30, TimeUnit.SECONDS), "the parse gate opened");
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new DataAccessException("interrupted", e);
                }
            }
            return real.readTable(id, table);
        }
    }

    /** A fixture under {@code root/<n>/primary/schaff}: a reader with a table cache, one without, and RPC. */
    final class Rig {
        final File primary;
        final File userDir;
        final String simKey;
        final int job;
        final CountingStorage storage;
        final DataStorageWorkers workers;
        final ByteReservations reservations;
        final NonSpatialReader reader;
        final NonSpatialReader uncached;
        final ResolvedDataset dataset;
        final java.util.Map<String, DatasetInfo> infos = new java.util.concurrent.ConcurrentHashMap<>();

        Rig(String[] fixture, long inflight, long tableCacheBytes) throws Exception {
            simKey = fixture[1];
            job = Integer.parseInt(fixture[2]);
            Path base = Files.createDirectories(root.resolve("rig" + rigs.size()));
            primary = Files.createDirectories(base.resolve("primary")).toFile();
            userDir = Files.createDirectories(primary.toPath().resolve(OWNER.getName())).toFile();
            try (Stream<Path> files = Files.list(Paths.get(fixture[0]))) {
                for (Path p : (Iterable<Path>) files::iterator) {
                    if (Files.isRegularFile(p) && p.getFileName().toString().startsWith("SimID_" + simKey + "_")) {
                        Files.copy(p, new File(userDir, p.getFileName().toString()).toPath());
                    }
                }
            }
            storage = new CountingStorage(new SimulationStorage(primary, null,
                    new Cachetable(20 * Cachetable.minute, 10_000_000L)));
            workers = new DataStorageWorkers(16, 4, Duration.ofSeconds(60), 30);
            reservations = new ByteReservations(inflight, Duration.ofMinutes(5), SimulationDataStore.FIELD_RETRY_AFTER_SECONDS);
            reader = new NonSpatialReader(() -> storage, () -> workers, () -> reservations, this::info, 1L << 24, 100_000L,
                    256 * MB, ArrowStream.DEFAULT_BATCH_VALUES, tableCacheBytes);
            uncached = new NonSpatialReader(() -> storage, () -> workers, () -> reservations, this::info, 1L << 24,
                    100_000L, 256 * MB, ArrowStream.DEFAULT_BATCH_VALUES, 0);
            dataset = dataset(1);
            rigs.add(this);
        }

        ResolvedDataset dataset(int taskId) {
            return new ResolvedDataset(new KeyValue(simKey), job, new KeyValue(simKey), OWNER, taskId, true);
        }

        /** The dataset's {@code info}, cached by its version as {@link SimulationDataStore} caches it. */
        DatasetInfo info(ResolvedDataset d) throws DataAccessException {
            String version = d.resultsVersion(storage.fingerprint(d.dataIdentifier()));
            DatasetInfo info = infos.get(version);
            if (info == null) {
                info = SimulationDataStore.readInfo(storage, d, version);
                infos.put(version, info);
            }
            return info;
        }

        File file(String suffix) {
            return new File(userDir, "SimID_" + simKey + "_" + job + "_" + suffix);
        }

        /** The data service's answer, as the desktop holds it, from a controller and cache of its own. */
        ODESimData rpc(NonSpatialTableId table) throws Exception {
            DataServerImpl rpc = new DataServerImpl(new DataSetControllerImpl(new Cachetable(20 * Cachetable.minute,
                    10_000_000L), primary, primary), null);
            if (table == NonSpatialTableId.VALUES) {
                return NonSpatialResourceTest.overRpc(rpc.getODEData(OWNER, dataset.dataIdentifier()));
            }
            LangevinBatchResultSet b = NonSpatialResourceTest.overRpc(rpc.getLangevinBatchResultSet(OWNER,
                    dataset.dataIdentifier()));
            return switch (table) {
                case MEAN -> b.getOdeSimDataAvg();
                case MIN -> b.getOdeSimDataMin();
                case MAX -> b.getOdeSimDataMax();
                case STD_DEV -> b.getOdeSimDataStd();
                case CLUSTER_COUNTS -> b.getOdeSimDataClusterCounts();
                case CLUSTER_MEAN -> b.getOdeSimDataClusterMean();
                case CLUSTER_OVERALL -> b.getOdeSimDataClusterOverall();
                default -> throw new IllegalArgumentException(table.toString());
            };
        }

        /** The table one response answers, as the desktop reads it, its reservation released. */
        ODESimData read(NonSpatialReader r, ResolvedDataset d, NonSpatialTableId table, Form form) throws Exception {
            try (NonSpatialTableRead read = r.table(d, table, form)) {
                NonSpatialTable wire;
                if (form == Form.JSON) {
                    wire = read.toDto();
                } else {
                    ByteArrayOutputStream bos = new ByteArrayOutputStream();
                    read.toArrow().writeTo(bos);
                    wire = NonSpatialTableMapper.fromArrow(new ByteArrayInputStream(bos.toByteArray()));
                }
                return NonSpatialTableMapper.toODESimData(wire, d.dataIdentifier());
            }
        }

        ODESimData read(NonSpatialTableId table, Form form) throws Exception {
            return read(reader, dataset, table, form);
        }

        TableCache cache() {
            return reader.tableCache();
        }

        void close() {
            workers.close();
        }
    }

    // ------------------------------------------------------------------ hits, equal to a parse and to RPC

    @Test
    public void aReReadIsAnsweredWithoutParsingAndEqualsAParseAndRpc() throws Exception {
        int tables = 0;
        for (String[] fixture : List.of(ODE, SCAN_0, SCAN_2, NFSIM, BATCH)) {
            Rig rig = new Rig(fixture, 256 * MB, 64 * MB);
            List<NonSpatialTableId> listed = rig.info(rig.dataset).outputs().tables();
            assertEquals(fixture == BATCH ? 8 : 1, listed.size(), fixture[1] + ": the tables listed");
            for (NonSpatialTableId t : listed) {
                String what = fixture[1] + "_" + fixture[2] + " " + t;
                ODESimData rpc = rig.rpc(t);
                int before = rig.storage.tableReads.get();
                ODESimData first = rig.read(t, Form.ARROW);
                assertEquals(before + 1, rig.storage.tableReads.get(), what + ": the first read parses");
                List<ODESimData> cached = List.of(rig.read(t, Form.ARROW), rig.read(t, Form.JSON), rig.read(t, Form.JSON));
                assertEquals(before + 1, rig.storage.tableReads.get(), what + ": re-reads, either form, do not parse");
                ODESimData parsed = rig.read(rig.uncached, rig.dataset, t, Form.JSON);
                assertEquals(before + 2, rig.storage.tableReads.get(), what + ": negative control: no cache, a parse");
                assertNull(NonSpatialResourceTest.difference(rpc, first), what + ": the first read is RPC's");
                assertNull(NonSpatialResourceTest.difference(rpc, parsed), what + ": an uncached read is RPC's");
                for (ODESimData c : cached) {
                    assertNull(NonSpatialResourceTest.difference(parsed, c), what + ": a cached read is a parse's");
                    assertNull(NonSpatialResourceTest.difference(rpc, c), what + ": a cached read is RPC's");
                }
                tables++;
            }
            assertEquals(listed.size(), rig.cache().size(), fixture[1] + ": every table kept");
            assertEquals(listed.size(), rig.cache().parses());
            assertEquals(0, rig.reservations.reservedBytes(), "every read's reservation released");
            assertEquals(rig.cache().bytes(), rig.reservations.retainedBytes(), "the cache's bytes are retained");
        }
        assertEquals(12, tables);
    }

    // ------------------------------------------------------------------ invalidation

    @Test
    public void aChangedFileOrAReRunIsANewKeyAndAStatsOnlyKeyCanBeStale() throws Exception {
        Rig rig = new Rig(SCAN_0, 256 * MB, 64 * MB);
        File ida = rig.file(".ida");
        ODESimData before = rig.read(NonSpatialTableId.VALUES, Form.ARROW);
        assertEquals(1, rig.storage.tableReads.get());
        double v = before.extractColumn(1)[0];
        assertEquals(30.0, v, "the fixture's first TOTAL_MT0");

        // the file rewritten (same length) and its modification time moved: a new key, parsed, RPC's new answer
        long mtime = ida.lastModified();
        rewriteFirstValue(ida, "30", "31");
        assertTrue(ida.setLastModified(mtime + 60_000));
        ODESimData changed = rig.read(NonSpatialTableId.VALUES, Form.ARROW);
        assertEquals(2, rig.storage.tableReads.get(), "a changed file is parsed again");
        assertEquals(31.0, changed.extractColumn(1)[0]);
        assertNull(NonSpatialResourceTest.difference(rig.rpc(NonSpatialTableId.VALUES), changed));

        // .functions changed: a new key too (functions are part of the parsed table)
        File functions = rig.file(".functions");
        assertTrue(functions.setLastModified(functions.lastModified() + 60_000));
        rig.read(NonSpatialTableId.VALUES, Form.JSON);
        assertEquals(3, rig.storage.tableReads.get(), "a changed .functions is parsed again");

        // a re-run (a new task id) is a new key, whatever the files
        rig.read(rig.reader, rig.dataset(2), NonSpatialTableId.VALUES, Form.JSON);
        assertEquals(4, rig.storage.tableReads.get(), "a re-run is parsed again");
        rig.read(rig.reader, rig.dataset(2), NonSpatialTableId.VALUES, Form.JSON);
        assertEquals(4, rig.storage.tableReads.get());

        // negative control: a change that keeps the stats (same length, modification time put back) is the same key,
        // as it is the same ETag, so the cache answers the table it holds, and this test's check would catch it
        long kept = ida.lastModified();
        rewriteFirstValue(ida, "31", "32");
        assertTrue(ida.setLastModified(kept));
        ODESimData stale = rig.read(NonSpatialTableId.VALUES, Form.ARROW);
        assertEquals(4, rig.storage.tableReads.get(), "same stats, same key: not parsed");
        assertEquals(31.0, stale.extractColumn(1)[0], "the cached table, not the file's 32");
        assertEquals(32.0, rig.read(rig.uncached, rig.dataset, NonSpatialTableId.VALUES, Form.ARROW).extractColumn(1)[0]);
    }

    /** Replaces the first data row's second value, keeping the file's length. */
    private static void rewriteFirstValue(File ida, String from, String to) throws IOException {
        List<String> lines = new ArrayList<>(Files.readAllLines(ida.toPath()));
        String[] cells = lines.get(1).split(" ");
        assertEquals(from, cells[1]);
        cells[1] = to;
        lines.set(1, String.join(" ", cells));
        long length = ida.length();
        Files.write(ida.toPath(), lines);
        assertEquals(length, ida.length(), "the file keeps its length");
    }

    // ------------------------------------------------------------------ the bound in bytes

    @Test
    public void entriesAreEvictedLeastRecentlyUsedFirstByBytes() throws Exception {
        List<NonSpatialTableId> t = List.of(NonSpatialTableId.MEAN, NonSpatialTableId.MIN, NonSpatialTableId.MAX,
                NonSpatialTableId.STD_DEV, NonSpatialTableId.CLUSTER_COUNTS);
        // weigh the five tables with a cache that keeps them all
        Rig probe = new Rig(BATCH, 256 * MB, 64 * MB);
        long[] weight = new long[t.size()];
        long largest = 0;
        for (int i = 0; i < t.size(); i++) {
            ODESimData d = probe.read(t.get(i), Form.ARROW);
            weight[i] = NonSpatialReader.tableBytes(d.getRowCount(), d.getDataColumnCount());
            largest = Math.max(largest, weight[i]);
        }
        // room for the four largest at most, and each under a quarter
        long[] sorted = weight.clone();
        Arrays.sort(sorted);
        long room = Math.max(4 * largest, sorted[1] + sorted[2] + sorted[3] + sorted[4]);
        long cacheBytes = Math.min(room, weight[0] + weight[1] + weight[2] + weight[3] + weight[4] - 1);
        assertTrue(4 * largest <= cacheBytes, "every table is under a quarter of the cache");

        Rig rig = new Rig(BATCH, 256 * MB, cacheBytes);
        for (int i = 0; i < 4; i++) {
            rig.read(t.get(i), Form.ARROW);
        }
        assertEquals(4, rig.cache().size());
        rig.read(t.get(0), Form.ARROW);                     // MEAN is now the most recently used
        assertEquals(4, rig.storage.tableReads.get());
        rig.read(t.get(4), Form.ARROW);                     // a fifth: something must go
        assertTrue(rig.cache().bytes() <= cacheBytes, "within table-cache-bytes");
        assertTrue(rig.cache().evictions() >= 1);
        assertEquals(rig.cache().bytes(), rig.reservations.retainedBytes(), "evicted entries' bytes given back");
        int reads = rig.storage.tableReads.get();
        rig.read(t.get(0), Form.ARROW);
        assertEquals(reads, rig.storage.tableReads.get(), "the recently used MEAN was kept");
        rig.read(t.get(1), Form.ARROW);
        assertEquals(reads + 1, rig.storage.tableReads.get(), "the least recently used MIN was evicted");
    }

    @Test
    public void aTableOverAQuarterOfTheCacheIsNotKeptAndZeroKeepsNone() throws Exception {
        // every table weighs at least TABLE_OVERHEAD_BYTES (256 KB), over a quarter of 1 MB
        Rig small = new Rig(SCAN_0, 256 * MB, MB);
        small.read(NonSpatialTableId.VALUES, Form.ARROW);
        small.read(NonSpatialTableId.VALUES, Form.ARROW);
        assertEquals(2, small.storage.tableReads.get());
        assertEquals(0, small.cache().size());
        assertEquals(2, small.cache().notKept());
        assertEquals(0, small.reservations.retainedBytes());

        Rig off = new Rig(SCAN_0, 256 * MB, 0);
        off.read(NonSpatialTableId.VALUES, Form.ARROW);
        off.read(NonSpatialTableId.VALUES, Form.JSON);
        assertEquals(2, off.storage.tableReads.get());
        assertEquals(0, off.reservations.retainedBytes());
    }

    // ------------------------------------------------------------------ D-20 accounting

    /**
     * The cache's bytes come out of {@code inflight-bytes}: a budget the cache has nearly filled still answers every
     * read, because reads evict entries; reads and cache together never pass the budget.
     */
    @Test
    public void theCacheIsInsideTheReadBudgetAndGivesWayToReads() throws Exception {
        Rig rig = new Rig(BATCH, 2 * MB, 64 * MB);
        List<NonSpatialTableId> listed = rig.info(rig.dataset).outputs().tables();
        for (int pass = 0; pass < 2; pass++) {
            for (NonSpatialTableId t : listed) {
                try (NonSpatialTableRead read = rig.reader.table(rig.dataset, t, Form.ARROW)) {
                    assertTrue(rig.reservations.reservedBytes() + rig.reservations.retainedBytes() <= 2 * MB,
                            t + ": reads and cache within inflight-bytes");
                    read.toArrow().writeTo(OutputStream.nullOutputStream());
                }
                assertTrue(rig.reservations.retainedBytes() > 0, t + ": the cache keeps what fits");
            }
        }
        long retained = rig.reservations.retainedBytes();
        assertTrue(rig.cache().notKept() > 0, "the budget, not the cache's own bound, limited what was kept");
        // a read needing half the budget while the cache holds most of it: the cache gives way, the read is not refused
        ByteReservations.Reservation big = rig.reservations.open("a large field");
        big.resize(MB);
        assertTrue(rig.reservations.retainedBytes() < retained, "the large read evicted entries rather than being refused");
        assertTrue(rig.reservations.reservedBytes() + rig.reservations.retainedBytes() <= 2 * MB);
        big.close();
        // what was evicted is parsed again, and still RPC's answer
        for (NonSpatialTableId t : listed) {
            assertNull(NonSpatialResourceTest.difference(rig.rpc(t), rig.read(t, Form.JSON)), t.toString());
        }
        assertEquals(rig.cache().bytes(), rig.reservations.retainedBytes());
        assertEquals(0, rig.reservations.reservedBytes());
    }

    /** {@link ByteReservations} alone: retained bytes count against reads; the reclaimer is what lets reads through. */
    @Test
    public void retainedBytesRefuseReadsUnlessReclaimed() {
        ByteReservations budget = new ByteReservations(1_000, Duration.ofMinutes(5), 10);
        assertTrue(budget.retain(800));
        assertFalse(budget.retain(300), "a retain never takes more than is free");
        assertEquals(800, budget.retainedBytes());
        assertEquals(0, budget.reservedBytes(), "retained bytes are not reads' bytes");
        ByteReservations.Reservation read = budget.open("read");
        // negative control: no reclaimer, the read is refused
        assertThrows(ServiceUnavailableException.class, () -> read.resize(300));
        AtomicInteger asked = new AtomicInteger();
        budget.setReclaimer(bytes -> {
            asked.incrementAndGet();
            assertEquals(100, bytes, "asked for what is missing");
            budget.release(bytes);
        });
        read.resize(300);
        assertEquals(1, asked.get());
        assertEquals(300, budget.reservedBytes());
        assertEquals(700, budget.retainedBytes());
        read.close();
        assertEquals(0, budget.reservedBytes());
        budget.release(700);
        assertEquals(0, budget.retainedBytes());
    }

    /**
     * A cache that retains the bytes a reclaim just freed (a concurrent parse being kept) does not get the read refused:
     * the read asks again (review of NS-7, finding 1). Negative control: a reclaimer whose freed bytes are always taken
     * back, with nothing left to give, refuses the read.
     */
    @Test
    public void aReadAsksAgainWhenAConcurrentRetainTakesWhatItFreed() {
        ByteReservations budget = new ByteReservations(1_000, Duration.ofMinutes(5), 10);
        long[] held = {900};
        assertTrue(budget.retain(900));
        AtomicInteger asked = new AtomicInteger();
        budget.setReclaimer(bytes -> {
            long give = Math.min(held[0], Math.max(bytes, 100));
            held[0] -= give;
            budget.release(give);
            if (asked.incrementAndGet() == 1) {
                assertTrue(budget.retain(give), "another worker keeps a table with the freed bytes");
                held[0] += give;
            }
        });
        ByteReservations.Reservation read = budget.open("read");
        read.resize(300);
        assertTrue(asked.get() >= 2, "asked again after the race");
        assertTrue(budget.reservedBytes() + budget.retainedBytes() <= 1_000);
        read.close();

        ByteReservations greedy = new ByteReservations(1_000, Duration.ofMinutes(5), 10);
        assertTrue(greedy.retain(1_000));
        greedy.setReclaimer(bytes -> { });   // frees nothing
        assertThrows(ServiceUnavailableException.class, () -> greedy.open("read").resize(300));
    }

    /**
     * A miss reserves the table's upper bound for its parse (a quarter of the budget for a large file); a hit reserves
     * only what its response holds, the table and its serialization, which is also the size debit it is charged
     * (D20-5).
     */
    @Test
    public void aHitIsChargedItsResponseNotTheParse() throws Exception {
        Rig rig = largeIdaRig(64 * MB, 64 * MB, 200_000);
        rig.reservations.resetPeak();
        ODESimData first = rig.read(NonSpatialTableId.VALUES, Form.ARROW);
        long missPeak = rig.reservations.peakBytes();
        rig.reservations.resetPeak();
        rig.read(NonSpatialTableId.VALUES, Form.ARROW);
        long hitPeak = rig.reservations.peakBytes();
        long held = rig.reader.heldBytes(first.getRowCount(), first.getDataColumnCount(), Form.ARROW);
        assertEquals(64 * MB / 4, missPeak, "the parse reserved its bound, capped at a quarter of the budget");
        assertEquals(held, hitPeak, "the hit reserved the table and its Arrow batch only");
        assertTrue(hitPeak < missPeak / 10, hitPeak + " vs " + missPeak);
    }

    // ------------------------------------------------------------------ single flight

    @Test
    public void concurrentReadsOfOneTableParseOnce() throws Exception {
        Rig rig = new Rig(SCAN_0, 256 * MB, 64 * MB);
        assertEquals(1, concurrentReads(rig, 8, i -> rig.dataset), "one parse for 8 concurrent reads of one table");
        assertEquals(8, concurrentReads(new Rig(SCAN_0, 256 * MB, 64 * MB), 8, null),
                "negative control: 8 concurrent reads of 8 keys (task ids) parse 8 times");
    }

    interface DatasetOf {
        ResolvedDataset of(int i);
    }

    /** {@code n} reads at once while the parse is held; the number of parses. {@code of} null: task id i + 1. */
    private int concurrentReads(Rig rig, int n, DatasetOf of) throws Exception {
        CountDownLatch gate = new CountDownLatch(1);
        rig.storage.parseGate = gate;
        ExecutorService pool = Executors.newFixedThreadPool(n);
        try {
            List<Future<ODESimData>> reads = new ArrayList<>();
            for (int i = 0; i < n; i++) {
                ResolvedDataset d = of == null ? rig.dataset(i + 1) : of.of(i);
                reads.add(pool.submit(() -> rig.read(rig.reader, d, NonSpatialTableId.VALUES, Form.ARROW)));
            }
            // every read has reached the cache: the parses started are all there will be while the gate is shut
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
            int expected = of == null ? n : 1;
            while (rig.storage.tableReads.get() < expected && System.nanoTime() < deadline) {
                Thread.sleep(10);
            }
            Thread.sleep(300);
            gate.countDown();
            ODESimData one = null;
            for (Future<ODESimData> f : reads) {
                ODESimData d = f.get(30, TimeUnit.SECONDS);
                if (one == null) {
                    one = d;
                }
                assertNull(NonSpatialResourceTest.difference(one, d), "every concurrent read answers the same table");
            }
        } finally {
            rig.storage.parseGate = null;
            pool.shutdownNow();
        }
        assertEquals(0, rig.reservations.reservedBytes());
        return rig.storage.tableReads.get();
    }

    /** A parse that fails is not cached: the next read parses again, and fails again. */
    @Test
    public void aFailedParseIsNotCached() throws Exception {
        Rig rig = new Rig(BATCH, 256 * MB, 64 * MB);
        Files.writeString(rig.file("_Avg.ida").toPath(), "t:A\n0.0 not-a-number\n");
        assertThrows(DataAccessException.class, () -> rig.read(NonSpatialTableId.MEAN, Form.ARROW));
        assertThrows(DataAccessException.class, () -> rig.read(NonSpatialTableId.MEAN, Form.JSON));
        assertEquals(2, rig.storage.tableReads.get());
        assertEquals(0, rig.cache().size());
        assertEquals(0, rig.reservations.reservedBytes());
    }

    /** {@link TableCache} alone: a waiter whose loader was refused (a 503 of its own) parses once itself. */
    @Test
    public void aWaiterWhoseLoaderWasRefusedLoadsItself() throws Exception {
        ByteReservations budget = new ByteReservations(64 * MB, Duration.ofMinutes(5), 10);
        TableCache cache = new TableCache(16 * MB, t -> 1_000);
        CountDownLatch loaderIn = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        AtomicInteger loads = new AtomicInteger();
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Future<?> refused = pool.submit(() -> cache.getOrLoad("k", () -> {
                loads.incrementAndGet();
                loaderIn.countDown();
                try {
                    release.await();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
                throw new ServiceUnavailableException("busy", 10, null);
            }, budget));
            assertTrue(loaderIn.await(10, TimeUnit.SECONDS));
            Future<TableCache.Lookup> waiter = pool.submit(() -> cache.getOrLoad("k", () -> {
                loads.incrementAndGet();
                return table(3);
            }, budget));
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
            while (cache.waiting() == 0 && System.nanoTime() < deadline) {
                Thread.sleep(5);
            }
            assertEquals(1, cache.waiting(), "the second caller waits on the first one's parse");
            release.countDown();
            assertThrows(java.util.concurrent.ExecutionException.class, refused::get);
            TableCache.Lookup found = waiter.get(10, TimeUnit.SECONDS);
            assertNotNull(found.data);
            assertTrue(found.parsedHere);
            assertEquals(2, loads.get());
            assertSame(found.data, cache.getOrLoad("k", () -> {
                throw new AssertionError("cached");
            }, budget).data);
        } finally {
            pool.shutdownNow();
        }
    }

    /**
     * {@link TableCache} alone, the interleaving that made {@link #aWaiterWhoseLoaderWasRefusedLoadsItself} flaky (and
     * handed a waiter another caller's {@code 503}): the refused loader is held after its parse settles, before it
     * returns. The waiter, woken by the failure, retries as a loader and must not find the failed parse still in flight.
     */
    @Test
    public void aWaiterRetryingAfterARefusalNeverFindsTheFailedParse() throws Exception {
        ByteReservations budget = new ByteReservations(64 * MB, Duration.ofMinutes(5), 10);
        TableCache cache = new TableCache(16 * MB, t -> 1_000);
        CountDownLatch loaderIn = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        CountDownLatch resume = new CountDownLatch(1);
        AtomicInteger loads = new AtomicInteger();
        AtomicReference<Thread> refusedThread = new AtomicReference<>();
        AtomicBoolean held = new AtomicBoolean();
        cache.afterSettle = () -> {
            if (Thread.currentThread() == refusedThread.get()) {   // only the refused loader's settle is held
                held.set(true);
                try {
                    resume.await(10, TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
        };
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Future<?> refused = pool.submit(() -> cache.getOrLoad("k", () -> {
                loads.incrementAndGet();
                refusedThread.set(Thread.currentThread());
                loaderIn.countDown();
                try {
                    release.await();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
                throw new ServiceUnavailableException("busy", 10, null);
            }, budget));
            assertTrue(loaderIn.await(10, TimeUnit.SECONDS));
            Future<TableCache.Lookup> waiter = pool.submit(() -> cache.getOrLoad("k", () -> {
                loads.incrementAndGet();
                return table(3);
            }, budget));
            awaitWaiting(cache, 1);
            release.countDown();
            // the refused loader is still held in its settle: the waiter's retry must not wait on its failed parse
            TableCache.Lookup found = waiter.get(10, TimeUnit.SECONDS);
            assertTrue(held.get(), "the refused loader was held after settling");
            assertNotNull(found.data);
            assertTrue(found.parsedHere);
            assertEquals(2, loads.get());
            resume.countDown();
            assertThrows(java.util.concurrent.ExecutionException.class, () -> refused.get(10, TimeUnit.SECONDS));
        } finally {
            resume.countDown();
            pool.shutdownNow();
        }
    }

    /**
     * {@link TableCache} alone: a parse is kept before it leaves the in-flight map, so a caller arriving once it has left
     * (the loader held before returning) finds the table cached and does not start a second parse.
     */
    @Test
    public void aCallerArrivingAsAParseSettlesFindsItKept() throws Exception {
        ByteReservations budget = new ByteReservations(64 * MB, Duration.ofMinutes(5), 10);
        TableCache cache = new TableCache(16 * MB, t -> 1_000);
        CountDownLatch settled = new CountDownLatch(1);
        CountDownLatch resume = new CountDownLatch(1);
        AtomicBoolean held = new AtomicBoolean();
        cache.afterSettle = () -> {
            if (held.compareAndSet(false, true)) {
                settled.countDown();
                try {
                    resume.await(10, TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
        };
        ExecutorService pool = Executors.newSingleThreadExecutor();
        try {
            Future<TableCache.Lookup> loader = pool.submit(() -> cache.getOrLoad("k", () -> table(3), budget));
            assertTrue(settled.await(10, TimeUnit.SECONDS));
            TableCache.Lookup late = cache.getOrLoad("k", () -> {
                throw new AssertionError("a second parse of a kept table");
            }, budget);
            assertFalse(late.parsedHere);
            assertEquals(1, cache.parses());
            resume.countDown();
            assertSame(loader.get(10, TimeUnit.SECONDS).data, late.data);
        } finally {
            resume.countDown();
            pool.shutdownNow();
        }
    }

    private static void awaitWaiting(TableCache cache, long n) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (cache.waiting() < n && System.nanoTime() < deadline) {
            Thread.sleep(5);
        }
        assertEquals(n, cache.waiting(), "callers waiting on another caller's parse");
    }

    static RowColumnResultSet table(int rows) {
        RowColumnResultSet d = new RowColumnResultSet(new String[]{"t"});
        for (int r = 0; r < rows; r++) {
            d.addRow(new double[]{r});
        }
        return d;
    }

    // ------------------------------------------------------------------ the micro-measurement

    /**
     * The re-read, cached against parsed, on the largest committed ODE fixture (the batch's {@code std-dev} table,
     * 46 KB) and on a synthetic IDA file of the soak's shape (tens of MB on disk, a run that keeps only its last rows,
     * like the 173 MB result whose re-reads were 21× RPC's). Read to a usable Arrow body. Printed; the only timing
     * asserted is that the large file's cached p50 is under its parse's.
     */
    @Test
    public void microMeasurementOfTheReRead() throws Exception {
        Rig fixture = new Rig(BATCH, 256 * MB, 64 * MB);
        long[] small = measure(fixture, NonSpatialTableId.STD_DEV, 20);
        Rig large = largeIdaRig(256 * MB, 64 * MB, 400_000);
        long[] big = measure(large, NonSpatialTableId.VALUES, 10);
        System.out.printf("table cache micro-measurement (p50 of a usable Arrow body, µs):%n"
                        + "  %-48s parse %8d  cached %6d  (%.0fx)%n  %-48s parse %8d  cached %6d  (%.0fx)%n",
                "batch std-dev, 46 KB (largest committed ODE fixture)", small[0], small[1], (double) small[0] / small[1],
                String.format("synthetic IDA, %d MB, keep-most 600 rows", large.file(".ida").length() / MB), big[0], big[1],
                (double) big[0] / big[1]);
        assertTrue(big[1] < big[0], "the cached re-read of the large file is faster than its parse");
    }

    /** p50 in µs of {@code reps} uncached reads and of {@code reps} cached re-reads (after one priming read). */
    private static long[] measure(Rig rig, NonSpatialTableId table, int reps) throws Exception {
        long[] parsed = new long[reps];
        long[] cached = new long[reps];
        for (int i = 0; i < reps; i++) {
            parsed[i] = timeRead(rig, rig.uncached, table);
        }
        timeRead(rig, rig.reader, table);
        int reads = rig.storage.tableReads.get();
        for (int i = 0; i < reps; i++) {
            cached[i] = timeRead(rig, rig.reader, table);
        }
        assertEquals(reads, rig.storage.tableReads.get(), "the cached reads did not parse");
        Arrays.sort(parsed);
        Arrays.sort(cached);
        return new long[]{parsed[reps / 2], Math.max(1, cached[reps / 2])};
    }

    private static long timeRead(Rig rig, NonSpatialReader r, NonSpatialTableId table) throws Exception {
        long t0 = System.nanoTime();
        try (NonSpatialTableRead read = r.table(rig.dataset, table, Form.ARROW)) {
            read.toArrow().writeTo(OutputStream.nullOutputStream());
        }
        return (System.nanoTime() - t0) / 1_000;
    }

    /**
     * The scan fixture's job 0 with its {@code .ida} grown to {@code rows} rows and a log keeping the last 600 (as the
     * soak's 173 MB result keeps 605 of its rows).
     */
    private Rig largeIdaRig(long inflight, long tableCacheBytes, int rows) throws Exception {
        Rig rig = new Rig(SCAN_0, inflight, tableCacheBytes);
        File ida = rig.file(".ida");
        List<String> lines = Files.readAllLines(ida.toPath());
        try (BufferedWriter w = Files.newBufferedWriter(ida.toPath(), StandardCharsets.UTF_8)) {
            w.write(lines.get(0));
            w.newLine();
            String rest = lines.get(1).substring(lines.get(1).indexOf(' '));
            for (int r = 0; r < rows; r++) {
                w.write(Double.toString(r * 1.00009999999987E-4));
                w.write(rest);
                w.newLine();
            }
        }
        File log = rig.file(".log");
        Files.writeString(log.toPath(), Files.readString(log.toPath()).stripTrailing() + "\nKeepMost 600\n");
        return rig;
    }
}
