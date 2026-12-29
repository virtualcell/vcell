# vcell_client.ServerApi

All URIs are relative to *https://vcell.cam.uchc.edu*

Method | HTTP request | Description
------------- | ------------- | -------------
[**get_announcement**](ServerApi.md#get_announcement) | **GET** /api/v2/announcement | Get the announcement
[**get_capabilities**](ServerApi.md#get_capabilities) | **GET** /api/v2/capabilities | Get the server&#39;s capabilities
[**get_version**](ServerApi.md#get_version) | **GET** /api/v2/version | Get the server&#39;s version and the supported client versions


# **get_announcement**
> Announcement get_announcement()

Get the announcement

Returns the announcement this server shows to all users, with when it last changed; 404 when there is none. Changes also arrive as 'announcement' events (listMyEvents). Anyone may read it, signed in or not.

### Example

* OAuth Authentication (openId):
```python
import time
import os
import vcell_client
from vcell_client.models.announcement import Announcement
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
    api_instance = vcell_client.ServerApi(api_client)

    try:
        # Get the announcement
        api_response = api_instance.get_announcement()
        print("The response of ServerApi->get_announcement:\n")
        pprint(api_response)
    except Exception as e:
        print("Exception when calling ServerApi->get_announcement: %s\n" % e)
```



### Parameters
This endpoint does not need any parameter.

### Return type

[**Announcement**](Announcement.md)

### Authorization

[openId](../README.md#openId)

### HTTP request headers

 - **Content-Type**: Not defined
 - **Accept**: application/json, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
**200** | The current announcement. |  -  |
**401** | Problem not-authenticated: a token was sent and is not valid (send none to read anonymously). |  -  |
**403** | Problem forbidden: the login is linked to more than one VCell account. |  -  |
**404** | Problem not-found: there is no announcement. |  -  |
**426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
**429** | Problem too-many-requests: an anonymous caller (no token, or a login with no linked VCell account) is over its share of this server, per client address: a burst of requests, a rate a second or an hour, or a number of requests at once. The limits are this server&#39;s settings (per server instance; heavier requests cost more). The member &#39;reason&#39; says which: rate, hourly or concurrency. Wait Retry-After seconds and retry, or sign in, which removes these limits. |  * Retry-After - Seconds to wait before retrying. <br>  |
**500** | Problem internal-error: unexpected server error. |  -  |
**503** | Problem service-unavailable: this server&#39;s capacity for anonymous callers is full. Retry after Retry-After seconds, or sign in. |  * Retry-After - Seconds to wait before retrying. <br>  |

[[Back to top]](#) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to Model list]](../README.md#documentation-for-models) [[Back to README]](../README.md)

# **get_capabilities**
> Capabilities get_capabilities()

Get the server's capabilities

Returns this server's VCell version, the API areas it serves (core, data) and the feature groups it offers, each a set of /api/v2 endpoints a client switches to together (users.preferences today). Read it once per session: use /api/v2 for a feature group only if it is listed, and the older path otherwise, or when this endpoint answers 404 (an older server). Both lists only grow; ignore identifiers you do not know. Public: no sign-in is needed and the answer is the same for every caller. A token that is sent but invalid or expired gets 401 (not-authenticated).

### Example

```python
import time
import os
import vcell_client
from vcell_client.models.capabilities import Capabilities
from vcell_client.rest import ApiException
from pprint import pprint

# Defining the host is optional and defaults to https://vcell.cam.uchc.edu
# See configuration.py for a list of all supported configuration parameters.
configuration = vcell_client.Configuration(
    host = "https://vcell.cam.uchc.edu"
)


# Enter a context with an instance of the API client
with vcell_client.ApiClient(configuration) as api_client:
    # Create an instance of the API class
    api_instance = vcell_client.ServerApi(api_client)

    try:
        # Get the server's capabilities
        api_response = api_instance.get_capabilities()
        print("The response of ServerApi->get_capabilities:\n")
        pprint(api_response)
    except Exception as e:
        print("Exception when calling ServerApi->get_capabilities: %s\n" % e)
```



### Parameters
This endpoint does not need any parameter.

### Return type

[**Capabilities**](Capabilities.md)

### Authorization

No authorization required

### HTTP request headers

 - **Content-Type**: Not defined
 - **Accept**: application/json, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
**200** | What this server serves. |  -  |
**401** | Problem not-authenticated: a token was sent but is invalid or expired. |  -  |
**426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
**429** | Problem too-many-requests: an anonymous caller (no token, or a login with no linked VCell account) is over its share of this server, per client address: a burst of requests, a rate a second or an hour, or a number of requests at once. The limits are this server&#39;s settings (per server instance; heavier requests cost more). The member &#39;reason&#39; says which: rate, hourly or concurrency. Wait Retry-After seconds and retry, or sign in, which removes these limits. |  * Retry-After - Seconds to wait before retrying. <br>  |
**500** | Problem internal-error: unexpected server error. |  -  |
**503** | Problem service-unavailable: this server&#39;s capacity for anonymous callers is full. Retry after Retry-After seconds, or sign in. |  * Retry-After - Seconds to wait before retrying. <br>  |

[[Back to top]](#) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to Model list]](../README.md#documentation-for-models) [[Back to README]](../README.md)

# **get_version**
> VersionInfo get_version()

Get the server's version and the supported client versions

Returns this server's VCell version, the oldest VCell desktop version this site accepts (minimumClientVersion; null for none), the oldest one it recommends (minimumRecommendedClientVersion; null for none), the current desktop version (currentClientVersion) and where to download it. A VCell desktop below minimumClientVersion must be updated: its other /api/v2 requests are answered 426 (client-too-old). This endpoint is never refused that way. Versions compare by MAJOR.MINOR.PATCH.BUILD. Public: no sign-in is needed and the answer is the same for every caller. A token that is sent but invalid or expired gets 401 (not-authenticated).

### Example

```python
import time
import os
import vcell_client
from vcell_client.models.version_info import VersionInfo
from vcell_client.rest import ApiException
from pprint import pprint

# Defining the host is optional and defaults to https://vcell.cam.uchc.edu
# See configuration.py for a list of all supported configuration parameters.
configuration = vcell_client.Configuration(
    host = "https://vcell.cam.uchc.edu"
)


# Enter a context with an instance of the API client
with vcell_client.ApiClient(configuration) as api_client:
    # Create an instance of the API class
    api_instance = vcell_client.ServerApi(api_client)

    try:
        # Get the server's version and the supported client versions
        api_response = api_instance.get_version()
        print("The response of ServerApi->get_version:\n")
        pprint(api_response)
    except Exception as e:
        print("Exception when calling ServerApi->get_version: %s\n" % e)
```



### Parameters
This endpoint does not need any parameter.

### Return type

[**VersionInfo**](VersionInfo.md)

### Authorization

No authorization required

### HTTP request headers

 - **Content-Type**: Not defined
 - **Accept**: application/json, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
**200** | The server&#39;s version and the supported client versions. |  -  |
**401** | Problem not-authenticated: a token was sent but is invalid or expired. |  -  |
**500** | Problem internal-error: unexpected server error. |  -  |

[[Back to top]](#) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to Model list]](../README.md#documentation-for-models) [[Back to README]](../README.md)

