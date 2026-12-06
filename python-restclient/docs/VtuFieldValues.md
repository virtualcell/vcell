# VtuFieldValues

The values of one VTU variable at one saved time: one value per cell (or point) of the variable's VTU mesh at that time, in the mesh's order. A value is null where the stored results hold none; NaN and infinities are the strings \"NaN\", \"Infinity\", \"-Infinity\".

## Properties
Name | Type | Description | Notes
------------ | ------------- | ------------- | -------------
**variable** | **str** | The variable&#39;s name. | 
**domain** | **str** | The VTU domain whose mesh the values belong to. | 
**time_index** | **int** | The saved time, an index into the dataset&#39;s times. | 
**time** | **float** | The saved time itself, in seconds. | 
**values_version** | **str** | Opaque version of these values; changes whenever they do. Also sent as the response&#39;s ETag. | 
**values** | **List[float]** | The values (Float64: a number, null where missing, or \&quot;NaN\&quot;, \&quot;Infinity\&quot;, \&quot;-Infinity\&quot;). | 

## Example

```python
from vcell_client.models.vtu_field_values import VtuFieldValues

# TODO update the JSON string below
json = "{}"
# create an instance of VtuFieldValues from a JSON string
vtu_field_values_instance = VtuFieldValues.from_json(json)
# print the JSON string representation of the object
print VtuFieldValues.to_json()

# convert the object into a dict
vtu_field_values_dict = vtu_field_values_instance.to_dict()
# create an instance of VtuFieldValues from a dict
vtu_field_values_form_dict = vtu_field_values.from_dict(vtu_field_values_dict)
```
[[Back to Model list]](../README.md#documentation-for-models) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to README]](../README.md)


