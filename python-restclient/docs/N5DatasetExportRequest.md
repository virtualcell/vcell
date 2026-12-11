# N5DatasetExportRequest

An N5 export of one job: a dataset in a new N5 container.

## Properties
Name | Type | Description | Notes
------------ | ------------- | ------------- | -------------
**simulation_id** | **str** | The simulation&#39;s id. | 
**job_index** | **int** | The job (scan index), from 0. | 
**variables** | **List[str]** | The variables exported, at least one: names of the dataset&#39;s variables and functions, or of &#39;functions&#39;. | 
**begin_time_index** | **int** | The first time exported, an index into the dataset&#39;s times. | 
**end_time_index** | **int** | The last time exported, an index into the dataset&#39;s times, at least beginTimeIndex. | 
**functions** | [**List[FunctionDefinition]**](FunctionDefinition.md) | Functions defined for this export only. | [optional] 
**compression** | [**N5Compression**](N5Compression.md) |  | 
**dataset_name** | **str** | The dataset&#39;s display name. | 
**sub_volumes** | **Dict[str, str]** | Sub-volume handle to name, written into the N5 metadata. | [optional] 
**labels** | [**ExportLabels**](ExportLabels.md) |  | [optional] 

## Example

```python
from vcell_client.models.n5_dataset_export_request import N5DatasetExportRequest

# TODO update the JSON string below
json = "{}"
# create an instance of N5DatasetExportRequest from a JSON string
n5_dataset_export_request_instance = N5DatasetExportRequest.from_json(json)
# print the JSON string representation of the object
print N5DatasetExportRequest.to_json()

# convert the object into a dict
n5_dataset_export_request_dict = n5_dataset_export_request_instance.to_dict()
# create an instance of N5DatasetExportRequest from a dict
n5_dataset_export_request_form_dict = n5_dataset_export_request.from_dict(n5_dataset_export_request_dict)
```
[[Back to Model list]](../README.md#documentation-for-models) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to README]](../README.md)


