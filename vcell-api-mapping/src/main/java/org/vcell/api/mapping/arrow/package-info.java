/**
 * The Arrow IPC stream encoder of {@code /api/v2} bulk arrays (docs/api-v2-field-values-mesh-design.md FM-1, FM-16),
 * shared by vcell-rest and the desktop's local viewer server so both write identical bytes
 * (docs/api-v2-hosted-viewer-design.md §6.1). No JAX-RS here: each server adapts it to its own HTTP layer.
 */
package org.vcell.api.mapping.arrow;
