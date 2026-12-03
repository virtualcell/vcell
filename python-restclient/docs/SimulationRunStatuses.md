# SimulationRunStatuses

The run status of every simulation the document links, one entry per simulation.

## Properties
Name | Type | Description | Notes
------------ | ------------- | ------------- | -------------
**statuses** | [**List[SimulationRunStatus]**](SimulationRunStatus.md) | One entry per simulation; an empty list when the document links none. | 

## Example

```python
from vcell_client.models.simulation_run_statuses import SimulationRunStatuses

# TODO update the JSON string below
json = "{}"
# create an instance of SimulationRunStatuses from a JSON string
simulation_run_statuses_instance = SimulationRunStatuses.from_json(json)
# print the JSON string representation of the object
print SimulationRunStatuses.to_json()

# convert the object into a dict
simulation_run_statuses_dict = simulation_run_statuses_instance.to_dict()
# create an instance of SimulationRunStatuses from a dict
simulation_run_statuses_form_dict = simulation_run_statuses.from_dict(simulation_run_statuses_dict)
```
[[Back to Model list]](../README.md#documentation-for-models) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to README]](../README.md)


