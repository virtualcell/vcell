package org.vcell.restq.activemq;

import java.time.Duration;
import java.util.concurrent.TimeUnit;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.eclipse.microprofile.reactive.messaging.Channel;
import org.eclipse.microprofile.reactive.messaging.Emitter;

/**
 * Publishes v2 export requests ({@link ExportRequestV2Message}) to the export pod on Artemis address
 * {@code export.request.v2} (docs/api-v2-exports-postprocessing-design.md §4.3, EX-2), through channel {@value #CHANNEL}:
 * rest-data's own channel, runtime-configured on every vcell-rest build (the v1 channel {@code publisher-export-request}
 * exists only in the exporter build). The export pod consumes it on {@code subscriber-export-request-v2}. It is not the
 * v1 address, whose broker settings drop a request nobody takes within 100 ms ({@code application.properties}).
 *
 * <p>{@link #publish} returns once the broker has accepted the message, or throws: the endpoint then marks the job
 * {@code failed} and answers {@code 503} (§4.8), so a job the broker never took is never left {@code assembling}.
 */
@ApplicationScoped
public class ExportRequestPublisher {

    private static final Logger lg = LogManager.getLogger(ExportRequestPublisher.class);

    public static final String CHANNEL = "publisher-export-request-v2";

    /** How long {@link #publish} waits for the broker to accept a message. */
    public static final String TIMEOUT_SETTING = "vcell.api.data.export-publish-timeout";

    @Inject
    @Channel(CHANNEL)
    Emitter<String> emitter;

    @Inject
    ObjectMapper mapper;

    @ConfigProperty(name = TIMEOUT_SETTING, defaultValue = "10s")
    Duration timeout;

    /** The broker did not accept the message (refused, unreachable, or no answer within the timeout). */
    public static class PublishFailedException extends Exception {
        public PublishFailedException(String message, Throwable cause) {
            super(message, cause);
        }
    }

    /**
     * Sends {@code message} and waits until the broker has accepted it.
     *
     * @throws PublishFailedException the broker did not accept it within {@value #TIMEOUT_SETTING}
     */
    public void publish(ExportRequestV2Message message) throws PublishFailedException {
        String json;
        try {
            json = mapper.writeValueAsString(message);
        } catch (Exception e) {
            throw new PublishFailedException("could not write the message", e);
        }
        try {
            emitter.send(json).toCompletableFuture().get(timeout.toMillis(), TimeUnit.MILLISECONDS);
            lg.debug("export job {} ({}) queued", message.exportJobId(), message.format());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new PublishFailedException("interrupted while queueing export job " + message.exportJobId(), e);
        } catch (Exception e) {
            // a nack, no downstream credit (IllegalStateException), or the timeout
            throw new PublishFailedException("the broker did not accept export job " + message.exportJobId(), e);
        }
    }
}
