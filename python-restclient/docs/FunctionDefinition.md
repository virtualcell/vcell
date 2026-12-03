# FunctionDefinition

A function the client defines for this request only: a name and an expression of the dataset's variables, functions and t, x, y, z, in VCell's infix syntax.

## Properties
Name | Type | Description | Notes
------------ | ------------- | ------------- | -------------
**name** | **str** | The function&#39;s name: letters, digits and underscores, not starting with a digit; it must not be a name of the dataset or of another function of the request. | 
**expression** | **str** | The expression, in VCell&#39;s infix syntax. | 
**domain** | **str** | The compartment or membrane the function is defined on, as the mesh names it; values outside it are missing. Null (absent) when it is defined everywhere. | [optional] 
**kind** | [**VariableKind**](VariableKind.md) |  | [optional] 

## Example

```python
from vcell_client.models.function_definition import FunctionDefinition

# TODO update the JSON string below
json = "{}"
# create an instance of FunctionDefinition from a JSON string
function_definition_instance = FunctionDefinition.from_json(json)
# print the JSON string representation of the object
print FunctionDefinition.to_json()

# convert the object into a dict
function_definition_dict = function_definition_instance.to_dict()
# create an instance of FunctionDefinition from a dict
function_definition_form_dict = function_definition.from_dict(function_definition_dict)
```
[[Back to Model list]](../README.md#documentation-for-models) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to README]](../README.md)


