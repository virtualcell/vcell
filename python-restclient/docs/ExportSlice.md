# ExportSlice

One slice: the plane normal to 'axis' at 'sliceIndex'.

## Properties
Name | Type | Description | Notes
------------ | ------------- | ------------- | -------------
**kind** | **str** | Always &#39;slice&#39;. | 
**axis** | **int** | The axis normal to the slice: 0 x, 1 y, 2 z. | 
**slice_index** | **int** | The slice&#39;s index along the axis, from 0. | 

## Example

```python
from vcell_client.models.export_slice import ExportSlice

# TODO update the JSON string below
json = "{}"
# create an instance of ExportSlice from a JSON string
export_slice_instance = ExportSlice.from_json(json)
# print the JSON string representation of the object
print ExportSlice.to_json()

# convert the object into a dict
export_slice_dict = export_slice_instance.to_dict()
# create an instance of ExportSlice from a dict
export_slice_form_dict = export_slice.from_dict(export_slice_dict)
```
[[Back to Model list]](../README.md#documentation-for-models) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to README]](../README.md)


