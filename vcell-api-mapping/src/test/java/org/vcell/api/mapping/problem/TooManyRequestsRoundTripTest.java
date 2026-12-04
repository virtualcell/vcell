package org.vcell.api.mapping.problem;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.vcell.api.dto.problem.Problem;
import org.vcell.api.dto.problem.ProblemType;
import org.vcell.util.DataAccessException;

/**
 * The {@code too-many-requests} problem type end to end on the mapping side (docs/api-v2-anonymous-limits-design.md
 * §3.5, §6.1 row 1): the server's mapping builds the body, the body goes over the wire as JSON, the desktop reads it
 * back and {@link ProblemMapper} turns it into the exception the desktop shows ("the server is busy").
 */
@Tag("Fast")
public class TooManyRequestsRoundTripTest {

    private static final ObjectMapper JSON = new ObjectMapper()
            .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, true);

    @Test
    public void serverBodyReachesTheDesktopAsServerBusy() throws Exception {
        Problem sent = ProblemMapper.tooManyRequests("Too many requests from your address without sign-in. Wait and "
                + "retry, or sign in.", Problem.REASON_RATE, "/api/v2/data/simulations/1/jobs/0/info", "req-12345678");
        String wire = JSON.writeValueAsString(sent);

        JsonNode body = JSON.readTree(wire);
        assertEquals("/api/problems/too-many-requests", body.get("type").asText());
        assertEquals(429, body.get("status").asInt());
        assertEquals("rate", body.get("reason").asText());
        assertFalse(body.has("cursor"), "no cursor member on a 429: " + wire);
        assertFalse(body.has("errors"), wire);

        Problem received = JSON.readValue(wire, Problem.class);
        assertEquals(sent, received);
        assertEquals(ProblemType.TOO_MANY_REQUESTS, ProblemType.fromType(received.type()));

        Exception shown = ProblemMapper.toDomainException(received);
        assertEquals(DataAccessException.class, shown.getClass());
        assertEquals(ProblemMapper.SERVER_BUSY, shown.getMessage());
    }

    @Test
    public void everyReasonSurvivesTheWire() throws Exception {
        for (String reason : new String[]{Problem.REASON_RATE, Problem.REASON_HOURLY, Problem.REASON_CONCURRENCY}) {
            Problem p = ProblemMapper.tooManyRequests("d", reason, null, null);
            assertEquals(reason, JSON.readValue(JSON.writeValueAsString(p), Problem.class).reason());
        }
    }

    @Test
    public void aFramework429IsTooManyRequestsAndOtherProblemsCarryNoReason() {
        Problem framework = ProblemMapper.forStatus(429, "Too Many Requests", "/api/v1/x", null);
        assertEquals(ProblemType.TOO_MANY_REQUESTS.type(), framework.type());
        assertEquals(ProblemMapper.SERVER_BUSY, ProblemMapper.toDomainException(framework).getMessage());
        assertNull(ProblemMapper.problem(ProblemType.SERVICE_UNAVAILABLE, null, null, null, null).reason());
    }

    @Test
    public void theControlAServiceUnavailableProblemIsNotReportedAsBusy() throws Exception {
        // the pod's anonymous capacity answers 503 (D20-7): shown at once with its own detail, not as "busy"
        Problem p = ProblemMapper.problem(ProblemType.SERVICE_UNAVAILABLE,
                "The server is busy serving visitors who are not signed in. Try again shortly, or sign in.",
                "/api/v2/data/x", "req-12345678", null);
        Exception shown = ProblemMapper.toDomainException(JSON.readValue(JSON.writeValueAsString(p), Problem.class));
        assertEquals(DataAccessException.class, shown.getClass());
        assertTrue(shown.getMessage().contains("visitors who are not signed in"), shown.getMessage());
        assertFalse(ProblemMapper.SERVER_BUSY.equals(shown.getMessage()));
    }
}
