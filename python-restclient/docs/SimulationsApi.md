# vcell_client.SimulationsApi

All URIs are relative to *https://vcell.cam.uchc.edu*

Method | HTTP request | Description
------------- | ------------- | -------------
[**get_simulation_run_request**](SimulationsApi.md#get_simulation_run_request) | **GET** /api/v2/simulations/{simulationId}/run-requests/{requestId} | Get a run request
[**start_simulation_run**](SimulationsApi.md#start_simulation_run) | **POST** /api/v2/simulations/{simulationId}/runs | Start a run of a simulation
[**stop_simulation_run**](SimulationsApi.md#stop_simulation_run) | **POST** /api/v2/simulations/{simulationId}/runs/{runId}/stop | Stop a run of a simulation


# **get_simulation_run_request**
> SimulationRunRequest get_simulation_run_request(simulation_id, request_id)

Get a run request

Returns a start or stop request of the simulation and where it stands: 'pending' until the scheduler carries it out (within a few seconds), then 'accepted' (a start carries the run it created), 'rejected' (with a problem: simulation-running, too-many-jobs, wrong-site, not-found or internal-error), or 'cancelled' (a start that a stop overtook while it was pending). Decided requests are kept for about a day. The simulation's owner and administrators may read it; another user who can read the simulation's results (through a public or group-shared document) gets 403 (forbidden), and a caller who cannot see it 404 (not-found). Requires a signed-in user with a linked VCell account: anonymous callers get 401 (not-authenticated), a login with no linked VCell account 403 (account-not-linked).

### Example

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
**403** | Problem account-not-linked: the login has no linked VCell account; or forbidden: a user who can read the simulation&#39;s results but is neither its owner nor an administrator. |  -  |
**404** | Problem not-found: no such request of this simulation, or not one the caller can see. |  -  |
**500** | Problem internal-error: unexpected server error. |  -  |

[[Back to top]](#) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to Model list]](../README.md#documentation-for-models) [[Back to README]](../README.md)

# **start_simulation_run**
> SimulationRunRequest start_simulation_run(simulation_id)

Start a run of a simulation

Asks the server to start a new run of the simulation: one job per point of its parameter scan, counted by the server from the stored simulation. The scheduler carries the request out within a few seconds; the answer is the pending request, and the Location header names it. Read it (getSimulationRunRequest) until it is 'accepted' (with the new run's runId), 'rejected' (with a problem saying why) or 'cancelled' (a stop overtook it). Refused at once with 409 simulation-running while the simulation's latest run is active or a start of it is already pending, and with 409 too-many-jobs when its scan has more jobs than a non-administrator may run. Do not repeat a start after a lost response: read the simulation's requests and runs instead. Only the simulation's owner may start it; an administrator who is not the owner, or another user who can read the simulation's results (through a public or group-shared document), gets 403 (forbidden), and a caller who cannot see it 404 (not-found). Requires a signed-in user with a linked VCell account: anonymous callers get 401 (not-authenticated), a login with no linked VCell account 403 (account-not-linked).

### Example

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
**403** | Problem account-not-linked: the login has no linked VCell account; or forbidden: an administrator who is not the owner, or another user who can read the simulation&#39;s results. |  -  |
**404** | Problem not-found: no such simulation, or not one the caller can see. |  -  |
**409** | Problem simulation-running (a run is active or a start is pending) or too-many-jobs (the scan is over the per-scan limit). |  -  |
**500** | Problem internal-error: unexpected server error. |  -  |

[[Back to top]](#) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to Model list]](../README.md#documentation-for-models) [[Back to README]](../README.md)

# **stop_simulation_run**
> SimulationRun stop_simulation_run(simulation_id, run_id)

Stop a run of a simulation

Asks the server to stop the run: its jobs are stopped and their batch jobs killed by the scheduler within a few seconds. The run, its partial results and its history are kept. Answers 202 with the run while it is still active (stopRequested is true), and 200 with the run if it had already ended; repeating a stop is harmless. A start of the simulation that is still pending is cancelled (its request reads 'cancelled'). A stop of the latest run also asks the scheduler to clear any stray solver processes of the simulation, even when the run has ended. A run that belongs to another VCell site is refused with 409 wrong-site. The simulation's owner and administrators may stop a run; another user who can read the simulation's results (through a public or group-shared document) gets 403 (forbidden), and a caller who cannot see it 404 (not-found). Requires a signed-in user with a linked VCell account: anonymous callers get 401 (not-authenticated), a login with no linked VCell account 403 (account-not-linked).

### Example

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
**403** | Problem account-not-linked: the login has no linked VCell account; or forbidden: a user who can read the simulation&#39;s results but is neither its owner nor an administrator. |  -  |
**404** | Problem not-found: no such simulation or run, or not one the caller can see. |  -  |
**409** | Problem wrong-site: the run belongs to another VCell site. |  -  |
**500** | Problem internal-error: unexpected server error. |  -  |

[[Back to top]](#) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to Model list]](../README.md#documentation-for-models) [[Back to README]](../README.md)

