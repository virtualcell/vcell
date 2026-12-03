# MeshSubdomain

A subdomain of the simulation's math: a compartment (with its handle) or a membrane (with the compartments inside and outside it).

## Properties
Name | Type | Description | Notes
------------ | ------------- | ------------- | -------------
**name** | **str** | The subdomain&#39;s name, as variables name their domain. | 
**handle** | **int** | Compartments only: the handle VCell&#39;s math gives it; null for a membrane. | [optional] 
**inside_subdomain** | **str** | Membranes only: the compartment inside it; null for a compartment. | [optional] 
**outside_subdomain** | **str** | Membranes only: the compartment outside it; null for a compartment. | [optional] 

## Example

```python
from vcell_client.models.mesh_subdomain import MeshSubdomain

# TODO update the JSON string below
json = "{}"
# create an instance of MeshSubdomain from a JSON string
mesh_subdomain_instance = MeshSubdomain.from_json(json)
# print the JSON string representation of the object
print MeshSubdomain.to_json()

# convert the object into a dict
mesh_subdomain_dict = mesh_subdomain_instance.to_dict()
# create an instance of MeshSubdomain from a dict
mesh_subdomain_form_dict = mesh_subdomain.from_dict(mesh_subdomain_dict)
```
[[Back to Model list]](../README.md#documentation-for-models) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to README]](../README.md)


