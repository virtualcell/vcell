# AdminApi

All URIs are relative to *https://vcell.cam.uchc.edu*

| Method | HTTP request | Description |
|------------- | ------------- | -------------|
| [**deleteAnnouncement**](AdminApi.md#deleteAnnouncement) | **DELETE** /api/v2/admin/announcement | Clear the announcement |
| [**deleteAnnouncementWithHttpInfo**](AdminApi.md#deleteAnnouncementWithHttpInfo) | **DELETE** /api/v2/admin/announcement | Clear the announcement |
| [**listSimulationJobs**](AdminApi.md#listSimulationJobs) | **GET** /api/v2/admin/simulation-jobs | List all users&#39; simulation jobs |
| [**listSimulationJobsWithHttpInfo**](AdminApi.md#listSimulationJobsWithHttpInfo) | **GET** /api/v2/admin/simulation-jobs | List all users&#39; simulation jobs |
| [**replaceAnnouncement**](AdminApi.md#replaceAnnouncement) | **PUT** /api/v2/admin/announcement | Replace the announcement |
| [**replaceAnnouncementWithHttpInfo**](AdminApi.md#replaceAnnouncementWithHttpInfo) | **PUT** /api/v2/admin/announcement | Replace the announcement |



## deleteAnnouncement

> void deleteAnnouncement()

Clear the announcement

Removes the announcement this server shows to all users. Every user receives an &#39;announcement&#39; event with no message. Clearing when there is none changes nothing and also answers 204. VCell administrators only (listed in VCell&#39;s database; a role in the token is not consulted). Anonymous callers get 401 (not-authenticated); a login with no linked VCell account gets 403 (account-not-linked); any other user 403 (forbidden).

### Example

```java
// Import classes:
import org.vcell.restclient.ApiClient;
import org.vcell.restclient.ApiException;
import org.vcell.restclient.Configuration;
import org.vcell.restclient.auth.*;
import org.vcell.restclient.models.*;
import org.vcell.restclient.api.AdminApi;

public class Example {
    public static void main(String[] args) {
        ApiClient defaultClient = Configuration.getDefaultApiClient();
        defaultClient.setBasePath("https://vcell.cam.uchc.edu");
        
        // Configure OAuth2 access token for authorization: openId
        OAuth openId = (OAuth) defaultClient.getAuthentication("openId");
        openId.setAccessToken("YOUR ACCESS TOKEN");

        AdminApi apiInstance = new AdminApi(defaultClient);
        try {
            apiInstance.deleteAnnouncement();
        } catch (ApiException e) {
            System.err.println("Exception when calling AdminApi#deleteAnnouncement");
            System.err.println("Status code: " + e.getCode());
            System.err.println("Reason: " + e.getResponseBody());
            System.err.println("Response headers: " + e.getResponseHeaders());
            e.printStackTrace();
        }
    }
}
```

### Parameters

This endpoint does not need any parameter.

### Return type


null (empty response body)

### Authorization

[openId](../README.md#openId)

### HTTP request headers

- **Content-Type**: Not defined
- **Accept**: application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
| **204** | There is no announcement now. |  -  |
| **401** | Problem not-authenticated: no valid sign-in. |  -  |
| **403** | Problem account-not-linked: the login has no linked VCell account; or forbidden: the user is not an administrator, or the login is linked to more than one VCell account. |  -  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **500** | Problem internal-error: unexpected server error. |  -  |

## deleteAnnouncementWithHttpInfo

> ApiResponse<Void> deleteAnnouncement deleteAnnouncementWithHttpInfo()

Clear the announcement

Removes the announcement this server shows to all users. Every user receives an &#39;announcement&#39; event with no message. Clearing when there is none changes nothing and also answers 204. VCell administrators only (listed in VCell&#39;s database; a role in the token is not consulted). Anonymous callers get 401 (not-authenticated); a login with no linked VCell account gets 403 (account-not-linked); any other user 403 (forbidden).

### Example

```java
// Import classes:
import org.vcell.restclient.ApiClient;
import org.vcell.restclient.ApiException;
import org.vcell.restclient.ApiResponse;
import org.vcell.restclient.Configuration;
import org.vcell.restclient.auth.*;
import org.vcell.restclient.models.*;
import org.vcell.restclient.api.AdminApi;

public class Example {
    public static void main(String[] args) {
        ApiClient defaultClient = Configuration.getDefaultApiClient();
        defaultClient.setBasePath("https://vcell.cam.uchc.edu");
        
        // Configure OAuth2 access token for authorization: openId
        OAuth openId = (OAuth) defaultClient.getAuthentication("openId");
        openId.setAccessToken("YOUR ACCESS TOKEN");

        AdminApi apiInstance = new AdminApi(defaultClient);
        try {
            ApiResponse<Void> response = apiInstance.deleteAnnouncementWithHttpInfo();
            System.out.println("Status code: " + response.getStatusCode());
            System.out.println("Response headers: " + response.getHeaders());
        } catch (ApiException e) {
            System.err.println("Exception when calling AdminApi#deleteAnnouncement");
            System.err.println("Status code: " + e.getCode());
            System.err.println("Response headers: " + e.getResponseHeaders());
            System.err.println("Reason: " + e.getResponseBody());
            e.printStackTrace();
        }
    }
}
```

### Parameters

This endpoint does not need any parameter.

### Return type


ApiResponse<Void>

### Authorization

[openId](../README.md#openId)

### HTTP request headers

- **Content-Type**: Not defined
- **Accept**: application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
| **204** | There is no announcement now. |  -  |
| **401** | Problem not-authenticated: no valid sign-in. |  -  |
| **403** | Problem account-not-linked: the login has no linked VCell account; or forbidden: the user is not an administrator, or the login is linked to more than one VCell account. |  -  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **500** | Problem internal-error: unexpected server error. |  -  |


## listSimulationJobs

> org.vcell.api.dto.simulations.SimulationJobPage listSimulationJobs(computeHost, cursor, hasData, limit, simulationId, site, state, submittedFrom, submittedTo, taskId, userId)

List all users&#39; simulation jobs

Returns the simulation jobs of every user, for administrators: one item per job, with its simulation, the latest document that links it and the owner&#39;s user name. Newest first, by submit date and then by job; a page holds at most &#39;limit&#39; jobs (default 100, at most 500). To read the next page, pass the response&#39;s nextCursor as &#39;cursor&#39; with the same filters; nextCursor is null on the last page. A page can hold fewer jobs than &#39;limit&#39;, even none, while nextCursor is not null (a stored job this server cannot read is left out), so page until nextCursor is null. Paging is by position, not by offset, so jobs that change state while you page are neither skipped nor repeated. Filters are combined with AND; a filter that matches nothing gives an empty page, not an error. Administrators may also filter by owner (userId), site, compute host and task id. Requires a VCell administrator, as recorded in VCell&#39;s database (not a role in the token). Anonymous callers get 401 (not-authenticated); a login with no linked VCell account gets 403 (account-not-linked); any other user gets 403 (forbidden).

### Example

```java
// Import classes:
import org.vcell.restclient.ApiClient;
import org.vcell.restclient.ApiException;
import org.vcell.restclient.Configuration;
import org.vcell.restclient.auth.*;
import org.vcell.restclient.models.*;
import org.vcell.restclient.api.AdminApi;

public class Example {
    public static void main(String[] args) {
        ApiClient defaultClient = Configuration.getDefaultApiClient();
        defaultClient.setBasePath("https://vcell.cam.uchc.edu");
        
        // Configure OAuth2 access token for authorization: openId
        OAuth openId = (OAuth) defaultClient.getAuthentication("openId");
        openId.setAccessToken("YOUR ACCESS TOKEN");

        AdminApi apiInstance = new AdminApi(defaultClient);
        String computeHost = "computeHost_example"; // String | Only jobs that ran on this compute host, ignoring case.
        String cursor = "cursor_example"; // String | Where the page starts: the nextCursor of the previous page, exactly as received, with the same filters. Omit for the first page. A short or empty page does not mean the list has ended; a null nextCursor does.
        Boolean hasData = true; // Boolean | Only jobs that have (true) or have not (false) written results that can be read.
        Integer limit = 100; // Integer | The most jobs on one page, from 1 to 500. A page can hold fewer, even none, and still have a nextCursor: page until nextCursor is null.
        String simulationId = "simulationId_example"; // String | Only jobs of this simulation.
        String site = "REL"; // String | Only jobs of this VCell site, ignoring case.
        List<org.vcell.api.dto.simulations.JobState> state = Arrays.asList(); // List<org.vcell.api.dto.simulations.JobState> | Only jobs in one of these states; repeat the parameter for several (state=running&state=queued). Default: all states.
        OffsetDateTime submittedFrom = OffsetDateTime.now(); // OffsetDateTime | Only jobs submitted at or after this time (RFC 3339, with an offset, in the years 1970 to 9999). Submit times are kept in whole seconds.
        OffsetDateTime submittedTo = OffsetDateTime.now(); // OffsetDateTime | Only jobs submitted at or before this time (RFC 3339, with an offset, in the years 1970 to 9999).
        String taskId = "taskId_example"; // String | Only jobs with this task id.
        String userId = "userId_example"; // String | Only jobs of simulations this user owns: the user's VCell id (key).
        try {
            org.vcell.api.dto.simulations.SimulationJobPage result = apiInstance.listSimulationJobs(computeHost, cursor, hasData, limit, simulationId, site, state, submittedFrom, submittedTo, taskId, userId);
            System.out.println(result);
        } catch (ApiException e) {
            System.err.println("Exception when calling AdminApi#listSimulationJobs");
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
| **computeHost** | **String**| Only jobs that ran on this compute host, ignoring case. | [optional] |
| **cursor** | **String**| Where the page starts: the nextCursor of the previous page, exactly as received, with the same filters. Omit for the first page. A short or empty page does not mean the list has ended; a null nextCursor does. | [optional] |
| **hasData** | **Boolean**| Only jobs that have (true) or have not (false) written results that can be read. | [optional] |
| **limit** | **Integer**| The most jobs on one page, from 1 to 500. A page can hold fewer, even none, and still have a nextCursor: page until nextCursor is null. | [optional] [default to 100] |
| **simulationId** | **String**| Only jobs of this simulation. | [optional] |
| **site** | **String**| Only jobs of this VCell site, ignoring case. | [optional] |
| **state** | [**List&lt;org.vcell.api.dto.simulations.JobState&gt;**](org.vcell.api.dto.simulations.JobState.md)| Only jobs in one of these states; repeat the parameter for several (state&#x3D;running&amp;state&#x3D;queued). Default: all states. | [optional] |
| **submittedFrom** | **OffsetDateTime**| Only jobs submitted at or after this time (RFC 3339, with an offset, in the years 1970 to 9999). Submit times are kept in whole seconds. | [optional] |
| **submittedTo** | **OffsetDateTime**| Only jobs submitted at or before this time (RFC 3339, with an offset, in the years 1970 to 9999). | [optional] |
| **taskId** | **String**| Only jobs with this task id. | [optional] |
| **userId** | **String**| Only jobs of simulations this user owns: the user&#39;s VCell id (key). | [optional] |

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
| **200** | One page of jobs, newest first. |  -  |
| **400** | Problem validation-failed, with errors[] naming each invalid parameter: invalid-value (state, a date, an id, hasData, an empty site or computeHost), out-of-range (limit, or a date outside the years 1970 to 9999), too-long (site or computeHost over 100 characters) or invalid-cursor (cursor: not a cursor this endpoint issued for these filters). |  -  |
| **401** | Problem not-authenticated: no valid sign-in. |  -  |
| **403** | Problem account-not-linked (the login has no linked VCell account) or forbidden (the user is not a VCell administrator, or the login is linked to more than one VCell account). |  -  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **500** | Problem internal-error: unexpected server error. |  -  |

## listSimulationJobsWithHttpInfo

> ApiResponse<org.vcell.api.dto.simulations.SimulationJobPage> listSimulationJobs listSimulationJobsWithHttpInfo(computeHost, cursor, hasData, limit, simulationId, site, state, submittedFrom, submittedTo, taskId, userId)

List all users&#39; simulation jobs

Returns the simulation jobs of every user, for administrators: one item per job, with its simulation, the latest document that links it and the owner&#39;s user name. Newest first, by submit date and then by job; a page holds at most &#39;limit&#39; jobs (default 100, at most 500). To read the next page, pass the response&#39;s nextCursor as &#39;cursor&#39; with the same filters; nextCursor is null on the last page. A page can hold fewer jobs than &#39;limit&#39;, even none, while nextCursor is not null (a stored job this server cannot read is left out), so page until nextCursor is null. Paging is by position, not by offset, so jobs that change state while you page are neither skipped nor repeated. Filters are combined with AND; a filter that matches nothing gives an empty page, not an error. Administrators may also filter by owner (userId), site, compute host and task id. Requires a VCell administrator, as recorded in VCell&#39;s database (not a role in the token). Anonymous callers get 401 (not-authenticated); a login with no linked VCell account gets 403 (account-not-linked); any other user gets 403 (forbidden).

### Example

```java
// Import classes:
import org.vcell.restclient.ApiClient;
import org.vcell.restclient.ApiException;
import org.vcell.restclient.ApiResponse;
import org.vcell.restclient.Configuration;
import org.vcell.restclient.auth.*;
import org.vcell.restclient.models.*;
import org.vcell.restclient.api.AdminApi;

public class Example {
    public static void main(String[] args) {
        ApiClient defaultClient = Configuration.getDefaultApiClient();
        defaultClient.setBasePath("https://vcell.cam.uchc.edu");
        
        // Configure OAuth2 access token for authorization: openId
        OAuth openId = (OAuth) defaultClient.getAuthentication("openId");
        openId.setAccessToken("YOUR ACCESS TOKEN");

        AdminApi apiInstance = new AdminApi(defaultClient);
        String computeHost = "computeHost_example"; // String | Only jobs that ran on this compute host, ignoring case.
        String cursor = "cursor_example"; // String | Where the page starts: the nextCursor of the previous page, exactly as received, with the same filters. Omit for the first page. A short or empty page does not mean the list has ended; a null nextCursor does.
        Boolean hasData = true; // Boolean | Only jobs that have (true) or have not (false) written results that can be read.
        Integer limit = 100; // Integer | The most jobs on one page, from 1 to 500. A page can hold fewer, even none, and still have a nextCursor: page until nextCursor is null.
        String simulationId = "simulationId_example"; // String | Only jobs of this simulation.
        String site = "REL"; // String | Only jobs of this VCell site, ignoring case.
        List<org.vcell.api.dto.simulations.JobState> state = Arrays.asList(); // List<org.vcell.api.dto.simulations.JobState> | Only jobs in one of these states; repeat the parameter for several (state=running&state=queued). Default: all states.
        OffsetDateTime submittedFrom = OffsetDateTime.now(); // OffsetDateTime | Only jobs submitted at or after this time (RFC 3339, with an offset, in the years 1970 to 9999). Submit times are kept in whole seconds.
        OffsetDateTime submittedTo = OffsetDateTime.now(); // OffsetDateTime | Only jobs submitted at or before this time (RFC 3339, with an offset, in the years 1970 to 9999).
        String taskId = "taskId_example"; // String | Only jobs with this task id.
        String userId = "userId_example"; // String | Only jobs of simulations this user owns: the user's VCell id (key).
        try {
            ApiResponse<org.vcell.api.dto.simulations.SimulationJobPage> response = apiInstance.listSimulationJobsWithHttpInfo(computeHost, cursor, hasData, limit, simulationId, site, state, submittedFrom, submittedTo, taskId, userId);
            System.out.println("Status code: " + response.getStatusCode());
            System.out.println("Response headers: " + response.getHeaders());
            System.out.println("Response body: " + response.getData());
        } catch (ApiException e) {
            System.err.println("Exception when calling AdminApi#listSimulationJobs");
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
| **computeHost** | **String**| Only jobs that ran on this compute host, ignoring case. | [optional] |
| **cursor** | **String**| Where the page starts: the nextCursor of the previous page, exactly as received, with the same filters. Omit for the first page. A short or empty page does not mean the list has ended; a null nextCursor does. | [optional] |
| **hasData** | **Boolean**| Only jobs that have (true) or have not (false) written results that can be read. | [optional] |
| **limit** | **Integer**| The most jobs on one page, from 1 to 500. A page can hold fewer, even none, and still have a nextCursor: page until nextCursor is null. | [optional] [default to 100] |
| **simulationId** | **String**| Only jobs of this simulation. | [optional] |
| **site** | **String**| Only jobs of this VCell site, ignoring case. | [optional] |
| **state** | [**List&lt;org.vcell.api.dto.simulations.JobState&gt;**](org.vcell.api.dto.simulations.JobState.md)| Only jobs in one of these states; repeat the parameter for several (state&#x3D;running&amp;state&#x3D;queued). Default: all states. | [optional] |
| **submittedFrom** | **OffsetDateTime**| Only jobs submitted at or after this time (RFC 3339, with an offset, in the years 1970 to 9999). Submit times are kept in whole seconds. | [optional] |
| **submittedTo** | **OffsetDateTime**| Only jobs submitted at or before this time (RFC 3339, with an offset, in the years 1970 to 9999). | [optional] |
| **taskId** | **String**| Only jobs with this task id. | [optional] |
| **userId** | **String**| Only jobs of simulations this user owns: the user&#39;s VCell id (key). | [optional] |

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
| **200** | One page of jobs, newest first. |  -  |
| **400** | Problem validation-failed, with errors[] naming each invalid parameter: invalid-value (state, a date, an id, hasData, an empty site or computeHost), out-of-range (limit, or a date outside the years 1970 to 9999), too-long (site or computeHost over 100 characters) or invalid-cursor (cursor: not a cursor this endpoint issued for these filters). |  -  |
| **401** | Problem not-authenticated: no valid sign-in. |  -  |
| **403** | Problem account-not-linked (the login has no linked VCell account) or forbidden (the user is not a VCell administrator, or the login is linked to more than one VCell account). |  -  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **500** | Problem internal-error: unexpected server error. |  -  |


## replaceAnnouncement

> org.vcell.api.dto.events.Announcement replaceAnnouncement(orgVcellApiDtoEventsAnnouncement)

Replace the announcement

Sets the announcement this server shows to all users, replacing any earlier one, and returns what is now stored. Every user receives an &#39;announcement&#39; event. The message is required, not blank, at most 1000 characters, and has no control characters other than tab and line breaks; updatedAt is set by the server and ignored if sent. VCell administrators only (listed in VCell&#39;s database; a role in the token is not consulted). Anonymous callers get 401 (not-authenticated); a login with no linked VCell account gets 403 (account-not-linked); any other user 403 (forbidden).

### Example

```java
// Import classes:
import org.vcell.restclient.ApiClient;
import org.vcell.restclient.ApiException;
import org.vcell.restclient.Configuration;
import org.vcell.restclient.auth.*;
import org.vcell.restclient.models.*;
import org.vcell.restclient.api.AdminApi;

public class Example {
    public static void main(String[] args) {
        ApiClient defaultClient = Configuration.getDefaultApiClient();
        defaultClient.setBasePath("https://vcell.cam.uchc.edu");
        
        // Configure OAuth2 access token for authorization: openId
        OAuth openId = (OAuth) defaultClient.getAuthentication("openId");
        openId.setAccessToken("YOUR ACCESS TOKEN");

        AdminApi apiInstance = new AdminApi(defaultClient);
        org.vcell.api.dto.events.Announcement orgVcellApiDtoEventsAnnouncement = new org.vcell.api.dto.events.Announcement(); // org.vcell.api.dto.events.Announcement | 
        try {
            org.vcell.api.dto.events.Announcement result = apiInstance.replaceAnnouncement(orgVcellApiDtoEventsAnnouncement);
            System.out.println(result);
        } catch (ApiException e) {
            System.err.println("Exception when calling AdminApi#replaceAnnouncement");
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
| **orgVcellApiDtoEventsAnnouncement** | [**org.vcell.api.dto.events.Announcement**](org.vcell.api.dto.events.Announcement.md)|  | |

### Return type

[**org.vcell.api.dto.events.Announcement**](org.vcell.api.dto.events.Announcement.md)


### Authorization

[openId](../README.md#openId)

### HTTP request headers

- **Content-Type**: application/json
- **Accept**: application/json, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
| **200** | The announcement now stored. |  -  |
| **400** | Problem validation-failed (errors[] on &#39;message&#39;: required, too-long, invalid-value) or bad-request (unreadable body). |  -  |
| **401** | Problem not-authenticated: no valid sign-in. |  -  |
| **403** | Problem account-not-linked: the login has no linked VCell account; or forbidden: the user is not an administrator, or the login is linked to more than one VCell account. |  -  |
| **415** | Problem about:blank: the request body is not application/json. |  -  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **500** | Problem internal-error: unexpected server error. |  -  |

## replaceAnnouncementWithHttpInfo

> ApiResponse<org.vcell.api.dto.events.Announcement> replaceAnnouncement replaceAnnouncementWithHttpInfo(orgVcellApiDtoEventsAnnouncement)

Replace the announcement

Sets the announcement this server shows to all users, replacing any earlier one, and returns what is now stored. Every user receives an &#39;announcement&#39; event. The message is required, not blank, at most 1000 characters, and has no control characters other than tab and line breaks; updatedAt is set by the server and ignored if sent. VCell administrators only (listed in VCell&#39;s database; a role in the token is not consulted). Anonymous callers get 401 (not-authenticated); a login with no linked VCell account gets 403 (account-not-linked); any other user 403 (forbidden).

### Example

```java
// Import classes:
import org.vcell.restclient.ApiClient;
import org.vcell.restclient.ApiException;
import org.vcell.restclient.ApiResponse;
import org.vcell.restclient.Configuration;
import org.vcell.restclient.auth.*;
import org.vcell.restclient.models.*;
import org.vcell.restclient.api.AdminApi;

public class Example {
    public static void main(String[] args) {
        ApiClient defaultClient = Configuration.getDefaultApiClient();
        defaultClient.setBasePath("https://vcell.cam.uchc.edu");
        
        // Configure OAuth2 access token for authorization: openId
        OAuth openId = (OAuth) defaultClient.getAuthentication("openId");
        openId.setAccessToken("YOUR ACCESS TOKEN");

        AdminApi apiInstance = new AdminApi(defaultClient);
        org.vcell.api.dto.events.Announcement orgVcellApiDtoEventsAnnouncement = new org.vcell.api.dto.events.Announcement(); // org.vcell.api.dto.events.Announcement | 
        try {
            ApiResponse<org.vcell.api.dto.events.Announcement> response = apiInstance.replaceAnnouncementWithHttpInfo(orgVcellApiDtoEventsAnnouncement);
            System.out.println("Status code: " + response.getStatusCode());
            System.out.println("Response headers: " + response.getHeaders());
            System.out.println("Response body: " + response.getData());
        } catch (ApiException e) {
            System.err.println("Exception when calling AdminApi#replaceAnnouncement");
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
| **orgVcellApiDtoEventsAnnouncement** | [**org.vcell.api.dto.events.Announcement**](org.vcell.api.dto.events.Announcement.md)|  | |

### Return type

ApiResponse<[**org.vcell.api.dto.events.Announcement**](org.vcell.api.dto.events.Announcement.md)>


### Authorization

[openId](../README.md#openId)

### HTTP request headers

- **Content-Type**: application/json
- **Accept**: application/json, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
| **200** | The announcement now stored. |  -  |
| **400** | Problem validation-failed (errors[] on &#39;message&#39;: required, too-long, invalid-value) or bad-request (unreadable body). |  -  |
| **401** | Problem not-authenticated: no valid sign-in. |  -  |
| **403** | Problem account-not-linked: the login has no linked VCell account; or forbidden: the user is not an administrator, or the login is linked to more than one VCell account. |  -  |
| **415** | Problem about:blank: the request body is not application/json. |  -  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **500** | Problem internal-error: unexpected server error. |  -  |

