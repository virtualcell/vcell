package org.vcell.restq.openapi;

import java.util.Map;
import java.util.TreeMap;

import io.quarkus.smallrye.openapi.OpenApiFilter;
import org.eclipse.microprofile.openapi.OASFactory;
import org.eclipse.microprofile.openapi.OASFilter;
import org.eclipse.microprofile.openapi.models.OpenAPI;
import org.eclipse.microprofile.openapi.models.Operation;
import org.eclipse.microprofile.openapi.models.PathItem;
import org.eclipse.microprofile.openapi.models.responses.APIResponse;
import org.eclipse.microprofile.openapi.models.responses.APIResponses;
import org.jboss.jandex.IndexView;
import org.vcell.api.dto.problem.Problem;
import org.vcell.restq.v2.ApiV2;
import org.vcell.restq.v2.meta.VersionResource;

/**
 * Documents the {@code 426 client-too-old} answer on every {@code /api/v2} operation but {@code GET /api/v2/version}
 * (docs/api-style-guide.md §9.3: every operation lists the problems it can return). The answer comes from a filter in
 * front of every endpoint ({@link org.vcell.restq.v2.meta.ClientVersionGate}), not from the endpoints, so it is added
 * here rather than annotated on each of them. The operation's responses are kept sorted by status.
 */
@OpenApiFilter(OpenApiFilter.RunStage.BUILD)
public class ClientTooOldResponsesFilter implements OASFilter {

    static final String STATUS = "426";
    static final String DESCRIPTION = "Problem client-too-old: a VCell desktop below this site's minimum client version "
            + "(GET /api/v2/version) must be updated.";

    public ClientTooOldResponsesFilter(IndexView view) {
    }

    @Override
    public void filterOpenAPI(OpenAPI openAPI) {
        if (openAPI.getPaths() == null || openAPI.getPaths().getPathItems() == null) {
            return;
        }
        for (Map.Entry<String, PathItem> path : openAPI.getPaths().getPathItems().entrySet()) {
            if (!ApiV2.isV2Path(path.getKey()) || path.getKey().equals(VersionResource.PATH)) {
                continue;
            }
            for (Operation operation : path.getValue().getOperations().values()) {
                addClientTooOld(operation);
            }
        }
    }

    private static void addClientTooOld(Operation operation) {
        APIResponses responses = operation.getResponses();
        if (responses == null || responses.getAPIResponses() == null || responses.hasAPIResponse(STATUS)) {
            return;
        }
        APIResponse tooOld = OASFactory.createAPIResponse().description(DESCRIPTION)
                .content(OASFactory.createContent().addMediaType(Problem.MEDIA_TYPE, OASFactory.createMediaType()
                        .schema(OASFactory.createSchema().ref("Problem"))));
        Map<String, APIResponse> sorted = new TreeMap<>(responses.getAPIResponses());
        sorted.put(STATUS, tooOld);
        for (String status : responses.getAPIResponses().keySet().toArray(new String[0])) {
            responses.removeAPIResponse(status);
        }
        responses.setAPIResponses(sorted);
    }
}
