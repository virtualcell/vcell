package org.vcell.api.messaging;

import cbit.vcell.server.SimulationStatus;
import cbit.vcell.solver.VCSimulationIdentifier;

/**
 * Receives the simulation statuses the {@code /api/v2} run-control facade reads by polling, which stand in for
 * status events until the desktop reads v2 events (step 8b; docs/api-v2-run-control-design.md §4.1, §4.2). The
 * desktop's job manager caches the status and notifies the windows as it does for a status event.
 */
public interface PolledSimulationStatusListener {

    /**
     * @param vcSimulationIdentifier the simulation whose status changed, by the key the desktop caches it under
     * @param simulationStatus       its new status; null if it never ran
     * @param newData                true when the status says there is (new) data to show
     * @param newFailure             true when the simulation has just failed (the windows tell the user)
     * @param jobIndex               the job the change concerns (the failed job, else the first job that changed)
     */
    void simulationStatusPolled(VCSimulationIdentifier vcSimulationIdentifier, SimulationStatus simulationStatus,
                                boolean newData, boolean newFailure, int jobIndex);
}
