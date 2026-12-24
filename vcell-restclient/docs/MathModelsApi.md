# MathModelsApi

All URIs are relative to *https://vcell.cam.uchc.edu*

| Method | HTTP request | Description |
|------------- | ------------- | -------------|
| [**getMathModelAccess**](MathModelsApi.md#getMathModelAccess) | **GET** /api/v2/mathmodels/{mathModelId}/access | Get who may read a MathModel |
| [**getMathModelAccessWithHttpInfo**](MathModelsApi.md#getMathModelAccessWithHttpInfo) | **GET** /api/v2/mathmodels/{mathModelId}/access | Get who may read a MathModel |
| [**getMathModelCurationStatus**](MathModelsApi.md#getMathModelCurationStatus) | **GET** /api/v2/mathmodels/{mathModelId}/curation-status | Get a MathModel&#39;s curation state |
| [**getMathModelCurationStatusWithHttpInfo**](MathModelsApi.md#getMathModelCurationStatusWithHttpInfo) | **GET** /api/v2/mathmodels/{mathModelId}/curation-status | Get a MathModel&#39;s curation state |
| [**getMathModelVersionName**](MathModelsApi.md#getMathModelVersionName) | **GET** /api/v2/mathmodels/{mathModelId}/version-name | Get a MathModel version&#39;s name |
| [**getMathModelVersionNameWithHttpInfo**](MathModelsApi.md#getMathModelVersionNameWithHttpInfo) | **GET** /api/v2/mathmodels/{mathModelId}/version-name | Get a MathModel version&#39;s name |
| [**listMathModelGeometries**](MathModelsApi.md#listMathModelGeometries) | **GET** /api/v2/mathmodels/{mathModelId}/geometries | List a MathModel&#39;s geometries |
| [**listMathModelGeometriesWithHttpInfo**](MathModelsApi.md#listMathModelGeometriesWithHttpInfo) | **GET** /api/v2/mathmodels/{mathModelId}/geometries | List a MathModel&#39;s geometries |
| [**replaceMathModelAccess**](MathModelsApi.md#replaceMathModelAccess) | **PUT** /api/v2/mathmodels/{mathModelId}/access | Set who may read a MathModel |
| [**replaceMathModelAccessWithHttpInfo**](MathModelsApi.md#replaceMathModelAccessWithHttpInfo) | **PUT** /api/v2/mathmodels/{mathModelId}/access | Set who may read a MathModel |
| [**replaceMathModelCurationStatus**](MathModelsApi.md#replaceMathModelCurationStatus) | **PUT** /api/v2/mathmodels/{mathModelId}/curation-status | Set a MathModel&#39;s curation state |
| [**replaceMathModelCurationStatusWithHttpInfo**](MathModelsApi.md#replaceMathModelCurationStatusWithHttpInfo) | **PUT** /api/v2/mathmodels/{mathModelId}/curation-status | Set a MathModel&#39;s curation state |
| [**replaceMathModelVersionName**](MathModelsApi.md#replaceMathModelVersionName) | **PUT** /api/v2/mathmodels/{mathModelId}/version-name | Name, rename or unname a MathModel version |
| [**replaceMathModelVersionNameWithHttpInfo**](MathModelsApi.md#replaceMathModelVersionNameWithHttpInfo) | **PUT** /api/v2/mathmodels/{mathModelId}/version-name | Name, rename or unname a MathModel version |



## getMathModelAccess

> org.vcell.api.dto.documents.DocumentAccess getMathModelAccess(mathModelId)

Get who may read a MathModel

Returns who may read this MathModel version: only its owner (&#39;private&#39;), everyone (&#39;public&#39;), or its owner and the users it is shared with (&#39;shared&#39;). The owner and administrators also get the users, in &#39;sharedWith&#39;; any other reader gets the visibility only (&#39;sharedWith&#39; absent). The ETag header identifies the setting; the owner sends it back in If-Match when replacing it. Readers other than the owner and administrators get an ETag made from what they are shown, which does not change when only the users the version is shared with change. Readable by whoever can read the version: its owner, administrators, members of the group it is shared with, and anyone, without signing in, when it is public. A login with no linked VCell account is treated as anonymous. Anyone else gets 404 (not-found), as for a MathModel that does not exist. A token that is sent but invalid or expired gets 401 (not-authenticated).

### Example

```java
// Import classes:
import org.vcell.restclient.ApiClient;
import org.vcell.restclient.ApiException;
import org.vcell.restclient.Configuration;
import org.vcell.restclient.auth.*;
import org.vcell.restclient.models.*;
import org.vcell.restclient.api.MathModelsApi;

public class Example {
    public static void main(String[] args) {
        ApiClient defaultClient = Configuration.getDefaultApiClient();
        defaultClient.setBasePath("https://vcell.cam.uchc.edu");
        
        // Configure OAuth2 access token for authorization: openId
        OAuth openId = (OAuth) defaultClient.getAuthentication("openId");
        openId.setAccessToken("YOUR ACCESS TOKEN");

        MathModelsApi apiInstance = new MathModelsApi(defaultClient);
        String mathModelId = "301234567"; // String | The MathModel version.
        try {
            org.vcell.api.dto.documents.DocumentAccess result = apiInstance.getMathModelAccess(mathModelId);
            System.out.println(result);
        } catch (ApiException e) {
            System.err.println("Exception when calling MathModelsApi#getMathModelAccess");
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

[**org.vcell.api.dto.documents.DocumentAccess**](org.vcell.api.dto.documents.DocumentAccess.md)


### Authorization

[openId](../README.md#openId)

### HTTP request headers

- **Content-Type**: Not defined
- **Accept**: application/json, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
| **200** | The version&#39;s access setting. |  * ETag - Identifies the version of the content returned (see the operation). <br>  |
| **400** | Problem validation-failed: the MathModel id is not a number (errors[] code invalid-id). |  -  |
| **401** | Problem not-authenticated: a token was sent but is invalid or expired. |  -  |
| **403** | Problem forbidden: a token was sent for a login linked to more than one VCell account. (A login with no linked account reads as anonymous.) |  -  |
| **404** | Problem not-found: no such MathModel, or not one the caller can read. |  -  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **429** | Problem too-many-requests: an anonymous caller (no token, or a login with no linked VCell account) is over its share of this server, per client address: a burst of requests, a rate a second or an hour, or a number of requests at once. The limits are this server&#39;s settings (per server instance; heavier requests cost more). The member &#39;reason&#39; says which: rate, hourly or concurrency. Wait Retry-After seconds and retry, or sign in, which removes these limits. |  * Retry-After - Seconds to wait before retrying. <br>  |
| **500** | Problem internal-error: unexpected server error. |  -  |
| **503** | Problem service-unavailable: this server&#39;s capacity for anonymous callers is full. Retry after Retry-After seconds, or sign in. |  * Retry-After - Seconds to wait before retrying. <br>  |

## getMathModelAccessWithHttpInfo

> ApiResponse<org.vcell.api.dto.documents.DocumentAccess> getMathModelAccess getMathModelAccessWithHttpInfo(mathModelId)

Get who may read a MathModel

Returns who may read this MathModel version: only its owner (&#39;private&#39;), everyone (&#39;public&#39;), or its owner and the users it is shared with (&#39;shared&#39;). The owner and administrators also get the users, in &#39;sharedWith&#39;; any other reader gets the visibility only (&#39;sharedWith&#39; absent). The ETag header identifies the setting; the owner sends it back in If-Match when replacing it. Readers other than the owner and administrators get an ETag made from what they are shown, which does not change when only the users the version is shared with change. Readable by whoever can read the version: its owner, administrators, members of the group it is shared with, and anyone, without signing in, when it is public. A login with no linked VCell account is treated as anonymous. Anyone else gets 404 (not-found), as for a MathModel that does not exist. A token that is sent but invalid or expired gets 401 (not-authenticated).

### Example

```java
// Import classes:
import org.vcell.restclient.ApiClient;
import org.vcell.restclient.ApiException;
import org.vcell.restclient.ApiResponse;
import org.vcell.restclient.Configuration;
import org.vcell.restclient.auth.*;
import org.vcell.restclient.models.*;
import org.vcell.restclient.api.MathModelsApi;

public class Example {
    public static void main(String[] args) {
        ApiClient defaultClient = Configuration.getDefaultApiClient();
        defaultClient.setBasePath("https://vcell.cam.uchc.edu");
        
        // Configure OAuth2 access token for authorization: openId
        OAuth openId = (OAuth) defaultClient.getAuthentication("openId");
        openId.setAccessToken("YOUR ACCESS TOKEN");

        MathModelsApi apiInstance = new MathModelsApi(defaultClient);
        String mathModelId = "301234567"; // String | The MathModel version.
        try {
            ApiResponse<org.vcell.api.dto.documents.DocumentAccess> response = apiInstance.getMathModelAccessWithHttpInfo(mathModelId);
            System.out.println("Status code: " + response.getStatusCode());
            System.out.println("Response headers: " + response.getHeaders());
            System.out.println("Response body: " + response.getData());
        } catch (ApiException e) {
            System.err.println("Exception when calling MathModelsApi#getMathModelAccess");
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

ApiResponse<[**org.vcell.api.dto.documents.DocumentAccess**](org.vcell.api.dto.documents.DocumentAccess.md)>


### Authorization

[openId](../README.md#openId)

### HTTP request headers

- **Content-Type**: Not defined
- **Accept**: application/json, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
| **200** | The version&#39;s access setting. |  * ETag - Identifies the version of the content returned (see the operation). <br>  |
| **400** | Problem validation-failed: the MathModel id is not a number (errors[] code invalid-id). |  -  |
| **401** | Problem not-authenticated: a token was sent but is invalid or expired. |  -  |
| **403** | Problem forbidden: a token was sent for a login linked to more than one VCell account. (A login with no linked account reads as anonymous.) |  -  |
| **404** | Problem not-found: no such MathModel, or not one the caller can read. |  -  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **429** | Problem too-many-requests: an anonymous caller (no token, or a login with no linked VCell account) is over its share of this server, per client address: a burst of requests, a rate a second or an hour, or a number of requests at once. The limits are this server&#39;s settings (per server instance; heavier requests cost more). The member &#39;reason&#39; says which: rate, hourly or concurrency. Wait Retry-After seconds and retry, or sign in, which removes these limits. |  * Retry-After - Seconds to wait before retrying. <br>  |
| **500** | Problem internal-error: unexpected server error. |  -  |
| **503** | Problem service-unavailable: this server&#39;s capacity for anonymous callers is full. Retry after Retry-After seconds, or sign in. |  * Retry-After - Seconds to wait before retrying. <br>  |


## getMathModelCurationStatus

> org.vcell.api.dto.documents.CurationStatus getMathModelCurationStatus(mathModelId)

Get a MathModel&#39;s curation state

Returns the curation state of this MathModel version: &#39;current&#39;, &#39;archived&#39; or &#39;published&#39;. Readable by whoever can read the version: its owner, administrators, members of the group it is shared with, and anyone, without signing in, when it is public. A login with no linked VCell account is treated as anonymous. Anyone else gets 404 (not-found), as for a MathModel that does not exist. A token that is sent but invalid or expired gets 401 (not-authenticated).

### Example

```java
// Import classes:
import org.vcell.restclient.ApiClient;
import org.vcell.restclient.ApiException;
import org.vcell.restclient.Configuration;
import org.vcell.restclient.auth.*;
import org.vcell.restclient.models.*;
import org.vcell.restclient.api.MathModelsApi;

public class Example {
    public static void main(String[] args) {
        ApiClient defaultClient = Configuration.getDefaultApiClient();
        defaultClient.setBasePath("https://vcell.cam.uchc.edu");
        
        // Configure OAuth2 access token for authorization: openId
        OAuth openId = (OAuth) defaultClient.getAuthentication("openId");
        openId.setAccessToken("YOUR ACCESS TOKEN");

        MathModelsApi apiInstance = new MathModelsApi(defaultClient);
        String mathModelId = "301234567"; // String | The MathModel version.
        try {
            org.vcell.api.dto.documents.CurationStatus result = apiInstance.getMathModelCurationStatus(mathModelId);
            System.out.println(result);
        } catch (ApiException e) {
            System.err.println("Exception when calling MathModelsApi#getMathModelCurationStatus");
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

[**org.vcell.api.dto.documents.CurationStatus**](org.vcell.api.dto.documents.CurationStatus.md)


### Authorization

[openId](../README.md#openId)

### HTTP request headers

- **Content-Type**: Not defined
- **Accept**: application/json, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
| **200** | The version&#39;s curation state. |  -  |
| **400** | Problem validation-failed: the MathModel id is not a number (errors[] code invalid-id). |  -  |
| **401** | Problem not-authenticated: a token was sent but is invalid or expired. |  -  |
| **403** | Problem forbidden: a token was sent for a login linked to more than one VCell account. (A login with no linked account reads as anonymous.) |  -  |
| **404** | Problem not-found: no such MathModel, or not one the caller can read. |  -  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **429** | Problem too-many-requests: an anonymous caller (no token, or a login with no linked VCell account) is over its share of this server, per client address: a burst of requests, a rate a second or an hour, or a number of requests at once. The limits are this server&#39;s settings (per server instance; heavier requests cost more). The member &#39;reason&#39; says which: rate, hourly or concurrency. Wait Retry-After seconds and retry, or sign in, which removes these limits. |  * Retry-After - Seconds to wait before retrying. <br>  |
| **500** | Problem internal-error: unexpected server error. |  -  |
| **503** | Problem service-unavailable: this server&#39;s capacity for anonymous callers is full. Retry after Retry-After seconds, or sign in. |  * Retry-After - Seconds to wait before retrying. <br>  |

## getMathModelCurationStatusWithHttpInfo

> ApiResponse<org.vcell.api.dto.documents.CurationStatus> getMathModelCurationStatus getMathModelCurationStatusWithHttpInfo(mathModelId)

Get a MathModel&#39;s curation state

Returns the curation state of this MathModel version: &#39;current&#39;, &#39;archived&#39; or &#39;published&#39;. Readable by whoever can read the version: its owner, administrators, members of the group it is shared with, and anyone, without signing in, when it is public. A login with no linked VCell account is treated as anonymous. Anyone else gets 404 (not-found), as for a MathModel that does not exist. A token that is sent but invalid or expired gets 401 (not-authenticated).

### Example

```java
// Import classes:
import org.vcell.restclient.ApiClient;
import org.vcell.restclient.ApiException;
import org.vcell.restclient.ApiResponse;
import org.vcell.restclient.Configuration;
import org.vcell.restclient.auth.*;
import org.vcell.restclient.models.*;
import org.vcell.restclient.api.MathModelsApi;

public class Example {
    public static void main(String[] args) {
        ApiClient defaultClient = Configuration.getDefaultApiClient();
        defaultClient.setBasePath("https://vcell.cam.uchc.edu");
        
        // Configure OAuth2 access token for authorization: openId
        OAuth openId = (OAuth) defaultClient.getAuthentication("openId");
        openId.setAccessToken("YOUR ACCESS TOKEN");

        MathModelsApi apiInstance = new MathModelsApi(defaultClient);
        String mathModelId = "301234567"; // String | The MathModel version.
        try {
            ApiResponse<org.vcell.api.dto.documents.CurationStatus> response = apiInstance.getMathModelCurationStatusWithHttpInfo(mathModelId);
            System.out.println("Status code: " + response.getStatusCode());
            System.out.println("Response headers: " + response.getHeaders());
            System.out.println("Response body: " + response.getData());
        } catch (ApiException e) {
            System.err.println("Exception when calling MathModelsApi#getMathModelCurationStatus");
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

ApiResponse<[**org.vcell.api.dto.documents.CurationStatus**](org.vcell.api.dto.documents.CurationStatus.md)>


### Authorization

[openId](../README.md#openId)

### HTTP request headers

- **Content-Type**: Not defined
- **Accept**: application/json, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
| **200** | The version&#39;s curation state. |  -  |
| **400** | Problem validation-failed: the MathModel id is not a number (errors[] code invalid-id). |  -  |
| **401** | Problem not-authenticated: a token was sent but is invalid or expired. |  -  |
| **403** | Problem forbidden: a token was sent for a login linked to more than one VCell account. (A login with no linked account reads as anonymous.) |  -  |
| **404** | Problem not-found: no such MathModel, or not one the caller can read. |  -  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **429** | Problem too-many-requests: an anonymous caller (no token, or a login with no linked VCell account) is over its share of this server, per client address: a burst of requests, a rate a second or an hour, or a number of requests at once. The limits are this server&#39;s settings (per server instance; heavier requests cost more). The member &#39;reason&#39; says which: rate, hourly or concurrency. Wait Retry-After seconds and retry, or sign in, which removes these limits. |  * Retry-After - Seconds to wait before retrying. <br>  |
| **500** | Problem internal-error: unexpected server error. |  -  |
| **503** | Problem service-unavailable: this server&#39;s capacity for anonymous callers is full. Retry after Retry-After seconds, or sign in. |  * Retry-After - Seconds to wait before retrying. <br>  |


## getMathModelVersionName

> org.vcell.api.dto.documents.VersionName getMathModelVersionName(mathModelId)

Get a MathModel version&#39;s name

Returns the name of this MathModel version. A version with a name is an Official version, one its owner chose to keep. One without has no &#39;name&#39; in the response: it is a Backup version, saved along the way, or was saved before versions could have names (before VCell 8.4) and counts as Official too. Readable by whoever can read the version: its owner, administrators, members of the group it is shared with, and anyone, without signing in, when it is public. A login with no linked VCell account is treated as anonymous. Anyone else gets 404 (not-found), as for a MathModel that does not exist. A token that is sent but invalid or expired gets 401 (not-authenticated).

### Example

```java
// Import classes:
import org.vcell.restclient.ApiClient;
import org.vcell.restclient.ApiException;
import org.vcell.restclient.Configuration;
import org.vcell.restclient.auth.*;
import org.vcell.restclient.models.*;
import org.vcell.restclient.api.MathModelsApi;

public class Example {
    public static void main(String[] args) {
        ApiClient defaultClient = Configuration.getDefaultApiClient();
        defaultClient.setBasePath("https://vcell.cam.uchc.edu");
        
        // Configure OAuth2 access token for authorization: openId
        OAuth openId = (OAuth) defaultClient.getAuthentication("openId");
        openId.setAccessToken("YOUR ACCESS TOKEN");

        MathModelsApi apiInstance = new MathModelsApi(defaultClient);
        String mathModelId = "201234567"; // String | The MathModel version.
        try {
            org.vcell.api.dto.documents.VersionName result = apiInstance.getMathModelVersionName(mathModelId);
            System.out.println(result);
        } catch (ApiException e) {
            System.err.println("Exception when calling MathModelsApi#getMathModelVersionName");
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

[**org.vcell.api.dto.documents.VersionName**](org.vcell.api.dto.documents.VersionName.md)


### Authorization

[openId](../README.md#openId)

### HTTP request headers

- **Content-Type**: Not defined
- **Accept**: application/json, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
| **200** | The version&#39;s name; no &#39;name&#39; when it has none. |  -  |
| **400** | Problem validation-failed: the MathModel id is not a number (errors[] code invalid-id). |  -  |
| **401** | Problem not-authenticated: a token was sent but is invalid or expired. |  -  |
| **403** | Problem forbidden: a token was sent for a login linked to more than one VCell account. (A login with no linked account reads as anonymous.) |  -  |
| **404** | Problem not-found: no such MathModel, or not one the caller can read. |  -  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **429** | Problem too-many-requests: an anonymous caller (no token, or a login with no linked VCell account) is over its share of this server, per client address: a burst of requests, a rate a second or an hour, or a number of requests at once. The limits are this server&#39;s settings (per server instance; heavier requests cost more). The member &#39;reason&#39; says which: rate, hourly or concurrency. Wait Retry-After seconds and retry, or sign in, which removes these limits. |  * Retry-After - Seconds to wait before retrying. <br>  |
| **500** | Problem internal-error: unexpected server error. |  -  |
| **503** | Problem service-unavailable: this server&#39;s capacity for anonymous callers is full. Retry after Retry-After seconds, or sign in. |  * Retry-After - Seconds to wait before retrying. <br>  |

## getMathModelVersionNameWithHttpInfo

> ApiResponse<org.vcell.api.dto.documents.VersionName> getMathModelVersionName getMathModelVersionNameWithHttpInfo(mathModelId)

Get a MathModel version&#39;s name

Returns the name of this MathModel version. A version with a name is an Official version, one its owner chose to keep. One without has no &#39;name&#39; in the response: it is a Backup version, saved along the way, or was saved before versions could have names (before VCell 8.4) and counts as Official too. Readable by whoever can read the version: its owner, administrators, members of the group it is shared with, and anyone, without signing in, when it is public. A login with no linked VCell account is treated as anonymous. Anyone else gets 404 (not-found), as for a MathModel that does not exist. A token that is sent but invalid or expired gets 401 (not-authenticated).

### Example

```java
// Import classes:
import org.vcell.restclient.ApiClient;
import org.vcell.restclient.ApiException;
import org.vcell.restclient.ApiResponse;
import org.vcell.restclient.Configuration;
import org.vcell.restclient.auth.*;
import org.vcell.restclient.models.*;
import org.vcell.restclient.api.MathModelsApi;

public class Example {
    public static void main(String[] args) {
        ApiClient defaultClient = Configuration.getDefaultApiClient();
        defaultClient.setBasePath("https://vcell.cam.uchc.edu");
        
        // Configure OAuth2 access token for authorization: openId
        OAuth openId = (OAuth) defaultClient.getAuthentication("openId");
        openId.setAccessToken("YOUR ACCESS TOKEN");

        MathModelsApi apiInstance = new MathModelsApi(defaultClient);
        String mathModelId = "201234567"; // String | The MathModel version.
        try {
            ApiResponse<org.vcell.api.dto.documents.VersionName> response = apiInstance.getMathModelVersionNameWithHttpInfo(mathModelId);
            System.out.println("Status code: " + response.getStatusCode());
            System.out.println("Response headers: " + response.getHeaders());
            System.out.println("Response body: " + response.getData());
        } catch (ApiException e) {
            System.err.println("Exception when calling MathModelsApi#getMathModelVersionName");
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

ApiResponse<[**org.vcell.api.dto.documents.VersionName**](org.vcell.api.dto.documents.VersionName.md)>


### Authorization

[openId](../README.md#openId)

### HTTP request headers

- **Content-Type**: Not defined
- **Accept**: application/json, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
| **200** | The version&#39;s name; no &#39;name&#39; when it has none. |  -  |
| **400** | Problem validation-failed: the MathModel id is not a number (errors[] code invalid-id). |  -  |
| **401** | Problem not-authenticated: a token was sent but is invalid or expired. |  -  |
| **403** | Problem forbidden: a token was sent for a login linked to more than one VCell account. (A login with no linked account reads as anonymous.) |  -  |
| **404** | Problem not-found: no such MathModel, or not one the caller can read. |  -  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **429** | Problem too-many-requests: an anonymous caller (no token, or a login with no linked VCell account) is over its share of this server, per client address: a burst of requests, a rate a second or an hour, or a number of requests at once. The limits are this server&#39;s settings (per server instance; heavier requests cost more). The member &#39;reason&#39; says which: rate, hourly or concurrency. Wait Retry-After seconds and retry, or sign in, which removes these limits. |  * Retry-After - Seconds to wait before retrying. <br>  |
| **500** | Problem internal-error: unexpected server error. |  -  |
| **503** | Problem service-unavailable: this server&#39;s capacity for anonymous callers is full. Retry after Retry-After seconds, or sign in. |  * Retry-After - Seconds to wait before retrying. <br>  |


## listMathModelGeometries

> org.vcell.api.dto.documents.DocumentGeometries listMathModelGeometries(mathModelId)

List a MathModel&#39;s geometries

Returns the geometry of this MathModel version when it is spatial: its id, name and dimension (1 to 3), as the list&#39;s one entry; a compartmental MathModel gives an empty list. Readable by whoever can read the version: its owner, administrators, members of the group it is shared with, and anyone, without signing in, when it is public. A login with no linked VCell account is treated as anonymous. Anyone else gets 404 (not-found), as for a MathModel that does not exist. A token that is sent but invalid or expired gets 401 (not-authenticated).

### Example

```java
// Import classes:
import org.vcell.restclient.ApiClient;
import org.vcell.restclient.ApiException;
import org.vcell.restclient.Configuration;
import org.vcell.restclient.auth.*;
import org.vcell.restclient.models.*;
import org.vcell.restclient.api.MathModelsApi;

public class Example {
    public static void main(String[] args) {
        ApiClient defaultClient = Configuration.getDefaultApiClient();
        defaultClient.setBasePath("https://vcell.cam.uchc.edu");
        
        // Configure OAuth2 access token for authorization: openId
        OAuth openId = (OAuth) defaultClient.getAuthentication("openId");
        openId.setAccessToken("YOUR ACCESS TOKEN");

        MathModelsApi apiInstance = new MathModelsApi(defaultClient);
        String mathModelId = "201234567"; // String | The MathModel version.
        try {
            org.vcell.api.dto.documents.DocumentGeometries result = apiInstance.listMathModelGeometries(mathModelId);
            System.out.println(result);
        } catch (ApiException e) {
            System.err.println("Exception when calling MathModelsApi#listMathModelGeometries");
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

[**org.vcell.api.dto.documents.DocumentGeometries**](org.vcell.api.dto.documents.DocumentGeometries.md)


### Authorization

[openId](../README.md#openId)

### HTTP request headers

- **Content-Type**: Not defined
- **Accept**: application/json, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
| **200** | The version&#39;s spatial geometry, if any. |  -  |
| **400** | Problem validation-failed: the MathModel id is not a number (errors[] code invalid-id). |  -  |
| **401** | Problem not-authenticated: a token was sent but is invalid or expired. |  -  |
| **403** | Problem forbidden: a token was sent for a login linked to more than one VCell account. (A login with no linked account reads as anonymous.) |  -  |
| **404** | Problem not-found: no such MathModel, or not one the caller can read. |  -  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **429** | Problem too-many-requests: an anonymous caller (no token, or a login with no linked VCell account) is over its share of this server, per client address: a burst of requests, a rate a second or an hour, or a number of requests at once. The limits are this server&#39;s settings (per server instance; heavier requests cost more). The member &#39;reason&#39; says which: rate, hourly or concurrency. Wait Retry-After seconds and retry, or sign in, which removes these limits. |  * Retry-After - Seconds to wait before retrying. <br>  |
| **500** | Problem internal-error: unexpected server error. |  -  |
| **503** | Problem service-unavailable: this server&#39;s capacity for anonymous callers is full. Retry after Retry-After seconds, or sign in. |  * Retry-After - Seconds to wait before retrying. <br>  |

## listMathModelGeometriesWithHttpInfo

> ApiResponse<org.vcell.api.dto.documents.DocumentGeometries> listMathModelGeometries listMathModelGeometriesWithHttpInfo(mathModelId)

List a MathModel&#39;s geometries

Returns the geometry of this MathModel version when it is spatial: its id, name and dimension (1 to 3), as the list&#39;s one entry; a compartmental MathModel gives an empty list. Readable by whoever can read the version: its owner, administrators, members of the group it is shared with, and anyone, without signing in, when it is public. A login with no linked VCell account is treated as anonymous. Anyone else gets 404 (not-found), as for a MathModel that does not exist. A token that is sent but invalid or expired gets 401 (not-authenticated).

### Example

```java
// Import classes:
import org.vcell.restclient.ApiClient;
import org.vcell.restclient.ApiException;
import org.vcell.restclient.ApiResponse;
import org.vcell.restclient.Configuration;
import org.vcell.restclient.auth.*;
import org.vcell.restclient.models.*;
import org.vcell.restclient.api.MathModelsApi;

public class Example {
    public static void main(String[] args) {
        ApiClient defaultClient = Configuration.getDefaultApiClient();
        defaultClient.setBasePath("https://vcell.cam.uchc.edu");
        
        // Configure OAuth2 access token for authorization: openId
        OAuth openId = (OAuth) defaultClient.getAuthentication("openId");
        openId.setAccessToken("YOUR ACCESS TOKEN");

        MathModelsApi apiInstance = new MathModelsApi(defaultClient);
        String mathModelId = "201234567"; // String | The MathModel version.
        try {
            ApiResponse<org.vcell.api.dto.documents.DocumentGeometries> response = apiInstance.listMathModelGeometriesWithHttpInfo(mathModelId);
            System.out.println("Status code: " + response.getStatusCode());
            System.out.println("Response headers: " + response.getHeaders());
            System.out.println("Response body: " + response.getData());
        } catch (ApiException e) {
            System.err.println("Exception when calling MathModelsApi#listMathModelGeometries");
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

ApiResponse<[**org.vcell.api.dto.documents.DocumentGeometries**](org.vcell.api.dto.documents.DocumentGeometries.md)>


### Authorization

[openId](../README.md#openId)

### HTTP request headers

- **Content-Type**: Not defined
- **Accept**: application/json, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
| **200** | The version&#39;s spatial geometry, if any. |  -  |
| **400** | Problem validation-failed: the MathModel id is not a number (errors[] code invalid-id). |  -  |
| **401** | Problem not-authenticated: a token was sent but is invalid or expired. |  -  |
| **403** | Problem forbidden: a token was sent for a login linked to more than one VCell account. (A login with no linked account reads as anonymous.) |  -  |
| **404** | Problem not-found: no such MathModel, or not one the caller can read. |  -  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **429** | Problem too-many-requests: an anonymous caller (no token, or a login with no linked VCell account) is over its share of this server, per client address: a burst of requests, a rate a second or an hour, or a number of requests at once. The limits are this server&#39;s settings (per server instance; heavier requests cost more). The member &#39;reason&#39; says which: rate, hourly or concurrency. Wait Retry-After seconds and retry, or sign in, which removes these limits. |  * Retry-After - Seconds to wait before retrying. <br>  |
| **500** | Problem internal-error: unexpected server error. |  -  |
| **503** | Problem service-unavailable: this server&#39;s capacity for anonymous callers is full. Retry after Retry-After seconds, or sign in. |  * Retry-After - Seconds to wait before retrying. <br>  |


## replaceMathModelAccess

> org.vcell.api.dto.documents.DocumentAccess replaceMathModelAccess(mathModelId, orgVcellApiDtoDocumentsDocumentAccess, ifMatch)

Set who may read a MathModel

Replaces who may read this MathModel version with the setting sent: &#39;private&#39;, &#39;public&#39;, or &#39;shared&#39; with the users listed by user name in &#39;sharedWith&#39; (1 to 100; more is 413, request-too-large). The whole setting is applied at once, or nothing is: a user name with no VCell account, the owner, a user listed twice or a &#39;userId&#39; that is not the named user&#39;s id refuses the request with 400 (validation-failed, errors[] codes unknown-user, owner-in-list, duplicate-user, user-id-mismatch). Only this version changes; other versions of the document keep their own setting. A published version stays public: changing it is refused with 409 (document-published). Send the ETag of the setting you read in If-Match: if the setting changed since, the request is refused with 412 (precondition-failed) and nothing changes. Sending the setting the version already has changes nothing and answers 200. Only the owner may call this: a caller who can read the version but does not own it, administrators included, gets 403 (forbidden); one who cannot read it gets 404 (not-found). Requires a signed-in user with a linked VCell account: anonymous callers get 401 (not-authenticated), a login with no linked account 403 (account-not-linked).

### Example

```java
// Import classes:
import org.vcell.restclient.ApiClient;
import org.vcell.restclient.ApiException;
import org.vcell.restclient.Configuration;
import org.vcell.restclient.auth.*;
import org.vcell.restclient.models.*;
import org.vcell.restclient.api.MathModelsApi;

public class Example {
    public static void main(String[] args) {
        ApiClient defaultClient = Configuration.getDefaultApiClient();
        defaultClient.setBasePath("https://vcell.cam.uchc.edu");
        
        // Configure OAuth2 access token for authorization: openId
        OAuth openId = (OAuth) defaultClient.getAuthentication("openId");
        openId.setAccessToken("YOUR ACCESS TOKEN");

        MathModelsApi apiInstance = new MathModelsApi(defaultClient);
        String mathModelId = "301234567"; // String | The MathModel version.
        org.vcell.api.dto.documents.DocumentAccess orgVcellApiDtoDocumentsDocumentAccess = new org.vcell.api.dto.documents.DocumentAccess(); // org.vcell.api.dto.documents.DocumentAccess | 
        String ifMatch = "ifMatch_example"; // String | The ETag of the access setting as read (GET). If the setting changed since, the request is refused with 412.
        try {
            org.vcell.api.dto.documents.DocumentAccess result = apiInstance.replaceMathModelAccess(mathModelId, orgVcellApiDtoDocumentsDocumentAccess, ifMatch);
            System.out.println(result);
        } catch (ApiException e) {
            System.err.println("Exception when calling MathModelsApi#replaceMathModelAccess");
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
| **orgVcellApiDtoDocumentsDocumentAccess** | [**org.vcell.api.dto.documents.DocumentAccess**](org.vcell.api.dto.documents.DocumentAccess.md)|  | |
| **ifMatch** | **String**| The ETag of the access setting as read (GET). If the setting changed since, the request is refused with 412. | [optional] |

### Return type

[**org.vcell.api.dto.documents.DocumentAccess**](org.vcell.api.dto.documents.DocumentAccess.md)


### Authorization

[openId](../README.md#openId)

### HTTP request headers

- **Content-Type**: application/json
- **Accept**: application/json, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
| **200** | The version&#39;s access setting, now stored. |  * ETag - Identifies the version of the content returned (see the operation). <br>  |
| **400** | Problem validation-failed (errors[] code invalid-id for the MathModel id; required or invalid-value for the visibility; members-not-allowed, members-required, unknown-user, owner-in-list, duplicate-user or user-id-mismatch for the users) or bad-request (unreadable body). |  -  |
| **401** | Problem not-authenticated: no valid sign-in. |  -  |
| **403** | Problem forbidden: the caller can read the MathModel but does not own it, or the login is linked to more than one VCell account; or account-not-linked: the login has no linked VCell account. |  -  |
| **404** | Problem not-found: no such MathModel, or not one the caller can read. |  -  |
| **409** | Problem document-published: the version is published, and stays public. |  -  |
| **412** | Problem precondition-failed: the access setting changed since it was read (If-Match), or while it was being replaced. |  -  |
| **413** | Problem request-too-large: more than 100 users in &#39;sharedWith&#39;. |  -  |
| **415** | Problem about:blank: the request body is not application/json. |  -  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **500** | Problem internal-error: unexpected server error. |  -  |
| **503** | Problem service-unavailable: another request held the version for longer than the server waits; nothing was changed. Retry after the Retry-After delay. |  * Retry-After - Seconds to wait before retrying. <br>  |

## replaceMathModelAccessWithHttpInfo

> ApiResponse<org.vcell.api.dto.documents.DocumentAccess> replaceMathModelAccess replaceMathModelAccessWithHttpInfo(mathModelId, orgVcellApiDtoDocumentsDocumentAccess, ifMatch)

Set who may read a MathModel

Replaces who may read this MathModel version with the setting sent: &#39;private&#39;, &#39;public&#39;, or &#39;shared&#39; with the users listed by user name in &#39;sharedWith&#39; (1 to 100; more is 413, request-too-large). The whole setting is applied at once, or nothing is: a user name with no VCell account, the owner, a user listed twice or a &#39;userId&#39; that is not the named user&#39;s id refuses the request with 400 (validation-failed, errors[] codes unknown-user, owner-in-list, duplicate-user, user-id-mismatch). Only this version changes; other versions of the document keep their own setting. A published version stays public: changing it is refused with 409 (document-published). Send the ETag of the setting you read in If-Match: if the setting changed since, the request is refused with 412 (precondition-failed) and nothing changes. Sending the setting the version already has changes nothing and answers 200. Only the owner may call this: a caller who can read the version but does not own it, administrators included, gets 403 (forbidden); one who cannot read it gets 404 (not-found). Requires a signed-in user with a linked VCell account: anonymous callers get 401 (not-authenticated), a login with no linked account 403 (account-not-linked).

### Example

```java
// Import classes:
import org.vcell.restclient.ApiClient;
import org.vcell.restclient.ApiException;
import org.vcell.restclient.ApiResponse;
import org.vcell.restclient.Configuration;
import org.vcell.restclient.auth.*;
import org.vcell.restclient.models.*;
import org.vcell.restclient.api.MathModelsApi;

public class Example {
    public static void main(String[] args) {
        ApiClient defaultClient = Configuration.getDefaultApiClient();
        defaultClient.setBasePath("https://vcell.cam.uchc.edu");
        
        // Configure OAuth2 access token for authorization: openId
        OAuth openId = (OAuth) defaultClient.getAuthentication("openId");
        openId.setAccessToken("YOUR ACCESS TOKEN");

        MathModelsApi apiInstance = new MathModelsApi(defaultClient);
        String mathModelId = "301234567"; // String | The MathModel version.
        org.vcell.api.dto.documents.DocumentAccess orgVcellApiDtoDocumentsDocumentAccess = new org.vcell.api.dto.documents.DocumentAccess(); // org.vcell.api.dto.documents.DocumentAccess | 
        String ifMatch = "ifMatch_example"; // String | The ETag of the access setting as read (GET). If the setting changed since, the request is refused with 412.
        try {
            ApiResponse<org.vcell.api.dto.documents.DocumentAccess> response = apiInstance.replaceMathModelAccessWithHttpInfo(mathModelId, orgVcellApiDtoDocumentsDocumentAccess, ifMatch);
            System.out.println("Status code: " + response.getStatusCode());
            System.out.println("Response headers: " + response.getHeaders());
            System.out.println("Response body: " + response.getData());
        } catch (ApiException e) {
            System.err.println("Exception when calling MathModelsApi#replaceMathModelAccess");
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
| **orgVcellApiDtoDocumentsDocumentAccess** | [**org.vcell.api.dto.documents.DocumentAccess**](org.vcell.api.dto.documents.DocumentAccess.md)|  | |
| **ifMatch** | **String**| The ETag of the access setting as read (GET). If the setting changed since, the request is refused with 412. | [optional] |

### Return type

ApiResponse<[**org.vcell.api.dto.documents.DocumentAccess**](org.vcell.api.dto.documents.DocumentAccess.md)>


### Authorization

[openId](../README.md#openId)

### HTTP request headers

- **Content-Type**: application/json
- **Accept**: application/json, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
| **200** | The version&#39;s access setting, now stored. |  * ETag - Identifies the version of the content returned (see the operation). <br>  |
| **400** | Problem validation-failed (errors[] code invalid-id for the MathModel id; required or invalid-value for the visibility; members-not-allowed, members-required, unknown-user, owner-in-list, duplicate-user or user-id-mismatch for the users) or bad-request (unreadable body). |  -  |
| **401** | Problem not-authenticated: no valid sign-in. |  -  |
| **403** | Problem forbidden: the caller can read the MathModel but does not own it, or the login is linked to more than one VCell account; or account-not-linked: the login has no linked VCell account. |  -  |
| **404** | Problem not-found: no such MathModel, or not one the caller can read. |  -  |
| **409** | Problem document-published: the version is published, and stays public. |  -  |
| **412** | Problem precondition-failed: the access setting changed since it was read (If-Match), or while it was being replaced. |  -  |
| **413** | Problem request-too-large: more than 100 users in &#39;sharedWith&#39;. |  -  |
| **415** | Problem about:blank: the request body is not application/json. |  -  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **500** | Problem internal-error: unexpected server error. |  -  |
| **503** | Problem service-unavailable: another request held the version for longer than the server waits; nothing was changed. Retry after the Retry-After delay. |  * Retry-After - Seconds to wait before retrying. <br>  |


## replaceMathModelCurationStatus

> org.vcell.api.dto.documents.CurationStatus replaceMathModelCurationStatus(mathModelId, orgVcellApiDtoDocumentsCurationStatus)

Set a MathModel&#39;s curation state

Sets the curation state of this MathModel version. The owner may move it from &#39;current&#39; to &#39;archived&#39;, which cannot be undone: an archived version is frozen and cannot be deleted. Sending the state the version already has changes nothing and answers 200. Any other change is refused with 409 (curation-transition): a step back, and &#39;published&#39; from any state, because a curator publishes a version through the publication workflow (/api/v1/publications), after its owner has shared it with everyone and archived it. Only the owner may call this: a caller who can read the version but does not own it, administrators included, gets 403 (forbidden); one who cannot read it gets 404 (not-found). Requires a signed-in user with a linked VCell account: anonymous callers get 401 (not-authenticated), a login with no linked account 403 (account-not-linked).

### Example

```java
// Import classes:
import org.vcell.restclient.ApiClient;
import org.vcell.restclient.ApiException;
import org.vcell.restclient.Configuration;
import org.vcell.restclient.auth.*;
import org.vcell.restclient.models.*;
import org.vcell.restclient.api.MathModelsApi;

public class Example {
    public static void main(String[] args) {
        ApiClient defaultClient = Configuration.getDefaultApiClient();
        defaultClient.setBasePath("https://vcell.cam.uchc.edu");
        
        // Configure OAuth2 access token for authorization: openId
        OAuth openId = (OAuth) defaultClient.getAuthentication("openId");
        openId.setAccessToken("YOUR ACCESS TOKEN");

        MathModelsApi apiInstance = new MathModelsApi(defaultClient);
        String mathModelId = "301234567"; // String | The MathModel version.
        org.vcell.api.dto.documents.CurationStatus orgVcellApiDtoDocumentsCurationStatus = new org.vcell.api.dto.documents.CurationStatus(); // org.vcell.api.dto.documents.CurationStatus | 
        try {
            org.vcell.api.dto.documents.CurationStatus result = apiInstance.replaceMathModelCurationStatus(mathModelId, orgVcellApiDtoDocumentsCurationStatus);
            System.out.println(result);
        } catch (ApiException e) {
            System.err.println("Exception when calling MathModelsApi#replaceMathModelCurationStatus");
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
| **orgVcellApiDtoDocumentsCurationStatus** | [**org.vcell.api.dto.documents.CurationStatus**](org.vcell.api.dto.documents.CurationStatus.md)|  | |

### Return type

[**org.vcell.api.dto.documents.CurationStatus**](org.vcell.api.dto.documents.CurationStatus.md)


### Authorization

[openId](../README.md#openId)

### HTTP request headers

- **Content-Type**: application/json
- **Accept**: application/json, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
| **200** | The version&#39;s curation state, now stored. |  -  |
| **400** | Problem validation-failed (errors[] code invalid-id for the MathModel id; required or invalid-value for the state) or bad-request (unreadable body). |  -  |
| **401** | Problem not-authenticated: no valid sign-in. |  -  |
| **403** | Problem forbidden: the caller can read the MathModel but does not own it, or the login is linked to more than one VCell account; or account-not-linked: the login has no linked VCell account. |  -  |
| **404** | Problem not-found: no such MathModel, or not one the caller can read. |  -  |
| **409** | Problem curation-transition: a step back, or &#39;published&#39;; the detail names the allowed step. |  -  |
| **415** | Problem about:blank: the request body is not application/json. |  -  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **500** | Problem internal-error: unexpected server error. |  -  |

## replaceMathModelCurationStatusWithHttpInfo

> ApiResponse<org.vcell.api.dto.documents.CurationStatus> replaceMathModelCurationStatus replaceMathModelCurationStatusWithHttpInfo(mathModelId, orgVcellApiDtoDocumentsCurationStatus)

Set a MathModel&#39;s curation state

Sets the curation state of this MathModel version. The owner may move it from &#39;current&#39; to &#39;archived&#39;, which cannot be undone: an archived version is frozen and cannot be deleted. Sending the state the version already has changes nothing and answers 200. Any other change is refused with 409 (curation-transition): a step back, and &#39;published&#39; from any state, because a curator publishes a version through the publication workflow (/api/v1/publications), after its owner has shared it with everyone and archived it. Only the owner may call this: a caller who can read the version but does not own it, administrators included, gets 403 (forbidden); one who cannot read it gets 404 (not-found). Requires a signed-in user with a linked VCell account: anonymous callers get 401 (not-authenticated), a login with no linked account 403 (account-not-linked).

### Example

```java
// Import classes:
import org.vcell.restclient.ApiClient;
import org.vcell.restclient.ApiException;
import org.vcell.restclient.ApiResponse;
import org.vcell.restclient.Configuration;
import org.vcell.restclient.auth.*;
import org.vcell.restclient.models.*;
import org.vcell.restclient.api.MathModelsApi;

public class Example {
    public static void main(String[] args) {
        ApiClient defaultClient = Configuration.getDefaultApiClient();
        defaultClient.setBasePath("https://vcell.cam.uchc.edu");
        
        // Configure OAuth2 access token for authorization: openId
        OAuth openId = (OAuth) defaultClient.getAuthentication("openId");
        openId.setAccessToken("YOUR ACCESS TOKEN");

        MathModelsApi apiInstance = new MathModelsApi(defaultClient);
        String mathModelId = "301234567"; // String | The MathModel version.
        org.vcell.api.dto.documents.CurationStatus orgVcellApiDtoDocumentsCurationStatus = new org.vcell.api.dto.documents.CurationStatus(); // org.vcell.api.dto.documents.CurationStatus | 
        try {
            ApiResponse<org.vcell.api.dto.documents.CurationStatus> response = apiInstance.replaceMathModelCurationStatusWithHttpInfo(mathModelId, orgVcellApiDtoDocumentsCurationStatus);
            System.out.println("Status code: " + response.getStatusCode());
            System.out.println("Response headers: " + response.getHeaders());
            System.out.println("Response body: " + response.getData());
        } catch (ApiException e) {
            System.err.println("Exception when calling MathModelsApi#replaceMathModelCurationStatus");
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
| **orgVcellApiDtoDocumentsCurationStatus** | [**org.vcell.api.dto.documents.CurationStatus**](org.vcell.api.dto.documents.CurationStatus.md)|  | |

### Return type

ApiResponse<[**org.vcell.api.dto.documents.CurationStatus**](org.vcell.api.dto.documents.CurationStatus.md)>


### Authorization

[openId](../README.md#openId)

### HTTP request headers

- **Content-Type**: application/json
- **Accept**: application/json, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
| **200** | The version&#39;s curation state, now stored. |  -  |
| **400** | Problem validation-failed (errors[] code invalid-id for the MathModel id; required or invalid-value for the state) or bad-request (unreadable body). |  -  |
| **401** | Problem not-authenticated: no valid sign-in. |  -  |
| **403** | Problem forbidden: the caller can read the MathModel but does not own it, or the login is linked to more than one VCell account; or account-not-linked: the login has no linked VCell account. |  -  |
| **404** | Problem not-found: no such MathModel, or not one the caller can read. |  -  |
| **409** | Problem curation-transition: a step back, or &#39;published&#39;; the detail names the allowed step. |  -  |
| **415** | Problem about:blank: the request body is not application/json. |  -  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **500** | Problem internal-error: unexpected server error. |  -  |


## replaceMathModelVersionName

> org.vcell.api.dto.documents.VersionName replaceMathModelVersionName(mathModelId, orgVcellApiDtoDocumentsVersionName)

Name, rename or unname a MathModel version

Sets the name of this MathModel version, or removes it when the request has no &#39;name&#39;, making it a Backup version (one saved before VCell 8.4 counts as Official even without a name). Only the name changes: the version&#39;s content and id stay as they are, so this is not a save. Sending the name the version already has changes nothing and answers 200. A name is 1 to 255 characters (UTF-16 code units), not blank, with no control characters; it is stored as sent. An archived or published version, and one saved before 2005, cannot change its name: 409 (version-name-locked). Only the owner may call this: a caller who can read the version but does not own it, administrators included, gets 403 (forbidden); one who cannot read it gets 404 (not-found). Requires a signed-in user with a linked VCell account: anonymous callers get 401 (not-authenticated), a login with no linked account 403 (account-not-linked).

### Example

```java
// Import classes:
import org.vcell.restclient.ApiClient;
import org.vcell.restclient.ApiException;
import org.vcell.restclient.Configuration;
import org.vcell.restclient.auth.*;
import org.vcell.restclient.models.*;
import org.vcell.restclient.api.MathModelsApi;

public class Example {
    public static void main(String[] args) {
        ApiClient defaultClient = Configuration.getDefaultApiClient();
        defaultClient.setBasePath("https://vcell.cam.uchc.edu");
        
        // Configure OAuth2 access token for authorization: openId
        OAuth openId = (OAuth) defaultClient.getAuthentication("openId");
        openId.setAccessToken("YOUR ACCESS TOKEN");

        MathModelsApi apiInstance = new MathModelsApi(defaultClient);
        String mathModelId = "201234567"; // String | The MathModel version.
        org.vcell.api.dto.documents.VersionName orgVcellApiDtoDocumentsVersionName = new org.vcell.api.dto.documents.VersionName(); // org.vcell.api.dto.documents.VersionName | 
        try {
            org.vcell.api.dto.documents.VersionName result = apiInstance.replaceMathModelVersionName(mathModelId, orgVcellApiDtoDocumentsVersionName);
            System.out.println(result);
        } catch (ApiException e) {
            System.err.println("Exception when calling MathModelsApi#replaceMathModelVersionName");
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
| **orgVcellApiDtoDocumentsVersionName** | [**org.vcell.api.dto.documents.VersionName**](org.vcell.api.dto.documents.VersionName.md)|  | |

### Return type

[**org.vcell.api.dto.documents.VersionName**](org.vcell.api.dto.documents.VersionName.md)


### Authorization

[openId](../README.md#openId)

### HTTP request headers

- **Content-Type**: application/json
- **Accept**: application/json, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
| **200** | The version&#39;s name, now stored; no &#39;name&#39; when it has none. |  -  |
| **400** | Problem validation-failed (errors[] code invalid-id for the MathModel id; too-long or invalid-value for the name, required for no body at all) or bad-request (unreadable body). |  -  |
| **401** | Problem not-authenticated: no valid sign-in. |  -  |
| **403** | Problem forbidden: the caller can read the MathModel but does not own it, or the login is linked to more than one VCell account; or account-not-linked: the login has no linked VCell account. |  -  |
| **404** | Problem not-found: no such MathModel, or not one the caller can read. |  -  |
| **409** | Problem version-name-locked: the version is archived or published, or was saved before 2005; the detail says which. |  -  |
| **415** | Problem about:blank: the request body is not application/json. |  -  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **500** | Problem internal-error: unexpected server error. |  -  |

## replaceMathModelVersionNameWithHttpInfo

> ApiResponse<org.vcell.api.dto.documents.VersionName> replaceMathModelVersionName replaceMathModelVersionNameWithHttpInfo(mathModelId, orgVcellApiDtoDocumentsVersionName)

Name, rename or unname a MathModel version

Sets the name of this MathModel version, or removes it when the request has no &#39;name&#39;, making it a Backup version (one saved before VCell 8.4 counts as Official even without a name). Only the name changes: the version&#39;s content and id stay as they are, so this is not a save. Sending the name the version already has changes nothing and answers 200. A name is 1 to 255 characters (UTF-16 code units), not blank, with no control characters; it is stored as sent. An archived or published version, and one saved before 2005, cannot change its name: 409 (version-name-locked). Only the owner may call this: a caller who can read the version but does not own it, administrators included, gets 403 (forbidden); one who cannot read it gets 404 (not-found). Requires a signed-in user with a linked VCell account: anonymous callers get 401 (not-authenticated), a login with no linked account 403 (account-not-linked).

### Example

```java
// Import classes:
import org.vcell.restclient.ApiClient;
import org.vcell.restclient.ApiException;
import org.vcell.restclient.ApiResponse;
import org.vcell.restclient.Configuration;
import org.vcell.restclient.auth.*;
import org.vcell.restclient.models.*;
import org.vcell.restclient.api.MathModelsApi;

public class Example {
    public static void main(String[] args) {
        ApiClient defaultClient = Configuration.getDefaultApiClient();
        defaultClient.setBasePath("https://vcell.cam.uchc.edu");
        
        // Configure OAuth2 access token for authorization: openId
        OAuth openId = (OAuth) defaultClient.getAuthentication("openId");
        openId.setAccessToken("YOUR ACCESS TOKEN");

        MathModelsApi apiInstance = new MathModelsApi(defaultClient);
        String mathModelId = "201234567"; // String | The MathModel version.
        org.vcell.api.dto.documents.VersionName orgVcellApiDtoDocumentsVersionName = new org.vcell.api.dto.documents.VersionName(); // org.vcell.api.dto.documents.VersionName | 
        try {
            ApiResponse<org.vcell.api.dto.documents.VersionName> response = apiInstance.replaceMathModelVersionNameWithHttpInfo(mathModelId, orgVcellApiDtoDocumentsVersionName);
            System.out.println("Status code: " + response.getStatusCode());
            System.out.println("Response headers: " + response.getHeaders());
            System.out.println("Response body: " + response.getData());
        } catch (ApiException e) {
            System.err.println("Exception when calling MathModelsApi#replaceMathModelVersionName");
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
| **orgVcellApiDtoDocumentsVersionName** | [**org.vcell.api.dto.documents.VersionName**](org.vcell.api.dto.documents.VersionName.md)|  | |

### Return type

ApiResponse<[**org.vcell.api.dto.documents.VersionName**](org.vcell.api.dto.documents.VersionName.md)>


### Authorization

[openId](../README.md#openId)

### HTTP request headers

- **Content-Type**: application/json
- **Accept**: application/json, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
| **200** | The version&#39;s name, now stored; no &#39;name&#39; when it has none. |  -  |
| **400** | Problem validation-failed (errors[] code invalid-id for the MathModel id; too-long or invalid-value for the name, required for no body at all) or bad-request (unreadable body). |  -  |
| **401** | Problem not-authenticated: no valid sign-in. |  -  |
| **403** | Problem forbidden: the caller can read the MathModel but does not own it, or the login is linked to more than one VCell account; or account-not-linked: the login has no linked VCell account. |  -  |
| **404** | Problem not-found: no such MathModel, or not one the caller can read. |  -  |
| **409** | Problem version-name-locked: the version is archived or published, or was saved before 2005; the detail says which. |  -  |
| **415** | Problem about:blank: the request body is not application/json. |  -  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **500** | Problem internal-error: unexpected server error. |  -  |

