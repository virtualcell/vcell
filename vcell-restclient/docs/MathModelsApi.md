# MathModelsApi

All URIs are relative to *https://vcell.cam.uchc.edu*

| Method | HTTP request | Description |
|------------- | ------------- | -------------|
| [**getMathModelCurationStatus**](MathModelsApi.md#getMathModelCurationStatus) | **GET** /api/v2/mathmodels/{mathModelId}/curation-status | Get a MathModel&#39;s curation state |
| [**getMathModelCurationStatusWithHttpInfo**](MathModelsApi.md#getMathModelCurationStatusWithHttpInfo) | **GET** /api/v2/mathmodels/{mathModelId}/curation-status | Get a MathModel&#39;s curation state |
| [**listMathModelGeometries**](MathModelsApi.md#listMathModelGeometries) | **GET** /api/v2/mathmodels/{mathModelId}/geometries | List a MathModel&#39;s geometries |
| [**listMathModelGeometriesWithHttpInfo**](MathModelsApi.md#listMathModelGeometriesWithHttpInfo) | **GET** /api/v2/mathmodels/{mathModelId}/geometries | List a MathModel&#39;s geometries |
| [**replaceMathModelCurationStatus**](MathModelsApi.md#replaceMathModelCurationStatus) | **PUT** /api/v2/mathmodels/{mathModelId}/curation-status | Set a MathModel&#39;s curation state |
| [**replaceMathModelCurationStatusWithHttpInfo**](MathModelsApi.md#replaceMathModelCurationStatusWithHttpInfo) | **PUT** /api/v2/mathmodels/{mathModelId}/curation-status | Set a MathModel&#39;s curation state |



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
| **500** | Problem internal-error: unexpected server error. |  -  |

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
| **500** | Problem internal-error: unexpected server error. |  -  |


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
| **500** | Problem internal-error: unexpected server error. |  -  |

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
| **500** | Problem internal-error: unexpected server error. |  -  |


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
| **500** | Problem internal-error: unexpected server error. |  -  |

