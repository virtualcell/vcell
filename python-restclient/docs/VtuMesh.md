# VtuMesh

The VTU mesh file of one domain at one saved time.

## Properties
Name | Type | Description | Notes
------------ | ------------- | ------------- | -------------
**domain** | **str** | The VTU domain. | [optional] 
**time** | **float** | The saved time, in seconds. | 
**content** | **bytearray** | The VTU file&#39;s bytes, unchanged (base64 in JSON). | 

## Example

```python
from vcell_client.models.vtu_mesh import VtuMesh

# TODO update the JSON string below
json = "{}"
# create an instance of VtuMesh from a JSON string
vtu_mesh_instance = VtuMesh.from_json(json)
# print the JSON string representation of the object
print VtuMesh.to_json()

# convert the object into a dict
vtu_mesh_dict = vtu_mesh_instance.to_dict()
# create an instance of VtuMesh from a dict
vtu_mesh_form_dict = vtu_mesh.from_dict(vtu_mesh_dict)
```
[[Back to Model list]](../README.md#documentation-for-models) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to README]](../README.md)


