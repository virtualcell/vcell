# CurationStatus

The curation state of a document version. A replace with the current state changes nothing; the owner may move 'current' to 'archived', which cannot be undone. Any other change, including to 'published', is refused with the problem type curation-transition.

## Properties
Name | Type | Description | Notes
------------ | ------------- | ------------- | -------------
**state** | [**CurationState**](CurationState.md) |  | 

## Example

```python
from vcell_client.models.curation_status import CurationStatus

# TODO update the JSON string below
json = "{}"
# create an instance of CurationStatus from a JSON string
curation_status_instance = CurationStatus.from_json(json)
# print the JSON string representation of the object
print CurationStatus.to_json()

# convert the object into a dict
curation_status_dict = curation_status_instance.to_dict()
# create an instance of CurationStatus from a dict
curation_status_form_dict = curation_status.from_dict(curation_status_dict)
```
[[Back to Model list]](../README.md#documentation-for-models) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to README]](../README.md)


