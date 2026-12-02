# vcell_client.SimulationDataApi

All URIs are relative to *https://vcell.cam.uchc.edu*

Method | HTTP request | Description
------------- | ------------- | -------------
[**get_dataset_info**](SimulationDataApi.md#get_dataset_info) | **GET** /api/v2/data/simulations/{simulationId}/jobs/{jobIndex}/info | Get the metadata of one job&#39;s results


# **get_dataset_info**
> DatasetInfo get_dataset_info(simulation_id, job_index, if_none_match=if_none_match)

Get the metadata of one job's results

Returns the metadata of the results of one job of a simulation (one point of its parameter scan): the saved times, the variables and the functions stored with the results, and which other outputs exist. The simulation may be the one whose results are wanted or the one that holds them (a simulation saved as equivalent to an earlier one reads that one's results until it is run itself). Readable by whoever can read a document version that links the simulation, or a simulation of the same owner that inherits its results: its owner, administrators, members of a group such a document is shared with, and anyone, without signing in, when such a document is public (on servers that allow anonymous data reads). A login with no linked VCell account is treated as anonymous. Anyone else gets 404 (not-found), as for a simulation that does not exist. The response's ETag is its resultsVersion; send it back in If-None-Match to get 304 while the results have not changed (a running simulation's results change with every saved time).

### Example

* OAuth Authentication (openId):
```python
import time
import os
import vcell_client
from vcell_client.models.dataset_info import DatasetInfo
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
    api_instance = vcell_client.SimulationDataApi(api_client)
    simulation_id = '301234567' # str | The simulation.
    job_index = '0' # str | The job's index, from 0: its parameter scan point.
    if_none_match = '\"4f9c2a17e0b3d685\"' # str | The ETag of a copy the caller already has; 304 if the results have not changed since. (optional)

    try:
        # Get the metadata of one job's results
        api_response = api_instance.get_dataset_info(simulation_id, job_index, if_none_match=if_none_match)
        print("The response of SimulationDataApi->get_dataset_info:\n")
        pprint(api_response)
    except Exception as e:
        print("Exception when calling SimulationDataApi->get_dataset_info: %s\n" % e)
```



### Parameters

Name | Type | Description  | Notes
------------- | ------------- | ------------- | -------------
 **simulation_id** | **str**| The simulation. | 
 **job_index** | **str**| The job&#39;s index, from 0: its parameter scan point. | 
 **if_none_match** | **str**| The ETag of a copy the caller already has; 304 if the results have not changed since. | [optional] 

### Return type

[**DatasetInfo**](DatasetInfo.md)

### Authorization

[openId](../README.md#openId)

### HTTP request headers

 - **Content-Type**: Not defined
 - **Accept**: application/json, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
**200** | The dataset&#39;s metadata. |  * ETag - Identifies the version of the content returned (see the operation). <br>  * Cache-Control - private, no-cache: revalidate before reuse. <br>  |
**304** | Not modified: If-None-Match names the results&#39; current version. |  * ETag - Identifies the version of the content returned (see the operation). <br>  * Cache-Control - private, no-cache: revalidate before reuse. <br>  |
**400** | Problem validation-failed: the simulation id is not a number, or the job index not a non-negative whole number (errors[] code invalid-id). |  -  |
**401** | Problem not-authenticated: a token was sent but is invalid or expired, or this server does not allow anonymous data reads and the caller is anonymous or its login has no linked VCell account (signing in again does not help such a login). |  * WWW-Authenticate - Bearer <br>  |
**403** | Problem forbidden: a token was sent for a login linked to more than one VCell account. (A login with no linked account reads as anonymous.) |  -  |
**404** | Problem not-found: no such simulation, not one the caller can read, or no such job index. Problem no-results: the simulation has no results for this job (it has not run, or has written nothing yet). |  -  |
**426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
**500** | Problem internal-error: unexpected server error. |  -  |
**503** | Problem service-unavailable: simulation storage did not answer in time, or is busy. Retry after the Retry-After header&#39;s seconds. |  * Retry-After - Seconds to wait before retrying. <br>  |

[[Back to top]](#) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to Model list]](../README.md#documentation-for-models) [[Back to README]](../README.md)

