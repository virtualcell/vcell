# FieldError

One invalid field of a request that failed validation.

## Properties
Name | Type | Description | Notes
------------ | ------------- | ------------- | -------------
**field** | **str** | Path of the field in the request body, for example &#39;preferences[2].value&#39;, or the name of a path or query parameter, for example &#39;simulationId&#39; or &#39;limit&#39;. | 
**code** | **str** | Stable machine-readable reason. Clients branch on this, not on the message. The codes: required, too-long, duplicate, invalid-id, invalid-value, out-of-range, invalid-cursor, too-many; for a document&#39;s access: unknown-user, owner-in-list, duplicate-user, user-id-mismatch, members-not-allowed, members-required; for simulation data: unknown-name, wrong-domain, unsupported-variable, not-spatial, not-nonspatial, expression-rejected, no-output, no-particles, unsupported-format, unsupported-mesh; for exports: invalid-options, unsupported-selection. More codes may be added: a client treats a code it does not know as a validation failure of that field. | 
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


