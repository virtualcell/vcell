package org.vcell.restq.openapi;

import java.util.List;
import java.util.Map;

import io.quarkus.smallrye.openapi.OpenApiFilter;
import org.eclipse.microprofile.openapi.OASFactory;
import org.eclipse.microprofile.openapi.OASFilter;
import org.eclipse.microprofile.openapi.models.OpenAPI;
import org.eclipse.microprofile.openapi.models.media.Schema;
import org.jboss.jandex.AnnotationInstance;
import org.jboss.jandex.AnnotationValue;
import org.jboss.jandex.ClassInfo;
import org.jboss.jandex.DotName;
import org.jboss.jandex.FieldInfo;
import org.jboss.jandex.IndexView;
import org.vcell.api.dto.Float64;

/**
 * The spec's reusable {@code Float64} schema (docs/api-style-guide.md §2.3 rule 2): a finite double is a JSON number,
 * NaN and ±Infinity are the strings {@code "NaN"}, {@code "Infinity"}, {@code "-Infinity"}; and {@code Float64OrNull},
 * the same or {@code null} where a value is missing (rule 1). Every DTO component marked {@link Float64} refers to one
 * of them, by its {@linkplain Float64#nullable nullable}: the items of a {@code List<Double>} (or of the inner lists of a
 * {@code List<List<Double>>}), or the property itself.
 *
 * <p><b>Why a second schema</b> and not {@code {allOf: [$ref Float64], nullable: true}} (the client spike's form,
 * tools/api-spikes): OpenAPI 3.0.3 says {@code nullable} adds {@code null} only to a {@code type} given in the same
 * schema object, so that form does not admit {@code null}, and the strict validator the tests use rejects it.
 * {@code Float64OrNull} puts {@code nullable} beside {@code type: number}.
 *
 * <p>Without these the spec declared such values {@code type: number} while the server sends {@code null} for a
 * missing value and strings for non-finite ones (field-values design step 6 found it: every field values response with
 * a value outside the variable's domain failed validation against the spec).
 */
@OpenApiFilter(OpenApiFilter.RunStage.BUILD)
public class Float64SchemaFilter implements OASFilter {

    static final DotName FLOAT64 = DotName.createSimple(Float64.class.getName());

    /** Where the DTOs live (vcell-api-dto). */
    static final String DTO_PACKAGE = "org.vcell.api.dto.";

    /** The non-finite values' strings (§2.3 rule 2), in the order the spec lists them. */
    public static final List<Object> NON_FINITE = List.of("NaN", "Infinity", "-Infinity");

    private final IndexView index;

    public Float64SchemaFilter(IndexView index) {
        this.index = index;
    }

    @Override
    public void filterOpenAPI(OpenAPI openAPI) {
        if (openAPI.getComponents() == null || openAPI.getComponents().getSchemas() == null) {
            return;
        }
        Map<String, Schema> schemas = openAPI.getComponents().getSchemas();
        boolean usedPlain = false;
        boolean usedNullable = false;
        for (AnnotationInstance marker : markers()) {
            String owner = marker.target().asField().declaringClass().name().local();
            String property = marker.target().asField().name();
            Schema schema = schemas.get(owner);
            if (schema == null || schema.getProperties() == null || !schema.getProperties().containsKey(property)) {
                continue;   // a DTO no endpoint reaches yet
            }
            AnnotationValue nullableValue = marker.value("nullable");
            boolean nullable = nullableValue != null && nullableValue.asBoolean();
            Schema value = reference(nullable);
            Schema current = schema.getProperties().get(property);
            if (current.getType() == Schema.SchemaType.ARRAY) {
                // the innermost items: a List<Double>'s, or a List<List<Double>>'s (particle positions)
                Schema list = current;
                while (list.getItems() != null && list.getItems().getType() == Schema.SchemaType.ARRAY) {
                    list = list.getItems();
                }
                list.setItems(value);
            } else {
                value.setDescription(current.getDescription());
                // a copy: the scanner may hand over an unmodifiable map (a record's @Schema-annotated component)
                Map<String, Schema> properties = new java.util.LinkedHashMap<>(schema.getProperties());
                properties.put(property, value);
                schema.setProperties(properties);
            }
            usedNullable |= nullable;
            usedPlain |= !nullable;
        }
        // only the schemas something refers to (Spectral: no unused component)
        if (usedPlain) {
            openAPI.getComponents().addSchema(Float64.SCHEMA, float64(false));
        }
        if (usedNullable) {
            openAPI.getComponents().addSchema(Float64.NULLABLE_SCHEMA, float64(true));
        }
    }

    /**
     * The markers on the fields of the indexed DTO classes. Read from each class's fields, because the index this
     * filter is given answers {@code getAnnotations} only for the annotations it was built to look up (measured: none
     * for {@link Float64}, while the DTO classes themselves are in it).
     */
    private List<AnnotationInstance> markers() {
        List<AnnotationInstance> markers = new java.util.ArrayList<>();
        for (ClassInfo c : index.getKnownClasses()) {
            if (!c.name().toString().startsWith(DTO_PACKAGE)) {
                continue;
            }
            for (FieldInfo f : c.fields()) {
                AnnotationInstance marker = f.annotation(FLOAT64);
                if (marker != null) {
                    markers.add(marker);
                }
            }
        }
        return markers;
    }

    /** {@code $ref Float64}, or {@code $ref Float64OrNull}. */
    static Schema reference(boolean nullable) {
        return OASFactory.createSchema().ref(nullable ? Float64.NULLABLE_SCHEMA : Float64.SCHEMA);
    }

    /** A double, or one of the non-finite strings; or also {@code null}. */
    static Schema float64(boolean nullable) {
        Schema number = OASFactory.createSchema().type(Schema.SchemaType.NUMBER).format("double");
        if (nullable) {
            number.nullable(true);
        }
        return OASFactory.createSchema()
                .description("A double (style guide §2.3): a finite value is a JSON number; NaN and the infinities are "
                        + "the strings \"NaN\", \"Infinity\" and \"-Infinity\"." + (nullable
                        ? " Null where the value is missing." : ""))
                .addAnyOf(number)
                .addAnyOf(OASFactory.createSchema().type(Schema.SchemaType.STRING).enumeration(NON_FINITE));
    }
}
