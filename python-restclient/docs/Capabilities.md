# Capabilities

What this server serves: its VCell version, the API areas it serves, and the feature groups it offers. Clients read it once per session to decide whether to use /api/v2 or an older path. Both lists only grow; ignore identifiers you do not know.

## Properties
Name | Type | Description | Notes
------------ | ------------- | ------------- | -------------
**server_version** | **str** | VCell software version of this server, as configured on it (the string /api/v0/swversion returns). Null if the server has no version configured. | 
**areas** | **List[str]** | API areas this server serves (migration plan D-22), sorted: core (/api/v2/...) and, later, data (/api/v2/data/...). Paths of an area not listed are not served here. | 
**feature_groups** | **List[str]** | Feature groups this server offers, sorted. Each names a set of /api/v2 endpoints that a client switches to together, such as users.preferences (GET and PUT /api/v2/users/me/preferences). | 

## Example

```python
from vcell_client.models.capabilities import Capabilities

# TODO update the JSON string below
json = "{}"
# create an instance of Capabilities from a JSON string
capabilities_instance = Capabilities.from_json(json)
# print the JSON string representation of the object
print Capabilities.to_json()

# convert the object into a dict
capabilities_dict = capabilities_instance.to_dict()
# create an instance of Capabilities from a dict
capabilities_form_dict = capabilities.from_dict(capabilities_dict)
```
[[Back to Model list]](../README.md#documentation-for-models) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to README]](../README.md)


