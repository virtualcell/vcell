# ExportJobEvent

An export job started, progressed, completed or failed. Sent to the user who requested the export.

## Properties
Name | Type | Description | Notes
------------ | ------------- | ------------- | -------------
**type** | **str** | Always &#39;export-job&#39;. | 
**event_id** | **str** | The event&#39;s id. | 
**occurred_at** | **datetime** |  | 
**export_job_id** | **str** | The export job. | 
**simulation_id** | **str** | The simulation whose results are exported; null for an export that is not of one simulation. | [optional] 
**data_id** | **str** | The exported dataset, as VCell names it (a simulation job&#39;s results, or field data). | [optional] 
**state** | [**ExportJobState**](ExportJobState.md) |  | 
**progress** | **float** | Progress from 0 to 1, for state &#39;progress&#39;; otherwise null. | [optional] 
**format** | **str** | The export format. | [optional] 
**location** | **str** | Where the finished export can be downloaded, for state &#39;completed&#39;. | [optional] 

## Example

```python
from vcell_client.models.export_job_event import ExportJobEvent

# TODO update the JSON string below
json = "{}"
# create an instance of ExportJobEvent from a JSON string
export_job_event_instance = ExportJobEvent.from_json(json)
# print the JSON string representation of the object
print ExportJobEvent.to_json()

# convert the object into a dict
export_job_event_dict = export_job_event_instance.to_dict()
# create an instance of ExportJobEvent from a dict
export_job_event_form_dict = export_job_event.from_dict(export_job_event_dict)
```
[[Back to Model list]](../README.md#documentation-for-models) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to README]](../README.md)


