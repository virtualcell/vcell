# DocumentLink

The latest document that links a simulation: either a BioModel and one of its applications, or a MathModel. Exactly one of the two kinds is set.

## Properties
Name | Type | Description | Notes
------------ | ------------- | ------------- | -------------
**bio_model_id** | **str** | The BioModel, for a simulation of a BioModel application. | [optional] 
**bio_model_name** | **str** | The BioModel&#39;s name. | [optional] 
**application_name** | **str** | The BioModel application&#39;s name. | [optional] 
**math_model_id** | **str** | The MathModel, for a simulation of a MathModel. | [optional] 
**math_model_name** | **str** | The MathModel&#39;s name. | [optional] 

## Example

```python
from vcell_client.models.document_link import DocumentLink

# TODO update the JSON string below
json = "{}"
# create an instance of DocumentLink from a JSON string
document_link_instance = DocumentLink.from_json(json)
# print the JSON string representation of the object
print DocumentLink.to_json()

# convert the object into a dict
document_link_dict = document_link_instance.to_dict()
# create an instance of DocumentLink from a dict
document_link_form_dict = document_link.from_dict(document_link_dict)
```
[[Back to Model list]](../README.md#documentation-for-models) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to README]](../README.md)


