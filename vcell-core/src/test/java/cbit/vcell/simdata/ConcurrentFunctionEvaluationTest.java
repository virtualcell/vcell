package cbit.vcell.simdata;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import cbit.vcell.math.VariableType;
import cbit.vcell.parser.Expression;
import cbit.vcell.solver.AnnotatedFunction;
import cbit.vcell.solver.AnnotatedFunction.FunctionCategory;
import cbit.vcell.solver.VCSimulationDataIdentifier;
import cbit.vcell.solver.VCSimulationIdentifier;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.TSJobResultsNoStats;
import org.vcell.util.document.TimeSeriesJobSpec;
import org.vcell.util.document.User;
import org.vcell.util.document.VCDataJobID;

/**
 * Functions of one dataset evaluated at the same time, as the data service and the /api/v2 data area evaluate them
 * (the field-values design's step 4 reviews). Every concurrent result must equal the one computed alone, and none may
 * fail:
 * <ul>
 *   <li>two functions using one variable at different argument positions ({@code fA = RanC_cyt - RanC_nuc},
 *       {@code fB = 2 * RanC_nuc}) and a function of a function ({@code fC = fA + 1}), beside the function list being
 *       read. Evaluation numbered the dataset's shared identifiers, and about 15 % of reads returned another function's
 *       values; the lists were rebuilt unlocked and functions went missing;</li>
 *   <li>two output contexts defining {@code fA} differently, beside {@code getDataIdentifiers} with no context. A
 *       function was looked up in one context and simplified after another context had rebuilt the function list;</li>
 *   <li>the time-series path ({@code getTimeSeriesValues} of functions), which numbers the identifiers once and
 *       evaluates for the whole series;</li>
 *   <li>membrane functions of a volume variable's {@code _INSIDE} and {@code _OUTSIDE} values.</li>
 * </ul>
 * {@link ConcurrentFunctionEvaluationControlsTest} runs the first two with the old behaviour switched back on and must
 * see wrong values: the negative controls.
 */
@Tag("Fast")
public class ConcurrentFunctionEvaluationTest {

    static final File SIMDATA = new File("src/test/resources/simdata");
    static final VCSimulationDataIdentifier ID = new VCSimulationDataIdentifier(
            new VCSimulationIdentifier(new KeyValue("1771409053"), User.tempUser), 0);
    static final double[] TIMES = {0.0, 0.5, 1.0};
    static final String MEMBRANE = "subdomain0_subdomain1_membrane";

    static AnnotatedFunction function(String name, String expression, VariableType type) throws Exception {
        return new AnnotatedFunction(name, new Expression(expression), null, null, type, FunctionCategory.OUTPUTFUNCTION);
    }

    static DataSetControllerImpl controller() throws Exception {
        // the data service's controller: block caching on, as the RPC path runs
        return new DataSetControllerImpl(new Cachetable(Cachetable.minute, 50_000_000L), SIMDATA, SIMDATA);
    }

    /** What concurrent reads found: how many, how many wrong, how many failed, and the first few problems. */
    static final class Outcome {
        final AtomicInteger reads = new AtomicInteger();
        final AtomicInteger wrong = new AtomicInteger();
        final AtomicInteger errors = new AtomicInteger();
        final List<String> problems = Collections.synchronizedList(new ArrayList<>());

        void problem(String p) {
            if (problems.size() < 5) problems.add(p);
        }

        boolean clean() {
            return wrong.get() == 0 && errors.get() == 0;
        }

        @Override
        public String toString() {
            return reads + " reads, " + wrong + " wrong, " + errors + " failed: " + problems;
        }
    }

    /** One read of thread {@code thread}'s {@code n}th turn: returns false when its result is wrong. */
    @FunctionalInterface
    interface Read {
        String run(int thread, int n) throws Exception;   // null when right, else what was wrong
    }

    static Outcome concurrently(int threads, int perThread, Read read) throws Exception {
        Outcome outcome = new Outcome();
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        try {
            List<Future<?>> tasks = new ArrayList<>();
            for (int t = 0; t < threads; t++) {
                final int th = t;
                tasks.add(pool.submit(() -> {
                    for (int n = 0; n < perThread; n++) {
                        try {
                            String problem = read.run(th, n);
                            outcome.reads.incrementAndGet();
                            if (problem != null) {
                                outcome.wrong.incrementAndGet();
                                outcome.problem("WRONG " + problem);
                            }
                        } catch (Exception | Error e) {
                            outcome.errors.incrementAndGet();
                            outcome.problem("ERR " + e);
                        }
                    }
                    return null;
                }));
            }
            for (Future<?> f : tasks) f.get(300, TimeUnit.SECONDS);
        } finally {
            pool.shutdownNow();
        }
        return outcome;
    }

    /** Null when {@code got} equals {@code want} bit for bit (NaN equal to NaN), else where it differs. */
    static String compare(String what, double[] got, double[] want) {
        if (got.length != want.length) return what + ": " + got.length + " values, not " + want.length;
        for (int i = 0; i < want.length; i++) {
            if (Double.compare(got[i], want[i]) != 0) return what + " [" + i + "] " + got[i] + " vs " + want[i];
        }
        return null;
    }

    // ------------------------------------------------------------------ one context: shared variables, nested functions

    static OutputContext sharedVariableContext() throws Exception {
        return new OutputContext(new AnnotatedFunction[]{
                function("fA", "RanC_cyt - RanC_nuc", VariableType.VOLUME), function("fB", "2 * RanC_nuc", VariableType.VOLUME),
                function("fC", "fA + 1", VariableType.VOLUME)});
    }

    /** fA, fB and fC from the stored blocks, by (name@time). */
    static Map<String, double[]> sharedVariableExpectations(DataSetControllerImpl dsc, OutputContext context) throws Exception {
        Map<String, double[]> expected = new HashMap<>();
        for (double t : TIMES) {
            double[] cyt = dsc.getSimDataBlock(context, ID, "RanC_cyt", t).getData();
            double[] nuc = dsc.getSimDataBlock(context, ID, "RanC_nuc", t).getData();
            double[] a = new double[cyt.length], b = new double[cyt.length], c = new double[cyt.length];
            for (int i = 0; i < cyt.length; i++) {
                a[i] = cyt[i] - nuc[i];
                b[i] = 2 * nuc[i];
                c[i] = a[i] + 1;
            }
            expected.put("fA@" + t, a);
            expected.put("fB@" + t, b);
            expected.put("fC@" + t, c);
        }
        return expected;
    }

    /** Values equal within 1e-12 (fC's flattened form may round differently from a + 1). */
    static String close(String what, double[] got, double[] want) {
        if (got.length != want.length) return what + ": " + got.length + " values";
        for (int i = 0; i < want.length; i++) {
            if (Math.abs(got[i] - want[i]) > 1e-12 * Math.max(1, Math.abs(want[i]))) return what + " [" + i + "] " + got[i] + " vs " + want[i];
        }
        return null;
    }

    static Outcome sharedVariableReads(DataSetControllerImpl dsc) throws Exception {
        OutputContext context = sharedVariableContext();
        Map<String, double[]> expected = sharedVariableExpectations(dsc, context);
        String[] names = {"fA", "fB", "fC"};
        return concurrently(16, 250, (th, n) -> {
            int k = th + n;
            if (k % 7 == 0) {
                dsc.getFunctions(context, ID);   // the function lists, read beside the evaluations
                dsc.getDataIdentifiers(context, ID);
            }
            String name = names[k % 3];
            double t = TIMES[k % TIMES.length];
            return close(name + "@" + t, dsc.getSimDataBlock(context, ID, name, t).getData(), expected.get(name + "@" + t));
        });
    }

    @Test
    public void concurrentFunctionsSharingAVariableEachGetTheirOwnValues() throws Exception {
        Outcome outcome = sharedVariableReads(controller());
        assertTrue(outcome.clean(), outcome.toString());
        assertEquals(4_000, outcome.reads.get());
    }

    // ------------------------------------------------------------------ two contexts, one name

    static OutputContext contextA() throws Exception {
        return new OutputContext(new AnnotatedFunction[]{
                function("fA", "RanC_cyt", VariableType.VOLUME), function("fC", "fA + 1", VariableType.VOLUME)});
    }

    static OutputContext contextB() throws Exception {
        return new OutputContext(new AnnotatedFunction[]{
                function("fA", "3 * RanC_nuc", VariableType.VOLUME), function("fC", "fA + 1", VariableType.VOLUME)});
    }

    static Outcome twoContextReads(DataSetControllerImpl dsc, int perThread) throws Exception {
        OutputContext a = contextA(), b = contextB();
        Map<String, double[]> expected = new HashMap<>();
        for (double t : TIMES) {
            double[] cyt = dsc.getSimDataBlock(a, ID, "RanC_cyt", t).getData();
            double[] nuc = dsc.getSimDataBlock(a, ID, "RanC_nuc", t).getData();
            double[] ca = new double[cyt.length], cb = new double[cyt.length];
            for (int i = 0; i < cyt.length; i++) {
                ca[i] = cyt[i] + 1;
                cb[i] = 3 * nuc[i] + 1;
            }
            expected.put("A@" + t, ca);
            expected.put("B@" + t, cb);
        }
        return concurrently(16, perThread, (th, n) -> {
            int k = th + n;
            if (k % 5 == 0) {
                dsc.getDataIdentifiers(null, ID);   // rebuilds the function list with no output functions at all
            }
            boolean useA = (k % 2) == 0;
            double t = TIMES[k % TIMES.length];
            double[] got = dsc.getSimDataBlock(useA ? a : b, ID, "fC", t).getData();
            return close((useA ? "A" : "B") + " fC@" + t, got, expected.get((useA ? "A@" : "B@") + t));
        });
    }

    @Test
    public void eachOutputContextGetsItsOwnDefinitionOfAFunction() throws Exception {
        Outcome outcome = twoContextReads(controller(), 250);
        assertTrue(outcome.clean(), outcome.toString());
        assertEquals(4_000, outcome.reads.get());
    }

    // ------------------------------------------------------------------ the time-series path

    @Test
    public void concurrentTimeSeriesOfFunctionsEachGetTheirOwnValues() throws Exception {
        DataSetControllerImpl dsc = controller();
        OutputContext context = sharedVariableContext();
        int[] indices = {0, 17, 2_000, 5_100, 10_200};
        String[] names = {"fA", "fB", "fC"};
        Map<String, double[][]> expected = new HashMap<>();
        for (String name : names) {
            expected.put(name, timeSeries(dsc, context, name, indices));
        }
        Outcome outcome = concurrently(16, 30, (th, n) -> {
            String name = names[(th + n) % 3];
            double[][] got = timeSeries(dsc, context, name, indices);
            for (int row = 0; row < got.length; row++) {
                String problem = compare(name + " row " + row, got[row], expected.get(name)[row]);
                if (problem != null) return problem;
            }
            return null;
        });
        assertTrue(outcome.clean(), outcome.toString());
    }

    static double[][] timeSeries(DataSetControllerImpl dsc, OutputContext context, String name, int[] indices) throws Exception {
        TimeSeriesJobSpec spec = new TimeSeriesJobSpec(new String[]{name}, new int[][]{indices}, null, TIMES[0], 1,
                TIMES[TIMES.length - 1], new VCDataJobID(1, User.tempUser, false));
        TSJobResultsNoStats results = (TSJobResultsNoStats) dsc.getTimeSeriesValues(context, ID, spec);
        return results.getTimesAndValuesForVariable(name);
    }

    // ------------------------------------------------------------------ membrane functions of inside/outside values

    /**
     * Inside/outside expressions under concurrency give the values computed alone. A correctness check, not a detector:
     * with the shared bindings switched back on it did not fail in 16,000 reads (an evaluation over this fixture's 236
     * membrane elements leaves too short a window); the shared-variable and time-series tests are the ones that catch.
     */
    @Test
    public void concurrentMembraneFunctionsOfInsideAndOutsideValuesEachGetTheirOwnValues() throws Exception {
        DataSetControllerImpl dsc = controller();
        OutputContext context = new OutputContext(new AnnotatedFunction[]{
                function("jump", "C_cyt_INSIDE - C_cyt_OUTSIDE", VariableType.MEMBRANE),
                function("out2", "2 * C_cyt_OUTSIDE", VariableType.MEMBRANE)});
        String[] names = {"jump", "out2"};
        Map<String, double[]> expected = new HashMap<>();
        for (String name : names) {
            for (double t : TIMES) {
                expected.put(name + "@" + t, dsc.getSimDataBlock(context, ID, name, t).getData().clone());
            }
        }
        assertTrue(expected.get("jump@0.5").length > 0, "the fixture has membrane elements");
        Outcome outcome = concurrently(16, 200, (th, n) -> {
            int k = th + n;
            String name = names[k % 2];
            double t = TIMES[k % TIMES.length];
            return compare(name + "@" + t, dsc.getSimDataBlock(context, ID, name, t).getData(), expected.get(name + "@" + t));
        });
        assertTrue(outcome.clean(), outcome.toString());
    }
}
