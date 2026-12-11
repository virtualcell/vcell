# ModelReaction

A reaction saved in a BioModel version: one item per reaction and BioModel version that contains it.

## Properties
Name | Type | Description | Notes
------------ | ------------- | ------------- | -------------
**reaction_id** | **str** | The reaction&#39;s id. | 
**name** | **str** | The reaction&#39;s name. | 
**type** | [**ModelReactionType**](ModelReactionType.md) |  | [optional] 
**bio_model_id** | **str** | The BioModel version that contains the reaction. | 
**structure_id** | **str** | The id of the structure (compartment or membrane) the reaction is in. | 
**participants** | [**List[ModelReactionParticipant]**](ModelReactionParticipant.md) | The reaction&#39;s species, fluxes first, then by role and name. | 

## Example

```python
from vcell_client.models.model_reaction import ModelReaction

# TODO update the JSON string below
json = "{}"
# create an instance of ModelReaction from a JSON string
model_reaction_instance = ModelReaction.from_json(json)
# print the JSON string representation of the object
print ModelReaction.to_json()

# convert the object into a dict
model_reaction_dict = model_reaction_instance.to_dict()
# create an instance of ModelReaction from a dict
model_reaction_form_dict = model_reaction.from_dict(model_reaction_dict)
```
[[Back to Model list]](../README.md#documentation-for-models) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to README]](../README.md)


