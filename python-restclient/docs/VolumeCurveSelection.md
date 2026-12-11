# VolumeCurveSelection

A poly-line sampled through a volume, volume-region or post-processing variable.

## Properties
Name | Type | Description | Notes
------------ | ------------- | ------------- | -------------
**kind** | **str** | Always &#39;volume-curve&#39;. | 
**name** | **str** | The selection&#39;s name, printed in the export&#39;s header; absent for none. | [optional] 
**points** | [**List[ExportPoint]**](ExportPoint.md) | The poly-line&#39;s points, in microns, in order: at least two. | 
**variable_kind** | [**SelectionVariableKind**](SelectionVariableKind.md) |  | 

## Example

```python
from vcell_client.models.volume_curve_selection import VolumeCurveSelection

# TODO update the JSON string below
json = "{}"
# create an instance of VolumeCurveSelection from a JSON string
volume_curve_selection_instance = VolumeCurveSelection.from_json(json)
# print the JSON string representation of the object
print VolumeCurveSelection.to_json()

# convert the object into a dict
volume_curve_selection_dict = volume_curve_selection_instance.to_dict()
# create an instance of VolumeCurveSelection from a dict
volume_curve_selection_form_dict = volume_curve_selection.from_dict(volume_curve_selection_dict)
```
[[Back to Model list]](../README.md#documentation-for-models) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to README]](../README.md)


