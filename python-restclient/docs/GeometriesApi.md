# vcell_client.GeometriesApi

All URIs are relative to *https://vcell.cam.uchc.edu*

Method | HTTP request | Description
------------- | ------------- | -------------
[**get_geometry_access**](GeometriesApi.md#get_geometry_access) | **GET** /api/v2/geometries/{geometryId}/access | Get who may read a geometry
[**list_geometry_referencing_documents**](GeometriesApi.md#list_geometry_referencing_documents) | **GET** /api/v2/geometries/{geometryId}/referencing-documents | List documents that use a geometry
[**replace_geometry_access**](GeometriesApi.md#replace_geometry_access) | **PUT** /api/v2/geometries/{geometryId}/access | Set who may read a geometry


# **get_geometry_access**
> DocumentAccess get_geometry_access(geometry_id)

Get who may read a geometry

Returns who may read this geometry: only its owner ('private'), everyone ('public'), or its owner and the users it is shared with ('shared'). The owner and administrators also get the users, in 'sharedWith'; any other reader gets the visibility only ('sharedWith' absent). The ETag header identifies the setting; the owner sends it back in If-Match when replacing it. Readers other than the owner and administrators get an ETag made from what they are shown, which does not change when only the users the version is shared with change. Readable by whoever can read the version: its owner, administrators, members of the group it is shared with, anyone, without signing in, when it is public, and anyone who can read a BioModel or MathModel version that uses it. A login with no linked VCell account is treated as anonymous. Anyone else gets 404 (not-found), as for a geometry that does not exist. A token that is sent but invalid or expired gets 401 (not-authenticated).

### Example

* OAuth Authentication (openId):
```python
import time
import os
import vcell_client
from vcell_client.models.document_access import DocumentAccess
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
    api_instance = vcell_client.GeometriesApi(api_client)
    geometry_id = '401234567' # str | The geometry.

    try:
        # Get who may read a geometry
        api_response = api_instance.get_geometry_access(geometry_id)
        print("The response of GeometriesApi->get_geometry_access:\n")
        pprint(api_response)
    except Exception as e:
        print("Exception when calling GeometriesApi->get_geometry_access: %s\n" % e)
```



### Parameters

Name | Type | Description  | Notes
------------- | ------------- | ------------- | -------------
 **geometry_id** | **str**| The geometry. | 

### Return type

[**DocumentAccess**](DocumentAccess.md)

### Authorization

[openId](../README.md#openId)

### HTTP request headers

 - **Content-Type**: Not defined
 - **Accept**: application/json, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
**200** | The version&#39;s access setting. |  * ETag - Identifies the version of the content returned (see the operation). <br>  |
**400** | Problem validation-failed: the geometry id is not a number (errors[] code invalid-id). |  -  |
**401** | Problem not-authenticated: a token was sent but is invalid or expired. |  -  |
**403** | Problem forbidden: a token was sent for a login linked to more than one VCell account. (A login with no linked account reads as anonymous.) |  -  |
**404** | Problem not-found: no such geometry, or not one the caller can read. |  -  |
**426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
**429** | Problem too-many-requests: an anonymous caller (no token, or a login with no linked VCell account) is over its share of this server, per client address: a burst of requests, a rate a second or an hour, or a number of requests at once. The limits are this server&#39;s settings (per server instance; heavier requests cost more). The member &#39;reason&#39; says which: rate, hourly or concurrency. Wait Retry-After seconds and retry, or sign in, which removes these limits. |  * Retry-After - Seconds to wait before retrying. <br>  |
**500** | Problem internal-error: unexpected server error. |  -  |
**503** | Problem service-unavailable: this server&#39;s capacity for anonymous callers is full. Retry after Retry-After seconds, or sign in. |  * Retry-After - Seconds to wait before retrying. <br>  |

[[Back to top]](#) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to Model list]](../README.md#documentation-for-models) [[Back to README]](../README.md)

# **list_geometry_referencing_documents**
> ReferencingDocumentPage list_geometry_referencing_documents(geometry_id, cursor=cursor, limit=limit)

List documents that use a geometry

Returns the saved BioModel and MathModel versions that use this geometry, newest first: one item per BioModel application whose geometry it is, and one per MathModel whose math uses it. Geometries saved as later versions branched from this one count as this geometry, as they do in the desktop. Versions the caller cannot read are left out. The geometry's owner and administrators also get 'unreadableCount', how many were left out on this page, and 'hasUnlinkedReferences', true when no saved version uses the geometry but stored rows left by earlier edits still refer to it, which keep it from being deleted until the daily cleanup; both are null for anyone else. Paged: pass 'nextCursor' back as 'cursor' until it is null. Each request examines a bounded number of rows, so a page can hold fewer items than 'limit', even none, and still have a 'nextCursor'. Cursors are opaque and integrity-protected; one that was not issued for this list is refused with 400 (invalid-cursor). Callable by whoever can read the geometry (its owner, members of the group it is shared with, anyone when it is public or used by a document they can read, administrators); anyone else gets 404 (not-found), as for a geometry that does not exist. Requires a signed-in user with a linked VCell account: anonymous callers get 401 (not-authenticated), a login with no linked account 403 (account-not-linked).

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
    api_instance = vcell_client.GeometriesApi(api_client)
    geometry_id = '201234570' # str | The geometry.
    cursor = 'q3v9WkS0bX2pV7cN1eRj8fT4yH6mL0aZ5uQ2iO9gD3sKwE7rY1tB4nC8xM6hJ2vF0lP5zA9' # str | The page to read: 'nextCursor' of the previous page, exactly as received. Omit it for the first page. (optional)
    limit = 100 # int | At most this many items, from 1 to 500; default 100. A page can hold fewer, even none, and still have a nextCursor: page until nextCursor is null. (optional) (default to 100)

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
**200** | One page of the versions that use the geometry. |  -  |
**400** | Problem validation-failed, with errors[] naming each invalid parameter: &#39;geometryId&#39; (invalid-id), &#39;cursor&#39; (invalid-cursor: not a cursor from this endpoint), &#39;limit&#39; (invalid-value, out-of-range). |  -  |
**401** | Problem not-authenticated: no valid sign-in. |  -  |
**403** | Problem account-not-linked: the login has no linked VCell account; or forbidden: the login is linked to more than one VCell account. |  -  |
**404** | Problem not-found: no such geometry, or not one the caller can read. |  -  |
**426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
**500** | Problem internal-error: unexpected server error. |  -  |

[[Back to top]](#) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to Model list]](../README.md#documentation-for-models) [[Back to README]](../README.md)

# **replace_geometry_access**
> DocumentAccess replace_geometry_access(geometry_id, document_access, if_match=if_match)

Set who may read a geometry

Replaces who may read this geometry with the setting sent: 'private', 'public', or 'shared' with the users listed by user name in 'sharedWith' (1 to 100; more is 413, request-too-large). The whole setting is applied at once, or nothing is: a user name with no VCell account, the owner, a user listed twice or a 'userId' that is not the named user's id refuses the request with 400 (validation-failed, errors[] codes unknown-user, owner-in-list, duplicate-user, user-id-mismatch). Only this version changes; other versions of the document keep their own setting. A published version stays public: changing it is refused with 409 (document-published). Send the ETag of the setting you read in If-Match: if the setting changed since, the request is refused with 412 (precondition-failed) and nothing changes. Sending the setting the version already has changes nothing and answers 200. Only the owner may call this: a caller who can read the version but does not own it, administrators included, gets 403 (forbidden); one who cannot read it gets 404 (not-found). Requires a signed-in user with a linked VCell account: anonymous callers get 401 (not-authenticated), a login with no linked account 403 (account-not-linked).

### Example

* OAuth Authentication (openId):
```python
import time
import os
import vcell_client
from vcell_client.models.document_access import DocumentAccess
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
    api_instance = vcell_client.GeometriesApi(api_client)
    geometry_id = '401234567' # str | The geometry.
    document_access = vcell_client.DocumentAccess() # DocumentAccess | 
    if_match = 'if_match_example' # str | The ETag of the access setting as read (GET). If the setting changed since, the request is refused with 412. (optional)

    try:
        # Set who may read a geometry
        api_response = api_instance.replace_geometry_access(geometry_id, document_access, if_match=if_match)
        print("The response of GeometriesApi->replace_geometry_access:\n")
        pprint(api_response)
    except Exception as e:
        print("Exception when calling GeometriesApi->replace_geometry_access: %s\n" % e)
```



### Parameters

Name | Type | Description  | Notes
------------- | ------------- | ------------- | -------------
 **geometry_id** | **str**| The geometry. | 
 **document_access** | [**DocumentAccess**](DocumentAccess.md)|  | 
 **if_match** | **str**| The ETag of the access setting as read (GET). If the setting changed since, the request is refused with 412. | [optional] 

### Return type

[**DocumentAccess**](DocumentAccess.md)

### Authorization

[openId](../README.md#openId)

### HTTP request headers

 - **Content-Type**: application/json
 - **Accept**: application/json, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
**200** | The version&#39;s access setting, now stored. |  * ETag - Identifies the version of the content returned (see the operation). <br>  |
**400** | Problem validation-failed (errors[] code invalid-id for the geometry id; required or invalid-value for the visibility; members-not-allowed, members-required, unknown-user, owner-in-list, duplicate-user or user-id-mismatch for the users) or bad-request (unreadable body). |  -  |
**401** | Problem not-authenticated: no valid sign-in. |  -  |
**403** | Problem forbidden: the caller can read the geometry but does not own it, or the login is linked to more than one VCell account; or account-not-linked: the login has no linked VCell account. |  -  |
**404** | Problem not-found: no such geometry, or not one the caller can read. |  -  |
**409** | Problem document-published: the version is published, and stays public. |  -  |
**412** | Problem precondition-failed: the access setting changed since it was read (If-Match), or while it was being replaced. |  -  |
**413** | Problem request-too-large: more than 100 users in &#39;sharedWith&#39;. |  -  |
**415** | Problem about:blank: the request body is not application/json. |  -  |
**426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
**500** | Problem internal-error: unexpected server error. |  -  |
**503** | Problem service-unavailable: another request held the version for longer than the server waits; nothing was changed. Retry after the Retry-After delay. |  * Retry-After - Seconds to wait before retrying. <br>  |

[[Back to top]](#) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to Model list]](../README.md#documentation-for-models) [[Back to README]](../README.md)

