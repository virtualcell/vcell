# SharedUser

A user the document version is shared with. In a request 'userName' identifies the user, and 'userId', if sent, must be that user's id; a response fills both.

## Properties
Name | Type | Description | Notes
------------ | ------------- | ------------- | -------------
**user_id** | **str** | The user&#39;s id. Optional in a request; always set in a response. | [optional] 
**user_name** | **str** | The user&#39;s VCell user name. | 

## Example

```python
from vcell_client.models.shared_user import SharedUser

# TODO update the JSON string below
json = "{}"
# create an instance of SharedUser from a JSON string
shared_user_instance = SharedUser.from_json(json)
# print the JSON string representation of the object
print SharedUser.to_json()

# convert the object into a dict
shared_user_dict = shared_user_instance.to_dict()
# create an instance of SharedUser from a dict
shared_user_form_dict = shared_user.from_dict(shared_user_dict)
```
[[Back to Model list]](../README.md#documentation-for-models) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to README]](../README.md)


