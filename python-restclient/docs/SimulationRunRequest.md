# SimulationRunRequest

A request to start or stop a simulation run. The server carries it out within a few seconds; read it again until it is no longer 'pending'.

## Properties
Name | Type | Description | Notes
------------ | ------------- | ------------- | -------------
**request_id** | **str** | The request. | 
**simulation_id** | **str** | The simulation named in the request. | 
**data_simulation_id** | **str** | The simulation the request was recorded on, which holds the runs: the named simulation (always, for a start), or the parent it was saved as equivalent to (its parentSimRef) when both have the same owner and the named simulation has never been started. | 
**kind** | [**RunRequestKind**](RunRequestKind.md) |  | 
**state** | [**RunRequestState**](RunRequestState.md) |  | 
**run_id** | **str** | For an accepted start, the run it created; for a stop, the run to stop. Otherwise null. | [optional] 
**problem** | [**Problem**](Problem.md) |  | [optional] 
**requested_at** | **datetime** |  | [optional] 
**processed_at** | **datetime** |  | [optional] 

## Example

```python
from vcell_client.models.simulation_run_request import SimulationRunRequest

# TODO update the JSON string below
json = "{}"
# create an instance of SimulationRunRequest from a JSON string
simulation_run_request_instance = SimulationRunRequest.from_json(json)
# print the JSON string representation of the object
print SimulationRunRequest.to_json()

# convert the object into a dict
simulation_run_request_dict = simulation_run_request_instance.to_dict()
# create an instance of SimulationRunRequest from a dict
simulation_run_request_form_dict = simulation_run_request.from_dict(simulation_run_request_dict)
```
[[Back to Model list]](../README.md#documentation-for-models) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to README]](../README.md)


