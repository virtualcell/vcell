package org.vcell.api.messaging;

import java.io.IOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.LongSupplier;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.vcell.util.document.TimeSeriesJobSpec;
import org.vcell.util.document.VCDataJobID;

import cbit.rmi.event.DataJobEvent;
import cbit.rmi.event.ExportEvent;
import cbit.rmi.event.MessageEvent;
import cbit.vcell.export.server.ExportEnums.ExportProgressType;
import cbit.vcell.export.server.ExportSpecs;

/**
 * With the events switch on ({@value #PROPERTY}, docs/api-v2-identity-events-design.md §5.3, EV-1), a signed-in desktop
 * reads v0 {@code /events} <em>only while an RPC it sent is waiting for v0-only events</em>, and otherwise makes no v0
 * request at all. The v2 event log ({@code GET /api/v2/users/me/events}) is then the session's heartbeat and its only
 * steady feed.
 *
 * <p>Two RPCs still deliver something only through v0 events, because their v2 replacements are other groups' switches
 * and those may be off, or fall back to RPC for a case v2 does not serve:
 * <ul>
 *   <li><b>D16 {@code getTimeSeriesValues} as a background job</b>: the reply carries the result, but the progress bar
 *   is fed by {@code DATA_PROGRESS} events. v0 is read while the call is in flight, and only that job's
 *   {@link DataJobEvent}s are delivered.</li>
 *   <li><b>D17 {@code makeRemoteFile}</b> (every export but N5, until the export switch): the reply is empty, and the
 *   export's progress, completion (the download prompt) and failure arrive only as v0 {@link ExportEvent}s. v0 is read
 *   from the call until an {@code EXPORT_COMPLETE} or {@code EXPORT_FAILURE} for that dataset arrives, or until nothing
 *   was heard about it for {@link #EXPORT_IDLE_LIMIT} (a lost event must not keep the poll alive forever), also when
 *   the call failed (a transport failure may come after the server queued the export). Only export events for an
 *   outstanding export's dataset are delivered. The reply names no export job, so an export is matched by its dataset:
 *   if the same user exports the same dataset from two desktops at once, the first completion ends both waits.</li>
 * </ul>
 * Everything else v0 carries is left out: job events (v2 carries them), broadcasts (the v2 announcement carries
 * master-line notices; operators send both, EV-3), and events of exports this session did not start.
 *
 * <p><b>The backlog is skipped.</b> v0's cursor is a server timestamp shared by the whole process, starting at 0, and v0
 * keeps a day of events. Before the first read of a new demand (nothing outstanding until now), v0 is read once and its
 * answer discarded, so an export of the same dataset that completed earlier today is not taken for this one. If that read
 * fails, an export is <em>not sent</em> (an {@link IOException} before the RPC: v0 {@code /events} and {@code /rpc} are
 * the same api pod, so the RPC would most likely fail too; and discarding later could discard this export's own
 * completion). A background time series goes ahead: its job id is new, so no earlier event can be taken for its own, and
 * the first poll's read brings the cursor up to date. The cursor is current from a successful read until the demand
 * next runs out (events then pile up unread).
 *
 * <p><b>Locking.</b> v0 is read under {@code readLock} only; the demand's sets are updated under this object's monitor,
 * never held across a request. An RPC that needs no v0 events never waits on either. The read itself has a timeout
 * ({@code VCellApiClient.getEvents}).
 *
 * <p>With the switch off, none of this applies: the poll reads v0 on every pass, as before (the fallback).
 */
public final class V0EventsOnDemand {

    private static final Logger lg = LogManager.getLogger(V0EventsOnDemand.class);

    /**
     * The desktop's events switch: true, the signed-in desktop's heartbeat and steady feed are v2 events and v0 is read
     * only on demand; false (the default, the fallback), v0 {@code /events} is read on every poll and is the heartbeat.
     * Set per site by the installers (VCELL_EVENTS_V2_ENABLED).
     */
    public static final String PROPERTY = "vcell.desktop.eventsV2";

    /** How long an outstanding export is waited for with nothing heard about it before v0 is no longer read for it. */
    public static final Duration EXPORT_IDLE_LIMIT = Duration.ofMinutes(120);

    /** The longest an on-demand v0 read waits (to connect, and for each read). */
    public static final Duration READ_TIMEOUT = Duration.ofSeconds(30);

    /** The events switch, read on every call (the installer's vmoptions set it). */
    public static boolean v2OnlyFromProperty() {
        return Boolean.parseBoolean(System.getProperty(PROPERTY, "false"));
    }

    /** One read of v0 {@code /events} (advancing its cursor). */
    @FunctionalInterface
    public interface V0Reader {
        MessageEvent[] read() throws IOException;
    }

    /** What an RPC registered: handed back to {@link #afterRpc}. */
    public sealed interface Ticket permits DataJobTicket, ExportTicket {
    }

    record DataJobTicket(VCDataJobID jobID) implements Ticket {
    }

    static final class ExportTicket implements Ticket {
        final String dataIdString;
        long lastHeardNanos;

        ExportTicket(String dataIdString, long nowNanos) {
            this.dataIdString = dataIdString;
            this.lastHeardNanos = nowNanos;
        }
    }

    private final BooleanSupplier v2Only;
    private final LongSupplier nanoClock;
    private final Set<VCDataJobID> dataJobs = new HashSet<>();
    private final List<ExportTicket> exports = new ArrayList<>();
    /** Held while v0 is read (the shared timestamp cursor), never while waiting on this object's monitor. */
    private final Object readLock = new Object();
    /**
     * Every v0 event up to the cursor was read while some demand was outstanding (so none of them can be taken for a
     * new export's). Set by a successful read, cleared when the demand runs out. Guarded by readLock.
     */
    private boolean cursorCurrent = false;

    /** The switch from {@value #PROPERTY}, on the system clock. */
    public V0EventsOnDemand() {
        this(V0EventsOnDemand::v2OnlyFromProperty, System::nanoTime);
    }

    /** Tests: the switch and the monotonic clock (nanoseconds). */
    public V0EventsOnDemand(BooleanSupplier v2Only, LongSupplier nanoClock) {
        this.v2Only = Objects.requireNonNull(v2Only);
        this.nanoClock = Objects.requireNonNull(nanoClock);
    }

    /** Whether the events switch is on: v0 only on demand. */
    public boolean v2Only() {
        return v2Only.getAsBoolean();
    }

    /**
     * Before an RPC is sent: if it is one whose results arrive as v0 events (and the switch is on), v0 is read from now
     * until they have arrived. Starting from no demand, v0's backlog is read and discarded first.
     *
     * @return the ticket to pass to {@link #afterRpc}; null when the RPC needs no v0 events
     * @throws IOException an export whose backlog could not be skipped: the RPC must not be sent
     */
    public Ticket beforeRpc(String methodName, Object[] arguments, V0Reader v0) throws IOException {
        if (!v2Only()) {
            return null;
        }
        Ticket ticket = ticketFor(methodName, arguments);
        if (ticket == null) {
            return null;
        }
        synchronized (readLock) {
            boolean idle;
            synchronized (this) {
                expire();
                idle = dataJobs.isEmpty() && exports.isEmpty();
            }
            if (idle) {
                cursorCurrent = false;   // events since the last demand were not read
            }
            if (!cursorCurrent) {
                IOException failure = skipBacklog(v0);
                if (failure == null) {
                    cursorCurrent = true;
                } else if (ticket instanceof ExportTicket) {
                    throw new IOException("the export was not sent: the server's event service did not answer, so its"
                            + " completion could not be followed; try again (" + failure.getMessage() + ")", failure);
                }
            }
            synchronized (this) {
                if (ticket instanceof DataJobTicket dataJob) {
                    dataJobs.add(dataJob.jobID());
                } else {
                    exports.add((ExportTicket) ticket);
                }
            }
        }
        return ticket;
    }

    /**
     * After the RPC returned or failed. A data job's events are no longer wanted either way (the reply carries the
     * result); an export's are wanted until its completion or {@link #EXPORT_IDLE_LIMIT}, whether or not the call
     * succeeded (a failure on the way back may come after the server queued it).
     */
    public synchronized void afterRpc(Ticket ticket) {
        if (ticket instanceof DataJobTicket dataJob) {
            dataJobs.remove(dataJob.jobID());
        }
    }

    /** Whether v0 is to be read now. */
    public synchronized boolean active() {
        expire();
        return !dataJobs.isEmpty() || !exports.isEmpty();
    }

    /**
     * One poll: with nothing outstanding, no request and no events; otherwise one read of v0, of which only the
     * outstanding data jobs' and exports' events are returned.
     *
     * @throws IOException when v0 cannot be read; the demand stays (the next poll tries again)
     */
    public MessageEvent[] poll(V0Reader v0) throws IOException {
        synchronized (readLock) {
            if (!active()) {
                return new MessageEvent[0];
            }
            MessageEvent[] read = v0.read();
            cursorCurrent = true;
            // filtered under readLock: against the demand as it was when read (no export registers in between)
            return wanted(read);
        }
    }

    /** The events of one read that an outstanding data job or export waits for. */
    private synchronized MessageEvent[] wanted(MessageEvent[] read) {
        List<MessageEvent> wanted = new ArrayList<>();
        if (read != null) {
            for (MessageEvent event : read) {
                if (event instanceof DataJobEvent dataJob) {
                    if (dataJob.getVcDataJobID() != null && dataJobs.contains(dataJob.getVcDataJobID())) {
                        wanted.add(event);
                    }
                } else if (event instanceof ExportEvent export) {
                    if (heardOf(export)) {
                        wanted.add(event);
                    }
                }
                // job events (v2 carries them), broadcasts (the v2 announcement) and anything else: left out
            }
        }
        return wanted.toArray(new MessageEvent[0]);
    }

    /** Forgets every demand: a different user signed in, or the session signed out. */
    public void clear() {
        synchronized (readLock) {
            cursorCurrent = false;
            synchronized (this) {
                dataJobs.clear();
                exports.clear();
            }
        }
    }

    /** An export event for an outstanding export's dataset: refreshes it, and a final event ends it. */
    private boolean heardOf(ExportEvent export) {
        for (Iterator<ExportTicket> it = exports.iterator(); it.hasNext(); ) {
            ExportTicket ticket = it.next();
            if (Objects.equals(ticket.dataIdString, export.getDataIdString())) {
                ticket.lastHeardNanos = nanoClock.getAsLong();
                ExportProgressType type = export.getEventType();
                if (type == ExportProgressType.EXPORT_COMPLETE || type == ExportProgressType.EXPORT_FAILURE) {
                    it.remove();
                }
                return true;
            }
        }
        return false;
    }

    private void expire() {
        long now = nanoClock.getAsLong();
        long limit = EXPORT_IDLE_LIMIT.toNanos();
        for (Iterator<ExportTicket> it = exports.iterator(); it.hasNext(); ) {
            ExportTicket ticket = it.next();
            if (now - ticket.lastHeardNanos > limit) {
                lg.warn("events: nothing heard about the export of " + ticket.dataIdString + " for "
                        + EXPORT_IDLE_LIMIT.toMinutes() + " min; no longer reading v0 /events for it");
                it.remove();
            }
        }
    }

    /** Reads and discards v0's backlog; the failure if it could not be read, else null. */
    private IOException skipBacklog(V0Reader v0) {
        try {
            MessageEvent[] skipped = v0.read();
            if (lg.isDebugEnabled()) {
                lg.debug("events: skipped " + (skipped == null ? 0 : skipped.length) + " earlier v0 events");
            }
            return null;
        } catch (IOException | RuntimeException e) {
            lg.warn("events: reading v0 /events before an RPC that needs it failed (" + e.getMessage() + ")");
            return e instanceof IOException io ? io : new IOException(e.getMessage(), e);
        }
    }

    /** The ticket an RPC needs, or null: a background time-series job, or an export. */
    private Ticket ticketFor(String methodName, Object[] arguments) {
        if (arguments == null) {
            return null;
        }
        if ("getTimeSeriesValues".equals(methodName)) {
            for (Object argument : arguments) {
                if (argument instanceof TimeSeriesJobSpec spec && spec.getVcDataJobID() != null
                        && spec.getVcDataJobID().isBackgroundTask()) {
                    return new DataJobTicket(spec.getVcDataJobID());
                }
            }
        } else if ("makeRemoteFile".equals(methodName)) {
            for (Object argument : arguments) {
                if (argument instanceof ExportSpecs specs && specs.getVCDataIdentifier() != null) {
                    return new ExportTicket(specs.getVCDataIdentifier().getID(), nanoClock.getAsLong());
                }
            }
        }
        return null;
    }
}
