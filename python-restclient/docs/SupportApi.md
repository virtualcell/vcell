# vcell_client.SupportApi

All URIs are relative to *https://vcell.cam.uchc.edu*

Method | HTTP request | Description
------------- | ------------- | -------------
[**create_error_report**](SupportApi.md#create_error_report) | **POST** /api/v2/support/error-reports | Send an error report to VCell support


# **create_error_report**
> create_error_report(error_report)

Send an error report to VCell support

Delivers an error report to VCell support by email, as the VCell desktop sends it when the user agrees to report an error. Public: no sign-in is needed. The user name is the one the client reports; the server does not verify it. The body is at most 4194304 bytes by default and must have a Content-Length. A token that is sent but invalid or expired gets 401 (not-authenticated).

### Example

```python
import time
import os
import vcell_client
from vcell_client.models.error_report import ErrorReport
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
    api_instance = vcell_client.SupportApi(api_client)
    error_report = vcell_client.ErrorReport() # ErrorReport | 

    try:
        # Send an error report to VCell support
        api_instance.create_error_report(error_report)
    except Exception as e:
        print("Exception when calling SupportApi->create_error_report: %s\n" % e)
```



### Parameters

Name | Type | Description  | Notes
------------- | ------------- | ------------- | -------------
 **error_report** | [**ErrorReport**](ErrorReport.md)|  | 

### Return type

void (empty response body)

### Authorization

No authorization required

### HTTP request headers

 - **Content-Type**: application/json
 - **Accept**: application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
**202** | The report was handed to the mail server for VCell support. |  -  |
**400** | Problem validation-failed: the report is empty (errors[] names the body), modelInfo, clientLog or userEvents is given without reportVersion 2 (errors[] names reportVersion), or the body is not a valid report. |  -  |
**401** | Problem not-authenticated: a token was sent but is invalid or expired. |  -  |
**411** | Problem about:blank: the request has no Content-Length. |  -  |
**413** | Problem request-too-large: the body is over the size limit. |  -  |
**415** | Problem about:blank: the request body is not application/json. |  -  |
**426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
**429** | Problem too-many-requests: an anonymous caller (no token, or a login with no linked VCell account) is over its share of this server, per client address: a burst of requests, a rate a second or an hour, or a number of requests at once. The limits are this server&#39;s settings (per server instance; heavier requests cost more). The member &#39;reason&#39; says which: rate, hourly or concurrency. Wait Retry-After seconds and retry, or sign in, which removes these limits. |  * Retry-After - Seconds to wait before retrying. <br>  |
**500** | Problem internal-error: unexpected server error. |  -  |
**503** | Problem service-unavailable: the mail server could not take the report. Retry after Retry-After seconds. Also when this server&#39;s capacity for anonymous callers is full (sign in, or retry after Retry-After seconds). |  * Retry-After - Seconds to wait before retrying. <br>  |

[[Back to top]](#) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to Model list]](../README.md#documentation-for-models) [[Back to README]](../README.md)

