# MembraneCurveSelection

A run of segments along a membrane curve of the viewed slice.

## Properties
Name | Type | Description | Notes
------------ | ------------- | ------------- | -------------
**kind** | **str** | Always &#39;membrane-curve&#39;. | 
**name** | **str** | The selection&#39;s name, printed in the export&#39;s header; absent for none. | [optional] 
**start** | [**ExportPoint**](ExportPoint.md) |  | 
**end** | [**ExportPoint**](ExportPoint.md) |  | 
**membrane_curve** | [**List[ExportPoint]**](ExportPoint.md) | The membrane curve&#39;s points, in microns, in order. | 
**membrane_curve_closed** | **bool** | Whether the membrane curve is closed. | 
**membrane_indexes** | **List[int]** | Per segment of the membrane curve, the index it samples: the membrane element for a membrane variable, the membrane region for a membrane-region variable. | 
**begin_segment** | **int** | The first selected segment. | 
**end_segment** | **int** | The last selected segment. | 
**direction_negative** | **bool** | Whether the selection runs from beginSegment to endSegment in the curve&#39;s negative direction. | 
**variable_kind** | [**SelectionVariableKind**](SelectionVariableKind.md) |  | 

## Example

```python
from vcell_client.models.membrane_curve_selection import MembraneCurveSelection

# TODO update the JSON string below
json = "{}"
# create an instance of MembraneCurveSelection from a JSON string
membrane_curve_selection_instance = MembraneCurveSelection.from_json(json)
# print the JSON string representation of the object
print MembraneCurveSelection.to_json()

# convert the object into a dict
membrane_curve_selection_dict = membrane_curve_selection_instance.to_dict()
# create an instance of MembraneCurveSelection from a dict
membrane_curve_selection_form_dict = membrane_curve_selection.from_dict(membrane_curve_selection_dict)
```
[[Back to Model list]](../README.md#documentation-for-models) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to README]](../README.md)


