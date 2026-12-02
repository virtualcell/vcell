package org.vcell.restq.v2.arrow;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.ws.rs.core.HttpHeaders;
import jakarta.ws.rs.core.MediaType;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.vcell.api.dto.problem.ProblemType;
import org.vcell.api.mapping.arrow.ArrowStream;
import org.vcell.restq.v2.problems.ProblemException;

/**
 * The two representations of a bulk-array resource, chosen by {@code Accept} (style guide §2.4 rule 3;
 * docs/api-v2-field-values-mesh-design.md §2.3, FM-2): an Arrow IPC stream, or JSON under a cap of
 * {@code vcell.api.data.json-max-values} values (100,000), above which the JSON form is {@code 413 too-large} naming the
 * Arrow media type.
 *
 * <p>An endpoint declares {@code @Produces({MediaType.APPLICATION_JSON, ArrowStream.MEDIA_TYPE})}, calls
 * {@link #negotiate} and, for {@link Form#JSON}, {@link #requireWithinJsonCap} before it reads anything; its OpenAPI
 * {@code 200} lists both media types, the Arrow one as {@code type: string, format: binary}, and it documents
 * {@code 413} (Spectral rule {@code vcell-arrow-also-offers-json}).
 */
@ApplicationScoped
public class BulkRepresentations {

    public static final MediaType ARROW = MediaType.valueOf(ArrowStream.MEDIA_TYPE);

    /** The representation a request asked for. */
    public enum Form { JSON, ARROW }

    @ConfigProperty(name = "vcell.api.data.json-max-values", defaultValue = "100000")
    long jsonMaxValues;

    /**
     * The representation the caller prefers, by its {@code Accept} in preference order: {@link Form#ARROW} only when it
     * names the Arrow media type before anything JSON matches; JSON for a wildcard, no {@code Accept}, or JSON named
     * first. (An {@code Accept} matching neither has already been refused with {@code 406} by the endpoint's
     * {@code @Produces}.)
     */
    public Form negotiate(HttpHeaders headers) {
        for (MediaType accepted : headers.getAcceptableMediaTypes()) {
            if (accepted.isCompatible(MediaType.APPLICATION_JSON_TYPE)) {
                return Form.JSON;
            }
            if (accepted.isCompatible(ARROW)) {
                return Form.ARROW;
            }
        }
        return Form.JSON;
    }

    /** The JSON form's cap, in values. */
    public long jsonMaxValues() {
        return jsonMaxValues;
    }

    /** Throws {@code 413 too-large}, naming the Arrow media type, when {@code values} is over the JSON form's cap. */
    public void requireWithinJsonCap(long values) {
        if (values > jsonMaxValues) {
            throw new ProblemException(ProblemType.TOO_LARGE, "The result has " + values + " values, over the JSON limit of "
                    + jsonMaxValues + ". Ask for it as " + ArrowStream.MEDIA_TYPE + " (the Accept header).");
        }
    }
}
