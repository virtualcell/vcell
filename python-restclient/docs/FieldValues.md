# FieldValues

The values of one variable at one saved time: one value per element of the variable's kind (volume elements, membrane elements, or regions), in element index order, or the point's single value for a point variable (a point object's position), or only one subdomain's elements in ascending element index. A value is null where it is missing (outside the variable's domain, or no value stored); NaN and infinities are the strings \"NaN\", \"Infinity\", \"-Infinity\".

## Properties
Name | Type | Description | Notes
------------ | ------------- | ------------- | -------------
**variable** | **str** | The variable&#39;s name. | 
**kind** | [**VariableKind**](VariableKind.md) |  | 
**domain** | **str** | The subdomain or membrane the variable is defined on; null when it is defined everywhere. | [optional] 
**time_index** | **int** | The saved time, an index into the dataset&#39;s times. | 
**time** | **float** | The saved time itself, in seconds. | 
**mesh_id** | **str** | The mesh the values are indexed by. | 
**subdomain** | **str** | The subdomain the values were restricted to; null for the whole mesh. | [optional] 
**values_version** | **str** | Opaque version of these values; changes whenever they do. Also sent as the response&#39;s ETag. | 
**values** | **List[float]** | The values (Float64: a number, null where missing, or \&quot;NaN\&quot;, \&quot;Infinity\&quot;, \&quot;-Infinity\&quot;). Missing means outside the variable&#39;s domain, or a solver&#39;s no-value. On Chombo results a function&#39;s NaN is always sent as missing: Chombo cannot tell a value outside the domain from a NaN the expression produces inside it (0/0), so both are null here and cleared validity bits in Arrow. | 

## Example

```python
from vcell_client.models.field_values import FieldValues

# TODO update the JSON string below
json = "{}"
# create an instance of FieldValues from a JSON string
field_values_instance = FieldValues.from_json(json)
# print the JSON string representation of the object
print FieldValues.to_json()

# convert the object into a dict
field_values_dict = field_values_instance.to_dict()
# create an instance of FieldValues from a dict
field_values_form_dict = field_values.from_dict(field_values_dict)
```
[[Back to Model list]](../README.md#documentation-for-models) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to README]](../README.md)


