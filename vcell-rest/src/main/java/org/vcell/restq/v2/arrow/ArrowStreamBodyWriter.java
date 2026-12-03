package org.vcell.restq.v2.arrow;

import java.io.IOException;
import java.io.OutputStream;
import java.lang.annotation.Annotation;
import java.lang.reflect.Type;

import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.MultivaluedMap;
import jakarta.ws.rs.ext.MessageBodyWriter;
import jakarta.ws.rs.ext.Provider;
import org.vcell.api.mapping.arrow.ArrowMemoryExhaustedException;
import org.vcell.api.mapping.arrow.ArrowStream;
import org.vcell.restq.v2.problems.ServiceUnavailableException;

/**
 * Writes an {@link ArrowStream} entity as {@value ArrowStream#MEDIA_TYPE} (docs/api-v2-field-values-mesh-design.md
 * §2.3, FM-1). A thin adapter: the encoding is vcell-api-mapping's, shared with the desktop's local viewer server
 * (docs/api-v2-hosted-viewer-design.md §6.1).
 *
 * <p><b>Streaming.</b> Each record batch is flushed to the response as soon as it is filled, so the response goes out
 * in chunks while the producer works and is never encoded whole in memory. This needs the endpoint to run on a worker
 * thread (RESTEasy Reactive's default for a method returning a plain entity or {@code Response}; never mark an Arrow
 * endpoint {@code @NonBlocking}). Compression is HTTP's: the media type is in {@code quarkus.http.compress-media-types},
 * so a client sending {@code Accept-Encoding: gzip} gets {@code Content-Encoding: gzip}, chunk by chunk.
 *
 * <p><b>Off-heap memory.</b> Arrow memory is limited ({@code vcell.api.data.arrow-max-bytes}, {@link ArrowSettings}).
 * A stream that cannot allocate before it has flushed anything answers {@code 503 service-unavailable} with
 * {@code Retry-After}, as a full worker pool does (DM-9); once batches have gone out it can only be aborted.
 *
 * <p><b>Failure mid-stream.</b> The status and headers are already sent, so the encoder leaves the stream unterminated
 * and the exception propagates, and the connection is aborted instead of the chunked body being ended. Because a hop
 * could still close the client's response cleanly, readers check the stream's declared row count
 * ({@link ArrowStream#read}). Failures that can happen before writing (a storage read, a limit) must be raised by the
 * endpoint before it returns the entity, so they become problems.
 *
 * <p><b>Registered for {@code Object}, writing only {@link ArrowStream}s.</b> An endpoint that declares a DTO
 * ({@code RestResponse<D>}, ApiV2ArchitectureTest rule 2) and produces JSON and Arrow by {@code Accept} is served by
 * RESTEasy Reactive's {@code VariableProducesHandler}, which (3.5.2) looks up writers by the class of the returned
 * {@code RestResponse}, not of its entity, before the entity is unwrapped; a writer registered for
 * {@code ArrowStream} is then never among them, and a catch-all writer wrote the stream's {@code toString} (found in
 * field-values step 5). Registered for {@code Object} with the Arrow media type, this writer is found for any
 * declared type, and {@link #isWriteable} still accepts only an {@code ArrowStream} entity.
 */
@Provider
@Produces(ArrowStream.MEDIA_TYPE)
public class ArrowStreamBodyWriter implements MessageBodyWriter<Object> {

    /** The {@code Retry-After} of a {@code 503} for exhausted Arrow memory: other streams free theirs as they end. */
    static final int RETRY_AFTER_SECONDS = 10;

    @Override
    public boolean isWriteable(Class<?> type, Type genericType, Annotation[] annotations, MediaType mediaType) {
        return ArrowStream.class.isAssignableFrom(type);
    }

    @Override
    public void writeTo(Object entity, Class<?> type, Type genericType, Annotation[] annotations, MediaType mediaType,
                        MultivaluedMap<String, Object> httpHeaders, OutputStream entityStream) throws IOException {
        ArrowStream stream = (ArrowStream) entity;
        try {
            stream.writeTo(entityStream);
        } catch (ArrowMemoryExhaustedException e) {
            if (e.nothingFlushed()) {
                throw new ServiceUnavailableException("The server is short of memory for binary results. Try again later.",
                        RETRY_AFTER_SECONDS, e);
            }
            throw e;
        }
    }
}
