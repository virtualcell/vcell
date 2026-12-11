# ReactionSources

The BioModel versions the caller can read that contain the asked-for reactions, by reaction id. A reaction no readable version contains is left out.

## Properties
Name | Type | Description | Notes
------------ | ------------- | ------------- | -------------
**items** | [**List[ReactionSource]**](ReactionSource.md) | One item per reaction and BioModel version; an empty list when none. | 

## Example

```python
from vcell_client.models.reaction_sources import ReactionSources

# TODO update the JSON string below
json = "{}"
# create an instance of ReactionSources from a JSON string
reaction_sources_instance = ReactionSources.from_json(json)
# print the JSON string representation of the object
print ReactionSources.to_json()

# convert the object into a dict
reaction_sources_dict = reaction_sources_instance.to_dict()
# create an instance of ReactionSources from a dict
reaction_sources_form_dict = reaction_sources.from_dict(reaction_sources_dict)
```
[[Back to Model list]](../README.md#documentation-for-models) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to README]](../README.md)


