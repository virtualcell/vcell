package cbit.vcell.message.server.dispatcher;

import cbit.rmi.event.WorkerEvent;
import cbit.vcell.message.VCMessageSession;
import cbit.vcell.message.VCMessagingException;
import cbit.vcell.message.messages.StatusMessage;
import cbit.vcell.server.SimulationJobStatus;
import cbit.vcell.server.SimulationJobStatus.SchedulerStatus;
import cbit.vcell.server.UpdateSynchronizationException;
import cbit.vcell.solver.Simulation;
import cbit.vcell.solver.SimulationInfo;
import cbit.vcell.solver.VCSimulationIdentifier;
import cbit.vcell.solver.server.SimulationMessage;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.vcell.util.DataAccessException;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.SpecialUser;
import org.vcell.util.document.User;
import org.vcell.util.document.VCellServerID;

import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;

public class SimulationDispatcherEngine {
    public static final Logger lg = LogManager.getLogger(SimulationDispatcherEngine.class);

    private HashMap<KeyValue, List<SimulationStateMachine>> simStateMachineHash = new HashMap<KeyValue, List<SimulationStateMachine>>();

    /**
     * reset simulation state time stamps in case of transient error in getting running status
     */
    void resetTimeStamps( ) {
        long now = System.currentTimeMillis();
        for (List<SimulationStateMachine> lst : simStateMachineHash.values()) {
            for (SimulationStateMachine ssm: lst) {
                ssm.setSolverProcessTimestamp(now);
            }
        }
    }

    public SimulationDispatcherEngine() {
    }

    public SimulationStateMachine getSimulationStateMachine(KeyValue simulationKey, int jobIndex) {
        List<SimulationStateMachine> stateMachineList = simStateMachineHash.get(simulationKey);
        if (stateMachineList==null){
            stateMachineList = new ArrayList<SimulationStateMachine>();
            simStateMachineHash.put(simulationKey,stateMachineList);
        }
        for (SimulationStateMachine stateMachine : stateMachineList){
            if (stateMachine.getJobIndex() == jobIndex){
                return stateMachine;
            }
        }
        SimulationStateMachine newStateMachine = new SimulationStateMachine(simulationKey, jobIndex);
        stateMachineList.add(newStateMachine);
        return newStateMachine;
    }

    public void onDispatch(Simulation simulation, SimulationJobStatus simJobStatus, SimulationDatabase simulationDatabase, VCMessageSession dispatcherQueueSession) throws VCMessagingException, DataAccessException, SQLException {
        KeyValue simulationKey = simJobStatus.getVCSimulationIdentifier().getSimulationKey();
        SimulationStateMachine simStateMachine = getSimulationStateMachine(simulationKey, simJobStatus.getJobIndex());

        simStateMachine.onDispatch(simulation, simJobStatus, simulationDatabase, dispatcherQueueSession);
    }

    public ArrayList<StatusMessage> onStartRequest(VCSimulationIdentifier vcSimID, User user, int simulationScanCount, SimulationDatabase simulationDatabase, VCMessageSession session, VCMessageSession dispatcherQueueSession) throws VCMessagingException, DataAccessException, SQLException {
        KeyValue simKey = vcSimID.getSimulationKey();

        SpecialUser myUser = simulationDatabase.getUser(user.getName());
        boolean isAdmin = Arrays.asList(myUser.getMySpecials()).contains(SpecialUser.SPECIAL_CLAIM.admins);

        SimulationInfo simulationInfo = null;
        SimulationJobStatus simJobStatus = null;
        ArrayList<StatusMessage> status = new ArrayList<>();
        try {
            simulationInfo = simulationDatabase.getSimulationInfo(user, simKey);
        } catch (DataAccessException ex) {
            if (lg.isWarnEnabled()) lg.warn("Bad simulation " + vcSimID);
            simJobStatus = new SimulationJobStatus(VCellServerID.getSystemServerID(), vcSimID, -1, null,
                    SchedulerStatus.FAILED, 0, SimulationMessage.workerFailure("Failed to dispatch simulation: "+ ex.getMessage()), null, null);
            StatusMessage message = new StatusMessage(simJobStatus, user.getName(), null, null);
            message.sendToClient(session);
            status.add(message);
            return status;
        }
        if (simulationInfo == null) {
            if (lg.isWarnEnabled()) lg.warn("Can't start, simulation [" + vcSimID + "] doesn't exist in database");
            simJobStatus = new SimulationJobStatus(VCellServerID.getSystemServerID(), vcSimID, -1, null,
                    SchedulerStatus.FAILED, 0, SimulationMessage.workerFailure("Can't start, simulation [" + vcSimID + "] doesn't exist"), null, null);
            StatusMessage message = new StatusMessage(simJobStatus, user.getName(), null, null);
            message.sendToClient(session);
            status.add(message);
            return status;
        }

        if (!isAdmin && simulationScanCount > Integer.parseInt(cbit.vcell.resource.PropertyLoader.getRequiredProperty(cbit.vcell.resource.PropertyLoader.maxJobsPerScan))) {
            if (lg.isWarnEnabled()) lg.warn("Too many simulations (" + simulationScanCount + ") for parameter scan." + vcSimID);
            simJobStatus = new SimulationJobStatus(VCellServerID.getSystemServerID(), vcSimID, -1, null,
                    SchedulerStatus.FAILED, 0, SimulationMessage.workerFailure("Too many simulations (" + simulationScanCount + ") for parameter scan."), null, null);
            StatusMessage message = new StatusMessage(simJobStatus, user.getName(), null, null);
            message.sendToClient(session);
            status.add(message);

            return status;
        }

        for (int simulationJobIndex = 0; simulationJobIndex < simulationScanCount; simulationJobIndex++){
            SimulationStateMachine simStateMachine = getSimulationStateMachine(simKey, simulationJobIndex);
            try {
                status.add(simStateMachine.onStartRequest(user, vcSimID, simulationDatabase, session));
            }catch (UpdateSynchronizationException e){
                status.add(simStateMachine.onStartRequest(user, vcSimID, simulationDatabase, session));
            }
        }
        return status;
    }


    public ArrayList<StatusMessage> onStopRequest(VCSimulationIdentifier vcSimID, User user, SimulationDatabase simulationDatabase, VCMessageSession session) throws DataAccessException, VCMessagingException, SQLException {
        KeyValue simKey = vcSimID.getSimulationKey();

        SimulationJobStatus[] allActiveSimJobStatusArray = simulationDatabase.getActiveJobs(VCellServerID.getSystemServerID());
        ArrayList<SimulationJobStatus> simJobStatusArray = new ArrayList<SimulationJobStatus>();
        for (SimulationJobStatus activeSimJobStatus : allActiveSimJobStatusArray){
            if (activeSimJobStatus.getVCSimulationIdentifier().getSimulationKey().equals(vcSimID.getSimulationKey())){
                simJobStatusArray.add(activeSimJobStatus);
            }
        }
        ArrayList<StatusMessage> stoppedSimulations = new ArrayList<>();
        // the first failure of a re-read (or of the stop retried after it); thrown once every job has been tried (#2442)
        Exception firstRereadFailure = null;
        for (SimulationJobStatus simJobStatus : simJobStatusArray){
            SimulationStateMachine simStateMachine = getSimulationStateMachine(simKey, simJobStatus.getJobIndex());
            try {
                stoppedSimulations.add(simStateMachine.onStopRequest(user, simJobStatus, simulationDatabase, session));
            }catch (UpdateSynchronizationException e){
                // The STOPPED write was refused: the stored row changed since getActiveJobs read it. Retrying with
                // that stale status would be refused again, and the exception would skip the remaining jobs.
                // Re-read the job: if it finished (or a newer task replaced it) there is nothing to stop.
                // A failure of the re-read or of the retry must not skip the remaining jobs either: it is logged, the
                // loop goes on, and the first such failure is thrown after it, so the caller knows the stop is
                // incomplete (and SimulationDispatcher's kill falls back to every batch job of the simulation).
                try {
                    SimulationJobStatus fresh = simulationDatabase.getLatestSimulationJobStatus(simKey, simJobStatus.getJobIndex());
                    if (fresh == null || !fresh.getSchedulerStatus().isActive() || fresh.getTaskID() != simJobStatus.getTaskID()) {
                        lg.warn("stop of simKey={}, jobIndex={}, taskID={} skipped: the job is no longer active ({})", simKey,
                                simJobStatus.getJobIndex(), simJobStatus.getTaskID(), fresh == null ? "no row" : fresh.getSchedulerStatus());
                        continue;
                    }
                    try {
                        stoppedSimulations.add(simStateMachine.onStopRequest(user, fresh, simulationDatabase, session));
                    } catch (UpdateSynchronizationException e2) {
                        lg.warn("stop of simKey={}, jobIndex={}, taskID={} not applied: {}", simKey,
                                simJobStatus.getJobIndex(), simJobStatus.getTaskID(), e2.getMessage());
                    }
                } catch (SQLException | DataAccessException rereadFailure) {
                    lg.error("stop of simKey=" + simKey + ", jobIndex=" + simJobStatus.getJobIndex() + ", taskID=" + simJobStatus.getTaskID()
                            + " failed after its STOPPED write was refused; going on with the remaining jobs", rereadFailure);
                    if (firstRereadFailure == null) {
                        firstRereadFailure = rereadFailure;
                    }
                }
            }
        }
        if (firstRereadFailure instanceof SQLException sqlException) {
            throw sqlException;
        }
        if (firstRereadFailure instanceof DataAccessException dataAccessException) {
            throw dataAccessException;
        }
        return stoppedSimulations;
    }


    /**
     * @return true when the event's status update was refused because the job is already done in the
     * database although this process still held it as active, i.e. it was finished or stopped by another
     * process (a v1 stop through vcell-rest). The caller decides what to do about a solver still running.
     */
    public boolean onWorkerEvent(WorkerEvent workerEvent, SimulationDatabase simulationDatabase, VCMessageSession session) {
        try {
            KeyValue simKey = workerEvent.getVCSimulationDataIdentifier().getSimulationKey();
            int jobIndex = workerEvent.getJobIndex();
            SimulationStateMachine simStateMachine = getSimulationStateMachine(simKey, jobIndex);
            simStateMachine.onWorkerEvent(workerEvent, simulationDatabase, session);
            return false;
        } catch (UpdateSynchronizationException ex) {
            // the job is already done in the database (e.g. stopped through v1); the event is dropped
            lg.warn("worker event not applied: {}", ex.getMessage());
            return true;
        } catch (Exception ex) {
            lg.error(ex.getMessage(),ex);
            return false;
        }
    }


    public void onSystemAbort(SimulationJobStatus jobStatus, String failureMessage, SimulationDatabase simulationDatabase, VCMessageSession session) {
        try {
            KeyValue simKey = jobStatus.getVCSimulationIdentifier().getSimulationKey();
            int jobIndex = jobStatus.getJobIndex();
            SimulationStateMachine simStateMachine = getSimulationStateMachine(simKey, jobIndex);
            simStateMachine.onSystemAbort(jobStatus, failureMessage, simulationDatabase, session);
        } catch (UpdateSynchronizationException ex) {
            lg.warn("system abort not applied: {}", ex.getMessage());
        } catch (Exception ex) {
            lg.error(ex.getMessage(),ex);
        }
    }
}
