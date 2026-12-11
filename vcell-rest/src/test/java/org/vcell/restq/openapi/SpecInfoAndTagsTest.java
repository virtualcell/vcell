package org.vcell.restq.openapi;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.nio.file.Path;
import java.util.List;
import java.util.stream.Collectors;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.parser.OpenAPIV3Parser;
import org.eclipse.microprofile.openapi.OASFactory;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.vcell.restq.v2.ApiV2;

/**
 * The committed spec's {@code info} block and tag order (lead architect's rulings of 2026-12-10 on the contract
 * defaults): CD-109, the anonymous 429 text carries no numbers; CD-7, every operation answering JSON and Arrow says JSON wins a tie; CD-107, {@code info.version} versions the contract on its own scheme (style guide §6.1) and the placeholder
 * terms of service are gone; CD-108, the v2 tags keep their names and are declared in style §5.1's order (ApiV2.TAG_ORDER), Admin last.
 */
@Tag("Fast")
public class SpecInfoAndTagsTest {

    static final Path SPEC = Path.of("../tools/openapi.yaml");

    @Test
    public void theContractVersionIsTwoAndThereAreNoPlaceholderTerms() {
        OpenAPI spec = new OpenAPIV3Parser().read(SPEC.toAbsolutePath().toString());
        assertEquals("2.0.0", spec.getInfo().getVersion());
        assertNull(spec.getInfo().getTermsOfService(), "no placeholder terms of service (style §5.4)");
    }

    @Test
    public void theV2TagsAreDeclaredInTheStyleGuidesOrder() {
        OpenAPI spec = new OpenAPIV3Parser().read(SPEC.toAbsolutePath().toString());
        List<String> declared = spec.getTags().stream().map(io.swagger.v3.oas.models.tags.Tag::getName)
                .filter(ApiV2.TAG_ORDER::contains).collect(Collectors.toList());
        assertEquals(ApiV2.TAG_ORDER, declared);
        assertEquals(List.of("BioModels", "MathModels", "Geometries", "Images", "Simulations", "Simulation data",
                "Exports", "Field data", "Dictionary", "Users & accounts", "Support", "Server", "Admin"), ApiV2.TAG_ORDER,
                "tag names are frozen (CD-108); Dictionary added with the dictionary's port (database-families §2.9); Support by CD-118;"
                        + " Exports in style §5.1's place, with its v2 operations");
        // every tag the spec declares is in TAG_ORDER: TagOrderFilter puts an unlisted one after Admin
        List<String> all = spec.getTags().stream().map(io.swagger.v3.oas.models.tags.Tag::getName).collect(Collectors.toList());
        assertEquals(List.of(), all.stream().filter(t -> !ApiV2.TAG_ORDER.contains(t)).collect(Collectors.toList()),
                "tags declared but missing from ApiV2.TAG_ORDER (they would follow Admin)");
        assertEquals(ApiV2.TAG_ORDER, all, "every declared tag, in TAG_ORDER's order: Admin last (style §5.1, CD-108)");
    }

    @Test
    public void theFilterOrdersListedTagsAndKeepsTheRestInPlace() {
        org.eclipse.microprofile.openapi.models.OpenAPI api = OASFactory.createOpenAPI();
        for (String name : List.of("Admin", "Hello World", "Simulation data", "BioModels", "Users Resource")) {
            api.addTag(OASFactory.createTag().name(name));
        }
        new TagOrderFilter().filterOpenAPI(api);
        assertEquals(List.of("BioModels", "Simulation data", "Admin", "Hello World", "Users Resource"),
                api.getTags().stream().map(org.eclipse.microprofile.openapi.models.tags.Tag::getName)
                        .collect(Collectors.toList()));
    }

    @Test
    public void everyJsonAndArrowOperationSaysHowTheFormatIsChosen() {
        OpenAPI spec = new OpenAPIV3Parser().read(SPEC.toAbsolutePath().toString());
        int both = 0;
        for (var path : spec.getPaths().entrySet()) {
            for (var op : path.getValue().readOperationsMap().entrySet()) {
                var ok = op.getValue().getResponses().get("200");
                if (ok == null || ok.getContent() == null) {
                    continue;
                }
                if (ok.getContent().containsKey("application/json")
                        && ok.getContent().containsKey("application/vnd.apache.arrow.stream")) {
                    both++;
                    org.junit.jupiter.api.Assertions.assertTrue(op.getValue().getDescription()
                                    .endsWith(BulkNegotiationDescriptionFilter.NEGOTIATION.trim()),
                            op.getKey() + " " + path.getKey());
                }
            }
        }
        org.junit.jupiter.api.Assertions.assertTrue(both >= 18, "the bulk data operations: " + both);
    }

    @Test
    public void theAnonymous429TextCarriesNoNumbers() {
        OpenAPI spec = new OpenAPIV3Parser().read(SPEC.toAbsolutePath().toString());
        int documented = 0;
        for (var path : spec.getPaths().entrySet()) {
            for (var op : path.getValue().readOperationsMap().entrySet()) {
                var tooMany = op.getValue().getResponses().get("429");
                if (tooMany != null && tooMany.getDescription().startsWith("Problem too-many-requests: an anonymous")) {
                    documented++;
                    org.junit.jupiter.api.Assertions.assertFalse(tooMany.getDescription().matches("(?s).*\\d.*"),
                            op.getKey() + " " + path.getKey() + ": " + tooMany.getDescription());
                }
            }
        }
        org.junit.jupiter.api.Assertions.assertTrue(documented > 40, "operations admitting anonymous callers: " + documented);
    }
}
