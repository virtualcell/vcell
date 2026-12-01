package org.vcell.restq.v2.data;

import java.io.File;
import java.time.Duration;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * The readiness check of simulation storage for pods that serve the data area (docs/api-v2-dataset-metadata-design.md
 * §3.4, DM-23): a {@code stat} of the primary root, on its own thread, answering within {@code vcell.api.data.health-timeout}.
 *
 * <p>A probe blocked on a stalled hard NFS mount cannot be interrupted. While the previous probe is still blocked, a check
 * answers DOWN at once <b>without starting another probe</b>, so a long stall holds exactly one thread, however often the
 * readiness probe runs. Secondary storage is not probed (its stalls affect only old datasets). There is no liveness
 * check of storage: restarting a pod does not unstick NFS.
 *
 * <p>Self-contained until the area switch (#2279 step 2) adds {@code quarkus-smallrye-health}; that step registers
 * {@link #check()} as a {@code @Readiness} check on pods serving the {@code data} area.
 */
public final class StorageReadiness implements AutoCloseable {

    /** The answer of one check. */
    public static final class Result {
        private final boolean up;
        private final String reason;

        private Result(boolean up, String reason) {
            this.up = up;
            this.reason = reason;
        }

        /** DOWN without a probe, such as when the storage root is not configured. */
        public static Result down(String reason) {
            return new Result(false, reason);
        }

        public boolean up() {
            return up;
        }

        /** Why it is DOWN, for the health response and the log (null when UP). */
        public String reason() {
            return reason;
        }

        @Override
        public String toString() {
            return up ? "UP" : "DOWN (" + reason + ")";
        }
    }

    private final Callable<Boolean> probe;
    private final Duration timeout;
    private final ExecutorService prober = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "vcell-data-storage-readiness");
        t.setDaemon(true);
        return t;
    });
    private Future<Boolean> inFlight;

    /** The check of a storage root: it is a directory. */
    public static StorageReadiness ofRoot(File primaryRoot, Duration timeout) {
        return new StorageReadiness(primaryRoot::isDirectory, timeout);
    }

    /**
     * @param probe   answers true when storage is usable; may block for as long as storage does
     * @param timeout the longest a check waits for the probe
     */
    public StorageReadiness(Callable<Boolean> probe, Duration timeout) {
        this.probe = probe;
        this.timeout = timeout;
    }

    /** One readiness check; returns within the timeout. */
    public synchronized Result check() {
        if (inFlight != null && !inFlight.isDone()) {
            return new Result(false, "the previous storage probe has not answered yet");
        }
        inFlight = prober.submit(probe);
        try {
            return inFlight.get(timeout.toMillis(), TimeUnit.MILLISECONDS)
                    ? new Result(true, null)
                    : new Result(false, "the primary simulation storage root is not a readable directory");
        } catch (TimeoutException e) {
            return new Result(false, "primary simulation storage did not answer within " + timeout.toMillis() + " ms");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return new Result(false, "interrupted");
        } catch (ExecutionException e) {
            return new Result(false, "the storage probe failed: " + e.getCause());
        }
    }

    @Override
    public void close() {
        prober.shutdownNow();
    }
}
