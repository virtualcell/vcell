# ExportDisplay

How one variable is drawn: its colour map, its scale range (absent for automatic), special colours, and whether the range is automatic and taken over all times.

## Properties
Name | Type | Description | Notes
------------ | ------------- | ------------- | -------------
**color_mode** | **str** | The colour map&#39;s name, as the desktop names it. | 
**scale_min** | **float** | The low end of the scale; absent with scaleMax for none. | [optional] 
**scale_max** | **float** | The high end of the scale; absent with scaleMin for none. | [optional] 
**special_colors** | **List[int]** | The special colours (RGB integers) for below range, above range, not in domain and the like, in the desktop&#39;s order; absent for the defaults. | [optional] 
**auto** | **bool** | Whether the scale range is chosen automatically. | 
**all_times** | **bool** | Whether an automatic range covers all times, not each frame&#39;s. | 

## Example

```python
from vcell_client.models.export_display import ExportDisplay

# TODO update the JSON string below
json = "{}"
# create an instance of ExportDisplay from a JSON string
export_display_instance = ExportDisplay.from_json(json)
# print the JSON string representation of the object
print ExportDisplay.to_json()

# convert the object into a dict
export_display_dict = export_display_instance.to_dict()
# create an instance of ExportDisplay from a dict
export_display_form_dict = export_display.from_dict(export_display_dict)
```
[[Back to Model list]](../README.md#documentation-for-models) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to README]](../README.md)


