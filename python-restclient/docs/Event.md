# Event

One event: a notification that a resource changed. Branch on 'type' and ignore types you do not know; new types may be added.

## Properties
Name | Type | Description | Notes
------------ | ------------- | ------------- | -------------
**type** | **str** | Always &#39;announcement&#39;. | 
**event_id** | **str** | The event&#39;s id. | 
**occurred_at** | **datetime** |  | 
**job** | [**SimulationJob**](SimulationJob.md) |  | 
**export_job_id** | **str** | The export job. | 
**simulation_id** | **str** | The simulation whose results are exported; null for an export that is not of one simulation. | [optional] 
**data_id** | **str** | The exported dataset, as VCell names it (a simulation job&#39;s results, or field data). | [optional] 
**state** | [**ExportJobState**](ExportJobState.md) |  | 
**progress** | **float** | Progress from 0 to 1, for state &#39;progress&#39;; otherwise null. | [optional] 
**format** | **str** | The export format. | [optional] 
**location** | **str** | Where the finished export can be downloaded, for state &#39;completed&#39;. | [optional] 
**message** | **str** | The new announcement; null when it was cleared. | [optional] 

## Example

```python
from vcell_client.models.event import Event

# TODO update the JSON string below
json = "{}"
# create an instance of Event from a JSON string
event_instance = Event.from_json(json)
# print the JSON string representation of the object
print Event.to_json()

# convert the object into a dict
event_dict = event_instance.to_dict()
# create an instance of Event from a dict
event_form_dict = event.from_dict(event_dict)
```
[[Back to Model list]](../README.md#documentation-for-models) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to README]](../README.md)


