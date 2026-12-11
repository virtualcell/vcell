# ExportGeometry

What part of the geometry is exported: branch on 'kind'.

## Properties
Name | Type | Description | Notes
------------ | ------------- | ------------- | -------------
**kind** | **str** | Always &#39;full&#39;. | 
**selections** | [**List[ExportSelection]**](ExportSelection.md) | The selections, at least one. | 
**axis** | **int** | The axis the volume is sliced along; absent for NRRD. | 
**slice_index** | **int** | The slice&#39;s index along the axis, from 0. | 

## Example

```python
from vcell_client.models.export_geometry import ExportGeometry

# TODO update the JSON string below
json = "{}"
# create an instance of ExportGeometry from a JSON string
export_geometry_instance = ExportGeometry.from_json(json)
# print the JSON string representation of the object
print ExportGeometry.to_json()

# convert the object into a dict
export_geometry_dict = export_geometry_instance.to_dict()
# create an instance of ExportGeometry from a dict
export_geometry_form_dict = export_geometry.from_dict(export_geometry_dict)
```
[[Back to Model list]](../README.md#documentation-for-models) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to README]](../README.md)


