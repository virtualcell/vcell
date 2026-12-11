# MembranePointSelection

A point on a membrane: one segment of a membrane curve of the viewed slice.

## Properties
Name | Type | Description | Notes
------------ | ------------- | ------------- | -------------
**kind** | **str** | Always &#39;membrane-point&#39;. | 
**name** | **str** | The selection&#39;s name, printed in the export&#39;s header; absent for none. | [optional] 
**point** | [**ExportPoint**](ExportPoint.md) |  | 
**membrane_curve** | [**List[ExportPoint]**](ExportPoint.md) | The membrane curve&#39;s points, in microns, in order. | 
**membrane_curve_closed** | **bool** | Whether the membrane curve is closed. | 
**membrane_indexes** | **List[int]** | Per segment of the membrane curve, the index it samples: the membrane element for a membrane variable, the membrane region for a membrane-region variable. | 
**segment** | **int** | The picked segment of the membrane curve. | 
**variable_kind** | [**SelectionVariableKind**](SelectionVariableKind.md) |  | 

## Example

```python
from vcell_client.models.membrane_point_selection import MembranePointSelection

# TODO update the JSON string below
json = "{}"
# create an instance of MembranePointSelection from a JSON string
membrane_point_selection_instance = MembranePointSelection.from_json(json)
# print the JSON string representation of the object
print MembranePointSelection.to_json()

# convert the object into a dict
membrane_point_selection_dict = membrane_point_selection_instance.to_dict()
# create an instance of MembranePointSelection from a dict
membrane_point_selection_form_dict = membrane_point_selection.from_dict(membrane_point_selection_dict)
```
[[Back to Model list]](../README.md#documentation-for-models) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to README]](../README.md)


