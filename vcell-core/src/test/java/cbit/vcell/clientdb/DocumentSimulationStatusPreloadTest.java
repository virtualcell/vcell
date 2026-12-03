package cbit.vcell.clientdb;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.vcell.util.DataAccessException;
import org.vcell.util.document.GroupAccessNone;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.SimulationVersion;
import org.vcell.util.document.User;
import org.vcell.util.document.VersionFlag;

import cbit.vcell.client.server.AsyncMessageManagerInterface;
import cbit.vcell.server.DocumentSimulationStatus;
import cbit.vcell.server.SessionManager;
import cbit.vcell.server.SimpleJobStatus;
import cbit.vcell.server.SimpleJobStatusQuerySpec;
import cbit.vcell.server.SimulationController;
import cbit.vcell.server.SimulationStatus;
import cbit.vcell.server.UserMetaDbServer;
import cbit.vcell.simdata.VCDataManager;
import cbit.vcell.solver.SimulationInfo;
import cbit.vcell.solver.VCSimulationIdentifier;

/**
 * The document-scoped preload of simulation statuses (docs/api-v2-run-control-design.md §4.1 point 5, step 8a): one
 * read of the document's run-status view when the controller has one (/api/v2), by key otherwise (RPC). Each status
 * is cached under the key the server answered for ({@code dataSimulationId}), never under another, so a child's own
 * status never overwrites its parent's.
 */
@Tag("Fast")
public class DocumentSimulationStatusPreloadTest {

    private static final User OWNER = new User("owner", new KeyValue("17"));
    private static final KeyValue DOC = new KeyValue("5");

    /** A controller whose document view answers {@link #view} (null: none, as RPC). */
    static final class FakeController implements SimulationController {
        final List<String> calls = new ArrayList<>();
        List<DocumentSimulationStatus> view;
        RuntimeException viewFailure;
        RuntimeException batchFailure;
        DataAccessException oneFailure;
        Runnable duringOne;
        final Map<KeyValue, SimulationStatus> byKey = new HashMap<>();

        @Override
        public List<DocumentSimulationStatus> getBioModelSimulationStatuses(KeyValue bioModelKey) {
            calls.add("biomodel " + bioModelKey);
            if (viewFailure != null) {
                throw viewFailure;
            }
            return view;
        }

        @Override
        public List<DocumentSimulationStatus> getMathModelSimulationStatuses(KeyValue mathModelKey) {
            calls.add("mathmodel " + mathModelKey);
            return view;
        }

        @Override
        public SimulationStatus[] getSimulationStatus(KeyValue[] simKeys) {
            List<String> keys = new ArrayList<>();
            SimulationStatus[] statuses = new SimulationStatus[simKeys.length];
            for (int i = 0; i < simKeys.length; i++) {
                keys.add(simKeys[i].toString());
                statuses[i] = byKey.get(simKeys[i]);
            }
            calls.add("by key " + keys);
            if (batchFailure != null) {
                throw batchFailure;
            }
            return statuses;
        }

        @Override
        public SimulationStatus getSimulationStatus(KeyValue simulationKey) throws DataAccessException {
            calls.add("one " + simulationKey);
            if (duringOne != null) {
                duringOne.run();
            }
            if (oneFailure != null) {
                throw oneFailure;
            }
            return byKey.get(simulationKey);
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
        public SimpleJobStatus[] getSimpleJobStatus(SimpleJobStatusQuerySpec spec) {
            throw new UnsupportedOperationException();
        }
    }

    private final FakeController controller = new FakeController();

    private final java.util.concurrent.atomic.AtomicLong nanos = new java.util.concurrent.atomic.AtomicLong(0);

    private ClientDocumentManager documentManager() {
        ClientDocumentManager dm = newDocumentManager();
        dm.setNanoClock(nanos::get);
        return dm;
    }

    private ClientDocumentManager newDocumentManager() {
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

    private static SimulationInfo sim(String key, String parentKey) {
        SimulationVersion version = new SimulationVersion(new KeyValue(key), "sim" + key, OWNER, new GroupAccessNone(), null,
                null, new Date(), VersionFlag.Current, "", parentKey == null ? null : new KeyValue(parentKey));
        return new SimulationInfo(new KeyValue("77"), version, null);
    }

    private static KeyValue[] authoritativeKeys(SimulationInfo... sims) {
        KeyValue[] keys = new KeyValue[sims.length];
        for (int i = 0; i < sims.length; i++) {
            keys[i] = sims[i].getAuthoritativeVCSimulationIdentifier().getSimulationKey();
        }
        return keys;
    }

    private static DocumentSimulationStatus entry(String linked, String data, SimulationStatus status) {
        return new DocumentSimulationStatus(new KeyValue(linked), new KeyValue(data), status);
    }

    private static SimulationStatus status() {
        return SimulationStatus.newStartRequestFailure("a status", 1);   // any distinct instance
    }

    private static SimulationStatus cached(ClientDocumentManager dm, SimulationInfo sim) throws DataAccessException {
        return dm.getServerSimulationStatus(sim.getAuthoritativeVCSimulationIdentifier());
    }

    private static SimulationStatus cached(ClientDocumentManager dm, String key) throws DataAccessException {
        return dm.getServerSimulationStatus(new VCSimulationIdentifier(new KeyValue(key), OWNER));
    }

    @Test
    public void oneReadOfTheDocumentViewFillsTheCache() throws Exception {
        SimulationInfo a = sim("101", null);
        SimulationInfo b = sim("102", null);
        SimulationStatus sa = status();
        controller.view = List.of(entry("101", "101", sa), entry("102", "102", null));
        ClientDocumentManager dm = documentManager();

        dm.preloadDocumentSimulationStatus(true, DOC, new SimulationInfo[]{a, b}, authoritativeKeys(a, b));

        assertEquals(List.of("biomodel 5"), controller.calls, "one request for the document, none per simulation");
        assertSame(sa, cached(dm, a));
        assertNull(cached(dm, b), "never ran");
        assertEquals(List.of("biomodel 5"), controller.calls, "both answered from the cache");
    }

    /**
     * Review of #2390, 2: a key the controller could not read comes back "status unavailable"; it is not cached (the
     * next look at it reads it again, never "never ran" from the cache), while the keys read are cached.
     */
    @Test
    public void anUnavailableStatusIsNotCachedAndIsReadAgain() throws Exception {
        SimulationInfo a = sim("101", null);
        SimulationInfo b = sim("102", null);
        controller.viewFailure = new RuntimeException("view failed");
        controller.byKey.put(new KeyValue("101"), SimulationStatus.newStatusUnavailable(new KeyValue("101"), null, "HTTP 503"));
        controller.byKey.put(new KeyValue("102"), null);
        ClientDocumentManager dm = documentManager();

        dm.preloadDocumentSimulationStatus(true, DOC, new SimulationInfo[]{a, b}, authoritativeKeys(a, b));

        assertEquals(List.of("biomodel 5", "by key [101, 102]"), controller.calls);
        assertNull(cached(dm, b), "never ran, cached");
        controller.byKey.put(new KeyValue("101"), status());
        // re-review of #2390, 4: the look right after the preload (ClientSimManager.initHash) does not ask again
        assertTrue(cached(dm, a).isStatusUnavailable(), "still unavailable for a moment");
        assertEquals(List.of("biomodel 5", "by key [101, 102]"), controller.calls, "not asked again at once");
        nanos.addAndGet(java.util.concurrent.TimeUnit.MILLISECONDS.toNanos(ClientDocumentManager.UNAVAILABLE_REREAD_MILLIS));
        SimulationStatus again = cached(dm, a);
        assertEquals(List.of("biomodel 5", "by key [101, 102]", "one 101"), controller.calls, "then the unavailable key is read again");
        assertSame(controller.byKey.get(new KeyValue("101")), again);
    }

    /**
     * Re-review of #2390, 3: an unavailable status set from the polled path (a followed simulation gone, 404/403) is
     * not cached: it is answered for a moment, then read again, not shown until the next reconnect.
     */
    @Test
    public void anUnavailablePolledStatusIsReadAgainLater() throws Exception {
        ClientDocumentManager dm = documentManager();
        SimulationStatus running = status();
        controller.byKey.put(new KeyValue("101"), running);
        dm.setServerSimulationStatus(new VCSimulationIdentifier(new KeyValue("101"), OWNER),
                SimulationStatus.newStatusUnavailable(new KeyValue("101"), null, "HTTP 404"));
        assertTrue(cached(dm, "101").isStatusUnavailable());
        assertEquals(List.of(), controller.calls);
        nanos.addAndGet(java.util.concurrent.TimeUnit.MILLISECONDS.toNanos(ClientDocumentManager.UNAVAILABLE_REREAD_MILLIS));
        assertSame(running, cached(dm, "101"), "read again");
        assertEquals(List.of("one 101"), controller.calls);
    }

    /**
     * Re-review of #2390, round 4, 5: a read that fails does not evict a status another thread (the poller) cached
     * while it was in flight.
     */
    @Test
    public void aFailedReadDoesNotEvictAStatusCachedMeanwhile() throws Exception {
        ClientDocumentManager dm = documentManager();
        SimulationStatus fromThePoller = status();
        controller.duringOne = () -> dm.setServerSimulationStatus(new VCSimulationIdentifier(new KeyValue("101"), OWNER), fromThePoller);
        controller.oneFailure = new DataAccessException("Reading the status failed: no answer");
        org.junit.jupiter.api.Assertions.assertThrows(DataAccessException.class, () -> cached(dm, "101"));
        controller.duringOne = null;
        controller.oneFailure = null;
        assertSame(fromThePoller, cached(dm, "101"), "the poller's status stands");
        assertEquals(List.of("one 101"), controller.calls, "and is not read again");
    }

    /**
     * Re-review of #2390, round 4, 4: a batch that fails as a whole (a RuntimeException: a token refresh on the way)
     * does not fail the document's open; its keys are answered as unavailable for a moment.
     */
    @Test
    public void aBatchThatFailsAsAWholeDoesNotFailTheOpen() throws Exception {
        SimulationInfo a = sim("101", null);
        controller.viewFailure = new RuntimeException("view failed");
        controller.batchFailure = new RuntimeException("failed to refresh accessToken: connect timed out");
        ClientDocumentManager dm = documentManager();
        org.junit.jupiter.api.Assertions.assertDoesNotThrow(
                () -> dm.preloadDocumentSimulationStatus(true, DOC, new SimulationInfo[]{a}, authoritativeKeys(a)));
        assertTrue(cached(dm, a).isStatusUnavailable(), "unavailable, not never ran");
        assertEquals(List.of("biomodel 5", "by key [101]"), controller.calls, "not read again one by one at once");
    }

    /**
     * Re-review of #2390, round 5, 2: a job event for a simulation whose status could not be read a moment ago does not
     * read it on the event thread (a hung status endpoint would stall the event poll), nor applies itself to the
     * remembered unavailable status; outside that window the status is read and the event applied, as before.
     */
    @Test
    public void aJobEventDuringTheUnavailableWindowDoesNotReadOnTheEventThread() throws Exception {
        KeyValue key = new KeyValue("101");
        controller.byKey.put(key, null);
        ClientDocumentManager dm = documentManager();
        controller.oneFailure = new DataAccessException("Reading the status failed: no answer");
        org.junit.jupiter.api.Assertions.assertThrows(DataAccessException.class, () -> cached(dm, "101"));
        controller.oneFailure = null;
        controller.calls.clear();

        dm.updateServerSimulationStatusFromJobEvent(runningEvent(key));
        assertEquals(List.of(), controller.calls, "no read on the event thread");
        assertTrue(cached(dm, "101").isStatusUnavailable(), "not applied to the remembered unavailable status");

        nanos.addAndGet(java.util.concurrent.TimeUnit.MILLISECONDS.toNanos(ClientDocumentManager.UNAVAILABLE_REREAD_MILLIS));
        dm.updateServerSimulationStatusFromJobEvent(runningEvent(key));
        assertEquals(List.of("one 101"), controller.calls, "after the window: read, then applied");
        assertTrue(cached(dm, "101").isRunning());
    }

    private static cbit.rmi.event.SimulationJobStatusEvent runningEvent(KeyValue key) {
        cbit.vcell.server.SimulationJobStatus job = new cbit.vcell.server.SimulationJobStatus(
                org.vcell.util.document.VCellServerID.getServerID("REL"), new VCSimulationIdentifier(key, OWNER), 0, new Date(),
                cbit.vcell.server.SimulationJobStatus.SchedulerStatus.RUNNING, 32,
                cbit.vcell.solver.server.SimulationMessage.MESSAGE_JOB_RUNNING_UNKNOWN, null, null);
        return new cbit.rmi.event.SimulationJobStatusEvent(DocumentSimulationStatusPreloadTest.class,
                cbit.vcell.solver.Simulation.createSimulationID(key), job, null, null, OWNER.getName());
    }

    @Test
    public void aMathModelUsesItsOwnView() {
        SimulationInfo a = sim("101", null);
        controller.view = List.of(entry("101", "101", status()));
        documentManager().preloadDocumentSimulationStatus(false, new KeyValue("6"), new SimulationInfo[]{a}, authoritativeKeys(a));
        assertEquals(List.of("mathmodel 6"), controller.calls);
    }

    @Test
    public void aNeverStartedChildsStatusIsTheParentsAndIsFoundUnderTheParentsKey() throws Exception {
        // the server and the desktop agree: the child's data simulation is its parent, the desktop's key too
        SimulationInfo child = sim("103", "90");
        SimulationStatus parentRun = status();
        controller.view = List.of(entry("103", "90", parentRun));
        ClientDocumentManager dm = documentManager();

        dm.preloadDocumentSimulationStatus(true, DOC, new SimulationInfo[]{child}, authoritativeKeys(child));

        assertSame(parentRun, cached(dm, child));
        assertEquals(List.of("biomodel 5"), controller.calls, "not asked again");
    }

    @Test
    public void aChildsOwnStatusNeverOverwritesItsParents() throws Exception {
        // a child with runs of its own: the server answers for the child's key, the desktop looks up the parent's.
        // The child's status goes under the child's key; the parent's key is read by key, as RPC reads it.
        SimulationInfo child = sim("103", "90");
        SimulationStatus childOwn = status();
        controller.byKey.put(new KeyValue("90"), null);
        controller.view = List.of(entry("103", "103", childOwn));
        ClientDocumentManager dm = documentManager();

        dm.preloadDocumentSimulationStatus(true, DOC, new SimulationInfo[]{child}, authoritativeKeys(child));

        assertSame(childOwn, cached(dm, "103"));
        assertEquals(List.of("biomodel 5", "by key [90]"), controller.calls, "only the key the view did not answer for");
        assertNull(cached(dm, child), "the parent's key holds what a read of it gave, not the child's status");
    }

    @Test
    public void aCachedParentStatusIsNotOverwrittenByAChild() throws Exception {
        SimulationInfo parent = sim("90", null);
        SimulationInfo child = sim("103", "90");
        SimulationStatus parentOwn = status();
        SimulationStatus childOwn = status();
        for (List<DocumentSimulationStatus> view : List.of(
                List.of(entry("90", "90", parentOwn), entry("103", "103", childOwn)),
                List.of(entry("103", "103", childOwn), entry("90", "90", parentOwn)))) {
            controller.view = view;
            ClientDocumentManager dm = documentManager();
            dm.preloadDocumentSimulationStatus(true, DOC, new SimulationInfo[]{child, parent}, authoritativeKeys(child, parent));
            assertSame(parentOwn, cached(dm, parent));
            assertSame(parentOwn, cached(dm, child), "the desktop's key for the child is the parent's");
            assertSame(childOwn, cached(dm, "103"));
        }
    }

    @Test
    public void withoutADocumentViewTheStatusesAreReadByKeyAsBefore() throws Exception {
        SimulationInfo a = sim("101", null);
        SimulationInfo child = sim("103", "90");
        controller.view = null;   // the RPC path
        ClientDocumentManager dm = documentManager();

        dm.preloadDocumentSimulationStatus(true, DOC, new SimulationInfo[]{a, child}, authoritativeKeys(a, child));

        assertEquals(List.of("biomodel 5", "by key [101, 90]"), controller.calls, "the authoritative keys, as before");
    }

    @Test
    public void aFailedViewFallsBackToReadingByKey() {
        SimulationInfo a = sim("101", null);
        controller.viewFailure = new IllegalStateException("boom");
        documentManager().preloadDocumentSimulationStatus(true, DOC, new SimulationInfo[]{a}, authoritativeKeys(a));
        assertEquals(List.of("biomodel 5", "by key [101]"), controller.calls);
    }

    @Test
    public void aSimulationTheViewDoesNotListIsReadByKey() {
        SimulationInfo a = sim("101", null);
        SimulationInfo b = sim("102", null);
        controller.view = List.of(entry("101", "101", status()));
        documentManager().preloadDocumentSimulationStatus(true, DOC, new SimulationInfo[]{a, b}, authoritativeKeys(a, b));
        assertEquals(List.of("biomodel 5", "by key [102]"), controller.calls, "only the one the view missed");
    }

    @Test
    public void nothingIsReadWhenEveryStatusIsCached() throws Exception {
        SimulationInfo a = sim("101", null);
        controller.view = List.of(entry("101", "101", status()));
        ClientDocumentManager dm = documentManager();
        dm.preloadDocumentSimulationStatus(true, DOC, new SimulationInfo[]{a}, authoritativeKeys(a));
        dm.preloadDocumentSimulationStatus(true, DOC, new SimulationInfo[]{a}, authoritativeKeys(a));
        assertEquals(List.of("biomodel 5"), controller.calls);
    }

    @Test
    public void aPolledStatusReplacesTheCachedOne() throws Exception {
        SimulationInfo a = sim("101", null);
        controller.view = List.of(entry("101", "101", status()));
        ClientDocumentManager dm = documentManager();
        dm.preloadDocumentSimulationStatus(true, DOC, new SimulationInfo[]{a}, authoritativeKeys(a));
        SimulationStatus polled = status();
        dm.setServerSimulationStatus(a.getAuthoritativeVCSimulationIdentifier(), polled);
        assertSame(polled, cached(dm, a));
        assertTrue(controller.calls.stream().noneMatch(c -> c.startsWith("one")));
    }
}
