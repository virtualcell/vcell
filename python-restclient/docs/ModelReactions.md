# ModelReactions

The saved reactions a search found, by reaction id and then BioModel version id, at most 'limit'.

## Properties
Name | Type | Description | Notes
------------ | ------------- | ------------- | -------------
**items** | [**List[ModelReaction]**](ModelReaction.md) | The reactions found; an empty list when none. | 
**truncated** | **bool** | True when more reactions match than &#39;limit&#39;: narrow the search. | 

## Example

```python
from vcell_client.models.model_reactions import ModelReactions

# TODO update the JSON string below
json = "{}"
# create an instance of ModelReactions from a JSON string
model_reactions_instance = ModelReactions.from_json(json)
# print the JSON string representation of the object
print ModelReactions.to_json()

# convert the object into a dict
model_reactions_dict = model_reactions_instance.to_dict()
# create an instance of ModelReactions from a dict
model_reactions_form_dict = model_reactions.from_dict(model_reactions_dict)
```
[[Back to Model list]](../README.md#documentation-for-models) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to README]](../README.md)


