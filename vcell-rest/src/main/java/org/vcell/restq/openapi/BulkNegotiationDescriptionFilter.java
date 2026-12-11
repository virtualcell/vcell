package org.vcell.restq.openapi;

import io.quarkus.smallrye.openapi.OpenApiFilter;
import org.eclipse.microprofile.openapi.OASFilter;
import org.eclipse.microprofile.openapi.models.Operation;
import org.eclipse.microprofile.openapi.models.media.Content;
import org.eclipse.microprofile.openapi.models.responses.APIResponse;
import org.jboss.jandex.IndexView;
import org.vcell.api.mapping.arrow.ArrowStream;

/**
 * Says how the format is chosen on every operation that answers both JSON and the Arrow stream (field values and mesh
 * design §2.3; contract-defaults CD-7, lead architect 2026-12-10): JSON wins a tie, so an Arrow client must ask for Arrow
 * alone. One sentence from one place, so no such operation can leave it out.
 */
@OpenApiFilter(OpenApiFilter.RunStage.BUILD)
public class BulkNegotiationDescriptionFilter implements OASFilter {

    static final String NEGOTIATION = " Format: with no Accept header, or JSON and the Arrow stream at equal quality, "
            + "the answer is JSON. A client that reads Arrow should send Accept: application/vnd.apache.arrow.stream "
            + "alone (or rank JSON lower, for example application/json;q=0.5).";

    public BulkNegotiationDescriptionFilter(IndexView _view) {
    }

    public BulkNegotiationDescriptionFilter() {
    }

    @Override
    public Operation filterOperation(Operation operation) {
        if (servesJsonAndArrow(operation)) {
            String description = operation.getDescription() == null ? "" : operation.getDescription();
            if (!description.contains(NEGOTIATION.trim())) {
                operation.setDescription(description + NEGOTIATION);
            }
        }
        return operation;
    }

    static boolean servesJsonAndArrow(Operation operation) {
        if (operation.getResponses() == null) {
            return false;
        }
        APIResponse ok = operation.getResponses().getAPIResponse("200");
        Content content = ok == null ? null : ok.getContent();
        return content != null && content.hasMediaType("application/json") && content.hasMediaType(ArrowStream.MEDIA_TYPE);
    }
}
