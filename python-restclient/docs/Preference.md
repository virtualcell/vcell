# Preference

One preference of the signed-in user: an opaque key and its value. The desktop client decides what keys mean; the server stores them unchanged.

## Properties
Name | Type | Description | Notes
------------ | ------------- | ------------- | -------------
**key** | **str** | Preference key, unique within the user&#39;s preferences. At most 128 bytes as stored in UTF-8, where each single quote (&#39;) is stored as 6 characters and a non-ASCII character takes 2 to 4 bytes. | 
**value** | **str** | Preference value. At most 4000 bytes as stored in UTF-8, where each single quote (&#39;) is stored as 6 characters and a non-ASCII character takes 2 to 4 bytes. | 

## Example

```python
from vcell_client.models.preference import Preference

# TODO update the JSON string below
json = "{}"
# create an instance of Preference from a JSON string
preference_instance = Preference.from_json(json)
# print the JSON string representation of the object
print Preference.to_json()

# convert the object into a dict
preference_dict = preference_instance.to_dict()
# create an instance of Preference from a dict
preference_form_dict = preference.from_dict(preference_dict)
```
[[Back to Model list]](../README.md#documentation-for-models) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to README]](../README.md)


