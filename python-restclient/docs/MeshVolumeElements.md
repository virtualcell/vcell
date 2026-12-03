# MeshVolumeElements

The volume element table: each column is an array with one entry per volume element, in element index order.

## Properties
Name | Type | Description | Notes
------------ | ------------- | ------------- | -------------
**mesh_id** | **str** | The mesh&#39;s id. | 
**mesh_version** | **str** | The mesh&#39;s version, as in the mesh. | 
**count** | **int** | The number of rows: the mesh&#39;s volume element count. | 
**region** | **List[int]** | Each volume element&#39;s volume region (an index into the mesh&#39;s volumeRegions). | 

## Example

```python
from vcell_client.models.mesh_volume_elements import MeshVolumeElements

# TODO update the JSON string below
json = "{}"
# create an instance of MeshVolumeElements from a JSON string
mesh_volume_elements_instance = MeshVolumeElements.from_json(json)
# print the JSON string representation of the object
print MeshVolumeElements.to_json()

# convert the object into a dict
mesh_volume_elements_dict = mesh_volume_elements_instance.to_dict()
# create an instance of MeshVolumeElements from a dict
mesh_volume_elements_form_dict = mesh_volume_elements.from_dict(mesh_volume_elements_dict)
```
[[Back to Model list]](../README.md#documentation-for-models) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to README]](../README.md)


