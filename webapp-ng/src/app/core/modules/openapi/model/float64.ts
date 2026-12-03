/**
 * Hand-written (listed in ../.openapi-generator-ignore; docs/api-style-guide.md §2.3 rule 2, §2.5 rule 4): the spec's
 * Float64 schema. A finite double is a JSON number; NaN and the infinities are the strings "NaN", "Infinity" and
 * "-Infinity". A missing value is null, which is not a Float64 (see Float64OrNull).
 */
export type Float64 = number | 'NaN' | 'Infinity' | '-Infinity';

/** The number a Float64 stands for. */
export function toNumber(value: Float64): number {
    switch (value) {
        case 'NaN':
            return Number.NaN;
        case 'Infinity':
            return Number.POSITIVE_INFINITY;
        case '-Infinity':
            return Number.NEGATIVE_INFINITY;
        default:
            return value;
    }
}
