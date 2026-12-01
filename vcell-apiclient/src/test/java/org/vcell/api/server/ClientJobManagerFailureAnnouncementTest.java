package org.vcell.api.server;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.User;
import org.vcell.util.document.VCellServerID;

import cbit.rmi.event.SimulationJobStatusEvent;
import cbit.vcell.client.server.AsyncMessageManagerInterface;
import cbit.vcell.client.server.SimStatusEvent;
import cbit.vcell.clientdb.ClientDocumentManager;
import cbit.vcell.server.SessionManager;
import cbit.vcell.server.SimpleJobStatus;
import cbit.vcell.server.SimpleJobStatusQuerySpec;
import cbit.vcell.server.SimulationController;
import cbit.vcell.server.SimulationJobStatus;
import cbit.vcell.server.SimulationJobStatus.SchedulerStatus;
import cbit.vcell.server.SimulationStatus;
import cbit.vcell.server.UserMetaDbServer;
import cbit.vcell.simdata.VCDataManager;
import cbit.vcell.solver.Simulation;
import cbit.vcell.solver.VCSimulationIdentifier;
import cbit.vcell.solver.server.SimulationMessage;

/**
 * While the desktop polls /api/v2 (run-control step 8a), v0 events keep arriving for the same runs, so a failure can
 * reach {@link ClientJobManager} twice: as a v0 status event and as a polled status. The windows must be told once
 * (one "Simulation failed" popup), whichever comes first.
 */
@Tag("Fast")
public class ClientJobManagerFailureAnnouncementTest {

    private static final User OWNER = new User("owner", new KeyValue("17"));
    private static final VCSimulationIdentifier SIM = new VCSimulationIdentifier(new KeyValue("1001"), OWNER);

    private final AtomicLong now = new AtomicLong(1_000_000);
    private final List<SimStatusEvent> announced = new ArrayList<>();

    private ClientJobManager jobManager() {
        ClientDocumentManager documentManager = new ClientDocumentManager(new SessionManager() {
            @Override
            public VCDataManager getVCDataManager() {
                return null;
            }

            @Override
            public User getUser() {
                return OWNER;
            }

            @Override
            public UserMetaDbServer getUserMetaDbServer() {
                return null;
            }

            @Override
            public SimulationController getSimulationController() {
                return new SimulationController() {
                    @Override
                    public SimulationStatus startSimulation(VCSimulationIdentifier id, int n) {
                        throw new UnsupportedOperationException();
                    }

                    @Override
                    public SimulationStatus stopSimulation(VCSimulationIdentifier id) {
                        throw new UnsupportedOperationException();
                    }

                    @Override
                    public SimulationStatus[] getSimulationStatus(KeyValue[] simKeys) {
                        return new SimulationStatus[simKeys.length];
                    }

                    @Override
                    public SimulationStatus getSimulationStatus(KeyValue simulationKey) {
                        return null;   // never ran, before the events below
                    }

                    @Override
                    public SimpleJobStatus[] getSimpleJobStatus(SimpleJobStatusQuerySpec spec) {
                        return new SimpleJobStatus[0];
                    }
                };
            }

            @Override
            public AsyncMessageManagerInterface getAsynchMessageManager() {
                return null;
            }
        }, 0L);
        ClientJobManager jobManager = new ClientJobManager(documentManager, now::get);
        jobManager.addSimStatusListener(event -> {
            if (event.isNewFailureEvent()) {
                announced.add(event);
            }
        });
        return jobManager;
    }

    private static SimulationJobStatus job(int jobIndex, int taskId, SchedulerStatus state, String message) {
        return new SimulationJobStatus(VCellServerID.getServerID("REL"), SIM, jobIndex, new Date(), state, taskId,
                state.isFailed() ? SimulationMessage.workerFailure(message) : SimulationMessage.MESSAGE_JOB_WAITING, null, null);
    }

    /** A status event from v0 /events, as sched sends it. */
    private static SimulationJobStatusEvent v0Event(SimulationJobStatus job) {
        return new SimulationJobStatusEvent(ClientJobManagerFailureAnnouncementTest.class,
                Simulation.createSimulationID(SIM.getSimulationKey()), job, null, null, OWNER.getName());
    }

    /** What the /api/v2 facade announces after a poll. */
    private static void polled(ClientJobManager jm, SimulationStatus status, int jobIndex) {
        jm.simulationStatusPolled(SIM, status, false, true, jobIndex);
    }

    @Test
    public void aJobFailureSeenByV0ThenByThePollIsAnnouncedOnce() {
        ClientJobManager jm = jobManager();
        SimulationJobStatus failed = job(0, 16, SchedulerStatus.FAILED, "solver failed");
        jm.simulationJobStatusChanged(v0Event(failed));
        polled(jm, new SimulationStatus(new SimulationJobStatus[]{failed}), 0);
        assertEquals(1, announced.size());
    }

    @Test
    public void aJobFailureSeenByThePollThenByV0IsAnnouncedOnce() {
        ClientJobManager jm = jobManager();
        SimulationJobStatus failed = job(0, 16, SchedulerStatus.FAILED, "solver failed");
        polled(jm, new SimulationStatus(new SimulationJobStatus[]{failed}), 0);
        jm.simulationJobStatusChanged(v0Event(failed));
        assertEquals(1, announced.size());
    }

    @Test
    public void aRefusedStartSeenByBothPathsIsAnnouncedOnce() {
        // sched's v0 refusal (job -1, task 0) and the facade's failed status for the rejected request (no job)
        ClientJobManager jm = jobManager();
        jm.simulationJobStatusChanged(v0Event(job(-1, 0, SchedulerStatus.FAILED, "Too many simulations (500) for parameter scan.")));
        polled(jm, SimulationStatus.newStartRequestFailure("Too many simulations (500) for parameter scan.", 500), 0);
        assertEquals(1, announced.size());
    }

    @Test
    public void aLaterFailureIsStillAnnounced() {
        ClientJobManager jm = jobManager();
        jm.simulationJobStatusChanged(v0Event(job(0, 16, SchedulerStatus.FAILED, "first run failed")));
        jm.simulationJobStatusChanged(v0Event(job(0, 32, SchedulerStatus.FAILED, "second run failed")));
        jm.simulationJobStatusChanged(v0Event(job(1, 32, SchedulerStatus.FAILED, "another job failed")));
        assertEquals(3, announced.size(), "another run, another job: each its own failure");

        polled(jm, SimulationStatus.newStartRequestFailure("refused", 1), 0);
        now.addAndGet(ClientJobManager.REFUSAL_WINDOW_MILLIS + 1);
        polled(jm, SimulationStatus.newStartRequestFailure("refused again", 1), 0);
        assertEquals(5, announced.size(), "a refused start later on is announced again");
    }

    @Test
    public void aStatusEventThatIsNotAFailureAnnouncesNone() {
        ClientJobManager jm = jobManager();
        jm.simulationJobStatusChanged(v0Event(job(0, 16, SchedulerStatus.WAITING, null)));
        assertEquals(0, announced.size());
    }
}
