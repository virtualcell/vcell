# DictionaryCompounds

The compounds a dictionary search found, in the order of their entry ids. The search reads at most 'limit' names (one entry has one or more names), so when 'truncated' is true the last entry may lack some of its names and more entries may match: narrow the pattern.

## Properties
Name | Type | Description | Notes
------------ | ------------- | ------------- | -------------
**items** | [**List[DictionaryCompound]**](DictionaryCompound.md) | The entries found; an empty list when none. | 
**truncated** | **bool** | True when the search stopped at &#39;limit&#39; names: there may be more matches, and the last entry may lack some of its names. | 

## Example

```python
from vcell_client.models.dictionary_compounds import DictionaryCompounds

# TODO update the JSON string below
json = "{}"
# create an instance of DictionaryCompounds from a JSON string
dictionary_compounds_instance = DictionaryCompounds.from_json(json)
# print the JSON string representation of the object
print DictionaryCompounds.to_json()

# convert the object into a dict
dictionary_compounds_dict = dictionary_compounds_instance.to_dict()
# create an instance of DictionaryCompounds from a dict
dictionary_compounds_form_dict = dictionary_compounds.from_dict(dictionary_compounds_dict)
```
[[Back to Model list]](../README.md#documentation-for-models) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to README]](../README.md)


