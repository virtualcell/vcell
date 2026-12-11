# ModelReactionParticipant

One species of a saved reaction.

## Properties
Name | Type | Description | Notes
------------ | ------------- | ------------- | -------------
**species_context_name** | **str** | The species&#39; name in the model (its species context). | 
**role** | [**ReactionParticipantRole**](ReactionParticipantRole.md) |  | 
**stoichiometry** | **int** | The stoichiometry: at least 1 for a reactant or product, 0 for a catalyst, 1 for a flux. | 

## Example

```python
from vcell_client.models.model_reaction_participant import ModelReactionParticipant

# TODO update the JSON string below
json = "{}"
# create an instance of ModelReactionParticipant from a JSON string
model_reaction_participant_instance = ModelReactionParticipant.from_json(json)
# print the JSON string representation of the object
print ModelReactionParticipant.to_json()

# convert the object into a dict
model_reaction_participant_dict = model_reaction_participant_instance.to_dict()
# create an instance of ModelReactionParticipant from a dict
model_reaction_participant_form_dict = model_reaction_participant.from_dict(model_reaction_participant_dict)
```
[[Back to Model list]](../README.md#documentation-for-models) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to README]](../README.md)


