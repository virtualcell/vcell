# NfsimSpecies

The species of an NFSim run at its end, in the order the run listed them.

## Properties
Name | Type | Description | Notes
------------ | ------------- | ------------- | -------------
**species_version** | **str** | Opaque version of this list; changes whenever it does. Also sent as the response&#39;s ETag. | 
**species** | [**List[NfsimSpeciesCount]**](NfsimSpeciesCount.md) | The species with their counts. | 

## Example

```python
from vcell_client.models.nfsim_species import NfsimSpecies

# TODO update the JSON string below
json = "{}"
# create an instance of NfsimSpecies from a JSON string
nfsim_species_instance = NfsimSpecies.from_json(json)
# print the JSON string representation of the object
print NfsimSpecies.to_json()

# convert the object into a dict
nfsim_species_dict = nfsim_species_instance.to_dict()
# create an instance of NfsimSpecies from a dict
nfsim_species_form_dict = nfsim_species.from_dict(nfsim_species_dict)
```
[[Back to Model list]](../README.md#documentation-for-models) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to README]](../README.md)


