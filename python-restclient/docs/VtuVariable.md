# VtuVariable

One variable of a dataset's VTU meshes, named in vtu/field-values by its name and domain.

## Properties
Name | Type | Description | Notes
------------ | ------------- | ------------- | -------------
**name** | **str** | The variable&#39;s name. | 
**display_name** | **str** | The name to show for it. | [optional] 
**domain** | **str** | The VTU domain whose mesh carries its values. | [optional] 
**domain_kind** | [**VtuDomainKind**](VtuDomainKind.md) |  | [optional] 
**location** | [**VtuLocation**](VtuLocation.md) |  | [optional] 
**expression** | **str** | For a function stored with the results, its expression; null for a variable. Informational: the server evaluates it, a client never sends it back. | [optional] 
**mesh_variable** | **bool** | True for a quantity of the mesh itself (an element&#39;s index or level), false for a simulation variable or function. | 

## Example

```python
from vcell_client.models.vtu_variable import VtuVariable

# TODO update the JSON string below
json = "{}"
# create an instance of VtuVariable from a JSON string
vtu_variable_instance = VtuVariable.from_json(json)
# print the JSON string representation of the object
print VtuVariable.to_json()

# convert the object into a dict
vtu_variable_dict = vtu_variable_instance.to_dict()
# create an instance of VtuVariable from a dict
vtu_variable_form_dict = vtu_variable.from_dict(vtu_variable_dict)
```
[[Back to Model list]](../README.md#documentation-for-models) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to README]](../README.md)


