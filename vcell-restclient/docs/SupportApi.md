# SupportApi

All URIs are relative to *https://vcell.cam.uchc.edu*

| Method | HTTP request | Description |
|------------- | ------------- | -------------|
| [**createErrorReport**](SupportApi.md#createErrorReport) | **POST** /api/v2/support/error-reports | Send an error report to VCell support |
| [**createErrorReportWithHttpInfo**](SupportApi.md#createErrorReportWithHttpInfo) | **POST** /api/v2/support/error-reports | Send an error report to VCell support |



## createErrorReport

> void createErrorReport(orgVcellApiDtoSupportErrorReport)

Send an error report to VCell support

Delivers an error report to VCell support by email, as the VCell desktop sends it when the user agrees to report an error. Public: no sign-in is needed. The user name is the one the client reports; the server does not verify it. The body is at most 4194304 bytes by default and must have a Content-Length. A token that is sent but invalid or expired gets 401 (not-authenticated).

### Example

```java
// Import classes:
import org.vcell.restclient.ApiClient;
import org.vcell.restclient.ApiException;
import org.vcell.restclient.Configuration;
import org.vcell.restclient.models.*;
import org.vcell.restclient.api.SupportApi;

public class Example {
    public static void main(String[] args) {
        ApiClient defaultClient = Configuration.getDefaultApiClient();
        defaultClient.setBasePath("https://vcell.cam.uchc.edu");

        SupportApi apiInstance = new SupportApi(defaultClient);
        org.vcell.api.dto.support.ErrorReport orgVcellApiDtoSupportErrorReport = new org.vcell.api.dto.support.ErrorReport(); // org.vcell.api.dto.support.ErrorReport | 
        try {
            apiInstance.createErrorReport(orgVcellApiDtoSupportErrorReport);
        } catch (ApiException e) {
            System.err.println("Exception when calling SupportApi#createErrorReport");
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
| **orgVcellApiDtoSupportErrorReport** | [**org.vcell.api.dto.support.ErrorReport**](org.vcell.api.dto.support.ErrorReport.md)|  | |

### Return type


null (empty response body)

### Authorization

No authorization required

### HTTP request headers

- **Content-Type**: application/json
- **Accept**: application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
| **202** | The report was handed to the mail server for VCell support. |  -  |
| **400** | Problem validation-failed: the report is empty (errors[] names the body), modelInfo, clientLog or userEvents is given without reportVersion 2 (errors[] names reportVersion), or the body is not a valid report. |  -  |
| **401** | Problem not-authenticated: a token was sent but is invalid or expired. |  -  |
| **411** | Problem about:blank: the request has no Content-Length. |  -  |
| **413** | Problem request-too-large: the body is over the size limit. |  -  |
| **415** | Problem about:blank: the request body is not application/json. |  -  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **429** | Problem too-many-requests: an anonymous caller (no token, or a login with no linked VCell account) is over its share of this server, per client address: a burst of requests, a rate a second or an hour, or a number of requests at once. The limits are this server&#39;s settings (per server instance; heavier requests cost more). The member &#39;reason&#39; says which: rate, hourly or concurrency. Wait Retry-After seconds and retry, or sign in, which removes these limits. |  * Retry-After - Seconds to wait before retrying. <br>  |
| **500** | Problem internal-error: unexpected server error. |  -  |
| **503** | Problem service-unavailable: the mail server could not take the report. Retry after Retry-After seconds. Also when this server&#39;s capacity for anonymous callers is full (sign in, or retry after Retry-After seconds). |  * Retry-After - Seconds to wait before retrying. <br>  |

## createErrorReportWithHttpInfo

> ApiResponse<Void> createErrorReport createErrorReportWithHttpInfo(orgVcellApiDtoSupportErrorReport)

Send an error report to VCell support

Delivers an error report to VCell support by email, as the VCell desktop sends it when the user agrees to report an error. Public: no sign-in is needed. The user name is the one the client reports; the server does not verify it. The body is at most 4194304 bytes by default and must have a Content-Length. A token that is sent but invalid or expired gets 401 (not-authenticated).

### Example

```java
// Import classes:
import org.vcell.restclient.ApiClient;
import org.vcell.restclient.ApiException;
import org.vcell.restclient.ApiResponse;
import org.vcell.restclient.Configuration;
import org.vcell.restclient.models.*;
import org.vcell.restclient.api.SupportApi;

public class Example {
    public static void main(String[] args) {
        ApiClient defaultClient = Configuration.getDefaultApiClient();
        defaultClient.setBasePath("https://vcell.cam.uchc.edu");

        SupportApi apiInstance = new SupportApi(defaultClient);
        org.vcell.api.dto.support.ErrorReport orgVcellApiDtoSupportErrorReport = new org.vcell.api.dto.support.ErrorReport(); // org.vcell.api.dto.support.ErrorReport | 
        try {
            ApiResponse<Void> response = apiInstance.createErrorReportWithHttpInfo(orgVcellApiDtoSupportErrorReport);
            System.out.println("Status code: " + response.getStatusCode());
            System.out.println("Response headers: " + response.getHeaders());
        } catch (ApiException e) {
            System.err.println("Exception when calling SupportApi#createErrorReport");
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
| **orgVcellApiDtoSupportErrorReport** | [**org.vcell.api.dto.support.ErrorReport**](org.vcell.api.dto.support.ErrorReport.md)|  | |

### Return type


ApiResponse<Void>

### Authorization

No authorization required

### HTTP request headers

- **Content-Type**: application/json
- **Accept**: application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
| **202** | The report was handed to the mail server for VCell support. |  -  |
| **400** | Problem validation-failed: the report is empty (errors[] names the body), modelInfo, clientLog or userEvents is given without reportVersion 2 (errors[] names reportVersion), or the body is not a valid report. |  -  |
| **401** | Problem not-authenticated: a token was sent but is invalid or expired. |  -  |
| **411** | Problem about:blank: the request has no Content-Length. |  -  |
| **413** | Problem request-too-large: the body is over the size limit. |  -  |
| **415** | Problem about:blank: the request body is not application/json. |  -  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **429** | Problem too-many-requests: an anonymous caller (no token, or a login with no linked VCell account) is over its share of this server, per client address: a burst of requests, a rate a second or an hour, or a number of requests at once. The limits are this server&#39;s settings (per server instance; heavier requests cost more). The member &#39;reason&#39; says which: rate, hourly or concurrency. Wait Retry-After seconds and retry, or sign in, which removes these limits. |  * Retry-After - Seconds to wait before retrying. <br>  |
| **500** | Problem internal-error: unexpected server error. |  -  |
| **503** | Problem service-unavailable: the mail server could not take the report. Retry after Retry-After seconds. Also when this server&#39;s capacity for anonymous callers is full (sign in, or retry after Retry-After seconds). |  * Retry-After - Seconds to wait before retrying. <br>  |

