# MeshMembraneElements

The membrane element table: each column is an array with one entry per membrane element, in element index order. Only the columns asked for are present. The metric columns (area, normal, centroid) hold null where the results stored no metrics.

## Properties
Name | Type | Description | Notes
------------ | ------------- | ------------- | -------------
**mesh_id** | **str** | The mesh&#39;s id. | 
**mesh_version** | **str** | The mesh&#39;s version, as in the mesh. | 
**count** | **int** | The number of rows: the mesh&#39;s membrane element count. | 
**inside** | **List[int]** | The volume element on the element&#39;s inside (of its membrane&#39;s inside compartment). | [optional] 
**outside** | **List[int]** | The volume element on the element&#39;s outside. | [optional] 
**region** | **List[int]** | The element&#39;s membrane region (an index into the mesh&#39;s membraneRegions). | [optional] 
**n0** | **List[int]** | The element&#39;s first neighbouring membrane element; -1 for none. Neighbours fill n0 to n3 in order, so a -1 is followed only by -1. | [optional] 
**n1** | **List[int]** | The second neighbouring membrane element; -1 for none. | [optional] 
**n2** | **List[int]** | The third neighbouring membrane element; -1 for none. | [optional] 
**n3** | **List[int]** | The fourth neighbouring membrane element; -1 for none. | [optional] 
**area** | **List[float]** | The element&#39;s area, in square micrometres (micrometres in 2D); null where not stored. | [optional] 
**normal_x** | **List[float]** | The x component of the element&#39;s unit normal; null where not stored. | [optional] 
**normal_y** | **List[float]** | The y component of the element&#39;s unit normal; null where not stored. | [optional] 
**normal_z** | **List[float]** | The z component of the element&#39;s unit normal; null where not stored. | [optional] 
**centroid_x** | **List[float]** | The x coordinate of the element&#39;s centroid, in micrometres; null where not stored. | [optional] 
**centroid_y** | **List[float]** | The y coordinate of the element&#39;s centroid; null where not stored. | [optional] 
**centroid_z** | **List[float]** | The z coordinate of the element&#39;s centroid; null where not stored. | [optional] 

## Example

```python
from vcell_client.models.mesh_membrane_elements import MeshMembraneElements

# TODO update the JSON string below
json = "{}"
# create an instance of MeshMembraneElements from a JSON string
mesh_membrane_elements_instance = MeshMembraneElements.from_json(json)
# print the JSON string representation of the object
print MeshMembraneElements.to_json()

# convert the object into a dict
mesh_membrane_elements_dict = mesh_membrane_elements_instance.to_dict()
# create an instance of MeshMembraneElements from a dict
mesh_membrane_elements_form_dict = mesh_membrane_elements.from_dict(mesh_membrane_elements_dict)
```
[[Back to Model list]](../README.md#documentation-for-models) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to README]](../README.md)


