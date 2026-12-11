# ImagesApi

All URIs are relative to *https://vcell.cam.uchc.edu*

| Method | HTTP request | Description |
|------------- | ------------- | -------------|
| [**getImageAccess**](ImagesApi.md#getImageAccess) | **GET** /api/v2/images/{imageId}/access | Get who may read an image |
| [**getImageAccessWithHttpInfo**](ImagesApi.md#getImageAccessWithHttpInfo) | **GET** /api/v2/images/{imageId}/access | Get who may read an image |
| [**replaceImageAccess**](ImagesApi.md#replaceImageAccess) | **PUT** /api/v2/images/{imageId}/access | Set who may read an image |
| [**replaceImageAccessWithHttpInfo**](ImagesApi.md#replaceImageAccessWithHttpInfo) | **PUT** /api/v2/images/{imageId}/access | Set who may read an image |



## getImageAccess

> org.vcell.api.dto.documents.DocumentAccess getImageAccess(imageId)

Get who may read an image

Returns who may read this image: only its owner (&#39;private&#39;), everyone (&#39;public&#39;), or its owner and the users it is shared with (&#39;shared&#39;). The owner and administrators also get the users, in &#39;sharedWith&#39;; any other reader gets the visibility only (&#39;sharedWith&#39; absent). The ETag header identifies the setting; the owner sends it back in If-Match when replacing it. Readers other than the owner and administrators get an ETag made from what they are shown, which does not change when only the users the version is shared with change. Readable by whoever can read the version: its owner, administrators, members of the group it is shared with, anyone, without signing in, when it is public, and anyone who can read a geometry that uses it, or a BioModel or MathModel version that uses such a geometry. A login with no linked VCell account is treated as anonymous. Anyone else gets 404 (not-found), as for an image that does not exist. A token that is sent but invalid or expired gets 401 (not-authenticated).

### Example

```java
// Import classes:
import org.vcell.restclient.ApiClient;
import org.vcell.restclient.ApiException;
import org.vcell.restclient.Configuration;
import org.vcell.restclient.auth.*;
import org.vcell.restclient.models.*;
import org.vcell.restclient.api.ImagesApi;

public class Example {
    public static void main(String[] args) {
        ApiClient defaultClient = Configuration.getDefaultApiClient();
        defaultClient.setBasePath("https://vcell.cam.uchc.edu");
        
        // Configure OAuth2 access token for authorization: openId
        OAuth openId = (OAuth) defaultClient.getAuthentication("openId");
        openId.setAccessToken("YOUR ACCESS TOKEN");

        ImagesApi apiInstance = new ImagesApi(defaultClient);
        String imageId = "501234567"; // String | The image.
        try {
            org.vcell.api.dto.documents.DocumentAccess result = apiInstance.getImageAccess(imageId);
            System.out.println(result);
        } catch (ApiException e) {
            System.err.println("Exception when calling ImagesApi#getImageAccess");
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
| **imageId** | **String**| The image. | |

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
| **400** | Problem validation-failed: the image id is not a number (errors[] code invalid-id). |  -  |
| **401** | Problem not-authenticated: a token was sent but is invalid or expired. |  -  |
| **403** | Problem forbidden: a token was sent for a login linked to more than one VCell account. (A login with no linked account reads as anonymous.) |  -  |
| **404** | Problem not-found: no such image, or not one the caller can read. |  -  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **429** | Problem too-many-requests: an anonymous caller (no token, or a login with no linked VCell account) is over its share of this server, per client address: a burst of requests, a rate a second or an hour, or a number of requests at once. The limits are this server&#39;s settings (per server instance; heavier requests cost more). The member &#39;reason&#39; says which: rate, hourly or concurrency. Wait Retry-After seconds and retry, or sign in, which removes these limits. |  * Retry-After - Seconds to wait before retrying. <br>  |
| **500** | Problem internal-error: unexpected server error. |  -  |
| **503** | Problem service-unavailable: this server&#39;s capacity for anonymous callers is full. Retry after Retry-After seconds, or sign in. |  * Retry-After - Seconds to wait before retrying. <br>  |

## getImageAccessWithHttpInfo

> ApiResponse<org.vcell.api.dto.documents.DocumentAccess> getImageAccess getImageAccessWithHttpInfo(imageId)

Get who may read an image

Returns who may read this image: only its owner (&#39;private&#39;), everyone (&#39;public&#39;), or its owner and the users it is shared with (&#39;shared&#39;). The owner and administrators also get the users, in &#39;sharedWith&#39;; any other reader gets the visibility only (&#39;sharedWith&#39; absent). The ETag header identifies the setting; the owner sends it back in If-Match when replacing it. Readers other than the owner and administrators get an ETag made from what they are shown, which does not change when only the users the version is shared with change. Readable by whoever can read the version: its owner, administrators, members of the group it is shared with, anyone, without signing in, when it is public, and anyone who can read a geometry that uses it, or a BioModel or MathModel version that uses such a geometry. A login with no linked VCell account is treated as anonymous. Anyone else gets 404 (not-found), as for an image that does not exist. A token that is sent but invalid or expired gets 401 (not-authenticated).

### Example

```java
// Import classes:
import org.vcell.restclient.ApiClient;
import org.vcell.restclient.ApiException;
import org.vcell.restclient.ApiResponse;
import org.vcell.restclient.Configuration;
import org.vcell.restclient.auth.*;
import org.vcell.restclient.models.*;
import org.vcell.restclient.api.ImagesApi;

public class Example {
    public static void main(String[] args) {
        ApiClient defaultClient = Configuration.getDefaultApiClient();
        defaultClient.setBasePath("https://vcell.cam.uchc.edu");
        
        // Configure OAuth2 access token for authorization: openId
        OAuth openId = (OAuth) defaultClient.getAuthentication("openId");
        openId.setAccessToken("YOUR ACCESS TOKEN");

        ImagesApi apiInstance = new ImagesApi(defaultClient);
        String imageId = "501234567"; // String | The image.
        try {
            ApiResponse<org.vcell.api.dto.documents.DocumentAccess> response = apiInstance.getImageAccessWithHttpInfo(imageId);
            System.out.println("Status code: " + response.getStatusCode());
            System.out.println("Response headers: " + response.getHeaders());
            System.out.println("Response body: " + response.getData());
        } catch (ApiException e) {
            System.err.println("Exception when calling ImagesApi#getImageAccess");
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
| **imageId** | **String**| The image. | |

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
| **400** | Problem validation-failed: the image id is not a number (errors[] code invalid-id). |  -  |
| **401** | Problem not-authenticated: a token was sent but is invalid or expired. |  -  |
| **403** | Problem forbidden: a token was sent for a login linked to more than one VCell account. (A login with no linked account reads as anonymous.) |  -  |
| **404** | Problem not-found: no such image, or not one the caller can read. |  -  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **429** | Problem too-many-requests: an anonymous caller (no token, or a login with no linked VCell account) is over its share of this server, per client address: a burst of requests, a rate a second or an hour, or a number of requests at once. The limits are this server&#39;s settings (per server instance; heavier requests cost more). The member &#39;reason&#39; says which: rate, hourly or concurrency. Wait Retry-After seconds and retry, or sign in, which removes these limits. |  * Retry-After - Seconds to wait before retrying. <br>  |
| **500** | Problem internal-error: unexpected server error. |  -  |
| **503** | Problem service-unavailable: this server&#39;s capacity for anonymous callers is full. Retry after Retry-After seconds, or sign in. |  * Retry-After - Seconds to wait before retrying. <br>  |


## replaceImageAccess

> org.vcell.api.dto.documents.DocumentAccess replaceImageAccess(imageId, orgVcellApiDtoDocumentsDocumentAccess, ifMatch)

Set who may read an image

Replaces who may read this image with the setting sent: &#39;private&#39;, &#39;public&#39;, or &#39;shared&#39; with the users listed by user name in &#39;sharedWith&#39; (1 to 100; more is 413, request-too-large). The whole setting is applied at once, or nothing is: a user name with no VCell account, the owner, a user listed twice or a &#39;userId&#39; that is not the named user&#39;s id refuses the request with 400 (validation-failed, errors[] codes unknown-user, owner-in-list, duplicate-user, user-id-mismatch). Only this version changes; other versions of the document keep their own setting. A published version stays public: changing it is refused with 409 (document-published). Send the ETag of the setting you read in If-Match: if the setting changed since, the request is refused with 412 (precondition-failed) and nothing changes. Sending the setting the version already has changes nothing and answers 200. Only the owner may call this: a caller who can read the version but does not own it, administrators included, gets 403 (forbidden); one who cannot read it gets 404 (not-found). Requires a signed-in user with a linked VCell account: anonymous callers get 401 (not-authenticated), a login with no linked account 403 (account-not-linked).

### Example

```java
// Import classes:
import org.vcell.restclient.ApiClient;
import org.vcell.restclient.ApiException;
import org.vcell.restclient.Configuration;
import org.vcell.restclient.auth.*;
import org.vcell.restclient.models.*;
import org.vcell.restclient.api.ImagesApi;

public class Example {
    public static void main(String[] args) {
        ApiClient defaultClient = Configuration.getDefaultApiClient();
        defaultClient.setBasePath("https://vcell.cam.uchc.edu");
        
        // Configure OAuth2 access token for authorization: openId
        OAuth openId = (OAuth) defaultClient.getAuthentication("openId");
        openId.setAccessToken("YOUR ACCESS TOKEN");

        ImagesApi apiInstance = new ImagesApi(defaultClient);
        String imageId = "501234567"; // String | The image.
        org.vcell.api.dto.documents.DocumentAccess orgVcellApiDtoDocumentsDocumentAccess = new org.vcell.api.dto.documents.DocumentAccess(); // org.vcell.api.dto.documents.DocumentAccess | 
        String ifMatch = "ifMatch_example"; // String | The ETag of the access setting as read (GET). If the setting changed since, the request is refused with 412.
        try {
            org.vcell.api.dto.documents.DocumentAccess result = apiInstance.replaceImageAccess(imageId, orgVcellApiDtoDocumentsDocumentAccess, ifMatch);
            System.out.println(result);
        } catch (ApiException e) {
            System.err.println("Exception when calling ImagesApi#replaceImageAccess");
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
| **imageId** | **String**| The image. | |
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
| **400** | Problem validation-failed (errors[] code invalid-id for the image id; required or invalid-value for the visibility; members-not-allowed, members-required, unknown-user, owner-in-list, duplicate-user or user-id-mismatch for the users) or bad-request (unreadable body). |  -  |
| **401** | Problem not-authenticated: no valid sign-in. |  -  |
| **403** | Problem forbidden: the caller can read the image but does not own it, or the login is linked to more than one VCell account; or account-not-linked: the login has no linked VCell account. |  -  |
| **404** | Problem not-found: no such image, or not one the caller can read. |  -  |
| **409** | Problem document-published: the version is published, and stays public. |  -  |
| **412** | Problem precondition-failed: the access setting changed since it was read (If-Match), or while it was being replaced. |  -  |
| **413** | Problem request-too-large: more than 100 users in &#39;sharedWith&#39;. |  -  |
| **415** | Problem about:blank: the request body is not application/json. |  -  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **500** | Problem internal-error: unexpected server error. |  -  |
| **503** | Problem service-unavailable: another request held the version for longer than the server waits; nothing was changed. Retry after the Retry-After delay. |  * Retry-After - Seconds to wait before retrying. <br>  |

## replaceImageAccessWithHttpInfo

> ApiResponse<org.vcell.api.dto.documents.DocumentAccess> replaceImageAccess replaceImageAccessWithHttpInfo(imageId, orgVcellApiDtoDocumentsDocumentAccess, ifMatch)

Set who may read an image

Replaces who may read this image with the setting sent: &#39;private&#39;, &#39;public&#39;, or &#39;shared&#39; with the users listed by user name in &#39;sharedWith&#39; (1 to 100; more is 413, request-too-large). The whole setting is applied at once, or nothing is: a user name with no VCell account, the owner, a user listed twice or a &#39;userId&#39; that is not the named user&#39;s id refuses the request with 400 (validation-failed, errors[] codes unknown-user, owner-in-list, duplicate-user, user-id-mismatch). Only this version changes; other versions of the document keep their own setting. A published version stays public: changing it is refused with 409 (document-published). Send the ETag of the setting you read in If-Match: if the setting changed since, the request is refused with 412 (precondition-failed) and nothing changes. Sending the setting the version already has changes nothing and answers 200. Only the owner may call this: a caller who can read the version but does not own it, administrators included, gets 403 (forbidden); one who cannot read it gets 404 (not-found). Requires a signed-in user with a linked VCell account: anonymous callers get 401 (not-authenticated), a login with no linked account 403 (account-not-linked).

### Example

```java
// Import classes:
import org.vcell.restclient.ApiClient;
import org.vcell.restclient.ApiException;
import org.vcell.restclient.ApiResponse;
import org.vcell.restclient.Configuration;
import org.vcell.restclient.auth.*;
import org.vcell.restclient.models.*;
import org.vcell.restclient.api.ImagesApi;

public class Example {
    public static void main(String[] args) {
        ApiClient defaultClient = Configuration.getDefaultApiClient();
        defaultClient.setBasePath("https://vcell.cam.uchc.edu");
        
        // Configure OAuth2 access token for authorization: openId
        OAuth openId = (OAuth) defaultClient.getAuthentication("openId");
        openId.setAccessToken("YOUR ACCESS TOKEN");

        ImagesApi apiInstance = new ImagesApi(defaultClient);
        String imageId = "501234567"; // String | The image.
        org.vcell.api.dto.documents.DocumentAccess orgVcellApiDtoDocumentsDocumentAccess = new org.vcell.api.dto.documents.DocumentAccess(); // org.vcell.api.dto.documents.DocumentAccess | 
        String ifMatch = "ifMatch_example"; // String | The ETag of the access setting as read (GET). If the setting changed since, the request is refused with 412.
        try {
            ApiResponse<org.vcell.api.dto.documents.DocumentAccess> response = apiInstance.replaceImageAccessWithHttpInfo(imageId, orgVcellApiDtoDocumentsDocumentAccess, ifMatch);
            System.out.println("Status code: " + response.getStatusCode());
            System.out.println("Response headers: " + response.getHeaders());
            System.out.println("Response body: " + response.getData());
        } catch (ApiException e) {
            System.err.println("Exception when calling ImagesApi#replaceImageAccess");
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
| **imageId** | **String**| The image. | |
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
| **400** | Problem validation-failed (errors[] code invalid-id for the image id; required or invalid-value for the visibility; members-not-allowed, members-required, unknown-user, owner-in-list, duplicate-user or user-id-mismatch for the users) or bad-request (unreadable body). |  -  |
| **401** | Problem not-authenticated: no valid sign-in. |  -  |
| **403** | Problem forbidden: the caller can read the image but does not own it, or the login is linked to more than one VCell account; or account-not-linked: the login has no linked VCell account. |  -  |
| **404** | Problem not-found: no such image, or not one the caller can read. |  -  |
| **409** | Problem document-published: the version is published, and stays public. |  -  |
| **412** | Problem precondition-failed: the access setting changed since it was read (If-Match), or while it was being replaced. |  -  |
| **413** | Problem request-too-large: more than 100 users in &#39;sharedWith&#39;. |  -  |
| **415** | Problem about:blank: the request body is not application/json. |  -  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **500** | Problem internal-error: unexpected server error. |  -  |
| **503** | Problem service-unavailable: another request held the version for longer than the server waits; nothing was changed. Retry after the Retry-After delay. |  * Retry-After - Seconds to wait before retrying. <br>  |

