package org.vcell.api.mapping.events;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.core.JsonProcessingException;
import org.vcell.api.dto.events.AnnouncementEvent;
import org.vcell.api.dto.events.Event;
import org.vcell.api.dto.events.ExportJobEvent;
import org.vcell.api.dto.events.ExportJobState;
import org.vcell.api.dto.events.SimulationJobEvent;
import org.vcell.api.dto.simulations.SimulationJob;

import cbit.rmi.event.ExportEvent;

/**
 * The stored form of an event-log entry ({@code vc_eventlog.payload}) and the wire {@link Event} rebuilt from it
 * (docs/sched-event-log-proposal.md §3.1, §3.4; docs/api-v2-run-control-design.md §3.3).
 *
 * <p>A payload is the event's <b>body</b> as JSON, without its envelope: {@code type}, {@code eventId} and
 * {@code occurredAt} are the row's {@code eventType}, {@code id} and {@code insertDate}, so the wire format is always
 * produced by the reader. Bodies by type:
 * <ul>
 *   <li>{@code simulation-job}: the {@link SimulationJob} record (written by sched, step 3b);</li>
 *   <li>{@code export-job}: {@link ExportJobEvent}'s members after {@code occurredAt} ({@link #exportJob});</li>
 *   <li>{@code announcement}: {@code {"message": "..."}}, or {@code {}} for a cleared one ({@link #announcement}).</li>
 * </ul>
 * A field added later is simply absent from older rows; unknown fields are ignored ({@link WireJson}).
 *
 * <p><b>4,000 bytes, as stored.</b> {@code payload} is {@code VARCHAR2(4000)}, and the shared Oracle database is
 * Windows-1252 (docs/database-design-patterns.md, "Character set"), so the store writes every payload as pure ASCII,
 * each character above U+007F escaped as {@code \}{@code uXXXX} (vcell-server's {@code AsciiStoredText.json}; a JSON
 * parser reads the same strings back). It refuses a payload whose stored form is over {@link #MAX_BYTES} bytes, which
 * {@link #storedLength} measures here. The writers here bound theirs: {@link #exportJob} by shortening its free text;
 * an {@link #announcement} is refused before it is stored when it does not fit ({@code AnnouncementMapper}).
 */
public final class EventLogPayloads {

    /** The longest payload the store accepts, in bytes of its stored (ASCII) form ({@code vc_eventlog.payload VARCHAR2(4000)}). */
    public static final int MAX_BYTES = 4000;

    /** An export-job event's {@code location} is cut to this many characters when the body would not fit otherwise. */
    static final int LOCATION_FALLBACK_CHARS = 1000;

    private EventLogPayloads() {
    }

    // ------------------------------------------------------------------ writers

    /**
     * The stored body of an {@code export-job} event, at most {@link #MAX_BYTES} bytes as stored ({@link #fits}).
     * {@code location} is the free text of the event (a download URL when completed; the error message when failed),
     * so it is what gives way if the body is too long: first cut to {@value #LOCATION_FALLBACK_CHARS} characters, then
     * halved while longer than 16 (text outside ASCII is 6 bytes a character as stored), then left out, then the data
     * id is left out too.
     *
     * @return the JSON body, or null if even the shortest form is over the limit (not possible with the fields of an
     *         {@link ExportEvent} as they are, whose other members are short identifiers)
     */
    public static String exportJob(ExportEvent event) {
        ExportJobEvent dto = EventMapper.toDto(event, null, null);
        ExportJobBody body = new ExportJobBody(dto.exportJobId(), dto.simulationId(), dto.dataId(), dto.state(),
                dto.progress(), dto.format(), dto.location());
        String json = write(body);
        if (fits(json)) {
            return json;
        }
        if (body.location() != null) {
            for (int chars = Math.min(LOCATION_FALLBACK_CHARS, body.location().length() - 1); chars > 16; chars /= 2) {
                json = write(body.withLocation(cut(body.location(), chars)));
                if (fits(json)) {
                    return json;
                }
            }
        }
        body = body.withLocation(null);
        json = write(body);
        if (fits(json)) {
            return json;
        }
        json = write(new ExportJobBody(body.exportJobId(), body.simulationId(), null, body.state(), body.progress(),
                body.format(), null));
        return fits(json) ? json : null;
    }

    /**
     * The stored body of an {@code announcement} event: the new message, or {@code {}} when it was cleared (null).
     * {@code AnnouncementMapper.validate} refuses a message whose body would not {@link #fits fit}.
     */
    public static String announcement(String message) {
        return write(new AnnouncementBody(message));
    }

    /** True if {@code payload}'s stored form ({@link #storedLength}) is at most {@link #MAX_BYTES} bytes. */
    public static boolean fits(String payload) {
        return payload != null && storedLength(payload) <= MAX_BYTES;
    }

    /**
     * The length, in characters and so in bytes, of a JSON text as the store writes it: ASCII, each character above
     * U+007F as a six-character {@code \}{@code uXXXX} escape (one per UTF-16 unit). Equal to the length of
     * vcell-server's {@code AsciiStoredText.json(json)}, which {@code EventLogDbDriver} applies.
     */
    public static int storedLength(String json) {
        int n = 0;
        for (int i = 0; i < json.length(); i++) {
            n += json.charAt(i) > 0x7F ? 6 : 1;
        }
        return n;
    }

    // ------------------------------------------------------------------ reader

    /**
     * The wire event of a stored row.
     *
     * @param eventType  the row's {@code eventType}
     * @param eventId    the row's id
     * @param insertDate the row's {@code insertDate}, sent as {@code occurredAt} (UTC)
     * @param payload    the row's body
     * @return the event, or null for an {@code eventType} this server does not know (a newer writer's row), which the
     *         reader leaves out
     * @throws IllegalArgumentException if the payload cannot be read as the body of its type
     */
    public static Event toEvent(String eventType, String eventId, Instant insertDate, String payload) {
        OffsetDateTime occurredAt = insertDate == null ? null : insertDate.atOffset(ZoneOffset.UTC);
        try {
            if (SimulationJobEvent.TYPE.equals(eventType)) {
                SimulationJob job = WireJson.MAPPER.readValue(payload, SimulationJob.class);
                if (job == null) {
                    throw new IllegalArgumentException("empty simulation-job payload");
                }
                return new SimulationJobEvent(eventId, occurredAt, job);
            }
            if (ExportJobEvent.TYPE.equals(eventType)) {
                ExportJobBody b = WireJson.MAPPER.readValue(payload, ExportJobBody.class);
                if (b == null || b.exportJobId() == null || b.state() == null) {
                    throw new IllegalArgumentException("incomplete export-job payload");
                }
                return new ExportJobEvent(eventId, occurredAt, b.exportJobId(), b.simulationId(), b.dataId(), b.state(),
                        b.progress(), b.format(), b.location());
            }
            if (AnnouncementEvent.TYPE.equals(eventType)) {
                AnnouncementBody b = WireJson.MAPPER.readValue(payload, AnnouncementBody.class);
                return new AnnouncementEvent(eventId, occurredAt, b == null ? null : b.message());
            }
        } catch (JsonProcessingException e) {
            throw new IllegalArgumentException("unreadable " + eventType + " payload", e);
        }
        return null;
    }

    // ------------------------------------------------------------------ helpers

    /** The first {@code chars} characters of {@code s}, one fewer if that would split a surrogate pair. */
    static String cut(String s, int chars) {
        int end = Character.isHighSurrogate(s.charAt(chars - 1)) ? chars - 1 : chars;
        return s.substring(0, end);
    }

    private static String write(Object body) {
        try {
            return WireJson.MAPPER.writeValueAsString(body);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("cannot write an event body", e);
        }
    }

    /** The body of an {@code export-job} event: {@link ExportJobEvent} without its envelope. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    record ExportJobBody(String exportJobId, String simulationId, String dataId, ExportJobState state, Double progress,
                         String format, String location) {
        ExportJobBody withLocation(String newLocation) {
            return new ExportJobBody(exportJobId, simulationId, dataId, state, progress, format, newLocation);
        }
    }

    /** The body of an {@code announcement} event: the new message, null (absent) when cleared. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    record AnnouncementBody(String message) {
    }
}
