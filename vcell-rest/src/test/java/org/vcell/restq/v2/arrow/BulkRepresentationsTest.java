package org.vcell.restq.v2.arrow;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.List;

import jakarta.ws.rs.core.MediaType;
import org.jboss.resteasy.reactive.common.util.ServerMediaType;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.vcell.restq.v2.arrow.BulkRepresentations.Form;

/**
 * {@code Accept} negotiation between JSON and Arrow (style guide §2.4 rule 3). The choice must be the one RESTEasy
 * Reactive makes for an endpoint producing {@code [application/json, Arrow]}, because the framework picks the writers by
 * its own negotiation (#2407 review): ties go to the server's order (JSON), {@code application/*} and {@code q=0} for the
 * framework's choice are 406.
 */
@Tag("Fast")
public class BulkRepresentationsTest {

    private static final String ARROW = "application/vnd.apache.arrow.stream";

    /** Headers that exercise ties, wildcards, qualities, exclusions and garbage. */
    public static final List<String> HEADERS = List.of("", "*/*", "application/*", "application/json", ARROW,
            ARROW + ", application/json", "application/json, " + ARROW, ARROW + ", */*", "*/*, " + ARROW,
            ARROW + ", application/json;q=0.5", "application/json;q=0.5, " + ARROW, ARROW + ";q=0.4, application/json;q=0.5",
            "application/*;q=0.1, " + ARROW, "*/*, application/json;q=0", "application/json;q=0, */*", ARROW + ";q=0, */*",
            "application/json;q=0, " + ARROW + ";q=0, */*", "text/csv", "text/csv, */*;q=0.1",
            "application/json, " + ARROW + ", application/problem+json", "not a media type", "application/json;q=0");

    @Test
    public void defaultsAndExplicitChoices() {
        assertEquals(Form.JSON, BulkRepresentations.choose(null));
        assertEquals(Form.JSON, BulkRepresentations.choose("*/*"));
        assertEquals(Form.JSON, BulkRepresentations.choose("application/json"));
        assertEquals(Form.ARROW, BulkRepresentations.choose(ARROW));
        assertEquals(Form.ARROW, BulkRepresentations.choose(ARROW + ", */*"));
        // the generated Java client: every type of the operation, JSON first
        assertEquals(Form.JSON, BulkRepresentations.choose("application/json, " + ARROW + ", application/problem+json"));
        // the hosted viewer (webapp-viewer ACCEPT_ARRAYS)
        assertEquals(Form.ARROW, BulkRepresentations.choose(ARROW + ", application/json;q=0.5"));
    }

    /**
     * At equal quality, as in RESTEasy Reactive: a named type before a wildcard, and between named types the server's
     * order, JSON first.
     */
    @Test
    public void aTieIsTheServersOrder() {
        assertEquals(Form.JSON, BulkRepresentations.choose(ARROW + ", application/json"));
        assertEquals(Form.ARROW, BulkRepresentations.choose("*/*, " + ARROW), "a named type ranks above a wildcard");
    }

    @Test
    public void qualityDecides() {
        assertEquals(Form.ARROW, BulkRepresentations.choose("application/json;q=0.5, " + ARROW));
        assertEquals(Form.JSON, BulkRepresentations.choose(ARROW + ";q=0.4, application/json;q=0.5"));
        assertEquals(Form.ARROW, BulkRepresentations.choose("application/*;q=0.1, " + ARROW));
    }

    /** What the framework would answer with something other than the two forms, or the client refused, is 406. */
    @Test
    public void whatTheFrameworkCannotAnswerAsAFormIs406() {
        assertNull(BulkRepresentations.choose("application/*"), "the framework negotiates application/octet-stream");
        assertNull(BulkRepresentations.choose("*/*, application/json;q=0"), "the framework would send the refused JSON");
        assertNull(BulkRepresentations.choose("application/json;q=0, */*"));
        assertNull(BulkRepresentations.choose("application/json;q=0, " + ARROW + ";q=0, */*"));
        assertNull(BulkRepresentations.choose("text/csv"), "the framework would fall back to JSON");
        assertNull(BulkRepresentations.choose("not a media type"));
        assertEquals(Form.JSON, BulkRepresentations.choose(ARROW + ";q=0, */*"));
    }

    /** The property that matters: every answer is the type the framework writes. */
    @Test
    public void everyChoiceIsTheFrameworksNegotiatedType() {
        ServerMediaType framework = new ServerMediaType(ServerMediaType.mediaTypesFromArray(BulkRepresentations.PRODUCES),
                "UTF-8", false);
        for (String header : HEADERS) {
            Form form = BulkRepresentations.choose(header);
            if (form == null) {
                continue;
            }
            MediaType key = framework.negotiateProduces(header.isEmpty() ? null : header).getKey();
            String expected = form == Form.JSON ? MediaType.APPLICATION_JSON : ARROW;
            assertEquals(expected, key.getType() + "/" + key.getSubtype(), "Accept: " + header);
        }
    }
}
