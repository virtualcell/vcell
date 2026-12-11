# VolumeExportRequest

An NRRD, UCD, VTK or PLY export of one job.

## Properties
Name | Type | Description | Notes
------------ | ------------- | ------------- | -------------
**simulation_id** | **str** | The simulation&#39;s id. | 
**job_index** | **int** | The job (scan index), from 0. | 
**variables** | **List[str]** | The variables exported, at least one: names of the dataset&#39;s variables and functions, or of &#39;functions&#39;. | 
**begin_time_index** | **int** | The first time exported, an index into the dataset&#39;s times. | 
**end_time_index** | **int** | The last time exported, an index into the dataset&#39;s times, at least beginTimeIndex. | 
**functions** | [**List[FunctionDefinition]**](FunctionDefinition.md) | Functions defined for this export only. | [optional] 
**geometry** | [**ExportGeometry**](ExportGeometry.md) |  | [optional] 
**layout** | [**NrrdLayout**](NrrdLayout.md) |  | [optional] 
**separate_header** | **bool** | NRRD only (required there): whether the header is a separate file. | [optional] 
**displays** | [**List[ExportDisplay]**](ExportDisplay.md) | PLY only (required there): one per variable. | [optional] 
**labels** | [**ExportLabels**](ExportLabels.md) |  | [optional] 

## Example

```python
from vcell_client.models.volume_export_request import VolumeExportRequest

# TODO update the JSON string below
json = "{}"
# create an instance of VolumeExportRequest from a JSON string
volume_export_request_instance = VolumeExportRequest.from_json(json)
# print the JSON string representation of the object
print VolumeExportRequest.to_json()

# convert the object into a dict
volume_export_request_dict = volume_export_request_instance.to_dict()
# create an instance of VolumeExportRequest from a dict
volume_export_request_form_dict = volume_export_request.from_dict(volume_export_request_dict)
```
[[Back to Model list]](../README.md#documentation-for-models) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to README]](../README.md)


