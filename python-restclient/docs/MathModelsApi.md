# vcell_client.MathModelsApi

All URIs are relative to *https://vcell.cam.uchc.edu*

Method | HTTP request | Description
------------- | ------------- | -------------
[**get_math_model_access**](MathModelsApi.md#get_math_model_access) | **GET** /api/v2/mathmodels/{mathModelId}/access | Get who may read a MathModel
[**get_math_model_curation_status**](MathModelsApi.md#get_math_model_curation_status) | **GET** /api/v2/mathmodels/{mathModelId}/curation-status | Get a MathModel&#39;s curation state
[**get_math_model_version_name**](MathModelsApi.md#get_math_model_version_name) | **GET** /api/v2/mathmodels/{mathModelId}/version-name | Get a MathModel version&#39;s name
[**list_math_model_geometries**](MathModelsApi.md#list_math_model_geometries) | **GET** /api/v2/mathmodels/{mathModelId}/geometries | List a MathModel&#39;s geometries
[**replace_math_model_access**](MathModelsApi.md#replace_math_model_access) | **PUT** /api/v2/mathmodels/{mathModelId}/access | Set who may read a MathModel
[**replace_math_model_curation_status**](MathModelsApi.md#replace_math_model_curation_status) | **PUT** /api/v2/mathmodels/{mathModelId}/curation-status | Set a MathModel&#39;s curation state
[**replace_math_model_version_name**](MathModelsApi.md#replace_math_model_version_name) | **PUT** /api/v2/mathmodels/{mathModelId}/version-name | Name, rename or unname a MathModel version


# **get_math_model_access**
> DocumentAccess get_math_model_access(math_model_id)

Get who may read a MathModel

Returns who may read this MathModel version: only its owner ('private'), everyone ('public'), or its owner and the users it is shared with ('shared'). The owner and administrators also get the users, in 'sharedWith'; any other reader gets the visibility only ('sharedWith' absent). The ETag header identifies the setting; the owner sends it back in If-Match when replacing it. Readers other than the owner and administrators get an ETag made from what they are shown, which does not change when only the users the version is shared with change. Readable by whoever can read the version: its owner, administrators, members of the group it is shared with, and anyone, without signing in, when it is public. A login with no linked VCell account is treated as anonymous. Anyone else gets 404 (not-found), as for a MathModel that does not exist. A token that is sent but invalid or expired gets 401 (not-authenticated).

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
    api_instance = vcell_client.MathModelsApi(api_client)
    math_model_id = '301234567' # str | The MathModel version.

    try:
        # Get who may read a MathModel
        api_response = api_instance.get_math_model_access(math_model_id)
        print("The response of MathModelsApi->get_math_model_access:\n")
        pprint(api_response)
    except Exception as e:
        print("Exception when calling MathModelsApi->get_math_model_access: %s\n" % e)
```



### Parameters

Name | Type | Description  | Notes
------------- | ------------- | ------------- | -------------
 **math_model_id** | **str**| The MathModel version. | 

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
**400** | Problem validation-failed: the MathModel id is not a number (errors[] code invalid-id). |  -  |
**401** | Problem not-authenticated: a token was sent but is invalid or expired. |  -  |
**403** | Problem forbidden: a token was sent for a login linked to more than one VCell account. (A login with no linked account reads as anonymous.) |  -  |
**404** | Problem not-found: no such MathModel, or not one the caller can read. |  -  |
**426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
**429** | Problem too-many-requests: an anonymous caller (no token, or a login with no linked VCell account) is over its share of this server, per client address: a burst of requests, a rate a second or an hour, or a number of requests at once. The limits are this server&#39;s settings (per server instance; heavier requests cost more). The member &#39;reason&#39; says which: rate, hourly or concurrency. Wait Retry-After seconds and retry, or sign in, which removes these limits. |  * Retry-After - Seconds to wait before retrying. <br>  |
**500** | Problem internal-error: unexpected server error. |  -  |
**503** | Problem service-unavailable: this server&#39;s capacity for anonymous callers is full. Retry after Retry-After seconds, or sign in. |  * Retry-After - Seconds to wait before retrying. <br>  |

[[Back to top]](#) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to Model list]](../README.md#documentation-for-models) [[Back to README]](../README.md)

# **get_math_model_curation_status**
> CurationStatus get_math_model_curation_status(math_model_id)

Get a MathModel's curation state

Returns the curation state of this MathModel version: 'current', 'archived' or 'published'. Readable by whoever can read the version: its owner, administrators, members of the group it is shared with, and anyone, without signing in, when it is public. A login with no linked VCell account is treated as anonymous. Anyone else gets 404 (not-found), as for a MathModel that does not exist. A token that is sent but invalid or expired gets 401 (not-authenticated).

### Example

* OAuth Authentication (openId):
```python
import time
import os
import vcell_client
from vcell_client.models.curation_status import CurationStatus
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
    api_instance = vcell_client.MathModelsApi(api_client)
    math_model_id = '301234567' # str | The MathModel version.

    try:
        # Get a MathModel's curation state
        api_response = api_instance.get_math_model_curation_status(math_model_id)
        print("The response of MathModelsApi->get_math_model_curation_status:\n")
        pprint(api_response)
    except Exception as e:
        print("Exception when calling MathModelsApi->get_math_model_curation_status: %s\n" % e)
```



### Parameters

Name | Type | Description  | Notes
------------- | ------------- | ------------- | -------------
 **math_model_id** | **str**| The MathModel version. | 

### Return type

[**CurationStatus**](CurationStatus.md)

### Authorization

[openId](../README.md#openId)

### HTTP request headers

 - **Content-Type**: Not defined
 - **Accept**: application/json, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
**200** | The version&#39;s curation state. |  -  |
**400** | Problem validation-failed: the MathModel id is not a number (errors[] code invalid-id). |  -  |
**401** | Problem not-authenticated: a token was sent but is invalid or expired. |  -  |
**403** | Problem forbidden: a token was sent for a login linked to more than one VCell account. (A login with no linked account reads as anonymous.) |  -  |
**404** | Problem not-found: no such MathModel, or not one the caller can read. |  -  |
**426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
**429** | Problem too-many-requests: an anonymous caller (no token, or a login with no linked VCell account) is over its share of this server, per client address: a burst of requests, a rate a second or an hour, or a number of requests at once. The limits are this server&#39;s settings (per server instance; heavier requests cost more). The member &#39;reason&#39; says which: rate, hourly or concurrency. Wait Retry-After seconds and retry, or sign in, which removes these limits. |  * Retry-After - Seconds to wait before retrying. <br>  |
**500** | Problem internal-error: unexpected server error. |  -  |
**503** | Problem service-unavailable: this server&#39;s capacity for anonymous callers is full. Retry after Retry-After seconds, or sign in. |  * Retry-After - Seconds to wait before retrying. <br>  |

[[Back to top]](#) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to Model list]](../README.md#documentation-for-models) [[Back to README]](../README.md)

# **get_math_model_version_name**
> VersionName get_math_model_version_name(math_model_id)

Get a MathModel version's name

Returns the name of this MathModel version. A version with a name is an Official version, one its owner chose to keep. One without has no 'name' in the response: it is a Backup version, saved along the way, or was saved before versions could have names (before VCell 8.4) and counts as Official too. Readable by whoever can read the version: its owner, administrators, members of the group it is shared with, and anyone, without signing in, when it is public. A login with no linked VCell account is treated as anonymous. Anyone else gets 404 (not-found), as for a MathModel that does not exist. A token that is sent but invalid or expired gets 401 (not-authenticated).

### Example

* OAuth Authentication (openId):
```python
import time
import os
import vcell_client
from vcell_client.models.version_name import VersionName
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
    api_instance = vcell_client.MathModelsApi(api_client)
    math_model_id = '201234567' # str | The MathModel version.

    try:
        # Get a MathModel version's name
        api_response = api_instance.get_math_model_version_name(math_model_id)
        print("The response of MathModelsApi->get_math_model_version_name:\n")
        pprint(api_response)
    except Exception as e:
        print("Exception when calling MathModelsApi->get_math_model_version_name: %s\n" % e)
```



### Parameters

Name | Type | Description  | Notes
------------- | ------------- | ------------- | -------------
 **math_model_id** | **str**| The MathModel version. | 

### Return type

[**VersionName**](VersionName.md)

### Authorization

[openId](../README.md#openId)

### HTTP request headers

 - **Content-Type**: Not defined
 - **Accept**: application/json, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
**200** | The version&#39;s name; no &#39;name&#39; when it has none. |  -  |
**400** | Problem validation-failed: the MathModel id is not a number (errors[] code invalid-id). |  -  |
**401** | Problem not-authenticated: a token was sent but is invalid or expired. |  -  |
**403** | Problem forbidden: a token was sent for a login linked to more than one VCell account. (A login with no linked account reads as anonymous.) |  -  |
**404** | Problem not-found: no such MathModel, or not one the caller can read. |  -  |
**426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
**429** | Problem too-many-requests: an anonymous caller (no token, or a login with no linked VCell account) is over its share of this server, per client address: a burst of requests, a rate a second or an hour, or a number of requests at once. The limits are this server&#39;s settings (per server instance; heavier requests cost more). The member &#39;reason&#39; says which: rate, hourly or concurrency. Wait Retry-After seconds and retry, or sign in, which removes these limits. |  * Retry-After - Seconds to wait before retrying. <br>  |
**500** | Problem internal-error: unexpected server error. |  -  |
**503** | Problem service-unavailable: this server&#39;s capacity for anonymous callers is full. Retry after Retry-After seconds, or sign in. |  * Retry-After - Seconds to wait before retrying. <br>  |

[[Back to top]](#) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to Model list]](../README.md#documentation-for-models) [[Back to README]](../README.md)

# **list_math_model_geometries**
> DocumentGeometries list_math_model_geometries(math_model_id)

List a MathModel's geometries

Returns the geometry of this MathModel version when it is spatial: its id, name and dimension (1 to 3), as the list's one entry; a compartmental MathModel gives an empty list. Readable by whoever can read the version: its owner, administrators, members of the group it is shared with, and anyone, without signing in, when it is public. A login with no linked VCell account is treated as anonymous. Anyone else gets 404 (not-found), as for a MathModel that does not exist. A token that is sent but invalid or expired gets 401 (not-authenticated).

### Example

* OAuth Authentication (openId):
```python
import time
import os
import vcell_client
from vcell_client.models.document_geometries import DocumentGeometries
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
    api_instance = vcell_client.MathModelsApi(api_client)
    math_model_id = '201234567' # str | The MathModel version.

    try:
        # List a MathModel's geometries
        api_response = api_instance.list_math_model_geometries(math_model_id)
        print("The response of MathModelsApi->list_math_model_geometries:\n")
        pprint(api_response)
    except Exception as e:
        print("Exception when calling MathModelsApi->list_math_model_geometries: %s\n" % e)
```



### Parameters

Name | Type | Description  | Notes
------------- | ------------- | ------------- | -------------
 **math_model_id** | **str**| The MathModel version. | 

### Return type

[**DocumentGeometries**](DocumentGeometries.md)

### Authorization

[openId](../README.md#openId)

### HTTP request headers

 - **Content-Type**: Not defined
 - **Accept**: application/json, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
**200** | The version&#39;s spatial geometry, if any. |  -  |
**400** | Problem validation-failed: the MathModel id is not a number (errors[] code invalid-id). |  -  |
**401** | Problem not-authenticated: a token was sent but is invalid or expired. |  -  |
**403** | Problem forbidden: a token was sent for a login linked to more than one VCell account. (A login with no linked account reads as anonymous.) |  -  |
**404** | Problem not-found: no such MathModel, or not one the caller can read. |  -  |
**426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
**429** | Problem too-many-requests: an anonymous caller (no token, or a login with no linked VCell account) is over its share of this server, per client address: a burst of requests, a rate a second or an hour, or a number of requests at once. The limits are this server&#39;s settings (per server instance; heavier requests cost more). The member &#39;reason&#39; says which: rate, hourly or concurrency. Wait Retry-After seconds and retry, or sign in, which removes these limits. |  * Retry-After - Seconds to wait before retrying. <br>  |
**500** | Problem internal-error: unexpected server error. |  -  |
**503** | Problem service-unavailable: this server&#39;s capacity for anonymous callers is full. Retry after Retry-After seconds, or sign in. |  * Retry-After - Seconds to wait before retrying. <br>  |

[[Back to top]](#) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to Model list]](../README.md#documentation-for-models) [[Back to README]](../README.md)

# **replace_math_model_access**
> DocumentAccess replace_math_model_access(math_model_id, document_access, if_match=if_match)

Set who may read a MathModel

Replaces who may read this MathModel version with the setting sent: 'private', 'public', or 'shared' with the users listed by user name in 'sharedWith' (1 to 100; more is 413, request-too-large). The whole setting is applied at once, or nothing is: a user name with no VCell account, the owner, a user listed twice or a 'userId' that is not the named user's id refuses the request with 400 (validation-failed, errors[] codes unknown-user, owner-in-list, duplicate-user, user-id-mismatch). Only this version changes; other versions of the document keep their own setting. A published version stays public: changing it is refused with 409 (document-published). Send the ETag of the setting you read in If-Match: if the setting changed since, the request is refused with 412 (precondition-failed) and nothing changes. Sending the setting the version already has changes nothing and answers 200. Only the owner may call this: a caller who can read the version but does not own it, administrators included, gets 403 (forbidden); one who cannot read it gets 404 (not-found). Requires a signed-in user with a linked VCell account: anonymous callers get 401 (not-authenticated), a login with no linked account 403 (account-not-linked).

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
    api_instance = vcell_client.MathModelsApi(api_client)
    math_model_id = '301234567' # str | The MathModel version.
    document_access = vcell_client.DocumentAccess() # DocumentAccess | 
    if_match = 'if_match_example' # str | The ETag of the access setting as read (GET). If the setting changed since, the request is refused with 412. (optional)

    try:
        # Set who may read a MathModel
        api_response = api_instance.replace_math_model_access(math_model_id, document_access, if_match=if_match)
        print("The response of MathModelsApi->replace_math_model_access:\n")
        pprint(api_response)
    except Exception as e:
        print("Exception when calling MathModelsApi->replace_math_model_access: %s\n" % e)
```



### Parameters

Name | Type | Description  | Notes
------------- | ------------- | ------------- | -------------
 **math_model_id** | **str**| The MathModel version. | 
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
**400** | Problem validation-failed (errors[] code invalid-id for the MathModel id; required or invalid-value for the visibility; members-not-allowed, members-required, unknown-user, owner-in-list, duplicate-user or user-id-mismatch for the users) or bad-request (unreadable body). |  -  |
**401** | Problem not-authenticated: no valid sign-in. |  -  |
**403** | Problem forbidden: the caller can read the MathModel but does not own it, or the login is linked to more than one VCell account; or account-not-linked: the login has no linked VCell account. |  -  |
**404** | Problem not-found: no such MathModel, or not one the caller can read. |  -  |
**409** | Problem document-published: the version is published, and stays public. |  -  |
**412** | Problem precondition-failed: the access setting changed since it was read (If-Match), or while it was being replaced. |  -  |
**413** | Problem request-too-large: more than 100 users in &#39;sharedWith&#39;. |  -  |
**415** | Problem about:blank: the request body is not application/json. |  -  |
**426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
**500** | Problem internal-error: unexpected server error. |  -  |
**503** | Problem service-unavailable: another request held the version for longer than the server waits; nothing was changed. Retry after the Retry-After delay. |  * Retry-After - Seconds to wait before retrying. <br>  |

[[Back to top]](#) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to Model list]](../README.md#documentation-for-models) [[Back to README]](../README.md)

# **replace_math_model_curation_status**
> CurationStatus replace_math_model_curation_status(math_model_id, curation_status)

Set a MathModel's curation state

Sets the curation state of this MathModel version. The owner may move it from 'current' to 'archived', which cannot be undone: an archived version is frozen and cannot be deleted. Sending the state the version already has changes nothing and answers 200. Any other change is refused with 409 (curation-transition): a step back, and 'published' from any state, because a curator publishes a version through the publication workflow (/api/v1/publications), after its owner has shared it with everyone and archived it. Only the owner may call this: a caller who can read the version but does not own it, administrators included, gets 403 (forbidden); one who cannot read it gets 404 (not-found). Requires a signed-in user with a linked VCell account: anonymous callers get 401 (not-authenticated), a login with no linked account 403 (account-not-linked).

### Example

* OAuth Authentication (openId):
```python
import time
import os
import vcell_client
from vcell_client.models.curation_status import CurationStatus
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
    api_instance = vcell_client.MathModelsApi(api_client)
    math_model_id = '301234567' # str | The MathModel version.
    curation_status = vcell_client.CurationStatus() # CurationStatus | 

    try:
        # Set a MathModel's curation state
        api_response = api_instance.replace_math_model_curation_status(math_model_id, curation_status)
        print("The response of MathModelsApi->replace_math_model_curation_status:\n")
        pprint(api_response)
    except Exception as e:
        print("Exception when calling MathModelsApi->replace_math_model_curation_status: %s\n" % e)
```



### Parameters

Name | Type | Description  | Notes
------------- | ------------- | ------------- | -------------
 **math_model_id** | **str**| The MathModel version. | 
 **curation_status** | [**CurationStatus**](CurationStatus.md)|  | 

### Return type

[**CurationStatus**](CurationStatus.md)

### Authorization

[openId](../README.md#openId)

### HTTP request headers

 - **Content-Type**: application/json
 - **Accept**: application/json, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
**200** | The version&#39;s curation state, now stored. |  -  |
**400** | Problem validation-failed (errors[] code invalid-id for the MathModel id; required or invalid-value for the state) or bad-request (unreadable body). |  -  |
**401** | Problem not-authenticated: no valid sign-in. |  -  |
**403** | Problem forbidden: the caller can read the MathModel but does not own it, or the login is linked to more than one VCell account; or account-not-linked: the login has no linked VCell account. |  -  |
**404** | Problem not-found: no such MathModel, or not one the caller can read. |  -  |
**409** | Problem curation-transition: a step back, or &#39;published&#39;; the detail names the allowed step. |  -  |
**415** | Problem about:blank: the request body is not application/json. |  -  |
**426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
**500** | Problem internal-error: unexpected server error. |  -  |

[[Back to top]](#) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to Model list]](../README.md#documentation-for-models) [[Back to README]](../README.md)

# **replace_math_model_version_name**
> VersionName replace_math_model_version_name(math_model_id, version_name)

Name, rename or unname a MathModel version

Sets the name of this MathModel version, or removes it when the request has no 'name', making it a Backup version (one saved before VCell 8.4 counts as Official even without a name). Only the name changes: the version's content and id stay as they are, so this is not a save. Sending the name the version already has changes nothing and answers 200. A name is 1 to 255 characters (UTF-16 code units), not blank, with no control characters; it is stored as sent. An archived or published version, and one saved before 2005, cannot change its name: 409 (version-name-locked). Only the owner may call this: a caller who can read the version but does not own it, administrators included, gets 403 (forbidden); one who cannot read it gets 404 (not-found). Requires a signed-in user with a linked VCell account: anonymous callers get 401 (not-authenticated), a login with no linked account 403 (account-not-linked).

### Example

* OAuth Authentication (openId):
```python
import time
import os
import vcell_client
from vcell_client.models.version_name import VersionName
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
    api_instance = vcell_client.MathModelsApi(api_client)
    math_model_id = '201234567' # str | The MathModel version.
    version_name = vcell_client.VersionName() # VersionName | 

    try:
        # Name, rename or unname a MathModel version
        api_response = api_instance.replace_math_model_version_name(math_model_id, version_name)
        print("The response of MathModelsApi->replace_math_model_version_name:\n")
        pprint(api_response)
    except Exception as e:
        print("Exception when calling MathModelsApi->replace_math_model_version_name: %s\n" % e)
```



### Parameters

Name | Type | Description  | Notes
------------- | ------------- | ------------- | -------------
 **math_model_id** | **str**| The MathModel version. | 
 **version_name** | [**VersionName**](VersionName.md)|  | 

### Return type

[**VersionName**](VersionName.md)

### Authorization

[openId](../README.md#openId)

### HTTP request headers

 - **Content-Type**: application/json
 - **Accept**: application/json, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
**200** | The version&#39;s name, now stored; no &#39;name&#39; when it has none. |  -  |
**400** | Problem validation-failed (errors[] code invalid-id for the MathModel id; too-long or invalid-value for the name, required for no body at all) or bad-request (unreadable body). |  -  |
**401** | Problem not-authenticated: no valid sign-in. |  -  |
**403** | Problem forbidden: the caller can read the MathModel but does not own it, or the login is linked to more than one VCell account; or account-not-linked: the login has no linked VCell account. |  -  |
**404** | Problem not-found: no such MathModel, or not one the caller can read. |  -  |
**409** | Problem version-name-locked: the version is archived or published, or was saved before 2005; the detail says which. |  -  |
**415** | Problem about:blank: the request body is not application/json. |  -  |
**426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
**500** | Problem internal-error: unexpected server error. |  -  |

[[Back to top]](#) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to Model list]](../README.md#documentation-for-models) [[Back to README]](../README.md)

