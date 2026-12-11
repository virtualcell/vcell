package org.vcell.restq.openapi;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import io.quarkus.smallrye.openapi.OpenApiFilter;
import org.eclipse.microprofile.openapi.OASFilter;
import org.eclipse.microprofile.openapi.models.OpenAPI;
import org.eclipse.microprofile.openapi.models.tags.Tag;
import org.jboss.jandex.IndexView;
import org.vcell.restq.v2.ApiV2;

/**
 * Declares the spec's top-level tags in {@link ApiV2#TAG_ORDER} (style guide §5.1; contract-defaults CD-108): the scan
 * declares them in the order it meets the resource classes, which put "Simulation data" after "Admin". Swagger UI keeps
 * the declared order (§5.3). Tags not in the list keep their relative order, after the listed ones.
 */
@OpenApiFilter(OpenApiFilter.RunStage.BUILD)
public class TagOrderFilter implements OASFilter {

    public TagOrderFilter(IndexView _view) {
    }

    public TagOrderFilter() {
    }

    @Override
    public void filterOpenAPI(OpenAPI openAPI) {
        List<Tag> tags = openAPI.getTags();
        if (tags == null || tags.size() < 2) {
            return;
        }
        List<Tag> ordered = new ArrayList<>(tags);
        // a stable sort: unlisted tags (rank TAG_ORDER.size()) keep the order they had
        ordered.sort(Comparator.comparingInt(TagOrderFilter::rank));
        openAPI.setTags(ordered);
    }

    static int rank(Tag tag) {
        int i = ApiV2.TAG_ORDER.indexOf(tag.getName());
        return i < 0 ? ApiV2.TAG_ORDER.size() : i;
    }
}
