package org.vcell.api.messaging;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.function.Function;

import org.vcell.api.client.VCellApiClient;
import org.vcell.api.dto.dictionary.DictionaryCompounds;
import org.vcell.api.dto.dictionary.DictionaryEnzymes;
import org.vcell.api.dto.dictionary.DictionaryProteins;
import org.vcell.api.dto.dictionary.ModelReactions;
import org.vcell.api.dto.dictionary.ReactionSources;
import org.vcell.api.dto.dictionary.SpeciesNameMatches;
import org.vcell.api.mapping.dictionary.ReactionSearchMapper.ReactionSearch;
import org.vcell.restclient.ApiClient;
import org.vcell.restclient.ApiException;
import org.vcell.restclient.api.DictionaryApi;

/**
 * The {@code /api/v2/dictionary} calls the desktop's dictionary facade makes (docs/api-v2-database-families-design.md
 * §2.9), as one seam: production uses the generated client ({@link #of}); tests use a fake. Every method throws the
 * generated client's {@link ApiException}: code 0 for a transport failure or a timeout, otherwise the HTTP status
 * with the RFC 9457 problem as the response body.
 */
public interface DictionaryClient {

    /**
     * Read timeout of every dictionary call: a search reads the dictionary tables or every readable saved reaction.
     * RPC's ({@code AbstractRpcServerProxy}, 120 s), so the client never gives up sooner than it did over RPC. Both go
     * through the same ingress, whose own read timeout may end a request first.
     */
    Duration READ_TIMEOUT = Duration.ofSeconds(120);

    /** {@code GET …/compounds}. */
    DictionaryCompounds listCompounds(String pattern, List<String> fields, String scope, int limit) throws ApiException;

    /** {@code GET …/enzymes}. */
    DictionaryEnzymes listEnzymes(String pattern, List<String> fields, String scope, int limit) throws ApiException;

    /** {@code GET …/proteins}. */
    DictionaryProteins listProteins(String pattern, List<String> fields, String scope, int limit) throws ApiException;

    /** {@code GET …/species-name-matches}. */
    SpeciesNameMatches listSpeciesNameMatches(List<String> speciesNames, int limit) throws ApiException;

    /** {@code GET …/reactions}. */
    ModelReactions listModelReactions(ReactionSearch search, int limit) throws ApiException;

    /** {@code GET …/reaction-sources}, at most 200 ids. */
    ReactionSources listReactionSources(List<String> reactionIds) throws ApiException;

    /** {@code GET …/reactions/{reactionId}/model}: the VCML {@code <Model>} as the server sent it. */
    String getReactionModelVcml(String reactionId) throws ApiException;

    /** The generated client of this connection, with {@link #READ_TIMEOUT}. */
    static DictionaryClient of(VCellApiClient apiClient) {
        return over(apiClient::getApiClient);
    }

    /** These calls over the generated API class, each built from the client {@code clients} gives for its timeout. */
    static DictionaryClient over(Function<Duration, ApiClient> clients) {
        return new DictionaryClient() {
            private DictionaryApi api() {
                return new DictionaryApi(clients.apply(READ_TIMEOUT));
            }

            @Override
            public DictionaryCompounds listCompounds(String pattern, List<String> fields, String scope, int limit)
                    throws ApiException {
                return api().listDictionaryCompounds(pattern, fields, limit, scope);
            }

            @Override
            public DictionaryEnzymes listEnzymes(String pattern, List<String> fields, String scope, int limit)
                    throws ApiException {
                return api().listDictionaryEnzymes(pattern, fields, limit, scope);
            }

            @Override
            public DictionaryProteins listProteins(String pattern, List<String> fields, String scope, int limit)
                    throws ApiException {
                return api().listDictionaryProteins(pattern, fields, limit, scope);
            }

            @Override
            public SpeciesNameMatches listSpeciesNameMatches(List<String> speciesNames, int limit) throws ApiException {
                return api().listSpeciesNameMatches(speciesNames, limit);
            }

            @Override
            public ModelReactions listModelReactions(ReactionSearch s, int limit) throws ApiException {
                return api().listModelReactions(s.catalystDictionaryId(), s.catalystName(), limit,
                        s.participantDictionaryId(), s.participantName(), s.productDictionaryId(), s.productName(),
                        s.reactantDictionaryId(), s.reactantName());
            }

            @Override
            public ReactionSources listReactionSources(List<String> reactionIds) throws ApiException {
                return api().listReactionSources(reactionIds);
            }

            /**
             * Read as text: the generated method would parse the XML body as JSON. The request is built as the
             * generated client builds its own (base URI, timeout, the connection's request interceptor, which signs it).
             */
            @Override
            public String getReactionModelVcml(String reactionId) throws ApiException {
                ApiClient c = clients.apply(READ_TIMEOUT);
                String path = "/api/v2/dictionary/reactions/" + URLEncoder.encode(reactionId, StandardCharsets.UTF_8) + "/model";
                HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(c.getBaseUri() + path))
                        .header("Accept", "application/xml, application/problem+json").GET();
                if (c.getReadTimeout() != null) {
                    b.timeout(c.getReadTimeout());
                }
                if (c.getRequestInterceptor() != null) {
                    c.getRequestInterceptor().accept(b);
                }
                HttpResponse<InputStream> r;
                try {
                    r = c.getHttpClient().send(b.build(), HttpResponse.BodyHandlers.ofInputStream());
                } catch (IOException e) {
                    throw new ApiException(e);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new ApiException(e);
                }
                if (c.getResponseInterceptor() != null) {
                    c.getResponseInterceptor().accept(r);
                }
                String text;
                try (InputStream in = r.body() == null ? InputStream.nullInputStream() : r.body()) {
                    text = new String(in.readAllBytes(), StandardCharsets.UTF_8);
                } catch (IOException e) {
                    throw new ApiException(e);
                }
                if (r.statusCode() / 100 != 2) {
                    throw new ApiException(r.statusCode(), "GET " + path + " answered " + r.statusCode() + " - " + text,
                            r.headers(), text);
                }
                return text;
            }
        };
    }
}
