# Problem

RFC 9457 problem details: the body of every /api/v2 error, sent as application/problem+json. Clients branch on 'type'. Problem types (under /api/problems/): bad-request (400), validation-failed (400), not-authenticated (401), account-not-linked (403), forbidden (403), not-found (404), no-results (404), simulation-running (409), too-many-jobs (409), wrong-site (409), document-published (409), curation-transition (409), cursor-expired (410), precondition-failed (412), request-too-large (413), too-large (413), client-too-old (426), internal-error (500), service-unavailable (503).

## Properties
Name | Type | Description | Notes
------------ | ------------- | ------------- | -------------
**type** | **str** | The machine-readable problem type: a relative URI /api/problems/&lt;slug&gt;, stable once published, or &#39;about:blank&#39; for a plain HTTP status. | 
**title** | **str** | Fixed human-readable label of the problem type. | 
**status** | **int** | The HTTP status code, repeated. | 
**detail** | **str** | Explanation for this occurrence, safe to show to a user. | [optional] 
**instance** | **str** | The request path. | [optional] 
**request_id** | **str** | The request id (also in the X-Request-Id header), to quote in a support request. | [optional] 
**errors** | [**List[FieldError]**](FieldError.md) | For a failed validation: one entry per invalid field. | [optional] 
**cursor** | **str** | For cursor-expired (410) only: a cursor at the head of the event log. Re-read the resources you follow, then poll again with this cursor as &#39;after&#39;. | [optional] 

## Example

```python
from vcell_client.models.problem import Problem

# TODO update the JSON string below
json = "{}"
# create an instance of Problem from a JSON string
problem_instance = Problem.from_json(json)
# print the JSON string representation of the object
print Problem.to_json()

# convert the object into a dict
problem_dict = problem_instance.to_dict()
# create an instance of Problem from a dict
problem_form_dict = problem.from_dict(problem_dict)
```
[[Back to Model list]](../README.md#documentation-for-models) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to README]](../README.md)


