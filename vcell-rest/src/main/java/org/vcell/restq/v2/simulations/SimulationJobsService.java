package org.vcell.restq.v2.simulations;

import java.util.ArrayList;
import java.util.List;

import cbit.vcell.modeldb.DatabaseServerImpl;
import cbit.vcell.server.SimulationJobQuery;
import cbit.vcell.server.SimulationJobStatus;
import jakarta.enterprise.context.ApplicationScoped;
import org.vcell.restq.db.AgroalConnectionFactory;
import org.vcell.util.DataAccessException;

/**
 * Simulation job queries for {@code /api/v2} (docs/api-v2-run-control-design.md §2.6), through the server's database
 * layer ({@code DatabaseServerImpl.querySimulationJobs}). It reads the same {@code vc_simulationjob} rows as the RPC
 * method {@code getSimpleJobStatus}, whose handler stays for older desktop clients. Read-only.
 */
@ApplicationScoped
public class SimulationJobsService {

    private final DatabaseServerImpl databaseServerImpl;

    public SimulationJobsService(AgroalConnectionFactory agroalConnectionFactory) throws DataAccessException {
        this.databaseServerImpl = new DatabaseServerImpl(agroalConnectionFactory, agroalConnectionFactory.getKeyFactory());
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
