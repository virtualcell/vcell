# ExportSelection

A spatial selection: branch on 'kind'.

## Properties
Name | Type | Description | Notes
------------ | ------------- | ------------- | -------------
**kind** | **str** | Always &#39;membrane-curve&#39;. | 
**name** | **str** | The selection&#39;s name, printed in the export&#39;s header; absent for none. | [optional] 
**point** | [**ExportPoint**](ExportPoint.md) |  | 
**variable_kind** | [**SelectionVariableKind**](SelectionVariableKind.md) |  | 
**points** | [**List[ExportPoint]**](ExportPoint.md) | The poly-line&#39;s points, in microns, in order: at least two. | 
**membrane_curve** | [**List[ExportPoint]**](ExportPoint.md) | The membrane curve&#39;s points, in microns, in order. | 
**membrane_curve_closed** | **bool** | Whether the membrane curve is closed. | 
**membrane_indexes** | **List[int]** | Per segment of the membrane curve, the index it samples: the membrane element for a membrane variable, the membrane region for a membrane-region variable. | 
**segment** | **int** | The picked segment of the membrane curve. | 
**start** | [**ExportPoint**](ExportPoint.md) |  | 
**end** | [**ExportPoint**](ExportPoint.md) |  | 
**begin_segment** | **int** | The first selected segment. | 
**end_segment** | **int** | The last selected segment. | 
**direction_negative** | **bool** | Whether the selection runs from beginSegment to endSegment in the curve&#39;s negative direction. | 

## Example

```python
from vcell_client.models.export_selection import ExportSelection

# TODO update the JSON string below
json = "{}"
# create an instance of ExportSelection from a JSON string
export_selection_instance = ExportSelection.from_json(json)
# print the JSON string representation of the object
print ExportSelection.to_json()

# convert the object into a dict
export_selection_dict = export_selection_instance.to_dict()
# create an instance of ExportSelection from a dict
export_selection_form_dict = export_selection.from_dict(export_selection_dict)
```
[[Back to Model list]](../README.md#documentation-for-models) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to README]](../README.md)


