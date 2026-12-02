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
import org.vcell.api.mapping.arrow.ArrowStream;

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
 * <p><b>Failure mid-stream.</b> The status and headers are already sent, so the encoder leaves the stream unterminated
 * and the exception propagates, and the connection is aborted instead of the chunked body being ended: the client sees a
 * transport error rather than a short result that looks complete. Failures that can happen before writing (a storage
 * read, a limit) must be raised by the endpoint before it returns the entity, so they become problems.
 */
@Provider
@Produces(ArrowStream.MEDIA_TYPE)
public class ArrowStreamBodyWriter implements MessageBodyWriter<ArrowStream> {

    @Override
    public boolean isWriteable(Class<?> type, Type genericType, Annotation[] annotations, MediaType mediaType) {
        return ArrowStream.class.isAssignableFrom(type);
    }

    @Override
    public void writeTo(ArrowStream stream, Class<?> type, Type genericType, Annotation[] annotations, MediaType mediaType,
                        MultivaluedMap<String, Object> httpHeaders, OutputStream entityStream) throws IOException {
        stream.writeTo(entityStream);
    }
}
