# SimulationRun

One run of a simulation: the jobs one start created, one per point of its parameter scan.

## Properties
Name | Type | Description | Notes
------------ | ------------- | ------------- | -------------
**simulation_id** | **str** | The simulation, as the request names it or the document links it. | 
**data_simulation_id** | **str** | The simulation that holds the runs and results: the named simulation, or, while the named simulation has never been started, the parent it was saved as equivalent to (its parentSimRef) when both have the same owner. Read the results with this id. | 
**run_id** | **str** | The run, unique within the simulation. | 
**owner_id** | **str** | The simulation&#39;s owner, who started the run. | 
**owner_name** | **str** | The owner&#39;s user name. | 
**state** | [**SimulationState**](SimulationState.md) |  | 
**job_count** | **int** | How many jobs the run has (its scan count). | 
**stop_requested** | **bool** | True while a stop of this run has been requested and not yet carried out. | 
**submitted_at** | **datetime** |  | [optional] 
**has_data** | **bool** | True once any job has written results that can be read. | 
**jobs** | [**List[SimulationJob]**](SimulationJob.md) | The run&#39;s jobs, by job index. | 

## Example

```python
from vcell_client.models.simulation_run import SimulationRun

# TODO update the JSON string below
json = "{}"
# create an instance of SimulationRun from a JSON string
simulation_run_instance = SimulationRun.from_json(json)
# print the JSON string representation of the object
print SimulationRun.to_json()

# convert the object into a dict
simulation_run_dict = simulation_run_instance.to_dict()
# create an instance of SimulationRun from a dict
simulation_run_form_dict = simulation_run.from_dict(simulation_run_dict)
```
[[Back to Model list]](../README.md#documentation-for-models) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to README]](../README.md)


