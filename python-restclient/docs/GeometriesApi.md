# vcell_client.GeometriesApi

All URIs are relative to *https://vcell.cam.uchc.edu*

Method | HTTP request | Description
------------- | ------------- | -------------
[**list_geometry_referencing_documents**](GeometriesApi.md#list_geometry_referencing_documents) | **GET** /api/v2/geometries/{geometryId}/referencing-documents | List documents that use a geometry


# **list_geometry_referencing_documents**
> ReferencingDocumentPage list_geometry_referencing_documents(geometry_id, cursor=cursor, limit=limit)

List documents that use a geometry

Returns the saved BioModel and MathModel versions that use this geometry, newest first: one item per BioModel application whose geometry it is, and one per MathModel whose math uses it. Geometries saved as later versions branched from this one count as this geometry, as they do in the desktop. Versions the caller cannot read are left out; the geometry's owner and administrators get, in 'unreadableCount', how many were left out on this page (null for anyone else). 'hasUnlinkedReferences' is true when no saved version uses the geometry but stored rows left by earlier edits still refer to it, which keep it from being deleted until the daily cleanup. Paged: pass 'nextCursor' back as 'cursor' until it is null. A page can be empty with a cursor when every row after the previous page is unreadable. Callable by whoever can read the geometry (its owner, members of the group it is shared with, anyone when it is public or used by a document they can read, administrators); anyone else gets 404 (not-found), as for a geometry that does not exist. Requires a signed-in user with a linked VCell account: anonymous callers get 401 (not-authenticated), a login with no linked account 403 (account-not-linked).

### Example

```python
import time
import os
import vcell_client
from vcell_client.models.referencing_document_page import ReferencingDocumentPage
from vcell_client.rest import ApiException
from pprint import pprint

# Defining the host is optional and defaults to https://vcell.cam.uchc.edu
# See configuration.py for a list of all supported configuration parameters.
configuration = vcell_client.Configuration(
    host = "https://vcell.cam.uchc.edu"
)

# The client must configure the authentication and authorization parameters
# in accordance with the API server security policy.
# Examples for each auth method are provided below, use the example that
# satisfies your auth use case.

# Enter a context with an instance of the API client
with vcell_client.ApiClient(configuration) as api_client:
    # Create an instance of the API class
    api_instance = vcell_client.GeometriesApi(api_client)
    geometry_id = '201234570' # str | The geometry.
    cursor = 'cjF8MjAyNi0xMS0zMFQxNDowNXwyMDEyMzQ1Njd8MjAxMjM0NTY5' # str | The page to read: 'nextCursor' of the previous page, exactly as received. Omit it for the first page. (optional)
    limit = 100 # int | At most this many items, from 1 to 500; default 100. (optional) (default to 100)

    try:
        # List documents that use a geometry
        api_response = api_instance.list_geometry_referencing_documents(geometry_id, cursor=cursor, limit=limit)
        print("The response of GeometriesApi->list_geometry_referencing_documents:\n")
        pprint(api_response)
    except Exception as e:
        print("Exception when calling GeometriesApi->list_geometry_referencing_documents: %s\n" % e)
```



### Parameters

Name | Type | Description  | Notes
------------- | ------------- | ------------- | -------------
 **geometry_id** | **str**| The geometry. | 
 **cursor** | **str**| The page to read: &#39;nextCursor&#39; of the previous page, exactly as received. Omit it for the first page. | [optional] 
 **limit** | **int**| At most this many items, from 1 to 500; default 100. | [optional] [default to 100]

### Return type

[**ReferencingDocumentPage**](ReferencingDocumentPage.md)

### Authorization

[openId](../README.md#openId)

### HTTP request headers

 - **Content-Type**: Not defined
 - **Accept**: application/json, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
**200** | One page of the versions that use the geometry. |  -  |
**400** | Problem validation-failed, with errors[] naming each invalid parameter: &#39;geometryId&#39; (invalid-id), &#39;cursor&#39; (invalid-cursor: not a cursor from this endpoint), &#39;limit&#39; (invalid-value, out-of-range). |  -  |
**401** | Problem not-authenticated: no valid sign-in. |  -  |
**403** | Problem account-not-linked: the login has no linked VCell account; or forbidden: the login is linked to more than one VCell account. |  -  |
**404** | Problem not-found: no such geometry, or not one the caller can read. |  -  |
**500** | Problem internal-error: unexpected server error. |  -  |

[[Back to top]](#) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to Model list]](../README.md#documentation-for-models) [[Back to README]](../README.md)

