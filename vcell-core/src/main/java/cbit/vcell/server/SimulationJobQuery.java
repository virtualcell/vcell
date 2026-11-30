package cbit.vcell.server;

import java.time.LocalDateTime;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import org.vcell.util.document.KeyValue;

import cbit.vcell.server.SimulationJobStatus.SchedulerStatus;

/**
 * A query over simulation job rows ({@code vc_simulationjob}), read a page at a time in a stable order: newest
 * first by {@code (submitDate, id)}. It serves {@code GET /api/v2/users/me/simulation-jobs} and
 * {@code GET /api/v2/admin/simulation-jobs} (docs/api-v2-run-control-design.md §2.6).
 *
 * <p>Unlike {@link SimpleJobStatusQuerySpec} (the RPC's query, offset-paged by {@code startRow}), a page here starts
 * after a {@link Position}, so rows that change state while a client pages neither skip nor repeat (keyset paging):
 * a job row's {@code submitDate} and {@code id} never change.
 *
 * <p>Dates are local wall-clock times, as the database's {@code DATE} columns hold them. Every filter is optional
 * (null, or an empty state set, means "any"); they are combined with AND.
 *
 * @param ownerKey      only jobs of simulations this user owns; the caller for the own-jobs query
 * @param states        only jobs in one of these states; empty for all
 * @param submittedFrom only jobs submitted at or after this time
 * @param submittedTo   only jobs submitted at or before this time
 * @param simulationKey only jobs of this simulation
 * @param hasData       only jobs that have (true) or have not (false) written results
 * @param site          only jobs of this site ({@code serverID}), compared without case
 * @param computeHost   only jobs on this compute host, compared without case
 * @param taskId        only jobs with this task id
 * @param after         the position of the previous page's last row; null for the first page
 * @param limit         the most rows a page holds, from 1 to {@link #MAX_LIMIT}
 */
public record SimulationJobQuery(
        KeyValue ownerKey,
        Set<SchedulerStatus> states,
        LocalDateTime submittedFrom,
        LocalDateTime submittedTo,
        KeyValue simulationKey,
        Boolean hasData,
        String site,
        String computeHost,
        Integer taskId,
        Position after,
        int limit) {

    public static final int DEFAULT_LIMIT = 100;
    public static final int MAX_LIMIT = 500;

    public SimulationJobQuery {
        states = states == null ? Set.of() : Set.copyOf(states);
        if (limit < 1 || limit > MAX_LIMIT) {
            throw new IllegalArgumentException("limit must be 1.." + MAX_LIMIT + ", was " + limit);
        }
    }

    /** A row's place in the order: its submit date (local wall-clock time, as stored) and its key. */
    public record Position(LocalDateTime submitDate, KeyValue jobKey) {
        public Position {
            Objects.requireNonNull(submitDate, "submitDate");
            Objects.requireNonNull(jobKey, "jobKey");
        }
    }

    /**
     * One job row: where it is in the order, the job with its simulation and document, and the run it belongs to.
     *
     * @param run the run (P5-1a: job 0's run, design §6.1), set by the caller from {@link Page#job0Tasks}; null until
     *            then
     */
    public record Row(Position position, SimpleJobStatus status, Integer run) {
        public Row(Position position, SimpleJobStatus status) {
            this(position, status, null);
        }

        public Row withRun(int run) {
            return new Row(position, status, run);
        }
    }

    /** A stored task of job 0: what decides which run another job's task belongs to. */
    public record Job0Task(int taskID, Date submitDate) {
    }

    /**
     * One page: at most {@code limit} rows, newest first.
     *
     * @param next      the position the next page starts after: the last row <b>read</b> for this page, which may be a
     *                  row left out because it could not be read, so paging always moves past it; null on the last
     *                  page. A page can therefore hold fewer than {@code limit} rows, or none, and still have a next
     *                  page.
     * @param job0Tasks for each simulation on the page, every stored task of its job 0 (any site)
     */
    public record Page(List<Row> rows, Position next, Map<KeyValue, List<Job0Task>> job0Tasks) {
        public Page {
            rows = List.copyOf(rows);
            job0Tasks = job0Tasks == null ? Map.of() : Map.copyOf(job0Tasks);
        }

        public Page(List<Row> rows, Position next) {
            this(rows, next, Map.of());
        }

        /** True when rows follow this page. */
        public boolean hasMore() {
            return next != null;
        }

        /** The same page with these rows (the caller's rows with their runs set). */
        public Page withRows(List<Row> newRows) {
            return new Page(newRows, next, job0Tasks);
        }
    }
}
