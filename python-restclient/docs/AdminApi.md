# vcell_client.AdminApi

All URIs are relative to *https://vcell.cam.uchc.edu*

Method | HTTP request | Description
------------- | ------------- | -------------
[**delete_announcement**](AdminApi.md#delete_announcement) | **DELETE** /api/v2/admin/announcement | Clear the announcement
[**list_simulation_jobs**](AdminApi.md#list_simulation_jobs) | **GET** /api/v2/admin/simulation-jobs | List all users&#39; simulation jobs
[**replace_announcement**](AdminApi.md#replace_announcement) | **PUT** /api/v2/admin/announcement | Replace the announcement


# **delete_announcement**
> delete_announcement()

Clear the announcement

Removes the announcement this server shows to all users. Every user receives an 'announcement' event with no message. Clearing when there is none changes nothing and also answers 204. VCell administrators only (listed in VCell's database; a role in the token is not consulted). Anonymous callers get 401 (not-authenticated); a login with no linked VCell account gets 403 (account-not-linked); any other user 403 (forbidden).

### Example

* OAuth Authentication (openId):
```python
import time
import os
import vcell_client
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

configuration.access_token = os.environ["ACCESS_TOKEN"]

# Enter a context with an instance of the API client
with vcell_client.ApiClient(configuration) as api_client:
    # Create an instance of the API class
    api_instance = vcell_client.AdminApi(api_client)

    try:
        # Clear the announcement
        api_instance.delete_announcement()
    except Exception as e:
        print("Exception when calling AdminApi->delete_announcement: %s\n" % e)
```



### Parameters
This endpoint does not need any parameter.

### Return type

void (empty response body)

### Authorization

[openId](../README.md#openId)

### HTTP request headers

 - **Content-Type**: Not defined
 - **Accept**: application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
**204** | There is no announcement now. |  -  |
**401** | Problem not-authenticated: no valid sign-in. |  -  |
**403** | Problem account-not-linked: the login has no linked VCell account; or forbidden: the user is not an administrator, or the login is linked to more than one VCell account. |  -  |
**426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
**500** | Problem internal-error: unexpected server error. |  -  |

[[Back to top]](#) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to Model list]](../README.md#documentation-for-models) [[Back to README]](../README.md)

# **list_simulation_jobs**
> SimulationJobPage list_simulation_jobs(compute_host=compute_host, cursor=cursor, has_data=has_data, limit=limit, simulation_id=simulation_id, site=site, state=state, submitted_from=submitted_from, submitted_to=submitted_to, task_id=task_id, user_id=user_id)

List all users' simulation jobs

Returns the simulation jobs of every user, for administrators: one item per job, with its simulation, the latest document that links it and the owner's user name. Newest first, by submit date and then by job; a page holds at most 'limit' jobs (default 100, at most 500). To read the next page, pass the response's nextCursor as 'cursor' with the same filters; nextCursor is null on the last page. A page can hold fewer jobs than 'limit', even none, while nextCursor is not null (a stored job this server cannot read is left out), so page until nextCursor is null. Paging is by position, not by offset, so jobs that change state while you page are neither skipped nor repeated. Filters are combined with AND; a filter that matches nothing gives an empty page, not an error. Administrators may also filter by owner (userId), site, compute host and task id. Requires a VCell administrator, as recorded in VCell's database (not a role in the token). Anonymous callers get 401 (not-authenticated); a login with no linked VCell account gets 403 (account-not-linked); any other user gets 403 (forbidden).

### Example

* OAuth Authentication (openId):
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

configuration.access_token = os.environ["ACCESS_TOKEN"]

# Enter a context with an instance of the API client
with vcell_client.ApiClient(configuration) as api_client:
    # Create an instance of the API class
    api_instance = vcell_client.AdminApi(api_client)
    compute_host = 'compute_host_example' # str | Only jobs that ran on this compute host, ignoring case. (optional)
    cursor = 'cursor_example' # str | Where the page starts: the nextCursor of the previous page, exactly as received, with the same filters. Omit for the first page. A short or empty page does not mean the list has ended; a null nextCursor does. (optional)
    has_data = True # bool | Only jobs that have (true) or have not (false) written results that can be read. (optional)
    limit = 100 # int | The most jobs on one page, from 1 to 500. A page can hold fewer, even none, and still have a nextCursor: page until nextCursor is null. (optional) (default to 100)
    simulation_id = 'simulation_id_example' # str | Only jobs of this simulation. (optional)
    site = 'REL' # str | Only jobs of this VCell site, ignoring case. (optional)
    state = [vcell_client.JobState()] # List[JobState] | Only jobs in one of these states; repeat the parameter for several (state=running&state=queued). Default: all states. (optional)
    submitted_from = '2013-10-20T19:20:30+01:00' # datetime | Only jobs submitted at or after this time (RFC 3339, with an offset, in the years 1970 to 9999). Submit times are kept in whole seconds. (optional)
    submitted_to = '2013-10-20T19:20:30+01:00' # datetime | Only jobs submitted at or before this time (RFC 3339, with an offset, in the years 1970 to 9999). (optional)
    task_id = 'task_id_example' # str | Only jobs with this task id. (optional)
    user_id = 'user_id_example' # str | Only jobs of simulations this user owns: the user's VCell id (key). (optional)

    try:
        # List all users' simulation jobs
        api_response = api_instance.list_simulation_jobs(compute_host=compute_host, cursor=cursor, has_data=has_data, limit=limit, simulation_id=simulation_id, site=site, state=state, submitted_from=submitted_from, submitted_to=submitted_to, task_id=task_id, user_id=user_id)
        print("The response of AdminApi->list_simulation_jobs:\n")
        pprint(api_response)
    except Exception as e:
        print("Exception when calling AdminApi->list_simulation_jobs: %s\n" % e)
```



### Parameters

Name | Type | Description  | Notes
------------- | ------------- | ------------- | -------------
 **compute_host** | **str**| Only jobs that ran on this compute host, ignoring case. | [optional] 
 **cursor** | **str**| Where the page starts: the nextCursor of the previous page, exactly as received, with the same filters. Omit for the first page. A short or empty page does not mean the list has ended; a null nextCursor does. | [optional] 
 **has_data** | **bool**| Only jobs that have (true) or have not (false) written results that can be read. | [optional] 
 **limit** | **int**| The most jobs on one page, from 1 to 500. A page can hold fewer, even none, and still have a nextCursor: page until nextCursor is null. | [optional] [default to 100]
 **simulation_id** | **str**| Only jobs of this simulation. | [optional] 
 **site** | **str**| Only jobs of this VCell site, ignoring case. | [optional] 
 **state** | [**List[JobState]**](JobState.md)| Only jobs in one of these states; repeat the parameter for several (state&#x3D;running&amp;state&#x3D;queued). Default: all states. | [optional] 
 **submitted_from** | **datetime**| Only jobs submitted at or after this time (RFC 3339, with an offset, in the years 1970 to 9999). Submit times are kept in whole seconds. | [optional] 
 **submitted_to** | **datetime**| Only jobs submitted at or before this time (RFC 3339, with an offset, in the years 1970 to 9999). | [optional] 
 **task_id** | **str**| Only jobs with this task id. | [optional] 
 **user_id** | **str**| Only jobs of simulations this user owns: the user&#39;s VCell id (key). | [optional] 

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
**200** | One page of jobs, newest first. |  -  |
**400** | Problem validation-failed, with errors[] naming each invalid parameter: invalid-value (state, a date, an id, hasData, an empty site or computeHost), out-of-range (limit, or a date outside the years 1970 to 9999), too-long (site or computeHost over 100 characters) or invalid-cursor (cursor: not a cursor this endpoint issued for these filters). |  -  |
**401** | Problem not-authenticated: no valid sign-in. |  -  |
**403** | Problem account-not-linked (the login has no linked VCell account) or forbidden (the user is not a VCell administrator, or the login is linked to more than one VCell account). |  -  |
**426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
**500** | Problem internal-error: unexpected server error. |  -  |

[[Back to top]](#) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to Model list]](../README.md#documentation-for-models) [[Back to README]](../README.md)

# **replace_announcement**
> Announcement replace_announcement(announcement)

Replace the announcement

Sets the announcement this server shows to all users, replacing any earlier one, and returns what is now stored. Every user receives an 'announcement' event. The message is required, not blank, at most 1000 characters, and has no control characters other than tab and line breaks; updatedAt is set by the server and ignored if sent. VCell administrators only (listed in VCell's database; a role in the token is not consulted). Anonymous callers get 401 (not-authenticated); a login with no linked VCell account gets 403 (account-not-linked); any other user 403 (forbidden).

### Example

* OAuth Authentication (openId):
```python
import time
import os
import vcell_client
from vcell_client.models.announcement import Announcement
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

configuration.access_token = os.environ["ACCESS_TOKEN"]

# Enter a context with an instance of the API client
with vcell_client.ApiClient(configuration) as api_client:
    # Create an instance of the API class
    api_instance = vcell_client.AdminApi(api_client)
    announcement = vcell_client.Announcement() # Announcement | 

    try:
        # Replace the announcement
        api_response = api_instance.replace_announcement(announcement)
        print("The response of AdminApi->replace_announcement:\n")
        pprint(api_response)
    except Exception as e:
        print("Exception when calling AdminApi->replace_announcement: %s\n" % e)
```



### Parameters

Name | Type | Description  | Notes
------------- | ------------- | ------------- | -------------
 **announcement** | [**Announcement**](Announcement.md)|  | 

### Return type

[**Announcement**](Announcement.md)

### Authorization

[openId](../README.md#openId)

### HTTP request headers

 - **Content-Type**: application/json
 - **Accept**: application/json, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
**200** | The announcement now stored. |  -  |
**400** | Problem validation-failed (errors[] on &#39;message&#39;: required, too-long, invalid-value) or bad-request (unreadable body). |  -  |
**401** | Problem not-authenticated: no valid sign-in. |  -  |
**403** | Problem account-not-linked: the login has no linked VCell account; or forbidden: the user is not an administrator, or the login is linked to more than one VCell account. |  -  |
**415** | Problem about:blank: the request body is not application/json. |  -  |
**426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
**500** | Problem internal-error: unexpected server error. |  -  |

[[Back to top]](#) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to Model list]](../README.md#documentation-for-models) [[Back to README]](../README.md)

