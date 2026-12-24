# VersionName

The name of a saved document version. A version with a name is an Official version, one the user chose to keep; one without is a Backup version, saved along the way, unless it was saved before versions could have names (before VCell 8.4): that one counts as Official too. A replace with no name removes the name; a replace with the name the version already has changes nothing.

## Properties
Name | Type | Description | Notes
------------ | ------------- | ------------- | -------------
**name** | **str** | The version&#39;s name: 1 to 255 characters (UTF-16 code units), not blank, with no control characters. Absent when the version has none. | [optional] 

## Example

```python
from vcell_client.models.version_name import VersionName

# TODO update the JSON string below
json = "{}"
# create an instance of VersionName from a JSON string
version_name_instance = VersionName.from_json(json)
# print the JSON string representation of the object
print VersionName.to_json()

# convert the object into a dict
version_name_dict = version_name_instance.to_dict()
# create an instance of VersionName from a dict
version_name_form_dict = version_name.from_dict(version_name_dict)
```
[[Back to Model list]](../README.md#documentation-for-models) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to README]](../README.md)


