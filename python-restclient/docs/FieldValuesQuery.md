# FieldValuesQuery

Asks for the values of one variable at one saved time, where the variable may be one of the functions defined in the body.

## Properties
Name | Type | Description | Notes
------------ | ------------- | ------------- | -------------
**variable** | **str** | The variable: a name of the dataset or of a function in functions. | 
**time_index** | **int** | The saved time, an index into the dataset&#39;s times, from 0. | 
**subdomain** | **str** | Only this subdomain&#39;s elements; null (absent) for the whole mesh. | [optional] 
**functions** | [**List[FunctionDefinition]**](FunctionDefinition.md) | Functions defined for this request (at most 50); absent or empty for none. | [optional] 

## Example

```python
from vcell_client.models.field_values_query import FieldValuesQuery

# TODO update the JSON string below
json = "{}"
# create an instance of FieldValuesQuery from a JSON string
field_values_query_instance = FieldValuesQuery.from_json(json)
# print the JSON string representation of the object
print FieldValuesQuery.to_json()

# convert the object into a dict
field_values_query_dict = field_values_query_instance.to_dict()
# create an instance of FieldValuesQuery from a dict
field_values_query_form_dict = field_values_query.from_dict(field_values_query_dict)
```
[[Back to Model list]](../README.md#documentation-for-models) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to README]](../README.md)


