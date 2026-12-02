package org.vcell.restq.v2.arrow;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.vcell.restq.v2.arrow.BulkRepresentations.Form;

/** {@code Accept} negotiation between JSON and Arrow (style guide §2.4 rule 3), including {@code q=0} exclusions. */
@Tag("Fast")
public class BulkRepresentationsTest {

    private static final String ARROW = "application/vnd.apache.arrow.stream";

    @Test
    public void defaultsAndExplicitChoices() {
        assertEquals(Form.JSON, BulkRepresentations.choose(null));
        assertEquals(Form.JSON, BulkRepresentations.choose("*/*"));
        assertEquals(Form.JSON, BulkRepresentations.choose("application/*"));
        assertEquals(Form.JSON, BulkRepresentations.choose("application/json"));
        assertEquals(Form.ARROW, BulkRepresentations.choose(ARROW));
        assertEquals(Form.ARROW, BulkRepresentations.choose(ARROW + ", application/json"));
        assertEquals(Form.ARROW, BulkRepresentations.choose(ARROW + ", */*"));
        // the generated Java client: every type of the operation, JSON first
        assertEquals(Form.JSON, BulkRepresentations.choose("application/json, " + ARROW + ", application/problem+json"));
    }

    @Test
    public void qualityDecides() {
        assertEquals(Form.ARROW, BulkRepresentations.choose("application/json;q=0.5, " + ARROW));
        assertEquals(Form.JSON, BulkRepresentations.choose(ARROW + ";q=0.4, application/json;q=0.5"));
        assertEquals(Form.ARROW, BulkRepresentations.choose("application/*;q=0.1, " + ARROW));
    }

    @Test
    public void qZeroExcludesAFormEvenBehindAWildcard() {
        assertEquals(Form.ARROW, BulkRepresentations.choose("*/*, application/json;q=0"));
        assertEquals(Form.ARROW, BulkRepresentations.choose("application/json;q=0, */*"));
        assertEquals(Form.JSON, BulkRepresentations.choose(ARROW + ";q=0, */*"));
        assertNull(BulkRepresentations.choose("application/json;q=0, " + ARROW + ";q=0, */*"));
        assertNull(BulkRepresentations.choose("text/csv"));
    }
}
