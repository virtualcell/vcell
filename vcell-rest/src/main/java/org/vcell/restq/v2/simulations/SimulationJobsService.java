package org.vcell.restq.v2.simulations;

import cbit.vcell.modeldb.DatabaseServerImpl;
import cbit.vcell.server.SimulationJobQuery;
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

    /** One page of jobs; who may see which jobs is decided by the caller of this method, through the query's owner. */
    public SimulationJobQuery.Page query(SimulationJobQuery query) throws DataAccessException {
        return databaseServerImpl.querySimulationJobs(query);
    }
}
