# ImageExportRequest

A GIF or JPEG export: one image per time (and per variable unless overlaid).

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
**quality** | **float** | JPEG only (required there): the quality, 0 to 1. | [optional] 
**labels** | [**ExportLabels**](ExportLabels.md) |  | [optional] 

## Example

```python
from vcell_client.models.image_export_request import ImageExportRequest

# TODO update the JSON string below
json = "{}"
# create an instance of ImageExportRequest from a JSON string
image_export_request_instance = ImageExportRequest.from_json(json)
# print the JSON string representation of the object
print ImageExportRequest.to_json()

# convert the object into a dict
image_export_request_dict = image_export_request_instance.to_dict()
# create an instance of ImageExportRequest from a dict
image_export_request_form_dict = image_export_request.from_dict(image_export_request_dict)
```
[[Back to Model list]](../README.md#documentation-for-models) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to README]](../README.md)


