package org.vcell.restq.v2.problems;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import jakarta.ws.rs.core.Response;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.vcell.api.dto.problem.ProblemType;

/**
 * A transient {@code 503} carries {@code Retry-After} (docs/api-v2-dataset-metadata-design.md §2.4, §3.3): the problem
 * response keeps its status, type and body, and gains the header.
 */
@Tag("Fast")
public class ServiceUnavailableResponseTest {

    @Test
    public void theResponseGainsRetryAfter() {
        Response problem = Response.status(503).type("application/problem+json").entity("body").build();
        Response response = ProblemResponses.withRetryAfter(problem, 30);
        assertEquals(503, response.getStatus());
        assertEquals("30", response.getHeaderString("Retry-After"));
        assertEquals("application/problem+json", response.getHeaderString("Content-Type"));
        assertEquals("body", response.getEntity());
    }

    @Test
    public void theExceptionIsAServiceUnavailableProblem() {
        ServiceUnavailableException e = new ServiceUnavailableException("busy", 30, null);
        assertEquals(ProblemType.SERVICE_UNAVAILABLE, e.type());
        assertEquals(503, e.type().status());
        assertEquals(30, e.retryAfterSeconds());
        assertThrows(IllegalArgumentException.class, () -> new ServiceUnavailableException("busy", 0, null));
    }
}
