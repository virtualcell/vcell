# SimulationDataApi

All URIs are relative to *https://vcell.cam.uchc.edu*

| Method | HTTP request | Description |
|------------- | ------------- | -------------|
| [**getDatasetInfo**](SimulationDataApi.md#getDatasetInfo) | **GET** /api/v2/data/simulations/{simulationId}/jobs/{jobIndex}/info | Get the metadata of one job&#39;s results |
| [**getDatasetInfoWithHttpInfo**](SimulationDataApi.md#getDatasetInfoWithHttpInfo) | **GET** /api/v2/data/simulations/{simulationId}/jobs/{jobIndex}/info | Get the metadata of one job&#39;s results |



## getDatasetInfo

> org.vcell.api.dto.data.DatasetInfo getDatasetInfo(simulationId, jobIndex, ifNoneMatch)

Get the metadata of one job&#39;s results

Returns the metadata of the results of one job of a simulation (one point of its parameter scan): the saved times, the variables and the functions stored with the results, and which other outputs exist. The simulation may be the one whose results are wanted or the one that holds them (a simulation saved as equivalent to an earlier one reads that one&#39;s results until it is run itself). Readable by whoever can read a document version that links the simulation, or a simulation of the same owner that inherits its results: its owner, administrators, members of a group such a document is shared with, and anyone, without signing in, when such a document is public (on servers that allow anonymous data reads). A login with no linked VCell account is treated as anonymous. Anyone else gets 404 (not-found), as for a simulation that does not exist. The response&#39;s ETag is its resultsVersion; send it back in If-None-Match to get 304 while the results have not changed (a running simulation&#39;s results change with every saved time).

### Example

```java
// Import classes:
import org.vcell.restclient.ApiClient;
import org.vcell.restclient.ApiException;
import org.vcell.restclient.Configuration;
import org.vcell.restclient.auth.*;
import org.vcell.restclient.models.*;
import org.vcell.restclient.api.SimulationDataApi;

public class Example {
    public static void main(String[] args) {
        ApiClient defaultClient = Configuration.getDefaultApiClient();
        defaultClient.setBasePath("https://vcell.cam.uchc.edu");
        
        // Configure OAuth2 access token for authorization: openId
        OAuth openId = (OAuth) defaultClient.getAuthentication("openId");
        openId.setAccessToken("YOUR ACCESS TOKEN");

        SimulationDataApi apiInstance = new SimulationDataApi(defaultClient);
        String simulationId = "301234567"; // String | The simulation.
        String jobIndex = "0"; // String | The job's index, from 0: its parameter scan point.
        String ifNoneMatch = "\"4f9c2a17e0b3d685\""; // String | The ETag of a copy the caller already has; 304 if the results have not changed since.
        try {
            org.vcell.api.dto.data.DatasetInfo result = apiInstance.getDatasetInfo(simulationId, jobIndex, ifNoneMatch);
            System.out.println(result);
        } catch (ApiException e) {
            System.err.println("Exception when calling SimulationDataApi#getDatasetInfo");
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
| **jobIndex** | **String**| The job&#39;s index, from 0: its parameter scan point. | |
| **ifNoneMatch** | **String**| The ETag of a copy the caller already has; 304 if the results have not changed since. | [optional] |

### Return type

[**org.vcell.api.dto.data.DatasetInfo**](org.vcell.api.dto.data.DatasetInfo.md)


### Authorization

[openId](../README.md#openId)

### HTTP request headers

- **Content-Type**: Not defined
- **Accept**: application/json, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
| **200** | The dataset&#39;s metadata. |  * ETag - Identifies the version of the content returned (see the operation). <br>  * Cache-Control - private, no-cache: revalidate before reuse. <br>  |
| **304** | Not modified: If-None-Match names the results&#39; current version. |  * ETag - Identifies the version of the content returned (see the operation). <br>  * Cache-Control - private, no-cache: revalidate before reuse. <br>  |
| **400** | Problem validation-failed: the simulation id is not a number, or the job index not a non-negative whole number (errors[] code invalid-id). |  -  |
| **401** | Problem not-authenticated: a token was sent but is invalid or expired, or this server does not allow anonymous data reads and the caller is anonymous or its login has no linked VCell account (signing in again does not help such a login). |  * WWW-Authenticate - Bearer <br>  |
| **403** | Problem forbidden: a token was sent for a login linked to more than one VCell account. (A login with no linked account reads as anonymous.) |  -  |
| **404** | Problem not-found: no such simulation, not one the caller can read, or no such job index. Problem no-results: the simulation has no results for this job (it has not run, or has written nothing yet). |  -  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **500** | Problem internal-error: unexpected server error. |  -  |
| **503** | Problem service-unavailable: simulation storage did not answer in time, or is busy. Retry after the Retry-After header&#39;s seconds. |  * Retry-After - Seconds to wait before retrying. <br>  |

## getDatasetInfoWithHttpInfo

> ApiResponse<org.vcell.api.dto.data.DatasetInfo> getDatasetInfo getDatasetInfoWithHttpInfo(simulationId, jobIndex, ifNoneMatch)

Get the metadata of one job&#39;s results

Returns the metadata of the results of one job of a simulation (one point of its parameter scan): the saved times, the variables and the functions stored with the results, and which other outputs exist. The simulation may be the one whose results are wanted or the one that holds them (a simulation saved as equivalent to an earlier one reads that one&#39;s results until it is run itself). Readable by whoever can read a document version that links the simulation, or a simulation of the same owner that inherits its results: its owner, administrators, members of a group such a document is shared with, and anyone, without signing in, when such a document is public (on servers that allow anonymous data reads). A login with no linked VCell account is treated as anonymous. Anyone else gets 404 (not-found), as for a simulation that does not exist. The response&#39;s ETag is its resultsVersion; send it back in If-None-Match to get 304 while the results have not changed (a running simulation&#39;s results change with every saved time).

### Example

```java
// Import classes:
import org.vcell.restclient.ApiClient;
import org.vcell.restclient.ApiException;
import org.vcell.restclient.ApiResponse;
import org.vcell.restclient.Configuration;
import org.vcell.restclient.auth.*;
import org.vcell.restclient.models.*;
import org.vcell.restclient.api.SimulationDataApi;

public class Example {
    public static void main(String[] args) {
        ApiClient defaultClient = Configuration.getDefaultApiClient();
        defaultClient.setBasePath("https://vcell.cam.uchc.edu");
        
        // Configure OAuth2 access token for authorization: openId
        OAuth openId = (OAuth) defaultClient.getAuthentication("openId");
        openId.setAccessToken("YOUR ACCESS TOKEN");

        SimulationDataApi apiInstance = new SimulationDataApi(defaultClient);
        String simulationId = "301234567"; // String | The simulation.
        String jobIndex = "0"; // String | The job's index, from 0: its parameter scan point.
        String ifNoneMatch = "\"4f9c2a17e0b3d685\""; // String | The ETag of a copy the caller already has; 304 if the results have not changed since.
        try {
            ApiResponse<org.vcell.api.dto.data.DatasetInfo> response = apiInstance.getDatasetInfoWithHttpInfo(simulationId, jobIndex, ifNoneMatch);
            System.out.println("Status code: " + response.getStatusCode());
            System.out.println("Response headers: " + response.getHeaders());
            System.out.println("Response body: " + response.getData());
        } catch (ApiException e) {
            System.err.println("Exception when calling SimulationDataApi#getDatasetInfo");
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
| **jobIndex** | **String**| The job&#39;s index, from 0: its parameter scan point. | |
| **ifNoneMatch** | **String**| The ETag of a copy the caller already has; 304 if the results have not changed since. | [optional] |

### Return type

ApiResponse<[**org.vcell.api.dto.data.DatasetInfo**](org.vcell.api.dto.data.DatasetInfo.md)>


### Authorization

[openId](../README.md#openId)

### HTTP request headers

- **Content-Type**: Not defined
- **Accept**: application/json, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
| **200** | The dataset&#39;s metadata. |  * ETag - Identifies the version of the content returned (see the operation). <br>  * Cache-Control - private, no-cache: revalidate before reuse. <br>  |
| **304** | Not modified: If-None-Match names the results&#39; current version. |  * ETag - Identifies the version of the content returned (see the operation). <br>  * Cache-Control - private, no-cache: revalidate before reuse. <br>  |
| **400** | Problem validation-failed: the simulation id is not a number, or the job index not a non-negative whole number (errors[] code invalid-id). |  -  |
| **401** | Problem not-authenticated: a token was sent but is invalid or expired, or this server does not allow anonymous data reads and the caller is anonymous or its login has no linked VCell account (signing in again does not help such a login). |  * WWW-Authenticate - Bearer <br>  |
| **403** | Problem forbidden: a token was sent for a login linked to more than one VCell account. (A login with no linked account reads as anonymous.) |  -  |
| **404** | Problem not-found: no such simulation, not one the caller can read, or no such job index. Problem no-results: the simulation has no results for this job (it has not run, or has written nothing yet). |  -  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **500** | Problem internal-error: unexpected server error. |  -  |
| **503** | Problem service-unavailable: simulation storage did not answer in time, or is busy. Retry after the Retry-After header&#39;s seconds. |  * Retry-After - Seconds to wait before retrying. <br>  |

