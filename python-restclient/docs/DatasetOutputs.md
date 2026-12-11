# DatasetOutputs

Which outputs of the dataset exist besides its variables. Their content is read elsewhere.

## Properties
Name | Type | Description | Notes
------------ | ------------- | ------------- | -------------
**particles** | **bool** | True when particle positions were saved (spatial stochastic results). | 
**nfsim_molecular_configurations** | **bool** | True when NFSim molecular configurations were saved (read them at …/nfsim-species). | 
**tables** | [**List[NonSpatialTableId]**](NonSpatialTableId.md) | The non-spatial tables the dataset has (read each at …/tables/{table}): &#39;values&#39; for every non-spatial result, and the Langevin batch tables whose files exist. Empty for spatial results. | 
**langevin_trajectory** | **bool** | True when a SpringSaLaD (Langevin) trajectory of the first run was saved (read it at …/langevin-trajectory). | 
**langevin_site_ids** | **bool** | True when the names of the trajectory&#39;s sites were saved (read them at …/langevin-trajectory/site-ids). | 
**vtu** | **bool** | True when the dataset has VTU meshes (read them at …/vtu/variables, …/vtu/meshes and …/vtu/field-values): Chombo results saved in Chombo&#39;s format, and moving boundary results. False for every other result, including Chombo results saved only in VCell&#39;s format. | 
**post_processing** | **bool** | True when the run saved post-processing results (statistics and images of a data-processing step; read them at …/post-processing). | 

## Example

```python
from vcell_client.models.dataset_outputs import DatasetOutputs

# TODO update the JSON string below
json = "{}"
# create an instance of DatasetOutputs from a JSON string
dataset_outputs_instance = DatasetOutputs.from_json(json)
# print the JSON string representation of the object
print DatasetOutputs.to_json()

# convert the object into a dict
dataset_outputs_dict = dataset_outputs_instance.to_dict()
# create an instance of DatasetOutputs from a dict
dataset_outputs_form_dict = dataset_outputs.from_dict(dataset_outputs_dict)
```
[[Back to Model list]](../README.md#documentation-for-models) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to README]](../README.md)


