package org.vcell.api.mapping.events;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;

/**
 * A Jackson mapper set up as the server (Quarkus defaults) and the generated Java client are: ISO-8601 dates,
 * unknown fields ignored (docs/api-style-guide.md §2.2). DTO enums tolerate unknown values on their own.
 */
public final class WireJson {

    public static final ObjectMapper MAPPER = new ObjectMapper()
            .registerModule(new JavaTimeModule())
            .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)
            .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES);

    private WireJson() {
    }
}
