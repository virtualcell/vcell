# ReactionSource

A BioModel version the caller can read that contains a saved reaction.

## Properties
Name | Type | Description | Notes
------------ | ------------- | ------------- | -------------
**reaction_id** | **str** | The reaction&#39;s id. | 
**reaction_name** | **str** | The reaction&#39;s name. | 
**structure_type** | **str** | The kind of structure the reaction is in, as stored: &#39;feature&#39; (a compartment), &#39;membrane&#39; or &#39;contour&#39;. | 
**bio_model_name** | **str** | The BioModel&#39;s name. | 
**owner_id** | **str** | The id of the BioModel&#39;s owner. | 
**owner_name** | **str** | The user name of the BioModel&#39;s owner. | 
**bio_model_saved_on** | **date** |  | 

## Example

```python
from vcell_client.models.reaction_source import ReactionSource

# TODO update the JSON string below
json = "{}"
# create an instance of ReactionSource from a JSON string
reaction_source_instance = ReactionSource.from_json(json)
# print the JSON string representation of the object
print ReactionSource.to_json()

# convert the object into a dict
reaction_source_dict = reaction_source_instance.to_dict()
# create an instance of ReactionSource from a dict
reaction_source_form_dict = reaction_source.from_dict(reaction_source_dict)
```
[[Back to Model list]](../README.md#documentation-for-models) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to README]](../README.md)


