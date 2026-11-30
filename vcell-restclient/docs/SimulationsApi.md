# SimulationsApi

All URIs are relative to *https://vcell.cam.uchc.edu*

| Method | HTTP request | Description |
|------------- | ------------- | -------------|
| [**listMySimulationJobs**](SimulationsApi.md#listMySimulationJobs) | **GET** /api/v2/users/me/simulation-jobs | List your simulation jobs |
| [**listMySimulationJobsWithHttpInfo**](SimulationsApi.md#listMySimulationJobsWithHttpInfo) | **GET** /api/v2/users/me/simulation-jobs | List your simulation jobs |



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
        

        SimulationsApi apiInstance = new SimulationsApi(defaultClient);
        String cursor = "cursor_example"; // String | Where the page starts: the nextCursor of the previous page, exactly as received. Omit for the first page.
        Boolean hasData = true; // Boolean | Only jobs that have (true) or have not (false) written results that can be read.
        Integer limit = 100; // Integer | The most jobs on one page, from 1 to 500.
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
| **cursor** | **String**| Where the page starts: the nextCursor of the previous page, exactly as received. Omit for the first page. | [optional] |
| **hasData** | **Boolean**| Only jobs that have (true) or have not (false) written results that can be read. | [optional] |
| **limit** | **Integer**| The most jobs on one page, from 1 to 500. | [optional] [default to 100] |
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
| **400** | Problem validation-failed, with errors[] naming each invalid parameter: invalid-value (state, a date, an id, hasData, an empty site or computeHost), out-of-range (limit, or a date outside the years 1970 to 9999), too-long (site or computeHost over 100 characters) or invalid-cursor (cursor). |  -  |
| **401** | Problem not-authenticated: no valid sign-in. |  -  |
| **403** | Problem account-not-linked: the login has no linked VCell account. |  -  |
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
        

        SimulationsApi apiInstance = new SimulationsApi(defaultClient);
        String cursor = "cursor_example"; // String | Where the page starts: the nextCursor of the previous page, exactly as received. Omit for the first page.
        Boolean hasData = true; // Boolean | Only jobs that have (true) or have not (false) written results that can be read.
        Integer limit = 100; // Integer | The most jobs on one page, from 1 to 500.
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
| **cursor** | **String**| Where the page starts: the nextCursor of the previous page, exactly as received. Omit for the first page. | [optional] |
| **hasData** | **Boolean**| Only jobs that have (true) or have not (false) written results that can be read. | [optional] |
| **limit** | **Integer**| The most jobs on one page, from 1 to 500. | [optional] [default to 100] |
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
| **400** | Problem validation-failed, with errors[] naming each invalid parameter: invalid-value (state, a date, an id, hasData, an empty site or computeHost), out-of-range (limit, or a date outside the years 1970 to 9999), too-long (site or computeHost over 100 characters) or invalid-cursor (cursor). |  -  |
| **401** | Problem not-authenticated: no valid sign-in. |  -  |
| **403** | Problem account-not-linked: the login has no linked VCell account. |  -  |
| **500** | Problem internal-error: unexpected server error. |  -  |

