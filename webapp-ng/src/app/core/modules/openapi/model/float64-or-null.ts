/**
 * Hand-written (listed in ../.openapi-generator-ignore; docs/api-style-guide.md §2.3, §2.5 rule 4): the spec's
 * Float64OrNull schema, a Float64 or null where the value is missing.
 */
import { Float64 } from './float64';

// Float64 and toNumber, through models.ts, also while no property refers to a plain Float64
export * from './float64';

export type Float64OrNull = Float64 | null;
