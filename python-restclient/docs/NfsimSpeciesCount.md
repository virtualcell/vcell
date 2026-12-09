# NfsimSpeciesCount

One species at the end of an NFSim run: its pattern and how many molecules have it.

## Properties
Name | Type | Description | Notes
------------ | ------------- | ------------- | -------------
**pattern** | **str** | The species, as a BioNetGen pattern. | 
**count** | **int** | The number of molecules of the species. | 

## Example

```python
from vcell_client.models.nfsim_species_count import NfsimSpeciesCount

# TODO update the JSON string below
json = "{}"
# create an instance of NfsimSpeciesCount from a JSON string
nfsim_species_count_instance = NfsimSpeciesCount.from_json(json)
# print the JSON string representation of the object
print NfsimSpeciesCount.to_json()

# convert the object into a dict
nfsim_species_count_dict = nfsim_species_count_instance.to_dict()
# create an instance of NfsimSpeciesCount from a dict
nfsim_species_count_form_dict = nfsim_species_count.from_dict(nfsim_species_count_dict)
```
[[Back to Model list]](../README.md#documentation-for-models) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to README]](../README.md)


