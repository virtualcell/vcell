# DatasetInfo

The metadata of one dataset: the results of one job of a simulation (one point of its parameter scan), or one field data set. Lists the saved times and the variables and functions stored with the results, and which other outputs exist.

## Properties
Name | Type | Description | Notes
------------ | ------------- | ------------- | -------------
**simulation_id** | **str** | The simulation as the request names it (for field data: the field data id). | 
**job_index** | **int** | The job&#39;s index, from 0: its parameter scan point (0 for field data). | 
**data_simulation_id** | **str** | The simulation whose stored results answer: the named simulation, or, while the named simulation has never been started, the parent it was saved as equivalent to (its parentSimRef) when both have the same owner (for field data: the field data id). | 
**results_version** | **str** | Opaque version of these results; changes whenever they do. Also sent as the response&#39;s ETag. | 
**results_final** | **bool** | True once the job has ended: the results change only if the simulation is run again. | 
**format** | [**ResultsFormat**](ResultsFormat.md) |  | 
**times** | **List[float]** | The saved times, ascending. Always finite numbers. | 
**variables** | [**List[DatasetVariable]**](DatasetVariable.md) | The variables and the functions stored with the results, in the server&#39;s order. | 
**outputs** | [**DatasetOutputs**](DatasetOutputs.md) |  | 
**dimension** | **int** | Spatial results only: the spatial dimension, 1, 2 or 3; null for non-spatial results. | [optional] 
**origin** | **List[float]** | Spatial results only: the origin of the domain, [x, y, z], in lengthUnit. | [optional] 
**extent** | **List[float]** | Spatial results only: the extent of the domain, [x, y, z], in lengthUnit. | [optional] 
**length_unit** | **str** | Spatial results only: the unit of lengths, always \&quot;um\&quot; (micrometres). | [optional] 
**meshes** | [**List[MeshSummary]**](MeshSummary.md) | Spatial results only: the meshes the results are indexed by, each with the saved times it covers; empty while no time is saved. | [optional] 

## Example

```python
from vcell_client.models.dataset_info import DatasetInfo

# TODO update the JSON string below
json = "{}"
# create an instance of DatasetInfo from a JSON string
dataset_info_instance = DatasetInfo.from_json(json)
# print the JSON string representation of the object
print DatasetInfo.to_json()

# convert the object into a dict
dataset_info_dict = dataset_info_instance.to_dict()
# create an instance of DatasetInfo from a dict
dataset_info_form_dict = dataset_info.from_dict(dataset_info_dict)
```
[[Back to Model list]](../README.md#documentation-for-models) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to README]](../README.md)


