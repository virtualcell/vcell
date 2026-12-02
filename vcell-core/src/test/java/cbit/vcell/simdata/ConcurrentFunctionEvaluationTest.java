package cbit.vcell.simdata;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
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
import org.vcell.util.document.User;

/**
 * Functions of one dataset evaluated at the same time, as the data service and the /api/v2 data area evaluate them
 * (the field-values design's step 4 review): two functions using one variable at different argument positions
 * ({@code fA = RanC_cyt - RanC_nuc}, {@code fB = 2 * RanC_nuc}), a function of a function ({@code fC = fA + 1}), and
 * the function list read beside them ({@code getFunctions}, {@code getDataIdentifiers}). Before the fix, evaluation
 * numbered the dataset's shared identifiers, and about 15 % of such reads returned another function's values, 7 %
 * failed with an index out of bounds; the function lists were rebuilt unlocked, and "dependencies for function ... not
 * found" appeared. Every read must equal the function computed from the stored blocks, and none may fail.
 */
@Tag("Fast")
public class ConcurrentFunctionEvaluationTest {

    private static final File SIMDATA = new File("src/test/resources/simdata");
    private static final VCSimulationDataIdentifier ID = new VCSimulationDataIdentifier(
            new VCSimulationIdentifier(new KeyValue("1771409053"), User.tempUser), 0);
    private static final double[] TIMES = {0.0, 0.5, 1.0};

    private static AnnotatedFunction function(String name, String expression) throws Exception {
        return new AnnotatedFunction(name, new Expression(expression), null, null, VariableType.VOLUME, FunctionCategory.OUTPUTFUNCTION);
    }

    @Test
    public void concurrentFunctionsSharingAVariableEachGetTheirOwnValues() throws Exception {
        OutputContext context = new OutputContext(new AnnotatedFunction[]{
                function("fA", "RanC_cyt - RanC_nuc"), function("fB", "2 * RanC_nuc"), function("fC", "fA + 1")});
        // the data service's controller: block caching on, as the RPC path runs
        DataSetControllerImpl dsc = new DataSetControllerImpl(new Cachetable(Cachetable.minute, 50_000_000L), SIMDATA, SIMDATA);

        Map<String, double[]> expected = new ConcurrentHashMap<>();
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

        String[] names = {"fA", "fB", "fC"};
        AtomicInteger reads = new AtomicInteger(), wrong = new AtomicInteger(), errors = new AtomicInteger();
        List<String> firstProblems = java.util.Collections.synchronizedList(new ArrayList<>());
        ExecutorService pool = Executors.newFixedThreadPool(16);
        try {
            List<Future<?>> tasks = new ArrayList<>();
            for (int thread = 0; thread < 16; thread++) {
                final int th = thread;
                tasks.add(pool.submit(() -> {
                    for (int n = 0; n < 250; n++) {
                        int k = th + n;
                        try {
                            if (k % 7 == 0) {
                                // the function lists, read beside the evaluations
                                dsc.getFunctions(context, ID);
                                dsc.getDataIdentifiers(context, ID);
                            }
                            String name = names[k % 3];
                            double t = TIMES[k % TIMES.length];
                            double[] got = dsc.getSimDataBlock(context, ID, name, t).getData();
                            reads.incrementAndGet();
                            double[] want = expected.get(name + "@" + t);
                            for (int i = 0; i < want.length; i++) {
                                if (Math.abs(got[i] - want[i]) > 1e-12 * Math.max(1, Math.abs(want[i]))) {
                                    wrong.incrementAndGet();
                                    if (firstProblems.size() < 5) firstProblems.add("WRONG " + name + "@" + t + " [" + i + "] " + got[i] + " vs " + want[i]);
                                    break;
                                }
                            }
                        } catch (Exception | Error e) {
                            errors.incrementAndGet();
                            if (firstProblems.size() < 5) firstProblems.add("ERR " + e);
                        }
                    }
                    return null;
                }));
            }
            for (Future<?> f : tasks) f.get(300, TimeUnit.SECONDS);
        } finally {
            pool.shutdownNow();
        }
        assertEquals(0, wrong.get(), "wrong values: " + firstProblems);
        assertEquals(0, errors.get(), "errors: " + firstProblems);
        assertTrue(reads.get() == 4_000, "every read completed: " + reads.get());
    }
}
