# VtuMeshes

The VTU meshes of one saved time, one per VTU domain (the files in base64; the Arrow form carries them as binary).

## Properties
Name | Type | Description | Notes
------------ | ------------- | ------------- | -------------
**time_index** | **int** | The saved time, an index into the dataset&#39;s times. | 
**mesh_version** | **str** | Opaque version of these meshes; changes whenever they do. Also sent as the response&#39;s ETag. | 
**meshes** | [**List[VtuMesh]**](VtuMesh.md) | The meshes, one per domain. | 

## Example

```python
from vcell_client.models.vtu_meshes import VtuMeshes

# TODO update the JSON string below
json = "{}"
# create an instance of VtuMeshes from a JSON string
vtu_meshes_instance = VtuMeshes.from_json(json)
# print the JSON string representation of the object
print VtuMeshes.to_json()

# convert the object into a dict
vtu_meshes_dict = vtu_meshes_instance.to_dict()
# create an instance of VtuMeshes from a dict
vtu_meshes_form_dict = vtu_meshes.from_dict(vtu_meshes_dict)
```
[[Back to Model list]](../README.md#documentation-for-models) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to README]](../README.md)


