# AnimationExportRequest

An animated GIF or QuickTime export: the times as frames.

## Properties
Name | Type | Description | Notes
------------ | ------------- | ------------- | -------------
**simulation_id** | **str** | The simulation&#39;s id. | 
**job_index** | **int** | The job (scan index), from 0. | 
**variables** | **List[str]** | The variables exported, at least one: names of the dataset&#39;s variables and functions, or of &#39;functions&#39;. | 
**begin_time_index** | **int** | The first time exported, an index into the dataset&#39;s times. | 
**end_time_index** | **int** | The last time exported, an index into the dataset&#39;s times, at least beginTimeIndex. | 
**functions** | [**List[FunctionDefinition]**](FunctionDefinition.md) | Functions defined for this export only. | [optional] 
**geometry** | [**ExportGeometry**](ExportGeometry.md) |  | 
**rendering** | [**ExportRendering**](ExportRendering.md) |  | 
**duration_millis** | **float** | The whole animation&#39;s duration, in milliseconds, spread over the frames. | 
**looping** | **int** | Animated GIF only (required there): the GIF iteration count, 0 for forever. | [optional] 
**quality** | **float** | QuickTime only (required there): the quality, 0 to 1. | [optional] 
**qtvr** | **bool** | QuickTime only (required there): whether to write a QuickTime VR movie. | [optional] 
**labels** | [**ExportLabels**](ExportLabels.md) |  | [optional] 

## Example

```python
from vcell_client.models.animation_export_request import AnimationExportRequest

# TODO update the JSON string below
json = "{}"
# create an instance of AnimationExportRequest from a JSON string
animation_export_request_instance = AnimationExportRequest.from_json(json)
# print the JSON string representation of the object
print AnimationExportRequest.to_json()

# convert the object into a dict
animation_export_request_dict = animation_export_request_instance.to_dict()
# create an instance of AnimationExportRequest from a dict
animation_export_request_form_dict = animation_export_request.from_dict(animation_export_request_dict)
```
[[Back to Model list]](../README.md#documentation-for-models) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to README]](../README.md)


