package org.vcell.client.undo;

import java.util.List;
import java.util.Map;

/**
 * What a history step keeps besides the document's VCML: state that VCML does not hold but that should come back with
 * the step.
 * @param simulationDirtyFlags whether each simulation was edited since it last ran (<code>Simulation.getIsDirty()</code>),
 *                             keyed by <code>SimulationDirtyFlags.keyOf</code>; VCML does not store this
 * @param treeSelectionKeys    the selected node of the document's navigation tree, as a path of node keys from the root;
 *                             empty for none
 */
public record SidecarState(Map<String, Boolean> simulationDirtyFlags, List<String> treeSelectionKeys) {
	public static final SidecarState EMPTY = new SidecarState(Map.of(), List.of());

	public SidecarState {
		simulationDirtyFlags = Map.copyOf(simulationDirtyFlags);
		treeSelectionKeys = List.copyOf(treeSelectionKeys);
	}

	/** @return this state with no place in the navigation tree: restoring it stays where the user is */
	SidecarState withoutPlace(){
		return new SidecarState(this.simulationDirtyFlags, List.of());
	}
}
