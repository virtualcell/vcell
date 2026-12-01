package org.vcell.api.server;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.vcell.util.DataAccessException;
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
import cbit.vcell.server.SimulationExecutionStatus;
import cbit.vcell.server.SimulationJobStatus;
import cbit.vcell.server.SimulationJobStatus.SchedulerStatus;
import cbit.vcell.server.SimulationStatus;
import cbit.vcell.server.UserMetaDbServer;
import cbit.vcell.simdata.VCDataManager;
import cbit.vcell.solver.VCSimulationIdentifier;
import cbit.vcell.solver.server.SimulationMessage;

/**
 * After the v2 event cursor expired (docs/api-v2-run-control-design.md §3.3, §4.1 point 4; step 8b), the desktop reads
 * the status of every simulation it has cached again, caches it and tells the windows, a failure it missed included.
 */
@Tag("Fast")
public class ClientJobManagerResyncTest {

    private static final User OWNER = new User("owner", new KeyValue("17"));
    private static final KeyValue A = new KeyValue("1001");
    private static final KeyValue B = new KeyValue("1002");
    private static final KeyValue C = new KeyValue("1003");

    /** The server's statuses now: by key; a key in {@link #failing} cannot be read. */
    private final Map<KeyValue, SimulationStatus> server = new HashMap<>();
    private final Set<KeyValue> failing = new java.util.HashSet<>();
    private final List<KeyValue> reads = new ArrayList<>();
    private final List<SimStatusEvent> told = new ArrayList<>();

    private final SimulationController controller = new SimulationController() {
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
            throw new UnsupportedOperationException();
        }

        @Override
        public SimulationStatus getSimulationStatus(KeyValue simulationKey) throws DataAccessException {
            reads.add(simulationKey);
            if (failing.contains(simulationKey)) {
                throw new DataAccessException("HTTP 502");
            }
            return server.get(simulationKey);
        }

        @Override
        public SimpleJobStatus[] getSimpleJobStatus(SimpleJobStatusQuerySpec spec) {
            throw new UnsupportedOperationException();
        }
    };

    private final ClientDocumentManager documentManager = new ClientDocumentManager(new SessionManager() {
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
            return controller;
        }

        @Override
        public AsyncMessageManagerInterface getAsynchMessageManager() {
            return null;
        }
    }, 0L);

    private ClientJobManager jobManager() {
        ClientJobManager jm = new ClientJobManager(documentManager, controller, () -> 1_000_000L);
        jm.addSimStatusListener(told::add);
        return jm;
    }

    private static final Date SUBMITTED = new Date(1_000_000_000L);

    private static SimulationJobStatus job(KeyValue key, int jobIndex, SchedulerStatus state, boolean hasData, Date endDate) {
        return new SimulationJobStatus(VCellServerID.getServerID("REL"), new VCSimulationIdentifier(key, OWNER),
                jobIndex, SUBMITTED, state, 32, state.isFailed() ? SimulationMessage.workerFailure("solver failed")
                : SimulationMessage.MESSAGE_JOB_WAITING, null,
                hasData ? new SimulationExecutionStatus(SUBMITTED, null, endDate == null ? SUBMITTED : endDate, endDate, true, null) : null);
    }

    private static SimulationStatus status(KeyValue key, SchedulerStatus state, boolean hasData) {
        Date end = state.isDone() ? new Date(2_000_000_000L) : null;
        return new SimulationStatus(new SimulationJobStatus[]{job(key, 0, state, hasData, end)});
    }

    private SimulationStatus cached(KeyValue key) throws DataAccessException {
        return documentManager.getServerSimulationStatus(new VCSimulationIdentifier(key, OWNER));
    }

    @Test
    public void everyCachedStatusIsReadAgainCachedAndAnnounced() throws Exception {
        documentManager.setServerSimulationStatus(new VCSimulationIdentifier(A, OWNER), status(A, SchedulerStatus.RUNNING, false));
        documentManager.setServerSimulationStatus(new VCSimulationIdentifier(B, OWNER), null);
        SimulationStatus aNow = status(A, SchedulerStatus.COMPLETED, true);
        SimulationStatus bNow = status(B, SchedulerStatus.RUNNING, false);
        server.put(A, aNow);
        server.put(B, bNow);

        jobManager().resyncSimulationStatuses();

        assertEquals(Set.of(A, B), Set.copyOf(reads), "only what the desktop follows");
        assertSame(aNow, cached(A));
        assertSame(bNow, cached(B));
        assertEquals(2, told.size(), "the windows are told of each");
        SimStatusEvent aEvent = told.stream().filter(e -> e.getVCSimulationIdentifier().getSimulationKey().equals(A)).findFirst().orElseThrow();
        assertTrue(aEvent.isNewDataEvent());
        assertFalse(aEvent.isNewFailureEvent());
    }

    @Test
    public void aFailureMissedWhileTheCursorWasExpiredIsAnnouncedOnce() throws Exception {
        documentManager.setServerSimulationStatus(new VCSimulationIdentifier(A, OWNER), status(A, SchedulerStatus.RUNNING, false));
        server.put(A, status(A, SchedulerStatus.FAILED, false));
        ClientJobManager jm = jobManager();
        jm.resyncSimulationStatuses();
        jm.resyncSimulationStatuses();
        assertEquals(2, told.size());
        assertTrue(told.get(0).isNewFailureEvent());
        assertFalse(told.get(1).isNewFailureEvent(), "one popup per failure");
    }

    /**
     * Review of #2365, bug 1: a simulation that had failed before the gap (its failed status cached, from opening its
     * document) is no news after the resync: no "Simulation failed" popup for every open document.
     */
    @Test
    public void aFailureCachedBeforeTheGapIsNotAnnouncedAgain() throws Exception {
        documentManager.setServerSimulationStatus(new VCSimulationIdentifier(A, OWNER), status(A, SchedulerStatus.FAILED, false));
        server.put(A, status(A, SchedulerStatus.FAILED, false));
        jobManager().resyncSimulationStatuses();
        assertEquals(1, told.size(), "the windows are still told the status was read");
        assertFalse(told.get(0).isNewFailureEvent(), "but not of a new failure");
    }

    @Test
    public void dataThatWasThereBeforeTheGapIsNotNewData() throws Exception {
        documentManager.setServerSimulationStatus(new VCSimulationIdentifier(A, OWNER), status(A, SchedulerStatus.COMPLETED, true));
        server.put(A, status(A, SchedulerStatus.COMPLETED, true));
        jobManager().resyncSimulationStatuses();
        assertFalse(told.get(0).isNewDataEvent());
    }

    /**
     * Second-pass review of #2365, regression 1: a run that already had data and finished in the gap is new data, so
     * open result windows refresh.
     */
    @Test
    public void aRunWithDataThatFinishedInTheGapIsNewData() throws Exception {
        documentManager.setServerSimulationStatus(new VCSimulationIdentifier(A, OWNER), status(A, SchedulerStatus.RUNNING, true));
        server.put(A, status(A, SchedulerStatus.COMPLETED, true));
        jobManager().resyncSimulationStatuses();
        assertTrue(told.get(0).isNewDataEvent());
    }

    /**
     * Second-pass review of #2365, 2: in a scan whose job 0 failed before the gap and job 3 in it, job 3's failure is
     * announced, not job 0's again.
     */
    @Test
    public void aScanAnnouncesTheJobThatFailedInTheGap() throws Exception {
        documentManager.setServerSimulationStatus(new VCSimulationIdentifier(A, OWNER), new SimulationStatus(new SimulationJobStatus[]{
                job(A, 0, SchedulerStatus.FAILED, false, null), job(A, 3, SchedulerStatus.RUNNING, false, null)}));
        server.put(A, new SimulationStatus(new SimulationJobStatus[]{
                job(A, 0, SchedulerStatus.FAILED, false, null), job(A, 3, SchedulerStatus.FAILED, false, null)}));
        jobManager().resyncSimulationStatuses();
        assertTrue(told.get(0).isNewFailureEvent());
        assertEquals(3, told.get(0).getJobIndex());
    }

    /**
     * Second-pass review of #2365, nit 8: one change delivered by both feeds (a v2 session applies v0's and v2's job
     * events) tells the windows once; a data event (a time point) is always told.
     */
    @Test
    public void theSameJobEventFromBothFeedsTellsTheWindowsOnce() {
        ClientJobManager jm = jobManager();
        SimulationJobStatus running = job(A, 0, SchedulerStatus.RUNNING, false, null);
        jm.simulationJobStatusChanged(new SimulationJobStatusEvent(this, "SimID_1001", running, 0.5, null, OWNER.getName()));
        jm.simulationJobStatusChanged(new SimulationJobStatusEvent(this, "SimID_1001", running, 0.5, null, OWNER.getName()));
        assertEquals(1, told.size(), "the second copy changed nothing");
        jm.simulationJobStatusChanged(new SimulationJobStatusEvent(this, "SimID_1001", running, 0.5, 1.0, OWNER.getName()));
        assertEquals(2, told.size(), "new data at a time point");
        assertTrue(told.get(1).isNewDataEvent());
    }

    @Test
    public void aStatusThatCannotBeReadIsDroppedSoItIsReadWhenNextShown() throws Exception {
        documentManager.setServerSimulationStatus(new VCSimulationIdentifier(C, OWNER), status(C, SchedulerStatus.RUNNING, false));
        failing.add(C);
        jobManager().resyncSimulationStatuses();
        assertFalse(documentManager.getCachedServerSimulationStatusKeys().contains(C));
        failing.clear();
        server.put(C, status(C, SchedulerStatus.COMPLETED, true));
        reads.clear();
        assertTrue(cached(C).isCompleted());
        assertEquals(List.of(C), reads, "read again on the next look");
    }

    @Test
    public void nothingCachedReadsNothing() {
        jobManager().resyncSimulationStatuses();
        assertEquals(List.of(), reads);
        assertEquals(List.of(), told);
        assertNull(server.get(A));
    }
}
