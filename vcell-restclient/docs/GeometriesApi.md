# GeometriesApi

All URIs are relative to *https://vcell.cam.uchc.edu*

| Method | HTTP request | Description |
|------------- | ------------- | -------------|
| [**getGeometryAccess**](GeometriesApi.md#getGeometryAccess) | **GET** /api/v2/geometries/{geometryId}/access | Get who may read a geometry |
| [**getGeometryAccessWithHttpInfo**](GeometriesApi.md#getGeometryAccessWithHttpInfo) | **GET** /api/v2/geometries/{geometryId}/access | Get who may read a geometry |
| [**listGeometryReferencingDocuments**](GeometriesApi.md#listGeometryReferencingDocuments) | **GET** /api/v2/geometries/{geometryId}/referencing-documents | List documents that use a geometry |
| [**listGeometryReferencingDocumentsWithHttpInfo**](GeometriesApi.md#listGeometryReferencingDocumentsWithHttpInfo) | **GET** /api/v2/geometries/{geometryId}/referencing-documents | List documents that use a geometry |
| [**replaceGeometryAccess**](GeometriesApi.md#replaceGeometryAccess) | **PUT** /api/v2/geometries/{geometryId}/access | Set who may read a geometry |
| [**replaceGeometryAccessWithHttpInfo**](GeometriesApi.md#replaceGeometryAccessWithHttpInfo) | **PUT** /api/v2/geometries/{geometryId}/access | Set who may read a geometry |



## getGeometryAccess

> org.vcell.api.dto.documents.DocumentAccess getGeometryAccess(geometryId)

Get who may read a geometry

Returns who may read this geometry: only its owner (&#39;private&#39;), everyone (&#39;public&#39;), or its owner and the users it is shared with (&#39;shared&#39;). The owner and administrators also get the users, in &#39;sharedWith&#39;; any other reader gets the visibility only (&#39;sharedWith&#39; absent). The ETag header identifies the setting; the owner sends it back in If-Match when replacing it. Readers other than the owner and administrators get an ETag made from what they are shown, which does not change when only the users the version is shared with change. Readable by whoever can read the version: its owner, administrators, members of the group it is shared with, anyone, without signing in, when it is public, and anyone who can read a BioModel or MathModel version that uses it. A login with no linked VCell account is treated as anonymous. Anyone else gets 404 (not-found), as for a geometry that does not exist. A token that is sent but invalid or expired gets 401 (not-authenticated).

### Example

```java
// Import classes:
import org.vcell.restclient.ApiClient;
import org.vcell.restclient.ApiException;
import org.vcell.restclient.Configuration;
import org.vcell.restclient.auth.*;
import org.vcell.restclient.models.*;
import org.vcell.restclient.api.GeometriesApi;

public class Example {
    public static void main(String[] args) {
        ApiClient defaultClient = Configuration.getDefaultApiClient();
        defaultClient.setBasePath("https://vcell.cam.uchc.edu");
        
        // Configure OAuth2 access token for authorization: openId
        OAuth openId = (OAuth) defaultClient.getAuthentication("openId");
        openId.setAccessToken("YOUR ACCESS TOKEN");

        GeometriesApi apiInstance = new GeometriesApi(defaultClient);
        String geometryId = "401234567"; // String | The geometry.
        try {
            org.vcell.api.dto.documents.DocumentAccess result = apiInstance.getGeometryAccess(geometryId);
            System.out.println(result);
        } catch (ApiException e) {
            System.err.println("Exception when calling GeometriesApi#getGeometryAccess");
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
| **geometryId** | **String**| The geometry. | |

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
| **400** | Problem validation-failed: the geometry id is not a number (errors[] code invalid-id). |  -  |
| **401** | Problem not-authenticated: a token was sent but is invalid or expired. |  -  |
| **403** | Problem forbidden: a token was sent for a login linked to more than one VCell account. (A login with no linked account reads as anonymous.) |  -  |
| **404** | Problem not-found: no such geometry, or not one the caller can read. |  -  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **429** | Problem too-many-requests: an anonymous caller (no token, or a login with no linked VCell account) is over its share of this server, per client address: a burst of requests, a rate a second or an hour, or a number of requests at once. The limits are this server&#39;s settings (per server instance; heavier requests cost more). The member &#39;reason&#39; says which: rate, hourly or concurrency. Wait Retry-After seconds and retry, or sign in, which removes these limits. |  * Retry-After - Seconds to wait before retrying. <br>  |
| **500** | Problem internal-error: unexpected server error. |  -  |
| **503** | Problem service-unavailable: this server&#39;s capacity for anonymous callers is full. Retry after Retry-After seconds, or sign in. |  * Retry-After - Seconds to wait before retrying. <br>  |

## getGeometryAccessWithHttpInfo

> ApiResponse<org.vcell.api.dto.documents.DocumentAccess> getGeometryAccess getGeometryAccessWithHttpInfo(geometryId)

Get who may read a geometry

Returns who may read this geometry: only its owner (&#39;private&#39;), everyone (&#39;public&#39;), or its owner and the users it is shared with (&#39;shared&#39;). The owner and administrators also get the users, in &#39;sharedWith&#39;; any other reader gets the visibility only (&#39;sharedWith&#39; absent). The ETag header identifies the setting; the owner sends it back in If-Match when replacing it. Readers other than the owner and administrators get an ETag made from what they are shown, which does not change when only the users the version is shared with change. Readable by whoever can read the version: its owner, administrators, members of the group it is shared with, anyone, without signing in, when it is public, and anyone who can read a BioModel or MathModel version that uses it. A login with no linked VCell account is treated as anonymous. Anyone else gets 404 (not-found), as for a geometry that does not exist. A token that is sent but invalid or expired gets 401 (not-authenticated).

### Example

```java
// Import classes:
import org.vcell.restclient.ApiClient;
import org.vcell.restclient.ApiException;
import org.vcell.restclient.ApiResponse;
import org.vcell.restclient.Configuration;
import org.vcell.restclient.auth.*;
import org.vcell.restclient.models.*;
import org.vcell.restclient.api.GeometriesApi;

public class Example {
    public static void main(String[] args) {
        ApiClient defaultClient = Configuration.getDefaultApiClient();
        defaultClient.setBasePath("https://vcell.cam.uchc.edu");
        
        // Configure OAuth2 access token for authorization: openId
        OAuth openId = (OAuth) defaultClient.getAuthentication("openId");
        openId.setAccessToken("YOUR ACCESS TOKEN");

        GeometriesApi apiInstance = new GeometriesApi(defaultClient);
        String geometryId = "401234567"; // String | The geometry.
        try {
            ApiResponse<org.vcell.api.dto.documents.DocumentAccess> response = apiInstance.getGeometryAccessWithHttpInfo(geometryId);
            System.out.println("Status code: " + response.getStatusCode());
            System.out.println("Response headers: " + response.getHeaders());
            System.out.println("Response body: " + response.getData());
        } catch (ApiException e) {
            System.err.println("Exception when calling GeometriesApi#getGeometryAccess");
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
| **geometryId** | **String**| The geometry. | |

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
| **400** | Problem validation-failed: the geometry id is not a number (errors[] code invalid-id). |  -  |
| **401** | Problem not-authenticated: a token was sent but is invalid or expired. |  -  |
| **403** | Problem forbidden: a token was sent for a login linked to more than one VCell account. (A login with no linked account reads as anonymous.) |  -  |
| **404** | Problem not-found: no such geometry, or not one the caller can read. |  -  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **429** | Problem too-many-requests: an anonymous caller (no token, or a login with no linked VCell account) is over its share of this server, per client address: a burst of requests, a rate a second or an hour, or a number of requests at once. The limits are this server&#39;s settings (per server instance; heavier requests cost more). The member &#39;reason&#39; says which: rate, hourly or concurrency. Wait Retry-After seconds and retry, or sign in, which removes these limits. |  * Retry-After - Seconds to wait before retrying. <br>  |
| **500** | Problem internal-error: unexpected server error. |  -  |
| **503** | Problem service-unavailable: this server&#39;s capacity for anonymous callers is full. Retry after Retry-After seconds, or sign in. |  * Retry-After - Seconds to wait before retrying. <br>  |


## listGeometryReferencingDocuments

> org.vcell.api.dto.documents.ReferencingDocumentPage listGeometryReferencingDocuments(geometryId, cursor, limit)

List documents that use a geometry

Returns the saved BioModel and MathModel versions that use this geometry, newest first: one item per BioModel application whose geometry it is, and one per MathModel whose math uses it. Geometries saved as later versions branched from this one count as this geometry, as they do in the desktop. Versions the caller cannot read are left out. The geometry&#39;s owner and administrators also get &#39;unreadableCount&#39;, how many were left out on this page, and &#39;hasUnlinkedReferences&#39;, true when no saved version uses the geometry but stored rows left by earlier edits still refer to it, which keep it from being deleted until the daily cleanup; both are null for anyone else. Paged: pass &#39;nextCursor&#39; back as &#39;cursor&#39; until it is null. Each request examines a bounded number of rows, so a page can hold fewer items than &#39;limit&#39;, even none, and still have a &#39;nextCursor&#39;. Cursors are opaque and integrity-protected; one that was not issued for this list is refused with 400 (invalid-cursor). Callable by whoever can read the geometry (its owner, members of the group it is shared with, anyone when it is public or used by a document they can read, administrators); anyone else gets 404 (not-found), as for a geometry that does not exist. Requires a signed-in user with a linked VCell account: anonymous callers get 401 (not-authenticated), a login with no linked account 403 (account-not-linked).

### Example

```java
// Import classes:
import org.vcell.restclient.ApiClient;
import org.vcell.restclient.ApiException;
import org.vcell.restclient.Configuration;
import org.vcell.restclient.auth.*;
import org.vcell.restclient.models.*;
import org.vcell.restclient.api.GeometriesApi;

public class Example {
    public static void main(String[] args) {
        ApiClient defaultClient = Configuration.getDefaultApiClient();
        defaultClient.setBasePath("https://vcell.cam.uchc.edu");
        
        // Configure OAuth2 access token for authorization: openId
        OAuth openId = (OAuth) defaultClient.getAuthentication("openId");
        openId.setAccessToken("YOUR ACCESS TOKEN");

        GeometriesApi apiInstance = new GeometriesApi(defaultClient);
        String geometryId = "201234570"; // String | The geometry.
        String cursor = "q3v9WkS0bX2pV7cN1eRj8fT4yH6mL0aZ5uQ2iO9gD3sKwE7rY1tB4nC8xM6hJ2vF0lP5zA9"; // String | The page to read: 'nextCursor' of the previous page, exactly as received. Omit it for the first page.
        Integer limit = 100; // Integer | At most this many items, from 1 to 500; default 100. A page can hold fewer, even none, and still have a nextCursor: page until nextCursor is null.
        try {
            org.vcell.api.dto.documents.ReferencingDocumentPage result = apiInstance.listGeometryReferencingDocuments(geometryId, cursor, limit);
            System.out.println(result);
        } catch (ApiException e) {
            System.err.println("Exception when calling GeometriesApi#listGeometryReferencingDocuments");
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
| **geometryId** | **String**| The geometry. | |
| **cursor** | **String**| The page to read: &#39;nextCursor&#39; of the previous page, exactly as received. Omit it for the first page. | [optional] |
| **limit** | **Integer**| At most this many items, from 1 to 500; default 100. A page can hold fewer, even none, and still have a nextCursor: page until nextCursor is null. | [optional] [default to 100] |

### Return type

[**org.vcell.api.dto.documents.ReferencingDocumentPage**](org.vcell.api.dto.documents.ReferencingDocumentPage.md)


### Authorization

[openId](../README.md#openId)

### HTTP request headers

- **Content-Type**: Not defined
- **Accept**: application/json, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
| **200** | One page of the versions that use the geometry. |  -  |
| **400** | Problem validation-failed, with errors[] naming each invalid parameter: &#39;geometryId&#39; (invalid-id), &#39;cursor&#39; (invalid-cursor: not a cursor from this endpoint), &#39;limit&#39; (invalid-value, out-of-range). |  -  |
| **401** | Problem not-authenticated: no valid sign-in. |  -  |
| **403** | Problem account-not-linked: the login has no linked VCell account; or forbidden: the login is linked to more than one VCell account. |  -  |
| **404** | Problem not-found: no such geometry, or not one the caller can read. |  -  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **500** | Problem internal-error: unexpected server error. |  -  |

## listGeometryReferencingDocumentsWithHttpInfo

> ApiResponse<org.vcell.api.dto.documents.ReferencingDocumentPage> listGeometryReferencingDocuments listGeometryReferencingDocumentsWithHttpInfo(geometryId, cursor, limit)

List documents that use a geometry

Returns the saved BioModel and MathModel versions that use this geometry, newest first: one item per BioModel application whose geometry it is, and one per MathModel whose math uses it. Geometries saved as later versions branched from this one count as this geometry, as they do in the desktop. Versions the caller cannot read are left out. The geometry&#39;s owner and administrators also get &#39;unreadableCount&#39;, how many were left out on this page, and &#39;hasUnlinkedReferences&#39;, true when no saved version uses the geometry but stored rows left by earlier edits still refer to it, which keep it from being deleted until the daily cleanup; both are null for anyone else. Paged: pass &#39;nextCursor&#39; back as &#39;cursor&#39; until it is null. Each request examines a bounded number of rows, so a page can hold fewer items than &#39;limit&#39;, even none, and still have a &#39;nextCursor&#39;. Cursors are opaque and integrity-protected; one that was not issued for this list is refused with 400 (invalid-cursor). Callable by whoever can read the geometry (its owner, members of the group it is shared with, anyone when it is public or used by a document they can read, administrators); anyone else gets 404 (not-found), as for a geometry that does not exist. Requires a signed-in user with a linked VCell account: anonymous callers get 401 (not-authenticated), a login with no linked account 403 (account-not-linked).

### Example

```java
// Import classes:
import org.vcell.restclient.ApiClient;
import org.vcell.restclient.ApiException;
import org.vcell.restclient.ApiResponse;
import org.vcell.restclient.Configuration;
import org.vcell.restclient.auth.*;
import org.vcell.restclient.models.*;
import org.vcell.restclient.api.GeometriesApi;

public class Example {
    public static void main(String[] args) {
        ApiClient defaultClient = Configuration.getDefaultApiClient();
        defaultClient.setBasePath("https://vcell.cam.uchc.edu");
        
        // Configure OAuth2 access token for authorization: openId
        OAuth openId = (OAuth) defaultClient.getAuthentication("openId");
        openId.setAccessToken("YOUR ACCESS TOKEN");

        GeometriesApi apiInstance = new GeometriesApi(defaultClient);
        String geometryId = "201234570"; // String | The geometry.
        String cursor = "q3v9WkS0bX2pV7cN1eRj8fT4yH6mL0aZ5uQ2iO9gD3sKwE7rY1tB4nC8xM6hJ2vF0lP5zA9"; // String | The page to read: 'nextCursor' of the previous page, exactly as received. Omit it for the first page.
        Integer limit = 100; // Integer | At most this many items, from 1 to 500; default 100. A page can hold fewer, even none, and still have a nextCursor: page until nextCursor is null.
        try {
            ApiResponse<org.vcell.api.dto.documents.ReferencingDocumentPage> response = apiInstance.listGeometryReferencingDocumentsWithHttpInfo(geometryId, cursor, limit);
            System.out.println("Status code: " + response.getStatusCode());
            System.out.println("Response headers: " + response.getHeaders());
            System.out.println("Response body: " + response.getData());
        } catch (ApiException e) {
            System.err.println("Exception when calling GeometriesApi#listGeometryReferencingDocuments");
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
| **geometryId** | **String**| The geometry. | |
| **cursor** | **String**| The page to read: &#39;nextCursor&#39; of the previous page, exactly as received. Omit it for the first page. | [optional] |
| **limit** | **Integer**| At most this many items, from 1 to 500; default 100. A page can hold fewer, even none, and still have a nextCursor: page until nextCursor is null. | [optional] [default to 100] |

### Return type

ApiResponse<[**org.vcell.api.dto.documents.ReferencingDocumentPage**](org.vcell.api.dto.documents.ReferencingDocumentPage.md)>


### Authorization

[openId](../README.md#openId)

### HTTP request headers

- **Content-Type**: Not defined
- **Accept**: application/json, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
| **200** | One page of the versions that use the geometry. |  -  |
| **400** | Problem validation-failed, with errors[] naming each invalid parameter: &#39;geometryId&#39; (invalid-id), &#39;cursor&#39; (invalid-cursor: not a cursor from this endpoint), &#39;limit&#39; (invalid-value, out-of-range). |  -  |
| **401** | Problem not-authenticated: no valid sign-in. |  -  |
| **403** | Problem account-not-linked: the login has no linked VCell account; or forbidden: the login is linked to more than one VCell account. |  -  |
| **404** | Problem not-found: no such geometry, or not one the caller can read. |  -  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **500** | Problem internal-error: unexpected server error. |  -  |


## replaceGeometryAccess

> org.vcell.api.dto.documents.DocumentAccess replaceGeometryAccess(geometryId, orgVcellApiDtoDocumentsDocumentAccess, ifMatch)

Set who may read a geometry

Replaces who may read this geometry with the setting sent: &#39;private&#39;, &#39;public&#39;, or &#39;shared&#39; with the users listed by user name in &#39;sharedWith&#39; (1 to 100; more is 413, request-too-large). The whole setting is applied at once, or nothing is: a user name with no VCell account, the owner, a user listed twice or a &#39;userId&#39; that is not the named user&#39;s id refuses the request with 400 (validation-failed, errors[] codes unknown-user, owner-in-list, duplicate-user, user-id-mismatch). Only this version changes; other versions of the document keep their own setting. A published version stays public: changing it is refused with 409 (document-published). Send the ETag of the setting you read in If-Match: if the setting changed since, the request is refused with 412 (precondition-failed) and nothing changes. Sending the setting the version already has changes nothing and answers 200. Only the owner may call this: a caller who can read the version but does not own it, administrators included, gets 403 (forbidden); one who cannot read it gets 404 (not-found). Requires a signed-in user with a linked VCell account: anonymous callers get 401 (not-authenticated), a login with no linked account 403 (account-not-linked).

### Example

```java
// Import classes:
import org.vcell.restclient.ApiClient;
import org.vcell.restclient.ApiException;
import org.vcell.restclient.Configuration;
import org.vcell.restclient.auth.*;
import org.vcell.restclient.models.*;
import org.vcell.restclient.api.GeometriesApi;

public class Example {
    public static void main(String[] args) {
        ApiClient defaultClient = Configuration.getDefaultApiClient();
        defaultClient.setBasePath("https://vcell.cam.uchc.edu");
        
        // Configure OAuth2 access token for authorization: openId
        OAuth openId = (OAuth) defaultClient.getAuthentication("openId");
        openId.setAccessToken("YOUR ACCESS TOKEN");

        GeometriesApi apiInstance = new GeometriesApi(defaultClient);
        String geometryId = "401234567"; // String | The geometry.
        org.vcell.api.dto.documents.DocumentAccess orgVcellApiDtoDocumentsDocumentAccess = new org.vcell.api.dto.documents.DocumentAccess(); // org.vcell.api.dto.documents.DocumentAccess | 
        String ifMatch = "ifMatch_example"; // String | The ETag of the access setting as read (GET). If the setting changed since, the request is refused with 412.
        try {
            org.vcell.api.dto.documents.DocumentAccess result = apiInstance.replaceGeometryAccess(geometryId, orgVcellApiDtoDocumentsDocumentAccess, ifMatch);
            System.out.println(result);
        } catch (ApiException e) {
            System.err.println("Exception when calling GeometriesApi#replaceGeometryAccess");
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
| **geometryId** | **String**| The geometry. | |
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
| **400** | Problem validation-failed (errors[] code invalid-id for the geometry id; required or invalid-value for the visibility; members-not-allowed, members-required, unknown-user, owner-in-list, duplicate-user or user-id-mismatch for the users) or bad-request (unreadable body). |  -  |
| **401** | Problem not-authenticated: no valid sign-in. |  -  |
| **403** | Problem forbidden: the caller can read the geometry but does not own it, or the login is linked to more than one VCell account; or account-not-linked: the login has no linked VCell account. |  -  |
| **404** | Problem not-found: no such geometry, or not one the caller can read. |  -  |
| **409** | Problem document-published: the version is published, and stays public. |  -  |
| **412** | Problem precondition-failed: the access setting changed since it was read (If-Match), or while it was being replaced. |  -  |
| **413** | Problem request-too-large: more than 100 users in &#39;sharedWith&#39;. |  -  |
| **415** | Problem about:blank: the request body is not application/json. |  -  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **500** | Problem internal-error: unexpected server error. |  -  |
| **503** | Problem service-unavailable: another request held the version for longer than the server waits; nothing was changed. Retry after the Retry-After delay. |  * Retry-After - Seconds to wait before retrying. <br>  |

## replaceGeometryAccessWithHttpInfo

> ApiResponse<org.vcell.api.dto.documents.DocumentAccess> replaceGeometryAccess replaceGeometryAccessWithHttpInfo(geometryId, orgVcellApiDtoDocumentsDocumentAccess, ifMatch)

Set who may read a geometry

Replaces who may read this geometry with the setting sent: &#39;private&#39;, &#39;public&#39;, or &#39;shared&#39; with the users listed by user name in &#39;sharedWith&#39; (1 to 100; more is 413, request-too-large). The whole setting is applied at once, or nothing is: a user name with no VCell account, the owner, a user listed twice or a &#39;userId&#39; that is not the named user&#39;s id refuses the request with 400 (validation-failed, errors[] codes unknown-user, owner-in-list, duplicate-user, user-id-mismatch). Only this version changes; other versions of the document keep their own setting. A published version stays public: changing it is refused with 409 (document-published). Send the ETag of the setting you read in If-Match: if the setting changed since, the request is refused with 412 (precondition-failed) and nothing changes. Sending the setting the version already has changes nothing and answers 200. Only the owner may call this: a caller who can read the version but does not own it, administrators included, gets 403 (forbidden); one who cannot read it gets 404 (not-found). Requires a signed-in user with a linked VCell account: anonymous callers get 401 (not-authenticated), a login with no linked account 403 (account-not-linked).

### Example

```java
// Import classes:
import org.vcell.restclient.ApiClient;
import org.vcell.restclient.ApiException;
import org.vcell.restclient.ApiResponse;
import org.vcell.restclient.Configuration;
import org.vcell.restclient.auth.*;
import org.vcell.restclient.models.*;
import org.vcell.restclient.api.GeometriesApi;

public class Example {
    public static void main(String[] args) {
        ApiClient defaultClient = Configuration.getDefaultApiClient();
        defaultClient.setBasePath("https://vcell.cam.uchc.edu");
        
        // Configure OAuth2 access token for authorization: openId
        OAuth openId = (OAuth) defaultClient.getAuthentication("openId");
        openId.setAccessToken("YOUR ACCESS TOKEN");

        GeometriesApi apiInstance = new GeometriesApi(defaultClient);
        String geometryId = "401234567"; // String | The geometry.
        org.vcell.api.dto.documents.DocumentAccess orgVcellApiDtoDocumentsDocumentAccess = new org.vcell.api.dto.documents.DocumentAccess(); // org.vcell.api.dto.documents.DocumentAccess | 
        String ifMatch = "ifMatch_example"; // String | The ETag of the access setting as read (GET). If the setting changed since, the request is refused with 412.
        try {
            ApiResponse<org.vcell.api.dto.documents.DocumentAccess> response = apiInstance.replaceGeometryAccessWithHttpInfo(geometryId, orgVcellApiDtoDocumentsDocumentAccess, ifMatch);
            System.out.println("Status code: " + response.getStatusCode());
            System.out.println("Response headers: " + response.getHeaders());
            System.out.println("Response body: " + response.getData());
        } catch (ApiException e) {
            System.err.println("Exception when calling GeometriesApi#replaceGeometryAccess");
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
| **geometryId** | **String**| The geometry. | |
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
| **400** | Problem validation-failed (errors[] code invalid-id for the geometry id; required or invalid-value for the visibility; members-not-allowed, members-required, unknown-user, owner-in-list, duplicate-user or user-id-mismatch for the users) or bad-request (unreadable body). |  -  |
| **401** | Problem not-authenticated: no valid sign-in. |  -  |
| **403** | Problem forbidden: the caller can read the geometry but does not own it, or the login is linked to more than one VCell account; or account-not-linked: the login has no linked VCell account. |  -  |
| **404** | Problem not-found: no such geometry, or not one the caller can read. |  -  |
| **409** | Problem document-published: the version is published, and stays public. |  -  |
| **412** | Problem precondition-failed: the access setting changed since it was read (If-Match), or while it was being replaced. |  -  |
| **413** | Problem request-too-large: more than 100 users in &#39;sharedWith&#39;. |  -  |
| **415** | Problem about:blank: the request body is not application/json. |  -  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **500** | Problem internal-error: unexpected server error. |  -  |
| **503** | Problem service-unavailable: another request held the version for longer than the server waits; nothing was changed. Retry after the Retry-After delay. |  * Retry-After - Seconds to wait before retrying. <br>  |

