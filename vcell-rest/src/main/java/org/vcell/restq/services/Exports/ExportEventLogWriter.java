package org.vcell.restq.services.Exports;

import java.sql.SQLException;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.LongSupplier;

import cbit.rmi.event.ExportEvent;
import cbit.vcell.export.server.ExportEnums.ExportProgressType;
import cbit.vcell.modeldb.AdminDBTopLevel;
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
 * the {@code export-job} row), beside the AMQP {@code client-status} message that v1's {@code /export/status} and v0
 * clients read, which is unchanged.
 *
 * <ul>
 *   <li><b>Owner:</b> the user who requested the export ({@link ExportEvent#getUser()}, the caller resolved when the
 *   request was accepted), never the simulation's owner: the requester need not own the simulation.</li>
 *   <li><b>Site:</b> this pod's site.</li>
 *   <li><b>Rate:</b> start, assembling, completion and failure always; progress at most once per
 *   {@link #PROGRESS_INTERVAL_MILLIS} per export job.</li>
 *   <li><b>Size:</b> the body is bounded to 4,000 bytes by {@link EventLogPayloads#exportJob}.</li>
 *   <li><b>Failure</b> never affects the export: an event that cannot be written is lost and logged at ERROR at most
 *   once a minute, as sched's lost events are (events are notifications; v1's export status still has it).</li>
 * </ul>
 * Each event is its own transaction ({@code AdminDBTopLevel.insertEvent}), written in the order the export reports
 * them (the controller's methods are synchronized).
 */
@ApplicationScoped
public class ExportEventLogWriter {

    private static final Logger lg = LogManager.getLogger(ExportEventLogWriter.class);

    /** Progress events of one export job are written at most this often (design §3.2: "at most every 10 s"). */
    static final long PROGRESS_INTERVAL_MILLIS = 10_000L;

    private final AdminDBTopLevel adminDBTopLevel;
    /** export job id → when its last progress event was written */
    private final Map<Long, Long> lastProgressMillis = new ConcurrentHashMap<>();
    private final AtomicLong lastErrorLogMillis = new AtomicLong(Long.MIN_VALUE);
    private final AtomicLong lostSinceLastLog = new AtomicLong(0);
    private volatile LongSupplier clockMillis = System::currentTimeMillis;

    public ExportEventLogWriter(AgroalConnectionFactory agroalConnectionFactory) throws SQLException {
        this.adminDBTopLevel = new AdminDBTopLevel(agroalConnectionFactory);
    }

    /** For tests: the clock the progress interval is measured with. */
    void setClockForTesting(LongSupplier clockMillis) {
        this.clockMillis = clockMillis;
    }

    /**
     * Writes the event, unless it is a progress event within the interval of the job's last one.
     *
     * @return true if an event row was written
     */
    public boolean write(ExportEvent event) {
        String subject = "exports/" + event.getJobID();
        try {
            ExportProgressType type = event.getEventType();
            long now = clockMillis.getAsLong();
            if (type == ExportProgressType.EXPORT_PROGRESS) {
                Long last = lastProgressMillis.get(event.getJobID());
                if (last != null && now - last < PROGRESS_INTERVAL_MILLIS) {
                    return false;
                }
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
            adminDBTopLevel.insertEvent(owner, VCellServerID.getSystemServerID(), ExportJobEvent.TYPE, subject, payload);
            if (type == ExportProgressType.EXPORT_PROGRESS) {
                lastProgressMillis.put(event.getJobID(), now);
            } else if (type == ExportProgressType.EXPORT_COMPLETE || type == ExportProgressType.EXPORT_FAILURE) {
                lastProgressMillis.remove(event.getJobID());
            }
            return true;
        } catch (Exception e) {
            if (event.getEventType() == ExportProgressType.EXPORT_COMPLETE || event.getEventType() == ExportProgressType.EXPORT_FAILURE) {
                lastProgressMillis.remove(event.getJobID());
            }
            lost(subject, e);
            return false;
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
