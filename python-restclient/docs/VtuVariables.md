# VtuVariables

The variables of a job's VTU meshes (Chombo and moving boundary results), in the order the results list them.

## Properties
Name | Type | Description | Notes
------------ | ------------- | ------------- | -------------
**results_version** | **str** | Opaque version of these results; changes whenever they do. Also sent as the response&#39;s ETag. | 
**variables** | [**List[VtuVariable]**](VtuVariable.md) | The variables. | 

## Example

```python
from vcell_client.models.vtu_variables import VtuVariables

# TODO update the JSON string below
json = "{}"
# create an instance of VtuVariables from a JSON string
vtu_variables_instance = VtuVariables.from_json(json)
# print the JSON string representation of the object
print VtuVariables.to_json()

# convert the object into a dict
vtu_variables_dict = vtu_variables_instance.to_dict()
# create an instance of VtuVariables from a dict
vtu_variables_form_dict = vtu_variables.from_dict(vtu_variables_dict)
```
[[Back to Model list]](../README.md#documentation-for-models) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to README]](../README.md)


