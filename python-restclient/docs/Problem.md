# Problem

RFC 9457 problem details: the body of every /api/v2 error, sent as application/problem+json. Clients branch on 'type'. Problem types (under /api/problems/): bad-request (400), validation-failed (400), not-authenticated (401), account-not-linked (403), forbidden (403), not-found (404), no-results (404), simulation-running (409), too-many-jobs (409), wrong-site (409), document-published (409), curation-transition (409), version-name-locked (409), not-complete (409), cursor-expired (410), export-expired (410), precondition-failed (412), request-too-large (413), too-large (413), idempotency-key-reused (422), client-too-old (426), too-many-requests (429), internal-error (500), service-unavailable (503).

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
**reason** | **str** | For too-many-requests (429) only: which of the caller&#39;s anonymous limits was reached: &#39;rate&#39; (the short-term rate), &#39;hourly&#39; (the hourly allowance) or &#39;concurrency&#39; (too many requests in progress at once). Wait Retry-After seconds and retry, or sign in. | [optional] 
**max_times** | **int** | For too-large (413) from a time-series or region-statistics query only, when it would read more saved times than one request may: the most saved times one request may read, counted after the window&#39;s &#39;every&#39;. Split the window into requests of at most this many saved times. | [optional] 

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


