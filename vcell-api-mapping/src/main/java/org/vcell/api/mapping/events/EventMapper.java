package org.vcell.api.mapping.events;

import java.time.OffsetDateTime;

import org.vcell.api.dto.events.AnnouncementEvent;
import org.vcell.api.dto.events.Event;
import org.vcell.api.dto.events.ExportJobEvent;
import org.vcell.api.dto.events.ExportJobState;
import org.vcell.api.dto.events.SimulationJobEvent;
import org.vcell.api.dto.events.UnknownEvent;
import org.vcell.api.dto.simulations.JobState;
import org.vcell.api.mapping.simulations.SimulationJobMapper;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.User;

import cbit.rmi.event.ExportEvent;
import cbit.rmi.event.MessageData;
import cbit.rmi.event.MessageEvent;
import cbit.rmi.event.SimulationJobStatusEvent;
import cbit.rmi.event.VCellMessageEvent;
import cbit.vcell.export.server.ExportEnums.ExportProgressType;
import cbit.vcell.server.SimulationJobStatus;
import cbit.vcell.solver.Simulation;

/**
 * Maps event-log entries between the wire ({@link Event}) and the desktop's events ({@link MessageEvent}), in
 * both directions (docs/api-v2-run-control-design.md §3.6): {@code simulation-job} ↔
 * {@link SimulationJobStatusEvent}, {@code export-job} ↔ {@link ExportEvent}, {@code announcement} ↔ a
 * broadcast {@link VCellMessageEvent}.
 *
 * <p>The desktop feeds the domain events to the listeners v0 {@code /events} feeds today, unchanged. An event of
 * a type or state this client does not know maps to {@code null}, and the caller drops it.
 *
 * <p>Not on the wire, and so missing from a rebuilt event: a simulation job event's time point (no desktop
 * reader); an export event's human-readable export data (the desktop's local export history reads it; see
 * the step 4 PR for the open question).
 */
public final class EventMapper {

    private EventMapper() {
    }

    // ------------------------------------------------------------------ domain to wire

    /**
     * Domain to wire. Events go to the simulation's owner only (design §3.3), so compute host and batch job id
     * are included.
     *
     * @param run the run the job belongs to: job 0's run (design P5-1a). The event carries one job's status only, so
     *            the writer decides it from job 0's task (for job 0, its own {@code taskID >> 4}); it is not derived
     *            here from the job's own task, whose counter can differ from job 0's after a partial start
     */
    public static SimulationJobEvent toDto(SimulationJobStatusEvent event, int run, String eventId, OffsetDateTime occurredAt) {
        return new SimulationJobEvent(eventId, occurredAt,
                SimulationJobMapper.toDto(event.getJobStatus(), run, event.getProgress(), event.getEstimatedTime(), true));
    }

    /** Domain to wire. */
    public static ExportJobEvent toDto(ExportEvent event, String eventId, OffsetDateTime occurredAt) {
        return new ExportJobEvent(eventId, occurredAt,
                Long.toString(event.getJobID()),
                event.getDataKey() == null ? null : event.getDataKey().toString(),
                event.getDataIdString(),
                toDto(event.getEventType()),
                event.getProgress(),
                event.getFormat(),
                event.getLocation());
    }

    /** Domain to wire: a new announcement, or a cleared one ({@code message} null). */
    public static AnnouncementEvent announcement(String message, String eventId, OffsetDateTime occurredAt) {
        return new AnnouncementEvent(eventId, occurredAt, message);
    }

    /** Domain to wire. */
    public static ExportJobState toDto(ExportProgressType type) {
        return switch (type) {
            case EXPORT_START -> ExportJobState.STARTED;
            case EXPORT_ASSEMBLING -> ExportJobState.ASSEMBLING;
            case EXPORT_PROGRESS -> ExportJobState.PROGRESS;
            case EXPORT_COMPLETE -> ExportJobState.COMPLETED;
            case EXPORT_FAILURE -> ExportJobState.FAILED;
        };
    }

    // ------------------------------------------------------------------ wire to domain

    /**
     * Wire to domain, for the desktop. {@code caller} is the signed-in user, who owns every simulation and
     * export job event it receives (design §3.3).
     *
     * @return the domain event, or {@code null} for one this client ignores: an {@link UnknownEvent}, a job or
     *         export in a state this client does not know, or a cleared announcement (v0 sent nothing for it)
     */
    public static MessageEvent toDomain(Event event, User caller) {
        if (event instanceof SimulationJobEvent e) {
            return toDomain(e, caller);
        }
        if (event instanceof ExportJobEvent e) {
            return toDomain(e, caller);
        }
        if (event instanceof AnnouncementEvent e) {
            return toDomain(e);
        }
        return null;  // UnknownEvent, or null
    }

    /** Wire to domain; null for a job in a state this client does not know. */
    public static SimulationJobStatusEvent toDomain(SimulationJobEvent event, User owner) {
        if (event.job() == null || event.job().state() == JobState.UNKNOWN) {
            return null;
        }
        SimulationJobStatus jobStatus = SimulationJobMapper.toDomain(event.job(), owner);
        return new SimulationJobStatusEvent(EventMapper.class,
                Simulation.createSimulationID(jobStatus.getVCSimulationIdentifier().getSimulationKey()),
                jobStatus, event.job().progress(), event.job().estimatedDurationSeconds(), null, owner.getName());
    }

    /** Wire to domain; null for an export in a state this client does not know. */
    public static ExportEvent toDomain(ExportJobEvent event, User user) {
        ExportProgressType type = toDomain(event.state());
        if (type == null) {
            return null;
        }
        return new ExportEvent(EventMapper.class, Long.parseLong(event.exportJobId()), user, event.dataId(),
                event.simulationId() == null ? null : new KeyValue(event.simulationId()), type, event.format(),
                event.location(), event.progress());
    }

    /** Wire to domain: the broadcast v0 delivers; null for a cleared announcement. */
    public static VCellMessageEvent toDomain(AnnouncementEvent event) {
        if (event.message() == null) {
            return null;
        }
        return new VCellMessageEvent(EventMapper.class, event.eventId(), new MessageData(event.message()),
                VCellMessageEvent.VCELL_MESSAGEEVENT_TYPE_BROADCAST, null);
    }

    /** Wire to domain; null for {@link ExportJobState#UNKNOWN}. */
    public static ExportProgressType toDomain(ExportJobState state) {
        return switch (state) {
            case STARTED -> ExportProgressType.EXPORT_START;
            case ASSEMBLING -> ExportProgressType.EXPORT_ASSEMBLING;
            case PROGRESS -> ExportProgressType.EXPORT_PROGRESS;
            case COMPLETED -> ExportProgressType.EXPORT_COMPLETE;
            case FAILED -> ExportProgressType.EXPORT_FAILURE;
            case UNKNOWN -> null;
        };
    }
}
