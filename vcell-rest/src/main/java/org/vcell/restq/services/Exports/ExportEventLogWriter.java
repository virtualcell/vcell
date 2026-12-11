package org.vcell.restq.services.Exports;

import java.sql.SQLException;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.LongSupplier;

import cbit.rmi.event.ExportEvent;
import cbit.vcell.export.server.ExportEnums.ExportProgressType;
import cbit.vcell.modeldb.AdminDBTopLevel;
import jakarta.annotation.PreDestroy;
import jakarta.enterprise.context.ApplicationScoped;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.vcell.api.dto.events.ExportJobEvent;
import org.vcell.api.mapping.events.EventLogPayloads;
import org.vcell.restq.db.AgroalConnectionFactory;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.VCellServerID;

/**
 * Writes {@code export-job} events to {@code vc_eventlog} for the export pod (docs/api-v2-run-control-design.md §3.2,
 * the {@code export-job} row; §3.8), beside the AMQP {@code client-status} message that v1's {@code /export/status} and
 * v0 clients read, which is unchanged.
 *
 * <ul>
 *   <li><b>Owner:</b> the user who requested the export ({@link ExportEvent#getUser()}, the caller resolved when the
 *   request was accepted), never the simulation's owner: the requester need not own the simulation.</li>
 *   <li><b>Site:</b> this pod's site.</li>
 *   <li><b>Rate:</b> start, assembling, completion and failure always; progress at most once per
 *   {@link #PROGRESS_INTERVAL_MILLIS} per export job, measured when the event is handed over.</li>
 *   <li><b>Size:</b> the body is bounded to 4,000 bytes by {@link EventLogPayloads#exportJob}.</li>
 *   <li><b>Never in the export's way.</b> {@link #submit} only hands the event to one writer thread, which inserts the
 *   rows in hand-over order (so per-job order, and the order across jobs, are kept), each in its own transaction. The
 *   controller calls it inside its {@code synchronized} methods, so a slow or hanging database never holds the
 *   controller's lock. The hand-off queue is bounded ({@link #QUEUE_CAPACITY}); when it is full the event is dropped
 *   rather than the export blocked. A lost event is logged at ERROR at most once a minute, with a count; a database
 *   failure is not logged again by the database layer ({@code AdminDBTopLevel.insertEvent(..., false)}).</li>
 * </ul>
 */
@ApplicationScoped
public class ExportEventLogWriter {

    private static final Logger lg = LogManager.getLogger(ExportEventLogWriter.class);

    /** Progress events of one export job are written at most this often (design §3.2: "at most every 10 s"). */
    static final long PROGRESS_INTERVAL_MILLIS = 10_000L;
    /** Events waiting for the writer thread; beyond this, new ones are dropped (and counted as lost). */
    static final int QUEUE_CAPACITY = 10_000;

    /** Inserts one event row; the database by default, replaceable in tests. */
    @FunctionalInterface
    interface Inserter {
        void insert(KeyValue owner, VCellServerID site, String eventType, String subject, String payload) throws Exception;
    }

    private final ThreadPoolExecutor executor = new ThreadPoolExecutor(1, 1, 0L, TimeUnit.MILLISECONDS,
            new LinkedBlockingQueue<>(QUEUE_CAPACITY), r -> {
                Thread t = new Thread(r, "export-eventlog-writer");
                t.setDaemon(true);
                return t;
            });
    /** export job id → when its last progress event was handed over; touched by the writer thread only */
    private final Map<Long, Long> lastProgressMillis = new ConcurrentHashMap<>();
    private final AtomicLong lastErrorLogMillis = new AtomicLong(Long.MIN_VALUE);
    private final AtomicLong lostSinceLastLog = new AtomicLong(0);
    private volatile LongSupplier clockMillis = System::currentTimeMillis;
    private volatile Inserter inserter;
    /** v2 export jobs ({@link #trackV2Job}): their rows move with their events, on the writer thread. */
    private final java.util.Set<Long> v2Jobs = ConcurrentHashMap.newKeySet();

    @jakarta.inject.Inject
    ExportJobRowUpdater rowUpdater;

    /**
     * Marks {@code exportJobId} as a v2 export (docs/api-v2-exports-postprocessing-design.md §4.3): from now on each of
     * its events also moves its {@code vc_exportjob} row, until its completion or failure.
     */
    public void trackV2Job(long exportJobId) {
        v2Jobs.add(exportJobId);
    }

    public ExportEventLogWriter(AgroalConnectionFactory agroalConnectionFactory) throws SQLException {
        AdminDBTopLevel adminDBTopLevel = new AdminDBTopLevel(agroalConnectionFactory);
        this.inserter = (owner, site, type, subject, payload) -> adminDBTopLevel.insertEvent(owner, site, type, subject, payload, false);
    }

    @PreDestroy
    void shutdown() {
        executor.shutdown();
    }

    /** For tests: the clock the progress interval is measured with. */
    void setClockForTesting(LongSupplier clockMillis) {
        this.clockMillis = clockMillis;
    }

    /** For tests: what inserts a row (null restores the database). */
    void setInserterForTesting(Inserter testInserter, AgroalConnectionFactory agroalConnectionFactory) throws SQLException {
        if (testInserter != null) {
            this.inserter = testInserter;
        } else {
            AdminDBTopLevel adminDBTopLevel = new AdminDBTopLevel(agroalConnectionFactory);
            this.inserter = (owner, site, type, subject, payload) -> adminDBTopLevel.insertEvent(owner, site, type, subject, payload, false);
        }
    }

    /**
     * Hands the event to the writer thread and returns at once; never throws. Called inside the controller's lock.
     */
    public void submit(ExportEvent event) {
        long handedOverAt = clockMillis.getAsLong();
        try {
            executor.execute(() -> write(event, handedOverAt));
        } catch (RejectedExecutionException e) {
            lost("exports/" + event.getJobID(), e);   // queue full, or shutting down
        } catch (RuntimeException e) {
            lost("exports/" + event.getJobID(), e);
        }
    }

    /** For tests: waits until every event handed over so far has been written or lost. */
    boolean awaitIdleForTesting(Duration timeout) throws InterruptedException {
        CountDownLatch done = new CountDownLatch(1);
        executor.execute(done::countDown);
        return done.await(timeout.toMillis(), TimeUnit.MILLISECONDS);
    }

    /**
     * Writes the event on the writer thread, unless it is a progress event within the interval of the job's last one.
     *
     * @return true if an event row was written
     */
    boolean write(ExportEvent event, long handedOverAt) {
        String subject = "exports/" + event.getJobID();
        ExportProgressType type = event.getEventType();
        try {
            if (type == ExportProgressType.EXPORT_PROGRESS) {
                Long last = lastProgressMillis.get(event.getJobID());
                if (last != null && handedOverAt - last < PROGRESS_INTERVAL_MILLIS) {
                    return false;
                }
            }
            if (v2Jobs.contains(event.getJobID())) {
                updateRow(event);
            }
            KeyValue owner = event.getUser() == null ? null : event.getUser().getID();
            if (owner == null) {
                // an event with no owner would go to every user: never write one
                throw new IllegalArgumentException("export event without a requester key");
            }
            String payload = EventLogPayloads.exportJob(event);
            if (payload == null) {
                throw new IllegalArgumentException("export event body over " + EventLogPayloads.MAX_BYTES + " bytes");
            }
            inserter.insert(owner, VCellServerID.getSystemServerID(), ExportJobEvent.TYPE, subject, payload);
            if (type == ExportProgressType.EXPORT_PROGRESS) {
                lastProgressMillis.put(event.getJobID(), handedOverAt);
            }
            return true;
        } catch (Exception e) {
            lost(subject, e);
            return false;
        } finally {
            if (type == ExportProgressType.EXPORT_COMPLETE || type == ExportProgressType.EXPORT_FAILURE) {
                lastProgressMillis.remove(event.getJobID());
                v2Jobs.remove(event.getJobID());
            }
        }
    }

    /** Attempts at a final row update (completed, failed) before it is given up to the stale-job sweep. */
    static final int FINAL_UPDATE_ATTEMPTS = 3;

    /**
     * The row update of a v2 job; a failure is logged, never in the event's way. A final update is tried
     * {@value #FINAL_UPDATE_ATTEMPTS} times (a transient database error must not leave a finished export unfinished);
     * past that, the export pod's stale-job sweep fails the row.
     */
    private void updateRow(ExportEvent event) {
        ExportProgressType type = event.getEventType();
        boolean isFinal = type == ExportProgressType.EXPORT_COMPLETE || type == ExportProgressType.EXPORT_FAILURE;
        int attempts = isFinal ? FINAL_UPDATE_ATTEMPTS : 1;
        for (int attempt = 1; attempt <= attempts; attempt++) {
            try {
                rowUpdater.apply(event);
                return;
            } catch (Exception e) {
                lg.error("export job {}: its row was not updated for {} (attempt {} of {})", event.getJobID(), type,
                        attempt, attempts, e);
                if (attempt < attempts) {
                    try {
                        Thread.sleep(500L * attempt);
                    } catch (InterruptedException ie) {
                        Thread.currentThread().interrupt();
                        return;
                    }
                }
            }
        }
    }

    private void lost(String subject, Exception e) {
        long lost = lostSinceLastLog.incrementAndGet();
        long now = System.currentTimeMillis();
        long last = lastErrorLogMillis.get();
        if ((last == Long.MIN_VALUE || now - last >= 60_000L) && lastErrorLogMillis.compareAndSet(last, now)) {
            lostSinceLastLog.addAndGet(-lost);
            lg.error("event log: " + lost + " export event(s) lost since the last report (latest: " + subject
                    + "); the export itself is unaffected", e);
        } else if (lg.isDebugEnabled()) {
            lg.debug("event log: export event lost (" + subject + "): " + e);
        }
    }
}
