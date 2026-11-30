package cbit.vcell.message.server.dispatcher;

import cbit.vcell.field.FieldDataIdentifierSpec;
import cbit.vcell.messaging.db.SimulationRequirements;
import cbit.vcell.modeldb.SimulationRep;
import cbit.vcell.server.SimpleJobStatus;
import cbit.vcell.server.SimpleJobStatusQuerySpec;
import cbit.vcell.server.SimulationJobStatus;
import cbit.vcell.server.SimulationStatus;
import cbit.vcell.server.StateInfo;
import cbit.vcell.server.UpdateSynchronizationException;
import cbit.vcell.solver.Simulation;
import cbit.vcell.solver.SimulationInfo;
import org.vcell.util.DataAccessException;
import org.vcell.util.ObjectNotFoundException;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.SpecialUser;
import org.vcell.util.document.User;
import org.vcell.util.document.VCellServerID;

import java.sql.SQLException;
import java.util.Collection;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * Passes every call to the real {@link SimulationDatabase} and keeps the job rows inserted through it. The run-request
 * processor hands one to the engine's {@code onStartRequest} for a single start, so that when the engine throws it
 * knows whether this start created rows (a run of its own, possibly partial) or none (the run in the table is another
 * process's). The engine is not changed: it sees an ordinary {@link SimulationDatabase}.
 */
class InsertCountingSimulationDatabase implements SimulationDatabase {
	private final SimulationDatabase delegate;
	private final java.util.List<SimulationJobStatus> insertedRows = new java.util.ArrayList<>();

	InsertCountingSimulationDatabase(SimulationDatabase delegate) {
		this.delegate = delegate;
	}

	/** job rows inserted through this object (successfully) */
	int getInserted() {
		return insertedRows.size();
	}

	/** The row inserted for job {@code jobIndex}, or null if none was. */
	SimulationJobStatus getInserted(int jobIndex) {
		for (SimulationJobStatus row : insertedRows) {
			if (row.getJobIndex() == jobIndex) return row;
		}
		return null;
	}

	@Override
	public void insertSimulationJobStatus(SimulationJobStatus simulationJobStatus) throws DataAccessException, SQLException {
		delegate.insertSimulationJobStatus(simulationJobStatus);
		insertedRows.add(simulationJobStatus);
	}

	@Override
	public SimulationJobStatus getLatestSimulationJobStatus(KeyValue simKey, int jobIndex) throws DataAccessException, SQLException {
		return delegate.getLatestSimulationJobStatus(simKey, jobIndex);
	}

	@Override
	public SimulationJobStatus[] getActiveJobs(VCellServerID vcellServerID) throws DataAccessException, SQLException {
		return delegate.getActiveJobs(vcellServerID);
	}

	@Override
	public SimulationJobStatus[] queryJobs(SimpleJobStatusQuerySpec simStatusQuerySpec) throws ObjectNotFoundException, DataAccessException {
		return delegate.queryJobs(simStatusQuerySpec);
	}

	@Override
	public Map<KeyValue, SimulationRequirements> getSimulationRequirements(Collection<KeyValue> simKeys) throws SQLException {
		return delegate.getSimulationRequirements(simKeys);
	}

	@Override
	public void updateSimulationJobStatus(SimulationJobStatus newSimulationJobStatus) throws DataAccessException, UpdateSynchronizationException, SQLException {
		delegate.updateSimulationJobStatus(newSimulationJobStatus);
	}

	@Override
	public void updateSimulationJobStatus(SimulationJobStatus newSimulationJobStatus, StateInfo runningStateInfo) throws DataAccessException, UpdateSynchronizationException, SQLException {
		delegate.updateSimulationJobStatus(newSimulationJobStatus, runningStateInfo);
	}

	@Override
	public KeyValue[] getSimulationKeysFromBiomodel(KeyValue biomodelKey) throws SQLException, DataAccessException {
		return delegate.getSimulationKeysFromBiomodel(biomodelKey);
	}

	@Override
	public Simulation getSimulation(User user, KeyValue simKey) throws DataAccessException {
		return delegate.getSimulation(user, simKey);
	}

	@Override
	public FieldDataIdentifierSpec[] getFieldDataIdentifierSpecs(Simulation sim) throws DataAccessException {
		return delegate.getFieldDataIdentifierSpecs(sim);
	}

	@Override
	public Set<KeyValue> getUnreferencedSimulations() throws SQLException {
		return delegate.getUnreferencedSimulations();
	}

	@Override
	public SpecialUser getUser(String username) throws DataAccessException, SQLException {
		return delegate.getUser(username);
	}

	@Override
	public TreeMap<SpecialUser.SPECIAL_CLAIM, TreeMap<User, String>> getSpecialUsers() throws DataAccessException, SQLException {
		return delegate.getSpecialUsers();
	}

	@Override
	public SimulationInfo getSimulationInfo(User user, KeyValue simKey) throws ObjectNotFoundException, DataAccessException {
		return delegate.getSimulationInfo(user, simKey);
	}

	@Override
	public SimulationRep getSimulationRep(KeyValue simKey) throws DataAccessException, SQLException {
		return delegate.getSimulationRep(simKey);
	}

	@Override
	public SimulationStatus[] getSimulationStatus(KeyValue[] simKeys) throws ObjectNotFoundException, DataAccessException {
		return delegate.getSimulationStatus(simKeys);
	}

	@Override
	public SimulationStatus getSimulationStatus(KeyValue simulationKey) throws ObjectNotFoundException, DataAccessException {
		return delegate.getSimulationStatus(simulationKey);
	}

	@Override
	public SimpleJobStatus[] getSimpleJobStatus(User user, SimpleJobStatusQuerySpec simStatusQuerySpec) throws ObjectNotFoundException, DataAccessException {
		return delegate.getSimpleJobStatus(user, simStatusQuerySpec);
	}
}
