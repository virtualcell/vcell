package cbit.vcell.simdata;

import java.util.concurrent.atomic.AtomicLong;

/**
 * Test only: measures the most memory function evaluation holds at once in its value arrays, on any thread. Each
 * evaluation ({@code DataSetControllerImpl.evaluateFunction}) is a frame holding the arguments' blocks it read and its
 * result; nested evaluations (a function argument evaluated while its caller holds its own arrays) add up on their
 * thread. The /api/v2 field reader's tests compare the peak with the memory a read reserved (field-values design §4.3,
 * build step 7's review). Off in every real run: a disabled probe costs one volatile read per evaluation.
 */
public final class FunctionEvaluationProbe {

    private static volatile boolean enabled;
    private static volatile long generation;
    private static final AtomicLong peak = new AtomicLong();
    /** Per thread: {generation, bytes held}. */
    private static final ThreadLocal<long[]> live = ThreadLocal.withInitial(() -> new long[2]);

    private FunctionEvaluationProbe() {
    }

    /** Starts measuring from nothing. */
    public static synchronized void start() {
        generation++;
        peak.set(0);
        enabled = true;
    }

    /** Stops measuring; the most bytes any thread held in evaluation arrays at once since {@link #start}. */
    public static synchronized long stop() {
        enabled = false;
        return peak.get();
    }

    /** The bytes one evaluation holds, released when it ends. */
    static final class Frame implements AutoCloseable {
        private long held;

        void hold(long bytes) {
            if (!enabled) {
                return;
            }
            long[] l = live.get();
            if (l[0] != generation) {
                l[0] = generation;
                l[1] = 0;
            }
            l[1] += bytes;
            held += bytes;
            peak.accumulateAndGet(l[1], Math::max);
        }

        @Override
        public void close() {
            if (held != 0) {
                live.get()[1] -= held;
                held = 0;
            }
        }
    }
}
