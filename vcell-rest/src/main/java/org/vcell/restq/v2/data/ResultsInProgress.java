package org.vcell.restq.v2.data;

import io.jhdf.exceptions.HdfException;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.vcell.api.dto.problem.ProblemType;
import org.vcell.restq.v2.problems.ProblemException;
import org.vcell.util.DataAccessException;

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Set;

/**
 * The answer to a read of a running simulation's results file that cannot be parsed <em>yet</em>: {@code 404 no-results}
 * ("still being written, try again shortly") instead of a {@code 500}.
 *
 * <p>A solver writing HDF5 results (the moving boundary solver's {@code .h5}, Chombo's) writes them on a batch node, and
 * the data area reads them over NFS while the run goes on. Until the writer's NFS client has pushed the pages, the server
 * may have later pages of the file but not its first one, so the file exists, has a size, and has no HDF5 signature
 * (seen on dev 2026-12-10: {@code No valid HDF5 signature found} 15 and 30 s after the run's first data event, a valid
 * superblock 2 min later). The file is not written for concurrent readers (no SWMR), so even with a signature a read
 * mid-run can meet metadata the writer has not finished. RPC throws the same {@code DataAccessException} for it and the
 * desktop shows its text; over v2 it was an opaque {@code 500 internal-error}.
 *
 * <p>Only a dataset whose run is not done ({@link ResolvedDataset#resultsFinal()} false) is answered so: a run that has
 * ended has closed its file, and an unreadable file then is a fault, still a {@code 500}. Nothing is cached on this
 * path: the readers' caches (Guava's {@code Cache.get(key, loader)}, {@link RetainedCache}, {@link TableCache}) never
 * keep a failed load, and the next request after the file changes is a new read.
 */
final class ResultsInProgress {

    private static final Logger lg = LogManager.getLogger(ResultsInProgress.class);

    /** A storage read on the request's behalf. */
    @FunctionalInterface
    interface Read<T> {
        T call() throws DataAccessException;
    }

    private ResultsInProgress() {
    }

    /**
     * Runs {@code read}, answering {@code no-results} when it failed on a results file of a running {@code dataset} that
     * cannot be parsed yet; any other failure, and any failure of a final dataset, as it was.
     */
    static <T> T guard(ResolvedDataset dataset, Read<T> read) throws DataAccessException {
        try {
            return read.call();
        } catch (ProblemException e) {
            throw e;   // already an answer (a 503, a 404, a 400): never rewritten
        } catch (DataAccessException | RuntimeException e) {
            if (dataset.resultsFinal() || !isPartialResultsFile(e)) {
                throw e;
            }
            lg.info("{}: its results file cannot be read while the run writes it; answering no-results: {}", dataset,
                    e.getMessage());
            throw stillBeingWritten(dataset, e);
        }
    }

    /** The {@code no-results} problem of a running dataset whose results file is not readable yet. */
    static ProblemException stillBeingWritten(ResolvedDataset dataset, Throwable cause) {
        String detail = "The results of simulation " + dataset.simulationKey() + " job " + dataset.jobIndex()
                + " are still being written and cannot be read yet. Try again shortly.";
        return new ProblemException(ProblemType.NO_RESULTS, detail, null, cause);
    }

    /**
     * True when {@code e} is a failure to parse an HDF5 results file: a jhdf {@link HdfException} anywhere in its cause
     * chain (or a {@code BufferUnderflowException}, a read past what the file holds yet), or the text of one where a
     * wrapper kept only the message.
     */
    static boolean isPartialResultsFile(Throwable e) {
        Set<Throwable> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        for (Throwable t = e; t != null && seen.add(t); t = t.getCause()) {
            if (t instanceof HdfException || t instanceof java.nio.BufferUnderflowException) {
                return true;
            }
            String message = t.getMessage();
            if (message != null && message.contains("No valid HDF5 signature found")) {
                return true;
            }
        }
        return false;
    }
}
