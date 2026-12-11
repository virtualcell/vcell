# DictionaryCompound

A compound of the reference dictionary (KEGG).

## Properties
Name | Type | Description | Notes
------------ | ------------- | ------------- | -------------
**compound_id** | **str** | The dictionary entry&#39;s id. | 
**kegg_id** | **str** | The KEGG compound id. | 
**names** | **List[str]** | The compound&#39;s names, the preferred name first. Never empty. | 
**formula** | **str** | The chemical formula. | [optional] 
**cas_id** | **str** | The CAS registry number. | [optional] 
**binding_id** | **str** | The binding that links this entry to species in saved models, when the search asked for bound entries (scope &#39;bound&#39; or &#39;mine&#39;); null otherwise. | [optional] 

## Example

```python
from vcell_client.models.dictionary_compound import DictionaryCompound

# TODO update the JSON string below
json = "{}"
# create an instance of DictionaryCompound from a JSON string
dictionary_compound_instance = DictionaryCompound.from_json(json)
# print the JSON string representation of the object
print DictionaryCompound.to_json()

# convert the object into a dict
dictionary_compound_dict = dictionary_compound_instance.to_dict()
# create an instance of DictionaryCompound from a dict
dictionary_compound_form_dict = dictionary_compound.from_dict(dictionary_compound_dict)
```
[[Back to Model list]](../README.md#documentation-for-models) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to README]](../README.md)


