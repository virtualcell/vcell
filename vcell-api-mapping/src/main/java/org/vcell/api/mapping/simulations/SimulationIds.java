package org.vcell.api.mapping.simulations;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

import org.vcell.api.dto.problem.FieldError;

/**
 * The identifiers in run-control paths (docs/api-v2-run-control-design.md §2.1): a simulation id and a run request
 * id are database keys, decimal digits; a run id is a task id's user counter ({@code taskId >> 4}), a non-negative
 * {@code int}. Ids are strings on the wire (style §2.1 rule 2), so a malformed one is a validation problem, never a
 * server error.
 */
public final class SimulationIds {

    /** The path parameter that holds a run id; every other id validated here is a database key. */
    public static final String RUN_ID = "runId";

    /**
     * The path parameter that holds a job index (dataset-metadata design §2.4): a parameter scan index, of a run id's
     * form (a non-negative {@code int}).
     */
    public static final String JOB_INDEX = "jobIndex";

    private static final Pattern KEY = Pattern.compile("[1-9][0-9]{0,17}");
    private static final Pattern RUN = Pattern.compile("0|[1-9][0-9]{0,8}");

    private SimulationIds() {
    }

    /** True for a database key: 1 to 18 decimal digits, no leading zero (so it fits a {@code long}). */
    public static boolean isKey(String value) {
        return value != null && KEY.matcher(value).matches();
    }

    /** True for a run id: 0, or up to 9 decimal digits with no leading zero (so it fits an {@code int}). */
    public static boolean isRunId(String value) {
        return value != null && RUN.matcher(value).matches();
    }

    /**
     * The field errors of path ids, given as name-value pairs ({@code "simulationId", "123", "runId", "4"}): each is
     * a database key, except {@value #RUN_ID} and {@value #JOB_INDEX}, which are of a run id's form. Empty when all are
     * valid.
     */
    public static List<FieldError> validate(String... namesAndValues) {
        if (namesAndValues.length % 2 != 0) {
            throw new IllegalArgumentException("names and values come in pairs");
        }
        List<FieldError> errors = new ArrayList<>();
        for (int i = 0; i < namesAndValues.length; i += 2) {
            String name = namesAndValues[i];
            String value = namesAndValues[i + 1];
            boolean run = RUN_ID.equals(name);
            boolean job = JOB_INDEX.equals(name);
            if (run || job ? !isRunId(value) : !isKey(value)) {
                errors.add(new FieldError(name, FieldError.INVALID_ID, run
                        ? "A run id is a non-negative whole number, such as 0 or 3."
                        : job ? "A job index is a non-negative whole number, such as 0 or 3."
                        : "An id is a positive whole number, such as 301234567."));
            }
        }
        return errors;
    }
}
