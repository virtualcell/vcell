# ServerApi

All URIs are relative to *https://vcell.cam.uchc.edu*

| Method | HTTP request | Description |
|------------- | ------------- | -------------|
| [**getAnnouncement**](ServerApi.md#getAnnouncement) | **GET** /api/v2/announcement | Get the announcement |
| [**getAnnouncementWithHttpInfo**](ServerApi.md#getAnnouncementWithHttpInfo) | **GET** /api/v2/announcement | Get the announcement |
| [**getCapabilities**](ServerApi.md#getCapabilities) | **GET** /api/v2/capabilities | Get the server&#39;s capabilities |
| [**getCapabilitiesWithHttpInfo**](ServerApi.md#getCapabilitiesWithHttpInfo) | **GET** /api/v2/capabilities | Get the server&#39;s capabilities |
| [**getVersion**](ServerApi.md#getVersion) | **GET** /api/v2/version | Get the server&#39;s version and the supported client versions |
| [**getVersionWithHttpInfo**](ServerApi.md#getVersionWithHttpInfo) | **GET** /api/v2/version | Get the server&#39;s version and the supported client versions |



## getAnnouncement

> org.vcell.api.dto.events.Announcement getAnnouncement()

Get the announcement

Returns the announcement this server shows to all users, with when it last changed; 404 when there is none. Changes also arrive as &#39;announcement&#39; events (listMyEvents). Anyone may read it, signed in or not.

### Example

```java
// Import classes:
import org.vcell.restclient.ApiClient;
import org.vcell.restclient.ApiException;
import org.vcell.restclient.Configuration;
import org.vcell.restclient.auth.*;
import org.vcell.restclient.models.*;
import org.vcell.restclient.api.ServerApi;

public class Example {
    public static void main(String[] args) {
        ApiClient defaultClient = Configuration.getDefaultApiClient();
        defaultClient.setBasePath("https://vcell.cam.uchc.edu");
        
        // Configure OAuth2 access token for authorization: openId
        OAuth openId = (OAuth) defaultClient.getAuthentication("openId");
        openId.setAccessToken("YOUR ACCESS TOKEN");

        ServerApi apiInstance = new ServerApi(defaultClient);
        try {
            org.vcell.api.dto.events.Announcement result = apiInstance.getAnnouncement();
            System.out.println(result);
        } catch (ApiException e) {
            System.err.println("Exception when calling ServerApi#getAnnouncement");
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

[**org.vcell.api.dto.events.Announcement**](org.vcell.api.dto.events.Announcement.md)


### Authorization

[openId](../README.md#openId)

### HTTP request headers

- **Content-Type**: Not defined
- **Accept**: application/json, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
| **200** | The current announcement. |  -  |
| **401** | Problem not-authenticated: a token was sent and is not valid (send none to read anonymously). |  -  |
| **403** | Problem forbidden: the login is linked to more than one VCell account. |  -  |
| **404** | Problem not-found: there is no announcement. |  -  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **429** | Problem too-many-requests: an anonymous caller (no token, or a login with no linked VCell account) is over its share of this server, per client address: a burst of requests, a rate a second or an hour, or a number of requests at once. The limits are this server&#39;s settings (per server instance; heavier requests cost more). The member &#39;reason&#39; says which: rate, hourly or concurrency. Wait Retry-After seconds and retry, or sign in, which removes these limits. |  * Retry-After - Seconds to wait before retrying. <br>  |
| **500** | Problem internal-error: unexpected server error. |  -  |
| **503** | Problem service-unavailable: this server&#39;s capacity for anonymous callers is full. Retry after Retry-After seconds, or sign in. |  * Retry-After - Seconds to wait before retrying. <br>  |

## getAnnouncementWithHttpInfo

> ApiResponse<org.vcell.api.dto.events.Announcement> getAnnouncement getAnnouncementWithHttpInfo()

Get the announcement

Returns the announcement this server shows to all users, with when it last changed; 404 when there is none. Changes also arrive as &#39;announcement&#39; events (listMyEvents). Anyone may read it, signed in or not.

### Example

```java
// Import classes:
import org.vcell.restclient.ApiClient;
import org.vcell.restclient.ApiException;
import org.vcell.restclient.ApiResponse;
import org.vcell.restclient.Configuration;
import org.vcell.restclient.auth.*;
import org.vcell.restclient.models.*;
import org.vcell.restclient.api.ServerApi;

public class Example {
    public static void main(String[] args) {
        ApiClient defaultClient = Configuration.getDefaultApiClient();
        defaultClient.setBasePath("https://vcell.cam.uchc.edu");
        
        // Configure OAuth2 access token for authorization: openId
        OAuth openId = (OAuth) defaultClient.getAuthentication("openId");
        openId.setAccessToken("YOUR ACCESS TOKEN");

        ServerApi apiInstance = new ServerApi(defaultClient);
        try {
            ApiResponse<org.vcell.api.dto.events.Announcement> response = apiInstance.getAnnouncementWithHttpInfo();
            System.out.println("Status code: " + response.getStatusCode());
            System.out.println("Response headers: " + response.getHeaders());
            System.out.println("Response body: " + response.getData());
        } catch (ApiException e) {
            System.err.println("Exception when calling ServerApi#getAnnouncement");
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

ApiResponse<[**org.vcell.api.dto.events.Announcement**](org.vcell.api.dto.events.Announcement.md)>


### Authorization

[openId](../README.md#openId)

### HTTP request headers

- **Content-Type**: Not defined
- **Accept**: application/json, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
| **200** | The current announcement. |  -  |
| **401** | Problem not-authenticated: a token was sent and is not valid (send none to read anonymously). |  -  |
| **403** | Problem forbidden: the login is linked to more than one VCell account. |  -  |
| **404** | Problem not-found: there is no announcement. |  -  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **429** | Problem too-many-requests: an anonymous caller (no token, or a login with no linked VCell account) is over its share of this server, per client address: a burst of requests, a rate a second or an hour, or a number of requests at once. The limits are this server&#39;s settings (per server instance; heavier requests cost more). The member &#39;reason&#39; says which: rate, hourly or concurrency. Wait Retry-After seconds and retry, or sign in, which removes these limits. |  * Retry-After - Seconds to wait before retrying. <br>  |
| **500** | Problem internal-error: unexpected server error. |  -  |
| **503** | Problem service-unavailable: this server&#39;s capacity for anonymous callers is full. Retry after Retry-After seconds, or sign in. |  * Retry-After - Seconds to wait before retrying. <br>  |


## getCapabilities

> org.vcell.api.dto.meta.Capabilities getCapabilities()

Get the server&#39;s capabilities

Returns this server&#39;s VCell version, the API areas it serves (core, data) and the feature groups it offers, each a set of /api/v2 endpoints a client switches to together (users.preferences today). Read it once per session: use /api/v2 for a feature group only if it is listed, and the older path otherwise, or when this endpoint answers 404 (an older server). Both lists only grow; ignore identifiers you do not know. Public: no sign-in is needed and the answer is the same for every caller. A token that is sent but invalid or expired gets 401 (not-authenticated).

### Example

```java
// Import classes:
import org.vcell.restclient.ApiClient;
import org.vcell.restclient.ApiException;
import org.vcell.restclient.Configuration;
import org.vcell.restclient.models.*;
import org.vcell.restclient.api.ServerApi;

public class Example {
    public static void main(String[] args) {
        ApiClient defaultClient = Configuration.getDefaultApiClient();
        defaultClient.setBasePath("https://vcell.cam.uchc.edu");

        ServerApi apiInstance = new ServerApi(defaultClient);
        try {
            org.vcell.api.dto.meta.Capabilities result = apiInstance.getCapabilities();
            System.out.println(result);
        } catch (ApiException e) {
            System.err.println("Exception when calling ServerApi#getCapabilities");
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

[**org.vcell.api.dto.meta.Capabilities**](org.vcell.api.dto.meta.Capabilities.md)


### Authorization

No authorization required

### HTTP request headers

- **Content-Type**: Not defined
- **Accept**: application/json, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
| **200** | What this server serves. |  -  |
| **401** | Problem not-authenticated: a token was sent but is invalid or expired. |  -  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **429** | Problem too-many-requests: an anonymous caller (no token, or a login with no linked VCell account) is over its share of this server, per client address: a burst of requests, a rate a second or an hour, or a number of requests at once. The limits are this server&#39;s settings (per server instance; heavier requests cost more). The member &#39;reason&#39; says which: rate, hourly or concurrency. Wait Retry-After seconds and retry, or sign in, which removes these limits. |  * Retry-After - Seconds to wait before retrying. <br>  |
| **500** | Problem internal-error: unexpected server error. |  -  |
| **503** | Problem service-unavailable: this server&#39;s capacity for anonymous callers is full. Retry after Retry-After seconds, or sign in. |  * Retry-After - Seconds to wait before retrying. <br>  |

## getCapabilitiesWithHttpInfo

> ApiResponse<org.vcell.api.dto.meta.Capabilities> getCapabilities getCapabilitiesWithHttpInfo()

Get the server&#39;s capabilities

Returns this server&#39;s VCell version, the API areas it serves (core, data) and the feature groups it offers, each a set of /api/v2 endpoints a client switches to together (users.preferences today). Read it once per session: use /api/v2 for a feature group only if it is listed, and the older path otherwise, or when this endpoint answers 404 (an older server). Both lists only grow; ignore identifiers you do not know. Public: no sign-in is needed and the answer is the same for every caller. A token that is sent but invalid or expired gets 401 (not-authenticated).

### Example

```java
// Import classes:
import org.vcell.restclient.ApiClient;
import org.vcell.restclient.ApiException;
import org.vcell.restclient.ApiResponse;
import org.vcell.restclient.Configuration;
import org.vcell.restclient.models.*;
import org.vcell.restclient.api.ServerApi;

public class Example {
    public static void main(String[] args) {
        ApiClient defaultClient = Configuration.getDefaultApiClient();
        defaultClient.setBasePath("https://vcell.cam.uchc.edu");

        ServerApi apiInstance = new ServerApi(defaultClient);
        try {
            ApiResponse<org.vcell.api.dto.meta.Capabilities> response = apiInstance.getCapabilitiesWithHttpInfo();
            System.out.println("Status code: " + response.getStatusCode());
            System.out.println("Response headers: " + response.getHeaders());
            System.out.println("Response body: " + response.getData());
        } catch (ApiException e) {
            System.err.println("Exception when calling ServerApi#getCapabilities");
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

ApiResponse<[**org.vcell.api.dto.meta.Capabilities**](org.vcell.api.dto.meta.Capabilities.md)>


### Authorization

No authorization required

### HTTP request headers

- **Content-Type**: Not defined
- **Accept**: application/json, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
| **200** | What this server serves. |  -  |
| **401** | Problem not-authenticated: a token was sent but is invalid or expired. |  -  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **429** | Problem too-many-requests: an anonymous caller (no token, or a login with no linked VCell account) is over its share of this server, per client address: a burst of requests, a rate a second or an hour, or a number of requests at once. The limits are this server&#39;s settings (per server instance; heavier requests cost more). The member &#39;reason&#39; says which: rate, hourly or concurrency. Wait Retry-After seconds and retry, or sign in, which removes these limits. |  * Retry-After - Seconds to wait before retrying. <br>  |
| **500** | Problem internal-error: unexpected server error. |  -  |
| **503** | Problem service-unavailable: this server&#39;s capacity for anonymous callers is full. Retry after Retry-After seconds, or sign in. |  * Retry-After - Seconds to wait before retrying. <br>  |


## getVersion

> org.vcell.api.dto.meta.VersionInfo getVersion()

Get the server&#39;s version and the supported client versions

Returns this server&#39;s VCell version, the oldest VCell desktop version this site accepts (minimumClientVersion; null for none), the oldest one it recommends (minimumRecommendedClientVersion; null for none), the current desktop version (currentClientVersion) and where to download it. A VCell desktop below minimumClientVersion must be updated: its other /api/v2 requests are answered 426 (client-too-old). This endpoint is never refused that way. Versions compare by MAJOR.MINOR.PATCH.BUILD. Public: no sign-in is needed and the answer is the same for every caller. A token that is sent but invalid or expired gets 401 (not-authenticated).

### Example

```java
// Import classes:
import org.vcell.restclient.ApiClient;
import org.vcell.restclient.ApiException;
import org.vcell.restclient.Configuration;
import org.vcell.restclient.models.*;
import org.vcell.restclient.api.ServerApi;

public class Example {
    public static void main(String[] args) {
        ApiClient defaultClient = Configuration.getDefaultApiClient();
        defaultClient.setBasePath("https://vcell.cam.uchc.edu");

        ServerApi apiInstance = new ServerApi(defaultClient);
        try {
            org.vcell.api.dto.meta.VersionInfo result = apiInstance.getVersion();
            System.out.println(result);
        } catch (ApiException e) {
            System.err.println("Exception when calling ServerApi#getVersion");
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

[**org.vcell.api.dto.meta.VersionInfo**](org.vcell.api.dto.meta.VersionInfo.md)


### Authorization

No authorization required

### HTTP request headers

- **Content-Type**: Not defined
- **Accept**: application/json, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
| **200** | The server&#39;s version and the supported client versions. |  -  |
| **401** | Problem not-authenticated: a token was sent but is invalid or expired. |  -  |
| **500** | Problem internal-error: unexpected server error. |  -  |

## getVersionWithHttpInfo

> ApiResponse<org.vcell.api.dto.meta.VersionInfo> getVersion getVersionWithHttpInfo()

Get the server&#39;s version and the supported client versions

Returns this server&#39;s VCell version, the oldest VCell desktop version this site accepts (minimumClientVersion; null for none), the oldest one it recommends (minimumRecommendedClientVersion; null for none), the current desktop version (currentClientVersion) and where to download it. A VCell desktop below minimumClientVersion must be updated: its other /api/v2 requests are answered 426 (client-too-old). This endpoint is never refused that way. Versions compare by MAJOR.MINOR.PATCH.BUILD. Public: no sign-in is needed and the answer is the same for every caller. A token that is sent but invalid or expired gets 401 (not-authenticated).

### Example

```java
// Import classes:
import org.vcell.restclient.ApiClient;
import org.vcell.restclient.ApiException;
import org.vcell.restclient.ApiResponse;
import org.vcell.restclient.Configuration;
import org.vcell.restclient.models.*;
import org.vcell.restclient.api.ServerApi;

public class Example {
    public static void main(String[] args) {
        ApiClient defaultClient = Configuration.getDefaultApiClient();
        defaultClient.setBasePath("https://vcell.cam.uchc.edu");

        ServerApi apiInstance = new ServerApi(defaultClient);
        try {
            ApiResponse<org.vcell.api.dto.meta.VersionInfo> response = apiInstance.getVersionWithHttpInfo();
            System.out.println("Status code: " + response.getStatusCode());
            System.out.println("Response headers: " + response.getHeaders());
            System.out.println("Response body: " + response.getData());
        } catch (ApiException e) {
            System.err.println("Exception when calling ServerApi#getVersion");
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

ApiResponse<[**org.vcell.api.dto.meta.VersionInfo**](org.vcell.api.dto.meta.VersionInfo.md)>


### Authorization

No authorization required

### HTTP request headers

- **Content-Type**: Not defined
- **Accept**: application/json, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
| **200** | The server&#39;s version and the supported client versions. |  -  |
| **401** | Problem not-authenticated: a token was sent but is invalid or expired. |  -  |
| **500** | Problem internal-error: unexpected server error. |  -  |

