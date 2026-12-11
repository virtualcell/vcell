# FieldDataApi

All URIs are relative to *https://vcell.cam.uchc.edu*

| Method | HTTP request | Description |
|------------- | ------------- | -------------|
| [**listFieldDataReferencingDocuments**](FieldDataApi.md#listFieldDataReferencingDocuments) | **GET** /api/v2/field-data/{fieldDataId}/referencing-documents | List documents that use field data |
| [**listFieldDataReferencingDocumentsWithHttpInfo**](FieldDataApi.md#listFieldDataReferencingDocumentsWithHttpInfo) | **GET** /api/v2/field-data/{fieldDataId}/referencing-documents | List documents that use field data |



## listFieldDataReferencingDocuments

> org.vcell.api.dto.documents.ReferencingDocumentPage listFieldDataReferencingDocuments(fieldDataId, cursor, limit)

List documents that use field data

Returns the saved BioModel and MathModel versions that use this field data, newest first: one item per BioModel application whose math uses it, and one per MathModel whose math uses it. Math saved as later versions branched from one that uses it counts too, as it does in the desktop. Versions the caller cannot read are left out and counted in &#39;unreadableCount&#39; (on this page). &#39;hasUnlinkedReferences&#39; is true when no saved version uses the field data but stored math left by earlier edits still refers to it, which keeps it from being deleted until the daily cleanup; this call deletes nothing. Paged: pass &#39;nextCursor&#39; back as &#39;cursor&#39; until it is null. Each request examines a bounded number of rows, so a page can hold fewer items than &#39;limit&#39;, even none, and still have a &#39;nextCursor&#39;. Cursors are opaque and integrity-protected; one that was not issued for this list is refused with 400 (invalid-cursor). Callable by the field data&#39;s owner and administrators; anyone else gets 404 (not-found), as for field data that does not exist. Requires a signed-in user with a linked VCell account: anonymous callers get 401 (not-authenticated), a login with no linked account 403 (account-not-linked).

### Example

```java
// Import classes:
import org.vcell.restclient.ApiClient;
import org.vcell.restclient.ApiException;
import org.vcell.restclient.Configuration;
import org.vcell.restclient.auth.*;
import org.vcell.restclient.models.*;
import org.vcell.restclient.api.FieldDataApi;

public class Example {
    public static void main(String[] args) {
        ApiClient defaultClient = Configuration.getDefaultApiClient();
        defaultClient.setBasePath("https://vcell.cam.uchc.edu");
        
        // Configure OAuth2 access token for authorization: openId
        OAuth openId = (OAuth) defaultClient.getAuthentication("openId");
        openId.setAccessToken("YOUR ACCESS TOKEN");

        FieldDataApi apiInstance = new FieldDataApi(defaultClient);
        String fieldDataId = "201234580"; // String | The field data.
        String cursor = "q3v9WkS0bX2pV7cN1eRj8fT4yH6mL0aZ5uQ2iO9gD3sKwE7rY1tB4nC8xM6hJ2vF0lP5zA9"; // String | The page to read: 'nextCursor' of the previous page, exactly as received. Omit it for the first page.
        Integer limit = 100; // Integer | At most this many items, from 1 to 500; default 100. A page can hold fewer, even none, and still have a nextCursor: page until nextCursor is null.
        try {
            org.vcell.api.dto.documents.ReferencingDocumentPage result = apiInstance.listFieldDataReferencingDocuments(fieldDataId, cursor, limit);
            System.out.println(result);
        } catch (ApiException e) {
            System.err.println("Exception when calling FieldDataApi#listFieldDataReferencingDocuments");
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
| **fieldDataId** | **String**| The field data. | |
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
| **200** | One page of the versions that use the field data. |  -  |
| **400** | Problem validation-failed, with errors[] naming each invalid parameter: &#39;fieldDataId&#39; (invalid-id), &#39;cursor&#39; (invalid-cursor: not a cursor from this endpoint), &#39;limit&#39; (invalid-value, out-of-range). |  -  |
| **401** | Problem not-authenticated: no valid sign-in. |  -  |
| **403** | Problem account-not-linked: the login has no linked VCell account; or forbidden: the login is linked to more than one VCell account. |  -  |
| **404** | Problem not-found: no such field data, or not the caller&#39;s own (administrators read any). |  -  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **500** | Problem internal-error: unexpected server error. |  -  |

## listFieldDataReferencingDocumentsWithHttpInfo

> ApiResponse<org.vcell.api.dto.documents.ReferencingDocumentPage> listFieldDataReferencingDocuments listFieldDataReferencingDocumentsWithHttpInfo(fieldDataId, cursor, limit)

List documents that use field data

Returns the saved BioModel and MathModel versions that use this field data, newest first: one item per BioModel application whose math uses it, and one per MathModel whose math uses it. Math saved as later versions branched from one that uses it counts too, as it does in the desktop. Versions the caller cannot read are left out and counted in &#39;unreadableCount&#39; (on this page). &#39;hasUnlinkedReferences&#39; is true when no saved version uses the field data but stored math left by earlier edits still refers to it, which keeps it from being deleted until the daily cleanup; this call deletes nothing. Paged: pass &#39;nextCursor&#39; back as &#39;cursor&#39; until it is null. Each request examines a bounded number of rows, so a page can hold fewer items than &#39;limit&#39;, even none, and still have a &#39;nextCursor&#39;. Cursors are opaque and integrity-protected; one that was not issued for this list is refused with 400 (invalid-cursor). Callable by the field data&#39;s owner and administrators; anyone else gets 404 (not-found), as for field data that does not exist. Requires a signed-in user with a linked VCell account: anonymous callers get 401 (not-authenticated), a login with no linked account 403 (account-not-linked).

### Example

```java
// Import classes:
import org.vcell.restclient.ApiClient;
import org.vcell.restclient.ApiException;
import org.vcell.restclient.ApiResponse;
import org.vcell.restclient.Configuration;
import org.vcell.restclient.auth.*;
import org.vcell.restclient.models.*;
import org.vcell.restclient.api.FieldDataApi;

public class Example {
    public static void main(String[] args) {
        ApiClient defaultClient = Configuration.getDefaultApiClient();
        defaultClient.setBasePath("https://vcell.cam.uchc.edu");
        
        // Configure OAuth2 access token for authorization: openId
        OAuth openId = (OAuth) defaultClient.getAuthentication("openId");
        openId.setAccessToken("YOUR ACCESS TOKEN");

        FieldDataApi apiInstance = new FieldDataApi(defaultClient);
        String fieldDataId = "201234580"; // String | The field data.
        String cursor = "q3v9WkS0bX2pV7cN1eRj8fT4yH6mL0aZ5uQ2iO9gD3sKwE7rY1tB4nC8xM6hJ2vF0lP5zA9"; // String | The page to read: 'nextCursor' of the previous page, exactly as received. Omit it for the first page.
        Integer limit = 100; // Integer | At most this many items, from 1 to 500; default 100. A page can hold fewer, even none, and still have a nextCursor: page until nextCursor is null.
        try {
            ApiResponse<org.vcell.api.dto.documents.ReferencingDocumentPage> response = apiInstance.listFieldDataReferencingDocumentsWithHttpInfo(fieldDataId, cursor, limit);
            System.out.println("Status code: " + response.getStatusCode());
            System.out.println("Response headers: " + response.getHeaders());
            System.out.println("Response body: " + response.getData());
        } catch (ApiException e) {
            System.err.println("Exception when calling FieldDataApi#listFieldDataReferencingDocuments");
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
| **fieldDataId** | **String**| The field data. | |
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
| **200** | One page of the versions that use the field data. |  -  |
| **400** | Problem validation-failed, with errors[] naming each invalid parameter: &#39;fieldDataId&#39; (invalid-id), &#39;cursor&#39; (invalid-cursor: not a cursor from this endpoint), &#39;limit&#39; (invalid-value, out-of-range). |  -  |
| **401** | Problem not-authenticated: no valid sign-in. |  -  |
| **403** | Problem account-not-linked: the login has no linked VCell account; or forbidden: the login is linked to more than one VCell account. |  -  |
| **404** | Problem not-found: no such field data, or not the caller&#39;s own (administrators read any). |  -  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **500** | Problem internal-error: unexpected server error. |  -  |

