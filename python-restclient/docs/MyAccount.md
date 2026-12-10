# MyAccount

The signed-in user's VCell account and roles. For a login with no linked VCell account, 'linked' is false, 'roles' is empty and the other fields are absent.

## Properties
Name | Type | Description | Notes
------------ | ------------- | ------------- | -------------
**linked** | **bool** | Whether this login is linked to a VCell account. | 
**user_id** | **str** | The VCell user&#39;s id. Absent when not linked. | [optional] 
**user_name** | **str** | The VCell user name. Absent when not linked. | [optional] 
**roles** | [**List[VCellRole]**](VCellRole.md) | The VCell roles this user holds, from VCell&#39;s database (never from a claim in the sign-in token), sorted; empty when none or not linked. | 
**linked_at** | **datetime** |  | [optional] 

## Example

```python
from vcell_client.models.my_account import MyAccount

# TODO update the JSON string below
json = "{}"
# create an instance of MyAccount from a JSON string
my_account_instance = MyAccount.from_json(json)
# print the JSON string representation of the object
print MyAccount.to_json()

# convert the object into a dict
my_account_dict = my_account_instance.to_dict()
# create an instance of MyAccount from a dict
my_account_form_dict = my_account.from_dict(my_account_dict)
```
[[Back to Model list]](../README.md#documentation-for-models) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to README]](../README.md)


