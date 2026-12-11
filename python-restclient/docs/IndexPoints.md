# IndexPoints

Points given by element index: positions in the variable's own array (volume elements, membrane elements, or regions for a region variable), as field-values numbers them, answered in the order given.

## Properties
Name | Type | Description | Notes
------------ | ------------- | ------------- | -------------
**kind** | **str** | Always &#39;indices&#39;. | 
**indices** | **List[int]** | The element indexes, in the order the answer gives their values; for a point variable, 0: the point&#39;s single value. | 
**crossing_membrane_indices** | **List[int]** | For a volume variable only: per index, the membrane element the point sits on, whose side&#39;s value is read there instead of the voxel&#39;s, or -1 for none. Absent for none. | [optional] 

## Example

```python
from vcell_client.models.index_points import IndexPoints

# TODO update the JSON string below
json = "{}"
# create an instance of IndexPoints from a JSON string
index_points_instance = IndexPoints.from_json(json)
# print the JSON string representation of the object
print IndexPoints.to_json()

# convert the object into a dict
index_points_dict = index_points_instance.to_dict()
# create an instance of IndexPoints from a dict
index_points_form_dict = index_points.from_dict(index_points_dict)
```
[[Back to Model list]](../README.md#documentation-for-models) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to README]](../README.md)


