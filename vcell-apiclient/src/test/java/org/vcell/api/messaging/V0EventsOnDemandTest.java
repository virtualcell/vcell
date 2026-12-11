package org.vcell.api.messaging;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.TimeSeriesJobSpec;
import org.vcell.util.document.User;
import org.vcell.util.document.VCDataJobID;

import cbit.rmi.event.DataJobEvent;
import cbit.rmi.event.ExportEvent;
import cbit.rmi.event.MessageData;
import cbit.rmi.event.MessageEvent;
import cbit.rmi.event.SimulationJobStatusEvent;
import cbit.rmi.event.VCellMessageEvent;
import cbit.vcell.export.server.ExportEnums.ExportProgressType;
import cbit.vcell.export.server.ExportFormat;
import cbit.vcell.export.server.ExportSpecs;
import cbit.vcell.solver.VCSimulationDataIdentifier;
import cbit.vcell.solver.VCSimulationIdentifier;

/**
 * With the events switch on, v0 {@code /events} is read only while an RPC waits for events only v0 carries
 * (docs/api-v2-identity-events-design.md §5.3, EV-1): a background time-series job while its call is in flight, an
 * export until its completion or failure (or an hour of silence). Only those events are delivered; v0's backlog is
 * skipped when a demand starts. With the switch off nothing here applies (the sender reads v0 every poll).
 */
@Tag("Fast")
public class V0EventsOnDemandTest {

    private static final User OWNER = new User("owner", new KeyValue("17"));
    private static final VCSimulationDataIdentifier SIM = new VCSimulationDataIdentifier(
            new VCSimulationIdentifier(new KeyValue("1001"), OWNER), 0);
    private static final VCSimulationDataIdentifier OTHER_SIM = new VCSimulationDataIdentifier(
            new VCSimulationIdentifier(new KeyValue("1002"), OWNER), 0);

    private final AtomicLong nanos = new AtomicLong(0);
    private final AtomicBoolean switchOn = new AtomicBoolean(true);
    private final V0EventsOnDemand demand = new V0EventsOnDemand(switchOn::get, nanos::get);

    /** v0 /events: each read answers the next queued batch (none queued: no events) and is counted. */
    private final Deque<Object> v0Answers = new ArrayDeque<>();
    private int v0Reads = 0;
    private final V0EventsOnDemand.V0Reader v0 = () -> {
        v0Reads++;
        Object answer = v0Answers.pollFirst();
        if (answer instanceof IOException e) {
            throw e;
        }
        return answer == null ? new MessageEvent[0] : (MessageEvent[]) answer;
    };

    private static Object[] timeSeriesArgs(VCDataJobID jobID) {
        TimeSeriesJobSpec spec = new TimeSeriesJobSpec(new String[] {"C"}, new int[][] {{0}}, null, 0.0, 1, 1.0, jobID);
        return new Object[] {null, OWNER, SIM, spec};
    }

    private static Object[] exportArgs(VCSimulationDataIdentifier data) {
        return new Object[] {null, OWNER, new ExportSpecs(data, ExportFormat.CSV, null, null, null, null, "sim", "app")};
    }

    private static ExportEvent export(VCSimulationDataIdentifier data, ExportProgressType type) {
        return new ExportEvent(V0EventsOnDemandTest.class, 7L, OWNER, data.getID(), data.getDataKey(), type, "CSV",
                type == ExportProgressType.EXPORT_COMPLETE ? "https://host/export/7.zip" : null, null);
    }

    private static DataJobEvent dataJob(VCDataJobID jobID, int type) {
        return new DataJobEvent(jobID, type, SIM.getDataKey(), SIM.getID(), 50.0);
    }

    private static final MessageEvent BROADCAST = new VCellMessageEvent(V0EventsOnDemandTest.class, "1",
            new MessageData("maintenance"), VCellMessageEvent.VCELL_MESSAGEEVENT_TYPE_BROADCAST, null);
    private static final MessageEvent JOB_EVENT = new SimulationJobStatusEvent(V0EventsOnDemandTest.class, "SimID_1001",
            null, null, null, OWNER.getName());

    @Test
    public void withNothingOutstandingAPollMakesNoV0Request() throws IOException {
        for (int i = 0; i < 5; i++) {
            assertEquals(0, demand.poll(v0).length);
        }
        assertEquals(0, v0Reads, "no RPC waits for v0 events: v0 /events is not read at all");
        assertNull(demand.beforeRpc("getDataSetTimes", new Object[] {OWNER, SIM}, v0), "an RPC with no events");
        assertNull(demand.beforeRpc("getTimeSeriesValues", timeSeriesArgs(VCDataJobID.createVCDataJobID(OWNER, false)), v0),
                "a time series that is not a background job fires no events");
        assertEquals(0, v0Reads);
        assertFalse(demand.active());
    }

    @Test
    public void withTheSwitchOffNothingIsRegisteredAndNothingIsRead() throws IOException {
        // the control: off is the fallback, the sender reads v0 on every poll without asking this class
        switchOn.set(false);
        assertNull(demand.beforeRpc("makeRemoteFile", exportArgs(SIM), v0));
        assertNull(demand.beforeRpc("getTimeSeriesValues", timeSeriesArgs(VCDataJobID.createVCDataJobID(OWNER, true)), v0));
        assertFalse(demand.active());
        assertEquals(0, v0Reads, "no backlog skipped: that would swallow the events the every-poll read delivers");
    }

    @Test
    public void aBackgroundTimeSeriesReadsV0WhileTheCallIsInFlightAndDeliversOnlyItsProgress() throws IOException {
        VCDataJobID job = VCDataJobID.createVCDataJobID(OWNER, true);
        VCDataJobID otherJob = VCDataJobID.createVCDataJobID(OWNER, true);
        V0EventsOnDemand.Ticket ticket = demand.beforeRpc("getTimeSeriesValues", timeSeriesArgs(job), v0);
        assertNotNull(ticket);
        assertEquals(1, v0Reads, "the backlog is read once and discarded as the demand starts");
        DataJobEvent progress = dataJob(job, MessageEvent.DATA_PROGRESS);
        v0Answers.add(new MessageEvent[] {JOB_EVENT, progress, dataJob(otherJob, MessageEvent.DATA_PROGRESS), BROADCAST});
        assertArrayEquals(new MessageEvent[] {progress}, demand.poll(v0),
                "only this job's events: not v0's job events (v2), its broadcasts (the v2 announcement), nor others' jobs");
        demand.afterRpc(ticket);
        int reads = v0Reads;
        assertEquals(0, demand.poll(v0).length);
        assertEquals(reads, v0Reads, "the reply carried the result: v0 is no longer read");
    }

    @Test
    public void anExportReadsV0UntilItCompletesAndDeliversOnlyItsEvents() throws IOException {
        V0EventsOnDemand.Ticket ticket = demand.beforeRpc("makeRemoteFile", exportArgs(SIM), v0);
        assertNotNull(ticket);
        demand.afterRpc(ticket);
        assertTrue(demand.active(), "the RPC's reply is empty: the export's events are still to come");
        ExportEvent started = export(SIM, ExportProgressType.EXPORT_START);
        v0Answers.add(new MessageEvent[] {started, export(OTHER_SIM, ExportProgressType.EXPORT_COMPLETE), BROADCAST});
        assertArrayEquals(new MessageEvent[] {started}, demand.poll(v0), "not an export this session did not start");
        assertEquals(0, demand.poll(v0).length);
        ExportEvent complete = export(SIM, ExportProgressType.EXPORT_COMPLETE);
        v0Answers.add(new MessageEvent[] {complete});
        assertArrayEquals(new MessageEvent[] {complete}, demand.poll(v0), "the completion: the download prompt");
        int reads = v0Reads;
        assertEquals(0, demand.poll(v0).length);
        assertEquals(reads, v0Reads, "completed: v0 is no longer read");
    }

    @Test
    public void aFailedExportEndsTheDemandToo() throws IOException {
        demand.afterRpc(demand.beforeRpc("makeRemoteFile", exportArgs(SIM), v0));
        ExportEvent failed = export(SIM, ExportProgressType.EXPORT_FAILURE);
        v0Answers.add(new MessageEvent[] {failed});
        assertArrayEquals(new MessageEvent[] {failed}, demand.poll(v0));
        assertFalse(demand.active());
    }

    @Test
    public void anExportCallThatFailedIsStillWaitedForUntilTheIdleLimit() throws IOException {
        // a failure on the way back may come after the server queued the export
        demand.afterRpc(demand.beforeRpc("makeRemoteFile", exportArgs(SIM), v0));
        assertTrue(demand.active());
        nanos.addAndGet(V0EventsOnDemand.EXPORT_IDLE_LIMIT.toNanos() + 1);
        assertFalse(demand.active());
    }

    @Test
    public void anExportWhoseBacklogCannotBeSkippedIsNotSent() {
        // discarding later could discard this export's own completion; not skipping could take an old one for it
        v0Answers.add(new IOException("v0 down"));
        assertThrows(IOException.class, () -> demand.beforeRpc("makeRemoteFile", exportArgs(SIM), v0));
        assertFalse(demand.active(), "nothing registered: the RPC is not sent");
    }

    @Test
    public void aBackgroundTimeSeriesGoesAheadWhenTheBacklogCannotBeSkippedAndItsFirstEventsAreDelivered() throws IOException {
        VCDataJobID job = VCDataJobID.createVCDataJobID(OWNER, true);
        v0Answers.add(new IOException("v0 down"));
        V0EventsOnDemand.Ticket ticket = demand.beforeRpc("getTimeSeriesValues", timeSeriesArgs(job), v0);
        assertNotNull(ticket, "its job id is new: no earlier event can be taken for its own");
        // the first poll reads the backlog together with the job's first progress: the progress is delivered
        DataJobEvent progress = dataJob(job, MessageEvent.DATA_PROGRESS);
        v0Answers.add(new MessageEvent[] {export(SIM, ExportProgressType.EXPORT_COMPLETE), progress});
        assertArrayEquals(new MessageEvent[] {progress}, demand.poll(v0));
        // the cursor is now current: an export registered while the job is outstanding needs no skip
        int reads = v0Reads;
        demand.afterRpc(demand.beforeRpc("makeRemoteFile", exportArgs(SIM), v0));
        assertEquals(reads, v0Reads);
        demand.afterRpc(ticket);
    }

    @Test
    public void anExportJoiningADemandWhoseBacklogWasNotSkippedSkipsItFirst() throws IOException {
        VCDataJobID job = VCDataJobID.createVCDataJobID(OWNER, true);
        v0Answers.add(new IOException("v0 down"));
        demand.beforeRpc("getTimeSeriesValues", timeSeriesArgs(job), v0);
        v0Answers.add(new MessageEvent[] {export(SIM, ExportProgressType.EXPORT_COMPLETE)});   // the backlog
        demand.afterRpc(demand.beforeRpc("makeRemoteFile", exportArgs(SIM), v0));
        assertEquals(0, demand.poll(v0).length, "the old completion was skipped, not taken for this export's");
        assertTrue(demand.active());
    }

    @Test
    public void anRpcThatNeedsNoEventsNeverWaitsForAV0Read() throws Exception {
        demand.afterRpc(demand.beforeRpc("makeRemoteFile", exportArgs(SIM), v0));
        java.util.concurrent.CountDownLatch reading = new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.CountDownLatch release = new java.util.concurrent.CountDownLatch(1);
        Thread poller = new Thread(() -> {
            try {
                demand.poll(() -> {
                    reading.countDown();
                    try {
                        release.await();
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }
                    return new MessageEvent[0];
                });
            } catch (Exception e) {
                // released
            }
        });
        poller.start();
        assertTrue(reading.await(5, TimeUnit.SECONDS));
        try {
            // while the poll's read hangs: an RPC with no v0 events, and the state queries, do not wait for it
            java.util.concurrent.CompletableFuture<Object> rpc = java.util.concurrent.CompletableFuture.supplyAsync(() -> {
                try {
                    return demand.beforeRpc("getDataSetTimes", new Object[] {OWNER, SIM}, v0) == null && demand.active();
                } catch (IOException e) {
                    throw new java.io.UncheckedIOException(e);
                }
            });
            assertEquals(Boolean.TRUE, rpc.get(5, TimeUnit.SECONDS));
        } finally {
            release.countDown();
            poller.join(5000);
        }
    }

    @Test
    public void anEarlierCompletionOfTheSameDatasetInTheBacklogIsNotTakenForThisExport() throws IOException {
        // the backlog: v0's cursor starts at 0 and v0 keeps a day of events
        v0Answers.add(new MessageEvent[] {export(SIM, ExportProgressType.EXPORT_COMPLETE)});
        demand.afterRpc(demand.beforeRpc("makeRemoteFile", exportArgs(SIM), v0));
        assertEquals(0, demand.poll(v0).length, "the old completion was skipped, not delivered as this export's");
        assertTrue(demand.active(), "and it did not end this export's demand");
    }

    @Test
    public void aFailedReadKeepsTheDemandForTheNextPoll() throws IOException {
        demand.afterRpc(demand.beforeRpc("makeRemoteFile", exportArgs(SIM), v0));
        v0Answers.add(new IOException("v0 down"));
        assertThrows(IOException.class, () -> demand.poll(v0));
        assertTrue(demand.active());
    }

    @Test
    public void anExportNotHeardOfForTwoHoursIsNoLongerWaitedFor() throws IOException {
        demand.afterRpc(demand.beforeRpc("makeRemoteFile", exportArgs(SIM), v0));
        nanos.addAndGet(TimeUnit.MINUTES.toNanos(100));
        v0Answers.add(new MessageEvent[] {export(SIM, ExportProgressType.EXPORT_PROGRESS)});
        assertEquals(1, demand.poll(v0).length);
        nanos.addAndGet(TimeUnit.MINUTES.toNanos(100));
        assertTrue(demand.active(), "progress 100 min ago: still waited for");
        nanos.addAndGet(TimeUnit.MINUTES.toNanos(21));
        assertFalse(demand.active(), "silent for more than two hours: a lost event must not keep v0 polled forever");
        int reads = v0Reads;
        demand.poll(v0);
        assertEquals(reads, v0Reads);
    }

    @Test
    public void aDemandThatRanOutSkipsTheBacklogAgainWhenANewOneStarts() throws IOException {
        demand.afterRpc(demand.beforeRpc("makeRemoteFile", exportArgs(SIM), v0));
        v0Answers.add(new MessageEvent[] {export(SIM, ExportProgressType.EXPORT_COMPLETE)});
        assertEquals(1, demand.poll(v0).length);
        assertFalse(demand.active(), "completed: v0 is no longer read, and events pile up unread");
        int reads = v0Reads;
        v0Answers.add(new MessageEvent[] {export(SIM, ExportProgressType.EXPORT_COMPLETE)});   // a later run's
        demand.afterRpc(demand.beforeRpc("makeRemoteFile", exportArgs(SIM), v0));
        assertEquals(reads + 1, v0Reads, "the events since were skipped");
        assertTrue(demand.active());
    }

    @Test
    public void clearingForgetsEveryDemand() throws IOException {
        demand.beforeRpc("makeRemoteFile", exportArgs(SIM), v0);
        demand.beforeRpc("getTimeSeriesValues", timeSeriesArgs(VCDataJobID.createVCDataJobID(OWNER, true)), v0);
        assertTrue(demand.active());
        demand.clear();
        assertFalse(demand.active());
    }

    @Test
    public void aSecondDemandWhileOneIsOutstandingSkipsNoEvents() throws IOException {
        demand.afterRpc(demand.beforeRpc("makeRemoteFile", exportArgs(SIM), v0));
        int reads = v0Reads;
        ExportEvent progress = export(SIM, ExportProgressType.EXPORT_PROGRESS);
        v0Answers.add(new MessageEvent[] {progress});
        demand.afterRpc(demand.beforeRpc("makeRemoteFile", exportArgs(OTHER_SIM), v0));
        assertEquals(reads, v0Reads, "no backlog read: it would discard the first export's events");
        assertArrayEquals(new MessageEvent[] {progress}, demand.poll(v0));
    }
}
