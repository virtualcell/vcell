# ReferencingDocumentPage

One page of the document versions that use the object, newest first. Versions the caller cannot read are left out. Pass 'nextCursor' as 'cursor' to read the next page; it is null on the last page. A page can hold fewer items than asked for, even none, and still have a next page: each request examines a bounded number of rows. Cursors are opaque and integrity-protected.

## Properties
Name | Type | Description | Notes
------------ | ------------- | ------------- | -------------
**items** | [**List[ReferencingDocument]**](ReferencingDocument.md) | The referencing versions on this page; an empty list when none. | 
**next_cursor** | **str** | Opaque cursor of the next page; null on the last page. | [optional] 
**has_unlinked_references** | **bool** | True when no saved version uses the object but stored rows that no document links any more still do (left by earlier edits); they keep it from being deleted until the daily database cleanup removes them. Given to the object&#39;s owner and administrators only; null for anyone else. | [optional] 
**unreadable_count** | **int** | How many referencing versions the caller cannot read and are left out. Given to the object&#39;s owner and administrators only; null for anyone else. | [optional] 

## Example

```python
from vcell_client.models.referencing_document_page import ReferencingDocumentPage

# TODO update the JSON string below
json = "{}"
# create an instance of ReferencingDocumentPage from a JSON string
referencing_document_page_instance = ReferencingDocumentPage.from_json(json)
# print the JSON string representation of the object
print ReferencingDocumentPage.to_json()

# convert the object into a dict
referencing_document_page_dict = referencing_document_page_instance.to_dict()
# create an instance of ReferencingDocumentPage from a dict
referencing_document_page_form_dict = referencing_document_page.from_dict(referencing_document_page_dict)
```
[[Back to Model list]](../README.md#documentation-for-models) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to README]](../README.md)


