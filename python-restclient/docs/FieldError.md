# FieldError

One invalid field of a request that failed validation.

## Properties
Name | Type | Description | Notes
------------ | ------------- | ------------- | -------------
**field** | **str** | Path of the field in the request body, for example &#39;preferences[2].value&#39;, or the name of a path or query parameter, for example &#39;simulationId&#39; or &#39;limit&#39;. | 
**code** | **str** | Stable machine-readable reason: &#39;required&#39;, &#39;too-long&#39;, &#39;duplicate&#39;, &#39;invalid-id&#39; (a path id not of the id&#39;s form), &#39;invalid-value&#39;, &#39;out-of-range&#39;, &#39;invalid-cursor&#39;, and for a document&#39;s access: &#39;unknown-user&#39;, &#39;owner-in-list&#39;, &#39;duplicate-user&#39;, &#39;user-id-mismatch&#39;, &#39;members-not-allowed&#39; or &#39;members-required&#39;. Clients branch on this, not on the message; more codes may be added. | 
**message** | **str** | Human-readable explanation, safe to show to a user. | [optional] 

## Example

```python
from vcell_client.models.field_error import FieldError

# TODO update the JSON string below
json = "{}"
# create an instance of FieldError from a JSON string
field_error_instance = FieldError.from_json(json)
# print the JSON string representation of the object
print FieldError.to_json()

# convert the object into a dict
field_error_dict = field_error_instance.to_dict()
# create an instance of FieldError from a dict
field_error_form_dict = field_error.from_dict(field_error_dict)
```
[[Back to Model list]](../README.md#documentation-for-models) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to README]](../README.md)


