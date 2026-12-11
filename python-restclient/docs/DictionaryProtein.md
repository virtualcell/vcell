# DictionaryProtein

A protein of the reference dictionary (Swiss-Prot).

## Properties
Name | Type | Description | Notes
------------ | ------------- | ------------- | -------------
**protein_id** | **str** | The dictionary entry&#39;s id. | 
**swiss_prot_id** | **str** | The Swiss-Prot entry name. | 
**names** | **List[str]** | The protein&#39;s names, the preferred name first. Never empty. | 
**organism** | **str** | The organism. | [optional] 
**accession** | **str** | The accession number. | [optional] 
**keywords** | **str** | The keywords, as Swiss-Prot lists them. | [optional] 
**description** | **str** | The description. | [optional] 
**molecular_weight** | **float** | The molecular weight in daltons; null when the dictionary does not record it. | [optional] 
**binding_id** | **str** | The binding that links this entry to species in saved models, when the search asked for bound entries (scope &#39;bound&#39; or &#39;mine&#39;); null otherwise. | [optional] 

## Example

```python
from vcell_client.models.dictionary_protein import DictionaryProtein

# TODO update the JSON string below
json = "{}"
# create an instance of DictionaryProtein from a JSON string
dictionary_protein_instance = DictionaryProtein.from_json(json)
# print the JSON string representation of the object
print DictionaryProtein.to_json()

# convert the object into a dict
dictionary_protein_dict = dictionary_protein_instance.to_dict()
# create an instance of DictionaryProtein from a dict
dictionary_protein_form_dict = dictionary_protein.from_dict(dictionary_protein_dict)
```
[[Back to Model list]](../README.md#documentation-for-models) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to README]](../README.md)


