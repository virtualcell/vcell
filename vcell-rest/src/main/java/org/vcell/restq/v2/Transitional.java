package org.vcell.restq.v2;

/**
 * Marks the <b>transitional (RPC-shaped)</b> {@code /api/v2} operations (docs/api-style-guide.md §0, decided by the lead
 * architect 2026-12-12).
 *
 * <p>A transitional operation is a temporary, one-to-one port of a legacy RPC method (or {@code DataOperation}), built
 * as "thin v2" (migration plan §3.0) so that the 2027-01-05 desktop makes no RPC call. It is <b>not</b> the final
 * shape of the API and <b>not a precedent</b>:
 * <ul>
 *   <li>never model a new endpoint on one;</li>
 *   <li>never add a parameter, a field or a capability to one;</li>
 *   <li>a change to one needs the lead architect.</li>
 * </ul>
 * Each will be replaced by properly decomposed resources after the cutover, then marked {@code deprecated} when its
 * replacement ships and removed once telemetry shows no callers (style guide §0 and §6.1; the oasdiff gate,
 * tools/oasdiff/check-breaking.sh, allows that removal and no other).
 *
 * <p>How one is marked, on its resource method:
 * <pre>
 * &#64;Operation(operationId = "...",
 *         extensions = &#64;Extension(name = Transitional.EXTENSION, value = "true", parseValue = true),
 *         summary = "...",
 *         description = Transitional.PORT_OF + "RPC D21 `getVtuMeshData`" + Transitional.NOT_FINAL + "Returns ...")
 * </pre>
 * The extension goes in {@code @Operation(extensions = ...)}, not as a method annotation: SmallRye copies a
 * method-level {@code @Extension} onto every response as well.
 *
 * <p>The Spectral rule {@code vcell-transitional-*} (tools/spectral/vcell-api.spectral.yaml) fails the build when a
 * marked operation lacks the banner, or when an operation is marked that is not on its checked-in allowlist; adding
 * one to that list is a change reviewers see.
 */
public final class Transitional {

    /** The OpenAPI extension on every transitional operation, with the value {@code true}. */
    public static final String EXTENSION = "x-vcell-transitional";

    /** The fixed, greppable banner every transitional operation's description starts with. */
    public static final String BANNER = "**Transitional (RPC-shaped).**";

    /** The start of a transitional description; the RPC method it ports follows. */
    public static final String PORT_OF = BANNER + " Temporary port of ";

    /** What follows the RPC method's name, before the operation's own description. */
    public static final String NOT_FINAL = " for the 2027-01-05 RPC-free desktop cutover; not the final shape of this "
            + "API. Do not copy this shape or add capabilities to it; see the style guide §0, \"Transitional "
            + "RPC-shaped operations\".\n\n";

    private Transitional() {
    }
}
