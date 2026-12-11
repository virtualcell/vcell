# ExportPoint

A point in the model's world coordinates, in microns.

## Properties
Name | Type | Description | Notes
------------ | ------------- | ------------- | -------------
**x** | **float** |  | 
**y** | **float** |  | 
**z** | **float** |  | 

## Example

```python
from vcell_client.models.export_point import ExportPoint

# TODO update the JSON string below
json = "{}"
# create an instance of ExportPoint from a JSON string
export_point_instance = ExportPoint.from_json(json)
# print the JSON string representation of the object
print ExportPoint.to_json()

# convert the object into a dict
export_point_dict = export_point_instance.to_dict()
# create an instance of ExportPoint from a dict
export_point_form_dict = export_point.from_dict(export_point_dict)
```
[[Back to Model list]](../README.md#documentation-for-models) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to README]](../README.md)


