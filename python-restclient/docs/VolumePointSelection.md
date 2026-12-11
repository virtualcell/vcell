# VolumePointSelection

A point sampled from a volume, volume-region or post-processing variable.

## Properties
Name | Type | Description | Notes
------------ | ------------- | ------------- | -------------
**kind** | **str** | Always &#39;volume-point&#39;. | 
**name** | **str** | The selection&#39;s name, printed in the export&#39;s header; absent for none. | [optional] 
**point** | [**ExportPoint**](ExportPoint.md) |  | 
**variable_kind** | [**SelectionVariableKind**](SelectionVariableKind.md) |  | 

## Example

```python
from vcell_client.models.volume_point_selection import VolumePointSelection

# TODO update the JSON string below
json = "{}"
# create an instance of VolumePointSelection from a JSON string
volume_point_selection_instance = VolumePointSelection.from_json(json)
# print the JSON string representation of the object
print VolumePointSelection.to_json()

# convert the object into a dict
volume_point_selection_dict = volume_point_selection_instance.to_dict()
# create an instance of VolumePointSelection from a dict
volume_point_selection_form_dict = volume_point_selection.from_dict(volume_point_selection_dict)
```
[[Back to Model list]](../README.md#documentation-for-models) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to README]](../README.md)


