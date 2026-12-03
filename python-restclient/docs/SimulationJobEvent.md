# SimulationJobEvent

A simulation job changed state or reported progress. Sent to the simulation's owner.

## Properties
Name | Type | Description | Notes
------------ | ------------- | ------------- | -------------
**type** | **str** | Always &#39;simulation-job&#39;. | 
**event_id** | **str** | The event&#39;s id. | 
**occurred_at** | **datetime** |  | 
**job** | [**SimulationJob**](SimulationJob.md) |  | 

## Example

```python
from vcell_client.models.simulation_job_event import SimulationJobEvent

# TODO update the JSON string below
json = "{}"
# create an instance of SimulationJobEvent from a JSON string
simulation_job_event_instance = SimulationJobEvent.from_json(json)
# print the JSON string representation of the object
print SimulationJobEvent.to_json()

# convert the object into a dict
simulation_job_event_dict = simulation_job_event_instance.to_dict()
# create an instance of SimulationJobEvent from a dict
simulation_job_event_form_dict = simulation_job_event.from_dict(simulation_job_event_dict)
```
[[Back to Model list]](../README.md#documentation-for-models) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to README]](../README.md)


