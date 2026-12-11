# ExportFull

The whole geometry. CSV, HDF5, images and animations need 'axis', the axis it is sliced along (0 x, 1 y, 2 z); NRRD takes none.

## Properties
Name | Type | Description | Notes
------------ | ------------- | ------------- | -------------
**kind** | **str** | Always &#39;full&#39;. | 
**axis** | **int** | The axis the volume is sliced along; absent for NRRD. | [optional] 

## Example

```python
from vcell_client.models.export_full import ExportFull

# TODO update the JSON string below
json = "{}"
# create an instance of ExportFull from a JSON string
export_full_instance = ExportFull.from_json(json)
# print the JSON string representation of the object
print ExportFull.to_json()

# convert the object into a dict
export_full_dict = export_full_instance.to_dict()
# create an instance of ExportFull from a dict
export_full_form_dict = export_full.from_dict(export_full_dict)
```
[[Back to Model list]](../README.md#documentation-for-models) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to README]](../README.md)


