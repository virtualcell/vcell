/**
 * Simulation run control, run status and job queries under {@code /api/v2/simulations},
 * {@code /api/v2/biomodels/.../simulation-run-statuses} and {@code .../simulation-jobs}
 * (docs/api-v2-run-control-design.md §2).
 *
 * <p>A <b>run</b> is one start of a simulation; it has one <b>job</b> per point of the parameter scan.
 * Trials of a stochastic solver run inside a job and are never jobs.
 */
package org.vcell.api.dto.simulations;
