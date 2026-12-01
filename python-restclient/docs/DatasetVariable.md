# DatasetVariable

One variable or function of a dataset. The functions are those stored with the results.

## Properties
Name | Type | Description | Notes
------------ | ------------- | ------------- | -------------
**name** | **str** | The variable&#39;s name, unique within the dataset. | 
**display_name** | **str** | The name to show to a user. | 
**kind** | [**VariableKind**](VariableKind.md) |  | 
**domain** | **str** | The subdomain or membrane the variable is defined on; null when it is defined everywhere or the results are not spatial. | [optional] 
**function** | **bool** | True for a function of the stored variables. | 
**hidden** | **bool** | True for an internal name that viewers do not show (names starting with &#39;zzz_IF_&#39;). | 
**expression** | **str** | Functions only: the expression, in VCell&#39;s infix syntax. | [optional] 
**function_origin** | [**FunctionOrigin**](FunctionOrigin.md) |  | [optional] 
**error** | **str** | Functions only: the error stored with the function when it could not be evaluated; null when there is none. | [optional] 

## Example

```python
from vcell_client.models.dataset_variable import DatasetVariable

# TODO update the JSON string below
json = "{}"
# create an instance of DatasetVariable from a JSON string
dataset_variable_instance = DatasetVariable.from_json(json)
# print the JSON string representation of the object
print DatasetVariable.to_json()

# convert the object into a dict
dataset_variable_dict = dataset_variable_instance.to_dict()
# create an instance of DatasetVariable from a dict
dataset_variable_form_dict = dataset_variable.from_dict(dataset_variable_dict)
```
[[Back to Model list]](../README.md#documentation-for-models) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to README]](../README.md)


