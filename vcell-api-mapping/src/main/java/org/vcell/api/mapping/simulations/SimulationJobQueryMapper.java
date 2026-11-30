package org.vcell.api.mapping.simulations;

import java.nio.charset.StandardCharsets;
import java.time.DateTimeException;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Base64;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

import org.vcell.api.dto.problem.FieldError;
import org.vcell.api.dto.simulations.JobState;
import org.vcell.api.dto.simulations.SimulationJobPage;
import org.vcell.api.dto.simulations.SimulationJobSummary;
import org.vcell.util.document.KeyValue;

import cbit.vcell.server.SimulationJobQuery;
import cbit.vcell.server.SimulationJobStatus.SchedulerStatus;

/**
 * The job queries' parameters and pages (docs/api-v2-run-control-design.md §2.6): request parameters to a domain
 * {@link SimulationJobQuery}, a result page to {@link SimulationJobPage}, and the opaque cursor between them.
 *
 * <p>Use {@link #validate} first; {@link #toDomain} assumes valid parameters. The query parameters arrive as text, so
 * that a malformed value is a {@code 400 validation-failed} naming the parameter (docs/api-style-guide.md §9), not a
 * framework error.
 *
 * <p><b>The cursor</b> encodes the last row's {@code (submitDate, id)}: the submit date as the database's local
 * wall-clock time and the job row's key. It is base64url text; clients never build or parse one (style §1.2). The
 * version prefix lets the encoding change later while old cursors are still refused cleanly.
 */
public final class SimulationJobQueryMapper {

    /** The request's parameters, as received. Admin-only ones are null on the own-jobs query. */
    public record Parameters(List<String> state, String submittedFrom, String submittedTo, String simulationId,
                             String hasData, String userId, String site, String computeHost, String taskId,
                             String limit, String cursor) {
    }

    static final String CURSOR_VERSION = "j1";
    private static final Pattern KEY = Pattern.compile("[1-9][0-9]{0,17}");
    private static final Pattern NON_NEGATIVE_INT = Pattern.compile("0|[1-9][0-9]{0,8}");

    private SimulationJobQueryMapper() {
    }

    /** The longest {@code site} or {@code computeHost} accepted (stored values are at most 20 and 255 characters). */
    public static final int MAX_TEXT_FILTER = 100;
    /** Dates outside these years are refused: the databases' date types and the cursor stay in a sane range. */
    static final int MIN_YEAR = 1970;
    static final int MAX_YEAR = 9999;

    /** One entry per invalid parameter; empty when the request is valid. Dates are checked in this JVM's zone too. */
    public static List<FieldError> validate(Parameters p) {
        return validate(p, ZoneId.systemDefault());
    }

    /** One entry per invalid parameter, with dates also checked as local times in {@code databaseZone}. */
    public static List<FieldError> validate(Parameters p, ZoneId databaseZone) {
        List<FieldError> errors = new ArrayList<>();
        if (p.state() != null) {
            for (String s : p.state()) {
                if (stateOf(s) == null) {
                    errors.add(new FieldError("state", FieldError.INVALID_VALUE,
                            "Not a job state: use waiting, queued, dispatched, running, completed, stopped or failed."));
                    break;
                }
            }
        }
        checkTime(errors, "submittedFrom", p.submittedFrom(), databaseZone);
        checkTime(errors, "submittedTo", p.submittedTo(), databaseZone);
        checkKey(errors, "simulationId", p.simulationId());
        checkKey(errors, "userId", p.userId());
        if (p.hasData() != null && !p.hasData().equalsIgnoreCase("true") && !p.hasData().equalsIgnoreCase("false")) {
            errors.add(new FieldError("hasData", FieldError.INVALID_VALUE, "Use true or false."));
        }
        checkText(errors, "site", p.site());
        checkText(errors, "computeHost", p.computeHost());
        if (p.taskId() != null && !NON_NEGATIVE_INT.matcher(p.taskId()).matches()) {
            errors.add(new FieldError("taskId", FieldError.INVALID_VALUE, "A task id is a whole number, 0 or more."));
        }
        if (p.limit() != null) {
            Integer limit = parseInt(p.limit());
            if (limit == null) {
                errors.add(new FieldError("limit", FieldError.INVALID_VALUE, "The limit is a whole number."));
            } else if (limit < 1 || limit > SimulationJobQuery.MAX_LIMIT) {
                errors.add(new FieldError("limit", FieldError.OUT_OF_RANGE,
                        "The limit is from 1 to " + SimulationJobQuery.MAX_LIMIT + "."));
            }
        }
        if (p.cursor() != null) {
            try {
                decodeCursor(p.cursor());
            } catch (IllegalArgumentException e) {
                errors.add(new FieldError("cursor", FieldError.INVALID_CURSOR,
                        "Not a cursor from this endpoint. Pass back nextCursor exactly as received, or omit it."));
            }
        }
        return errors;
    }

    /**
     * Valid parameters to a domain query, with times converted to the database's local wall-clock time in
     * {@code databaseZone}.
     *
     * @param owner the caller, for the own-jobs query (which has no {@code userId}); null for the administrators'
     *              query, which filters on {@code userId} if given
     * @throws IllegalArgumentException if the parameters are not valid (call {@link #validate} first)
     */
    public static SimulationJobQuery toDomain(Parameters p, KeyValue owner, ZoneId databaseZone) {
        if (!validate(p, databaseZone).isEmpty()) {
            throw new IllegalArgumentException("invalid job query parameters");
        }
        Set<SchedulerStatus> states = EnumSet.noneOf(SchedulerStatus.class);
        if (p.state() != null) {
            for (String s : p.state()) {
                states.add(SimulationJobMapper.toDomain(stateOf(s)));
            }
        }
        KeyValue ownerKey = owner != null ? owner : (p.userId() == null ? null : new KeyValue(p.userId()));
        return new SimulationJobQuery(
                ownerKey,
                states,
                p.submittedFrom() == null ? null : localTime(p.submittedFrom(), databaseZone),
                p.submittedTo() == null ? null : localTime(p.submittedTo(), databaseZone),
                p.simulationId() == null ? null : new KeyValue(p.simulationId()),
                p.hasData() == null ? null : Boolean.valueOf(p.hasData().toLowerCase()),
                p.site(),
                p.computeHost(),
                p.taskId() == null ? null : Integer.valueOf(p.taskId()),
                p.cursor() == null ? null : decodeCursor(p.cursor()),
                p.limit() == null ? SimulationJobQuery.DEFAULT_LIMIT : Integer.parseInt(p.limit()));
    }

    /** {@link #toDomain(Parameters, KeyValue, ZoneId)} in this JVM's zone, which the database's dates are read in. */
    public static SimulationJobQuery toDomain(Parameters p, KeyValue owner) {
        return toDomain(p, owner, ZoneId.systemDefault());
    }

    /**
     * A page to the wire.
     *
     * @param includeOwnerName true for the administrators' query only (design §2.2)
     */
    public static SimulationJobPage toDto(SimulationJobQuery.Page page, boolean includeOwnerName) {
        List<SimulationJobSummary> items = new ArrayList<>(page.rows().size());
        for (SimulationJobQuery.Row row : page.rows()) {
            if (row.run() == null) {
                throw new IllegalArgumentException("a row without its run (set it from Page.job0Tasks, design P5-1a)");
            }
            items.add(SimulationJobSummaryMapper.toDto(row.status(), row.run(), includeOwnerName));
        }
        SimulationJobQuery.Position next = page.next();
        return new SimulationJobPage(items, next == null ? null : encodeCursor(next));
    }

    // ------------------------------------------------------------------ the cursor

    /** The opaque cursor of a position. */
    static String encodeCursor(SimulationJobQuery.Position position) {
        String text = CURSOR_VERSION + "|" + position.submitDate() + "|" + position.jobKey();
        return Base64.getUrlEncoder().withoutPadding().encodeToString(text.getBytes(StandardCharsets.UTF_8));
    }

    /**
     * The position a cursor encodes.
     *
     * @throws IllegalArgumentException if it is not a cursor this mapper made
     */
    static SimulationJobQuery.Position decodeCursor(String cursor) {
        if (cursor.isEmpty() || cursor.length() > 200) {
            throw new IllegalArgumentException("bad cursor length");
        }
        String text = new String(Base64.getUrlDecoder().decode(cursor), StandardCharsets.UTF_8);
        String[] parts = text.split("\\|", -1);
        if (parts.length != 3 || !parts[0].equals(CURSOR_VERSION) || !KEY.matcher(parts[2]).matches()) {
            throw new IllegalArgumentException("not a job cursor");
        }
        LocalDateTime submitDate;
        try {
            submitDate = LocalDateTime.parse(parts[1]);
        } catch (DateTimeException e) {
            throw new IllegalArgumentException("bad cursor date", e);
        }
        if (!inRange(submitDate)) {
            throw new IllegalArgumentException("cursor date out of range");
        }
        return new SimulationJobQuery.Position(submitDate, new KeyValue(parts[2]));
    }

    // ------------------------------------------------------------------ helpers

    /**
     * The job state with this wire value, in any case; null for anything else, including "unknown" (never sent, never
     * accepted). Case is ignored because the generated Java client writes an enum query parameter with
     * {@code toString()}, which is the constant's name ({@code RUNNING}).
     */
    private static JobState stateOf(String wire) {
        JobState s = wire == null ? JobState.UNKNOWN : JobState.fromValue(wire.toLowerCase(Locale.ROOT));
        return s == JobState.UNKNOWN ? null : s;
    }

    private static LocalDateTime localTime(String rfc3339, ZoneId zone) {
        return LocalDateTime.ofInstant(OffsetDateTime.parse(rfc3339).toInstant(), zone);
    }

    /**
     * A date must parse, and both its UTC time and its local time in {@code zone}, rounded up to a whole second (the
     * databases keep whole seconds), must fall in years {@value #MIN_YEAR}–{@value #MAX_YEAR}.
     */
    private static void checkTime(List<FieldError> errors, String field, String value, ZoneId zone) {
        if (value == null) {
            return;
        }
        OffsetDateTime parsed;
        try {
            parsed = OffsetDateTime.parse(value);
        } catch (DateTimeException e) {
            errors.add(new FieldError(field, FieldError.INVALID_VALUE,
                    "Use an RFC 3339 date and time with an offset, for example 2026-11-30T14:05:00Z."));
            return;
        }
        boolean inRange;
        try {
            inRange = inRange(LocalDateTime.ofInstant(parsed.toInstant(), ZoneOffset.UTC))
                    && inRange(LocalDateTime.ofInstant(parsed.toInstant(), zone));
        } catch (DateTimeException | ArithmeticException e) {
            inRange = false;   // beyond what LocalDateTime can hold
        }
        if (!inRange) {
            errors.add(new FieldError(field, FieldError.OUT_OF_RANGE,
                    "Use a date in the years " + MIN_YEAR + " to " + MAX_YEAR + "."));
        }
    }

    /** True when {@code t}, rounded up to a whole second, is in years {@value #MIN_YEAR}–{@value #MAX_YEAR}. */
    private static boolean inRange(LocalDateTime t) {
        LocalDateTime floor = t.truncatedTo(ChronoUnit.SECONDS);
        LocalDateTime up = floor.equals(t) ? t : floor.plusSeconds(1);
        return floor.getYear() >= MIN_YEAR && up.getYear() <= MAX_YEAR;
    }

    private static void checkKey(List<FieldError> errors, String field, String value) {
        if (value != null && !KEY.matcher(value).matches()) {
            errors.add(new FieldError(field, FieldError.INVALID_VALUE, "An id is a positive whole number."));
        }
    }

    private static void checkText(List<FieldError> errors, String field, String value) {
        if (value != null && value.isBlank()) {
            errors.add(new FieldError(field, FieldError.INVALID_VALUE, "Omit the parameter instead of sending it empty."));
        } else if (value != null && value.length() > MAX_TEXT_FILTER) {
            errors.add(new FieldError(field, FieldError.TOO_LONG, "At most " + MAX_TEXT_FILTER + " characters."));
        }
    }

    private static Integer parseInt(String s) {
        try {
            return Integer.valueOf(s);
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
