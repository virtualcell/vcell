package org.vcell.restq.v2.simulations;

import java.util.ArrayList;
import java.util.List;

import cbit.vcell.modeldb.DatabaseServerImpl;
import cbit.vcell.server.SimulationJobQuery;
import cbit.vcell.server.SimulationJobStatus;
import jakarta.enterprise.context.ApplicationScoped;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.vcell.api.dto.problem.FieldError;
import org.vcell.api.dto.problem.ProblemType;
import org.vcell.api.dto.simulations.SimulationJobPage;
import org.vcell.api.mapping.simulations.SimulationJobQueryMapper;
import org.vcell.restq.db.AgroalConnectionFactory;
import org.vcell.restq.v2.CursorCodec;
import org.vcell.restq.v2.problems.ProblemException;
import org.vcell.util.DataAccessException;
import org.vcell.util.document.KeyValue;

/**
 * Simulation job queries for {@code /api/v2} (docs/api-v2-run-control-design.md §2.6), through the server's database
 * layer ({@code DatabaseServerImpl.querySimulationJobs}). It reads the same {@code vc_simulationjob} rows as the RPC
 * method {@code getSimpleJobStatus}, whose handler stays for older desktop clients. Read-only.
 *
 * <p><b>The cursor</b> is the last read row's position ({@link SimulationJobQueryMapper#encodeCursor}), sealed by
 * {@link CursorCodec} (opaque and integrity-protected) and bound to the listing
 * ({@link SimulationJobQueryMapper#cursorContext}: the endpoint, the owner and the filters, not the limit). A forged or
 * altered cursor, or one from another listing, is {@code 400 invalid-cursor}.
 */
@ApplicationScoped
public class SimulationJobsService {

    private static final Logger lg = LogManager.getLogger(SimulationJobsService.class);

    private final DatabaseServerImpl databaseServerImpl;
    private final CursorCodec cursorCodec;

    public SimulationJobsService(AgroalConnectionFactory agroalConnectionFactory, CursorCodec cursorCodec) throws DataAccessException {
        this.databaseServerImpl = new DatabaseServerImpl(agroalConnectionFactory, agroalConnectionFactory.getKeyFactory());
        this.cursorCodec = cursorCodec;
    }

    /**
     * One page of a job listing for the wire.
     *
     * @param owner the caller, for the own-jobs listing; null for the administrators' listing (who may call it is
     *              decided by the caller of this method)
     * @param cursor the cursor as received, or null for the first page
     * @throws ProblemException {@code validation-failed}: the parameters' errors ({@link SimulationJobQueryMapper#validate});
     *                          once they are valid, {@code invalid-cursor} for a cursor this server did not issue for
     *                          this listing
     */
    public SimulationJobPage page(SimulationJobQueryMapper.Parameters parameters, KeyValue owner, String cursor) throws DataAccessException {
        List<FieldError> errors = SimulationJobQueryMapper.validate(parameters);
        if (!errors.isEmpty()) {
            throw new ProblemException(ProblemType.VALIDATION_FAILED, "Some query parameters are not valid.", errors);
        }
        boolean administrators = owner == null;
        String context = SimulationJobQueryMapper.cursorContext(SimulationJobQueryMapper.toDomain(parameters, owner, null), administrators);
        SimulationJobQuery.Position after = null;
        if (cursor != null) {
            try {
                after = SimulationJobQueryMapper.decodeCursor(cursorCodec.open(cursor, context));
            } catch (IllegalArgumentException e) {
                throw new ProblemException(ProblemType.VALIDATION_FAILED, "Some query parameters are not valid.",
                        List.of(SimulationJobQueryMapper.invalidCursor()));
            }
        }
        SimulationJobQuery.Page page = query(SimulationJobQueryMapper.toDomain(parameters, owner, after));
        String nextCursor = null;
        if (page.next() != null) {
            try {
                nextCursor = cursorCodec.seal(SimulationJobQueryMapper.encodeCursor(page.next()), context);
            } catch (IllegalArgumentException e) {
                // a stored submit date no cursor can hold (before 1970, or ±infinity on PostgreSQL): the page is
                // served as the last one rather than failing with 500; older rows are not reachable by paging
                lg.warn("job query page ends at job " + page.next().jobKey() + " whose submit date "
                        + page.next().submitDate() + " cannot be a cursor; nextCursor left null: " + e.getMessage());
                page = new SimulationJobQuery.Page(page.rows(), null, page.job0Tasks());
            }
        }
        return SimulationJobQueryMapper.toDto(page, administrators, nextCursor);
    }

    /**
     * One page of jobs, each with its run set to job 0's run (design P5-1a, through {@link RunTasks#runOfTask}); who
     * may see which jobs is decided by the caller of this method, through the query's owner.
     */
    public SimulationJobQuery.Page query(SimulationJobQuery query) throws DataAccessException {
        SimulationJobQuery.Page page = databaseServerImpl.querySimulationJobs(query);
        List<SimulationJobQuery.Row> rows = new ArrayList<>(page.rows().size());
        for (SimulationJobQuery.Row row : page.rows()) {
            SimulationJobStatus job = row.status().jobStatus;
            rows.add(row.withRun(RunTasks.runOfTask(job.getJobIndex(), job.getTaskID(), job.getSubmitDate(),
                    page.job0Tasks().get(job.getVCSimulationIdentifier().getSimulationKey()))));
        }
        return page.withRows(rows);
    }
}
