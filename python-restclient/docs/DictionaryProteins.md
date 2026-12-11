# DictionaryProteins

The proteins a dictionary search found, in the order of their entry ids. The search reads at most 'limit' names (one entry has one or more names), so when 'truncated' is true the last entry may lack some of its names and more entries may match: narrow the pattern.

## Properties
Name | Type | Description | Notes
------------ | ------------- | ------------- | -------------
**items** | [**List[DictionaryProtein]**](DictionaryProtein.md) | The entries found; an empty list when none. | 
**truncated** | **bool** | True when the search stopped at &#39;limit&#39; names: there may be more matches, and the last entry may lack some of its names. | 

## Example

```python
from vcell_client.models.dictionary_proteins import DictionaryProteins

# TODO update the JSON string below
json = "{}"
# create an instance of DictionaryProteins from a JSON string
dictionary_proteins_instance = DictionaryProteins.from_json(json)
# print the JSON string representation of the object
print DictionaryProteins.to_json()

# convert the object into a dict
dictionary_proteins_dict = dictionary_proteins_instance.to_dict()
# create an instance of DictionaryProteins from a dict
dictionary_proteins_form_dict = dictionary_proteins.from_dict(dictionary_proteins_dict)
```
[[Back to Model list]](../README.md#documentation-for-models) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to README]](../README.md)


