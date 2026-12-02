package org.vcell.restq.v2.arrow;

import java.util.ArrayList;
import java.util.List;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.ws.rs.NotAcceptableException;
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
 * {@code 200} lists both media types, the Arrow one as {@code type: string, format: binary} (Spectral rules
 * {@code vcell-arrow-also-offers-json} and {@code vcell-arrow-is-binary}), and it documents {@code 413}.
 */
@ApplicationScoped
public class BulkRepresentations {

    public static final MediaType ARROW = MediaType.valueOf(ArrowStream.MEDIA_TYPE);

    /** The representation a request asked for. */
    public enum Form { JSON, ARROW }

    @ConfigProperty(name = "vcell.api.data.json-max-values", defaultValue = "100000")
    long jsonMaxValues;

    /** {@link #choose} for this request's {@code Accept}; neither acceptable is {@code 406}. */
    public Form negotiate(HttpHeaders headers) {
        List<String> accept = headers.getRequestHeader(HttpHeaders.ACCEPT);
        Form form = choose(accept == null || accept.isEmpty() ? null : String.join(",", accept));
        if (form == null) {
            throw new NotAcceptableException();
        }
        return form;
    }

    /**
     * The representation an {@code Accept} header asks for (RFC 9110 §12.5.1), or null when it accepts neither. Each
     * form takes the quality of the most specific range that matches it, so {@code q=0} excludes a form even behind a
     * wildcard ({@code *}{@code /*, application/json;q=0} is Arrow). The higher quality wins. At equal quality, Arrow
     * only when the header names it explicitly before anything that matches JSON; otherwise JSON (a wildcard, no
     * {@code Accept}, JSON named first, as the generated clients send it).
     */
    static Form choose(String acceptHeader) {
        if (acceptHeader == null || acceptHeader.isBlank()) {
            return Form.JSON;
        }
        List<MediaType> ranges = new ArrayList<>();
        for (String part : acceptHeader.split(",")) {
            if (!part.isBlank()) {
                try {
                    ranges.add(MediaType.valueOf(part.trim()));
                } catch (IllegalArgumentException e) {
                    // an unparseable range accepts nothing
                }
            }
        }
        Match json = match(ranges, MediaType.APPLICATION_JSON_TYPE);
        Match arrow = match(ranges, ARROW);
        if (json.quality <= 0 && arrow.quality <= 0) {
            return null;
        }
        if (arrow.quality != json.quality) {
            return arrow.quality > json.quality ? Form.ARROW : Form.JSON;
        }
        boolean arrowNamed = arrow.specificity == 2;
        return arrowNamed && (arrow.position < json.position || json.specificity < 2) ? Form.ARROW : Form.JSON;
    }

    /** The most specific range matching {@code type}: its quality, specificity (0-2) and position in the header. */
    private static final class Match {   // not a record: no records in v2 code (ApiV2ArchitectureTest rule 3)
        final double quality;
        final int specificity;
        final int position;

        Match(double quality, int specificity, int position) {
            this.quality = quality;
            this.specificity = specificity;
            this.position = position;
        }
    }

    private static Match match(List<MediaType> ranges, MediaType type) {
        Match best = new Match(0, -1, Integer.MAX_VALUE);
        for (int i = 0; i < ranges.size(); i++) {
            MediaType range = ranges.get(i);
            if (!range.isCompatible(type)) {
                continue;
            }
            int specificity = (range.isWildcardType() ? 0 : 1) + (range.isWildcardSubtype() ? 0 : 1);
            if (specificity > best.specificity) {
                best = new Match(quality(range), specificity, i);
            }
        }
        return best;
    }

    private static double quality(MediaType range) {
        String q = range.getParameters().get("q");
        if (q == null) {
            return 1;
        }
        try {
            double v = Double.parseDouble(q.trim());
            return v < 0 || v > 1 || Double.isNaN(v) ? 0 : v;
        } catch (NumberFormatException e) {
            return 0;
        }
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
