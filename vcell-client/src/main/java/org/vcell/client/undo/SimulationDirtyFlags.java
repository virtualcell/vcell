package org.vcell.client.undo;

import cbit.vcell.solver.Simulation;
import cbit.vcell.solver.SimulationOwner;

import java.util.HashMap;
import java.util.Map;

/**
 * Carries <code>Simulation.getIsDirty()</code> (edited since it last ran) across a history step, which VCML does not
 * store. A simulation is known by its owner's name (application or math model) and its own name, which a snapshot keeps.
 */
public final class SimulationDirtyFlags {
	private SimulationDirtyFlags(){}

	/** @return each simulation's dirty flag, keyed by <code>keyOf</code> */
	public static Map<String, Boolean> capture(Simulation[] simulations){
		Map<String, Boolean> dirtyFlags = new HashMap<>();
		if (null == simulations) return dirtyFlags;
		for (Simulation simulation : simulations) dirtyFlags.put(SimulationDirtyFlags.keyOf(simulation), simulation.getIsDirty());
		return dirtyFlags;
	}

	/** Sets each simulation's dirty flag from a capture; a simulation not in it is left as it is. */
	public static void apply(Simulation[] simulations, Map<String, Boolean> dirtyFlags){
		if (null == simulations) return;
		for (Simulation simulation : simulations) {
			Boolean isDirty = dirtyFlags.get(SimulationDirtyFlags.keyOf(simulation));
			if (null == isDirty) continue;
			simulation.setIsDirty(isDirty);
		}
	}

	static String keyOf(Simulation simulation){
		SimulationOwner simulationOwner = simulation.getSimulationOwner();
		String ownerName = null == simulationOwner ? "" : simulationOwner.getName();
		return ownerName + "\u0000" + simulation.getName();
	}
}
