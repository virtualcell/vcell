# SimulationJobSummary

One simulation job in a job query, with the simulation and document it belongs to.

## Properties
Name | Type | Description | Notes
------------ | ------------- | ------------- | -------------
**simulation_id** | **str** | The simulation. | 
**simulation_name** | **str** | The simulation&#39;s name. | [optional] 
**run_id** | **str** | The run this job belongs to. | 
**job_index** | **int** | The job&#39;s index in the run, from 0. | 
**task_id** | **str** | The job&#39;s task id. | 
**state** | [**JobState**](JobState.md) |  | 
**message** | **str** | The job&#39;s latest status message, safe to show to a user. | [optional] 
**solver** | **str** | The solver, by the name VCell shows for it. | [optional] 
**submitted_at** | **datetime** |  | [optional] 
**has_data** | **bool** | True once the job has written results that can be read. | 
**site** | **str** | The VCell site that runs the job. | [optional] 
**document** | [**DocumentLink**](DocumentLink.md) |  | [optional] 
**owner_name** | **str** | The simulation owner&#39;s user name. Filled only in the administrators&#39; query. | [optional] 

## Example

```python
from vcell_client.models.simulation_job_summary import SimulationJobSummary

# TODO update the JSON string below
json = "{}"
# create an instance of SimulationJobSummary from a JSON string
simulation_job_summary_instance = SimulationJobSummary.from_json(json)
# print the JSON string representation of the object
print SimulationJobSummary.to_json()

# convert the object into a dict
simulation_job_summary_dict = simulation_job_summary_instance.to_dict()
# create an instance of SimulationJobSummary from a dict
simulation_job_summary_form_dict = simulation_job_summary.from_dict(simulation_job_summary_dict)
```
[[Back to Model list]](../README.md#documentation-for-models) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to README]](../README.md)


