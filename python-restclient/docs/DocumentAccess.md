# DocumentAccess

Who may read a document version. The same body is read and written: a replace sets the whole setting at once.

## Properties
Name | Type | Description | Notes
------------ | ------------- | ------------- | -------------
**visibility** | [**AccessVisibility**](AccessVisibility.md) |  | 
**shared_with** | [**List[SharedUser]**](SharedUser.md) | The users the version is shared with, by name: the members when &#39;visibility&#39; is &#39;shared&#39;, otherwise an empty list. Null in a response to anyone but the owner and administrators, who see only the visibility. | [optional] 

## Example

```python
from vcell_client.models.document_access import DocumentAccess

# TODO update the JSON string below
json = "{}"
# create an instance of DocumentAccess from a JSON string
document_access_instance = DocumentAccess.from_json(json)
# print the JSON string representation of the object
print DocumentAccess.to_json()

# convert the object into a dict
document_access_dict = document_access_instance.to_dict()
# create an instance of DocumentAccess from a dict
document_access_form_dict = document_access.from_dict(document_access_dict)
```
[[Back to Model list]](../README.md#documentation-for-models) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to README]](../README.md)


