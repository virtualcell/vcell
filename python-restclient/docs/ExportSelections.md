# ExportSelections

The values at spatial selections: points and curves (CSV and HDF5 only).

## Properties
Name | Type | Description | Notes
------------ | ------------- | ------------- | -------------
**kind** | **str** | Always &#39;selections&#39;. | 
**selections** | [**List[ExportSelection]**](ExportSelection.md) | The selections, at least one. | 

## Example

```python
from vcell_client.models.export_selections import ExportSelections

# TODO update the JSON string below
json = "{}"
# create an instance of ExportSelections from a JSON string
export_selections_instance = ExportSelections.from_json(json)
# print the JSON string representation of the object
print ExportSelections.to_json()

# convert the object into a dict
export_selections_dict = export_selections_instance.to_dict()
# create an instance of ExportSelections from a dict
export_selections_form_dict = export_selections.from_dict(export_selections_dict)
```
[[Back to Model list]](../README.md#documentation-for-models) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to README]](../README.md)


