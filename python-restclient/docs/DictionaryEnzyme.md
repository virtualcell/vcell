# DictionaryEnzyme

An enzyme of the reference dictionary (KEGG).

## Properties
Name | Type | Description | Notes
------------ | ------------- | ------------- | -------------
**enzyme_id** | **str** | The dictionary entry&#39;s id. | 
**ec_number** | **str** | The EC number. | 
**names** | **List[str]** | The enzyme&#39;s names, the preferred name first. Never empty. | 
**reaction** | **str** | The reaction the enzyme catalyses, as KEGG writes it. | [optional] 
**systematic_name** | **str** | The systematic name. | [optional] 
**cas_id** | **str** | The CAS registry number. | [optional] 
**binding_id** | **str** | The binding that links this entry to species in saved models, when the search asked for bound entries (scope &#39;bound&#39; or &#39;mine&#39;); null otherwise. | [optional] 

## Example

```python
from vcell_client.models.dictionary_enzyme import DictionaryEnzyme

# TODO update the JSON string below
json = "{}"
# create an instance of DictionaryEnzyme from a JSON string
dictionary_enzyme_instance = DictionaryEnzyme.from_json(json)
# print the JSON string representation of the object
print DictionaryEnzyme.to_json()

# convert the object into a dict
dictionary_enzyme_dict = dictionary_enzyme_instance.to_dict()
# create an instance of DictionaryEnzyme from a dict
dictionary_enzyme_form_dict = dictionary_enzyme.from_dict(dictionary_enzyme_dict)
```
[[Back to Model list]](../README.md#documentation-for-models) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to README]](../README.md)


