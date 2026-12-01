# GeometriesApi

All URIs are relative to *https://vcell.cam.uchc.edu*

| Method | HTTP request | Description |
|------------- | ------------- | -------------|
| [**listGeometryReferencingDocuments**](GeometriesApi.md#listGeometryReferencingDocuments) | **GET** /api/v2/geometries/{geometryId}/referencing-documents | List documents that use a geometry |
| [**listGeometryReferencingDocumentsWithHttpInfo**](GeometriesApi.md#listGeometryReferencingDocumentsWithHttpInfo) | **GET** /api/v2/geometries/{geometryId}/referencing-documents | List documents that use a geometry |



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
        Integer limit = 100; // Integer | At most this many items, from 1 to 500; default 100.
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
| **limit** | **Integer**| At most this many items, from 1 to 500; default 100. | [optional] [default to 100] |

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
        Integer limit = 100; // Integer | At most this many items, from 1 to 500; default 100.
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
| **limit** | **Integer**| At most this many items, from 1 to 500; default 100. | [optional] [default to 100] |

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
| **500** | Problem internal-error: unexpected server error. |  -  |

