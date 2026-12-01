# DocumentGeometry

The spatial geometry of one BioModel application, or of a MathModel.

## Properties
Name | Type | Description | Notes
------------ | ------------- | ------------- | -------------
**application_name** | **str** | The BioModel application that uses the geometry. Null for a MathModel. | [optional] 
**geometry_id** | **str** | The geometry&#39;s id. | 
**geometry_name** | **str** | The geometry&#39;s name. | 
**dimension** | **int** | The geometry&#39;s dimension: 1, 2 or 3. | 

## Example

```python
from vcell_client.models.document_geometry import DocumentGeometry

# TODO update the JSON string below
json = "{}"
# create an instance of DocumentGeometry from a JSON string
document_geometry_instance = DocumentGeometry.from_json(json)
# print the JSON string representation of the object
print DocumentGeometry.to_json()

# convert the object into a dict
document_geometry_dict = document_geometry_instance.to_dict()
# create an instance of DocumentGeometry from a dict
document_geometry_form_dict = document_geometry.from_dict(document_geometry_dict)
```
[[Back to Model list]](../README.md#documentation-for-models) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to README]](../README.md)


