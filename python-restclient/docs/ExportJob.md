# ExportJob

An export job: its state, and once completed its file (or N5 location).

## Properties
Name | Type | Description | Notes
------------ | ------------- | ------------- | -------------
**export_job_id** | **str** | The job&#39;s id: a decimal string, opaque. | 
**simulation_id** | **str** | The simulation named in the request (a table export&#39;s first). | 
**job_index** | **int** |  | 
**data_id** | **str** | The exported dataset, as VCell names it. | [optional] 
**format** | **str** | The format&#39;s path segment. | 
**state** | [**ExportJobState**](ExportJobState.md) |  | 
**progress** | **float** | Progress from 0 to 1; absent before the first. | [optional] 
**problem** | **str** | For a failed job, why it failed. | [optional] 
**created_at** | **datetime** |  | 
**updated_at** | **datetime** |  | 
**expires_at** | **datetime** |  | [optional] 
**file** | [**ExportFile**](ExportFile.md) |  | [optional] 
**n5** | [**ExportN5Location**](ExportN5Location.md) |  | [optional] 
**labels** | [**ExportLabels**](ExportLabels.md) |  | [optional] 

## Example

```python
from vcell_client.models.export_job import ExportJob

# TODO update the JSON string below
json = "{}"
# create an instance of ExportJob from a JSON string
export_job_instance = ExportJob.from_json(json)
# print the JSON string representation of the object
print ExportJob.to_json()

# convert the object into a dict
export_job_dict = export_job_instance.to_dict()
# create an instance of ExportJob from a dict
export_job_form_dict = export_job.from_dict(export_job_dict)
```
[[Back to Model list]](../README.md#documentation-for-models) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to README]](../README.md)


