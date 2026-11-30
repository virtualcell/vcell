# SimulationJob

One job of a simulation run: one point of its parameter scan. A run has one job per scan point; the trials of a stochastic solver run inside a job and are not listed.

## Properties
Name | Type | Description | Notes
------------ | ------------- | ------------- | -------------
**simulation_id** | **str** | The simulation. | 
**run_id** | **str** | The run this job belongs to, unique within the simulation. | 
**job_index** | **int** | The job&#39;s index in the run, from 0: its scan point. | 
**task_id** | **str** | The job&#39;s task id: the run, plus a server retry counter. | 
**state** | [**JobState**](JobState.md) |  | 
**message** | **str** | The job&#39;s latest status message, safe to show to a user. | [optional] 
**phase** | **str** | The phase a running solver names (&#39;meshing&#39;, &#39;solving&#39;), when it names one; otherwise null. | [optional] 
**progress** | **float** | Progress of a running job, from 0 to 1; null when not known or not running. | [optional] 
**estimated_duration_seconds** | **int** | The job&#39;s estimated total duration in seconds (not the time remaining), from solvers that estimate it; null when not known. | [optional] 
**submitted_at** | **datetime** |  | [optional] 
**started_at** | **datetime** |  | [optional] 
**updated_at** | **datetime** |  | [optional] 
**ended_at** | **datetime** |  | [optional] 
**has_data** | **bool** | True once the job has written results that can be read. | 
**site** | **str** | The VCell site that runs the job. | [optional] 
**compute_host** | **str** | The compute host. Filled only for the simulation&#39;s owner and administrators; null for everyone else. | [optional] 
**batch_job_id** | **str** | The batch scheduler&#39;s job id. Filled only for the simulation&#39;s owner and administrators; null for everyone else. | [optional] 

## Example

```python
from vcell_client.models.simulation_job import SimulationJob

# TODO update the JSON string below
json = "{}"
# create an instance of SimulationJob from a JSON string
simulation_job_instance = SimulationJob.from_json(json)
# print the JSON string representation of the object
print SimulationJob.to_json()

# convert the object into a dict
simulation_job_dict = simulation_job_instance.to_dict()
# create an instance of SimulationJob from a dict
simulation_job_form_dict = simulation_job.from_dict(simulation_job_dict)
```
[[Back to Model list]](../README.md#documentation-for-models) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to README]](../README.md)


