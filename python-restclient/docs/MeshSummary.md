# MeshSummary

One mesh of the dataset and the saved times whose values are indexed by it.

## Properties
Name | Type | Description | Notes
------------ | ------------- | ------------- | -------------
**mesh_id** | **str** | The mesh&#39;s id, opaque: name it as given. | 
**kind** | [**MeshKind**](MeshKind.md) |  | 
**from_time_index** | **int** | The first saved time it covers, an index into the dataset&#39;s times. | 
**to_time_index** | **int** | The last saved time it covers (inclusive), an index into the dataset&#39;s times. | 

## Example

```python
from vcell_client.models.mesh_summary import MeshSummary

# TODO update the JSON string below
json = "{}"
# create an instance of MeshSummary from a JSON string
mesh_summary_instance = MeshSummary.from_json(json)
# print the JSON string representation of the object
print MeshSummary.to_json()

# convert the object into a dict
mesh_summary_dict = mesh_summary_instance.to_dict()
# create an instance of MeshSummary from a dict
mesh_summary_form_dict = mesh_summary.from_dict(mesh_summary_dict)
```
[[Back to Model list]](../README.md#documentation-for-models) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to README]](../README.md)


