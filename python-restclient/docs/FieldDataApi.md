# vcell_client.FieldDataApi

All URIs are relative to *https://vcell.cam.uchc.edu*

Method | HTTP request | Description
------------- | ------------- | -------------
[**list_field_data_referencing_documents**](FieldDataApi.md#list_field_data_referencing_documents) | **GET** /api/v2/field-data/{fieldDataId}/referencing-documents | List documents that use field data


# **list_field_data_referencing_documents**
> ReferencingDocumentPage list_field_data_referencing_documents(field_data_id, cursor=cursor, limit=limit)

List documents that use field data

Returns the saved BioModel and MathModel versions that use this field data, newest first: one item per BioModel application whose math uses it, and one per MathModel whose math uses it. Math saved as later versions branched from one that uses it counts too, as it does in the desktop. Versions the caller cannot read are left out and counted in 'unreadableCount' (on this page). 'hasUnlinkedReferences' is true when no saved version uses the field data but stored math left by earlier edits still refers to it, which keeps it from being deleted until the daily cleanup; this call deletes nothing. Paged: pass 'nextCursor' back as 'cursor' until it is null. Each request examines a bounded number of rows, so a page can hold fewer items than 'limit', even none, and still have a 'nextCursor'. Cursors are opaque and integrity-protected; one that was not issued for this list is refused with 400 (invalid-cursor). Callable by the field data's owner and administrators; anyone else gets 404 (not-found), as for field data that does not exist. Requires a signed-in user with a linked VCell account: anonymous callers get 401 (not-authenticated), a login with no linked account 403 (account-not-linked).

### Example

* OAuth Authentication (openId):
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

configuration.access_token = os.environ["ACCESS_TOKEN"]

# Enter a context with an instance of the API client
with vcell_client.ApiClient(configuration) as api_client:
    # Create an instance of the API class
    api_instance = vcell_client.FieldDataApi(api_client)
    field_data_id = '201234580' # str | The field data.
    cursor = 'q3v9WkS0bX2pV7cN1eRj8fT4yH6mL0aZ5uQ2iO9gD3sKwE7rY1tB4nC8xM6hJ2vF0lP5zA9' # str | The page to read: 'nextCursor' of the previous page, exactly as received. Omit it for the first page. (optional)
    limit = 100 # int | At most this many items, from 1 to 500; default 100. A page can hold fewer, even none, and still have a nextCursor: page until nextCursor is null. (optional) (default to 100)

    try:
        # List documents that use field data
        api_response = api_instance.list_field_data_referencing_documents(field_data_id, cursor=cursor, limit=limit)
        print("The response of FieldDataApi->list_field_data_referencing_documents:\n")
        pprint(api_response)
    except Exception as e:
        print("Exception when calling FieldDataApi->list_field_data_referencing_documents: %s\n" % e)
```



### Parameters

Name | Type | Description  | Notes
------------- | ------------- | ------------- | -------------
 **field_data_id** | **str**| The field data. | 
 **cursor** | **str**| The page to read: &#39;nextCursor&#39; of the previous page, exactly as received. Omit it for the first page. | [optional] 
 **limit** | **int**| At most this many items, from 1 to 500; default 100. A page can hold fewer, even none, and still have a nextCursor: page until nextCursor is null. | [optional] [default to 100]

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
**200** | One page of the versions that use the field data. |  -  |
**400** | Problem validation-failed, with errors[] naming each invalid parameter: &#39;fieldDataId&#39; (invalid-id), &#39;cursor&#39; (invalid-cursor: not a cursor from this endpoint), &#39;limit&#39; (invalid-value, out-of-range). |  -  |
**401** | Problem not-authenticated: no valid sign-in. |  -  |
**403** | Problem account-not-linked: the login has no linked VCell account; or forbidden: the login is linked to more than one VCell account. |  -  |
**404** | Problem not-found: no such field data, or not the caller&#39;s own (administrators read any). |  -  |
**426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
**500** | Problem internal-error: unexpected server error. |  -  |

[[Back to top]](#) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to Model list]](../README.md#documentation-for-models) [[Back to README]](../README.md)

