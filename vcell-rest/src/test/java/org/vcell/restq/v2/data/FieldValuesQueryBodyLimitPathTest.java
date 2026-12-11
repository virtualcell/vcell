package org.vcell.restq.v2.data;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/**
 * Which body limit a query path gets: the post-processing time-series query shares the time series' suffix, so the
 * filter checks it first (docs/api-v2-exports-postprocessing-design.md §5.3: 64 KB, {@code 413 request-too-large}, CD-106).
 */
@Tag("Fast")
public class FieldValuesQueryBodyLimitPathTest {

    static final String PP = "/api/v2/data/simulations/301/jobs/0/post-processing/time-series/query";
    static final String TS = "/api/v2/data/simulations/301/jobs/0/time-series/query";

    @Test
    public void thePostProcessingQueryIsItsOwn() {
        assertTrue(FieldValuesQueryBodyLimit.isPostProcessingQueryPath(PP));
        assertTrue(FieldValuesQueryBodyLimit.isPostProcessingQueryPath(PP + "/"));
        assertTrue(FieldValuesQueryBodyLimit.isPostProcessingQueryPath("/api/v2/data/simulations/301;x=1/jobs/0/post-processing/time-series/query"));
        // the reason for the order: the time series' check alone would take it
        assertTrue(FieldValuesQueryBodyLimit.isTimeSeriesQueryPath(PP));
        assertFalse(FieldValuesQueryBodyLimit.isPostProcessingQueryPath(TS));
        assertFalse(FieldValuesQueryBodyLimit.isPostProcessingQueryPath("/api/v2/data/field-data/1/post-processing/time-series/query"));
        assertFalse(FieldValuesQueryBodyLimit.isPostProcessingQueryPath(null));
    }
}
