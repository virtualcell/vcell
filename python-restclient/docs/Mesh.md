# Mesh

The structure of one mesh: its grid, its regions and subdomains. Volume element i is the grid point (x, y, z) with i = x + size[0] * (y + size[1] * z). The volume and membrane element tables are separate resources.

## Properties
Name | Type | Description | Notes
------------ | ------------- | ------------- | -------------
**mesh_id** | **str** | The mesh&#39;s id, opaque. | 
**kind** | [**MeshKind**](MeshKind.md) |  | 
**dimension** | **int** | The spatial dimension: 1, 2 or 3. | 
**size** | **List[int]** | Volume elements per axis, [x, y, z]; 1 on an axis the mesh does not span. | 
**origin** | **List[float]** | The grid&#39;s origin, [x, y, z], in micrometres. | 
**extent** | **List[float]** | The grid&#39;s extent, [x, y, z], in micrometres. | 
**element_centers** | [**ElementCenters**](ElementCenters.md) |  | 
**volume_element_count** | **int** | The number of volume elements: the product of size. | 
**membrane_element_count** | **int** | The number of membrane elements. | 
**volume_regions** | [**List[VolumeRegion]**](VolumeRegion.md) | The volume regions, in index order; empty for a mesh without regions (moving boundary). | 
**membrane_regions** | [**List[MembraneRegion]**](MembraneRegion.md) | The membrane regions, in index order. | 
**subdomains** | [**List[MeshSubdomain]**](MeshSubdomain.md) | The compartments and membranes of the simulation&#39;s math, as its results name them; null when the results do not name them (results of old VCell versions, moving boundary). | [optional] 
**mesh_version** | **str** | Opaque version of this mesh; changes whenever it does. Also sent as the response&#39;s ETag. | 

## Example

```python
from vcell_client.models.mesh import Mesh

# TODO update the JSON string below
json = "{}"
# create an instance of Mesh from a JSON string
mesh_instance = Mesh.from_json(json)
# print the JSON string representation of the object
print Mesh.to_json()

# convert the object into a dict
mesh_dict = mesh_instance.to_dict()
# create an instance of Mesh from a dict
mesh_form_dict = mesh.from_dict(mesh_dict)
```
[[Back to Model list]](../README.md#documentation-for-models) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to README]](../README.md)


