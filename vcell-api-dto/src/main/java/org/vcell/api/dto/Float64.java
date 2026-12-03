package org.vcell.api.dto;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Marks a numeric-data component of a DTO (a {@code Double}, or a {@code List<Double>} of them) as the spec's reusable
 * {@code Float64} schema (docs/api-style-guide.md §2.3 rule 2): a finite value is a JSON number, NaN and ±Infinity are
 * the strings {@code "NaN"}, {@code "Infinity"} and {@code "-Infinity"} (Jackson's default). With {@link #nullable}, a
 * value may also be {@code null} where it is missing (§2.3 rule 1): the schema {@code Float64OrNull}.
 *
 * <p>The OpenAPI document gets the {@code Float64} and {@code Float64OrNull} schemas, and the marked properties'
 * references to them, from vcell-rest's {@code Float64SchemaFilter}, since an annotation on a {@code List<Double>}
 * cannot say that its items are a union of a number and three strings. The generated clients map both as §2.5 rules
 * 3-4 say (tools/openapi-clients.sh).
 */
@Documented
@Retention(RetentionPolicy.RUNTIME)
@Target({ElementType.FIELD, ElementType.RECORD_COMPONENT})
public @interface Float64 {

    /** The schema's name in the OpenAPI document's components. */
    String SCHEMA = "Float64";

    /** The name of its nullable form, {@code Float64} or {@code null} (OpenAPI 3.0 has no nullable reference). */
    String NULLABLE_SCHEMA = "Float64OrNull";

    /** Whether a value may be {@code null} (missing); for a list, whether its items may be. */
    boolean nullable() default false;
}
