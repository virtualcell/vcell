# VersionInfo

This server's VCell version and the desktop versions this site accepts. A VCell desktop reads it when it connects: below minimumClientVersion it must be updated (its /api/v2 requests are answered 426 client-too-old); below minimumRecommendedClientVersion it should be updated, and its user is asked to; below currentClientVersion a newer version is available.

## Properties
Name | Type | Description | Notes
------------ | ------------- | ------------- | -------------
**server_version** | **str** | VCell software version of this server, as configured on it (the string /api/v0/swversion returns). Null if the server has no version configured. | 
**minimum_client_version** | **str** | The oldest VCell desktop version this site accepts. A desktop below it must be updated. Null: no minimum. | 
**minimum_recommended_client_version** | **str** | The minimum recommended VCell desktop version: this one or any later one is recommended. A desktop below it still works, but its user is asked to update. Never above currentClientVersion. Null: no recommendation. | 
**current_client_version** | **str** | The current VCell desktop version for this site, to download. This server&#39;s own version unless the site sets another. Null only if neither is configured. | 
**download_url** | **str** | Where to download the current VCell desktop. | 

## Example

```python
from vcell_client.models.version_info import VersionInfo

# TODO update the JSON string below
json = "{}"
# create an instance of VersionInfo from a JSON string
version_info_instance = VersionInfo.from_json(json)
# print the JSON string representation of the object
print VersionInfo.to_json()

# convert the object into a dict
version_info_dict = version_info_instance.to_dict()
# create an instance of VersionInfo from a dict
version_info_form_dict = version_info.from_dict(version_info_dict)
```
[[Back to Model list]](../README.md#documentation-for-models) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to README]](../README.md)


