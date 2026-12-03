# ReferencingDocument

A saved document version that uses the object: one item per BioModel application that uses it, and one per MathModel.

## Properties
Name | Type | Description | Notes
------------ | ------------- | ------------- | -------------
**kind** | [**DocumentKind**](DocumentKind.md) |  | 
**document_id** | **str** | The document version&#39;s id. | 
**name** | **str** | The document&#39;s name. | 
**owner_name** | **str** | The user name of the document&#39;s owner. | 
**saved_at** | **datetime** |  | 
**application_name** | **str** | BioModels only: the application that uses the object. Null for a MathModel. | [optional] 

## Example

```python
from vcell_client.models.referencing_document import ReferencingDocument

# TODO update the JSON string below
json = "{}"
# create an instance of ReferencingDocument from a JSON string
referencing_document_instance = ReferencingDocument.from_json(json)
# print the JSON string representation of the object
print ReferencingDocument.to_json()

# convert the object into a dict
referencing_document_dict = referencing_document_instance.to_dict()
# create an instance of ReferencingDocument from a dict
referencing_document_form_dict = referencing_document.from_dict(referencing_document_dict)
```
[[Back to Model list]](../README.md#documentation-for-models) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to README]](../README.md)


