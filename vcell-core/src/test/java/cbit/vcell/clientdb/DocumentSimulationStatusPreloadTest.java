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
 * read of the document's run-status view when the controller has one (/api/v2), by key otherwise (RPC), and each
 * status cached under the key the desktop looks it up by.
 */
@Tag("Fast")
public class DocumentSimulationStatusPreloadTest {

    private static final User OWNER = new User("owner", new KeyValue("17"));
    private static final KeyValue DOC = new KeyValue("5");

    /** A controller whose document view answers {@link #view} (null: none, as RPC). */
    static final class FakeController implements SimulationController {
        final List<String> calls = new ArrayList<>();
        Map<KeyValue, SimulationStatus> view;
        RuntimeException viewFailure;
        final Map<KeyValue, SimulationStatus> byKey = new HashMap<>();

        @Override
        public Map<KeyValue, SimulationStatus> getBioModelSimulationStatuses(KeyValue bioModelKey) {
            calls.add("biomodel " + bioModelKey);
            if (viewFailure != null) {
                throw viewFailure;
            }
            return view;
        }

        @Override
        public Map<KeyValue, SimulationStatus> getMathModelSimulationStatuses(KeyValue mathModelKey) {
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
            return statuses;
        }

        @Override
        public SimulationStatus getSimulationStatus(KeyValue simulationKey) {
            calls.add("one " + simulationKey);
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

    private ClientDocumentManager documentManager() {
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

    private static SimulationStatus status() {
        return SimulationStatus.newStartRequestFailure("a status", 1);   // any distinct instance
    }

    private static SimulationStatus cached(ClientDocumentManager dm, SimulationInfo sim) throws DataAccessException {
        return dm.getServerSimulationStatus(sim.getAuthoritativeVCSimulationIdentifier());
    }

    @Test
    public void oneReadOfTheDocumentViewFillsTheCache() throws Exception {
        SimulationInfo a = sim("101", null);
        SimulationInfo b = sim("102", null);
        SimulationStatus sa = status();
        controller.view = new HashMap<>();
        controller.view.put(new KeyValue("101"), sa);
        controller.view.put(new KeyValue("102"), null);   // never ran
        ClientDocumentManager dm = documentManager();

        dm.preloadDocumentSimulationStatus(true, DOC, new SimulationInfo[]{a, b}, authoritativeKeys(a, b));

        assertEquals(List.of("biomodel 5"), controller.calls, "one request for the document, none per simulation");
        assertSame(sa, cached(dm, a));
        assertNull(cached(dm, b));
        assertEquals(List.of("biomodel 5"), controller.calls, "both answered from the cache");
    }

    @Test
    public void aMathModelUsesItsOwnView() {
        SimulationInfo a = sim("101", null);
        controller.view = Map.of(new KeyValue("101"), status());
        documentManager().preloadDocumentSimulationStatus(false, new KeyValue("6"), new SimulationInfo[]{a}, authoritativeKeys(a));
        assertEquals(List.of("mathmodel 6"), controller.calls);
    }

    @Test
    public void aChildsStatusIsTheServersAndIsCachedUnderTheKeyTheDesktopLooksUp() throws Exception {
        // a never-started child: the view lists it under its own key with the server's (parent's) status; the
        // desktop looks it up by its authoritative key, the parent's, and must find that status without asking again
        SimulationInfo child = sim("103", "90");
        SimulationStatus parentRun = status();
        controller.view = Map.of(new KeyValue("103"), parentRun);
        ClientDocumentManager dm = documentManager();

        dm.preloadDocumentSimulationStatus(true, DOC, new SimulationInfo[]{child}, authoritativeKeys(child));

        assertSame(parentRun, cached(dm, child));
        assertEquals(List.of("biomodel 5"), controller.calls);
    }

    @Test
    public void whenAParentAndItsChildShareTheCacheKeyTheParentsOwnEntryWins() throws Exception {
        SimulationInfo child = sim("103", "90");
        SimulationInfo parent = sim("90", null);
        SimulationStatus parentOwn = status();
        SimulationStatus childOwn = status();   // a child with runs of its own (the server keeps it on its key)
        controller.view = Map.of(new KeyValue("90"), parentOwn, new KeyValue("103"), childOwn);
        for (SimulationInfo[] order : new SimulationInfo[][]{{child, parent}, {parent, child}}) {
            ClientDocumentManager dm = documentManager();
            dm.preloadDocumentSimulationStatus(true, DOC, order, authoritativeKeys(order));
            assertSame(parentOwn, cached(dm, parent));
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
        controller.view = Map.of(new KeyValue("101"), status());
        documentManager().preloadDocumentSimulationStatus(true, DOC, new SimulationInfo[]{a, b}, authoritativeKeys(a, b));
        assertEquals(List.of("biomodel 5", "by key [101, 102]"), controller.calls);
    }

    @Test
    public void nothingIsReadWhenEveryStatusIsCached() throws Exception {
        SimulationInfo a = sim("101", null);
        controller.view = Map.of(new KeyValue("101"), status());
        ClientDocumentManager dm = documentManager();
        dm.preloadDocumentSimulationStatus(true, DOC, new SimulationInfo[]{a}, authoritativeKeys(a));
        dm.preloadDocumentSimulationStatus(true, DOC, new SimulationInfo[]{a}, authoritativeKeys(a));
        assertEquals(List.of("biomodel 5"), controller.calls);
    }

    @Test
    public void aPolledStatusReplacesTheCachedOne() throws Exception {
        SimulationInfo a = sim("101", null);
        controller.view = Map.of(new KeyValue("101"), status());
        ClientDocumentManager dm = documentManager();
        dm.preloadDocumentSimulationStatus(true, DOC, new SimulationInfo[]{a}, authoritativeKeys(a));
        SimulationStatus polled = status();
        dm.setServerSimulationStatus(a.getAuthoritativeVCSimulationIdentifier(), polled);
        assertSame(polled, cached(dm, a));
        assertTrue(controller.calls.stream().noneMatch(c -> c.startsWith("one")));
    }
}
