# SimulationsApi

All URIs are relative to *https://vcell.cam.uchc.edu*

| Method | HTTP request | Description |
|------------- | ------------- | -------------|
| [**getSimulationRunRequest**](SimulationsApi.md#getSimulationRunRequest) | **GET** /api/v2/simulations/{simulationId}/run-requests/{requestId} | Get a run request |
| [**getSimulationRunRequestWithHttpInfo**](SimulationsApi.md#getSimulationRunRequestWithHttpInfo) | **GET** /api/v2/simulations/{simulationId}/run-requests/{requestId} | Get a run request |
| [**startSimulationRun**](SimulationsApi.md#startSimulationRun) | **POST** /api/v2/simulations/{simulationId}/runs | Start a run of a simulation |
| [**startSimulationRunWithHttpInfo**](SimulationsApi.md#startSimulationRunWithHttpInfo) | **POST** /api/v2/simulations/{simulationId}/runs | Start a run of a simulation |
| [**stopSimulationRun**](SimulationsApi.md#stopSimulationRun) | **POST** /api/v2/simulations/{simulationId}/runs/{runId}/stop | Stop a run of a simulation |
| [**stopSimulationRunWithHttpInfo**](SimulationsApi.md#stopSimulationRunWithHttpInfo) | **POST** /api/v2/simulations/{simulationId}/runs/{runId}/stop | Stop a run of a simulation |



## getSimulationRunRequest

> org.vcell.api.dto.simulations.SimulationRunRequest getSimulationRunRequest(simulationId, requestId)

Get a run request

Returns a start or stop request of the simulation and where it stands: &#39;pending&#39; until the scheduler carries it out (within a few seconds), then &#39;accepted&#39; (a start carries the run it created), &#39;rejected&#39; (with a problem: simulation-running, too-many-jobs, wrong-site, not-found or internal-error), or &#39;cancelled&#39; (a start that a stop overtook while it was pending). Decided requests are kept for about a day. The simulation&#39;s owner and administrators may read it; another user who can read the simulation&#39;s results (through a public or group-shared document) gets 403 (forbidden), and a caller who cannot see it 404 (not-found). Requires a signed-in user with a linked VCell account: anonymous callers get 401 (not-authenticated), a login with no linked VCell account 403 (account-not-linked).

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
| **403** | Problem account-not-linked: the login has no linked VCell account; or forbidden: a user who can read the simulation&#39;s results but is neither its owner nor an administrator. |  -  |
| **404** | Problem not-found: no such request of this simulation, or not one the caller can see. |  -  |
| **500** | Problem internal-error: unexpected server error. |  -  |

## getSimulationRunRequestWithHttpInfo

> ApiResponse<org.vcell.api.dto.simulations.SimulationRunRequest> getSimulationRunRequest getSimulationRunRequestWithHttpInfo(simulationId, requestId)

Get a run request

Returns a start or stop request of the simulation and where it stands: &#39;pending&#39; until the scheduler carries it out (within a few seconds), then &#39;accepted&#39; (a start carries the run it created), &#39;rejected&#39; (with a problem: simulation-running, too-many-jobs, wrong-site, not-found or internal-error), or &#39;cancelled&#39; (a start that a stop overtook while it was pending). Decided requests are kept for about a day. The simulation&#39;s owner and administrators may read it; another user who can read the simulation&#39;s results (through a public or group-shared document) gets 403 (forbidden), and a caller who cannot see it 404 (not-found). Requires a signed-in user with a linked VCell account: anonymous callers get 401 (not-authenticated), a login with no linked VCell account 403 (account-not-linked).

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
| **403** | Problem account-not-linked: the login has no linked VCell account; or forbidden: a user who can read the simulation&#39;s results but is neither its owner nor an administrator. |  -  |
| **404** | Problem not-found: no such request of this simulation, or not one the caller can see. |  -  |
| **500** | Problem internal-error: unexpected server error. |  -  |


## startSimulationRun

> org.vcell.api.dto.simulations.SimulationRunRequest startSimulationRun(simulationId)

Start a run of a simulation

Asks the server to start a new run of the simulation: one job per point of its parameter scan, counted by the server from the stored simulation. The scheduler carries the request out within a few seconds; the answer is the pending request, and the Location header names it. Read it (getSimulationRunRequest) until it is &#39;accepted&#39; (with the new run&#39;s runId), &#39;rejected&#39; (with a problem saying why) or &#39;cancelled&#39; (a stop overtook it). Refused at once with 409 simulation-running while the simulation&#39;s latest run is active or a start of it is already pending, and with 409 too-many-jobs when its scan has more jobs than a non-administrator may run. Do not repeat a start after a lost response: read the simulation&#39;s requests and runs instead. Only the simulation&#39;s owner may start it; an administrator who is not the owner, or another user who can read the simulation&#39;s results (through a public or group-shared document), gets 403 (forbidden), and a caller who cannot see it 404 (not-found). Requires a signed-in user with a linked VCell account: anonymous callers get 401 (not-authenticated), a login with no linked VCell account 403 (account-not-linked).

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
| **403** | Problem account-not-linked: the login has no linked VCell account; or forbidden: an administrator who is not the owner, or another user who can read the simulation&#39;s results. |  -  |
| **404** | Problem not-found: no such simulation, or not one the caller can see. |  -  |
| **409** | Problem simulation-running (a run is active or a start is pending) or too-many-jobs (the scan is over the per-scan limit). |  -  |
| **500** | Problem internal-error: unexpected server error. |  -  |

## startSimulationRunWithHttpInfo

> ApiResponse<org.vcell.api.dto.simulations.SimulationRunRequest> startSimulationRun startSimulationRunWithHttpInfo(simulationId)

Start a run of a simulation

Asks the server to start a new run of the simulation: one job per point of its parameter scan, counted by the server from the stored simulation. The scheduler carries the request out within a few seconds; the answer is the pending request, and the Location header names it. Read it (getSimulationRunRequest) until it is &#39;accepted&#39; (with the new run&#39;s runId), &#39;rejected&#39; (with a problem saying why) or &#39;cancelled&#39; (a stop overtook it). Refused at once with 409 simulation-running while the simulation&#39;s latest run is active or a start of it is already pending, and with 409 too-many-jobs when its scan has more jobs than a non-administrator may run. Do not repeat a start after a lost response: read the simulation&#39;s requests and runs instead. Only the simulation&#39;s owner may start it; an administrator who is not the owner, or another user who can read the simulation&#39;s results (through a public or group-shared document), gets 403 (forbidden), and a caller who cannot see it 404 (not-found). Requires a signed-in user with a linked VCell account: anonymous callers get 401 (not-authenticated), a login with no linked VCell account 403 (account-not-linked).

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
| **403** | Problem account-not-linked: the login has no linked VCell account; or forbidden: an administrator who is not the owner, or another user who can read the simulation&#39;s results. |  -  |
| **404** | Problem not-found: no such simulation, or not one the caller can see. |  -  |
| **409** | Problem simulation-running (a run is active or a start is pending) or too-many-jobs (the scan is over the per-scan limit). |  -  |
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
| **403** | Problem account-not-linked: the login has no linked VCell account; or forbidden: a user who can read the simulation&#39;s results but is neither its owner nor an administrator. |  -  |
| **404** | Problem not-found: no such simulation or run, or not one the caller can see. |  -  |
| **409** | Problem wrong-site: the run belongs to another VCell site. |  -  |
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
| **403** | Problem account-not-linked: the login has no linked VCell account; or forbidden: a user who can read the simulation&#39;s results but is neither its owner nor an administrator. |  -  |
| **404** | Problem not-found: no such simulation or run, or not one the caller can see. |  -  |
| **409** | Problem wrong-site: the run belongs to another VCell site. |  -  |
| **500** | Problem internal-error: unexpected server error. |  -  |

