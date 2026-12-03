# DatasetOutputs

Which outputs of the dataset exist besides its variables. Their content is read elsewhere.

## Properties
Name | Type | Description | Notes
------------ | ------------- | ------------- | -------------
**particles** | **bool** | True when particle positions were saved (spatial stochastic results). | 
**nfsim_molecular_configurations** | **bool** | True when NFSim molecular configurations were saved. | 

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


