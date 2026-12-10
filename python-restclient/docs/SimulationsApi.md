# vcell_client.SimulationsApi

All URIs are relative to *https://vcell.cam.uchc.edu*

Method | HTTP request | Description
------------- | ------------- | -------------
[**get_simulation_run**](SimulationsApi.md#get_simulation_run) | **GET** /api/v2/simulations/{simulationId}/runs/{runId} | Get a run of a simulation
[**get_simulation_run_request**](SimulationsApi.md#get_simulation_run_request) | **GET** /api/v2/simulations/{simulationId}/run-requests/{requestId} | Get a run request
[**get_simulation_run_status**](SimulationsApi.md#get_simulation_run_status) | **GET** /api/v2/simulations/{simulationId}/run-status | Get a simulation&#39;s run status
[**list_bio_model_simulation_run_statuses**](SimulationsApi.md#list_bio_model_simulation_run_statuses) | **GET** /api/v2/biomodels/{bioModelId}/simulation-run-statuses | List the run status of a BioModel&#39;s simulations
[**list_math_model_simulation_run_statuses**](SimulationsApi.md#list_math_model_simulation_run_statuses) | **GET** /api/v2/mathmodels/{mathModelId}/simulation-run-statuses | List the run status of a MathModel&#39;s simulations
[**list_my_simulation_jobs**](SimulationsApi.md#list_my_simulation_jobs) | **GET** /api/v2/users/me/simulation-jobs | List your simulation jobs
[**start_simulation_run**](SimulationsApi.md#start_simulation_run) | **POST** /api/v2/simulations/{simulationId}/runs | Start a run of a simulation
[**stop_simulation_run**](SimulationsApi.md#stop_simulation_run) | **POST** /api/v2/simulations/{simulationId}/runs/{runId}/stop | Stop a run of a simulation


# **get_simulation_run**
> SimulationRun get_simulation_run(simulation_id, run_id)

Get a run of a simulation

Returns one run of the simulation: its state, aggregated over its jobs, and each job (one per point of the parameter scan) with its state, message, progress and times. stopRequested is true while a stop of the run is pending. A run's id is job 0's run, and every job reports it; each job's taskId is its own. Compute host and batch job id are filled only for the simulation's owner and administrators. Readable by whoever can read the simulation's results: its owner, administrators, members of a group a document linking it is shared with, and anyone, without signing in, when a document version linking it is public. A login with no linked VCell account is treated as anonymous. Anyone else gets 404 (not-found), as for a simulation that does not exist. A token that is sent but invalid or expired gets 401 (not-authenticated).

### Example

* OAuth Authentication (openId):
```python
import time
import os
import vcell_client
from vcell_client.models.simulation_run import SimulationRun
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
    api_instance = vcell_client.SimulationsApi(api_client)
    simulation_id = '301234567' # str | The simulation.
    run_id = '3' # str | The run: a SimulationRun's runId, or an accepted start request's.

    try:
        # Get a run of a simulation
        api_response = api_instance.get_simulation_run(simulation_id, run_id)
        print("The response of SimulationsApi->get_simulation_run:\n")
        pprint(api_response)
    except Exception as e:
        print("Exception when calling SimulationsApi->get_simulation_run: %s\n" % e)
```



### Parameters

Name | Type | Description  | Notes
------------- | ------------- | ------------- | -------------
 **simulation_id** | **str**| The simulation. | 
 **run_id** | **str**| The run: a SimulationRun&#39;s runId, or an accepted start request&#39;s. | 

### Return type

[**SimulationRun**](SimulationRun.md)

### Authorization

[openId](../README.md#openId)

### HTTP request headers

 - **Content-Type**: Not defined
 - **Accept**: application/json, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
**200** | The run. |  -  |
**400** | Problem validation-failed: an id is not a number (errors[] code invalid-id). |  -  |
**401** | Problem not-authenticated: a token was sent but is invalid or expired. |  -  |
**403** | Problem forbidden: a token was sent for a login linked to more than one VCell account. (A login with no linked account reads as anonymous.) |  -  |
**404** | Problem not-found: no such simulation or run, or not one the caller can read. |  -  |
**426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
**429** | Problem too-many-requests: an anonymous caller (no token, or a login with no linked VCell account) is over its share of this server, per client address: a burst of requests, a rate a second or an hour, or a number of requests at once. The limits are this server&#39;s settings (per server instance; heavier requests cost more). The member &#39;reason&#39; says which: rate, hourly or concurrency. Wait Retry-After seconds and retry, or sign in, which removes these limits. |  * Retry-After - Seconds to wait before retrying. <br>  |
**500** | Problem internal-error: unexpected server error. |  -  |
**503** | Problem service-unavailable: this server&#39;s capacity for anonymous callers is full. Retry after Retry-After seconds, or sign in. |  * Retry-After - Seconds to wait before retrying. <br>  |

[[Back to top]](#) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to Model list]](../README.md#documentation-for-models) [[Back to README]](../README.md)

# **get_simulation_run_request**
> SimulationRunRequest get_simulation_run_request(simulation_id, request_id)

Get a run request

Returns a start or stop request of the simulation and where it stands: 'pending' until the scheduler carries it out (within a few seconds), then 'accepted' (a start carries the run it created), 'rejected' (with a problem: simulation-running, too-many-jobs, wrong-site, not-found or internal-error), or 'cancelled' (a start that a stop overtook while it was pending). Decided requests are kept for at least 24 hours (removed within the hour after); then reading one is 404 (not-found). The simulation's owner and administrators may read it; another user who can read the simulation's results (through a public or group-shared document) gets 403 (forbidden), and a caller who cannot see it 404 (not-found). Requires a signed-in user with a linked VCell account: anonymous callers get 401 (not-authenticated), a login with no linked VCell account 403 (account-not-linked).

### Example

* OAuth Authentication (openId):
```python
import time
import os
import vcell_client
from vcell_client.models.simulation_run_request import SimulationRunRequest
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
    api_instance = vcell_client.SimulationsApi(api_client)
    simulation_id = '301234567' # str | The simulation.
    request_id = '401234567' # str | The request, from a start's answer.

    try:
        # Get a run request
        api_response = api_instance.get_simulation_run_request(simulation_id, request_id)
        print("The response of SimulationsApi->get_simulation_run_request:\n")
        pprint(api_response)
    except Exception as e:
        print("Exception when calling SimulationsApi->get_simulation_run_request: %s\n" % e)
```



### Parameters

Name | Type | Description  | Notes
------------- | ------------- | ------------- | -------------
 **simulation_id** | **str**| The simulation. | 
 **request_id** | **str**| The request, from a start&#39;s answer. | 

### Return type

[**SimulationRunRequest**](SimulationRunRequest.md)

### Authorization

[openId](../README.md#openId)

### HTTP request headers

 - **Content-Type**: Not defined
 - **Accept**: application/json, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
**200** | The request. |  -  |
**400** | Problem validation-failed: an id is not a number (errors[] code invalid-id). |  -  |
**401** | Problem not-authenticated: no valid sign-in. |  -  |
**403** | Problem account-not-linked: the login has no linked VCell account; or forbidden: a user who can read the simulation&#39;s results but is neither its owner nor an administrator, or a login linked to more than one VCell account. |  -  |
**404** | Problem not-found: no such request of this simulation, or not one the caller can see. |  -  |
**426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
**500** | Problem internal-error: unexpected server error. |  -  |

[[Back to top]](#) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to Model list]](../README.md#documentation-for-models) [[Back to README]](../README.md)

# **get_simulation_run_status**
> SimulationRunStatus get_simulation_run_status(simulation_id)

Get a simulation's run status

Returns the state of the simulation's latest run, aggregated over its jobs, with that run (latestRun), or 'never-ran' when it has none. latestRun.stopRequested is true while a stop of it is pending. A start that is still pending is not shown here (it has no run yet): after starting a run, read its request (getSimulationRunRequest) for the run's id and wait for that run, so an earlier run's 'completed' is never taken for the new one's. Compute host and batch job id are filled only for the simulation's owner and administrators. Readable by whoever can read the simulation's results: its owner, administrators, members of a group a document linking it is shared with, and anyone, without signing in, when a document version linking it is public. A login with no linked VCell account is treated as anonymous. Anyone else gets 404 (not-found), as for a simulation that does not exist. A token that is sent but invalid or expired gets 401 (not-authenticated).

### Example

* OAuth Authentication (openId):
```python
import time
import os
import vcell_client
from vcell_client.models.simulation_run_status import SimulationRunStatus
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
    api_instance = vcell_client.SimulationsApi(api_client)
    simulation_id = '301234567' # str | The simulation.

    try:
        # Get a simulation's run status
        api_response = api_instance.get_simulation_run_status(simulation_id)
        print("The response of SimulationsApi->get_simulation_run_status:\n")
        pprint(api_response)
    except Exception as e:
        print("Exception when calling SimulationsApi->get_simulation_run_status: %s\n" % e)
```



### Parameters

Name | Type | Description  | Notes
------------- | ------------- | ------------- | -------------
 **simulation_id** | **str**| The simulation. | 

### Return type

[**SimulationRunStatus**](SimulationRunStatus.md)

### Authorization

[openId](../README.md#openId)

### HTTP request headers

 - **Content-Type**: Not defined
 - **Accept**: application/json, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
**200** | The simulation&#39;s run status. |  -  |
**400** | Problem validation-failed: the simulation id is not a number (errors[] code invalid-id). |  -  |
**401** | Problem not-authenticated: a token was sent but is invalid or expired. |  -  |
**403** | Problem forbidden: a token was sent for a login linked to more than one VCell account. (A login with no linked account reads as anonymous.) |  -  |
**404** | Problem not-found: no such simulation, or not one the caller can read. |  -  |
**426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
**429** | Problem too-many-requests: an anonymous caller (no token, or a login with no linked VCell account) is over its share of this server, per client address: a burst of requests, a rate a second or an hour, or a number of requests at once. The limits are this server&#39;s settings (per server instance; heavier requests cost more). The member &#39;reason&#39; says which: rate, hourly or concurrency. Wait Retry-After seconds and retry, or sign in, which removes these limits. |  * Retry-After - Seconds to wait before retrying. <br>  |
**500** | Problem internal-error: unexpected server error. |  -  |
**503** | Problem service-unavailable: this server&#39;s capacity for anonymous callers is full. Retry after Retry-After seconds, or sign in. |  * Retry-After - Seconds to wait before retrying. <br>  |

[[Back to top]](#) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to Model list]](../README.md#documentation-for-models) [[Back to README]](../README.md)

# **list_bio_model_simulation_run_statuses**
> SimulationRunStatuses list_bio_model_simulation_run_statuses(bio_model_id)

List the run status of a BioModel's simulations

Returns the run status of every simulation this BioModel version links, one entry per simulation, in the shape getSimulationRunStatus returns for one (the latest run, or 'never-ran'); an empty list when it links none. Compute host and batch job id are filled only for a simulation's owner and administrators. Readable by whoever can read the BioModel version: its owner, administrators, members of the group it is shared with, and anyone, without signing in, when it is public. A login with no linked VCell account is treated as anonymous. Anyone else gets 404 (not-found), as for a BioModel that does not exist. A token that is sent but invalid or expired gets 401 (not-authenticated).

### Example

* OAuth Authentication (openId):
```python
import time
import os
import vcell_client
from vcell_client.models.simulation_run_statuses import SimulationRunStatuses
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
    api_instance = vcell_client.SimulationsApi(api_client)
    bio_model_id = '201234567' # str | The BioModel version.

    try:
        # List the run status of a BioModel's simulations
        api_response = api_instance.list_bio_model_simulation_run_statuses(bio_model_id)
        print("The response of SimulationsApi->list_bio_model_simulation_run_statuses:\n")
        pprint(api_response)
    except Exception as e:
        print("Exception when calling SimulationsApi->list_bio_model_simulation_run_statuses: %s\n" % e)
```



### Parameters

Name | Type | Description  | Notes
------------- | ------------- | ------------- | -------------
 **bio_model_id** | **str**| The BioModel version. | 

### Return type

[**SimulationRunStatuses**](SimulationRunStatuses.md)

### Authorization

[openId](../README.md#openId)

### HTTP request headers

 - **Content-Type**: Not defined
 - **Accept**: application/json, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
**200** | The run status of each simulation the BioModel version links. |  -  |
**400** | Problem validation-failed: the BioModel id is not a number (errors[] code invalid-id). |  -  |
**401** | Problem not-authenticated: a token was sent but is invalid or expired. |  -  |
**403** | Problem forbidden: a token was sent for a login linked to more than one VCell account. (A login with no linked account reads as anonymous.) |  -  |
**404** | Problem not-found: no such BioModel, or not one the caller can read. |  -  |
**426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
**429** | Problem too-many-requests: an anonymous caller (no token, or a login with no linked VCell account) is over its share of this server, per client address: a burst of requests, a rate a second or an hour, or a number of requests at once. The limits are this server&#39;s settings (per server instance; heavier requests cost more). The member &#39;reason&#39; says which: rate, hourly or concurrency. Wait Retry-After seconds and retry, or sign in, which removes these limits. |  * Retry-After - Seconds to wait before retrying. <br>  |
**500** | Problem internal-error: unexpected server error. |  -  |
**503** | Problem service-unavailable: this server&#39;s capacity for anonymous callers is full. Retry after Retry-After seconds, or sign in. |  * Retry-After - Seconds to wait before retrying. <br>  |

[[Back to top]](#) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to Model list]](../README.md#documentation-for-models) [[Back to README]](../README.md)

# **list_math_model_simulation_run_statuses**
> SimulationRunStatuses list_math_model_simulation_run_statuses(math_model_id)

List the run status of a MathModel's simulations

Returns the run status of every simulation this MathModel version links, one entry per simulation, in the shape getSimulationRunStatus returns for one (the latest run, or 'never-ran'); an empty list when it links none. Compute host and batch job id are filled only for a simulation's owner and administrators. Readable by whoever can read the MathModel version: its owner, administrators, members of the group it is shared with, and anyone, without signing in, when it is public. A login with no linked VCell account is treated as anonymous. Anyone else gets 404 (not-found), as for a MathModel that does not exist. A token that is sent but invalid or expired gets 401 (not-authenticated).

### Example

* OAuth Authentication (openId):
```python
import time
import os
import vcell_client
from vcell_client.models.simulation_run_statuses import SimulationRunStatuses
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
    api_instance = vcell_client.SimulationsApi(api_client)
    math_model_id = '211234567' # str | The MathModel version.

    try:
        # List the run status of a MathModel's simulations
        api_response = api_instance.list_math_model_simulation_run_statuses(math_model_id)
        print("The response of SimulationsApi->list_math_model_simulation_run_statuses:\n")
        pprint(api_response)
    except Exception as e:
        print("Exception when calling SimulationsApi->list_math_model_simulation_run_statuses: %s\n" % e)
```



### Parameters

Name | Type | Description  | Notes
------------- | ------------- | ------------- | -------------
 **math_model_id** | **str**| The MathModel version. | 

### Return type

[**SimulationRunStatuses**](SimulationRunStatuses.md)

### Authorization

[openId](../README.md#openId)

### HTTP request headers

 - **Content-Type**: Not defined
 - **Accept**: application/json, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
**200** | The run status of each simulation the MathModel version links. |  -  |
**400** | Problem validation-failed: the MathModel id is not a number (errors[] code invalid-id). |  -  |
**401** | Problem not-authenticated: a token was sent but is invalid or expired. |  -  |
**403** | Problem forbidden: a token was sent for a login linked to more than one VCell account. (A login with no linked account reads as anonymous.) |  -  |
**404** | Problem not-found: no such MathModel, or not one the caller can read. |  -  |
**426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
**429** | Problem too-many-requests: an anonymous caller (no token, or a login with no linked VCell account) is over its share of this server, per client address: a burst of requests, a rate a second or an hour, or a number of requests at once. The limits are this server&#39;s settings (per server instance; heavier requests cost more). The member &#39;reason&#39; says which: rate, hourly or concurrency. Wait Retry-After seconds and retry, or sign in, which removes these limits. |  * Retry-After - Seconds to wait before retrying. <br>  |
**500** | Problem internal-error: unexpected server error. |  -  |
**503** | Problem service-unavailable: this server&#39;s capacity for anonymous callers is full. Retry after Retry-After seconds, or sign in. |  * Retry-After - Seconds to wait before retrying. <br>  |

[[Back to top]](#) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to Model list]](../README.md#documentation-for-models) [[Back to README]](../README.md)

# **list_my_simulation_jobs**
> SimulationJobPage list_my_simulation_jobs(cursor=cursor, has_data=has_data, limit=limit, simulation_id=simulation_id, state=state, submitted_from=submitted_from, submitted_to=submitted_to)

List your simulation jobs

Returns the signed-in user's simulation jobs: one item per job (one point of a parameter scan of one run), with its simulation and the latest document that links it. Newest first, by submit date and then by job; a page holds at most 'limit' jobs (default 100, at most 500). To read the next page, pass the response's nextCursor as 'cursor' with the same filters; nextCursor is null on the last page. A page can hold fewer jobs than 'limit', even none, while nextCursor is not null (a stored job this server cannot read is left out), so page until nextCursor is null. Paging is by position, not by offset, so jobs that change state while you page are neither skipped nor repeated. Filters are combined with AND; a filter that matches nothing gives an empty page, not an error. Requires a signed-in user with a linked VCell account, and returns only jobs of simulations that user owns; there is no way to name another user. Anonymous callers get 401 (not-authenticated); a login with no linked VCell account gets 403 (account-not-linked).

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
    api_instance = vcell_client.SimulationsApi(api_client)
    cursor = 'cursor_example' # str | Where the page starts: the nextCursor of the previous page, exactly as received, with the same filters. Omit for the first page. A short or empty page does not mean the list has ended; a null nextCursor does. (optional)
    has_data = True # bool | Only jobs that have (true) or have not (false) written results that can be read. (optional)
    limit = 100 # int | The most jobs on one page, from 1 to 500. A page can hold fewer, even none, and still have a nextCursor: page until nextCursor is null. (optional) (default to 100)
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
 **cursor** | **str**| Where the page starts: the nextCursor of the previous page, exactly as received, with the same filters. Omit for the first page. A short or empty page does not mean the list has ended; a null nextCursor does. | [optional] 
 **has_data** | **bool**| Only jobs that have (true) or have not (false) written results that can be read. | [optional] 
 **limit** | **int**| The most jobs on one page, from 1 to 500. A page can hold fewer, even none, and still have a nextCursor: page until nextCursor is null. | [optional] [default to 100]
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
**400** | Problem validation-failed, with errors[] naming each invalid parameter: invalid-value (state, a date, an id, hasData, an empty site or computeHost), out-of-range (limit, or a date outside the years 1970 to 9999), too-long (site or computeHost over 100 characters) or invalid-cursor (cursor: not a cursor this endpoint issued for these filters). |  -  |
**401** | Problem not-authenticated: no valid sign-in. |  -  |
**403** | Problem account-not-linked: the login has no linked VCell account; or forbidden: the login is linked to more than one VCell account. |  -  |
**426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
**500** | Problem internal-error: unexpected server error. |  -  |

[[Back to top]](#) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to Model list]](../README.md#documentation-for-models) [[Back to README]](../README.md)

# **start_simulation_run**
> SimulationRunRequest start_simulation_run(simulation_id)

Start a run of a simulation

Asks the server to start a new run of the simulation: one job per point of its parameter scan, counted by the server from the stored simulation. The scheduler carries the request out within a few seconds; the answer is the pending request, and the Location header names it. Read it (getSimulationRunRequest) until it is 'accepted' (with the new run's runId), 'rejected' (with a problem saying why) or 'cancelled' (a stop overtook it). Refused at once with 409 simulation-running while the latest run its status shows is active or a start of it is already pending (for a simulation whose runs are another's, dataSimulationId in its status: also while a start is pending on that one; the start is still recorded on the simulation named), and with 409 too-many-jobs when its scan has more jobs than a non-administrator may run. Do not repeat a start after a lost response: read the simulation's requests and runs instead. Only the simulation's owner may start it; an administrator who is not the owner, or another user who can read the simulation's results (through a public or group-shared document), gets 403 (forbidden), and a caller who cannot see it 404 (not-found). Requires a signed-in user with a linked VCell account: anonymous callers get 401 (not-authenticated), a login with no linked VCell account 403 (account-not-linked).

### Example

* OAuth Authentication (openId):
```python
import time
import os
import vcell_client
from vcell_client.models.simulation_run_request import SimulationRunRequest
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
    api_instance = vcell_client.SimulationsApi(api_client)
    simulation_id = '301234567' # str | The simulation.

    try:
        # Start a run of a simulation
        api_response = api_instance.start_simulation_run(simulation_id)
        print("The response of SimulationsApi->start_simulation_run:\n")
        pprint(api_response)
    except Exception as e:
        print("Exception when calling SimulationsApi->start_simulation_run: %s\n" % e)
```



### Parameters

Name | Type | Description  | Notes
------------- | ------------- | ------------- | -------------
 **simulation_id** | **str**| The simulation. | 

### Return type

[**SimulationRunRequest**](SimulationRunRequest.md)

### Authorization

[openId](../README.md#openId)

### HTTP request headers

 - **Content-Type**: Not defined
 - **Accept**: application/json, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
**202** | The start request, pending. |  * Location - The request&#39;s path, to read it until it is decided. <br>  |
**400** | Problem validation-failed: the simulation id is not a number (errors[] code invalid-id). |  -  |
**401** | Problem not-authenticated: no valid sign-in. |  -  |
**403** | Problem account-not-linked: the login has no linked VCell account; or forbidden: an administrator who is not the owner, or another user who can read the simulation&#39;s results, or a login linked to more than one VCell account. |  -  |
**404** | Problem not-found: no such simulation, or not one the caller can see. |  -  |
**409** | Problem simulation-running (the simulation&#39;s latest run, or the run its status shows, is active, or a start is pending) or too-many-jobs (the scan is over the per-scan limit). |  -  |
**426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
**500** | Problem internal-error: unexpected server error. |  -  |

[[Back to top]](#) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to Model list]](../README.md#documentation-for-models) [[Back to README]](../README.md)

# **stop_simulation_run**
> SimulationRun stop_simulation_run(simulation_id, run_id)

Stop a run of a simulation

Asks the server to stop the run: its jobs are stopped and their batch jobs killed by the scheduler within a few seconds. The run, its partial results and its history are kept. Answers 202 with the run while it is still active (stopRequested is true), and 200 with the run if it had already ended; repeating a stop is harmless. A start of the simulation that is still pending is cancelled (its request reads 'cancelled'). A stop of the latest run also asks the scheduler to clear any stray solver processes of the simulation, even when the run has ended. A run that belongs to another VCell site is refused with 409 wrong-site. The simulation's owner and administrators may stop a run; another user who can read the simulation's results (through a public or group-shared document) gets 403 (forbidden), and a caller who cannot see it 404 (not-found). Requires a signed-in user with a linked VCell account: anonymous callers get 401 (not-authenticated), a login with no linked VCell account 403 (account-not-linked).

### Example

* OAuth Authentication (openId):
```python
import time
import os
import vcell_client
from vcell_client.models.simulation_run import SimulationRun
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
    api_instance = vcell_client.SimulationsApi(api_client)
    simulation_id = '301234567' # str | The simulation.
    run_id = '3' # str | The run: a SimulationRun's runId, or an accepted start request's.

    try:
        # Stop a run of a simulation
        api_response = api_instance.stop_simulation_run(simulation_id, run_id)
        print("The response of SimulationsApi->stop_simulation_run:\n")
        pprint(api_response)
    except Exception as e:
        print("Exception when calling SimulationsApi->stop_simulation_run: %s\n" % e)
```



### Parameters

Name | Type | Description  | Notes
------------- | ------------- | ------------- | -------------
 **simulation_id** | **str**| The simulation. | 
 **run_id** | **str**| The run: a SimulationRun&#39;s runId, or an accepted start request&#39;s. | 

### Return type

[**SimulationRun**](SimulationRun.md)

### Authorization

[openId](../README.md#openId)

### HTTP request headers

 - **Content-Type**: Not defined
 - **Accept**: application/json, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
**200** | The run had already ended; nothing more to stop. |  -  |
**202** | The run, with its stop requested. |  -  |
**400** | Problem validation-failed: an id is not a number (errors[] code invalid-id). |  -  |
**401** | Problem not-authenticated: no valid sign-in. |  -  |
**403** | Problem account-not-linked: the login has no linked VCell account; or forbidden: a user who can read the simulation&#39;s results but is neither its owner nor an administrator, or a login linked to more than one VCell account. |  -  |
**404** | Problem not-found: no such simulation or run, or not one the caller can see. |  -  |
**409** | Problem wrong-site: the run belongs to another VCell site. |  -  |
**426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
**500** | Problem internal-error: unexpected server error. |  -  |

[[Back to top]](#) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to Model list]](../README.md#documentation-for-models) [[Back to README]](../README.md)

