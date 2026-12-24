# BioModelsApi

All URIs are relative to *https://vcell.cam.uchc.edu*

| Method | HTTP request | Description |
|------------- | ------------- | -------------|
| [**getBioModelAccess**](BioModelsApi.md#getBioModelAccess) | **GET** /api/v2/biomodels/{bioModelId}/access | Get who may read a BioModel |
| [**getBioModelAccessWithHttpInfo**](BioModelsApi.md#getBioModelAccessWithHttpInfo) | **GET** /api/v2/biomodels/{bioModelId}/access | Get who may read a BioModel |
| [**getBioModelCurationStatus**](BioModelsApi.md#getBioModelCurationStatus) | **GET** /api/v2/biomodels/{bioModelId}/curation-status | Get a BioModel&#39;s curation state |
| [**getBioModelCurationStatusWithHttpInfo**](BioModelsApi.md#getBioModelCurationStatusWithHttpInfo) | **GET** /api/v2/biomodels/{bioModelId}/curation-status | Get a BioModel&#39;s curation state |
| [**getBioModelVersionName**](BioModelsApi.md#getBioModelVersionName) | **GET** /api/v2/biomodels/{bioModelId}/version-name | Get a BioModel version&#39;s name |
| [**getBioModelVersionNameWithHttpInfo**](BioModelsApi.md#getBioModelVersionNameWithHttpInfo) | **GET** /api/v2/biomodels/{bioModelId}/version-name | Get a BioModel version&#39;s name |
| [**listBioModelGeometries**](BioModelsApi.md#listBioModelGeometries) | **GET** /api/v2/biomodels/{bioModelId}/geometries | List a BioModel&#39;s geometries |
| [**listBioModelGeometriesWithHttpInfo**](BioModelsApi.md#listBioModelGeometriesWithHttpInfo) | **GET** /api/v2/biomodels/{bioModelId}/geometries | List a BioModel&#39;s geometries |
| [**replaceBioModelAccess**](BioModelsApi.md#replaceBioModelAccess) | **PUT** /api/v2/biomodels/{bioModelId}/access | Set who may read a BioModel |
| [**replaceBioModelAccessWithHttpInfo**](BioModelsApi.md#replaceBioModelAccessWithHttpInfo) | **PUT** /api/v2/biomodels/{bioModelId}/access | Set who may read a BioModel |
| [**replaceBioModelCurationStatus**](BioModelsApi.md#replaceBioModelCurationStatus) | **PUT** /api/v2/biomodels/{bioModelId}/curation-status | Set a BioModel&#39;s curation state |
| [**replaceBioModelCurationStatusWithHttpInfo**](BioModelsApi.md#replaceBioModelCurationStatusWithHttpInfo) | **PUT** /api/v2/biomodels/{bioModelId}/curation-status | Set a BioModel&#39;s curation state |
| [**replaceBioModelVersionName**](BioModelsApi.md#replaceBioModelVersionName) | **PUT** /api/v2/biomodels/{bioModelId}/version-name | Name, rename or unname a BioModel version |
| [**replaceBioModelVersionNameWithHttpInfo**](BioModelsApi.md#replaceBioModelVersionNameWithHttpInfo) | **PUT** /api/v2/biomodels/{bioModelId}/version-name | Name, rename or unname a BioModel version |



## getBioModelAccess

> org.vcell.api.dto.documents.DocumentAccess getBioModelAccess(bioModelId)

Get who may read a BioModel

Returns who may read this BioModel version: only its owner (&#39;private&#39;), everyone (&#39;public&#39;), or its owner and the users it is shared with (&#39;shared&#39;). The owner and administrators also get the users, in &#39;sharedWith&#39;; any other reader gets the visibility only (&#39;sharedWith&#39; absent). The ETag header identifies the setting; the owner sends it back in If-Match when replacing it. Readers other than the owner and administrators get an ETag made from what they are shown, which does not change when only the users the version is shared with change. Readable by whoever can read the version: its owner, administrators, members of the group it is shared with, and anyone, without signing in, when it is public. A login with no linked VCell account is treated as anonymous. Anyone else gets 404 (not-found), as for a BioModel that does not exist. A token that is sent but invalid or expired gets 401 (not-authenticated).

### Example

```java
// Import classes:
import org.vcell.restclient.ApiClient;
import org.vcell.restclient.ApiException;
import org.vcell.restclient.Configuration;
import org.vcell.restclient.auth.*;
import org.vcell.restclient.models.*;
import org.vcell.restclient.api.BioModelsApi;

public class Example {
    public static void main(String[] args) {
        ApiClient defaultClient = Configuration.getDefaultApiClient();
        defaultClient.setBasePath("https://vcell.cam.uchc.edu");
        
        // Configure OAuth2 access token for authorization: openId
        OAuth openId = (OAuth) defaultClient.getAuthentication("openId");
        openId.setAccessToken("YOUR ACCESS TOKEN");

        BioModelsApi apiInstance = new BioModelsApi(defaultClient);
        String bioModelId = "201234567"; // String | The BioModel version.
        try {
            org.vcell.api.dto.documents.DocumentAccess result = apiInstance.getBioModelAccess(bioModelId);
            System.out.println(result);
        } catch (ApiException e) {
            System.err.println("Exception when calling BioModelsApi#getBioModelAccess");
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
| **400** | Problem validation-failed: the BioModel id is not a number (errors[] code invalid-id). |  -  |
| **401** | Problem not-authenticated: a token was sent but is invalid or expired. |  -  |
| **403** | Problem forbidden: a token was sent for a login linked to more than one VCell account. (A login with no linked account reads as anonymous.) |  -  |
| **404** | Problem not-found: no such BioModel, or not one the caller can read. |  -  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **429** | Problem too-many-requests: an anonymous caller (no token, or a login with no linked VCell account) is over its share of this server, per client address: a burst of requests, a rate a second or an hour, or a number of requests at once. The limits are this server&#39;s settings (per server instance; heavier requests cost more). The member &#39;reason&#39; says which: rate, hourly or concurrency. Wait Retry-After seconds and retry, or sign in, which removes these limits. |  * Retry-After - Seconds to wait before retrying. <br>  |
| **500** | Problem internal-error: unexpected server error. |  -  |
| **503** | Problem service-unavailable: this server&#39;s capacity for anonymous callers is full. Retry after Retry-After seconds, or sign in. |  * Retry-After - Seconds to wait before retrying. <br>  |

## getBioModelAccessWithHttpInfo

> ApiResponse<org.vcell.api.dto.documents.DocumentAccess> getBioModelAccess getBioModelAccessWithHttpInfo(bioModelId)

Get who may read a BioModel

Returns who may read this BioModel version: only its owner (&#39;private&#39;), everyone (&#39;public&#39;), or its owner and the users it is shared with (&#39;shared&#39;). The owner and administrators also get the users, in &#39;sharedWith&#39;; any other reader gets the visibility only (&#39;sharedWith&#39; absent). The ETag header identifies the setting; the owner sends it back in If-Match when replacing it. Readers other than the owner and administrators get an ETag made from what they are shown, which does not change when only the users the version is shared with change. Readable by whoever can read the version: its owner, administrators, members of the group it is shared with, and anyone, without signing in, when it is public. A login with no linked VCell account is treated as anonymous. Anyone else gets 404 (not-found), as for a BioModel that does not exist. A token that is sent but invalid or expired gets 401 (not-authenticated).

### Example

```java
// Import classes:
import org.vcell.restclient.ApiClient;
import org.vcell.restclient.ApiException;
import org.vcell.restclient.ApiResponse;
import org.vcell.restclient.Configuration;
import org.vcell.restclient.auth.*;
import org.vcell.restclient.models.*;
import org.vcell.restclient.api.BioModelsApi;

public class Example {
    public static void main(String[] args) {
        ApiClient defaultClient = Configuration.getDefaultApiClient();
        defaultClient.setBasePath("https://vcell.cam.uchc.edu");
        
        // Configure OAuth2 access token for authorization: openId
        OAuth openId = (OAuth) defaultClient.getAuthentication("openId");
        openId.setAccessToken("YOUR ACCESS TOKEN");

        BioModelsApi apiInstance = new BioModelsApi(defaultClient);
        String bioModelId = "201234567"; // String | The BioModel version.
        try {
            ApiResponse<org.vcell.api.dto.documents.DocumentAccess> response = apiInstance.getBioModelAccessWithHttpInfo(bioModelId);
            System.out.println("Status code: " + response.getStatusCode());
            System.out.println("Response headers: " + response.getHeaders());
            System.out.println("Response body: " + response.getData());
        } catch (ApiException e) {
            System.err.println("Exception when calling BioModelsApi#getBioModelAccess");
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
| **400** | Problem validation-failed: the BioModel id is not a number (errors[] code invalid-id). |  -  |
| **401** | Problem not-authenticated: a token was sent but is invalid or expired. |  -  |
| **403** | Problem forbidden: a token was sent for a login linked to more than one VCell account. (A login with no linked account reads as anonymous.) |  -  |
| **404** | Problem not-found: no such BioModel, or not one the caller can read. |  -  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **429** | Problem too-many-requests: an anonymous caller (no token, or a login with no linked VCell account) is over its share of this server, per client address: a burst of requests, a rate a second or an hour, or a number of requests at once. The limits are this server&#39;s settings (per server instance; heavier requests cost more). The member &#39;reason&#39; says which: rate, hourly or concurrency. Wait Retry-After seconds and retry, or sign in, which removes these limits. |  * Retry-After - Seconds to wait before retrying. <br>  |
| **500** | Problem internal-error: unexpected server error. |  -  |
| **503** | Problem service-unavailable: this server&#39;s capacity for anonymous callers is full. Retry after Retry-After seconds, or sign in. |  * Retry-After - Seconds to wait before retrying. <br>  |


## getBioModelCurationStatus

> org.vcell.api.dto.documents.CurationStatus getBioModelCurationStatus(bioModelId)

Get a BioModel&#39;s curation state

Returns the curation state of this BioModel version: &#39;current&#39;, &#39;archived&#39; or &#39;published&#39;. Readable by whoever can read the version: its owner, administrators, members of the group it is shared with, and anyone, without signing in, when it is public. A login with no linked VCell account is treated as anonymous. Anyone else gets 404 (not-found), as for a BioModel that does not exist. A token that is sent but invalid or expired gets 401 (not-authenticated).

### Example

```java
// Import classes:
import org.vcell.restclient.ApiClient;
import org.vcell.restclient.ApiException;
import org.vcell.restclient.Configuration;
import org.vcell.restclient.auth.*;
import org.vcell.restclient.models.*;
import org.vcell.restclient.api.BioModelsApi;

public class Example {
    public static void main(String[] args) {
        ApiClient defaultClient = Configuration.getDefaultApiClient();
        defaultClient.setBasePath("https://vcell.cam.uchc.edu");
        
        // Configure OAuth2 access token for authorization: openId
        OAuth openId = (OAuth) defaultClient.getAuthentication("openId");
        openId.setAccessToken("YOUR ACCESS TOKEN");

        BioModelsApi apiInstance = new BioModelsApi(defaultClient);
        String bioModelId = "201234567"; // String | The BioModel version.
        try {
            org.vcell.api.dto.documents.CurationStatus result = apiInstance.getBioModelCurationStatus(bioModelId);
            System.out.println(result);
        } catch (ApiException e) {
            System.err.println("Exception when calling BioModelsApi#getBioModelCurationStatus");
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
| **400** | Problem validation-failed: the BioModel id is not a number (errors[] code invalid-id). |  -  |
| **401** | Problem not-authenticated: a token was sent but is invalid or expired. |  -  |
| **403** | Problem forbidden: a token was sent for a login linked to more than one VCell account. (A login with no linked account reads as anonymous.) |  -  |
| **404** | Problem not-found: no such BioModel, or not one the caller can read. |  -  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **429** | Problem too-many-requests: an anonymous caller (no token, or a login with no linked VCell account) is over its share of this server, per client address: a burst of requests, a rate a second or an hour, or a number of requests at once. The limits are this server&#39;s settings (per server instance; heavier requests cost more). The member &#39;reason&#39; says which: rate, hourly or concurrency. Wait Retry-After seconds and retry, or sign in, which removes these limits. |  * Retry-After - Seconds to wait before retrying. <br>  |
| **500** | Problem internal-error: unexpected server error. |  -  |
| **503** | Problem service-unavailable: this server&#39;s capacity for anonymous callers is full. Retry after Retry-After seconds, or sign in. |  * Retry-After - Seconds to wait before retrying. <br>  |

## getBioModelCurationStatusWithHttpInfo

> ApiResponse<org.vcell.api.dto.documents.CurationStatus> getBioModelCurationStatus getBioModelCurationStatusWithHttpInfo(bioModelId)

Get a BioModel&#39;s curation state

Returns the curation state of this BioModel version: &#39;current&#39;, &#39;archived&#39; or &#39;published&#39;. Readable by whoever can read the version: its owner, administrators, members of the group it is shared with, and anyone, without signing in, when it is public. A login with no linked VCell account is treated as anonymous. Anyone else gets 404 (not-found), as for a BioModel that does not exist. A token that is sent but invalid or expired gets 401 (not-authenticated).

### Example

```java
// Import classes:
import org.vcell.restclient.ApiClient;
import org.vcell.restclient.ApiException;
import org.vcell.restclient.ApiResponse;
import org.vcell.restclient.Configuration;
import org.vcell.restclient.auth.*;
import org.vcell.restclient.models.*;
import org.vcell.restclient.api.BioModelsApi;

public class Example {
    public static void main(String[] args) {
        ApiClient defaultClient = Configuration.getDefaultApiClient();
        defaultClient.setBasePath("https://vcell.cam.uchc.edu");
        
        // Configure OAuth2 access token for authorization: openId
        OAuth openId = (OAuth) defaultClient.getAuthentication("openId");
        openId.setAccessToken("YOUR ACCESS TOKEN");

        BioModelsApi apiInstance = new BioModelsApi(defaultClient);
        String bioModelId = "201234567"; // String | The BioModel version.
        try {
            ApiResponse<org.vcell.api.dto.documents.CurationStatus> response = apiInstance.getBioModelCurationStatusWithHttpInfo(bioModelId);
            System.out.println("Status code: " + response.getStatusCode());
            System.out.println("Response headers: " + response.getHeaders());
            System.out.println("Response body: " + response.getData());
        } catch (ApiException e) {
            System.err.println("Exception when calling BioModelsApi#getBioModelCurationStatus");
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
| **400** | Problem validation-failed: the BioModel id is not a number (errors[] code invalid-id). |  -  |
| **401** | Problem not-authenticated: a token was sent but is invalid or expired. |  -  |
| **403** | Problem forbidden: a token was sent for a login linked to more than one VCell account. (A login with no linked account reads as anonymous.) |  -  |
| **404** | Problem not-found: no such BioModel, or not one the caller can read. |  -  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **429** | Problem too-many-requests: an anonymous caller (no token, or a login with no linked VCell account) is over its share of this server, per client address: a burst of requests, a rate a second or an hour, or a number of requests at once. The limits are this server&#39;s settings (per server instance; heavier requests cost more). The member &#39;reason&#39; says which: rate, hourly or concurrency. Wait Retry-After seconds and retry, or sign in, which removes these limits. |  * Retry-After - Seconds to wait before retrying. <br>  |
| **500** | Problem internal-error: unexpected server error. |  -  |
| **503** | Problem service-unavailable: this server&#39;s capacity for anonymous callers is full. Retry after Retry-After seconds, or sign in. |  * Retry-After - Seconds to wait before retrying. <br>  |


## getBioModelVersionName

> org.vcell.api.dto.documents.VersionName getBioModelVersionName(bioModelId)

Get a BioModel version&#39;s name

Returns the name of this BioModel version. A version with a name is an Official version, one its owner chose to keep. One without has no &#39;name&#39; in the response: it is a Backup version, saved along the way, or was saved before versions could have names (before VCell 8.4) and counts as Official too. Readable by whoever can read the version: its owner, administrators, members of the group it is shared with, and anyone, without signing in, when it is public. A login with no linked VCell account is treated as anonymous. Anyone else gets 404 (not-found), as for a BioModel that does not exist. A token that is sent but invalid or expired gets 401 (not-authenticated).

### Example

```java
// Import classes:
import org.vcell.restclient.ApiClient;
import org.vcell.restclient.ApiException;
import org.vcell.restclient.Configuration;
import org.vcell.restclient.auth.*;
import org.vcell.restclient.models.*;
import org.vcell.restclient.api.BioModelsApi;

public class Example {
    public static void main(String[] args) {
        ApiClient defaultClient = Configuration.getDefaultApiClient();
        defaultClient.setBasePath("https://vcell.cam.uchc.edu");
        
        // Configure OAuth2 access token for authorization: openId
        OAuth openId = (OAuth) defaultClient.getAuthentication("openId");
        openId.setAccessToken("YOUR ACCESS TOKEN");

        BioModelsApi apiInstance = new BioModelsApi(defaultClient);
        String bioModelId = "201234567"; // String | The BioModel version.
        try {
            org.vcell.api.dto.documents.VersionName result = apiInstance.getBioModelVersionName(bioModelId);
            System.out.println(result);
        } catch (ApiException e) {
            System.err.println("Exception when calling BioModelsApi#getBioModelVersionName");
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
| **400** | Problem validation-failed: the BioModel id is not a number (errors[] code invalid-id). |  -  |
| **401** | Problem not-authenticated: a token was sent but is invalid or expired. |  -  |
| **403** | Problem forbidden: a token was sent for a login linked to more than one VCell account. (A login with no linked account reads as anonymous.) |  -  |
| **404** | Problem not-found: no such BioModel, or not one the caller can read. |  -  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **429** | Problem too-many-requests: an anonymous caller (no token, or a login with no linked VCell account) is over its share of this server, per client address: a burst of requests, a rate a second or an hour, or a number of requests at once. The limits are this server&#39;s settings (per server instance; heavier requests cost more). The member &#39;reason&#39; says which: rate, hourly or concurrency. Wait Retry-After seconds and retry, or sign in, which removes these limits. |  * Retry-After - Seconds to wait before retrying. <br>  |
| **500** | Problem internal-error: unexpected server error. |  -  |
| **503** | Problem service-unavailable: this server&#39;s capacity for anonymous callers is full. Retry after Retry-After seconds, or sign in. |  * Retry-After - Seconds to wait before retrying. <br>  |

## getBioModelVersionNameWithHttpInfo

> ApiResponse<org.vcell.api.dto.documents.VersionName> getBioModelVersionName getBioModelVersionNameWithHttpInfo(bioModelId)

Get a BioModel version&#39;s name

Returns the name of this BioModel version. A version with a name is an Official version, one its owner chose to keep. One without has no &#39;name&#39; in the response: it is a Backup version, saved along the way, or was saved before versions could have names (before VCell 8.4) and counts as Official too. Readable by whoever can read the version: its owner, administrators, members of the group it is shared with, and anyone, without signing in, when it is public. A login with no linked VCell account is treated as anonymous. Anyone else gets 404 (not-found), as for a BioModel that does not exist. A token that is sent but invalid or expired gets 401 (not-authenticated).

### Example

```java
// Import classes:
import org.vcell.restclient.ApiClient;
import org.vcell.restclient.ApiException;
import org.vcell.restclient.ApiResponse;
import org.vcell.restclient.Configuration;
import org.vcell.restclient.auth.*;
import org.vcell.restclient.models.*;
import org.vcell.restclient.api.BioModelsApi;

public class Example {
    public static void main(String[] args) {
        ApiClient defaultClient = Configuration.getDefaultApiClient();
        defaultClient.setBasePath("https://vcell.cam.uchc.edu");
        
        // Configure OAuth2 access token for authorization: openId
        OAuth openId = (OAuth) defaultClient.getAuthentication("openId");
        openId.setAccessToken("YOUR ACCESS TOKEN");

        BioModelsApi apiInstance = new BioModelsApi(defaultClient);
        String bioModelId = "201234567"; // String | The BioModel version.
        try {
            ApiResponse<org.vcell.api.dto.documents.VersionName> response = apiInstance.getBioModelVersionNameWithHttpInfo(bioModelId);
            System.out.println("Status code: " + response.getStatusCode());
            System.out.println("Response headers: " + response.getHeaders());
            System.out.println("Response body: " + response.getData());
        } catch (ApiException e) {
            System.err.println("Exception when calling BioModelsApi#getBioModelVersionName");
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
| **400** | Problem validation-failed: the BioModel id is not a number (errors[] code invalid-id). |  -  |
| **401** | Problem not-authenticated: a token was sent but is invalid or expired. |  -  |
| **403** | Problem forbidden: a token was sent for a login linked to more than one VCell account. (A login with no linked account reads as anonymous.) |  -  |
| **404** | Problem not-found: no such BioModel, or not one the caller can read. |  -  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **429** | Problem too-many-requests: an anonymous caller (no token, or a login with no linked VCell account) is over its share of this server, per client address: a burst of requests, a rate a second or an hour, or a number of requests at once. The limits are this server&#39;s settings (per server instance; heavier requests cost more). The member &#39;reason&#39; says which: rate, hourly or concurrency. Wait Retry-After seconds and retry, or sign in, which removes these limits. |  * Retry-After - Seconds to wait before retrying. <br>  |
| **500** | Problem internal-error: unexpected server error. |  -  |
| **503** | Problem service-unavailable: this server&#39;s capacity for anonymous callers is full. Retry after Retry-After seconds, or sign in. |  * Retry-After - Seconds to wait before retrying. <br>  |


## listBioModelGeometries

> org.vcell.api.dto.documents.DocumentGeometries listBioModelGeometries(bioModelId)

List a BioModel&#39;s geometries

Returns the spatial geometry of each application of this BioModel version, in the document&#39;s order: the application&#39;s name, the geometry&#39;s id and name, and its dimension (1 to 3). Applications without a spatial geometry are not listed, so a BioModel with none gives an empty list. Readable by whoever can read the version: its owner, administrators, members of the group it is shared with, and anyone, without signing in, when it is public. A login with no linked VCell account is treated as anonymous. Anyone else gets 404 (not-found), as for a BioModel that does not exist. A token that is sent but invalid or expired gets 401 (not-authenticated).

### Example

```java
// Import classes:
import org.vcell.restclient.ApiClient;
import org.vcell.restclient.ApiException;
import org.vcell.restclient.Configuration;
import org.vcell.restclient.auth.*;
import org.vcell.restclient.models.*;
import org.vcell.restclient.api.BioModelsApi;

public class Example {
    public static void main(String[] args) {
        ApiClient defaultClient = Configuration.getDefaultApiClient();
        defaultClient.setBasePath("https://vcell.cam.uchc.edu");
        
        // Configure OAuth2 access token for authorization: openId
        OAuth openId = (OAuth) defaultClient.getAuthentication("openId");
        openId.setAccessToken("YOUR ACCESS TOKEN");

        BioModelsApi apiInstance = new BioModelsApi(defaultClient);
        String bioModelId = "201234567"; // String | The BioModel version.
        try {
            org.vcell.api.dto.documents.DocumentGeometries result = apiInstance.listBioModelGeometries(bioModelId);
            System.out.println(result);
        } catch (ApiException e) {
            System.err.println("Exception when calling BioModelsApi#listBioModelGeometries");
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

[**org.vcell.api.dto.documents.DocumentGeometries**](org.vcell.api.dto.documents.DocumentGeometries.md)


### Authorization

[openId](../README.md#openId)

### HTTP request headers

- **Content-Type**: Not defined
- **Accept**: application/json, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
| **200** | The version&#39;s spatial geometries. |  -  |
| **400** | Problem validation-failed: the BioModel id is not a number (errors[] code invalid-id). |  -  |
| **401** | Problem not-authenticated: a token was sent but is invalid or expired. |  -  |
| **403** | Problem forbidden: a token was sent for a login linked to more than one VCell account. (A login with no linked account reads as anonymous.) |  -  |
| **404** | Problem not-found: no such BioModel, or not one the caller can read. |  -  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **429** | Problem too-many-requests: an anonymous caller (no token, or a login with no linked VCell account) is over its share of this server, per client address: a burst of requests, a rate a second or an hour, or a number of requests at once. The limits are this server&#39;s settings (per server instance; heavier requests cost more). The member &#39;reason&#39; says which: rate, hourly or concurrency. Wait Retry-After seconds and retry, or sign in, which removes these limits. |  * Retry-After - Seconds to wait before retrying. <br>  |
| **500** | Problem internal-error: unexpected server error. |  -  |
| **503** | Problem service-unavailable: this server&#39;s capacity for anonymous callers is full. Retry after Retry-After seconds, or sign in. |  * Retry-After - Seconds to wait before retrying. <br>  |

## listBioModelGeometriesWithHttpInfo

> ApiResponse<org.vcell.api.dto.documents.DocumentGeometries> listBioModelGeometries listBioModelGeometriesWithHttpInfo(bioModelId)

List a BioModel&#39;s geometries

Returns the spatial geometry of each application of this BioModel version, in the document&#39;s order: the application&#39;s name, the geometry&#39;s id and name, and its dimension (1 to 3). Applications without a spatial geometry are not listed, so a BioModel with none gives an empty list. Readable by whoever can read the version: its owner, administrators, members of the group it is shared with, and anyone, without signing in, when it is public. A login with no linked VCell account is treated as anonymous. Anyone else gets 404 (not-found), as for a BioModel that does not exist. A token that is sent but invalid or expired gets 401 (not-authenticated).

### Example

```java
// Import classes:
import org.vcell.restclient.ApiClient;
import org.vcell.restclient.ApiException;
import org.vcell.restclient.ApiResponse;
import org.vcell.restclient.Configuration;
import org.vcell.restclient.auth.*;
import org.vcell.restclient.models.*;
import org.vcell.restclient.api.BioModelsApi;

public class Example {
    public static void main(String[] args) {
        ApiClient defaultClient = Configuration.getDefaultApiClient();
        defaultClient.setBasePath("https://vcell.cam.uchc.edu");
        
        // Configure OAuth2 access token for authorization: openId
        OAuth openId = (OAuth) defaultClient.getAuthentication("openId");
        openId.setAccessToken("YOUR ACCESS TOKEN");

        BioModelsApi apiInstance = new BioModelsApi(defaultClient);
        String bioModelId = "201234567"; // String | The BioModel version.
        try {
            ApiResponse<org.vcell.api.dto.documents.DocumentGeometries> response = apiInstance.listBioModelGeometriesWithHttpInfo(bioModelId);
            System.out.println("Status code: " + response.getStatusCode());
            System.out.println("Response headers: " + response.getHeaders());
            System.out.println("Response body: " + response.getData());
        } catch (ApiException e) {
            System.err.println("Exception when calling BioModelsApi#listBioModelGeometries");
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

ApiResponse<[**org.vcell.api.dto.documents.DocumentGeometries**](org.vcell.api.dto.documents.DocumentGeometries.md)>


### Authorization

[openId](../README.md#openId)

### HTTP request headers

- **Content-Type**: Not defined
- **Accept**: application/json, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
| **200** | The version&#39;s spatial geometries. |  -  |
| **400** | Problem validation-failed: the BioModel id is not a number (errors[] code invalid-id). |  -  |
| **401** | Problem not-authenticated: a token was sent but is invalid or expired. |  -  |
| **403** | Problem forbidden: a token was sent for a login linked to more than one VCell account. (A login with no linked account reads as anonymous.) |  -  |
| **404** | Problem not-found: no such BioModel, or not one the caller can read. |  -  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **429** | Problem too-many-requests: an anonymous caller (no token, or a login with no linked VCell account) is over its share of this server, per client address: a burst of requests, a rate a second or an hour, or a number of requests at once. The limits are this server&#39;s settings (per server instance; heavier requests cost more). The member &#39;reason&#39; says which: rate, hourly or concurrency. Wait Retry-After seconds and retry, or sign in, which removes these limits. |  * Retry-After - Seconds to wait before retrying. <br>  |
| **500** | Problem internal-error: unexpected server error. |  -  |
| **503** | Problem service-unavailable: this server&#39;s capacity for anonymous callers is full. Retry after Retry-After seconds, or sign in. |  * Retry-After - Seconds to wait before retrying. <br>  |


## replaceBioModelAccess

> org.vcell.api.dto.documents.DocumentAccess replaceBioModelAccess(bioModelId, orgVcellApiDtoDocumentsDocumentAccess, ifMatch)

Set who may read a BioModel

Replaces who may read this BioModel version with the setting sent: &#39;private&#39;, &#39;public&#39;, or &#39;shared&#39; with the users listed by user name in &#39;sharedWith&#39; (1 to 100; more is 413, request-too-large). The whole setting is applied at once, or nothing is: a user name with no VCell account, the owner, a user listed twice or a &#39;userId&#39; that is not the named user&#39;s id refuses the request with 400 (validation-failed, errors[] codes unknown-user, owner-in-list, duplicate-user, user-id-mismatch). Only this version changes; other versions of the document keep their own setting. A published version stays public: changing it is refused with 409 (document-published). Send the ETag of the setting you read in If-Match: if the setting changed since, the request is refused with 412 (precondition-failed) and nothing changes. Sending the setting the version already has changes nothing and answers 200. Only the owner may call this: a caller who can read the version but does not own it, administrators included, gets 403 (forbidden); one who cannot read it gets 404 (not-found). Requires a signed-in user with a linked VCell account: anonymous callers get 401 (not-authenticated), a login with no linked account 403 (account-not-linked).

### Example

```java
// Import classes:
import org.vcell.restclient.ApiClient;
import org.vcell.restclient.ApiException;
import org.vcell.restclient.Configuration;
import org.vcell.restclient.auth.*;
import org.vcell.restclient.models.*;
import org.vcell.restclient.api.BioModelsApi;

public class Example {
    public static void main(String[] args) {
        ApiClient defaultClient = Configuration.getDefaultApiClient();
        defaultClient.setBasePath("https://vcell.cam.uchc.edu");
        
        // Configure OAuth2 access token for authorization: openId
        OAuth openId = (OAuth) defaultClient.getAuthentication("openId");
        openId.setAccessToken("YOUR ACCESS TOKEN");

        BioModelsApi apiInstance = new BioModelsApi(defaultClient);
        String bioModelId = "201234567"; // String | The BioModel version.
        org.vcell.api.dto.documents.DocumentAccess orgVcellApiDtoDocumentsDocumentAccess = new org.vcell.api.dto.documents.DocumentAccess(); // org.vcell.api.dto.documents.DocumentAccess | 
        String ifMatch = "ifMatch_example"; // String | The ETag of the access setting as read (GET). If the setting changed since, the request is refused with 412.
        try {
            org.vcell.api.dto.documents.DocumentAccess result = apiInstance.replaceBioModelAccess(bioModelId, orgVcellApiDtoDocumentsDocumentAccess, ifMatch);
            System.out.println(result);
        } catch (ApiException e) {
            System.err.println("Exception when calling BioModelsApi#replaceBioModelAccess");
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
| **400** | Problem validation-failed (errors[] code invalid-id for the BioModel id; required or invalid-value for the visibility; members-not-allowed, members-required, unknown-user, owner-in-list, duplicate-user or user-id-mismatch for the users) or bad-request (unreadable body). |  -  |
| **401** | Problem not-authenticated: no valid sign-in. |  -  |
| **403** | Problem forbidden: the caller can read the BioModel but does not own it, or the login is linked to more than one VCell account; or account-not-linked: the login has no linked VCell account. |  -  |
| **404** | Problem not-found: no such BioModel, or not one the caller can read. |  -  |
| **409** | Problem document-published: the version is published, and stays public. |  -  |
| **412** | Problem precondition-failed: the access setting changed since it was read (If-Match), or while it was being replaced. |  -  |
| **413** | Problem request-too-large: more than 100 users in &#39;sharedWith&#39;. |  -  |
| **415** | Problem about:blank: the request body is not application/json. |  -  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **500** | Problem internal-error: unexpected server error. |  -  |
| **503** | Problem service-unavailable: another request held the version for longer than the server waits; nothing was changed. Retry after the Retry-After delay. |  * Retry-After - Seconds to wait before retrying. <br>  |

## replaceBioModelAccessWithHttpInfo

> ApiResponse<org.vcell.api.dto.documents.DocumentAccess> replaceBioModelAccess replaceBioModelAccessWithHttpInfo(bioModelId, orgVcellApiDtoDocumentsDocumentAccess, ifMatch)

Set who may read a BioModel

Replaces who may read this BioModel version with the setting sent: &#39;private&#39;, &#39;public&#39;, or &#39;shared&#39; with the users listed by user name in &#39;sharedWith&#39; (1 to 100; more is 413, request-too-large). The whole setting is applied at once, or nothing is: a user name with no VCell account, the owner, a user listed twice or a &#39;userId&#39; that is not the named user&#39;s id refuses the request with 400 (validation-failed, errors[] codes unknown-user, owner-in-list, duplicate-user, user-id-mismatch). Only this version changes; other versions of the document keep their own setting. A published version stays public: changing it is refused with 409 (document-published). Send the ETag of the setting you read in If-Match: if the setting changed since, the request is refused with 412 (precondition-failed) and nothing changes. Sending the setting the version already has changes nothing and answers 200. Only the owner may call this: a caller who can read the version but does not own it, administrators included, gets 403 (forbidden); one who cannot read it gets 404 (not-found). Requires a signed-in user with a linked VCell account: anonymous callers get 401 (not-authenticated), a login with no linked account 403 (account-not-linked).

### Example

```java
// Import classes:
import org.vcell.restclient.ApiClient;
import org.vcell.restclient.ApiException;
import org.vcell.restclient.ApiResponse;
import org.vcell.restclient.Configuration;
import org.vcell.restclient.auth.*;
import org.vcell.restclient.models.*;
import org.vcell.restclient.api.BioModelsApi;

public class Example {
    public static void main(String[] args) {
        ApiClient defaultClient = Configuration.getDefaultApiClient();
        defaultClient.setBasePath("https://vcell.cam.uchc.edu");
        
        // Configure OAuth2 access token for authorization: openId
        OAuth openId = (OAuth) defaultClient.getAuthentication("openId");
        openId.setAccessToken("YOUR ACCESS TOKEN");

        BioModelsApi apiInstance = new BioModelsApi(defaultClient);
        String bioModelId = "201234567"; // String | The BioModel version.
        org.vcell.api.dto.documents.DocumentAccess orgVcellApiDtoDocumentsDocumentAccess = new org.vcell.api.dto.documents.DocumentAccess(); // org.vcell.api.dto.documents.DocumentAccess | 
        String ifMatch = "ifMatch_example"; // String | The ETag of the access setting as read (GET). If the setting changed since, the request is refused with 412.
        try {
            ApiResponse<org.vcell.api.dto.documents.DocumentAccess> response = apiInstance.replaceBioModelAccessWithHttpInfo(bioModelId, orgVcellApiDtoDocumentsDocumentAccess, ifMatch);
            System.out.println("Status code: " + response.getStatusCode());
            System.out.println("Response headers: " + response.getHeaders());
            System.out.println("Response body: " + response.getData());
        } catch (ApiException e) {
            System.err.println("Exception when calling BioModelsApi#replaceBioModelAccess");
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
| **400** | Problem validation-failed (errors[] code invalid-id for the BioModel id; required or invalid-value for the visibility; members-not-allowed, members-required, unknown-user, owner-in-list, duplicate-user or user-id-mismatch for the users) or bad-request (unreadable body). |  -  |
| **401** | Problem not-authenticated: no valid sign-in. |  -  |
| **403** | Problem forbidden: the caller can read the BioModel but does not own it, or the login is linked to more than one VCell account; or account-not-linked: the login has no linked VCell account. |  -  |
| **404** | Problem not-found: no such BioModel, or not one the caller can read. |  -  |
| **409** | Problem document-published: the version is published, and stays public. |  -  |
| **412** | Problem precondition-failed: the access setting changed since it was read (If-Match), or while it was being replaced. |  -  |
| **413** | Problem request-too-large: more than 100 users in &#39;sharedWith&#39;. |  -  |
| **415** | Problem about:blank: the request body is not application/json. |  -  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **500** | Problem internal-error: unexpected server error. |  -  |
| **503** | Problem service-unavailable: another request held the version for longer than the server waits; nothing was changed. Retry after the Retry-After delay. |  * Retry-After - Seconds to wait before retrying. <br>  |


## replaceBioModelCurationStatus

> org.vcell.api.dto.documents.CurationStatus replaceBioModelCurationStatus(bioModelId, orgVcellApiDtoDocumentsCurationStatus)

Set a BioModel&#39;s curation state

Sets the curation state of this BioModel version. The owner may move it from &#39;current&#39; to &#39;archived&#39;, which cannot be undone: an archived version is frozen and cannot be deleted. Sending the state the version already has changes nothing and answers 200. Any other change is refused with 409 (curation-transition): a step back, and &#39;published&#39; from any state, because a curator publishes a version through the publication workflow (/api/v1/publications), after its owner has shared it with everyone and archived it. Only the owner may call this: a caller who can read the version but does not own it, administrators included, gets 403 (forbidden); one who cannot read it gets 404 (not-found). Requires a signed-in user with a linked VCell account: anonymous callers get 401 (not-authenticated), a login with no linked account 403 (account-not-linked).

### Example

```java
// Import classes:
import org.vcell.restclient.ApiClient;
import org.vcell.restclient.ApiException;
import org.vcell.restclient.Configuration;
import org.vcell.restclient.auth.*;
import org.vcell.restclient.models.*;
import org.vcell.restclient.api.BioModelsApi;

public class Example {
    public static void main(String[] args) {
        ApiClient defaultClient = Configuration.getDefaultApiClient();
        defaultClient.setBasePath("https://vcell.cam.uchc.edu");
        
        // Configure OAuth2 access token for authorization: openId
        OAuth openId = (OAuth) defaultClient.getAuthentication("openId");
        openId.setAccessToken("YOUR ACCESS TOKEN");

        BioModelsApi apiInstance = new BioModelsApi(defaultClient);
        String bioModelId = "201234567"; // String | The BioModel version.
        org.vcell.api.dto.documents.CurationStatus orgVcellApiDtoDocumentsCurationStatus = new org.vcell.api.dto.documents.CurationStatus(); // org.vcell.api.dto.documents.CurationStatus | 
        try {
            org.vcell.api.dto.documents.CurationStatus result = apiInstance.replaceBioModelCurationStatus(bioModelId, orgVcellApiDtoDocumentsCurationStatus);
            System.out.println(result);
        } catch (ApiException e) {
            System.err.println("Exception when calling BioModelsApi#replaceBioModelCurationStatus");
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
| **400** | Problem validation-failed (errors[] code invalid-id for the BioModel id; required or invalid-value for the state) or bad-request (unreadable body). |  -  |
| **401** | Problem not-authenticated: no valid sign-in. |  -  |
| **403** | Problem forbidden: the caller can read the BioModel but does not own it, or the login is linked to more than one VCell account; or account-not-linked: the login has no linked VCell account. |  -  |
| **404** | Problem not-found: no such BioModel, or not one the caller can read. |  -  |
| **409** | Problem curation-transition: a step back, or &#39;published&#39;; the detail names the allowed step. |  -  |
| **415** | Problem about:blank: the request body is not application/json. |  -  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **500** | Problem internal-error: unexpected server error. |  -  |

## replaceBioModelCurationStatusWithHttpInfo

> ApiResponse<org.vcell.api.dto.documents.CurationStatus> replaceBioModelCurationStatus replaceBioModelCurationStatusWithHttpInfo(bioModelId, orgVcellApiDtoDocumentsCurationStatus)

Set a BioModel&#39;s curation state

Sets the curation state of this BioModel version. The owner may move it from &#39;current&#39; to &#39;archived&#39;, which cannot be undone: an archived version is frozen and cannot be deleted. Sending the state the version already has changes nothing and answers 200. Any other change is refused with 409 (curation-transition): a step back, and &#39;published&#39; from any state, because a curator publishes a version through the publication workflow (/api/v1/publications), after its owner has shared it with everyone and archived it. Only the owner may call this: a caller who can read the version but does not own it, administrators included, gets 403 (forbidden); one who cannot read it gets 404 (not-found). Requires a signed-in user with a linked VCell account: anonymous callers get 401 (not-authenticated), a login with no linked account 403 (account-not-linked).

### Example

```java
// Import classes:
import org.vcell.restclient.ApiClient;
import org.vcell.restclient.ApiException;
import org.vcell.restclient.ApiResponse;
import org.vcell.restclient.Configuration;
import org.vcell.restclient.auth.*;
import org.vcell.restclient.models.*;
import org.vcell.restclient.api.BioModelsApi;

public class Example {
    public static void main(String[] args) {
        ApiClient defaultClient = Configuration.getDefaultApiClient();
        defaultClient.setBasePath("https://vcell.cam.uchc.edu");
        
        // Configure OAuth2 access token for authorization: openId
        OAuth openId = (OAuth) defaultClient.getAuthentication("openId");
        openId.setAccessToken("YOUR ACCESS TOKEN");

        BioModelsApi apiInstance = new BioModelsApi(defaultClient);
        String bioModelId = "201234567"; // String | The BioModel version.
        org.vcell.api.dto.documents.CurationStatus orgVcellApiDtoDocumentsCurationStatus = new org.vcell.api.dto.documents.CurationStatus(); // org.vcell.api.dto.documents.CurationStatus | 
        try {
            ApiResponse<org.vcell.api.dto.documents.CurationStatus> response = apiInstance.replaceBioModelCurationStatusWithHttpInfo(bioModelId, orgVcellApiDtoDocumentsCurationStatus);
            System.out.println("Status code: " + response.getStatusCode());
            System.out.println("Response headers: " + response.getHeaders());
            System.out.println("Response body: " + response.getData());
        } catch (ApiException e) {
            System.err.println("Exception when calling BioModelsApi#replaceBioModelCurationStatus");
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
| **400** | Problem validation-failed (errors[] code invalid-id for the BioModel id; required or invalid-value for the state) or bad-request (unreadable body). |  -  |
| **401** | Problem not-authenticated: no valid sign-in. |  -  |
| **403** | Problem forbidden: the caller can read the BioModel but does not own it, or the login is linked to more than one VCell account; or account-not-linked: the login has no linked VCell account. |  -  |
| **404** | Problem not-found: no such BioModel, or not one the caller can read. |  -  |
| **409** | Problem curation-transition: a step back, or &#39;published&#39;; the detail names the allowed step. |  -  |
| **415** | Problem about:blank: the request body is not application/json. |  -  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **500** | Problem internal-error: unexpected server error. |  -  |


## replaceBioModelVersionName

> org.vcell.api.dto.documents.VersionName replaceBioModelVersionName(bioModelId, orgVcellApiDtoDocumentsVersionName)

Name, rename or unname a BioModel version

Sets the name of this BioModel version, or removes it when the request has no &#39;name&#39;, making it a Backup version (one saved before VCell 8.4 counts as Official even without a name). Only the name changes: the version&#39;s content and id stay as they are, so this is not a save. Sending the name the version already has changes nothing and answers 200. A name is 1 to 255 characters (UTF-16 code units), not blank, with no control characters; it is stored as sent. An archived or published version, and one saved before 2005, cannot change its name: 409 (version-name-locked). Only the owner may call this: a caller who can read the version but does not own it, administrators included, gets 403 (forbidden); one who cannot read it gets 404 (not-found). Requires a signed-in user with a linked VCell account: anonymous callers get 401 (not-authenticated), a login with no linked account 403 (account-not-linked).

### Example

```java
// Import classes:
import org.vcell.restclient.ApiClient;
import org.vcell.restclient.ApiException;
import org.vcell.restclient.Configuration;
import org.vcell.restclient.auth.*;
import org.vcell.restclient.models.*;
import org.vcell.restclient.api.BioModelsApi;

public class Example {
    public static void main(String[] args) {
        ApiClient defaultClient = Configuration.getDefaultApiClient();
        defaultClient.setBasePath("https://vcell.cam.uchc.edu");
        
        // Configure OAuth2 access token for authorization: openId
        OAuth openId = (OAuth) defaultClient.getAuthentication("openId");
        openId.setAccessToken("YOUR ACCESS TOKEN");

        BioModelsApi apiInstance = new BioModelsApi(defaultClient);
        String bioModelId = "201234567"; // String | The BioModel version.
        org.vcell.api.dto.documents.VersionName orgVcellApiDtoDocumentsVersionName = new org.vcell.api.dto.documents.VersionName(); // org.vcell.api.dto.documents.VersionName | 
        try {
            org.vcell.api.dto.documents.VersionName result = apiInstance.replaceBioModelVersionName(bioModelId, orgVcellApiDtoDocumentsVersionName);
            System.out.println(result);
        } catch (ApiException e) {
            System.err.println("Exception when calling BioModelsApi#replaceBioModelVersionName");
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
| **400** | Problem validation-failed (errors[] code invalid-id for the BioModel id; too-long or invalid-value for the name, required for no body at all) or bad-request (unreadable body). |  -  |
| **401** | Problem not-authenticated: no valid sign-in. |  -  |
| **403** | Problem forbidden: the caller can read the BioModel but does not own it, or the login is linked to more than one VCell account; or account-not-linked: the login has no linked VCell account. |  -  |
| **404** | Problem not-found: no such BioModel, or not one the caller can read. |  -  |
| **409** | Problem version-name-locked: the version is archived or published, or was saved before 2005; the detail says which. |  -  |
| **415** | Problem about:blank: the request body is not application/json. |  -  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **500** | Problem internal-error: unexpected server error. |  -  |

## replaceBioModelVersionNameWithHttpInfo

> ApiResponse<org.vcell.api.dto.documents.VersionName> replaceBioModelVersionName replaceBioModelVersionNameWithHttpInfo(bioModelId, orgVcellApiDtoDocumentsVersionName)

Name, rename or unname a BioModel version

Sets the name of this BioModel version, or removes it when the request has no &#39;name&#39;, making it a Backup version (one saved before VCell 8.4 counts as Official even without a name). Only the name changes: the version&#39;s content and id stay as they are, so this is not a save. Sending the name the version already has changes nothing and answers 200. A name is 1 to 255 characters (UTF-16 code units), not blank, with no control characters; it is stored as sent. An archived or published version, and one saved before 2005, cannot change its name: 409 (version-name-locked). Only the owner may call this: a caller who can read the version but does not own it, administrators included, gets 403 (forbidden); one who cannot read it gets 404 (not-found). Requires a signed-in user with a linked VCell account: anonymous callers get 401 (not-authenticated), a login with no linked account 403 (account-not-linked).

### Example

```java
// Import classes:
import org.vcell.restclient.ApiClient;
import org.vcell.restclient.ApiException;
import org.vcell.restclient.ApiResponse;
import org.vcell.restclient.Configuration;
import org.vcell.restclient.auth.*;
import org.vcell.restclient.models.*;
import org.vcell.restclient.api.BioModelsApi;

public class Example {
    public static void main(String[] args) {
        ApiClient defaultClient = Configuration.getDefaultApiClient();
        defaultClient.setBasePath("https://vcell.cam.uchc.edu");
        
        // Configure OAuth2 access token for authorization: openId
        OAuth openId = (OAuth) defaultClient.getAuthentication("openId");
        openId.setAccessToken("YOUR ACCESS TOKEN");

        BioModelsApi apiInstance = new BioModelsApi(defaultClient);
        String bioModelId = "201234567"; // String | The BioModel version.
        org.vcell.api.dto.documents.VersionName orgVcellApiDtoDocumentsVersionName = new org.vcell.api.dto.documents.VersionName(); // org.vcell.api.dto.documents.VersionName | 
        try {
            ApiResponse<org.vcell.api.dto.documents.VersionName> response = apiInstance.replaceBioModelVersionNameWithHttpInfo(bioModelId, orgVcellApiDtoDocumentsVersionName);
            System.out.println("Status code: " + response.getStatusCode());
            System.out.println("Response headers: " + response.getHeaders());
            System.out.println("Response body: " + response.getData());
        } catch (ApiException e) {
            System.err.println("Exception when calling BioModelsApi#replaceBioModelVersionName");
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
| **400** | Problem validation-failed (errors[] code invalid-id for the BioModel id; too-long or invalid-value for the name, required for no body at all) or bad-request (unreadable body). |  -  |
| **401** | Problem not-authenticated: no valid sign-in. |  -  |
| **403** | Problem forbidden: the caller can read the BioModel but does not own it, or the login is linked to more than one VCell account; or account-not-linked: the login has no linked VCell account. |  -  |
| **404** | Problem not-found: no such BioModel, or not one the caller can read. |  -  |
| **409** | Problem version-name-locked: the version is archived or published, or was saved before 2005; the detail says which. |  -  |
| **415** | Problem about:blank: the request body is not application/json. |  -  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **500** | Problem internal-error: unexpected server error. |  -  |

