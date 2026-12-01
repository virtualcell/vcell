# SimulationRunStatus

The run status of one simulation: the state of its latest run, or 'never-ran'.

## Properties
Name | Type | Description | Notes
------------ | ------------- | ------------- | -------------
**simulation_id** | **str** | The simulation. | 
**state** | [**SimulationState**](SimulationState.md) |  | 
**detail** | **str** | The status message of the job that decided the state, safe to show to a user; null when the simulation never ran. | [optional] 
**has_data** | **bool** | True once the latest run has results that can be read. | 
**latest_run** | [**SimulationRun**](SimulationRun.md) |  | [optional] 

## Example

```python
from vcell_client.models.simulation_run_status import SimulationRunStatus

# TODO update the JSON string below
json = "{}"
# create an instance of SimulationRunStatus from a JSON string
simulation_run_status_instance = SimulationRunStatus.from_json(json)
# print the JSON string representation of the object
print SimulationRunStatus.to_json()

# convert the object into a dict
simulation_run_status_dict = simulation_run_status_instance.to_dict()
# create an instance of SimulationRunStatus from a dict
simulation_run_status_form_dict = simulation_run_status.from_dict(simulation_run_status_dict)
```
[[Back to Model list]](../README.md#documentation-for-models) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to README]](../README.md)


