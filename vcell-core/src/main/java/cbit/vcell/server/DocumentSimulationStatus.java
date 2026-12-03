package cbit.vcell.server;

import org.vcell.util.document.KeyValue;

/**
 * One simulation's entry in a document's run-status view (docs/api-v2-run-control-design.md §2.1 #5/#6).
 *
 * @param simulationKey     the simulation, as the document links it
 * @param dataSimulationKey the simulation whose runs the status describes, as the server resolved it (§2.9,
 *                          {@code dataSimulationId}): the linked simulation, or its parent for a never-started child
 * @param status            the status; null if it never ran
 */
public record DocumentSimulationStatus(KeyValue simulationKey, KeyValue dataSimulationKey, SimulationStatus status) {
}
