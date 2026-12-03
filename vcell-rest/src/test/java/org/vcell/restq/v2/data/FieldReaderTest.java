package org.vcell.restq.v2.data;

import org.junit.jupiter.api.parallel.ResourceLock;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.ObjectOutputStream;
import java.io.OutputStream;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardOpenOption;
import java.time.Duration;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Stream;

import cbit.vcell.simdata.Cachetable;
import cbit.vcell.simdata.DataServerImpl;
import cbit.vcell.simdata.DataSetControllerImpl;
import cbit.vcell.simdata.OutputContext;
import cbit.vcell.simdata.SimDataBlock;
import cbit.vcell.solver.AnnotatedFunction;
import cbit.vcell.solver.VCSimulationDataIdentifier;
import cbit.vcell.solvers.CartesianMesh;
import org.apache.arrow.vector.Float8Vector;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.vcell.api.dto.data.DatasetInfo;
import org.vcell.api.dto.data.DatasetVariable;
import org.vcell.api.dto.data.FieldValues;
import org.vcell.api.dto.data.ResultsFormat;
import org.vcell.api.dto.data.VariableKind;
import org.vcell.api.dto.problem.FieldError;
import org.vcell.api.dto.problem.ProblemType;
import org.vcell.api.mapping.arrow.ArrowStream;
import org.vcell.api.mapping.data.DatasetInfoMapper;
import org.vcell.api.mapping.data.FieldValuesMapper;
import org.vcell.restq.v2.arrow.BulkRepresentations.Form;
import org.vcell.restq.v2.problems.ProblemException;
import org.vcell.restq.v2.problems.ServiceUnavailableException;
import org.vcell.util.DataAccessException;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.User;

/**
 * {@link FieldReader}, the data store's field reads (docs/api-v2-field-values-mesh-design.md §4.3, §5, build step 4), on
 * the repository's result fixtures over a real {@link SimulationStorage}, compared with what RPC
 * ({@link DataServerImpl}, the data service's path) answers for the same files: byte reservations (heap and off-heap,
 * {@code 503} when spent, {@code 413} when they could never fit, released however a response ends, the write deadline);
 * the field cache (hits, single flight, eviction by weight, the quarter rule); versions per saved time (a live run
 * does not change an earlier time's, a rewrite does); Chombo's sentinel read from storage even after RPC has cached the
 * block; FM-5's masking; limits checked before reading; and concurrent reads against RPC on the one cached mesh,
 * which nothing may change. Each rule has a negative control showing its check can fail.
 */
@Tag("Fast")
@ResourceLock("arrowAllocator")
public class FieldReaderTest {

    static final User OWNER = new User("schaff", new KeyValue("17"));
    static final OutputContext NONE = new OutputContext(new AnnotatedFunction[0]);

    private static final Path CORE = Paths.get("../vcell-core/src/test/resources");
    private static final Path CLIENT = Paths.get("../vcell-client/src/test/resources/org/vcell/client/viz");

    static final String[] FV_2D = {CORE.resolve("simdata/temp").toString(), "1771409053"};               // 101x101
    static final String[] FV_3D_MEMBRANE = {CORE.resolve("simdata/MembraneFrap3D").toString(), "956955326"};
    static final String[] CHOMBO = {CORE.resolve("org/vcell/vis/chombo").toString(), "104116603"};
    static final String[] MOVING_BOUNDARY = {CLIENT.resolve("mb").toString(), "1737498523"};
    static final String[] FV_3D_PARTICLES = {CLIENT.resolve("fv").toString(), "1000"};          // no membranes

    static final long BIG = 1L << 30;

    /** The membrane of {@link #FV_2D} ({@code .subdomains}). */
    static final String MEMBRANE_2D = "subdomain0_subdomain1_membrane";

    @TempDir
    Path root;

    private final List<Rig> rigs = new ArrayList<>();

    @AfterEach
    public void closeRigs() {
        rigs.forEach(Rig::close);
    }

    // ------------------------------------------------------------------ the rig

    /** A fixture installed under {@code root/<name>/primary/schaff}, read by a field reader and by RPC. */
    final class Rig {
        final File userDir;
        final String simKey;
        final Cachetable cachetable = new Cachetable(20 * Cachetable.minute, 10_000_000L);
        final SimulationStorage simulationStorage;
        volatile DatasetStorage storage;
        final DataStorageWorkers workers;
        final ByteReservations reservations;
        final FieldReader reader;
        final ResolvedDataset dataset;
        final DataSetControllerImpl rpcController;
        final DataServerImpl rpc;
        final AtomicInteger infoReads = new AtomicInteger();

        Rig(String[] fixture, long inflight, long cacheBytes, long maxValues, long jsonMax, int batch, Duration timeout,
            Duration writeTimeout) throws Exception {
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
            simulationStorage = new SimulationStorage(primary.toFile(), secondary.toFile(), cachetable);
            storage = simulationStorage;
            workers = new DataStorageWorkers(8, 2, timeout, 30);
            reservations = new ByteReservations(inflight, writeTimeout, SimulationDataStore.FIELD_RETRY_AFTER_SECONDS);
            reader = new FieldReader(() -> storage, () -> workers, reservations, this::info, maxValues, jsonMax, cacheBytes, batch);
            dataset = new ResolvedDataset(new KeyValue(simKey), 0, new KeyValue(simKey), OWNER, 1, true);
            // the data service's controller over the same Cachetable, block caching on, as a pod sharing it could have
            rpcController = new DataSetControllerImpl(cachetable, primary.toFile(), secondary.toFile());
            rpc = new DataServerImpl(rpcController, null);
            rigs.add(this);
        }

        DatasetInfo info(ResolvedDataset d) throws DataAccessException {
            infoReads.incrementAndGet();
            VCSimulationDataIdentifier id = d.dataIdentifier();
            String version = d.resultsVersion(storage.fingerprint(id));
            DatasetStorage.StoredMetadata m = storage.read(id);
            return DatasetInfoMapper.toDto(d.simulationKey().toString(), d.jobIndex(), d.dataSimulationKey().toString(),
                    version, d.resultsFinal(), m.format, m.times, m.identifiers, m.functions, m.particles,
                    m.nfsimMolecularConfigurations);
        }

        DatasetInfo info() throws DataAccessException {
            return info(dataset);
        }

        VCSimulationDataIdentifier id() {
            return dataset.dataIdentifier();
        }

        FieldRead read(String variable, int timeIndex, String subdomain, Form form) throws DataAccessException {
            return reader.read(dataset, variable, timeIndex, subdomain, form);
        }

        SimDataBlock rpcBlock(String variable, double time) throws DataAccessException {
            return rpc.getSimDataBlock(NONE, OWNER, id(), variable, time);
        }

        /** The block as stored, through a controller of its own (no cache shared with anything). */
        double[] stored(String variable, double time) throws Exception {
            DataSetControllerImpl own = new DataSetControllerImpl(new Cachetable(Cachetable.minute, 1_000_000L),
                    userDir.getParentFile(), userDir.getParentFile(), false);
            return own.getVCData(id()).getSimDataBlock(NONE, variable, time).getData().clone();
        }

        /** Adds a stored function to the results ({@code .functions} line format), as a solver would have written it. */
        void addFunction(String line) throws IOException {
            Files.writeString(file(".functions").toPath(), line + "\n", StandardOpenOption.APPEND);
        }

        File file(String suffix) {
            return new File(userDir, "SimID_" + simKey + "_0_" + suffix);
        }

        void close() {
            workers.close();
        }
    }

    private Rig rig(String[] fixture) throws Exception {
        return new Rig(fixture, BIG, 64L << 20, 1L << 24, 100_000, ArrowStream.DEFAULT_BATCH_VALUES, Duration.ofSeconds(30),
                Duration.ofMinutes(5));
    }

    private static List<DatasetVariable> fieldVariables(DatasetInfo info, boolean functions) {
        return info.variables().stream()
                .filter(v -> FieldValuesMapper.FIELD_KINDS.contains(v.kind()) && v.function() == functions).toList();
    }

    private static DatasetVariable volumeVariableWithDomain(DatasetInfo info) {
        return fieldVariables(info, false).stream()
                .filter(v -> v.kind() == VariableKind.VOLUME && v.domain() != null).findFirst().orElseThrow();
    }

    /** The heap a whole-mesh read of {@code n} values holds: the array, its mask and the mask built while reading. */
    static long heap(long n) {
        return 8 * n + 2 * (n / 8 + 8);
    }

    private static double[] values(FieldRead read) {
        double[] out = new double[read.size()];
        for (int i = 0; i < out.length; i++) out[i] = read.value(i);
        return out;
    }

    /** Writes the Arrow form and reads it back through {@link ArrowStream#read} (which checks the row count). */
    private static double[] viaArrow(FieldRead read, BitSet missingOut) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        read.toArrow().writeTo(out);
        List<Double> values = new ArrayList<>();
        ArrowStream.read(new ByteArrayInputStream(out.toByteArray()), batch -> {
            Float8Vector v = (Float8Vector) batch.getVector(FieldValuesMapper.VALUE_COLUMN);
            for (int i = 0; i < batch.getRowCount(); i++) {
                if (v.isNull(i)) missingOut.set(values.size());
                values.add(v.isNull(i) ? Double.NaN : v.get(i));
            }
        });
        return values.stream().mapToDouble(Double::doubleValue).toArray();
    }

    /**
     * The FM-5 check: every value outside the domain is missing, every other value is RPC's bit for bit, and RPC holds
     * 0.0 outside the domain of a state variable. Null when it holds, else the first failure.
     */
    static String masking(double[] values, BitSet missing, double[] rpc, BitSet outside, boolean stateVariable) {
        if (values.length != rpc.length) return "length " + values.length + " vs " + rpc.length;
        for (int i = 0; i < values.length; i++) {
            if (outside.get(i) != missing.get(i)) return "element " + i + ": outside " + outside.get(i) + ", missing " + missing.get(i);
            if (outside.get(i)) {
                if (stateVariable && rpc[i] != 0.0) return "element " + i + ": RPC holds " + rpc[i] + " outside the domain";
            } else if (Double.doubleToRawLongBits(values[i]) != Double.doubleToRawLongBits(rpc[i])) {
                return "element " + i + ": " + values[i] + " vs RPC " + rpc[i];
            }
        }
        return null;
    }

    // ------------------------------------------------------------------ FM-5 masking, values

    @Test
    public void storedVariablesAreRpcsValuesInsideTheirDomainAndMissingOutside() throws Exception {
        int totalMasked = 0;
        for (String[] fixture : List.of(FV_2D, FV_3D_MEMBRANE)) {
            Rig r = rig(fixture);
            DatasetInfo info = r.info();
            CartesianMesh mesh = r.storage.mesh(r.id());
            int masked = 0;
            for (DatasetVariable v : fieldVariables(info, false)) {
                for (int ti : List.of(0, info.times().size() - 1)) {
                    double time = info.times().get(ti);
                    try (FieldRead read = r.read(v.name(), ti, null, Form.ARROW)) {
                        BitSet outside = FieldValuesMapper.outsideDomain(mesh, v.kind(), v.domain());
                        double[] rpc = r.rpcBlock(v.name(), time).getData();
                        String failure = masking(values(read), read.missing(), rpc, outside, true);
                        assertNull(failure, fixture[1] + " " + v.name() + " at " + ti + ": " + failure);
                        BitSet arrowMissing = new BitSet();
                        double[] arrow = viaArrow(read, arrowMissing);
                        assertEquals(read.missing(), arrowMissing, "missing is the validity bitmap");
                        assertNull(masking(arrow, arrowMissing, rpc, outside, true));
                        masked += outside.cardinality();
                    }
                }
            }
            totalMasked += masked;
        }
        assertTrue(totalMasked > 0, "some values are outside their domain (the masking is not vacuous)");
    }

    /** Negative control: the FM-5 check rejects RPC's own unmasked values, which hold 0.0 outside the domain. */
    @Test
    public void unmaskedValuesFailTheMaskingCheck() throws Exception {
        Rig r = rig(FV_2D);
        DatasetInfo info = r.info();
        DatasetVariable v = volumeVariableWithDomain(info);
        double[] rpc = r.rpcBlock(v.name(), info.times().get(0)).getData();
        BitSet outside = FieldValuesMapper.outsideDomain(r.storage.mesh(r.id()), v.kind(), v.domain());
        assertTrue(outside.cardinality() > 0);
        assertNotNull(masking(rpc, new BitSet(), rpc, outside, true), "no missing values: the check must fail");
    }

    @Test
    public void storedFunctionsMatchRpcInsideTheirDomain() throws Exception {
        Rig r = rig(FV_2D);
        DatasetInfo info = r.info();
        CartesianMesh mesh = r.storage.mesh(r.id());
        List<DatasetVariable> functions = fieldVariables(info, true);
        assertFalse(functions.isEmpty(), "the fixture stores functions");
        for (DatasetVariable f : functions) {
            int last = info.times().size() - 1;
            try (FieldRead read = r.read(f.name(), last, null, Form.JSON)) {
                BitSet outside = FieldValuesMapper.outsideDomain(mesh, f.kind(), f.domain());
                double[] rpc = r.rpcBlock(f.name(), info.times().get(last)).getData();
                assertNull(masking(values(read), read.missing(), rpc, outside, false), f.name());
                FieldValues dto = read.toDto();
                for (int i = 0; i < dto.values().size(); i++) {
                    assertEquals(outside.get(i), dto.values().get(i) == null, "JSON null exactly where missing");
                }
            }
        }
    }

    @Test
    public void aSubdomainHasItsElementsInOrderAndItsErrorsAreValidationFailures() throws Exception {
        Rig r = rig(FV_2D);
        DatasetInfo info = r.info();
        DatasetVariable v = volumeVariableWithDomain(info);
        CartesianMesh mesh = r.storage.mesh(r.id());
        double[] whole;
        try (FieldRead all = r.read(v.name(), 0, null, Form.ARROW)) {
            whole = values(all);
        }
        try (FieldRead sub = r.read(v.name(), 0, v.domain(), Form.ARROW)) {
            int[] elements = FieldValuesMapper.elementsOf(mesh, v.kind(), v.domain());
            assertArrayEquals(FieldValuesMapper.select(whole, elements), values(sub));
            assertEquals(0, sub.missing().cardinality(), "inside its own domain nothing is missing");
            assertEquals(v.domain(), sub.subdomain());
        }
        String m = cbit.vcell.solvers.CartesianMeshFactory.subdomainInfo(mesh).getMembraneSubdomainInfos()[0].getName();
        assertValidation(FieldValuesMapper.WRONG_DOMAIN, "subdomain", () -> r.read(v.name(), 0, m, Form.ARROW));
        assertValidation(FieldValuesMapper.UNKNOWN_NAME, "subdomain", () -> r.read(v.name(), 0, "no-such", Form.ARROW));
        assertEquals(0, r.reservations.reservedBytes(), "refused reads hold nothing");
    }

    @Test
    public void unknownVariablesAndTimesAreValidationFailuresWithoutReadingABlock() throws Exception {
        Rig r = rig(FV_2D);
        r.storage = new NoBlockReads(r.simulationStorage);
        assertValidation(FieldValuesMapper.UNKNOWN_NAME, "variable", () -> r.read("no_such_variable", 0, null, Form.ARROW));
        String v = volumeVariableWithDomain(r.info()).name();
        assertValidation(FieldError.OUT_OF_RANGE, "timeIndex", () -> r.read(v, 99, null, Form.ARROW));
        assertValidation(FieldError.OUT_OF_RANGE, "timeIndex", () -> r.read(v, -1, null, Form.ARROW));
        assertEquals(0, r.reader.storageReads());
    }

    interface Call {
        Object run() throws Exception;
    }

    private static void assertValidation(String code, String field, Call call) {
        ProblemException e = assertThrows(ProblemException.class, call::run);
        assertEquals(ProblemType.VALIDATION_FAILED, e.type());
        assertEquals(code, e.errors().get(0).code());
        assertEquals(field, e.errors().get(0).field());
    }

    // ------------------------------------------------------------------ limits before the read

    @Test
    public void aFieldOverTheLimitIsTooLargeBeforeItIsRead() throws Exception {
        Rig r = new Rig(FV_2D, BIG, 64L << 20, 10_000, 100_000, 1 << 20, Duration.ofSeconds(30), Duration.ofMinutes(5));
        r.storage = new NoBlockReads(r.simulationStorage);
        String v = volumeVariableWithDomain(r.info()).name();   // 10,201 values
        ProblemException e = assertThrows(ProblemException.class, () -> r.read(v, 0, null, Form.ARROW));
        assertEquals(ProblemType.TOO_LARGE, e.type());
        assertEquals(0, r.reader.storageReads());
        assertEquals(0, r.reservations.reservedBytes());
    }

    @Test
    public void aJsonFormOverItsCapIsTooLargeBeforeItIsReadAndArrowIsNot() throws Exception {
        Rig r = new Rig(FV_2D, BIG, 64L << 20, 1L << 24, 10_000, 1 << 20, Duration.ofSeconds(30), Duration.ofMinutes(5));
        String v = volumeVariableWithDomain(r.info()).name();
        DatasetStorage real = r.storage;
        r.storage = new NoBlockReads(r.simulationStorage);
        ProblemException e = assertThrows(ProblemException.class, () -> r.read(v, 0, null, Form.JSON));
        assertEquals(ProblemType.TOO_LARGE, e.type());
        assertTrue(e.detail().contains(ArrowStream.MEDIA_TYPE), "names the Arrow media type");
        r.storage = real;
        try (FieldRead read = r.read(v, 0, null, Form.ARROW)) {
            assertEquals(10_201, read.size());
        }
    }

    // ------------------------------------------------------------------ reservations

    /** The rounded off-heap batch is what Arrow really allocates: measured while the stream is written. */
    @Test
    public void anArrowReadReservesTheHeapArrayAndTheOffHeapBatch() throws Exception {
        Rig r = rig(FV_2D);
        String v = volumeVariableWithDomain(r.info()).name();
        FieldRead read = r.read(v, 0, null, Form.ARROW);
        int n = read.size();
        long offHeap = FieldReader.arrowBatchBytes(n, ArrowStream.DEFAULT_BATCH_VALUES);
        assertEquals(heap(n) + offHeap, read.reservedBytes(), "heap array and mask, plus the off-heap batch");
        assertEquals(read.reservedBytes(), r.reservations.reservedBytes());

        AtomicLong peak = new AtomicLong();
        long before = ArrowStream.allocatedBytes();
        OutputStream sampling = new OutputStream() {
            @Override
            public void write(int b) {
                peak.accumulateAndGet(ArrowStream.allocatedBytes() - before, Math::max);
            }

            @Override
            public void write(byte[] b, int off, int len) {
                peak.accumulateAndGet(ArrowStream.allocatedBytes() - before, Math::max);
            }
        };
        read.toArrow().writeTo(sampling);
        assertTrue(peak.get() > 0, "the stream allocated off-heap memory");
        assertTrue(peak.get() <= offHeap, "measured " + peak.get() + " off-heap, reserved " + offHeap);
        // negative control: a count of the batch without Arrow's rounding (or a heap-only one) would be short
        long unrounded = ((n + 7) / 8 + 7) / 8 * 8 + 8L * n;
        assertTrue(peak.get() > unrounded, "Arrow rounds " + unrounded + " up to " + peak.get());
        assertTrue(read.released(), "the stream released the reservation when it ended");
        assertEquals(0, r.reservations.reservedBytes());
    }

    @Test
    public void aJsonReadReservesTheBoxedValuesAndIsReleasedOnClose() throws Exception {
        Rig r = rig(FV_2D);
        String v = volumeVariableWithDomain(r.info()).name();
        FieldRead read = r.read(v, 0, null, Form.JSON);
        int n = read.size();
        assertEquals(heap(n) + FieldReader.JSON_BYTES_PER_VALUE * n, read.reservedBytes());
        assertEquals(n, read.toDto().values().size());
        read.close();
        read.close();   // idempotent
        assertEquals(0, r.reservations.reservedBytes());
    }

    @Test
    public void noReservationFreeIs503AtOnceAndFreeAgainWhenTheFirstEnds() throws Exception {
        long one = heap(10_201) + FieldReader.arrowBatchBytes(10_201, ArrowStream.DEFAULT_BATCH_VALUES);
        Rig r = new Rig(FV_2D, one + one / 2, 64L << 20, 1L << 24, 100_000, ArrowStream.DEFAULT_BATCH_VALUES,
                Duration.ofSeconds(30), Duration.ofMinutes(5));
        DatasetInfo info = r.info();
        String v = volumeVariableWithDomain(info).name();
        FieldRead first = r.read(v, 0, null, Form.ARROW);
        assertEquals(one, first.reservedBytes());
        int reads = r.reader.storageReads();
        ServiceUnavailableException e = assertTimeoutPreemptively(Duration.ofSeconds(2),
                () -> assertThrows(ServiceUnavailableException.class, () -> r.read(v, 1, null, Form.ARROW)));
        assertEquals(SimulationDataStore.FIELD_RETRY_AFTER_SECONDS, e.retryAfterSeconds());
        assertEquals(reads, r.reader.storageReads(), "refused before anything was read");
        assertEquals(one, r.reservations.reservedBytes(), "the refused read holds nothing");
        first.close();
        try (FieldRead second = r.read(v, 1, null, Form.ARROW)) {
            assertEquals(one, second.reservedBytes());
        }
    }

    /** The stored volume function with the most arguments, and the bytes its evaluation holds besides its result. */
    private static DatasetVariable widestVolumeFunction(Rig r, DatasetInfo info) throws Exception {
        CartesianMesh mesh = r.storage.mesh(r.id());
        return fieldVariables(info, true).stream().filter(x -> x.kind() == VariableKind.VOLUME)
                .max(java.util.Comparator.comparingInt(x -> FieldReader.argumentSizes(info, x, mesh, 10_201).length))
                .orElseThrow();
    }

    /** A function holds one block per argument while it is evaluated, then what a stored variable does. */
    @Test
    public void aFunctionReservesABlockPerArgumentWhileItIsEvaluated() throws Exception {
        long one = heap(10_201) + FieldReader.arrowBatchBytes(10_201, ArrowStream.DEFAULT_BATCH_VALUES);
        Rig probe = rig(FV_2D);
        DatasetInfo probeInfo = probe.info();
        DatasetVariable widest = widestVolumeFunction(probe, probeInfo);
        long[] arguments = FieldReader.argumentSizes(probeInfo, widest, probe.storage.mesh(probe.id()), 10_201);
        assertTrue(arguments.length >= 2, widest.name() + " = " + widest.expression() + ": a function of several arguments");
        long extra = FieldReader.evaluationBytes(arguments);
        assertEquals(8L * 10_201 * arguments.length, extra, "each argument a volume block");
        // another response holds one field; what is left fits a stored field but not a function's arguments too
        Rig r = new Rig(FV_2D, 2 * one + extra - 1, 64L << 20, 1L << 24, 100_000, ArrowStream.DEFAULT_BATCH_VALUES,
                Duration.ofSeconds(30), Duration.ofMinutes(5));
        DatasetInfo info = r.info();
        DatasetVariable f = widest;
        String stored = volumeVariableWithDomain(info).name();
        try (FieldRead held = r.read(stored, 1, null, Form.ARROW)) {
            assertThrows(ServiceUnavailableException.class, () -> r.read(f.name(), 0, null, Form.ARROW));
            try (FieldRead same = r.read(stored, 0, null, Form.ARROW)) {
                assertEquals(one, same.reservedBytes(), "control: a stored variable of the same size fits");
            }
        }
        // alone, a function that could never get its arguments' share is 413, not a 503 a retry cannot cure
        Rig tight = new Rig(FV_2D, one + extra - 1, 64L << 20, 1L << 24, 100_000, ArrowStream.DEFAULT_BATCH_VALUES,
                Duration.ofSeconds(30), Duration.ofMinutes(5));
        assertEquals(ProblemType.TOO_LARGE,
                assertThrows(ProblemException.class, () -> tight.read(f.name(), 0, null, Form.ARROW)).type());
        Rig roomy = new Rig(FV_2D, one + extra, 64L << 20, 1L << 24, 100_000, ArrowStream.DEFAULT_BATCH_VALUES,
                Duration.ofSeconds(30), Duration.ofMinutes(5));
        try (FieldRead function = roomy.read(f.name(), 0, null, Form.ARROW)) {
            assertEquals(one, function.reservedBytes(), "after the evaluation it holds what a stored variable does");
        }
    }

    /**
     * The blocks a function's evaluation really reads (counted inside the data service's own evaluation, one array per
     * nested {@code getSimDataBlock}) are exactly the argument sizes the reservation counts, for every stored function
     * of the fixtures, and for a membrane function of a volume variable's inside and outside values.
     */
    @Test
    public void theReservedArgumentsAreTheBlocksTheEvaluationReads() throws Exception {
        int functions = 0;
        int multiArgument = 0;
        for (String[] fixture : List.of(FV_2D, FV_3D_MEMBRANE)) {
            Rig r = rig(fixture);
            String volume = null;
            if (fixture == FV_2D) {
                volume = volumeVariableWithDomain(r.info()).name();
                r.addFunction(MEMBRANE_2D + "::jump_mem; (" + volume + "_INSIDE - " + volume
                        + "_OUTSIDE); ; Membrane_VariableType; false");
            }
            DatasetInfo info = r.info();
            CartesianMesh mesh = r.storage.mesh(r.id());
            CountingController counting = new CountingController(r.userDir.getParentFile());
            for (DatasetVariable f : fieldVariables(info, true)) {
                long[] reserved = FieldReader.argumentSizes(info, f, mesh, FieldReader.expectedValues(mesh, f.kind()));
                List<Integer> read = counting.argumentArrays(r.id(), f.name(), info.times().get(0));
                long[] sortedReserved = reserved.clone();
                java.util.Arrays.sort(sortedReserved);
                int[] sortedRead = read.stream().mapToInt(Integer::intValue).sorted().toArray();
                String what = f.name() + " = " + f.expression() + ": reserved " + java.util.Arrays.toString(sortedReserved)
                        + ", read " + java.util.Arrays.toString(sortedRead);
                assertEquals(sortedRead.length, sortedReserved.length, "one reserved array per array read: " + what);
                for (int i = 0; i < sortedRead.length; i++) {
                    assertTrue(sortedReserved[i] >= sortedRead[i], "each at least as large: " + what);
                }
                functions++;
                if (reserved.length >= 2) multiArgument++;
            }
            if (volume != null) {
                DatasetVariable jump = FieldValuesMapper.variableOf(info, "jump_mem");
                long[] sizes = FieldReader.argumentSizes(info, jump, mesh, FieldReader.expectedValues(mesh, VariableKind.MEMBRANE));
                long v = mesh.getISize().getXYZ();
                assertArrayEquals(new long[]{v, v}, sizes, "a membrane function of X_INSIDE and X_OUTSIDE holds two volume blocks");
                assertEquals(List.of((int) v, (int) v), counting.argumentArrays(r.id(), "jump_mem", info.times().get(0)),
                        "and evaluation reads exactly those");
            }
        }
        assertTrue(functions > 0 && multiArgument > 0, functions + " functions, " + multiArgument + " of several arguments");
    }

    /** {@code field-max-values} applies to the largest array an evaluation holds: here a volume block for a membrane field. */
    @Test
    public void aMembraneFunctionOfVolumeValuesIsLimitedByItsVolumeArguments() throws Exception {
        Rig probe = rig(FV_2D);
        CartesianMesh mesh = probe.storage.mesh(probe.id());
        int membrane = FieldReader.expectedValues(mesh, VariableKind.MEMBRANE);
        assertTrue(membrane > 0 && membrane < mesh.getISize().getXYZ());
        Rig r = new Rig(FV_2D, BIG, 64L << 20, membrane, 100_000, ArrowStream.DEFAULT_BATCH_VALUES,
                Duration.ofSeconds(30), Duration.ofMinutes(5));
        String volume = volumeVariableWithDomain(r.info()).name();
        r.addFunction(MEMBRANE_2D + "::jump_mem; (" + volume + "_INSIDE - " + volume + "_OUTSIDE); ; Membrane_VariableType; false");
        r.addFunction(MEMBRANE_2D + "::xy_mem; (x + 2.0 * y); ; Membrane_VariableType; false");
        try (FieldRead control = r.read("xy_mem", 0, null, Form.ARROW)) {
            assertEquals(membrane, control.size(), "control: a membrane field of this size, without arguments, is within the limit");
        }
        ProblemException e = assertThrows(ProblemException.class, () -> r.read("jump_mem", 0, null, Form.ARROW));
        assertEquals(ProblemType.TOO_LARGE, e.type(), "its volume arguments are over the limit");
        assertEquals(1, r.reader.storageReads(), "refused before it was evaluated (only the control was read)");
        assertEquals(0, r.reservations.reservedBytes());
    }

    /** The data service's controller, counting the arrays a function's evaluation reads for its arguments. */
    static final class CountingController extends DataSetControllerImpl {
        private final ThreadLocal<Integer> depth = ThreadLocal.withInitial(() -> 0);
        private final ThreadLocal<List<Integer>> nested = ThreadLocal.withInitial(ArrayList::new);

        CountingController(File primary) throws IOException {
            super(new Cachetable(Cachetable.minute, 10_000_000L), primary, primary, false);
        }

        @Override
        public SimDataBlock getSimDataBlock(OutputContext outputContext, org.vcell.util.document.VCDataIdentifier vcdID,
                                            String varName, double time) throws DataAccessException {
            depth.set(depth.get() + 1);
            try {
                SimDataBlock block = super.getSimDataBlock(outputContext, vcdID, varName, time);
                if (depth.get() > 1) nested.get().add(block.getData().length);
                return block;
            } finally {
                depth.set(depth.get() - 1);
            }
        }

        /** The lengths of the arrays read for {@code function}'s arguments while it is evaluated once. */
        List<Integer> argumentArrays(VCSimulationDataIdentifier id, String function, double time) throws DataAccessException {
            nested.get().clear();
            getSimDataBlock(NONE, id, function, time);
            return new ArrayList<>(nested.get());
        }
    }

    @Test
    public void aReadLargerThanTheWholeBudgetIsTooLargeNot503() throws Exception {
        Rig r = new Rig(FV_2D, 50_000, 64L << 20, 1L << 24, 100_000, ArrowStream.DEFAULT_BATCH_VALUES,
                Duration.ofSeconds(30), Duration.ofMinutes(5));
        String v = volumeVariableWithDomain(r.info()).name();
        ProblemException e = assertThrows(ProblemException.class, () -> r.read(v, 0, null, Form.ARROW));
        assertEquals(ProblemType.TOO_LARGE, e.type(), "a retry could never succeed");
        assertEquals(0, r.reader.storageReads());
        assertEquals(0, r.reservations.reservedBytes());
    }

    @Test
    public void aFailedStreamReleasesItsReservation() throws Exception {
        Rig r = rig(FV_2D);
        FieldRead read = r.read(volumeVariableWithDomain(r.info()).name(), 0, null, Form.ARROW);
        OutputStream broken = new OutputStream() {
            @Override
            public void write(int b) throws IOException {
                throw new IOException("client went away");
            }
        };
        assertThrows(IOException.class, () -> read.toArrow().writeTo(broken));
        assertTrue(read.released());
        assertEquals(0, r.reservations.reservedBytes());
    }

    @Test
    public void aReadTheRequestGaveUpOnReleasesItsReservation() throws Exception {
        Rig r = new Rig(FV_2D, BIG, 64L << 20, 1L << 24, 100_000, ArrowStream.DEFAULT_BATCH_VALUES,
                Duration.ofMillis(300), Duration.ofMinutes(5));
        String v = volumeVariableWithDomain(r.info()).name();
        CountDownLatch storageAnswers = new CountDownLatch(1);
        CountDownLatch reading = new CountDownLatch(1);
        CountDownLatch readDone = new CountDownLatch(1);
        DatasetStorage slow = new DelegatingStorage(r.simulationStorage) {
            @Override
            public DatasetStorage.StoredField readField(VCSimulationDataIdentifier id, String variable, double time, boolean function)
                    throws DataAccessException {
                reading.countDown();
                try {
                    storageAnswers.await();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
                try {
                    return super.readField(id, variable, time, function);
                } finally {
                    readDone.countDown();
                }
            }
        };
        r.storage = slow;
        assertThrows(ServiceUnavailableException.class, () -> r.read(v, 0, null, Form.ARROW));
        assertTrue(reading.await(5, TimeUnit.SECONDS));
        assertEquals(0, r.reservations.reservedBytes(), "the request released the stalled read's reservation");
        storageAnswers.countDown();
        assertTrue(readDone.await(5, TimeUnit.SECONDS));
        // the abandoned read finished: what it read is cached (within the cache's budget), so the client's retry is
        // answered without waiting on slow storage again
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(30);
        while ((r.workers.busy() > 0 || r.reader.cachedFields() == 0) && System.nanoTime() < deadline) Thread.sleep(10);
        assertEquals(0, r.workers.busy(), "the abandoned read finished");
        assertEquals(1, r.reader.cachedFields(), "an abandoned read is cached");
        r.storage = new NoBlockReads(r.simulationStorage);
        try (FieldRead again = r.read(v, 0, null, Form.ARROW)) {
            assertTrue(again.fromCache(), "the retry is answered from the cache, without touching the block again");
        }
        assertEquals(0, r.reservations.reservedBytes());
        assertEquals(0, r.reservations.openCount());
    }

    @Test
    public void aBodyNeverWrittenIsReleasedAtTheUnwrittenTimeout() throws Exception {
        Rig r = rig(FV_2D);
        String v = volumeVariableWithDomain(r.info()).name();
        long unwritten = ByteReservations.DEFAULT_UNWRITTEN_TIMEOUT.toNanos();
        FieldRead neverWritten = r.read(v, 0, null, Form.ARROW);
        neverWritten.toArrow();   // the entity is built, but its writer never runs
        FieldRead written = r.read(v, 1, null, Form.ARROW);
        ByteArrayOutputStream partial = new ByteArrayOutputStream();
        // control: a response being written is held until the write deadline, not the unwritten one
        java.util.concurrent.atomic.AtomicReference<FieldRead> inFlight = new java.util.concurrent.atomic.AtomicReference<>(written);
        ArrowStream stream = written.toArrow();
        CountDownLatch firstBatch = new CountDownLatch(1);
        CountDownLatch finish = new CountDownLatch(1);
        Thread writer = new Thread(() -> {
            try {
                stream.writeTo(new OutputStream() {
                    @Override
                    public void write(int b) {
                        partial.write(b);
                    }

                    @Override
                    public void write(byte[] b, int off, int len) {
                        partial.write(b, off, len);
                    }

                    @Override
                    public void flush() {
                        firstBatch.countDown();
                        try {
                            finish.await(10, TimeUnit.SECONDS);
                        } catch (InterruptedException e) {
                            Thread.currentThread().interrupt();
                        }
                    }
                });
            } catch (IOException e) {
                // not expected
            }
        });
        writer.start();
        assertTrue(firstBatch.await(10, TimeUnit.SECONDS));
        assertEquals(1, r.reservations.expireOverdue(System.nanoTime() + unwritten + 1), "only the unwritten one");
        assertTrue(neverWritten.released());
        assertFalse(inFlight.get().released(), "control: the one being written keeps its reservation");
        finish.countDown();
        writer.join(10_000);
        assertTrue(written.released(), "released when its stream ended");
        assertEquals(0, r.reservations.reservedBytes());
    }

    @Test
    public void theJsonFormIsBuiltOnceAndNotAfterItsReservationWasReleased() throws Exception {
        Rig r = rig(FV_2D);
        String v = volumeVariableWithDomain(r.info()).name();
        FieldRead once = r.read(v, 0, null, Form.JSON);
        assertEquals(10_201, once.toDto().values().size());
        assertThrows(IllegalStateException.class, once::toDto, "a second use is refused");
        once.close();

        FieldRead expired = r.read(v, 1, null, Form.JSON);
        assertEquals(1, r.reservations.expireOverdue(System.nanoTime() + ByteReservations.DEFAULT_UNWRITTEN_TIMEOUT.toNanos() + 1));
        ServiceUnavailableException e = assertThrows(ServiceUnavailableException.class, expired::toDto,
                "a JSON body built after its memory was released is refused, like the Arrow form");
        assertEquals(SimulationDataStore.FIELD_RETRY_AFTER_SECONDS, e.retryAfterSeconds());
        assertEquals(0, r.reservations.reservedBytes());
    }

    /**
     * A field-data function: {@code vcField(...)} has only literal arguments, so {@code getSymbols} does not list it, and
     * each distinct call is one resampled mesh-sized array during evaluation, reserved as a volume block. Not evaluated
     * here: no repository fixture has field data its functions could read (field data are resolved through the database
     * and stored as a dataset of their own), so this checks the reservation, not the evaluation.
     */
    @Test
    public void eachFieldDataCallIsReservedAsOneMeshSizedArray() throws Exception {
        Rig r = rig(FV_2D);
        DatasetInfo info = r.info();
        CartesianMesh mesh = r.storage.mesh(r.id());
        String stored = volumeVariableWithDomain(info).name();
        String expression = "vcField('fd1','v',0.0,'Volume') + 2 * vcField('fd1','v',0.0,'Volume') + vcField('fd2','w',0.0,'Volume') + " + stored;
        assertEquals(List.of(stored), List.of(new cbit.vcell.parser.Expression(expression).getSymbols()),
                "getSymbols does not see the field-data calls");
        List<DatasetVariable> variables = new ArrayList<>(info.variables());
        variables.add(new DatasetVariable("withFieldData", "withFieldData", VariableKind.VOLUME, null, true, false, expression, null, null));
        DatasetInfo withField = new DatasetInfo(info.simulationId(), info.jobIndex(), info.dataSimulationId(), info.resultsVersion(),
                info.resultsFinal(), info.format(), info.times(), variables, info.outputs(), info.dimension(), info.origin(),
                info.extent(), info.lengthUnit(), info.meshes());
        long[] sizes = FieldReader.argumentSizes(withField, variables.get(variables.size() - 1), mesh, 10_201);
        assertArrayEquals(new long[]{10_201, 10_201, 10_201}, sizes, "two distinct field-data calls and one stored variable");
    }

    @Test
    public void aSecondWriteOfTheSameStreamIsRefused() throws Exception {
        Rig r = rig(FV_2D);
        FieldRead read = r.read(volumeVariableWithDomain(r.info()).name(), 0, null, Form.ARROW);
        ArrowStream stream = read.toArrow();
        stream.writeTo(new ByteArrayOutputStream());
        ByteArrayOutputStream second = new ByteArrayOutputStream();
        assertThrows(IOException.class, () -> stream.writeTo(second));
        assertEquals(0, second.size(), "nothing written the second time");
        assertThrows(IOException.class, () -> read.toArrow().writeTo(new ByteArrayOutputStream()), "nor by a new stream");
        assertEquals(0, r.reservations.reservedBytes());
    }

    @Test
    public void theWriteDeadlineReleasesTheReservationClosesTheResponseAndStopsTheStream() throws Exception {
        Rig r = new Rig(FV_2D, BIG, 64L << 20, 1L << 24, 100_000, 1_000, Duration.ofSeconds(30), Duration.ofMinutes(5));
        String v = volumeVariableWithDomain(r.info()).name();

        // control: before the deadline the same stream is written whole
        try (FieldRead control = r.read(v, 0, null, Form.ARROW)) {
            assertEquals(10_201, viaArrow(control, new BitSet()).length);
        }

        FieldRead read = r.read(v, 0, null, Form.ARROW);
        AtomicBoolean closed = new AtomicBoolean();
        read.onWriteDeadline(() -> closed.set(true));
        assertEquals(0, r.reservations.expireOverdue(), "not yet");
        assertEquals(1, r.reservations.expireOverdue(System.nanoTime() + Duration.ofMinutes(5).toNanos() + 1));
        assertTrue(closed.get(), "the response's connection is closed");
        assertEquals(0, r.reservations.reservedBytes());
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        assertThrows(IOException.class, () -> read.toArrow().writeTo(out));
        assertThrows(IOException.class, () -> ArrowStream.read(new ByteArrayInputStream(out.toByteArray()), b -> { }),
                "an aborted stream is never read as complete");
    }

    // ------------------------------------------------------------------ the field cache

    @Test
    public void aSecondReadIsACacheHitForVariablesAndFunctions() throws Exception {
        Rig r = rig(FV_2D);
        DatasetInfo info = r.info();
        for (DatasetVariable v : List.of(volumeVariableWithDomain(info), fieldVariables(info, true).get(0))) {
            int before = r.reader.storageReads();
            double[] first;
            try (FieldRead a = r.read(v.name(), 1, null, Form.ARROW)) {
                assertFalse(a.fromCache());
                first = values(a);
            }
            try (FieldRead b = r.read(v.name(), 1, null, Form.JSON)) {
                assertTrue(b.fromCache(), v.name());
                assertArrayEquals(first, values(b));
            }
            assertEquals(before + 1, r.reader.storageReads(), v.name() + " read from storage once");
        }
    }

    @Test
    public void concurrentMissesReadStorageOnce() throws Exception {
        Rig r = rig(FV_2D);
        String v = volumeVariableWithDomain(r.info()).name();
        CountDownLatch release = new CountDownLatch(1);
        AtomicInteger blockReads = new AtomicInteger();
        r.storage = new DelegatingStorage(r.simulationStorage) {
            @Override
            public DatasetStorage.StoredField readField(VCSimulationDataIdentifier id, String variable, double time, boolean function)
                    throws DataAccessException {
                blockReads.incrementAndGet();
                try {
                    release.await(5, TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
                return super.readField(id, variable, time, function);
            }
        };
        ExecutorService pool = Executors.newFixedThreadPool(4);
        try {
            List<Future<double[]>> results = new ArrayList<>();
            for (int i = 0; i < 4; i++) {
                results.add(pool.submit(() -> {
                    try (FieldRead read = r.read(v, 0, null, Form.ARROW)) {
                        return values(read);
                    }
                }));
            }
            Thread.sleep(300);
            release.countDown();
            double[] first = results.get(0).get(10, TimeUnit.SECONDS);
            for (Future<double[]> f : results) assertArrayEquals(first, f.get(10, TimeUnit.SECONDS));
        } finally {
            pool.shutdownNow();
        }
        assertEquals(1, blockReads.get(), "one load for all concurrent misses");
    }

    @Test
    public void theCacheEvictsByWeight() throws Exception {
        long weight = 8L * 10_201 + 10_201 / 8 + 64;
        Rig r = new Rig(FV_2D, BIG, 4 * weight + 100, 1L << 24, 100_000, ArrowStream.DEFAULT_BATCH_VALUES,
                Duration.ofSeconds(30), Duration.ofMinutes(5));
        DatasetInfo info = r.info();
        List<DatasetVariable> volume = fieldVariables(info, false).stream().filter(x -> x.kind() == VariableKind.VOLUME).toList();
        List<String[]> keys = new ArrayList<>();
        for (DatasetVariable v : volume) {
            for (int ti = 0; ti < info.times().size(); ti++) keys.add(new String[]{v.name(), Integer.toString(ti)});
        }
        assertTrue(keys.size() >= 6, "enough distinct fields to overflow the cache");
        for (String[] k : keys) {
            r.read(k[0], Integer.parseInt(k[1]), null, Form.ARROW).close();
        }
        assertEquals(keys.size(), r.reader.storageReads());
        assertTrue(r.reader.cachedBytes() <= 4 * weight + 100, "within the budget: " + r.reader.cachedBytes());
        assertTrue(r.reader.cachedFields() <= 4 && r.reader.cachedFields() >= 1, "fields held: " + r.reader.cachedFields());
        // the first field read was the first evicted
        try (FieldRead again = r.read(keys.get(0)[0], Integer.parseInt(keys.get(0)[1]), null, Form.ARROW)) {
            assertFalse(again.fromCache());
        }
        String[] last = keys.get(keys.size() - 1);
        try (FieldRead recent = r.read(last[0], Integer.parseInt(last[1]), null, Form.ARROW)) {
            assertTrue(recent.fromCache(), "control: the most recent field is still cached");
        }
    }

    @Test
    public void aFieldOverAQuarterOfTheBudgetIsNotCached() throws Exception {
        Rig r = new Rig(FV_2D, BIG, 4 * 8L * 10_201 - 8, 1L << 24, 100_000, ArrowStream.DEFAULT_BATCH_VALUES,
                Duration.ofSeconds(30), Duration.ofMinutes(5));
        String v = volumeVariableWithDomain(r.info()).name();
        r.read(v, 0, null, Form.ARROW).close();
        try (FieldRead again = r.read(v, 0, null, Form.ARROW)) {
            assertFalse(again.fromCache());
        }
        assertEquals(2, r.reader.storageReads());
        assertEquals(0, r.reader.cachedFields());
    }

    // ------------------------------------------------------------------ versions (§5.2, FM-14)

    @Test
    public void theVersionIsStableAndNamesTheRequest() throws Exception {
        Rig r = rig(FV_2D);
        DatasetInfo info = r.info();
        DatasetVariable v = volumeVariableWithDomain(info);
        String version = r.reader.valuesVersion(r.dataset, v.name(), 0, null, Form.ARROW);
        assertTrue(version.matches("[0-9a-f]{16}"));
        assertEquals(version, r.reader.valuesVersion(r.dataset, v.name(), 0, null, Form.ARROW));
        try (FieldRead read = r.read(v.name(), 0, null, Form.ARROW)) {
            assertEquals(version, read.valuesVersion(), "the version a read answers");
        }
        assertNotEquals(version, r.reader.valuesVersion(r.dataset, v.name(), 0, null, Form.JSON));
        assertNotEquals(version, r.reader.valuesVersion(r.dataset, v.name(), 1, null, Form.ARROW));
        assertNotEquals(version, r.reader.valuesVersion(r.dataset, v.name(), 0, v.domain(), Form.ARROW));
        String other = fieldVariables(info, false).stream().filter(x -> !x.name().equals(v.name())).findFirst().orElseThrow().name();
        assertNotEquals(version, r.reader.valuesVersion(r.dataset, other, 0, null, Form.ARROW));
        ResolvedDataset rerun = new ResolvedDataset(r.dataset.simulationKey(), 0, r.dataset.dataSimulationKey(), OWNER, 2, true);
        assertNotEquals(version, r.reader.valuesVersion(rerun, v.name(), 0, null, Form.ARROW), "a new task is new results");
    }

    @Test
    public void theVersionPathReadsNoBlockAndReservesNothing() throws Exception {
        Rig r = rig(FV_2D);
        r.storage = new NoBlockReads(r.simulationStorage);
        String v = volumeVariableWithDomain(r.info()).name();
        assertNotNull(r.reader.valuesVersion(r.dataset, v, 0, null, Form.ARROW));
        assertEquals(0, r.reader.storageReads());
        assertEquals(0, r.reservations.openCount());
    }

    @Test
    public void aLiveRunSavingALaterTimeKeepsEarlierVersionsAndCachedFields() throws Exception {
        Rig r = rig(FV_2D);
        DatasetInfo info = r.info();
        String v = volumeVariableWithDomain(info).name();
        int times = info.times().size();
        String version = r.reader.valuesVersion(r.dataset, v, 0, null, Form.ARROW);
        r.read(v, 0, null, Form.ARROW).close();
        String resultsVersion = info.resultsVersion();

        // the solver saves a later time, into a new zip
        Files.writeString(r.file(".log").toPath(), "  99 SimID_" + r.simKey + "_0_0099.sim SimID_" + r.simKey
                + "_0_01.zip 99.0\n", StandardOpenOption.APPEND);
        DatasetInfo live = r.info();
        assertEquals(times + 1, live.times().size(), "the new time is listed");
        assertNotEquals(resultsVersion, live.resultsVersion(), "control: the dataset's version changed");
        assertEquals(version, r.reader.valuesVersion(r.dataset, v, 0, null, Form.ARROW), "an earlier time's did not");
        try (FieldRead again = r.read(v, 0, null, Form.ARROW)) {
            assertTrue(again.fromCache(), "and its cached field still answers");
        }
    }

    /** §7.3's negative control: a storage change between two reads changes the version, and the old field is not served. */
    @Test
    public void aRewrittenTimeChangesItsVersionAndIsReadAgain() throws Exception {
        Rig r = rig(FV_2D);
        String v = volumeVariableWithDomain(r.info()).name();
        String version;
        try (FieldRead first = r.read(v, 0, null, Form.ARROW)) {
            version = first.valuesVersion();
        }
        File zip = r.file("00.zip");
        assertTrue(zip.setLastModified(zip.lastModified() + 60_000));
        try (FieldRead second = r.read(v, 0, null, Form.ARROW)) {
            assertNotEquals(version, second.valuesVersion());
            assertFalse(second.fromCache());
        }
        assertEquals(2, r.reader.storageReads());
    }

    @Test
    public void aFunctionsVersionFollowsTheFunctionsFileAndAVariablesDoesNot() throws Exception {
        Rig r = rig(FV_2D);
        DatasetInfo info = r.info();
        String v = volumeVariableWithDomain(info).name();
        String f = fieldVariables(info, true).get(0).name();
        String vVersion = r.reader.valuesVersion(r.dataset, v, 0, null, Form.ARROW);
        String fVersion = r.reader.valuesVersion(r.dataset, f, 0, null, Form.ARROW);
        File functions = r.file(".functions");
        assertTrue(functions.setLastModified(functions.lastModified() + 60_000));
        assertEquals(vVersion, r.reader.valuesVersion(r.dataset, v, 0, null, Form.ARROW));
        assertNotEquals(fVersion, r.reader.valuesVersion(r.dataset, f, 0, null, Form.ARROW));
    }

    // ------------------------------------------------------------------ Chombo (FM-8, row 3 (b))

    @Test
    public void chombosSentinelIsMissingEvenAfterRpcCachedTheBlock() throws Exception {
        Rig r = rig(CHOMBO);
        DatasetInfo info = r.info();
        assertEquals(ResultsFormat.CHOMBO, info.format());
        int sentinels = 0;
        for (DatasetVariable v : fieldVariables(info, false)) {
            for (int ti : List.of(0, info.times().size() - 1)) {
                double time = info.times().get(ti);
                double[] stored = r.stored(v.name(), time);
                BitSet sentinel = FieldValuesMapper.chomboSentinel(stored);
                // RPC first: the data service's controller caches the block, with NaN written over the sentinel, in the
                // Cachetable this storage shares
                double[] viaRpc = r.rpcBlock(v.name(), time).getData();
                assertEquals(0, FieldValuesMapper.chomboSentinel(viaRpc).cardinality(),
                        "negative control: RPC's block has lost the sentinel, so masking it would find nothing");
                try (FieldRead read = r.read(v.name(), ti, null, Form.ARROW)) {
                    assertEquals(sentinel, read.missing(), v.name() + " at " + ti);
                    for (int i = 0; i < stored.length; i++) {
                        if (!sentinel.get(i)) {
                            assertEquals(Double.doubleToRawLongBits(stored[i]), Double.doubleToRawLongBits(read.value(i)));
                        } else {
                            assertTrue(Double.isNaN(read.value(i)), "the sentinel itself is never served");
                        }
                    }
                    BitSet arrowMissing = new BitSet();
                    viaArrow(read, arrowMissing);
                    assertEquals(sentinel, arrowMissing, "null in the validity bitmap");
                }
                assertEquals(sentinel, FieldValuesMapper.chomboSentinel(r.stored(v.name(), time)),
                        "reading changed nothing in storage");
                sentinels += sentinel.cardinality();
            }
        }
        assertTrue(sentinels > 0, "the fixture stores its sentinel");
    }

    // ------------------------------------------------------------------ moving boundary (size known only after the read)

    @Test
    public void aMovingBoundaryFieldIsCheckedAndCachedAfterItsRead() throws Exception {
        Rig r = rig(MOVING_BOUNDARY);
        DatasetInfo info = r.info();
        DatasetVariable v = fieldVariables(info, false).get(0);
        double[] rpc = r.rpcBlock(v.name(), info.times().get(0)).getData();
        try (FieldRead read = r.read(v.name(), 0, null, Form.ARROW)) {
            assertArrayEquals(rpc, values(read));
            assertEquals(heap(rpc.length) + FieldReader.arrowBatchBytes(rpc.length, ArrowStream.DEFAULT_BATCH_VALUES),
                    read.reservedBytes());
        }
        try (FieldRead again = r.read(v.name(), 0, null, Form.ARROW)) {
            assertTrue(again.fromCache());
        }
        Rig small = new Rig(MOVING_BOUNDARY, BIG, 64L << 20, rpc.length - 1, 100_000, ArrowStream.DEFAULT_BATCH_VALUES,
                Duration.ofSeconds(30), Duration.ofMinutes(5));
        ProblemException e = assertThrows(ProblemException.class, () -> small.read(v.name(), 0, null, Form.ARROW));
        assertEquals(ProblemType.TOO_LARGE, e.type());
        assertEquals(0, small.reservations.reservedBytes());
    }

    /**
     * Round 9, 5: a field whose size the mesh does not give before the read (Chombo and moving boundary non-volume
     * kinds) is reserved at its upper bound before the block is read, so the in-flight budget refuses it (503) when
     * other reads hold too much of it, instead of reading the whole block first; then shrunk to the size read.
     */
    @Test
    public void aFieldOfUnknownSizeIsReservedAtItsUpperBoundBeforeItIsRead() throws Exception {
        String[] fixture = null;
        DatasetVariable unknown = null;
        int n = -1;
        for (String[] f : List.of(MOVING_BOUNDARY, CHOMBO)) {
            Rig probe = rig(f);
            DatasetInfo info = probe.info();
            CartesianMesh mesh = probe.storage.mesh(probe.id());
            for (DatasetVariable v : fieldVariables(info, false)) {
                if (FieldReader.expectedValues(mesh, v.kind()) < 0) {
                    try (FieldRead read = probe.read(v.name(), 0, null, Form.ARROW)) {
                        fixture = f;
                        unknown = v;
                        n = read.size();
                    }
                    break;
                }
            }
            if (unknown != null) {
                break;
            }
        }
        assertNotNull(unknown, "a fixture has a field of a size not known before the read");
        long actual = heap(n) + FieldReader.arrowBatchBytes(n, ArrowStream.DEFAULT_BATCH_VALUES);
        long maxValues = 64L * n;
        Rig r = new Rig(fixture, BIG, 64L << 20, maxValues, 100_000, ArrowStream.DEFAULT_BATCH_VALUES,
                Duration.ofSeconds(30), Duration.ofMinutes(5));
        // other reads hold all of the budget but room for this field as it turns out to be, not for its upper bound
        ByteReservations.Reservation others = r.reservations.open("other reads");
        others.resize(BIG - actual - 1024);
        String name = unknown.name();
        ServiceUnavailableException e = assertThrows(ServiceUnavailableException.class,
                () -> r.read(name, 0, null, Form.ARROW));
        assertEquals(SimulationDataStore.FIELD_RETRY_AFTER_SECONDS, e.retryAfterSeconds());
        assertEquals(0, r.reader.storageReads(), "refused before the block was read");
        assertEquals(BIG - actual - 1024, r.reservations.reservedBytes(), "the refused read holds nothing");
        others.close();
        try (FieldRead read = r.read(name, 0, null, Form.ARROW)) {
            assertEquals(actual, read.reservedBytes(), "shrunk to the size read");
        }
    }

    /**
     * Review of #2394, 4: at the deployed limits (256 MB in flight, 2^24 values), a read of a field of unknown size
     * reserves at most a quarter of the budget before the read, so it still fits while other reads hold half of it
     * (reserving the whole upper bound, about 155 MB, refused it with 503); then it is resized to the size read.
     */
    @Test
    public void aFieldOfUnknownSizeFitsBesideOtherReadsAtTheDeployedLimits() throws Exception {
        long budget = 256L << 20;
        for (String[] f : List.of(MOVING_BOUNDARY, CHOMBO)) {
            Rig r = new Rig(f, budget, 64L << 20, 1L << 24, 100_000, ArrowStream.DEFAULT_BATCH_VALUES,
                    Duration.ofSeconds(30), Duration.ofMinutes(5));
            CartesianMesh mesh = r.storage.mesh(r.id());
            for (DatasetVariable v : fieldVariables(r.info(), false)) {
                if (FieldReader.expectedValues(mesh, v.kind()) >= 0) {
                    continue;
                }
                ByteReservations.Reservation others = r.reservations.open("other reads");
                others.resize(budget / 2);
                try (FieldRead read = r.read(v.name(), 0, null, Form.ARROW)) {
                    int n = read.size();
                    assertEquals(heap(n) + FieldReader.arrowBatchBytes(n, ArrowStream.DEFAULT_BATCH_VALUES),
                            read.reservedBytes(), "resized to the size read");
                } finally {
                    others.close();
                }
                return;
            }
        }
        throw new AssertionError("no fixture has a field of a size not known before the read");
    }

    // ------------------------------------------------------------------ the kind evaluation produced

    /**
     * A stored function of a kind the mesh has no elements of (a membrane function on a mesh without membranes) is
     * evaluated by storage as RPC evaluates it: over its arguments' kind, or every volume element for a constant, and
     * labelled with that kind ({@code DataSetControllerImpl.evaluateFunction}). Its size is therefore not known before
     * the read: it is reserved at its upper bound, so a budget that cannot take that refuses it (503) before the block is
     * read (sizing it by the declared kind reserved nothing for a volume-sized array); then it is served with the kind
     * evaluation produced, its values RPC's.
     */
    @Test
    public void aFunctionOfAKindTheMeshHasNoElementsOfIsServedWithTheKindItWasEvaluatedAs() throws Exception {
        String function = "K_mem; 2.0; ; Membrane_VariableType; false";
        Rig probe = rig(FV_3D_PARTICLES);
        probe.addFunction(function);
        assertEquals(0, FieldReader.expectedValues(probe.storage.mesh(probe.id()), VariableKind.MEMBRANE),
                "the fixture has no membranes");
        SimDataBlock rpc = probe.rpcBlock("K_mem", probe.info().times().get(0));
        assertEquals(cbit.vcell.math.VariableType.VOLUME, rpc.getVariableType(), "RPC evaluates it over the volume");
        int n = rpc.getData().length;
        long actual = heap(n) + FieldReader.arrowBatchBytes(n, ArrowStream.DEFAULT_BATCH_VALUES);
        try (FieldRead read = probe.read("K_mem", 0, null, Form.ARROW)) {
            assertEquals(VariableKind.VOLUME, read.kind(), "the kind evaluation produced, not the declared one");
            assertArrayEquals(rpc.getData(), values(read));
            assertEquals(new BitSet(), read.missing());
            assertEquals(actual, read.reservedBytes(), "resized to the size read");
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            read.toArrow().writeTo(out);
            assertEquals(VariableKind.VOLUME, FieldValuesMapper.fromArrow(new ByteArrayInputStream(out.toByteArray())).kind(),
                    "the Arrow form's vcell.kind");
        }
        try (FieldRead again = probe.read("K_mem", 0, null, Form.ARROW)) {
            assertTrue(again.fromCache());
            assertEquals(VariableKind.VOLUME, again.kind(), "the cache keeps the kind evaluation produced");
            assertEquals(VariableKind.VOLUME, again.toDto().kind(), "the JSON form's kind");
        }

        Rig r = new Rig(FV_3D_PARTICLES, BIG, 64L << 20, 64L * n, 100_000, ArrowStream.DEFAULT_BATCH_VALUES,
                Duration.ofSeconds(30), Duration.ofMinutes(5));
        r.addFunction(function);
        ByteReservations.Reservation others = r.reservations.open("other reads");
        others.resize(BIG - actual - 1024);
        ServiceUnavailableException e = assertThrows(ServiceUnavailableException.class,
                () -> r.read("K_mem", 0, null, Form.ARROW));
        assertEquals(SimulationDataStore.FIELD_RETRY_AFTER_SECONDS, e.retryAfterSeconds());
        assertEquals(0, r.reader.storageReads(), "refused before the block was read");
        others.close();
        try (FieldRead read = r.read("K_mem", 0, null, Form.ARROW)) {
            assertEquals(VariableKind.VOLUME, read.kind());
            assertEquals(actual, read.reservedBytes());
        }
    }

    // ------------------------------------------------------------------ the shared mesh (row 3 (a))

    private static final String[] MESH_FIELDS = {"size", "meshRegionInfo", "membraneElements", "subdomainInfo"};

    /** The identity of each of the mesh's fields: replaced fields are a mutation other readers can see half-done. */
    private static List<Object> fieldsOf(CartesianMesh mesh) throws Exception {
        List<Object> out = new ArrayList<>();
        for (String name : MESH_FIELDS) {
            Field f = CartesianMesh.class.getDeclaredField(name);
            f.setAccessible(true);
            out.add(f.get(mesh));
        }
        return out;
    }

    private static void assertSameFields(List<Object> expected, List<Object> actual) {
        for (int i = 0; i < expected.size(); i++) {
            assertSame(expected.get(i), actual.get(i), MESH_FIELDS[i] + " was replaced");
        }
    }

    private static void serialize(CartesianMesh mesh) throws IOException {
        try (ObjectOutputStream oos = new ObjectOutputStream(new ByteArrayOutputStream())) {
            oos.writeObject(mesh);   // what RPC does with every getMesh answer: keeps the compressed bytes on the mesh
        }
    }

    @Test
    public void fieldReadsBesideRpcNeverChangeTheSharedMesh() throws Exception {
        Rig r = rig(FV_3D_MEMBRANE);
        DatasetInfo info = r.info();
        CartesianMesh mesh = r.storage.mesh(r.id());
        assertSame(mesh, r.rpc.getMesh(OWNER, r.id()), "v2 and RPC hold the one cached mesh");
        List<Object> before = fieldsOf(mesh);
        assertNotNull(before.get(2), "the fixture has membrane elements");

        List<DatasetVariable> variables = fieldVariables(info, false);
        assertTrue(variables.stream().anyMatch(v -> v.kind() == VariableKind.MEMBRANE));
        List<double[]> expected = new ArrayList<>();
        List<BitSet> expectedMissing = new ArrayList<>();
        for (DatasetVariable v : variables) {
            try (FieldRead read = r.read(v.name(), 0, null, Form.ARROW)) {
                expected.add(values(read));
                expectedMissing.add(read.missing());
            }
        }
        AtomicBoolean stop = new AtomicBoolean();
        ExecutorService pool = Executors.newFixedThreadPool(8);
        List<Future<?>> tasks = new ArrayList<>();
        try {
            for (int t = 0; t < 4; t++) {
                tasks.add(pool.submit(() -> {
                    while (!stop.get()) {
                        serialize(r.rpc.getMesh(OWNER, r.id()));
                    }
                    return null;
                }));
            }
            for (int t = 0; t < 4; t++) {
                tasks.add(pool.submit(() -> {
                    for (int round = 0; round < 20; round++) {
                        r.reader.clearCache();   // mask again from the mesh every time
                        for (int i = 0; i < variables.size(); i++) {
                            try (FieldRead read = r.read(variables.get(i).name(), 0, null, Form.ARROW)) {
                                assertArrayEquals(expected.get(i), values(read));
                                assertEquals(expectedMissing.get(i), read.missing());
                            }
                        }
                    }
                    return null;
                }));
            }
            for (int t = 4; t < tasks.size(); t++) {
                tasks.get(t).get(120, TimeUnit.SECONDS);
            }
        } finally {
            stop.set(true);
            for (Future<?> task : tasks) task.get(30, TimeUnit.SECONDS);
            pool.shutdownNow();
        }
        assertSameFields(before, fieldsOf(mesh));
        assertSame(mesh, r.storage.mesh(r.id()));
    }

    /** Negative control: the identity check sees the mutation that the forbidden getters cause on a serialized mesh. */
    @Test
    public void aGetterThatInflatesASerializedMeshIsCaught() throws Exception {
        Rig r = rig(FV_3D_MEMBRANE);
        CartesianMesh own = new DataSetControllerImpl(new Cachetable(Cachetable.minute, 1_000_000L),
                r.userDir.getParentFile(), r.userDir.getParentFile(), false).getMesh(r.id());
        assertNotSame(own, r.storage.mesh(r.id()));
        List<Object> before = fieldsOf(own);
        serialize(own);
        own.getContourElements();   // its field is always null: inflates, replacing every field
        AssertionError e = assertThrows(AssertionError.class, () -> assertSameFields(before, fieldsOf(own)));
        assertTrue(e.getMessage().contains("was replaced"));
    }

    // ------------------------------------------------------------------ storage stand-ins

    /** Delegates every call to a real storage. */
    static class DelegatingStorage implements DatasetStorage {
        final DatasetStorage real;

        DelegatingStorage(DatasetStorage real) {
            this.real = real;
        }

        @Override
        public boolean onPrimary(VCSimulationDataIdentifier id) {
            return real.onPrimary(id);
        }

        @Override
        public String fingerprint(VCSimulationDataIdentifier id) throws DataAccessException {
            return real.fingerprint(id);
        }

        @Override
        public StoredMetadata read(VCSimulationDataIdentifier id) throws DataAccessException {
            return real.read(id);
        }

        @Override
        public CartesianMesh mesh(VCSimulationDataIdentifier id) throws DataAccessException {
            return real.mesh(id);
        }

        @Override
        public String timeFingerprint(VCSimulationDataIdentifier id, double time, boolean function) throws DataAccessException {
            return real.timeFingerprint(id, time, function);
        }

        @Override
        public DatasetStorage.StoredField readField(VCSimulationDataIdentifier id, String variable, double time, boolean function)
                throws DataAccessException {
            return real.readField(id, variable, time, function);
        }
    }

    /** Fails the test if a block is read: limits and versions must be decided without one. */
    static final class NoBlockReads extends DelegatingStorage {
        NoBlockReads(DatasetStorage real) {
            super(real);
        }

        @Override
        public DatasetStorage.StoredField readField(VCSimulationDataIdentifier id, String variable, double time, boolean function) {
            throw new AssertionError("a block was read: " + variable);
        }
    }
}
