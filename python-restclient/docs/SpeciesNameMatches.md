# SpeciesNameMatches

The BioModel versions the caller can read that have, for every pattern, a species whose name matches it. Newest first, at most 'limit'.

## Properties
Name | Type | Description | Notes
------------ | ------------- | ------------- | -------------
**bio_model_ids** | **List[str]** | The BioModel version ids; an empty list when none. | 
**truncated** | **bool** | True when there are more matching versions than &#39;limit&#39;. | 

## Example

```python
from vcell_client.models.species_name_matches import SpeciesNameMatches

# TODO update the JSON string below
json = "{}"
# create an instance of SpeciesNameMatches from a JSON string
species_name_matches_instance = SpeciesNameMatches.from_json(json)
# print the JSON string representation of the object
print SpeciesNameMatches.to_json()

# convert the object into a dict
species_name_matches_dict = species_name_matches_instance.to_dict()
# create an instance of SpeciesNameMatches from a dict
species_name_matches_form_dict = species_name_matches.from_dict(species_name_matches_dict)
```
[[Back to Model list]](../README.md#documentation-for-models) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to README]](../README.md)


