package org.vcell.api.mapping.simulations;

import java.time.DateTimeException;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.format.ResolverStyle;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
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
 * <p><b>The cursor's position</b> is the last read row's {@code (submitDate, id)}: the submit date as the database's
 * local wall-clock time and the job row's key, as fixed-width text with a version prefix ({@link #encodeCursor}). The
 * server seals that text before it leaves (vcell-rest's {@code CursorCodec}: opaque and integrity-protected), bound to
 * the listing ({@link #cursorContext}: the endpoint, the owner and the filters), so clients never see, build or parse
 * it, and a cursor of another listing does not open. A position is not a permission: the owner comes from the caller.
 */
public final class SimulationJobQueryMapper {

    /**
     * The request's parameters, as received. Admin-only ones are null on the own-jobs query. The cursor is not among
     * them: the server opens it ({@link #decodeCursor} of the sealed text) and passes its position to {@link #toDomain}.
     */
    public record Parameters(List<String> state, String submittedFrom, String submittedTo, String simulationId,
                             String hasData, String userId, String site, String computeHost, String taskId,
                             String limit) {
    }

    static final String CURSOR_VERSION = "j2";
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
        return errors;
    }

    /** The error for a cursor this server did not issue for this listing (checked where it is opened). */
    public static FieldError invalidCursor() {
        return new FieldError("cursor", FieldError.INVALID_CURSOR,
                "Not a cursor from this endpoint with these filters. Pass back nextCursor exactly as received, with the "
                        + "same filters, or omit it.");
    }

    /**
     * Valid parameters to a domain query, with times converted to the database's local wall-clock time in
     * {@code databaseZone}.
     *
     * @param owner the caller, for the own-jobs query (which has no {@code userId}); null for the administrators'
     *              query, which filters on {@code userId} if given
     * @param after the opened cursor's position; null for the first page
     * @throws IllegalArgumentException if the parameters are not valid (call {@link #validate} first)
     */
    public static SimulationJobQuery toDomain(Parameters p, KeyValue owner, ZoneId databaseZone, SimulationJobQuery.Position after) {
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
                after,
                p.limit() == null ? SimulationJobQuery.DEFAULT_LIMIT : Integer.parseInt(p.limit()));
    }

    /** {@link #toDomain(Parameters, KeyValue, ZoneId, SimulationJobQuery.Position)} in this JVM's zone, which the database's dates are read in. */
    public static SimulationJobQuery toDomain(Parameters p, KeyValue owner, SimulationJobQuery.Position after) {
        return toDomain(p, owner, ZoneId.systemDefault(), after);
    }

    /**
     * A page to the wire.
     *
     * @param includeOwnerName true for the administrators' query only (design §2.2)
     * @param nextCursor       the sealed cursor of {@code page.next()} ({@link #encodeCursor}, sealed by the server);
     *                         null exactly when {@code page.next()} is null
     */
    public static SimulationJobPage toDto(SimulationJobQuery.Page page, boolean includeOwnerName, String nextCursor) {
        if ((page.next() == null) != (nextCursor == null)) {
            throw new IllegalArgumentException("a next cursor exactly when the page has a next position");
        }
        List<SimulationJobSummary> items = new ArrayList<>(page.rows().size());
        for (SimulationJobQuery.Row row : page.rows()) {
            if (row.run() == null) {
                throw new IllegalArgumentException("a row without its run (set it from Page.job0Tasks, design P5-1a)");
            }
            items.add(SimulationJobSummaryMapper.toDto(row.status(), row.run(), includeOwnerName));
        }
        return new SimulationJobPage(items, nextCursor);
    }

    // ------------------------------------------------------------------ the cursor

    private static final DateTimeFormatter DATE =
            DateTimeFormatter.ofPattern("uuuu-MM-dd'T'HH:mm:ss.SSSSSS", Locale.ROOT).withResolverStyle(ResolverStyle.STRICT);
    /** The only form {@link #decodeCursor} accepts. */
    private static final Pattern FORM = Pattern.compile("j2\\|(\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}\\.\\d{6})\\|(\\d{19})");
    private static final int MAX_CURSOR_TEXT = 100;

    /**
     * The text of a position, which the server seals into the cursor. Fixed width, so every sealed cursor has the same
     * length: {@code j2|uuuu-MM-dd'T'HH:mm:ss.SSSSSS|<19 digits>}. Microseconds are the finest the databases keep.
     *
     * @throws IllegalArgumentException for a date outside the years {@value #MIN_YEAR}–{@value #MAX_YEAR} or finer
     *                                  than a microsecond, or a key that is not positive
     */
    public static String encodeCursor(SimulationJobQuery.Position position) {
        LocalDateTime t = position.submitDate();
        boolean holdable;
        try {
            holdable = t.getNano() % 1000 == 0 && inRange(t);
        } catch (DateTimeException e) {
            holdable = false;   // at the ends of LocalDateTime's range (PostgreSQL's ±infinity reads as MIN/MAX)
        }
        if (!holdable) {
            throw new IllegalArgumentException("a cursor date is whole microseconds in the years " + MIN_YEAR + " to "
                    + MAX_YEAR + ": " + t);
        }
        String key = position.jobKey().toString();
        if (!KEY.matcher(key).matches()) {
            throw new IllegalArgumentException("a cursor key is positive: " + key);
        }
        return CURSOR_VERSION + "|" + t.format(DATE) + "|" + String.format(Locale.ROOT, "%019d", Long.parseLong(key));
    }

    /**
     * The position in a cursor's opened text.
     *
     * @throws IllegalArgumentException if it is not a position this mapper wrote
     */
    public static SimulationJobQuery.Position decodeCursor(String text) {
        if (text == null || text.isEmpty() || text.length() > MAX_CURSOR_TEXT) {
            throw new IllegalArgumentException("bad cursor length");
        }
        Matcher m = FORM.matcher(text);
        if (!m.matches()) {
            throw new IllegalArgumentException("not a job cursor");
        }
        LocalDateTime submitDate;
        long key;
        try {
            submitDate = LocalDateTime.parse(m.group(1), DATE);
            key = Long.parseLong(m.group(2));
        } catch (DateTimeException | NumberFormatException e) {
            throw new IllegalArgumentException("bad cursor value", e);
        }
        if (!inRange(submitDate) || key < 1) {
            throw new IllegalArgumentException("cursor value out of range");
        }
        return new SimulationJobQuery.Position(submitDate, new KeyValue(Long.toString(key)));
    }

    /**
     * The listing a cursor is bound to: the endpoint (own jobs or every user's), the owner and every filter of
     * {@code query}; not its {@code limit} (a client may change the page size between pages) nor its position. Text
     * values are length-prefixed, and site and compute host are case-folded, as the query compares them.
     */
    public static String cursorContext(SimulationJobQuery query, boolean administratorsListing) {
        return "simulation-jobs|" + (administratorsListing ? "admin" : "own")
                + "|owner=" + orDash(query.ownerKey())
                + "|states=" + String.join(",", query.states().stream()
                .map(s -> Integer.toString(s.getDatabaseNumber())).sorted().toList())
                + "|from=" + orDash(query.submittedFrom())
                + "|to=" + orDash(query.submittedTo())
                + "|simulation=" + orDash(query.simulationKey())
                + "|hasData=" + orDash(query.hasData())
                + "|site=" + lengthPrefixed(query.site() == null ? null : query.site().toUpperCase(Locale.ROOT))
                + "|host=" + lengthPrefixed(query.computeHost() == null ? null : query.computeHost().toLowerCase(Locale.ROOT))
                + "|task=" + orDash(query.taskId());
    }

    private static String orDash(Object value) {
        return value == null ? "-" : value.toString();
    }

    private static String lengthPrefixed(String value) {
        return value == null ? "-" : value.length() + ":" + value;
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
