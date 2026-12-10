package org.vcell.vis.io;

/**
 * A VTU function that has no values on the mesh it was asked on: a function of a size, a field or another call the VTU
 * writers do not evaluate, of a name that is not a variable of the results, or a membrane function on a Chombo mesh.
 * The writers throw it where they used to fail with an arbitrary exception (or, for Chombo membrane functions, answer
 * zeros). RPC's {@code DataServerImpl.getVtuMeshData} keeps only its message; the v2 data service answers it as a
 * {@code 400}, not as a server error (docs/api-v2-3d-viewer-data-design.md §4 V3).
 */
public class VtuFunctionNotEvaluatedException extends UnsupportedOperationException {
	private static final long serialVersionUID = 1L;

	public VtuFunctionNotEvaluatedException(String message) {
		super(message);
	}
}
