package org.vcell.restq.v2.simulations;

/**
 * The OpenAPI text shared by the two job queries, {@code GET /api/v2/users/me/simulation-jobs} and
 * {@code GET /api/v2/admin/simulation-jobs}, so their common parameters are documented identically.
 */
public final class SimulationJobQueryDocs {

    public static final String PAGING = " Newest first, by submit date and then by job; a page holds at most 'limit' "
            + "jobs (default 100, at most 500). To read the next page, pass the response's nextCursor as 'cursor' with "
            + "the same filters; nextCursor is null on the last page. A page can hold fewer jobs than 'limit', even none, "
            + "while nextCursor is not null (a stored job this server cannot read is left out), so page until nextCursor "
            + "is null. Paging is by position, not by offset, so jobs that "
            + "change state while you page are neither skipped nor repeated. Filters are combined with AND; a filter that "
            + "matches nothing gives an empty page, not an error.";

    public static final String STATE = "Only jobs in one of these states; repeat the parameter for several "
            + "(state=running&state=queued). Default: all states.";
    public static final String SUBMITTED_FROM = "Only jobs submitted at or after this time (RFC 3339, with an offset, in "
            + "the years 1970 to 9999). Submit times are kept in whole seconds.";
    public static final String SUBMITTED_TO = "Only jobs submitted at or before this time (RFC 3339, with an offset, in "
            + "the years 1970 to 9999).";
    public static final String SIMULATION_ID = "Only jobs of this simulation.";
    public static final String HAS_DATA = "Only jobs that have (true) or have not (false) written results that can be read.";
    // CD-84 (kept by the lead architect, 2026-12-10): the short-page rule is said on the parameters too
    public static final String LIMIT = "The most jobs on one page, from 1 to 500. A page can hold fewer, even none, and "
            + "still have a nextCursor: page until nextCursor is null.";
    public static final String CURSOR = "Where the page starts: the nextCursor of the previous page, exactly as "
            + "received, with the same filters. Omit for the first page. A short or empty page does not mean the "
            + "list has ended; a null nextCursor does.";

    public static final String VALIDATION = "Problem validation-failed, with errors[] naming each invalid parameter: "
            + "invalid-value (state, a date, an id, hasData, an empty site or computeHost), out-of-range (limit, or a date "
            + "outside the years 1970 to 9999), too-long (site or computeHost over 100 characters) or invalid-cursor "
            + "(cursor: not a cursor this endpoint issued for these filters).";

    private SimulationJobQueryDocs() {
    }
}
