# Preferences

All preferences of the signed-in user. Read with GET; PUT replaces the whole set with the one sent. Keys are unique; responses list them sorted by key.

## Properties
Name | Type | Description | Notes
------------ | ------------- | ------------- | -------------
**preferences** | [**List[Preference]**](Preference.md) | The preferences, at most 500, with unique keys. An empty list means none. | 

## Example

```python
from vcell_client.models.preferences import Preferences

# TODO update the JSON string below
json = "{}"
# create an instance of Preferences from a JSON string
preferences_instance = Preferences.from_json(json)
# print the JSON string representation of the object
print Preferences.to_json()

# convert the object into a dict
preferences_dict = preferences_instance.to_dict()
# create an instance of Preferences from a dict
preferences_form_dict = preferences.from_dict(preferences_dict)
```
[[Back to Model list]](../README.md#documentation-for-models) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to README]](../README.md)


