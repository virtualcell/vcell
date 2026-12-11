# ExportLabels

Labels for display only: the model, application and simulation names, the application type, the scan's parameter values, and whether the results are non-spatial. Never read to produce the export.

## Properties
Name | Type | Description | Notes
------------ | ------------- | ------------- | -------------
**bio_model_name** | **str** |  | [optional] 
**application_name** | **str** |  | [optional] 
**simulation_name** | **str** |  | [optional] 
**application_type** | **str** |  | [optional] 
**scan_parameter_values** | **List[str]** |  | [optional] 
**non_spatial** | **bool** |  | 

## Example

```python
from vcell_client.models.export_labels import ExportLabels

# TODO update the JSON string below
json = "{}"
# create an instance of ExportLabels from a JSON string
export_labels_instance = ExportLabels.from_json(json)
# print the JSON string representation of the object
print ExportLabels.to_json()

# convert the object into a dict
export_labels_dict = export_labels_instance.to_dict()
# create an instance of ExportLabels from a dict
export_labels_form_dict = export_labels.from_dict(export_labels_dict)
```
[[Back to Model list]](../README.md#documentation-for-models) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to README]](../README.md)


