/**
 * Request and response bodies of the {@code /api/v2} REST API (docs/api-style-guide.md §2.1).
 *
 * <p>Records only (enums with stable wire values and sealed interfaces for discriminated unions
 * where a variant type is needed), in one sub-package per resource family. No VCell domain type,
 * not even as a field: identifiers and expressions are strings. Simple class names are unique
 * across the module, because SmallRye names OpenAPI schemas by simple name. No {@code Dto},
 * {@code Rep}, {@code Record} or {@code Representation} suffixes.
 *
 * <p>Enforced by the Maven Enforcer rules in this module's pom and by {@code DtoArchitectureTest}.
 */
package org.vcell.api.dto;
