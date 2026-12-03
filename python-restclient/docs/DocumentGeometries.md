# DocumentGeometries

The spatial geometries of a document version: one per spatial BioModel application, in the document's order, or the MathModel's geometry. Non-spatial applications are not listed.

## Properties
Name | Type | Description | Notes
------------ | ------------- | ------------- | -------------
**geometries** | [**List[DocumentGeometry]**](DocumentGeometry.md) | The geometries; an empty list when the document has no spatial geometry. | 

## Example

```python
from vcell_client.models.document_geometries import DocumentGeometries

# TODO update the JSON string below
json = "{}"
# create an instance of DocumentGeometries from a JSON string
document_geometries_instance = DocumentGeometries.from_json(json)
# print the JSON string representation of the object
print DocumentGeometries.to_json()

# convert the object into a dict
document_geometries_dict = document_geometries_instance.to_dict()
# create an instance of DocumentGeometries from a dict
document_geometries_form_dict = document_geometries.from_dict(document_geometries_dict)
```
[[Back to Model list]](../README.md#documentation-for-models) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to README]](../README.md)


