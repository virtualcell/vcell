# vcell_client.ServerApi

All URIs are relative to *https://vcell.cam.uchc.edu*

Method | HTTP request | Description
------------- | ------------- | -------------
[**get_capabilities**](ServerApi.md#get_capabilities) | **GET** /api/v2/capabilities | Get the server&#39;s capabilities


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
**500** | Problem internal-error: unexpected server error. |  -  |

[[Back to top]](#) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to Model list]](../README.md#documentation-for-models) [[Back to README]](../README.md)

