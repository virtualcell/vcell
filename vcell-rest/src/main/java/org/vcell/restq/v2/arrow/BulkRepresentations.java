package org.vcell.restq.v2.arrow;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.ws.rs.NotAcceptableException;
import jakarta.ws.rs.core.HttpHeaders;
import jakarta.ws.rs.core.MediaType;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.jboss.resteasy.reactive.common.util.ServerMediaType;
import org.vcell.api.dto.problem.ProblemType;
import org.vcell.api.mapping.arrow.ArrowStream;
import org.vcell.restq.v2.problems.ProblemException;

/**
 * The two representations of a bulk-array resource, chosen by {@code Accept} (style guide §2.4 rule 3;
 * docs/api-v2-field-values-mesh-design.md §2.3, FM-2): an Arrow IPC stream, or JSON under a cap of
 * {@code vcell.api.data.json-max-values} values (100,000), above which the JSON form is {@code 413 too-large} naming the
 * Arrow media type.
 *
 * <p>An endpoint declares {@code @Produces({MediaType.APPLICATION_JSON, ArrowStream.MEDIA_TYPE})}, in that order ({@link #PRODUCES}: the
 * negotiation reproduces the framework's, which depends on it; ApiV2ArchitectureTest checks it), calls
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

    /** The media types every bulk endpoint produces, in its {@code @Produces} order (JSON first). */
    public static final String[] PRODUCES = {MediaType.APPLICATION_JSON, ArrowStream.MEDIA_TYPE};

    /** RESTEasy Reactive's negotiation over {@link #PRODUCES}, as its {@code VariableProducesHandler} builds it. */
    private static final ServerMediaType FRAMEWORK = new ServerMediaType(ServerMediaType.mediaTypesFromArray(PRODUCES),
            StandardCharsets.UTF_8.name(), false);

    /**
     * The representation an {@code Accept} header gets, or null for {@code 406}: <b>exactly the media type RESTEasy
     * Reactive negotiates</b> for an endpoint producing {@link #PRODUCES}, because the framework chooses the response's
     * writers by its own negotiation ({@code VariableProducesHandler}, {@code ServerMediaType.negotiateProduces}), and an
     * endpoint answering another form would send a body that is not what its {@code Content-Type} says (#2407 review).
     * So: the highest client quality wins, and at equal quality the server's order, JSON first ({@code arrow, json} is
     * JSON; send {@code arrow, application/json;q=0.5} to prefer Arrow, as the hosted viewer does); no {@code Accept}
     * or {@code *}{@code /*} is JSON. Null (406) where the framework's choice is not one of the two forms (nothing
     * acceptable, or {@code application/*}, which it negotiates as {@code application/octet-stream}), and where the
     * header gives the chosen form {@code q=0} (the framework ignores {@code q=0}: {@code *}{@code /*, application/json;q=0}
     * would get JSON, which the client refused).
     */
    public static Form choose(String acceptHeader) {
        java.util.Map.Entry<MediaType, MediaType> negotiated;
        try {
            negotiated = FRAMEWORK.negotiateProduces(acceptHeader == null || acceptHeader.isBlank() ? null : acceptHeader);
        } catch (RuntimeException e) {
            return null;   // an Accept header the framework cannot parse
        }
        if (acceptHeader != null && !acceptHeader.isBlank() && negotiated.getValue() == null) {
            return null;   // nothing acceptable (the framework would fall back to its first type)
        }
        MediaType key = negotiated.getKey();
        Form form = sameType(key, MediaType.APPLICATION_JSON_TYPE) ? Form.JSON : sameType(key, ARROW) ? Form.ARROW : null;
        if (form == null || acceptHeader == null || acceptHeader.isBlank()) {
            return form;
        }
        return qualities(acceptHeader, form == Form.JSON ? MediaType.APPLICATION_JSON_TYPE : ARROW) > 0 ? form : null;
    }

    private static boolean sameType(MediaType a, MediaType b) {
        return a != null && a.getType().equalsIgnoreCase(b.getType()) && a.getSubtype().equalsIgnoreCase(b.getSubtype());
    }

    /** The quality the most specific range of {@code acceptHeader} matching {@code type} gives it (0 when none does). */
    private static double qualities(String acceptHeader, MediaType type) {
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
        return match(ranges, type).quality;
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
