# vcell_client.SimulationsApi

All URIs are relative to *https://vcell.cam.uchc.edu*

Method | HTTP request | Description
------------- | ------------- | -------------
[**list_my_simulation_jobs**](SimulationsApi.md#list_my_simulation_jobs) | **GET** /api/v2/users/me/simulation-jobs | List your simulation jobs


# **list_my_simulation_jobs**
> SimulationJobPage list_my_simulation_jobs(cursor=cursor, has_data=has_data, limit=limit, simulation_id=simulation_id, state=state, submitted_from=submitted_from, submitted_to=submitted_to)

List your simulation jobs

Returns the signed-in user's simulation jobs: one item per job (one point of a parameter scan of one run), with its simulation and the latest document that links it. Newest first, by submit date and then by job; a page holds at most 'limit' jobs (default 100, at most 500). To read the next page, pass the response's nextCursor as 'cursor' with the same filters; nextCursor is null on the last page. A page can hold fewer jobs than 'limit', even none, while nextCursor is not null (a stored job this server cannot read is left out), so page until nextCursor is null. Paging is by position, not by offset, so jobs that change state while you page are neither skipped nor repeated. Filters are combined with AND; a filter that matches nothing gives an empty page, not an error. Requires a signed-in user with a linked VCell account, and returns only jobs of simulations that user owns; there is no way to name another user. Anonymous callers get 401 (not-authenticated); a login with no linked VCell account gets 403 (account-not-linked).

### Example

```python
import time
import os
import vcell_client
from vcell_client.models.job_state import JobState
from vcell_client.models.simulation_job_page import SimulationJobPage
from vcell_client.rest import ApiException
from pprint import pprint

# Defining the host is optional and defaults to https://vcell.cam.uchc.edu
# See configuration.py for a list of all supported configuration parameters.
configuration = vcell_client.Configuration(
    host = "https://vcell.cam.uchc.edu"
)

# The client must configure the authentication and authorization parameters
# in accordance with the API server security policy.
# Examples for each auth method are provided below, use the example that
# satisfies your auth use case.

# Enter a context with an instance of the API client
with vcell_client.ApiClient(configuration) as api_client:
    # Create an instance of the API class
    api_instance = vcell_client.SimulationsApi(api_client)
    cursor = 'cursor_example' # str | Where the page starts: the nextCursor of the previous page, exactly as received. Omit for the first page. (optional)
    has_data = True # bool | Only jobs that have (true) or have not (false) written results that can be read. (optional)
    limit = 100 # int | The most jobs on one page, from 1 to 500. (optional) (default to 100)
    simulation_id = 'simulation_id_example' # str | Only jobs of this simulation. (optional)
    state = [vcell_client.JobState()] # List[JobState] | Only jobs in one of these states; repeat the parameter for several (state=running&state=queued). Default: all states. (optional)
    submitted_from = '2013-10-20T19:20:30+01:00' # datetime | Only jobs submitted at or after this time (RFC 3339, with an offset, in the years 1970 to 9999). Submit times are kept in whole seconds. (optional)
    submitted_to = '2013-10-20T19:20:30+01:00' # datetime | Only jobs submitted at or before this time (RFC 3339, with an offset, in the years 1970 to 9999). (optional)

    try:
        # List your simulation jobs
        api_response = api_instance.list_my_simulation_jobs(cursor=cursor, has_data=has_data, limit=limit, simulation_id=simulation_id, state=state, submitted_from=submitted_from, submitted_to=submitted_to)
        print("The response of SimulationsApi->list_my_simulation_jobs:\n")
        pprint(api_response)
    except Exception as e:
        print("Exception when calling SimulationsApi->list_my_simulation_jobs: %s\n" % e)
```



### Parameters

Name | Type | Description  | Notes
------------- | ------------- | ------------- | -------------
 **cursor** | **str**| Where the page starts: the nextCursor of the previous page, exactly as received. Omit for the first page. | [optional] 
 **has_data** | **bool**| Only jobs that have (true) or have not (false) written results that can be read. | [optional] 
 **limit** | **int**| The most jobs on one page, from 1 to 500. | [optional] [default to 100]
 **simulation_id** | **str**| Only jobs of this simulation. | [optional] 
 **state** | [**List[JobState]**](JobState.md)| Only jobs in one of these states; repeat the parameter for several (state&#x3D;running&amp;state&#x3D;queued). Default: all states. | [optional] 
 **submitted_from** | **datetime**| Only jobs submitted at or after this time (RFC 3339, with an offset, in the years 1970 to 9999). Submit times are kept in whole seconds. | [optional] 
 **submitted_to** | **datetime**| Only jobs submitted at or before this time (RFC 3339, with an offset, in the years 1970 to 9999). | [optional] 

### Return type

[**SimulationJobPage**](SimulationJobPage.md)

### Authorization

[openId](../README.md#openId)

### HTTP request headers

 - **Content-Type**: Not defined
 - **Accept**: application/json, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
**200** | One page of the user&#39;s jobs, newest first. |  -  |
**400** | Problem validation-failed, with errors[] naming each invalid parameter: invalid-value (state, a date, an id, hasData, an empty site or computeHost), out-of-range (limit, or a date outside the years 1970 to 9999), too-long (site or computeHost over 100 characters) or invalid-cursor (cursor). |  -  |
**401** | Problem not-authenticated: no valid sign-in. |  -  |
**403** | Problem account-not-linked: the login has no linked VCell account. |  -  |
**500** | Problem internal-error: unexpected server error. |  -  |

[[Back to top]](#) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to Model list]](../README.md#documentation-for-models) [[Back to README]](../README.md)

