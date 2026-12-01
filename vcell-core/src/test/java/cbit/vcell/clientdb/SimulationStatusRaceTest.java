package cbit.vcell.clientdb;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.User;
import org.vcell.util.document.VCellServerID;

import cbit.rmi.event.SimulationJobStatusEvent;
import cbit.vcell.client.server.AsyncMessageManagerInterface;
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
 * The document manager's status cache under the threads that really share it (review of #2365, nit 7): a Swing-thread
 * cache miss racing a status event, and status events for the jobs of one simulation arriving on several threads.
 */
@Tag("Fast")
public class SimulationStatusRaceTest {

    private static final User OWNER = new User("owner", new KeyValue("17"));

    /** Answers reads with {@link #answer}; the first read can be held until {@link #release} opens. */
    static final class Controller implements SimulationController {
        final CountDownLatch firstReadStarted = new CountDownLatch(1);
        final CountDownLatch release = new CountDownLatch(1);
        final AtomicInteger reads = new AtomicInteger();
        volatile boolean holdFirstRead = false;
        volatile SimulationStatus firstAnswer = null;
        volatile SimulationStatus answer = null;

        @Override
        public SimulationStatus getSimulationStatus(KeyValue simulationKey) {
            if (reads.getAndIncrement() == 0 && holdFirstRead) {
                firstReadStarted.countDown();
                try {
                    release.await(30, TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
                return firstAnswer;
            }
            return answer;
        }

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
        public SimpleJobStatus[] getSimpleJobStatus(SimpleJobStatusQuerySpec spec) {
            throw new UnsupportedOperationException();
        }
    }

    private static ClientDocumentManager documentManager(SimulationController controller) {
        return new ClientDocumentManager(new SessionManager() {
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
    }

    private static SimulationJobStatus job(KeyValue sim, int jobIndex, SchedulerStatus state) {
        return new SimulationJobStatus(VCellServerID.getServerID("REL"), new VCSimulationIdentifier(sim, OWNER), jobIndex,
                new Date(), state, 32, state.isRunning() ? SimulationMessage.MESSAGE_JOB_RUNNING_UNKNOWN
                : SimulationMessage.MESSAGE_JOB_WAITING, null, null);
    }

    private static SimulationJobStatusEvent event(SimulationJobStatus job) {
        return new SimulationJobStatusEvent(SimulationStatusRaceTest.class,
                Simulation.createSimulationID(job.getVCSimulationIdentifier().getSimulationKey()), job, null, null, OWNER.getName());
    }

    /**
     * A window reads a simulation that is not cached (a server read, held here) while a status event for it arrives on
     * the event thread, which reads the server itself and applies the event. The window's read finishing last must not
     * wipe out the event. Negative control: with a plain put instead of putIfAbsent after the miss's read, the cache
     * ends on the window's read and this test fails.
     */
    @Test
    public void aCacheMissFinishingAfterAStatusEventKeepsTheEvent() throws Exception {
        KeyValue sim = new KeyValue("1001");
        Controller controller = new Controller();
        controller.holdFirstRead = true;
        controller.firstAnswer = new SimulationStatus(new SimulationJobStatus[]{job(sim, 0, SchedulerStatus.WAITING)});
        controller.answer = controller.firstAnswer;
        ClientDocumentManager dm = documentManager(controller);
        VCSimulationIdentifier id = new VCSimulationIdentifier(sim, OWNER);

        ExecutorService swing = Executors.newSingleThreadExecutor();
        try {
            Future<SimulationStatus> window = swing.submit(() -> dm.getServerSimulationStatus(id));
            assertTrue(controller.firstReadStarted.await(30, TimeUnit.SECONDS));
            dm.updateServerSimulationStatusFromJobEvent(event(job(sim, 0, SchedulerStatus.RUNNING)));
            controller.release.countDown();
            SimulationStatus shown = window.get(30, TimeUnit.SECONDS);
            assertTrue(dm.getServerSimulationStatus(id).isRunning(), "the event's change is kept");
            assertTrue(shown.isRunning(), "and the window shows what the cache holds");
        } finally {
            swing.shutdownNow();
        }
    }

    /**
     * Status events for the jobs of one simulation, each job's on its own thread at the same moment, through
     * {@code updateServerSimulationStatusFromJobEvent}: every job ends up in the cached status. Negative control: with a
     * read-then-put instead of the cache's atomic update, jobs are lost.
     */
    @Test
    public void concurrentJobEventsOfOneSimulationAreAllKept() throws Exception {
        Controller controller = new Controller();   // every read: never ran
        ClientDocumentManager dm = documentManager(controller);
        int threads = 8;
        int rounds = 300;
        CyclicBarrier together = new CyclicBarrier(threads);
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        try {
            List<Future<?>> futures = new ArrayList<>();
            for (int t = 0; t < threads; t++) {
                int jobIndex = t;
                futures.add(pool.submit(() -> {
                    for (int r = 0; r < rounds; r++) {
                        together.await(30, TimeUnit.SECONDS);
                        dm.updateServerSimulationStatusFromJobEvent(event(job(new KeyValue(Integer.toString(10_000 + r)), jobIndex,
                                SchedulerStatus.WAITING)));
                    }
                    return null;
                }));
            }
            for (Future<?> f : futures) {
                f.get(120, TimeUnit.SECONDS);
            }
        } finally {
            pool.shutdownNow();
        }
        int lost = 0;
        for (int r = 0; r < rounds; r++) {
            SimulationStatus status = dm.getServerSimulationStatus(new VCSimulationIdentifier(new KeyValue(Integer.toString(10_000 + r)), OWNER));
            int jobs = 0;
            while (status.getJobStatus(jobs) != null) {
                jobs++;
            }
            lost += threads - jobs;
        }
        assertEquals(0, lost, "job statuses lost across " + rounds + " rounds");
    }
}
