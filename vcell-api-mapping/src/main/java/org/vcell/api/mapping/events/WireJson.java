package org.vcell.api.mapping.events;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;

/**
 * The one JSON configuration of the /api/v2 records outside a Quarkus request: ISO-8601 dates, unknown fields ignored
 * (docs/api-style-guide.md §2.2). These are Quarkus's own defaults, so vcell-rest's mapper writes and reads the same
 * JSON; vcell-rest's {@code ObjectMapperCustomizer} applies {@link #configure} to its mapper as well, so the two
 * cannot drift. DTO enums tolerate unknown values on their own.
 *
 * <p>Sched serializes the {@code simulation-job} event body with {@link #MAPPER} (docs/sched-event-log-proposal.md
 * §3.4); vcell-rest reads it back.
 */
public final class WireJson {

    public static final ObjectMapper MAPPER = configure(new ObjectMapper());

    private WireJson() {
    }

    /** Applies the wire settings to {@code mapper} and returns it. */
    public static ObjectMapper configure(ObjectMapper mapper) {
        return mapper
                .registerModule(new JavaTimeModule())
                .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)
                .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES);
    }
}
