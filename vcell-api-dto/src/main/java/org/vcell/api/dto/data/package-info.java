/**
 * Simulation data under {@code /api/v2/data} (the data area, D-22): the metadata of a dataset, which is one job
 * of a simulation's results or one field data set (docs/api-v2-dataset-metadata-design.md §2), and a dataset's
 * meshes, field values and particles (docs/api-v2-field-values-mesh-design.md §2).
 *
 * <p>A dataset is one (simulation, job index); the job index is the parameter scan point. Trials of a stochastic
 * run are inside a job and are never identifiable.
 */
package org.vcell.api.dto.data;
