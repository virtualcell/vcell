# SimulationsApi

All URIs are relative to *https://vcell.cam.uchc.edu*

| Method | HTTP request | Description |
|------------- | ------------- | -------------|
| [**getSimulationRun**](SimulationsApi.md#getSimulationRun) | **GET** /api/v2/simulations/{simulationId}/runs/{runId} | Get a run of a simulation |
| [**getSimulationRunWithHttpInfo**](SimulationsApi.md#getSimulationRunWithHttpInfo) | **GET** /api/v2/simulations/{simulationId}/runs/{runId} | Get a run of a simulation |
| [**getSimulationRunRequest**](SimulationsApi.md#getSimulationRunRequest) | **GET** /api/v2/simulations/{simulationId}/run-requests/{requestId} | Get a run request |
| [**getSimulationRunRequestWithHttpInfo**](SimulationsApi.md#getSimulationRunRequestWithHttpInfo) | **GET** /api/v2/simulations/{simulationId}/run-requests/{requestId} | Get a run request |
| [**getSimulationRunStatus**](SimulationsApi.md#getSimulationRunStatus) | **GET** /api/v2/simulations/{simulationId}/run-status | Get a simulation&#39;s run status |
| [**getSimulationRunStatusWithHttpInfo**](SimulationsApi.md#getSimulationRunStatusWithHttpInfo) | **GET** /api/v2/simulations/{simulationId}/run-status | Get a simulation&#39;s run status |
| [**listBioModelSimulationRunStatuses**](SimulationsApi.md#listBioModelSimulationRunStatuses) | **GET** /api/v2/biomodels/{bioModelId}/simulation-run-statuses | List the run status of a BioModel&#39;s simulations |
| [**listBioModelSimulationRunStatusesWithHttpInfo**](SimulationsApi.md#listBioModelSimulationRunStatusesWithHttpInfo) | **GET** /api/v2/biomodels/{bioModelId}/simulation-run-statuses | List the run status of a BioModel&#39;s simulations |
| [**listMathModelSimulationRunStatuses**](SimulationsApi.md#listMathModelSimulationRunStatuses) | **GET** /api/v2/mathmodels/{mathModelId}/simulation-run-statuses | List the run status of a MathModel&#39;s simulations |
| [**listMathModelSimulationRunStatusesWithHttpInfo**](SimulationsApi.md#listMathModelSimulationRunStatusesWithHttpInfo) | **GET** /api/v2/mathmodels/{mathModelId}/simulation-run-statuses | List the run status of a MathModel&#39;s simulations |
| [**listMySimulationJobs**](SimulationsApi.md#listMySimulationJobs) | **GET** /api/v2/users/me/simulation-jobs | List your simulation jobs |
| [**listMySimulationJobsWithHttpInfo**](SimulationsApi.md#listMySimulationJobsWithHttpInfo) | **GET** /api/v2/users/me/simulation-jobs | List your simulation jobs |
| [**startSimulationRun**](SimulationsApi.md#startSimulationRun) | **POST** /api/v2/simulations/{simulationId}/runs | Start a run of a simulation |
| [**startSimulationRunWithHttpInfo**](SimulationsApi.md#startSimulationRunWithHttpInfo) | **POST** /api/v2/simulations/{simulationId}/runs | Start a run of a simulation |
| [**stopSimulationRun**](SimulationsApi.md#stopSimulationRun) | **POST** /api/v2/simulations/{simulationId}/runs/{runId}/stop | Stop a run of a simulation |
| [**stopSimulationRunWithHttpInfo**](SimulationsApi.md#stopSimulationRunWithHttpInfo) | **POST** /api/v2/simulations/{simulationId}/runs/{runId}/stop | Stop a run of a simulation |



## getSimulationRun

> org.vcell.api.dto.simulations.SimulationRun getSimulationRun(simulationId, runId)

Get a run of a simulation

Returns one run of the simulation: its state, aggregated over its jobs, and each job (one per point of the parameter scan) with its state, message, progress and times. stopRequested is true while a stop of the run is pending. A run&#39;s id is job 0&#39;s run, and every job reports it; each job&#39;s taskId is its own. Compute host and batch job id are filled only for the simulation&#39;s owner and administrators. Readable by whoever can read the simulation&#39;s results: its owner, administrators, members of a group a document linking it is shared with, and anyone, without signing in, when a document version linking it is public. A login with no linked VCell account is treated as anonymous. Anyone else gets 404 (not-found), as for a simulation that does not exist. A token that is sent but invalid or expired gets 401 (not-authenticated).

### Example

```java
// Import classes:
import org.vcell.restclient.ApiClient;
import org.vcell.restclient.ApiException;
import org.vcell.restclient.Configuration;
import org.vcell.restclient.auth.*;
import org.vcell.restclient.models.*;
import org.vcell.restclient.api.SimulationsApi;

public class Example {
    public static void main(String[] args) {
        ApiClient defaultClient = Configuration.getDefaultApiClient();
        defaultClient.setBasePath("https://vcell.cam.uchc.edu");
        
        // Configure OAuth2 access token for authorization: openId
        OAuth openId = (OAuth) defaultClient.getAuthentication("openId");
        openId.setAccessToken("YOUR ACCESS TOKEN");

        SimulationsApi apiInstance = new SimulationsApi(defaultClient);
        String simulationId = "301234567"; // String | The simulation.
        String runId = "3"; // String | The run: a SimulationRun's runId, or an accepted start request's.
        try {
            org.vcell.api.dto.simulations.SimulationRun result = apiInstance.getSimulationRun(simulationId, runId);
            System.out.println(result);
        } catch (ApiException e) {
            System.err.println("Exception when calling SimulationsApi#getSimulationRun");
            System.err.println("Status code: " + e.getCode());
            System.err.println("Reason: " + e.getResponseBody());
            System.err.println("Response headers: " + e.getResponseHeaders());
            e.printStackTrace();
        }
    }
}
```

### Parameters


| Name | Type | Description  | Notes |
|------------- | ------------- | ------------- | -------------|
| **simulationId** | **String**| The simulation. | |
| **runId** | **String**| The run: a SimulationRun&#39;s runId, or an accepted start request&#39;s. | |

### Return type

[**org.vcell.api.dto.simulations.SimulationRun**](org.vcell.api.dto.simulations.SimulationRun.md)


### Authorization

[openId](../README.md#openId)

### HTTP request headers

- **Content-Type**: Not defined
- **Accept**: application/json, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
| **200** | The run. |  -  |
| **400** | Problem validation-failed: an id is not a number (errors[] code invalid-id). |  -  |
| **401** | Problem not-authenticated: a token was sent but is invalid or expired. |  -  |
| **403** | Problem forbidden: a token was sent for a login linked to more than one VCell account. (A login with no linked account reads as anonymous.) |  -  |
| **404** | Problem not-found: no such simulation or run, or not one the caller can read. |  -  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **429** | Problem too-many-requests: an anonymous caller (no token, or a login with no linked VCell account) is over its share of this server, per client address: a burst of requests, a rate a second or an hour, or a number of requests at once. The limits are this server&#39;s settings (per server instance; heavier requests cost more). The member &#39;reason&#39; says which: rate, hourly or concurrency. Wait Retry-After seconds and retry, or sign in, which removes these limits. |  * Retry-After - Seconds to wait before retrying. <br>  |
| **500** | Problem internal-error: unexpected server error. |  -  |
| **503** | Problem service-unavailable: this server&#39;s capacity for anonymous callers is full. Retry after Retry-After seconds, or sign in. |  * Retry-After - Seconds to wait before retrying. <br>  |

## getSimulationRunWithHttpInfo

> ApiResponse<org.vcell.api.dto.simulations.SimulationRun> getSimulationRun getSimulationRunWithHttpInfo(simulationId, runId)

Get a run of a simulation

Returns one run of the simulation: its state, aggregated over its jobs, and each job (one per point of the parameter scan) with its state, message, progress and times. stopRequested is true while a stop of the run is pending. A run&#39;s id is job 0&#39;s run, and every job reports it; each job&#39;s taskId is its own. Compute host and batch job id are filled only for the simulation&#39;s owner and administrators. Readable by whoever can read the simulation&#39;s results: its owner, administrators, members of a group a document linking it is shared with, and anyone, without signing in, when a document version linking it is public. A login with no linked VCell account is treated as anonymous. Anyone else gets 404 (not-found), as for a simulation that does not exist. A token that is sent but invalid or expired gets 401 (not-authenticated).

### Example

```java
// Import classes:
import org.vcell.restclient.ApiClient;
import org.vcell.restclient.ApiException;
import org.vcell.restclient.ApiResponse;
import org.vcell.restclient.Configuration;
import org.vcell.restclient.auth.*;
import org.vcell.restclient.models.*;
import org.vcell.restclient.api.SimulationsApi;

public class Example {
    public static void main(String[] args) {
        ApiClient defaultClient = Configuration.getDefaultApiClient();
        defaultClient.setBasePath("https://vcell.cam.uchc.edu");
        
        // Configure OAuth2 access token for authorization: openId
        OAuth openId = (OAuth) defaultClient.getAuthentication("openId");
        openId.setAccessToken("YOUR ACCESS TOKEN");

        SimulationsApi apiInstance = new SimulationsApi(defaultClient);
        String simulationId = "301234567"; // String | The simulation.
        String runId = "3"; // String | The run: a SimulationRun's runId, or an accepted start request's.
        try {
            ApiResponse<org.vcell.api.dto.simulations.SimulationRun> response = apiInstance.getSimulationRunWithHttpInfo(simulationId, runId);
            System.out.println("Status code: " + response.getStatusCode());
            System.out.println("Response headers: " + response.getHeaders());
            System.out.println("Response body: " + response.getData());
        } catch (ApiException e) {
            System.err.println("Exception when calling SimulationsApi#getSimulationRun");
            System.err.println("Status code: " + e.getCode());
            System.err.println("Response headers: " + e.getResponseHeaders());
            System.err.println("Reason: " + e.getResponseBody());
            e.printStackTrace();
        }
    }
}
```

### Parameters


| Name | Type | Description  | Notes |
|------------- | ------------- | ------------- | -------------|
| **simulationId** | **String**| The simulation. | |
| **runId** | **String**| The run: a SimulationRun&#39;s runId, or an accepted start request&#39;s. | |

### Return type

ApiResponse<[**org.vcell.api.dto.simulations.SimulationRun**](org.vcell.api.dto.simulations.SimulationRun.md)>


### Authorization

[openId](../README.md#openId)

### HTTP request headers

- **Content-Type**: Not defined
- **Accept**: application/json, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
| **200** | The run. |  -  |
| **400** | Problem validation-failed: an id is not a number (errors[] code invalid-id). |  -  |
| **401** | Problem not-authenticated: a token was sent but is invalid or expired. |  -  |
| **403** | Problem forbidden: a token was sent for a login linked to more than one VCell account. (A login with no linked account reads as anonymous.) |  -  |
| **404** | Problem not-found: no such simulation or run, or not one the caller can read. |  -  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **429** | Problem too-many-requests: an anonymous caller (no token, or a login with no linked VCell account) is over its share of this server, per client address: a burst of requests, a rate a second or an hour, or a number of requests at once. The limits are this server&#39;s settings (per server instance; heavier requests cost more). The member &#39;reason&#39; says which: rate, hourly or concurrency. Wait Retry-After seconds and retry, or sign in, which removes these limits. |  * Retry-After - Seconds to wait before retrying. <br>  |
| **500** | Problem internal-error: unexpected server error. |  -  |
| **503** | Problem service-unavailable: this server&#39;s capacity for anonymous callers is full. Retry after Retry-After seconds, or sign in. |  * Retry-After - Seconds to wait before retrying. <br>  |


## getSimulationRunRequest

> org.vcell.api.dto.simulations.SimulationRunRequest getSimulationRunRequest(simulationId, requestId)

Get a run request

Returns a start or stop request of the simulation and where it stands: &#39;pending&#39; until the scheduler carries it out (within a few seconds), then &#39;accepted&#39; (a start carries the run it created), &#39;rejected&#39; (with a problem: simulation-running, too-many-jobs, wrong-site, not-found or internal-error), or &#39;cancelled&#39; (a start that a stop overtook while it was pending). Decided requests are kept for at least 24 hours (removed within the hour after); then reading one is 404 (not-found). The simulation&#39;s owner and administrators may read it; another user who can read the simulation&#39;s results (through a public or group-shared document) gets 403 (forbidden), and a caller who cannot see it 404 (not-found). Requires a signed-in user with a linked VCell account: anonymous callers get 401 (not-authenticated), a login with no linked VCell account 403 (account-not-linked).

### Example

```java
// Import classes:
import org.vcell.restclient.ApiClient;
import org.vcell.restclient.ApiException;
import org.vcell.restclient.Configuration;
import org.vcell.restclient.auth.*;
import org.vcell.restclient.models.*;
import org.vcell.restclient.api.SimulationsApi;

public class Example {
    public static void main(String[] args) {
        ApiClient defaultClient = Configuration.getDefaultApiClient();
        defaultClient.setBasePath("https://vcell.cam.uchc.edu");
        
        // Configure OAuth2 access token for authorization: openId
        OAuth openId = (OAuth) defaultClient.getAuthentication("openId");
        openId.setAccessToken("YOUR ACCESS TOKEN");

        SimulationsApi apiInstance = new SimulationsApi(defaultClient);
        String simulationId = "301234567"; // String | The simulation.
        String requestId = "401234567"; // String | The request, from a start's answer.
        try {
            org.vcell.api.dto.simulations.SimulationRunRequest result = apiInstance.getSimulationRunRequest(simulationId, requestId);
            System.out.println(result);
        } catch (ApiException e) {
            System.err.println("Exception when calling SimulationsApi#getSimulationRunRequest");
            System.err.println("Status code: " + e.getCode());
            System.err.println("Reason: " + e.getResponseBody());
            System.err.println("Response headers: " + e.getResponseHeaders());
            e.printStackTrace();
        }
    }
}
```

### Parameters


| Name | Type | Description  | Notes |
|------------- | ------------- | ------------- | -------------|
| **simulationId** | **String**| The simulation. | |
| **requestId** | **String**| The request, from a start&#39;s answer. | |

### Return type

[**org.vcell.api.dto.simulations.SimulationRunRequest**](org.vcell.api.dto.simulations.SimulationRunRequest.md)


### Authorization

[openId](../README.md#openId)

### HTTP request headers

- **Content-Type**: Not defined
- **Accept**: application/json, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
| **200** | The request. |  -  |
| **400** | Problem validation-failed: an id is not a number (errors[] code invalid-id). |  -  |
| **401** | Problem not-authenticated: no valid sign-in. |  -  |
| **403** | Problem account-not-linked: the login has no linked VCell account; or forbidden: a user who can read the simulation&#39;s results but is neither its owner nor an administrator, or a login linked to more than one VCell account. |  -  |
| **404** | Problem not-found: no such request of this simulation, or not one the caller can see. |  -  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **500** | Problem internal-error: unexpected server error. |  -  |

## getSimulationRunRequestWithHttpInfo

> ApiResponse<org.vcell.api.dto.simulations.SimulationRunRequest> getSimulationRunRequest getSimulationRunRequestWithHttpInfo(simulationId, requestId)

Get a run request

Returns a start or stop request of the simulation and where it stands: &#39;pending&#39; until the scheduler carries it out (within a few seconds), then &#39;accepted&#39; (a start carries the run it created), &#39;rejected&#39; (with a problem: simulation-running, too-many-jobs, wrong-site, not-found or internal-error), or &#39;cancelled&#39; (a start that a stop overtook while it was pending). Decided requests are kept for at least 24 hours (removed within the hour after); then reading one is 404 (not-found). The simulation&#39;s owner and administrators may read it; another user who can read the simulation&#39;s results (through a public or group-shared document) gets 403 (forbidden), and a caller who cannot see it 404 (not-found). Requires a signed-in user with a linked VCell account: anonymous callers get 401 (not-authenticated), a login with no linked VCell account 403 (account-not-linked).

### Example

```java
// Import classes:
import org.vcell.restclient.ApiClient;
import org.vcell.restclient.ApiException;
import org.vcell.restclient.ApiResponse;
import org.vcell.restclient.Configuration;
import org.vcell.restclient.auth.*;
import org.vcell.restclient.models.*;
import org.vcell.restclient.api.SimulationsApi;

public class Example {
    public static void main(String[] args) {
        ApiClient defaultClient = Configuration.getDefaultApiClient();
        defaultClient.setBasePath("https://vcell.cam.uchc.edu");
        
        // Configure OAuth2 access token for authorization: openId
        OAuth openId = (OAuth) defaultClient.getAuthentication("openId");
        openId.setAccessToken("YOUR ACCESS TOKEN");

        SimulationsApi apiInstance = new SimulationsApi(defaultClient);
        String simulationId = "301234567"; // String | The simulation.
        String requestId = "401234567"; // String | The request, from a start's answer.
        try {
            ApiResponse<org.vcell.api.dto.simulations.SimulationRunRequest> response = apiInstance.getSimulationRunRequestWithHttpInfo(simulationId, requestId);
            System.out.println("Status code: " + response.getStatusCode());
            System.out.println("Response headers: " + response.getHeaders());
            System.out.println("Response body: " + response.getData());
        } catch (ApiException e) {
            System.err.println("Exception when calling SimulationsApi#getSimulationRunRequest");
            System.err.println("Status code: " + e.getCode());
            System.err.println("Response headers: " + e.getResponseHeaders());
            System.err.println("Reason: " + e.getResponseBody());
            e.printStackTrace();
        }
    }
}
```

### Parameters


| Name | Type | Description  | Notes |
|------------- | ------------- | ------------- | -------------|
| **simulationId** | **String**| The simulation. | |
| **requestId** | **String**| The request, from a start&#39;s answer. | |

### Return type

ApiResponse<[**org.vcell.api.dto.simulations.SimulationRunRequest**](org.vcell.api.dto.simulations.SimulationRunRequest.md)>


### Authorization

[openId](../README.md#openId)

### HTTP request headers

- **Content-Type**: Not defined
- **Accept**: application/json, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
| **200** | The request. |  -  |
| **400** | Problem validation-failed: an id is not a number (errors[] code invalid-id). |  -  |
| **401** | Problem not-authenticated: no valid sign-in. |  -  |
| **403** | Problem account-not-linked: the login has no linked VCell account; or forbidden: a user who can read the simulation&#39;s results but is neither its owner nor an administrator, or a login linked to more than one VCell account. |  -  |
| **404** | Problem not-found: no such request of this simulation, or not one the caller can see. |  -  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **500** | Problem internal-error: unexpected server error. |  -  |


## getSimulationRunStatus

> org.vcell.api.dto.simulations.SimulationRunStatus getSimulationRunStatus(simulationId)

Get a simulation&#39;s run status

Returns the state of the simulation&#39;s latest run, aggregated over its jobs, with that run (latestRun), or &#39;never-ran&#39; when it has none. latestRun.stopRequested is true while a stop of it is pending. A start that is still pending is not shown here (it has no run yet): after starting a run, read its request (getSimulationRunRequest) for the run&#39;s id and wait for that run, so an earlier run&#39;s &#39;completed&#39; is never taken for the new one&#39;s. Compute host and batch job id are filled only for the simulation&#39;s owner and administrators. Readable by whoever can read the simulation&#39;s results: its owner, administrators, members of a group a document linking it is shared with, and anyone, without signing in, when a document version linking it is public. A login with no linked VCell account is treated as anonymous. Anyone else gets 404 (not-found), as for a simulation that does not exist. A token that is sent but invalid or expired gets 401 (not-authenticated).

### Example

```java
// Import classes:
import org.vcell.restclient.ApiClient;
import org.vcell.restclient.ApiException;
import org.vcell.restclient.Configuration;
import org.vcell.restclient.auth.*;
import org.vcell.restclient.models.*;
import org.vcell.restclient.api.SimulationsApi;

public class Example {
    public static void main(String[] args) {
        ApiClient defaultClient = Configuration.getDefaultApiClient();
        defaultClient.setBasePath("https://vcell.cam.uchc.edu");
        
        // Configure OAuth2 access token for authorization: openId
        OAuth openId = (OAuth) defaultClient.getAuthentication("openId");
        openId.setAccessToken("YOUR ACCESS TOKEN");

        SimulationsApi apiInstance = new SimulationsApi(defaultClient);
        String simulationId = "301234567"; // String | The simulation.
        try {
            org.vcell.api.dto.simulations.SimulationRunStatus result = apiInstance.getSimulationRunStatus(simulationId);
            System.out.println(result);
        } catch (ApiException e) {
            System.err.println("Exception when calling SimulationsApi#getSimulationRunStatus");
            System.err.println("Status code: " + e.getCode());
            System.err.println("Reason: " + e.getResponseBody());
            System.err.println("Response headers: " + e.getResponseHeaders());
            e.printStackTrace();
        }
    }
}
```

### Parameters


| Name | Type | Description  | Notes |
|------------- | ------------- | ------------- | -------------|
| **simulationId** | **String**| The simulation. | |

### Return type

[**org.vcell.api.dto.simulations.SimulationRunStatus**](org.vcell.api.dto.simulations.SimulationRunStatus.md)


### Authorization

[openId](../README.md#openId)

### HTTP request headers

- **Content-Type**: Not defined
- **Accept**: application/json, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
| **200** | The simulation&#39;s run status. |  -  |
| **400** | Problem validation-failed: the simulation id is not a number (errors[] code invalid-id). |  -  |
| **401** | Problem not-authenticated: a token was sent but is invalid or expired. |  -  |
| **403** | Problem forbidden: a token was sent for a login linked to more than one VCell account. (A login with no linked account reads as anonymous.) |  -  |
| **404** | Problem not-found: no such simulation, or not one the caller can read. |  -  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **429** | Problem too-many-requests: an anonymous caller (no token, or a login with no linked VCell account) is over its share of this server, per client address: a burst of requests, a rate a second or an hour, or a number of requests at once. The limits are this server&#39;s settings (per server instance; heavier requests cost more). The member &#39;reason&#39; says which: rate, hourly or concurrency. Wait Retry-After seconds and retry, or sign in, which removes these limits. |  * Retry-After - Seconds to wait before retrying. <br>  |
| **500** | Problem internal-error: unexpected server error. |  -  |
| **503** | Problem service-unavailable: this server&#39;s capacity for anonymous callers is full. Retry after Retry-After seconds, or sign in. |  * Retry-After - Seconds to wait before retrying. <br>  |

## getSimulationRunStatusWithHttpInfo

> ApiResponse<org.vcell.api.dto.simulations.SimulationRunStatus> getSimulationRunStatus getSimulationRunStatusWithHttpInfo(simulationId)

Get a simulation&#39;s run status

Returns the state of the simulation&#39;s latest run, aggregated over its jobs, with that run (latestRun), or &#39;never-ran&#39; when it has none. latestRun.stopRequested is true while a stop of it is pending. A start that is still pending is not shown here (it has no run yet): after starting a run, read its request (getSimulationRunRequest) for the run&#39;s id and wait for that run, so an earlier run&#39;s &#39;completed&#39; is never taken for the new one&#39;s. Compute host and batch job id are filled only for the simulation&#39;s owner and administrators. Readable by whoever can read the simulation&#39;s results: its owner, administrators, members of a group a document linking it is shared with, and anyone, without signing in, when a document version linking it is public. A login with no linked VCell account is treated as anonymous. Anyone else gets 404 (not-found), as for a simulation that does not exist. A token that is sent but invalid or expired gets 401 (not-authenticated).

### Example

```java
// Import classes:
import org.vcell.restclient.ApiClient;
import org.vcell.restclient.ApiException;
import org.vcell.restclient.ApiResponse;
import org.vcell.restclient.Configuration;
import org.vcell.restclient.auth.*;
import org.vcell.restclient.models.*;
import org.vcell.restclient.api.SimulationsApi;

public class Example {
    public static void main(String[] args) {
        ApiClient defaultClient = Configuration.getDefaultApiClient();
        defaultClient.setBasePath("https://vcell.cam.uchc.edu");
        
        // Configure OAuth2 access token for authorization: openId
        OAuth openId = (OAuth) defaultClient.getAuthentication("openId");
        openId.setAccessToken("YOUR ACCESS TOKEN");

        SimulationsApi apiInstance = new SimulationsApi(defaultClient);
        String simulationId = "301234567"; // String | The simulation.
        try {
            ApiResponse<org.vcell.api.dto.simulations.SimulationRunStatus> response = apiInstance.getSimulationRunStatusWithHttpInfo(simulationId);
            System.out.println("Status code: " + response.getStatusCode());
            System.out.println("Response headers: " + response.getHeaders());
            System.out.println("Response body: " + response.getData());
        } catch (ApiException e) {
            System.err.println("Exception when calling SimulationsApi#getSimulationRunStatus");
            System.err.println("Status code: " + e.getCode());
            System.err.println("Response headers: " + e.getResponseHeaders());
            System.err.println("Reason: " + e.getResponseBody());
            e.printStackTrace();
        }
    }
}
```

### Parameters


| Name | Type | Description  | Notes |
|------------- | ------------- | ------------- | -------------|
| **simulationId** | **String**| The simulation. | |

### Return type

ApiResponse<[**org.vcell.api.dto.simulations.SimulationRunStatus**](org.vcell.api.dto.simulations.SimulationRunStatus.md)>


### Authorization

[openId](../README.md#openId)

### HTTP request headers

- **Content-Type**: Not defined
- **Accept**: application/json, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
| **200** | The simulation&#39;s run status. |  -  |
| **400** | Problem validation-failed: the simulation id is not a number (errors[] code invalid-id). |  -  |
| **401** | Problem not-authenticated: a token was sent but is invalid or expired. |  -  |
| **403** | Problem forbidden: a token was sent for a login linked to more than one VCell account. (A login with no linked account reads as anonymous.) |  -  |
| **404** | Problem not-found: no such simulation, or not one the caller can read. |  -  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **429** | Problem too-many-requests: an anonymous caller (no token, or a login with no linked VCell account) is over its share of this server, per client address: a burst of requests, a rate a second or an hour, or a number of requests at once. The limits are this server&#39;s settings (per server instance; heavier requests cost more). The member &#39;reason&#39; says which: rate, hourly or concurrency. Wait Retry-After seconds and retry, or sign in, which removes these limits. |  * Retry-After - Seconds to wait before retrying. <br>  |
| **500** | Problem internal-error: unexpected server error. |  -  |
| **503** | Problem service-unavailable: this server&#39;s capacity for anonymous callers is full. Retry after Retry-After seconds, or sign in. |  * Retry-After - Seconds to wait before retrying. <br>  |


## listBioModelSimulationRunStatuses

> org.vcell.api.dto.simulations.SimulationRunStatuses listBioModelSimulationRunStatuses(bioModelId)

List the run status of a BioModel&#39;s simulations

Returns the run status of every simulation this BioModel version links, one entry per simulation, in the shape getSimulationRunStatus returns for one (the latest run, or &#39;never-ran&#39;); an empty list when it links none. Compute host and batch job id are filled only for a simulation&#39;s owner and administrators. Readable by whoever can read the BioModel version: its owner, administrators, members of the group it is shared with, and anyone, without signing in, when it is public. A login with no linked VCell account is treated as anonymous. Anyone else gets 404 (not-found), as for a BioModel that does not exist. A token that is sent but invalid or expired gets 401 (not-authenticated).

### Example

```java
// Import classes:
import org.vcell.restclient.ApiClient;
import org.vcell.restclient.ApiException;
import org.vcell.restclient.Configuration;
import org.vcell.restclient.auth.*;
import org.vcell.restclient.models.*;
import org.vcell.restclient.api.SimulationsApi;

public class Example {
    public static void main(String[] args) {
        ApiClient defaultClient = Configuration.getDefaultApiClient();
        defaultClient.setBasePath("https://vcell.cam.uchc.edu");
        
        // Configure OAuth2 access token for authorization: openId
        OAuth openId = (OAuth) defaultClient.getAuthentication("openId");
        openId.setAccessToken("YOUR ACCESS TOKEN");

        SimulationsApi apiInstance = new SimulationsApi(defaultClient);
        String bioModelId = "201234567"; // String | The BioModel version.
        try {
            org.vcell.api.dto.simulations.SimulationRunStatuses result = apiInstance.listBioModelSimulationRunStatuses(bioModelId);
            System.out.println(result);
        } catch (ApiException e) {
            System.err.println("Exception when calling SimulationsApi#listBioModelSimulationRunStatuses");
            System.err.println("Status code: " + e.getCode());
            System.err.println("Reason: " + e.getResponseBody());
            System.err.println("Response headers: " + e.getResponseHeaders());
            e.printStackTrace();
        }
    }
}
```

### Parameters


| Name | Type | Description  | Notes |
|------------- | ------------- | ------------- | -------------|
| **bioModelId** | **String**| The BioModel version. | |

### Return type

[**org.vcell.api.dto.simulations.SimulationRunStatuses**](org.vcell.api.dto.simulations.SimulationRunStatuses.md)


### Authorization

[openId](../README.md#openId)

### HTTP request headers

- **Content-Type**: Not defined
- **Accept**: application/json, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
| **200** | The run status of each simulation the BioModel version links. |  -  |
| **400** | Problem validation-failed: the BioModel id is not a number (errors[] code invalid-id). |  -  |
| **401** | Problem not-authenticated: a token was sent but is invalid or expired. |  -  |
| **403** | Problem forbidden: a token was sent for a login linked to more than one VCell account. (A login with no linked account reads as anonymous.) |  -  |
| **404** | Problem not-found: no such BioModel, or not one the caller can read. |  -  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **429** | Problem too-many-requests: an anonymous caller (no token, or a login with no linked VCell account) is over its share of this server, per client address: a burst of requests, a rate a second or an hour, or a number of requests at once. The limits are this server&#39;s settings (per server instance; heavier requests cost more). The member &#39;reason&#39; says which: rate, hourly or concurrency. Wait Retry-After seconds and retry, or sign in, which removes these limits. |  * Retry-After - Seconds to wait before retrying. <br>  |
| **500** | Problem internal-error: unexpected server error. |  -  |
| **503** | Problem service-unavailable: this server&#39;s capacity for anonymous callers is full. Retry after Retry-After seconds, or sign in. |  * Retry-After - Seconds to wait before retrying. <br>  |

## listBioModelSimulationRunStatusesWithHttpInfo

> ApiResponse<org.vcell.api.dto.simulations.SimulationRunStatuses> listBioModelSimulationRunStatuses listBioModelSimulationRunStatusesWithHttpInfo(bioModelId)

List the run status of a BioModel&#39;s simulations

Returns the run status of every simulation this BioModel version links, one entry per simulation, in the shape getSimulationRunStatus returns for one (the latest run, or &#39;never-ran&#39;); an empty list when it links none. Compute host and batch job id are filled only for a simulation&#39;s owner and administrators. Readable by whoever can read the BioModel version: its owner, administrators, members of the group it is shared with, and anyone, without signing in, when it is public. A login with no linked VCell account is treated as anonymous. Anyone else gets 404 (not-found), as for a BioModel that does not exist. A token that is sent but invalid or expired gets 401 (not-authenticated).

### Example

```java
// Import classes:
import org.vcell.restclient.ApiClient;
import org.vcell.restclient.ApiException;
import org.vcell.restclient.ApiResponse;
import org.vcell.restclient.Configuration;
import org.vcell.restclient.auth.*;
import org.vcell.restclient.models.*;
import org.vcell.restclient.api.SimulationsApi;

public class Example {
    public static void main(String[] args) {
        ApiClient defaultClient = Configuration.getDefaultApiClient();
        defaultClient.setBasePath("https://vcell.cam.uchc.edu");
        
        // Configure OAuth2 access token for authorization: openId
        OAuth openId = (OAuth) defaultClient.getAuthentication("openId");
        openId.setAccessToken("YOUR ACCESS TOKEN");

        SimulationsApi apiInstance = new SimulationsApi(defaultClient);
        String bioModelId = "201234567"; // String | The BioModel version.
        try {
            ApiResponse<org.vcell.api.dto.simulations.SimulationRunStatuses> response = apiInstance.listBioModelSimulationRunStatusesWithHttpInfo(bioModelId);
            System.out.println("Status code: " + response.getStatusCode());
            System.out.println("Response headers: " + response.getHeaders());
            System.out.println("Response body: " + response.getData());
        } catch (ApiException e) {
            System.err.println("Exception when calling SimulationsApi#listBioModelSimulationRunStatuses");
            System.err.println("Status code: " + e.getCode());
            System.err.println("Response headers: " + e.getResponseHeaders());
            System.err.println("Reason: " + e.getResponseBody());
            e.printStackTrace();
        }
    }
}
```

### Parameters


| Name | Type | Description  | Notes |
|------------- | ------------- | ------------- | -------------|
| **bioModelId** | **String**| The BioModel version. | |

### Return type

ApiResponse<[**org.vcell.api.dto.simulations.SimulationRunStatuses**](org.vcell.api.dto.simulations.SimulationRunStatuses.md)>


### Authorization

[openId](../README.md#openId)

### HTTP request headers

- **Content-Type**: Not defined
- **Accept**: application/json, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
| **200** | The run status of each simulation the BioModel version links. |  -  |
| **400** | Problem validation-failed: the BioModel id is not a number (errors[] code invalid-id). |  -  |
| **401** | Problem not-authenticated: a token was sent but is invalid or expired. |  -  |
| **403** | Problem forbidden: a token was sent for a login linked to more than one VCell account. (A login with no linked account reads as anonymous.) |  -  |
| **404** | Problem not-found: no such BioModel, or not one the caller can read. |  -  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **429** | Problem too-many-requests: an anonymous caller (no token, or a login with no linked VCell account) is over its share of this server, per client address: a burst of requests, a rate a second or an hour, or a number of requests at once. The limits are this server&#39;s settings (per server instance; heavier requests cost more). The member &#39;reason&#39; says which: rate, hourly or concurrency. Wait Retry-After seconds and retry, or sign in, which removes these limits. |  * Retry-After - Seconds to wait before retrying. <br>  |
| **500** | Problem internal-error: unexpected server error. |  -  |
| **503** | Problem service-unavailable: this server&#39;s capacity for anonymous callers is full. Retry after Retry-After seconds, or sign in. |  * Retry-After - Seconds to wait before retrying. <br>  |


## listMathModelSimulationRunStatuses

> org.vcell.api.dto.simulations.SimulationRunStatuses listMathModelSimulationRunStatuses(mathModelId)

List the run status of a MathModel&#39;s simulations

Returns the run status of every simulation this MathModel version links, one entry per simulation, in the shape getSimulationRunStatus returns for one (the latest run, or &#39;never-ran&#39;); an empty list when it links none. Compute host and batch job id are filled only for a simulation&#39;s owner and administrators. Readable by whoever can read the MathModel version: its owner, administrators, members of the group it is shared with, and anyone, without signing in, when it is public. A login with no linked VCell account is treated as anonymous. Anyone else gets 404 (not-found), as for a MathModel that does not exist. A token that is sent but invalid or expired gets 401 (not-authenticated).

### Example

```java
// Import classes:
import org.vcell.restclient.ApiClient;
import org.vcell.restclient.ApiException;
import org.vcell.restclient.Configuration;
import org.vcell.restclient.auth.*;
import org.vcell.restclient.models.*;
import org.vcell.restclient.api.SimulationsApi;

public class Example {
    public static void main(String[] args) {
        ApiClient defaultClient = Configuration.getDefaultApiClient();
        defaultClient.setBasePath("https://vcell.cam.uchc.edu");
        
        // Configure OAuth2 access token for authorization: openId
        OAuth openId = (OAuth) defaultClient.getAuthentication("openId");
        openId.setAccessToken("YOUR ACCESS TOKEN");

        SimulationsApi apiInstance = new SimulationsApi(defaultClient);
        String mathModelId = "211234567"; // String | The MathModel version.
        try {
            org.vcell.api.dto.simulations.SimulationRunStatuses result = apiInstance.listMathModelSimulationRunStatuses(mathModelId);
            System.out.println(result);
        } catch (ApiException e) {
            System.err.println("Exception when calling SimulationsApi#listMathModelSimulationRunStatuses");
            System.err.println("Status code: " + e.getCode());
            System.err.println("Reason: " + e.getResponseBody());
            System.err.println("Response headers: " + e.getResponseHeaders());
            e.printStackTrace();
        }
    }
}
```

### Parameters


| Name | Type | Description  | Notes |
|------------- | ------------- | ------------- | -------------|
| **mathModelId** | **String**| The MathModel version. | |

### Return type

[**org.vcell.api.dto.simulations.SimulationRunStatuses**](org.vcell.api.dto.simulations.SimulationRunStatuses.md)


### Authorization

[openId](../README.md#openId)

### HTTP request headers

- **Content-Type**: Not defined
- **Accept**: application/json, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
| **200** | The run status of each simulation the MathModel version links. |  -  |
| **400** | Problem validation-failed: the MathModel id is not a number (errors[] code invalid-id). |  -  |
| **401** | Problem not-authenticated: a token was sent but is invalid or expired. |  -  |
| **403** | Problem forbidden: a token was sent for a login linked to more than one VCell account. (A login with no linked account reads as anonymous.) |  -  |
| **404** | Problem not-found: no such MathModel, or not one the caller can read. |  -  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **429** | Problem too-many-requests: an anonymous caller (no token, or a login with no linked VCell account) is over its share of this server, per client address: a burst of requests, a rate a second or an hour, or a number of requests at once. The limits are this server&#39;s settings (per server instance; heavier requests cost more). The member &#39;reason&#39; says which: rate, hourly or concurrency. Wait Retry-After seconds and retry, or sign in, which removes these limits. |  * Retry-After - Seconds to wait before retrying. <br>  |
| **500** | Problem internal-error: unexpected server error. |  -  |
| **503** | Problem service-unavailable: this server&#39;s capacity for anonymous callers is full. Retry after Retry-After seconds, or sign in. |  * Retry-After - Seconds to wait before retrying. <br>  |

## listMathModelSimulationRunStatusesWithHttpInfo

> ApiResponse<org.vcell.api.dto.simulations.SimulationRunStatuses> listMathModelSimulationRunStatuses listMathModelSimulationRunStatusesWithHttpInfo(mathModelId)

List the run status of a MathModel&#39;s simulations

Returns the run status of every simulation this MathModel version links, one entry per simulation, in the shape getSimulationRunStatus returns for one (the latest run, or &#39;never-ran&#39;); an empty list when it links none. Compute host and batch job id are filled only for a simulation&#39;s owner and administrators. Readable by whoever can read the MathModel version: its owner, administrators, members of the group it is shared with, and anyone, without signing in, when it is public. A login with no linked VCell account is treated as anonymous. Anyone else gets 404 (not-found), as for a MathModel that does not exist. A token that is sent but invalid or expired gets 401 (not-authenticated).

### Example

```java
// Import classes:
import org.vcell.restclient.ApiClient;
import org.vcell.restclient.ApiException;
import org.vcell.restclient.ApiResponse;
import org.vcell.restclient.Configuration;
import org.vcell.restclient.auth.*;
import org.vcell.restclient.models.*;
import org.vcell.restclient.api.SimulationsApi;

public class Example {
    public static void main(String[] args) {
        ApiClient defaultClient = Configuration.getDefaultApiClient();
        defaultClient.setBasePath("https://vcell.cam.uchc.edu");
        
        // Configure OAuth2 access token for authorization: openId
        OAuth openId = (OAuth) defaultClient.getAuthentication("openId");
        openId.setAccessToken("YOUR ACCESS TOKEN");

        SimulationsApi apiInstance = new SimulationsApi(defaultClient);
        String mathModelId = "211234567"; // String | The MathModel version.
        try {
            ApiResponse<org.vcell.api.dto.simulations.SimulationRunStatuses> response = apiInstance.listMathModelSimulationRunStatusesWithHttpInfo(mathModelId);
            System.out.println("Status code: " + response.getStatusCode());
            System.out.println("Response headers: " + response.getHeaders());
            System.out.println("Response body: " + response.getData());
        } catch (ApiException e) {
            System.err.println("Exception when calling SimulationsApi#listMathModelSimulationRunStatuses");
            System.err.println("Status code: " + e.getCode());
            System.err.println("Response headers: " + e.getResponseHeaders());
            System.err.println("Reason: " + e.getResponseBody());
            e.printStackTrace();
        }
    }
}
```

### Parameters


| Name | Type | Description  | Notes |
|------------- | ------------- | ------------- | -------------|
| **mathModelId** | **String**| The MathModel version. | |

### Return type

ApiResponse<[**org.vcell.api.dto.simulations.SimulationRunStatuses**](org.vcell.api.dto.simulations.SimulationRunStatuses.md)>


### Authorization

[openId](../README.md#openId)

### HTTP request headers

- **Content-Type**: Not defined
- **Accept**: application/json, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
| **200** | The run status of each simulation the MathModel version links. |  -  |
| **400** | Problem validation-failed: the MathModel id is not a number (errors[] code invalid-id). |  -  |
| **401** | Problem not-authenticated: a token was sent but is invalid or expired. |  -  |
| **403** | Problem forbidden: a token was sent for a login linked to more than one VCell account. (A login with no linked account reads as anonymous.) |  -  |
| **404** | Problem not-found: no such MathModel, or not one the caller can read. |  -  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **429** | Problem too-many-requests: an anonymous caller (no token, or a login with no linked VCell account) is over its share of this server, per client address: a burst of requests, a rate a second or an hour, or a number of requests at once. The limits are this server&#39;s settings (per server instance; heavier requests cost more). The member &#39;reason&#39; says which: rate, hourly or concurrency. Wait Retry-After seconds and retry, or sign in, which removes these limits. |  * Retry-After - Seconds to wait before retrying. <br>  |
| **500** | Problem internal-error: unexpected server error. |  -  |
| **503** | Problem service-unavailable: this server&#39;s capacity for anonymous callers is full. Retry after Retry-After seconds, or sign in. |  * Retry-After - Seconds to wait before retrying. <br>  |


## listMySimulationJobs

> org.vcell.api.dto.simulations.SimulationJobPage listMySimulationJobs(cursor, hasData, limit, simulationId, state, submittedFrom, submittedTo)

List your simulation jobs

Returns the signed-in user&#39;s simulation jobs: one item per job (one point of a parameter scan of one run), with its simulation and the latest document that links it. Newest first, by submit date and then by job; a page holds at most &#39;limit&#39; jobs (default 100, at most 500). To read the next page, pass the response&#39;s nextCursor as &#39;cursor&#39; with the same filters; nextCursor is null on the last page. A page can hold fewer jobs than &#39;limit&#39;, even none, while nextCursor is not null (a stored job this server cannot read is left out), so page until nextCursor is null. Paging is by position, not by offset, so jobs that change state while you page are neither skipped nor repeated. Filters are combined with AND; a filter that matches nothing gives an empty page, not an error. Requires a signed-in user with a linked VCell account, and returns only jobs of simulations that user owns; there is no way to name another user. Anonymous callers get 401 (not-authenticated); a login with no linked VCell account gets 403 (account-not-linked).

### Example

```java
// Import classes:
import org.vcell.restclient.ApiClient;
import org.vcell.restclient.ApiException;
import org.vcell.restclient.Configuration;
import org.vcell.restclient.auth.*;
import org.vcell.restclient.models.*;
import org.vcell.restclient.api.SimulationsApi;

public class Example {
    public static void main(String[] args) {
        ApiClient defaultClient = Configuration.getDefaultApiClient();
        defaultClient.setBasePath("https://vcell.cam.uchc.edu");
        
        // Configure OAuth2 access token for authorization: openId
        OAuth openId = (OAuth) defaultClient.getAuthentication("openId");
        openId.setAccessToken("YOUR ACCESS TOKEN");

        SimulationsApi apiInstance = new SimulationsApi(defaultClient);
        String cursor = "cursor_example"; // String | Where the page starts: the nextCursor of the previous page, exactly as received, with the same filters. Omit for the first page. A short or empty page does not mean the list has ended; a null nextCursor does.
        Boolean hasData = true; // Boolean | Only jobs that have (true) or have not (false) written results that can be read.
        Integer limit = 100; // Integer | The most jobs on one page, from 1 to 500. A page can hold fewer, even none, and still have a nextCursor: page until nextCursor is null.
        String simulationId = "simulationId_example"; // String | Only jobs of this simulation.
        List<org.vcell.api.dto.simulations.JobState> state = Arrays.asList(); // List<org.vcell.api.dto.simulations.JobState> | Only jobs in one of these states; repeat the parameter for several (state=running&state=queued). Default: all states.
        OffsetDateTime submittedFrom = OffsetDateTime.now(); // OffsetDateTime | Only jobs submitted at or after this time (RFC 3339, with an offset, in the years 1970 to 9999). Submit times are kept in whole seconds.
        OffsetDateTime submittedTo = OffsetDateTime.now(); // OffsetDateTime | Only jobs submitted at or before this time (RFC 3339, with an offset, in the years 1970 to 9999).
        try {
            org.vcell.api.dto.simulations.SimulationJobPage result = apiInstance.listMySimulationJobs(cursor, hasData, limit, simulationId, state, submittedFrom, submittedTo);
            System.out.println(result);
        } catch (ApiException e) {
            System.err.println("Exception when calling SimulationsApi#listMySimulationJobs");
            System.err.println("Status code: " + e.getCode());
            System.err.println("Reason: " + e.getResponseBody());
            System.err.println("Response headers: " + e.getResponseHeaders());
            e.printStackTrace();
        }
    }
}
```

### Parameters


| Name | Type | Description  | Notes |
|------------- | ------------- | ------------- | -------------|
| **cursor** | **String**| Where the page starts: the nextCursor of the previous page, exactly as received, with the same filters. Omit for the first page. A short or empty page does not mean the list has ended; a null nextCursor does. | [optional] |
| **hasData** | **Boolean**| Only jobs that have (true) or have not (false) written results that can be read. | [optional] |
| **limit** | **Integer**| The most jobs on one page, from 1 to 500. A page can hold fewer, even none, and still have a nextCursor: page until nextCursor is null. | [optional] [default to 100] |
| **simulationId** | **String**| Only jobs of this simulation. | [optional] |
| **state** | [**List&lt;org.vcell.api.dto.simulations.JobState&gt;**](org.vcell.api.dto.simulations.JobState.md)| Only jobs in one of these states; repeat the parameter for several (state&#x3D;running&amp;state&#x3D;queued). Default: all states. | [optional] |
| **submittedFrom** | **OffsetDateTime**| Only jobs submitted at or after this time (RFC 3339, with an offset, in the years 1970 to 9999). Submit times are kept in whole seconds. | [optional] |
| **submittedTo** | **OffsetDateTime**| Only jobs submitted at or before this time (RFC 3339, with an offset, in the years 1970 to 9999). | [optional] |

### Return type

[**org.vcell.api.dto.simulations.SimulationJobPage**](org.vcell.api.dto.simulations.SimulationJobPage.md)


### Authorization

[openId](../README.md#openId)

### HTTP request headers

- **Content-Type**: Not defined
- **Accept**: application/json, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
| **200** | One page of the user&#39;s jobs, newest first. |  -  |
| **400** | Problem validation-failed, with errors[] naming each invalid parameter: invalid-value (state, a date, an id, hasData, an empty site or computeHost), out-of-range (limit, or a date outside the years 1970 to 9999), too-long (site or computeHost over 100 characters) or invalid-cursor (cursor: not a cursor this endpoint issued for these filters). |  -  |
| **401** | Problem not-authenticated: no valid sign-in. |  -  |
| **403** | Problem account-not-linked: the login has no linked VCell account; or forbidden: the login is linked to more than one VCell account. |  -  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **500** | Problem internal-error: unexpected server error. |  -  |

## listMySimulationJobsWithHttpInfo

> ApiResponse<org.vcell.api.dto.simulations.SimulationJobPage> listMySimulationJobs listMySimulationJobsWithHttpInfo(cursor, hasData, limit, simulationId, state, submittedFrom, submittedTo)

List your simulation jobs

Returns the signed-in user&#39;s simulation jobs: one item per job (one point of a parameter scan of one run), with its simulation and the latest document that links it. Newest first, by submit date and then by job; a page holds at most &#39;limit&#39; jobs (default 100, at most 500). To read the next page, pass the response&#39;s nextCursor as &#39;cursor&#39; with the same filters; nextCursor is null on the last page. A page can hold fewer jobs than &#39;limit&#39;, even none, while nextCursor is not null (a stored job this server cannot read is left out), so page until nextCursor is null. Paging is by position, not by offset, so jobs that change state while you page are neither skipped nor repeated. Filters are combined with AND; a filter that matches nothing gives an empty page, not an error. Requires a signed-in user with a linked VCell account, and returns only jobs of simulations that user owns; there is no way to name another user. Anonymous callers get 401 (not-authenticated); a login with no linked VCell account gets 403 (account-not-linked).

### Example

```java
// Import classes:
import org.vcell.restclient.ApiClient;
import org.vcell.restclient.ApiException;
import org.vcell.restclient.ApiResponse;
import org.vcell.restclient.Configuration;
import org.vcell.restclient.auth.*;
import org.vcell.restclient.models.*;
import org.vcell.restclient.api.SimulationsApi;

public class Example {
    public static void main(String[] args) {
        ApiClient defaultClient = Configuration.getDefaultApiClient();
        defaultClient.setBasePath("https://vcell.cam.uchc.edu");
        
        // Configure OAuth2 access token for authorization: openId
        OAuth openId = (OAuth) defaultClient.getAuthentication("openId");
        openId.setAccessToken("YOUR ACCESS TOKEN");

        SimulationsApi apiInstance = new SimulationsApi(defaultClient);
        String cursor = "cursor_example"; // String | Where the page starts: the nextCursor of the previous page, exactly as received, with the same filters. Omit for the first page. A short or empty page does not mean the list has ended; a null nextCursor does.
        Boolean hasData = true; // Boolean | Only jobs that have (true) or have not (false) written results that can be read.
        Integer limit = 100; // Integer | The most jobs on one page, from 1 to 500. A page can hold fewer, even none, and still have a nextCursor: page until nextCursor is null.
        String simulationId = "simulationId_example"; // String | Only jobs of this simulation.
        List<org.vcell.api.dto.simulations.JobState> state = Arrays.asList(); // List<org.vcell.api.dto.simulations.JobState> | Only jobs in one of these states; repeat the parameter for several (state=running&state=queued). Default: all states.
        OffsetDateTime submittedFrom = OffsetDateTime.now(); // OffsetDateTime | Only jobs submitted at or after this time (RFC 3339, with an offset, in the years 1970 to 9999). Submit times are kept in whole seconds.
        OffsetDateTime submittedTo = OffsetDateTime.now(); // OffsetDateTime | Only jobs submitted at or before this time (RFC 3339, with an offset, in the years 1970 to 9999).
        try {
            ApiResponse<org.vcell.api.dto.simulations.SimulationJobPage> response = apiInstance.listMySimulationJobsWithHttpInfo(cursor, hasData, limit, simulationId, state, submittedFrom, submittedTo);
            System.out.println("Status code: " + response.getStatusCode());
            System.out.println("Response headers: " + response.getHeaders());
            System.out.println("Response body: " + response.getData());
        } catch (ApiException e) {
            System.err.println("Exception when calling SimulationsApi#listMySimulationJobs");
            System.err.println("Status code: " + e.getCode());
            System.err.println("Response headers: " + e.getResponseHeaders());
            System.err.println("Reason: " + e.getResponseBody());
            e.printStackTrace();
        }
    }
}
```

### Parameters


| Name | Type | Description  | Notes |
|------------- | ------------- | ------------- | -------------|
| **cursor** | **String**| Where the page starts: the nextCursor of the previous page, exactly as received, with the same filters. Omit for the first page. A short or empty page does not mean the list has ended; a null nextCursor does. | [optional] |
| **hasData** | **Boolean**| Only jobs that have (true) or have not (false) written results that can be read. | [optional] |
| **limit** | **Integer**| The most jobs on one page, from 1 to 500. A page can hold fewer, even none, and still have a nextCursor: page until nextCursor is null. | [optional] [default to 100] |
| **simulationId** | **String**| Only jobs of this simulation. | [optional] |
| **state** | [**List&lt;org.vcell.api.dto.simulations.JobState&gt;**](org.vcell.api.dto.simulations.JobState.md)| Only jobs in one of these states; repeat the parameter for several (state&#x3D;running&amp;state&#x3D;queued). Default: all states. | [optional] |
| **submittedFrom** | **OffsetDateTime**| Only jobs submitted at or after this time (RFC 3339, with an offset, in the years 1970 to 9999). Submit times are kept in whole seconds. | [optional] |
| **submittedTo** | **OffsetDateTime**| Only jobs submitted at or before this time (RFC 3339, with an offset, in the years 1970 to 9999). | [optional] |

### Return type

ApiResponse<[**org.vcell.api.dto.simulations.SimulationJobPage**](org.vcell.api.dto.simulations.SimulationJobPage.md)>


### Authorization

[openId](../README.md#openId)

### HTTP request headers

- **Content-Type**: Not defined
- **Accept**: application/json, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
| **200** | One page of the user&#39;s jobs, newest first. |  -  |
| **400** | Problem validation-failed, with errors[] naming each invalid parameter: invalid-value (state, a date, an id, hasData, an empty site or computeHost), out-of-range (limit, or a date outside the years 1970 to 9999), too-long (site or computeHost over 100 characters) or invalid-cursor (cursor: not a cursor this endpoint issued for these filters). |  -  |
| **401** | Problem not-authenticated: no valid sign-in. |  -  |
| **403** | Problem account-not-linked: the login has no linked VCell account; or forbidden: the login is linked to more than one VCell account. |  -  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **500** | Problem internal-error: unexpected server error. |  -  |


## startSimulationRun

> org.vcell.api.dto.simulations.SimulationRunRequest startSimulationRun(simulationId)

Start a run of a simulation

Asks the server to start a new run of the simulation: one job per point of its parameter scan, counted by the server from the stored simulation. The scheduler carries the request out within a few seconds; the answer is the pending request, and the Location header names it. Read it (getSimulationRunRequest) until it is &#39;accepted&#39; (with the new run&#39;s runId), &#39;rejected&#39; (with a problem saying why) or &#39;cancelled&#39; (a stop overtook it). Refused at once with 409 simulation-running while the latest run its status shows is active or a start of it is already pending (for a simulation whose runs are another&#39;s, dataSimulationId in its status: also while a start is pending on that one; the start is still recorded on the simulation named), and with 409 too-many-jobs when its scan has more jobs than a non-administrator may run. Do not repeat a start after a lost response: read the simulation&#39;s requests and runs instead. Only the simulation&#39;s owner may start it; an administrator who is not the owner, or another user who can read the simulation&#39;s results (through a public or group-shared document), gets 403 (forbidden), and a caller who cannot see it 404 (not-found). Requires a signed-in user with a linked VCell account: anonymous callers get 401 (not-authenticated), a login with no linked VCell account 403 (account-not-linked).

### Example

```java
// Import classes:
import org.vcell.restclient.ApiClient;
import org.vcell.restclient.ApiException;
import org.vcell.restclient.Configuration;
import org.vcell.restclient.auth.*;
import org.vcell.restclient.models.*;
import org.vcell.restclient.api.SimulationsApi;

public class Example {
    public static void main(String[] args) {
        ApiClient defaultClient = Configuration.getDefaultApiClient();
        defaultClient.setBasePath("https://vcell.cam.uchc.edu");
        
        // Configure OAuth2 access token for authorization: openId
        OAuth openId = (OAuth) defaultClient.getAuthentication("openId");
        openId.setAccessToken("YOUR ACCESS TOKEN");

        SimulationsApi apiInstance = new SimulationsApi(defaultClient);
        String simulationId = "301234567"; // String | The simulation.
        try {
            org.vcell.api.dto.simulations.SimulationRunRequest result = apiInstance.startSimulationRun(simulationId);
            System.out.println(result);
        } catch (ApiException e) {
            System.err.println("Exception when calling SimulationsApi#startSimulationRun");
            System.err.println("Status code: " + e.getCode());
            System.err.println("Reason: " + e.getResponseBody());
            System.err.println("Response headers: " + e.getResponseHeaders());
            e.printStackTrace();
        }
    }
}
```

### Parameters


| Name | Type | Description  | Notes |
|------------- | ------------- | ------------- | -------------|
| **simulationId** | **String**| The simulation. | |

### Return type

[**org.vcell.api.dto.simulations.SimulationRunRequest**](org.vcell.api.dto.simulations.SimulationRunRequest.md)


### Authorization

[openId](../README.md#openId)

### HTTP request headers

- **Content-Type**: Not defined
- **Accept**: application/json, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
| **202** | The start request, pending. |  * Location - The request&#39;s path, to read it until it is decided. <br>  |
| **400** | Problem validation-failed: the simulation id is not a number (errors[] code invalid-id). |  -  |
| **401** | Problem not-authenticated: no valid sign-in. |  -  |
| **403** | Problem account-not-linked: the login has no linked VCell account; or forbidden: an administrator who is not the owner, or another user who can read the simulation&#39;s results, or a login linked to more than one VCell account. |  -  |
| **404** | Problem not-found: no such simulation, or not one the caller can see. |  -  |
| **409** | Problem simulation-running (the simulation&#39;s latest run, or the run its status shows, is active, or a start is pending) or too-many-jobs (the scan is over the per-scan limit). |  -  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **500** | Problem internal-error: unexpected server error. |  -  |

## startSimulationRunWithHttpInfo

> ApiResponse<org.vcell.api.dto.simulations.SimulationRunRequest> startSimulationRun startSimulationRunWithHttpInfo(simulationId)

Start a run of a simulation

Asks the server to start a new run of the simulation: one job per point of its parameter scan, counted by the server from the stored simulation. The scheduler carries the request out within a few seconds; the answer is the pending request, and the Location header names it. Read it (getSimulationRunRequest) until it is &#39;accepted&#39; (with the new run&#39;s runId), &#39;rejected&#39; (with a problem saying why) or &#39;cancelled&#39; (a stop overtook it). Refused at once with 409 simulation-running while the latest run its status shows is active or a start of it is already pending (for a simulation whose runs are another&#39;s, dataSimulationId in its status: also while a start is pending on that one; the start is still recorded on the simulation named), and with 409 too-many-jobs when its scan has more jobs than a non-administrator may run. Do not repeat a start after a lost response: read the simulation&#39;s requests and runs instead. Only the simulation&#39;s owner may start it; an administrator who is not the owner, or another user who can read the simulation&#39;s results (through a public or group-shared document), gets 403 (forbidden), and a caller who cannot see it 404 (not-found). Requires a signed-in user with a linked VCell account: anonymous callers get 401 (not-authenticated), a login with no linked VCell account 403 (account-not-linked).

### Example

```java
// Import classes:
import org.vcell.restclient.ApiClient;
import org.vcell.restclient.ApiException;
import org.vcell.restclient.ApiResponse;
import org.vcell.restclient.Configuration;
import org.vcell.restclient.auth.*;
import org.vcell.restclient.models.*;
import org.vcell.restclient.api.SimulationsApi;

public class Example {
    public static void main(String[] args) {
        ApiClient defaultClient = Configuration.getDefaultApiClient();
        defaultClient.setBasePath("https://vcell.cam.uchc.edu");
        
        // Configure OAuth2 access token for authorization: openId
        OAuth openId = (OAuth) defaultClient.getAuthentication("openId");
        openId.setAccessToken("YOUR ACCESS TOKEN");

        SimulationsApi apiInstance = new SimulationsApi(defaultClient);
        String simulationId = "301234567"; // String | The simulation.
        try {
            ApiResponse<org.vcell.api.dto.simulations.SimulationRunRequest> response = apiInstance.startSimulationRunWithHttpInfo(simulationId);
            System.out.println("Status code: " + response.getStatusCode());
            System.out.println("Response headers: " + response.getHeaders());
            System.out.println("Response body: " + response.getData());
        } catch (ApiException e) {
            System.err.println("Exception when calling SimulationsApi#startSimulationRun");
            System.err.println("Status code: " + e.getCode());
            System.err.println("Response headers: " + e.getResponseHeaders());
            System.err.println("Reason: " + e.getResponseBody());
            e.printStackTrace();
        }
    }
}
```

### Parameters


| Name | Type | Description  | Notes |
|------------- | ------------- | ------------- | -------------|
| **simulationId** | **String**| The simulation. | |

### Return type

ApiResponse<[**org.vcell.api.dto.simulations.SimulationRunRequest**](org.vcell.api.dto.simulations.SimulationRunRequest.md)>


### Authorization

[openId](../README.md#openId)

### HTTP request headers

- **Content-Type**: Not defined
- **Accept**: application/json, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
| **202** | The start request, pending. |  * Location - The request&#39;s path, to read it until it is decided. <br>  |
| **400** | Problem validation-failed: the simulation id is not a number (errors[] code invalid-id). |  -  |
| **401** | Problem not-authenticated: no valid sign-in. |  -  |
| **403** | Problem account-not-linked: the login has no linked VCell account; or forbidden: an administrator who is not the owner, or another user who can read the simulation&#39;s results, or a login linked to more than one VCell account. |  -  |
| **404** | Problem not-found: no such simulation, or not one the caller can see. |  -  |
| **409** | Problem simulation-running (the simulation&#39;s latest run, or the run its status shows, is active, or a start is pending) or too-many-jobs (the scan is over the per-scan limit). |  -  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **500** | Problem internal-error: unexpected server error. |  -  |


## stopSimulationRun

> org.vcell.api.dto.simulations.SimulationRun stopSimulationRun(simulationId, runId)

Stop a run of a simulation

Asks the server to stop the run: its jobs are stopped and their batch jobs killed by the scheduler within a few seconds. The run, its partial results and its history are kept. Answers 202 with the run while it is still active (stopRequested is true), and 200 with the run if it had already ended; repeating a stop is harmless. A start of the simulation that is still pending is cancelled (its request reads &#39;cancelled&#39;). A stop of the latest run also asks the scheduler to clear any stray solver processes of the simulation, even when the run has ended. A run that belongs to another VCell site is refused with 409 wrong-site. The simulation&#39;s owner and administrators may stop a run; another user who can read the simulation&#39;s results (through a public or group-shared document) gets 403 (forbidden), and a caller who cannot see it 404 (not-found). Requires a signed-in user with a linked VCell account: anonymous callers get 401 (not-authenticated), a login with no linked VCell account 403 (account-not-linked).

### Example

```java
// Import classes:
import org.vcell.restclient.ApiClient;
import org.vcell.restclient.ApiException;
import org.vcell.restclient.Configuration;
import org.vcell.restclient.auth.*;
import org.vcell.restclient.models.*;
import org.vcell.restclient.api.SimulationsApi;

public class Example {
    public static void main(String[] args) {
        ApiClient defaultClient = Configuration.getDefaultApiClient();
        defaultClient.setBasePath("https://vcell.cam.uchc.edu");
        
        // Configure OAuth2 access token for authorization: openId
        OAuth openId = (OAuth) defaultClient.getAuthentication("openId");
        openId.setAccessToken("YOUR ACCESS TOKEN");

        SimulationsApi apiInstance = new SimulationsApi(defaultClient);
        String simulationId = "301234567"; // String | The simulation.
        String runId = "3"; // String | The run: a SimulationRun's runId, or an accepted start request's.
        try {
            org.vcell.api.dto.simulations.SimulationRun result = apiInstance.stopSimulationRun(simulationId, runId);
            System.out.println(result);
        } catch (ApiException e) {
            System.err.println("Exception when calling SimulationsApi#stopSimulationRun");
            System.err.println("Status code: " + e.getCode());
            System.err.println("Reason: " + e.getResponseBody());
            System.err.println("Response headers: " + e.getResponseHeaders());
            e.printStackTrace();
        }
    }
}
```

### Parameters


| Name | Type | Description  | Notes |
|------------- | ------------- | ------------- | -------------|
| **simulationId** | **String**| The simulation. | |
| **runId** | **String**| The run: a SimulationRun&#39;s runId, or an accepted start request&#39;s. | |

### Return type

[**org.vcell.api.dto.simulations.SimulationRun**](org.vcell.api.dto.simulations.SimulationRun.md)


### Authorization

[openId](../README.md#openId)

### HTTP request headers

- **Content-Type**: Not defined
- **Accept**: application/json, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
| **200** | The run had already ended; nothing more to stop. |  -  |
| **202** | The run, with its stop requested. |  -  |
| **400** | Problem validation-failed: an id is not a number (errors[] code invalid-id). |  -  |
| **401** | Problem not-authenticated: no valid sign-in. |  -  |
| **403** | Problem account-not-linked: the login has no linked VCell account; or forbidden: a user who can read the simulation&#39;s results but is neither its owner nor an administrator, or a login linked to more than one VCell account. |  -  |
| **404** | Problem not-found: no such simulation or run, or not one the caller can see. |  -  |
| **409** | Problem wrong-site: the run belongs to another VCell site. |  -  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **500** | Problem internal-error: unexpected server error. |  -  |

## stopSimulationRunWithHttpInfo

> ApiResponse<org.vcell.api.dto.simulations.SimulationRun> stopSimulationRun stopSimulationRunWithHttpInfo(simulationId, runId)

Stop a run of a simulation

Asks the server to stop the run: its jobs are stopped and their batch jobs killed by the scheduler within a few seconds. The run, its partial results and its history are kept. Answers 202 with the run while it is still active (stopRequested is true), and 200 with the run if it had already ended; repeating a stop is harmless. A start of the simulation that is still pending is cancelled (its request reads &#39;cancelled&#39;). A stop of the latest run also asks the scheduler to clear any stray solver processes of the simulation, even when the run has ended. A run that belongs to another VCell site is refused with 409 wrong-site. The simulation&#39;s owner and administrators may stop a run; another user who can read the simulation&#39;s results (through a public or group-shared document) gets 403 (forbidden), and a caller who cannot see it 404 (not-found). Requires a signed-in user with a linked VCell account: anonymous callers get 401 (not-authenticated), a login with no linked VCell account 403 (account-not-linked).

### Example

```java
// Import classes:
import org.vcell.restclient.ApiClient;
import org.vcell.restclient.ApiException;
import org.vcell.restclient.ApiResponse;
import org.vcell.restclient.Configuration;
import org.vcell.restclient.auth.*;
import org.vcell.restclient.models.*;
import org.vcell.restclient.api.SimulationsApi;

public class Example {
    public static void main(String[] args) {
        ApiClient defaultClient = Configuration.getDefaultApiClient();
        defaultClient.setBasePath("https://vcell.cam.uchc.edu");
        
        // Configure OAuth2 access token for authorization: openId
        OAuth openId = (OAuth) defaultClient.getAuthentication("openId");
        openId.setAccessToken("YOUR ACCESS TOKEN");

        SimulationsApi apiInstance = new SimulationsApi(defaultClient);
        String simulationId = "301234567"; // String | The simulation.
        String runId = "3"; // String | The run: a SimulationRun's runId, or an accepted start request's.
        try {
            ApiResponse<org.vcell.api.dto.simulations.SimulationRun> response = apiInstance.stopSimulationRunWithHttpInfo(simulationId, runId);
            System.out.println("Status code: " + response.getStatusCode());
            System.out.println("Response headers: " + response.getHeaders());
            System.out.println("Response body: " + response.getData());
        } catch (ApiException e) {
            System.err.println("Exception when calling SimulationsApi#stopSimulationRun");
            System.err.println("Status code: " + e.getCode());
            System.err.println("Response headers: " + e.getResponseHeaders());
            System.err.println("Reason: " + e.getResponseBody());
            e.printStackTrace();
        }
    }
}
```

### Parameters


| Name | Type | Description  | Notes |
|------------- | ------------- | ------------- | -------------|
| **simulationId** | **String**| The simulation. | |
| **runId** | **String**| The run: a SimulationRun&#39;s runId, or an accepted start request&#39;s. | |

### Return type

ApiResponse<[**org.vcell.api.dto.simulations.SimulationRun**](org.vcell.api.dto.simulations.SimulationRun.md)>


### Authorization

[openId](../README.md#openId)

### HTTP request headers

- **Content-Type**: Not defined
- **Accept**: application/json, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
| **200** | The run had already ended; nothing more to stop. |  -  |
| **202** | The run, with its stop requested. |  -  |
| **400** | Problem validation-failed: an id is not a number (errors[] code invalid-id). |  -  |
| **401** | Problem not-authenticated: no valid sign-in. |  -  |
| **403** | Problem account-not-linked: the login has no linked VCell account; or forbidden: a user who can read the simulation&#39;s results but is neither its owner nor an administrator, or a login linked to more than one VCell account. |  -  |
| **404** | Problem not-found: no such simulation or run, or not one the caller can see. |  -  |
| **409** | Problem wrong-site: the run belongs to another VCell site. |  -  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **500** | Problem internal-error: unexpected server error. |  -  |

