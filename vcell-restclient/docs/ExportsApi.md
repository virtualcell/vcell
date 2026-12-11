# ExportsApi

All URIs are relative to *https://vcell.cam.uchc.edu*

| Method | HTTP request | Description |
|------------- | ------------- | -------------|
| [**createAnimatedGifExport**](ExportsApi.md#createAnimatedGifExport) | **POST** /api/v2/data/exports/animated-gif | Export an animated GIF |
| [**createAnimatedGifExportWithHttpInfo**](ExportsApi.md#createAnimatedGifExportWithHttpInfo) | **POST** /api/v2/data/exports/animated-gif | Export an animated GIF |
| [**createCsvExport**](ExportsApi.md#createCsvExport) | **POST** /api/v2/data/exports/csv | Export tables as CSV |
| [**createCsvExportWithHttpInfo**](ExportsApi.md#createCsvExportWithHttpInfo) | **POST** /api/v2/data/exports/csv | Export tables as CSV |
| [**createGifExport**](ExportsApi.md#createGifExport) | **POST** /api/v2/data/exports/gif | Export images as GIF |
| [**createGifExportWithHttpInfo**](ExportsApi.md#createGifExportWithHttpInfo) | **POST** /api/v2/data/exports/gif | Export images as GIF |
| [**createHdf5Export**](ExportsApi.md#createHdf5Export) | **POST** /api/v2/data/exports/hdf5 | Export tables as HDF5 |
| [**createHdf5ExportWithHttpInfo**](ExportsApi.md#createHdf5ExportWithHttpInfo) | **POST** /api/v2/data/exports/hdf5 | Export tables as HDF5 |
| [**createJpegExport**](ExportsApi.md#createJpegExport) | **POST** /api/v2/data/exports/jpeg | Export images as JPEG |
| [**createJpegExportWithHttpInfo**](ExportsApi.md#createJpegExportWithHttpInfo) | **POST** /api/v2/data/exports/jpeg | Export images as JPEG |
| [**createN5Export**](ExportsApi.md#createN5Export) | **POST** /api/v2/data/exports/n5 | Export an N5 dataset |
| [**createN5ExportWithHttpInfo**](ExportsApi.md#createN5ExportWithHttpInfo) | **POST** /api/v2/data/exports/n5 | Export an N5 dataset |
| [**createNrrdExport**](ExportsApi.md#createNrrdExport) | **POST** /api/v2/data/exports/nrrd | Export NRRD volumes |
| [**createNrrdExportWithHttpInfo**](ExportsApi.md#createNrrdExportWithHttpInfo) | **POST** /api/v2/data/exports/nrrd | Export NRRD volumes |
| [**createPlyExport**](ExportsApi.md#createPlyExport) | **POST** /api/v2/data/exports/ply | Export PLY surfaces |
| [**createPlyExportWithHttpInfo**](ExportsApi.md#createPlyExportWithHttpInfo) | **POST** /api/v2/data/exports/ply | Export PLY surfaces |
| [**createQuicktimeExport**](ExportsApi.md#createQuicktimeExport) | **POST** /api/v2/data/exports/quicktime | Export a QuickTime movie |
| [**createQuicktimeExportWithHttpInfo**](ExportsApi.md#createQuicktimeExportWithHttpInfo) | **POST** /api/v2/data/exports/quicktime | Export a QuickTime movie |
| [**createUcdExport**](ExportsApi.md#createUcdExport) | **POST** /api/v2/data/exports/ucd | Export UCD meshes |
| [**createUcdExportWithHttpInfo**](ExportsApi.md#createUcdExportWithHttpInfo) | **POST** /api/v2/data/exports/ucd | Export UCD meshes |
| [**createVtkImageExport**](ExportsApi.md#createVtkImageExport) | **POST** /api/v2/data/exports/vtk-image | Export VTK image data |
| [**createVtkImageExportWithHttpInfo**](ExportsApi.md#createVtkImageExportWithHttpInfo) | **POST** /api/v2/data/exports/vtk-image | Export VTK image data |
| [**createVtkUnstructuredExport**](ExportsApi.md#createVtkUnstructuredExport) | **POST** /api/v2/data/exports/vtk-unstructured | Export VTK unstructured meshes |
| [**createVtkUnstructuredExportWithHttpInfo**](ExportsApi.md#createVtkUnstructuredExportWithHttpInfo) | **POST** /api/v2/data/exports/vtk-unstructured | Export VTK unstructured meshes |
| [**getExport**](ExportsApi.md#getExport) | **GET** /api/v2/data/exports/{exportJobId} | Get an export job |
| [**getExportWithHttpInfo**](ExportsApi.md#getExportWithHttpInfo) | **GET** /api/v2/data/exports/{exportJobId} | Get an export job |
| [**getExportFile**](ExportsApi.md#getExportFile) | **GET** /api/v2/data/exports/{exportJobId}/file/{fileName} | Download an export&#39;s file |
| [**getExportFileWithHttpInfo**](ExportsApi.md#getExportFileWithHttpInfo) | **GET** /api/v2/data/exports/{exportJobId}/file/{fileName} | Download an export&#39;s file |



## createAnimatedGifExport

> org.vcell.api.dto.exports.ExportJob createAnimatedGifExport(orgVcellApiDtoExportsAnimationExportRequest, idempotencyKey)

Export an animated GIF

Animated GIFs, zipped, one per variable over the times (IMGExporter), with a duration and looping. The export runs in the background: the answer is the new job (202), state assembling; follow it with GET /api/v2/data/exports/{exportJobId} (or the export-job events of /api/v2/users/me/events) and, once completed, download its file. Every simulation and job the request names must be readable by the caller, and have results. At most 4 of a user&#39;s exports run at once. Send an Idempotency-Key to make a retry safe: the same key and body within 24 hours answer the same job (200).

### Example

```java
// Import classes:
import org.vcell.restclient.ApiClient;
import org.vcell.restclient.ApiException;
import org.vcell.restclient.Configuration;
import org.vcell.restclient.auth.*;
import org.vcell.restclient.models.*;
import org.vcell.restclient.api.ExportsApi;

public class Example {
    public static void main(String[] args) {
        ApiClient defaultClient = Configuration.getDefaultApiClient();
        defaultClient.setBasePath("https://vcell.cam.uchc.edu");
        
        // Configure OAuth2 access token for authorization: openId
        OAuth openId = (OAuth) defaultClient.getAuthentication("openId");
        openId.setAccessToken("YOUR ACCESS TOKEN");

        ExportsApi apiInstance = new ExportsApi(defaultClient);
        org.vcell.api.dto.exports.AnimationExportRequest orgVcellApiDtoExportsAnimationExportRequest = new org.vcell.api.dto.exports.AnimationExportRequest(); // org.vcell.api.dto.exports.AnimationExportRequest | 
        String idempotencyKey = "idempotencyKey_example"; // String | Optional. 1 to 200 visible ASCII characters, one per user action: a retry with the same key and body within 24 hours answers the same job instead of starting another.
        try {
            org.vcell.api.dto.exports.ExportJob result = apiInstance.createAnimatedGifExport(orgVcellApiDtoExportsAnimationExportRequest, idempotencyKey);
            System.out.println(result);
        } catch (ApiException e) {
            System.err.println("Exception when calling ExportsApi#createAnimatedGifExport");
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
| **orgVcellApiDtoExportsAnimationExportRequest** | [**org.vcell.api.dto.exports.AnimationExportRequest**](org.vcell.api.dto.exports.AnimationExportRequest.md)|  | |
| **idempotencyKey** | **String**| Optional. 1 to 200 visible ASCII characters, one per user action: a retry with the same key and body within 24 hours answers the same job instead of starting another. | [optional] |

### Return type

[**org.vcell.api.dto.exports.ExportJob**](org.vcell.api.dto.exports.ExportJob.md)


### Authorization

[openId](../README.md#openId)

### HTTP request headers

- **Content-Type**: application/json
- **Accept**: application/json, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
| **200** | The job this Idempotency-Key created in the last 24 hours, for the same request. |  * Location - The request&#39;s path, to read it until it is decided. <br>  |
| **202** | Accepted: the new job, state assembling. |  * Location - The request&#39;s path, to read it until it is decided. <br>  |
| **400** | Problem bad-request: the body is not JSON of this shape. Problem validation-failed: a field is missing (code required) or not valid (code invalid-value), such as the Idempotency-Key; a simulation id (code invalid-id); a time index outside the results&#39; times (code out-of-range); a variable that is neither the results&#39; nor one of the request&#39;s functions (code unknown-name); a selection that cannot be exported (code unsupported-selection); a function that is not valid (code expression-rejected and the other function codes); options that do not fit the path (code invalid-options). |  -  |
| **401** | Problem not-authenticated: no valid sign-in. |  -  |
| **403** | Problem account-not-linked: the login has no linked VCell account. |  -  |
| **404** | Problem not-found: a simulation that does not exist or that the caller cannot read, or a job index outside its jobs (the detail names the field); also when this server does not serve exports (the capabilities list data.exports when it does). Problem no-results: a job without results. |  -  |
| **411** | Problem about:blank: the request has no Content-Length (a chunked body); send the body with its length. |  -  |
| **413** | Problem request-too-large: a body over 256 KB, or more selections, simulations, jobs or functions than one export takes (code too-many). |  -  |
| **415** | Problem about:blank: the body is not application/json. |  -  |
| **422** | Problem idempotency-key-reused: the Idempotency-Key was used in the last 24 hours for another request. |  -  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **429** | Problem too-many-requests, reason active-exports: the caller already has 4 exports that have not finished; wait for one. |  * Retry-After - Seconds to wait before retrying. <br>  |
| **500** | Problem internal-error: unexpected server error. |  -  |
| **503** | Problem service-unavailable: the export could not be queued (the job is recorded as failed; retry with a new Idempotency-Key), or storage did not answer in time. |  * Retry-After - Seconds to wait before retrying. <br>  |

## createAnimatedGifExportWithHttpInfo

> ApiResponse<org.vcell.api.dto.exports.ExportJob> createAnimatedGifExport createAnimatedGifExportWithHttpInfo(orgVcellApiDtoExportsAnimationExportRequest, idempotencyKey)

Export an animated GIF

Animated GIFs, zipped, one per variable over the times (IMGExporter), with a duration and looping. The export runs in the background: the answer is the new job (202), state assembling; follow it with GET /api/v2/data/exports/{exportJobId} (or the export-job events of /api/v2/users/me/events) and, once completed, download its file. Every simulation and job the request names must be readable by the caller, and have results. At most 4 of a user&#39;s exports run at once. Send an Idempotency-Key to make a retry safe: the same key and body within 24 hours answer the same job (200).

### Example

```java
// Import classes:
import org.vcell.restclient.ApiClient;
import org.vcell.restclient.ApiException;
import org.vcell.restclient.ApiResponse;
import org.vcell.restclient.Configuration;
import org.vcell.restclient.auth.*;
import org.vcell.restclient.models.*;
import org.vcell.restclient.api.ExportsApi;

public class Example {
    public static void main(String[] args) {
        ApiClient defaultClient = Configuration.getDefaultApiClient();
        defaultClient.setBasePath("https://vcell.cam.uchc.edu");
        
        // Configure OAuth2 access token for authorization: openId
        OAuth openId = (OAuth) defaultClient.getAuthentication("openId");
        openId.setAccessToken("YOUR ACCESS TOKEN");

        ExportsApi apiInstance = new ExportsApi(defaultClient);
        org.vcell.api.dto.exports.AnimationExportRequest orgVcellApiDtoExportsAnimationExportRequest = new org.vcell.api.dto.exports.AnimationExportRequest(); // org.vcell.api.dto.exports.AnimationExportRequest | 
        String idempotencyKey = "idempotencyKey_example"; // String | Optional. 1 to 200 visible ASCII characters, one per user action: a retry with the same key and body within 24 hours answers the same job instead of starting another.
        try {
            ApiResponse<org.vcell.api.dto.exports.ExportJob> response = apiInstance.createAnimatedGifExportWithHttpInfo(orgVcellApiDtoExportsAnimationExportRequest, idempotencyKey);
            System.out.println("Status code: " + response.getStatusCode());
            System.out.println("Response headers: " + response.getHeaders());
            System.out.println("Response body: " + response.getData());
        } catch (ApiException e) {
            System.err.println("Exception when calling ExportsApi#createAnimatedGifExport");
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
| **orgVcellApiDtoExportsAnimationExportRequest** | [**org.vcell.api.dto.exports.AnimationExportRequest**](org.vcell.api.dto.exports.AnimationExportRequest.md)|  | |
| **idempotencyKey** | **String**| Optional. 1 to 200 visible ASCII characters, one per user action: a retry with the same key and body within 24 hours answers the same job instead of starting another. | [optional] |

### Return type

ApiResponse<[**org.vcell.api.dto.exports.ExportJob**](org.vcell.api.dto.exports.ExportJob.md)>


### Authorization

[openId](../README.md#openId)

### HTTP request headers

- **Content-Type**: application/json
- **Accept**: application/json, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
| **200** | The job this Idempotency-Key created in the last 24 hours, for the same request. |  * Location - The request&#39;s path, to read it until it is decided. <br>  |
| **202** | Accepted: the new job, state assembling. |  * Location - The request&#39;s path, to read it until it is decided. <br>  |
| **400** | Problem bad-request: the body is not JSON of this shape. Problem validation-failed: a field is missing (code required) or not valid (code invalid-value), such as the Idempotency-Key; a simulation id (code invalid-id); a time index outside the results&#39; times (code out-of-range); a variable that is neither the results&#39; nor one of the request&#39;s functions (code unknown-name); a selection that cannot be exported (code unsupported-selection); a function that is not valid (code expression-rejected and the other function codes); options that do not fit the path (code invalid-options). |  -  |
| **401** | Problem not-authenticated: no valid sign-in. |  -  |
| **403** | Problem account-not-linked: the login has no linked VCell account. |  -  |
| **404** | Problem not-found: a simulation that does not exist or that the caller cannot read, or a job index outside its jobs (the detail names the field); also when this server does not serve exports (the capabilities list data.exports when it does). Problem no-results: a job without results. |  -  |
| **411** | Problem about:blank: the request has no Content-Length (a chunked body); send the body with its length. |  -  |
| **413** | Problem request-too-large: a body over 256 KB, or more selections, simulations, jobs or functions than one export takes (code too-many). |  -  |
| **415** | Problem about:blank: the body is not application/json. |  -  |
| **422** | Problem idempotency-key-reused: the Idempotency-Key was used in the last 24 hours for another request. |  -  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **429** | Problem too-many-requests, reason active-exports: the caller already has 4 exports that have not finished; wait for one. |  * Retry-After - Seconds to wait before retrying. <br>  |
| **500** | Problem internal-error: unexpected server error. |  -  |
| **503** | Problem service-unavailable: the export could not be queued (the job is recorded as failed; retry with a new Idempotency-Key), or storage did not answer in time. |  * Retry-After - Seconds to wait before retrying. <br>  |


## createCsvExport

> org.vcell.api.dto.exports.ExportJob createCsvExport(orgVcellApiDtoExportsTableExportRequest, idempotencyKey)

Export tables as CSV

CSV tables, zipped (ASCIIExporter): the variables over the times, at the geometry&#39;s selections, slice or full domain, or the particles of a particle run; one table per simulation and job named. Layout required. The export runs in the background: the answer is the new job (202), state assembling; follow it with GET /api/v2/data/exports/{exportJobId} (or the export-job events of /api/v2/users/me/events) and, once completed, download its file. Every simulation and job the request names must be readable by the caller, and have results. At most 4 of a user&#39;s exports run at once. Send an Idempotency-Key to make a retry safe: the same key and body within 24 hours answer the same job (200).

### Example

```java
// Import classes:
import org.vcell.restclient.ApiClient;
import org.vcell.restclient.ApiException;
import org.vcell.restclient.Configuration;
import org.vcell.restclient.auth.*;
import org.vcell.restclient.models.*;
import org.vcell.restclient.api.ExportsApi;

public class Example {
    public static void main(String[] args) {
        ApiClient defaultClient = Configuration.getDefaultApiClient();
        defaultClient.setBasePath("https://vcell.cam.uchc.edu");
        
        // Configure OAuth2 access token for authorization: openId
        OAuth openId = (OAuth) defaultClient.getAuthentication("openId");
        openId.setAccessToken("YOUR ACCESS TOKEN");

        ExportsApi apiInstance = new ExportsApi(defaultClient);
        org.vcell.api.dto.exports.TableExportRequest orgVcellApiDtoExportsTableExportRequest = new org.vcell.api.dto.exports.TableExportRequest(); // org.vcell.api.dto.exports.TableExportRequest | 
        String idempotencyKey = "idempotencyKey_example"; // String | Optional. 1 to 200 visible ASCII characters, one per user action: a retry with the same key and body within 24 hours answers the same job instead of starting another.
        try {
            org.vcell.api.dto.exports.ExportJob result = apiInstance.createCsvExport(orgVcellApiDtoExportsTableExportRequest, idempotencyKey);
            System.out.println(result);
        } catch (ApiException e) {
            System.err.println("Exception when calling ExportsApi#createCsvExport");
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
| **orgVcellApiDtoExportsTableExportRequest** | [**org.vcell.api.dto.exports.TableExportRequest**](org.vcell.api.dto.exports.TableExportRequest.md)|  | |
| **idempotencyKey** | **String**| Optional. 1 to 200 visible ASCII characters, one per user action: a retry with the same key and body within 24 hours answers the same job instead of starting another. | [optional] |

### Return type

[**org.vcell.api.dto.exports.ExportJob**](org.vcell.api.dto.exports.ExportJob.md)


### Authorization

[openId](../README.md#openId)

### HTTP request headers

- **Content-Type**: application/json
- **Accept**: application/json, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
| **200** | The job this Idempotency-Key created in the last 24 hours, for the same request. |  * Location - The request&#39;s path, to read it until it is decided. <br>  |
| **202** | Accepted: the new job, state assembling. |  * Location - The request&#39;s path, to read it until it is decided. <br>  |
| **400** | Problem bad-request: the body is not JSON of this shape. Problem validation-failed: a field is missing (code required) or not valid (code invalid-value), such as the Idempotency-Key; a simulation id (code invalid-id); a time index outside the results&#39; times (code out-of-range); a variable that is neither the results&#39; nor one of the request&#39;s functions (code unknown-name); a selection that cannot be exported (code unsupported-selection); a function that is not valid (code expression-rejected and the other function codes); options that do not fit the path (code invalid-options). |  -  |
| **401** | Problem not-authenticated: no valid sign-in. |  -  |
| **403** | Problem account-not-linked: the login has no linked VCell account. |  -  |
| **404** | Problem not-found: a simulation that does not exist or that the caller cannot read, or a job index outside its jobs (the detail names the field); also when this server does not serve exports (the capabilities list data.exports when it does). Problem no-results: a job without results. |  -  |
| **411** | Problem about:blank: the request has no Content-Length (a chunked body); send the body with its length. |  -  |
| **413** | Problem request-too-large: a body over 256 KB, or more selections, simulations, jobs or functions than one export takes (code too-many). |  -  |
| **415** | Problem about:blank: the body is not application/json. |  -  |
| **422** | Problem idempotency-key-reused: the Idempotency-Key was used in the last 24 hours for another request. |  -  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **429** | Problem too-many-requests, reason active-exports: the caller already has 4 exports that have not finished; wait for one. |  * Retry-After - Seconds to wait before retrying. <br>  |
| **500** | Problem internal-error: unexpected server error. |  -  |
| **503** | Problem service-unavailable: the export could not be queued (the job is recorded as failed; retry with a new Idempotency-Key), or storage did not answer in time. |  * Retry-After - Seconds to wait before retrying. <br>  |

## createCsvExportWithHttpInfo

> ApiResponse<org.vcell.api.dto.exports.ExportJob> createCsvExport createCsvExportWithHttpInfo(orgVcellApiDtoExportsTableExportRequest, idempotencyKey)

Export tables as CSV

CSV tables, zipped (ASCIIExporter): the variables over the times, at the geometry&#39;s selections, slice or full domain, or the particles of a particle run; one table per simulation and job named. Layout required. The export runs in the background: the answer is the new job (202), state assembling; follow it with GET /api/v2/data/exports/{exportJobId} (or the export-job events of /api/v2/users/me/events) and, once completed, download its file. Every simulation and job the request names must be readable by the caller, and have results. At most 4 of a user&#39;s exports run at once. Send an Idempotency-Key to make a retry safe: the same key and body within 24 hours answer the same job (200).

### Example

```java
// Import classes:
import org.vcell.restclient.ApiClient;
import org.vcell.restclient.ApiException;
import org.vcell.restclient.ApiResponse;
import org.vcell.restclient.Configuration;
import org.vcell.restclient.auth.*;
import org.vcell.restclient.models.*;
import org.vcell.restclient.api.ExportsApi;

public class Example {
    public static void main(String[] args) {
        ApiClient defaultClient = Configuration.getDefaultApiClient();
        defaultClient.setBasePath("https://vcell.cam.uchc.edu");
        
        // Configure OAuth2 access token for authorization: openId
        OAuth openId = (OAuth) defaultClient.getAuthentication("openId");
        openId.setAccessToken("YOUR ACCESS TOKEN");

        ExportsApi apiInstance = new ExportsApi(defaultClient);
        org.vcell.api.dto.exports.TableExportRequest orgVcellApiDtoExportsTableExportRequest = new org.vcell.api.dto.exports.TableExportRequest(); // org.vcell.api.dto.exports.TableExportRequest | 
        String idempotencyKey = "idempotencyKey_example"; // String | Optional. 1 to 200 visible ASCII characters, one per user action: a retry with the same key and body within 24 hours answers the same job instead of starting another.
        try {
            ApiResponse<org.vcell.api.dto.exports.ExportJob> response = apiInstance.createCsvExportWithHttpInfo(orgVcellApiDtoExportsTableExportRequest, idempotencyKey);
            System.out.println("Status code: " + response.getStatusCode());
            System.out.println("Response headers: " + response.getHeaders());
            System.out.println("Response body: " + response.getData());
        } catch (ApiException e) {
            System.err.println("Exception when calling ExportsApi#createCsvExport");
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
| **orgVcellApiDtoExportsTableExportRequest** | [**org.vcell.api.dto.exports.TableExportRequest**](org.vcell.api.dto.exports.TableExportRequest.md)|  | |
| **idempotencyKey** | **String**| Optional. 1 to 200 visible ASCII characters, one per user action: a retry with the same key and body within 24 hours answers the same job instead of starting another. | [optional] |

### Return type

ApiResponse<[**org.vcell.api.dto.exports.ExportJob**](org.vcell.api.dto.exports.ExportJob.md)>


### Authorization

[openId](../README.md#openId)

### HTTP request headers

- **Content-Type**: application/json
- **Accept**: application/json, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
| **200** | The job this Idempotency-Key created in the last 24 hours, for the same request. |  * Location - The request&#39;s path, to read it until it is decided. <br>  |
| **202** | Accepted: the new job, state assembling. |  * Location - The request&#39;s path, to read it until it is decided. <br>  |
| **400** | Problem bad-request: the body is not JSON of this shape. Problem validation-failed: a field is missing (code required) or not valid (code invalid-value), such as the Idempotency-Key; a simulation id (code invalid-id); a time index outside the results&#39; times (code out-of-range); a variable that is neither the results&#39; nor one of the request&#39;s functions (code unknown-name); a selection that cannot be exported (code unsupported-selection); a function that is not valid (code expression-rejected and the other function codes); options that do not fit the path (code invalid-options). |  -  |
| **401** | Problem not-authenticated: no valid sign-in. |  -  |
| **403** | Problem account-not-linked: the login has no linked VCell account. |  -  |
| **404** | Problem not-found: a simulation that does not exist or that the caller cannot read, or a job index outside its jobs (the detail names the field); also when this server does not serve exports (the capabilities list data.exports when it does). Problem no-results: a job without results. |  -  |
| **411** | Problem about:blank: the request has no Content-Length (a chunked body); send the body with its length. |  -  |
| **413** | Problem request-too-large: a body over 256 KB, or more selections, simulations, jobs or functions than one export takes (code too-many). |  -  |
| **415** | Problem about:blank: the body is not application/json. |  -  |
| **422** | Problem idempotency-key-reused: the Idempotency-Key was used in the last 24 hours for another request. |  -  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **429** | Problem too-many-requests, reason active-exports: the caller already has 4 exports that have not finished; wait for one. |  * Retry-After - Seconds to wait before retrying. <br>  |
| **500** | Problem internal-error: unexpected server error. |  -  |
| **503** | Problem service-unavailable: the export could not be queued (the job is recorded as failed; retry with a new Idempotency-Key), or storage did not answer in time. |  * Retry-After - Seconds to wait before retrying. <br>  |


## createGifExport

> org.vcell.api.dto.exports.ExportJob createGifExport(orgVcellApiDtoExportsImageExportRequest, idempotencyKey)

Export images as GIF

GIF images, zipped, one per variable and time, of one job (IMGExporter), at a slice or the full domain, rendered as the request&#39;s displays say. No quality. The export runs in the background: the answer is the new job (202), state assembling; follow it with GET /api/v2/data/exports/{exportJobId} (or the export-job events of /api/v2/users/me/events) and, once completed, download its file. Every simulation and job the request names must be readable by the caller, and have results. At most 4 of a user&#39;s exports run at once. Send an Idempotency-Key to make a retry safe: the same key and body within 24 hours answer the same job (200).

### Example

```java
// Import classes:
import org.vcell.restclient.ApiClient;
import org.vcell.restclient.ApiException;
import org.vcell.restclient.Configuration;
import org.vcell.restclient.auth.*;
import org.vcell.restclient.models.*;
import org.vcell.restclient.api.ExportsApi;

public class Example {
    public static void main(String[] args) {
        ApiClient defaultClient = Configuration.getDefaultApiClient();
        defaultClient.setBasePath("https://vcell.cam.uchc.edu");
        
        // Configure OAuth2 access token for authorization: openId
        OAuth openId = (OAuth) defaultClient.getAuthentication("openId");
        openId.setAccessToken("YOUR ACCESS TOKEN");

        ExportsApi apiInstance = new ExportsApi(defaultClient);
        org.vcell.api.dto.exports.ImageExportRequest orgVcellApiDtoExportsImageExportRequest = new org.vcell.api.dto.exports.ImageExportRequest(); // org.vcell.api.dto.exports.ImageExportRequest | 
        String idempotencyKey = "idempotencyKey_example"; // String | Optional. 1 to 200 visible ASCII characters, one per user action: a retry with the same key and body within 24 hours answers the same job instead of starting another.
        try {
            org.vcell.api.dto.exports.ExportJob result = apiInstance.createGifExport(orgVcellApiDtoExportsImageExportRequest, idempotencyKey);
            System.out.println(result);
        } catch (ApiException e) {
            System.err.println("Exception when calling ExportsApi#createGifExport");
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
| **orgVcellApiDtoExportsImageExportRequest** | [**org.vcell.api.dto.exports.ImageExportRequest**](org.vcell.api.dto.exports.ImageExportRequest.md)|  | |
| **idempotencyKey** | **String**| Optional. 1 to 200 visible ASCII characters, one per user action: a retry with the same key and body within 24 hours answers the same job instead of starting another. | [optional] |

### Return type

[**org.vcell.api.dto.exports.ExportJob**](org.vcell.api.dto.exports.ExportJob.md)


### Authorization

[openId](../README.md#openId)

### HTTP request headers

- **Content-Type**: application/json
- **Accept**: application/json, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
| **200** | The job this Idempotency-Key created in the last 24 hours, for the same request. |  * Location - The request&#39;s path, to read it until it is decided. <br>  |
| **202** | Accepted: the new job, state assembling. |  * Location - The request&#39;s path, to read it until it is decided. <br>  |
| **400** | Problem bad-request: the body is not JSON of this shape. Problem validation-failed: a field is missing (code required) or not valid (code invalid-value), such as the Idempotency-Key; a simulation id (code invalid-id); a time index outside the results&#39; times (code out-of-range); a variable that is neither the results&#39; nor one of the request&#39;s functions (code unknown-name); a selection that cannot be exported (code unsupported-selection); a function that is not valid (code expression-rejected and the other function codes); options that do not fit the path (code invalid-options). |  -  |
| **401** | Problem not-authenticated: no valid sign-in. |  -  |
| **403** | Problem account-not-linked: the login has no linked VCell account. |  -  |
| **404** | Problem not-found: a simulation that does not exist or that the caller cannot read, or a job index outside its jobs (the detail names the field); also when this server does not serve exports (the capabilities list data.exports when it does). Problem no-results: a job without results. |  -  |
| **411** | Problem about:blank: the request has no Content-Length (a chunked body); send the body with its length. |  -  |
| **413** | Problem request-too-large: a body over 256 KB, or more selections, simulations, jobs or functions than one export takes (code too-many). |  -  |
| **415** | Problem about:blank: the body is not application/json. |  -  |
| **422** | Problem idempotency-key-reused: the Idempotency-Key was used in the last 24 hours for another request. |  -  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **429** | Problem too-many-requests, reason active-exports: the caller already has 4 exports that have not finished; wait for one. |  * Retry-After - Seconds to wait before retrying. <br>  |
| **500** | Problem internal-error: unexpected server error. |  -  |
| **503** | Problem service-unavailable: the export could not be queued (the job is recorded as failed; retry with a new Idempotency-Key), or storage did not answer in time. |  * Retry-After - Seconds to wait before retrying. <br>  |

## createGifExportWithHttpInfo

> ApiResponse<org.vcell.api.dto.exports.ExportJob> createGifExport createGifExportWithHttpInfo(orgVcellApiDtoExportsImageExportRequest, idempotencyKey)

Export images as GIF

GIF images, zipped, one per variable and time, of one job (IMGExporter), at a slice or the full domain, rendered as the request&#39;s displays say. No quality. The export runs in the background: the answer is the new job (202), state assembling; follow it with GET /api/v2/data/exports/{exportJobId} (or the export-job events of /api/v2/users/me/events) and, once completed, download its file. Every simulation and job the request names must be readable by the caller, and have results. At most 4 of a user&#39;s exports run at once. Send an Idempotency-Key to make a retry safe: the same key and body within 24 hours answer the same job (200).

### Example

```java
// Import classes:
import org.vcell.restclient.ApiClient;
import org.vcell.restclient.ApiException;
import org.vcell.restclient.ApiResponse;
import org.vcell.restclient.Configuration;
import org.vcell.restclient.auth.*;
import org.vcell.restclient.models.*;
import org.vcell.restclient.api.ExportsApi;

public class Example {
    public static void main(String[] args) {
        ApiClient defaultClient = Configuration.getDefaultApiClient();
        defaultClient.setBasePath("https://vcell.cam.uchc.edu");
        
        // Configure OAuth2 access token for authorization: openId
        OAuth openId = (OAuth) defaultClient.getAuthentication("openId");
        openId.setAccessToken("YOUR ACCESS TOKEN");

        ExportsApi apiInstance = new ExportsApi(defaultClient);
        org.vcell.api.dto.exports.ImageExportRequest orgVcellApiDtoExportsImageExportRequest = new org.vcell.api.dto.exports.ImageExportRequest(); // org.vcell.api.dto.exports.ImageExportRequest | 
        String idempotencyKey = "idempotencyKey_example"; // String | Optional. 1 to 200 visible ASCII characters, one per user action: a retry with the same key and body within 24 hours answers the same job instead of starting another.
        try {
            ApiResponse<org.vcell.api.dto.exports.ExportJob> response = apiInstance.createGifExportWithHttpInfo(orgVcellApiDtoExportsImageExportRequest, idempotencyKey);
            System.out.println("Status code: " + response.getStatusCode());
            System.out.println("Response headers: " + response.getHeaders());
            System.out.println("Response body: " + response.getData());
        } catch (ApiException e) {
            System.err.println("Exception when calling ExportsApi#createGifExport");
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
| **orgVcellApiDtoExportsImageExportRequest** | [**org.vcell.api.dto.exports.ImageExportRequest**](org.vcell.api.dto.exports.ImageExportRequest.md)|  | |
| **idempotencyKey** | **String**| Optional. 1 to 200 visible ASCII characters, one per user action: a retry with the same key and body within 24 hours answers the same job instead of starting another. | [optional] |

### Return type

ApiResponse<[**org.vcell.api.dto.exports.ExportJob**](org.vcell.api.dto.exports.ExportJob.md)>


### Authorization

[openId](../README.md#openId)

### HTTP request headers

- **Content-Type**: application/json
- **Accept**: application/json, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
| **200** | The job this Idempotency-Key created in the last 24 hours, for the same request. |  * Location - The request&#39;s path, to read it until it is decided. <br>  |
| **202** | Accepted: the new job, state assembling. |  * Location - The request&#39;s path, to read it until it is decided. <br>  |
| **400** | Problem bad-request: the body is not JSON of this shape. Problem validation-failed: a field is missing (code required) or not valid (code invalid-value), such as the Idempotency-Key; a simulation id (code invalid-id); a time index outside the results&#39; times (code out-of-range); a variable that is neither the results&#39; nor one of the request&#39;s functions (code unknown-name); a selection that cannot be exported (code unsupported-selection); a function that is not valid (code expression-rejected and the other function codes); options that do not fit the path (code invalid-options). |  -  |
| **401** | Problem not-authenticated: no valid sign-in. |  -  |
| **403** | Problem account-not-linked: the login has no linked VCell account. |  -  |
| **404** | Problem not-found: a simulation that does not exist or that the caller cannot read, or a job index outside its jobs (the detail names the field); also when this server does not serve exports (the capabilities list data.exports when it does). Problem no-results: a job without results. |  -  |
| **411** | Problem about:blank: the request has no Content-Length (a chunked body); send the body with its length. |  -  |
| **413** | Problem request-too-large: a body over 256 KB, or more selections, simulations, jobs or functions than one export takes (code too-many). |  -  |
| **415** | Problem about:blank: the body is not application/json. |  -  |
| **422** | Problem idempotency-key-reused: the Idempotency-Key was used in the last 24 hours for another request. |  -  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **429** | Problem too-many-requests, reason active-exports: the caller already has 4 exports that have not finished; wait for one. |  * Retry-After - Seconds to wait before retrying. <br>  |
| **500** | Problem internal-error: unexpected server error. |  -  |
| **503** | Problem service-unavailable: the export could not be queued (the job is recorded as failed; retry with a new Idempotency-Key), or storage did not answer in time. |  * Retry-After - Seconds to wait before retrying. <br>  |


## createHdf5Export

> org.vcell.api.dto.exports.ExportJob createHdf5Export(orgVcellApiDtoExportsTableExportRequest, idempotencyKey)

Export tables as HDF5

An HDF5 file (ASCIIExporter with HDF5 output): as csv, without a layout. The export runs in the background: the answer is the new job (202), state assembling; follow it with GET /api/v2/data/exports/{exportJobId} (or the export-job events of /api/v2/users/me/events) and, once completed, download its file. Every simulation and job the request names must be readable by the caller, and have results. At most 4 of a user&#39;s exports run at once. Send an Idempotency-Key to make a retry safe: the same key and body within 24 hours answer the same job (200).

### Example

```java
// Import classes:
import org.vcell.restclient.ApiClient;
import org.vcell.restclient.ApiException;
import org.vcell.restclient.Configuration;
import org.vcell.restclient.auth.*;
import org.vcell.restclient.models.*;
import org.vcell.restclient.api.ExportsApi;

public class Example {
    public static void main(String[] args) {
        ApiClient defaultClient = Configuration.getDefaultApiClient();
        defaultClient.setBasePath("https://vcell.cam.uchc.edu");
        
        // Configure OAuth2 access token for authorization: openId
        OAuth openId = (OAuth) defaultClient.getAuthentication("openId");
        openId.setAccessToken("YOUR ACCESS TOKEN");

        ExportsApi apiInstance = new ExportsApi(defaultClient);
        org.vcell.api.dto.exports.TableExportRequest orgVcellApiDtoExportsTableExportRequest = new org.vcell.api.dto.exports.TableExportRequest(); // org.vcell.api.dto.exports.TableExportRequest | 
        String idempotencyKey = "idempotencyKey_example"; // String | Optional. 1 to 200 visible ASCII characters, one per user action: a retry with the same key and body within 24 hours answers the same job instead of starting another.
        try {
            org.vcell.api.dto.exports.ExportJob result = apiInstance.createHdf5Export(orgVcellApiDtoExportsTableExportRequest, idempotencyKey);
            System.out.println(result);
        } catch (ApiException e) {
            System.err.println("Exception when calling ExportsApi#createHdf5Export");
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
| **orgVcellApiDtoExportsTableExportRequest** | [**org.vcell.api.dto.exports.TableExportRequest**](org.vcell.api.dto.exports.TableExportRequest.md)|  | |
| **idempotencyKey** | **String**| Optional. 1 to 200 visible ASCII characters, one per user action: a retry with the same key and body within 24 hours answers the same job instead of starting another. | [optional] |

### Return type

[**org.vcell.api.dto.exports.ExportJob**](org.vcell.api.dto.exports.ExportJob.md)


### Authorization

[openId](../README.md#openId)

### HTTP request headers

- **Content-Type**: application/json
- **Accept**: application/json, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
| **200** | The job this Idempotency-Key created in the last 24 hours, for the same request. |  * Location - The request&#39;s path, to read it until it is decided. <br>  |
| **202** | Accepted: the new job, state assembling. |  * Location - The request&#39;s path, to read it until it is decided. <br>  |
| **400** | Problem bad-request: the body is not JSON of this shape. Problem validation-failed: a field is missing (code required) or not valid (code invalid-value), such as the Idempotency-Key; a simulation id (code invalid-id); a time index outside the results&#39; times (code out-of-range); a variable that is neither the results&#39; nor one of the request&#39;s functions (code unknown-name); a selection that cannot be exported (code unsupported-selection); a function that is not valid (code expression-rejected and the other function codes); options that do not fit the path (code invalid-options). |  -  |
| **401** | Problem not-authenticated: no valid sign-in. |  -  |
| **403** | Problem account-not-linked: the login has no linked VCell account. |  -  |
| **404** | Problem not-found: a simulation that does not exist or that the caller cannot read, or a job index outside its jobs (the detail names the field); also when this server does not serve exports (the capabilities list data.exports when it does). Problem no-results: a job without results. |  -  |
| **411** | Problem about:blank: the request has no Content-Length (a chunked body); send the body with its length. |  -  |
| **413** | Problem request-too-large: a body over 256 KB, or more selections, simulations, jobs or functions than one export takes (code too-many). |  -  |
| **415** | Problem about:blank: the body is not application/json. |  -  |
| **422** | Problem idempotency-key-reused: the Idempotency-Key was used in the last 24 hours for another request. |  -  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **429** | Problem too-many-requests, reason active-exports: the caller already has 4 exports that have not finished; wait for one. |  * Retry-After - Seconds to wait before retrying. <br>  |
| **500** | Problem internal-error: unexpected server error. |  -  |
| **503** | Problem service-unavailable: the export could not be queued (the job is recorded as failed; retry with a new Idempotency-Key), or storage did not answer in time. |  * Retry-After - Seconds to wait before retrying. <br>  |

## createHdf5ExportWithHttpInfo

> ApiResponse<org.vcell.api.dto.exports.ExportJob> createHdf5Export createHdf5ExportWithHttpInfo(orgVcellApiDtoExportsTableExportRequest, idempotencyKey)

Export tables as HDF5

An HDF5 file (ASCIIExporter with HDF5 output): as csv, without a layout. The export runs in the background: the answer is the new job (202), state assembling; follow it with GET /api/v2/data/exports/{exportJobId} (or the export-job events of /api/v2/users/me/events) and, once completed, download its file. Every simulation and job the request names must be readable by the caller, and have results. At most 4 of a user&#39;s exports run at once. Send an Idempotency-Key to make a retry safe: the same key and body within 24 hours answer the same job (200).

### Example

```java
// Import classes:
import org.vcell.restclient.ApiClient;
import org.vcell.restclient.ApiException;
import org.vcell.restclient.ApiResponse;
import org.vcell.restclient.Configuration;
import org.vcell.restclient.auth.*;
import org.vcell.restclient.models.*;
import org.vcell.restclient.api.ExportsApi;

public class Example {
    public static void main(String[] args) {
        ApiClient defaultClient = Configuration.getDefaultApiClient();
        defaultClient.setBasePath("https://vcell.cam.uchc.edu");
        
        // Configure OAuth2 access token for authorization: openId
        OAuth openId = (OAuth) defaultClient.getAuthentication("openId");
        openId.setAccessToken("YOUR ACCESS TOKEN");

        ExportsApi apiInstance = new ExportsApi(defaultClient);
        org.vcell.api.dto.exports.TableExportRequest orgVcellApiDtoExportsTableExportRequest = new org.vcell.api.dto.exports.TableExportRequest(); // org.vcell.api.dto.exports.TableExportRequest | 
        String idempotencyKey = "idempotencyKey_example"; // String | Optional. 1 to 200 visible ASCII characters, one per user action: a retry with the same key and body within 24 hours answers the same job instead of starting another.
        try {
            ApiResponse<org.vcell.api.dto.exports.ExportJob> response = apiInstance.createHdf5ExportWithHttpInfo(orgVcellApiDtoExportsTableExportRequest, idempotencyKey);
            System.out.println("Status code: " + response.getStatusCode());
            System.out.println("Response headers: " + response.getHeaders());
            System.out.println("Response body: " + response.getData());
        } catch (ApiException e) {
            System.err.println("Exception when calling ExportsApi#createHdf5Export");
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
| **orgVcellApiDtoExportsTableExportRequest** | [**org.vcell.api.dto.exports.TableExportRequest**](org.vcell.api.dto.exports.TableExportRequest.md)|  | |
| **idempotencyKey** | **String**| Optional. 1 to 200 visible ASCII characters, one per user action: a retry with the same key and body within 24 hours answers the same job instead of starting another. | [optional] |

### Return type

ApiResponse<[**org.vcell.api.dto.exports.ExportJob**](org.vcell.api.dto.exports.ExportJob.md)>


### Authorization

[openId](../README.md#openId)

### HTTP request headers

- **Content-Type**: application/json
- **Accept**: application/json, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
| **200** | The job this Idempotency-Key created in the last 24 hours, for the same request. |  * Location - The request&#39;s path, to read it until it is decided. <br>  |
| **202** | Accepted: the new job, state assembling. |  * Location - The request&#39;s path, to read it until it is decided. <br>  |
| **400** | Problem bad-request: the body is not JSON of this shape. Problem validation-failed: a field is missing (code required) or not valid (code invalid-value), such as the Idempotency-Key; a simulation id (code invalid-id); a time index outside the results&#39; times (code out-of-range); a variable that is neither the results&#39; nor one of the request&#39;s functions (code unknown-name); a selection that cannot be exported (code unsupported-selection); a function that is not valid (code expression-rejected and the other function codes); options that do not fit the path (code invalid-options). |  -  |
| **401** | Problem not-authenticated: no valid sign-in. |  -  |
| **403** | Problem account-not-linked: the login has no linked VCell account. |  -  |
| **404** | Problem not-found: a simulation that does not exist or that the caller cannot read, or a job index outside its jobs (the detail names the field); also when this server does not serve exports (the capabilities list data.exports when it does). Problem no-results: a job without results. |  -  |
| **411** | Problem about:blank: the request has no Content-Length (a chunked body); send the body with its length. |  -  |
| **413** | Problem request-too-large: a body over 256 KB, or more selections, simulations, jobs or functions than one export takes (code too-many). |  -  |
| **415** | Problem about:blank: the body is not application/json. |  -  |
| **422** | Problem idempotency-key-reused: the Idempotency-Key was used in the last 24 hours for another request. |  -  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **429** | Problem too-many-requests, reason active-exports: the caller already has 4 exports that have not finished; wait for one. |  * Retry-After - Seconds to wait before retrying. <br>  |
| **500** | Problem internal-error: unexpected server error. |  -  |
| **503** | Problem service-unavailable: the export could not be queued (the job is recorded as failed; retry with a new Idempotency-Key), or storage did not answer in time. |  * Retry-After - Seconds to wait before retrying. <br>  |


## createJpegExport

> org.vcell.api.dto.exports.ExportJob createJpegExport(orgVcellApiDtoExportsImageExportRequest, idempotencyKey)

Export images as JPEG

JPEG images, zipped, as gif, with a quality. The export runs in the background: the answer is the new job (202), state assembling; follow it with GET /api/v2/data/exports/{exportJobId} (or the export-job events of /api/v2/users/me/events) and, once completed, download its file. Every simulation and job the request names must be readable by the caller, and have results. At most 4 of a user&#39;s exports run at once. Send an Idempotency-Key to make a retry safe: the same key and body within 24 hours answer the same job (200).

### Example

```java
// Import classes:
import org.vcell.restclient.ApiClient;
import org.vcell.restclient.ApiException;
import org.vcell.restclient.Configuration;
import org.vcell.restclient.auth.*;
import org.vcell.restclient.models.*;
import org.vcell.restclient.api.ExportsApi;

public class Example {
    public static void main(String[] args) {
        ApiClient defaultClient = Configuration.getDefaultApiClient();
        defaultClient.setBasePath("https://vcell.cam.uchc.edu");
        
        // Configure OAuth2 access token for authorization: openId
        OAuth openId = (OAuth) defaultClient.getAuthentication("openId");
        openId.setAccessToken("YOUR ACCESS TOKEN");

        ExportsApi apiInstance = new ExportsApi(defaultClient);
        org.vcell.api.dto.exports.ImageExportRequest orgVcellApiDtoExportsImageExportRequest = new org.vcell.api.dto.exports.ImageExportRequest(); // org.vcell.api.dto.exports.ImageExportRequest | 
        String idempotencyKey = "idempotencyKey_example"; // String | Optional. 1 to 200 visible ASCII characters, one per user action: a retry with the same key and body within 24 hours answers the same job instead of starting another.
        try {
            org.vcell.api.dto.exports.ExportJob result = apiInstance.createJpegExport(orgVcellApiDtoExportsImageExportRequest, idempotencyKey);
            System.out.println(result);
        } catch (ApiException e) {
            System.err.println("Exception when calling ExportsApi#createJpegExport");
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
| **orgVcellApiDtoExportsImageExportRequest** | [**org.vcell.api.dto.exports.ImageExportRequest**](org.vcell.api.dto.exports.ImageExportRequest.md)|  | |
| **idempotencyKey** | **String**| Optional. 1 to 200 visible ASCII characters, one per user action: a retry with the same key and body within 24 hours answers the same job instead of starting another. | [optional] |

### Return type

[**org.vcell.api.dto.exports.ExportJob**](org.vcell.api.dto.exports.ExportJob.md)


### Authorization

[openId](../README.md#openId)

### HTTP request headers

- **Content-Type**: application/json
- **Accept**: application/json, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
| **200** | The job this Idempotency-Key created in the last 24 hours, for the same request. |  * Location - The request&#39;s path, to read it until it is decided. <br>  |
| **202** | Accepted: the new job, state assembling. |  * Location - The request&#39;s path, to read it until it is decided. <br>  |
| **400** | Problem bad-request: the body is not JSON of this shape. Problem validation-failed: a field is missing (code required) or not valid (code invalid-value), such as the Idempotency-Key; a simulation id (code invalid-id); a time index outside the results&#39; times (code out-of-range); a variable that is neither the results&#39; nor one of the request&#39;s functions (code unknown-name); a selection that cannot be exported (code unsupported-selection); a function that is not valid (code expression-rejected and the other function codes); options that do not fit the path (code invalid-options). |  -  |
| **401** | Problem not-authenticated: no valid sign-in. |  -  |
| **403** | Problem account-not-linked: the login has no linked VCell account. |  -  |
| **404** | Problem not-found: a simulation that does not exist or that the caller cannot read, or a job index outside its jobs (the detail names the field); also when this server does not serve exports (the capabilities list data.exports when it does). Problem no-results: a job without results. |  -  |
| **411** | Problem about:blank: the request has no Content-Length (a chunked body); send the body with its length. |  -  |
| **413** | Problem request-too-large: a body over 256 KB, or more selections, simulations, jobs or functions than one export takes (code too-many). |  -  |
| **415** | Problem about:blank: the body is not application/json. |  -  |
| **422** | Problem idempotency-key-reused: the Idempotency-Key was used in the last 24 hours for another request. |  -  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **429** | Problem too-many-requests, reason active-exports: the caller already has 4 exports that have not finished; wait for one. |  * Retry-After - Seconds to wait before retrying. <br>  |
| **500** | Problem internal-error: unexpected server error. |  -  |
| **503** | Problem service-unavailable: the export could not be queued (the job is recorded as failed; retry with a new Idempotency-Key), or storage did not answer in time. |  * Retry-After - Seconds to wait before retrying. <br>  |

## createJpegExportWithHttpInfo

> ApiResponse<org.vcell.api.dto.exports.ExportJob> createJpegExport createJpegExportWithHttpInfo(orgVcellApiDtoExportsImageExportRequest, idempotencyKey)

Export images as JPEG

JPEG images, zipped, as gif, with a quality. The export runs in the background: the answer is the new job (202), state assembling; follow it with GET /api/v2/data/exports/{exportJobId} (or the export-job events of /api/v2/users/me/events) and, once completed, download its file. Every simulation and job the request names must be readable by the caller, and have results. At most 4 of a user&#39;s exports run at once. Send an Idempotency-Key to make a retry safe: the same key and body within 24 hours answer the same job (200).

### Example

```java
// Import classes:
import org.vcell.restclient.ApiClient;
import org.vcell.restclient.ApiException;
import org.vcell.restclient.ApiResponse;
import org.vcell.restclient.Configuration;
import org.vcell.restclient.auth.*;
import org.vcell.restclient.models.*;
import org.vcell.restclient.api.ExportsApi;

public class Example {
    public static void main(String[] args) {
        ApiClient defaultClient = Configuration.getDefaultApiClient();
        defaultClient.setBasePath("https://vcell.cam.uchc.edu");
        
        // Configure OAuth2 access token for authorization: openId
        OAuth openId = (OAuth) defaultClient.getAuthentication("openId");
        openId.setAccessToken("YOUR ACCESS TOKEN");

        ExportsApi apiInstance = new ExportsApi(defaultClient);
        org.vcell.api.dto.exports.ImageExportRequest orgVcellApiDtoExportsImageExportRequest = new org.vcell.api.dto.exports.ImageExportRequest(); // org.vcell.api.dto.exports.ImageExportRequest | 
        String idempotencyKey = "idempotencyKey_example"; // String | Optional. 1 to 200 visible ASCII characters, one per user action: a retry with the same key and body within 24 hours answers the same job instead of starting another.
        try {
            ApiResponse<org.vcell.api.dto.exports.ExportJob> response = apiInstance.createJpegExportWithHttpInfo(orgVcellApiDtoExportsImageExportRequest, idempotencyKey);
            System.out.println("Status code: " + response.getStatusCode());
            System.out.println("Response headers: " + response.getHeaders());
            System.out.println("Response body: " + response.getData());
        } catch (ApiException e) {
            System.err.println("Exception when calling ExportsApi#createJpegExport");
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
| **orgVcellApiDtoExportsImageExportRequest** | [**org.vcell.api.dto.exports.ImageExportRequest**](org.vcell.api.dto.exports.ImageExportRequest.md)|  | |
| **idempotencyKey** | **String**| Optional. 1 to 200 visible ASCII characters, one per user action: a retry with the same key and body within 24 hours answers the same job instead of starting another. | [optional] |

### Return type

ApiResponse<[**org.vcell.api.dto.exports.ExportJob**](org.vcell.api.dto.exports.ExportJob.md)>


### Authorization

[openId](../README.md#openId)

### HTTP request headers

- **Content-Type**: application/json
- **Accept**: application/json, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
| **200** | The job this Idempotency-Key created in the last 24 hours, for the same request. |  * Location - The request&#39;s path, to read it until it is decided. <br>  |
| **202** | Accepted: the new job, state assembling. |  * Location - The request&#39;s path, to read it until it is decided. <br>  |
| **400** | Problem bad-request: the body is not JSON of this shape. Problem validation-failed: a field is missing (code required) or not valid (code invalid-value), such as the Idempotency-Key; a simulation id (code invalid-id); a time index outside the results&#39; times (code out-of-range); a variable that is neither the results&#39; nor one of the request&#39;s functions (code unknown-name); a selection that cannot be exported (code unsupported-selection); a function that is not valid (code expression-rejected and the other function codes); options that do not fit the path (code invalid-options). |  -  |
| **401** | Problem not-authenticated: no valid sign-in. |  -  |
| **403** | Problem account-not-linked: the login has no linked VCell account. |  -  |
| **404** | Problem not-found: a simulation that does not exist or that the caller cannot read, or a job index outside its jobs (the detail names the field); also when this server does not serve exports (the capabilities list data.exports when it does). Problem no-results: a job without results. |  -  |
| **411** | Problem about:blank: the request has no Content-Length (a chunked body); send the body with its length. |  -  |
| **413** | Problem request-too-large: a body over 256 KB, or more selections, simulations, jobs or functions than one export takes (code too-many). |  -  |
| **415** | Problem about:blank: the body is not application/json. |  -  |
| **422** | Problem idempotency-key-reused: the Idempotency-Key was used in the last 24 hours for another request. |  -  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **429** | Problem too-many-requests, reason active-exports: the caller already has 4 exports that have not finished; wait for one. |  * Retry-After - Seconds to wait before retrying. <br>  |
| **500** | Problem internal-error: unexpected server error. |  -  |
| **503** | Problem service-unavailable: the export could not be queued (the job is recorded as failed; retry with a new Idempotency-Key), or storage did not answer in time. |  * Retry-After - Seconds to wait before retrying. <br>  |


## createN5Export

> org.vcell.api.dto.exports.ExportJob createN5Export(orgVcellApiDtoExportsN5DatasetExportRequest, idempotencyKey)

Export an N5 dataset

An N5 dataset of one job (N5Exporter), with a compression, a dataset name and the sub-volume names. It is read in place at the job&#39;s n5 location, never downloaded. The export runs in the background: the answer is the new job (202), state assembling; follow it with GET /api/v2/data/exports/{exportJobId} (or the export-job events of /api/v2/users/me/events) and, once completed, download its file. Every simulation and job the request names must be readable by the caller, and have results. At most 4 of a user&#39;s exports run at once. Send an Idempotency-Key to make a retry safe: the same key and body within 24 hours answer the same job (200).

### Example

```java
// Import classes:
import org.vcell.restclient.ApiClient;
import org.vcell.restclient.ApiException;
import org.vcell.restclient.Configuration;
import org.vcell.restclient.auth.*;
import org.vcell.restclient.models.*;
import org.vcell.restclient.api.ExportsApi;

public class Example {
    public static void main(String[] args) {
        ApiClient defaultClient = Configuration.getDefaultApiClient();
        defaultClient.setBasePath("https://vcell.cam.uchc.edu");
        
        // Configure OAuth2 access token for authorization: openId
        OAuth openId = (OAuth) defaultClient.getAuthentication("openId");
        openId.setAccessToken("YOUR ACCESS TOKEN");

        ExportsApi apiInstance = new ExportsApi(defaultClient);
        org.vcell.api.dto.exports.N5DatasetExportRequest orgVcellApiDtoExportsN5DatasetExportRequest = new org.vcell.api.dto.exports.N5DatasetExportRequest(); // org.vcell.api.dto.exports.N5DatasetExportRequest | 
        String idempotencyKey = "idempotencyKey_example"; // String | Optional. 1 to 200 visible ASCII characters, one per user action: a retry with the same key and body within 24 hours answers the same job instead of starting another.
        try {
            org.vcell.api.dto.exports.ExportJob result = apiInstance.createN5Export(orgVcellApiDtoExportsN5DatasetExportRequest, idempotencyKey);
            System.out.println(result);
        } catch (ApiException e) {
            System.err.println("Exception when calling ExportsApi#createN5Export");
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
| **orgVcellApiDtoExportsN5DatasetExportRequest** | [**org.vcell.api.dto.exports.N5DatasetExportRequest**](org.vcell.api.dto.exports.N5DatasetExportRequest.md)|  | |
| **idempotencyKey** | **String**| Optional. 1 to 200 visible ASCII characters, one per user action: a retry with the same key and body within 24 hours answers the same job instead of starting another. | [optional] |

### Return type

[**org.vcell.api.dto.exports.ExportJob**](org.vcell.api.dto.exports.ExportJob.md)


### Authorization

[openId](../README.md#openId)

### HTTP request headers

- **Content-Type**: application/json
- **Accept**: application/json, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
| **200** | The job this Idempotency-Key created in the last 24 hours, for the same request. |  * Location - The request&#39;s path, to read it until it is decided. <br>  |
| **202** | Accepted: the new job, state assembling. |  * Location - The request&#39;s path, to read it until it is decided. <br>  |
| **400** | Problem bad-request: the body is not JSON of this shape. Problem validation-failed: a field is missing (code required) or not valid (code invalid-value), such as the Idempotency-Key; a simulation id (code invalid-id); a time index outside the results&#39; times (code out-of-range); a variable that is neither the results&#39; nor one of the request&#39;s functions (code unknown-name); a selection that cannot be exported (code unsupported-selection); a function that is not valid (code expression-rejected and the other function codes); options that do not fit the path (code invalid-options). |  -  |
| **401** | Problem not-authenticated: no valid sign-in. |  -  |
| **403** | Problem account-not-linked: the login has no linked VCell account. |  -  |
| **404** | Problem not-found: a simulation that does not exist or that the caller cannot read, or a job index outside its jobs (the detail names the field); also when this server does not serve exports (the capabilities list data.exports when it does). Problem no-results: a job without results. |  -  |
| **411** | Problem about:blank: the request has no Content-Length (a chunked body); send the body with its length. |  -  |
| **413** | Problem request-too-large: a body over 256 KB, or more selections, simulations, jobs or functions than one export takes (code too-many). |  -  |
| **415** | Problem about:blank: the body is not application/json. |  -  |
| **422** | Problem idempotency-key-reused: the Idempotency-Key was used in the last 24 hours for another request. |  -  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **429** | Problem too-many-requests, reason active-exports: the caller already has 4 exports that have not finished; wait for one. |  * Retry-After - Seconds to wait before retrying. <br>  |
| **500** | Problem internal-error: unexpected server error. |  -  |
| **503** | Problem service-unavailable: the export could not be queued (the job is recorded as failed; retry with a new Idempotency-Key), or storage did not answer in time. |  * Retry-After - Seconds to wait before retrying. <br>  |

## createN5ExportWithHttpInfo

> ApiResponse<org.vcell.api.dto.exports.ExportJob> createN5Export createN5ExportWithHttpInfo(orgVcellApiDtoExportsN5DatasetExportRequest, idempotencyKey)

Export an N5 dataset

An N5 dataset of one job (N5Exporter), with a compression, a dataset name and the sub-volume names. It is read in place at the job&#39;s n5 location, never downloaded. The export runs in the background: the answer is the new job (202), state assembling; follow it with GET /api/v2/data/exports/{exportJobId} (or the export-job events of /api/v2/users/me/events) and, once completed, download its file. Every simulation and job the request names must be readable by the caller, and have results. At most 4 of a user&#39;s exports run at once. Send an Idempotency-Key to make a retry safe: the same key and body within 24 hours answer the same job (200).

### Example

```java
// Import classes:
import org.vcell.restclient.ApiClient;
import org.vcell.restclient.ApiException;
import org.vcell.restclient.ApiResponse;
import org.vcell.restclient.Configuration;
import org.vcell.restclient.auth.*;
import org.vcell.restclient.models.*;
import org.vcell.restclient.api.ExportsApi;

public class Example {
    public static void main(String[] args) {
        ApiClient defaultClient = Configuration.getDefaultApiClient();
        defaultClient.setBasePath("https://vcell.cam.uchc.edu");
        
        // Configure OAuth2 access token for authorization: openId
        OAuth openId = (OAuth) defaultClient.getAuthentication("openId");
        openId.setAccessToken("YOUR ACCESS TOKEN");

        ExportsApi apiInstance = new ExportsApi(defaultClient);
        org.vcell.api.dto.exports.N5DatasetExportRequest orgVcellApiDtoExportsN5DatasetExportRequest = new org.vcell.api.dto.exports.N5DatasetExportRequest(); // org.vcell.api.dto.exports.N5DatasetExportRequest | 
        String idempotencyKey = "idempotencyKey_example"; // String | Optional. 1 to 200 visible ASCII characters, one per user action: a retry with the same key and body within 24 hours answers the same job instead of starting another.
        try {
            ApiResponse<org.vcell.api.dto.exports.ExportJob> response = apiInstance.createN5ExportWithHttpInfo(orgVcellApiDtoExportsN5DatasetExportRequest, idempotencyKey);
            System.out.println("Status code: " + response.getStatusCode());
            System.out.println("Response headers: " + response.getHeaders());
            System.out.println("Response body: " + response.getData());
        } catch (ApiException e) {
            System.err.println("Exception when calling ExportsApi#createN5Export");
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
| **orgVcellApiDtoExportsN5DatasetExportRequest** | [**org.vcell.api.dto.exports.N5DatasetExportRequest**](org.vcell.api.dto.exports.N5DatasetExportRequest.md)|  | |
| **idempotencyKey** | **String**| Optional. 1 to 200 visible ASCII characters, one per user action: a retry with the same key and body within 24 hours answers the same job instead of starting another. | [optional] |

### Return type

ApiResponse<[**org.vcell.api.dto.exports.ExportJob**](org.vcell.api.dto.exports.ExportJob.md)>


### Authorization

[openId](../README.md#openId)

### HTTP request headers

- **Content-Type**: application/json
- **Accept**: application/json, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
| **200** | The job this Idempotency-Key created in the last 24 hours, for the same request. |  * Location - The request&#39;s path, to read it until it is decided. <br>  |
| **202** | Accepted: the new job, state assembling. |  * Location - The request&#39;s path, to read it until it is decided. <br>  |
| **400** | Problem bad-request: the body is not JSON of this shape. Problem validation-failed: a field is missing (code required) or not valid (code invalid-value), such as the Idempotency-Key; a simulation id (code invalid-id); a time index outside the results&#39; times (code out-of-range); a variable that is neither the results&#39; nor one of the request&#39;s functions (code unknown-name); a selection that cannot be exported (code unsupported-selection); a function that is not valid (code expression-rejected and the other function codes); options that do not fit the path (code invalid-options). |  -  |
| **401** | Problem not-authenticated: no valid sign-in. |  -  |
| **403** | Problem account-not-linked: the login has no linked VCell account. |  -  |
| **404** | Problem not-found: a simulation that does not exist or that the caller cannot read, or a job index outside its jobs (the detail names the field); also when this server does not serve exports (the capabilities list data.exports when it does). Problem no-results: a job without results. |  -  |
| **411** | Problem about:blank: the request has no Content-Length (a chunked body); send the body with its length. |  -  |
| **413** | Problem request-too-large: a body over 256 KB, or more selections, simulations, jobs or functions than one export takes (code too-many). |  -  |
| **415** | Problem about:blank: the body is not application/json. |  -  |
| **422** | Problem idempotency-key-reused: the Idempotency-Key was used in the last 24 hours for another request. |  -  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **429** | Problem too-many-requests, reason active-exports: the caller already has 4 exports that have not finished; wait for one. |  * Retry-After - Seconds to wait before retrying. <br>  |
| **500** | Problem internal-error: unexpected server error. |  -  |
| **503** | Problem service-unavailable: the export could not be queued (the job is recorded as failed; retry with a new Idempotency-Key), or storage did not answer in time. |  * Retry-After - Seconds to wait before retrying. <br>  |


## createNrrdExport

> org.vcell.api.dto.exports.ExportJob createNrrdExport(orgVcellApiDtoExportsVolumeExportRequest, idempotencyKey)

Export NRRD volumes

NRRD volumes, zipped (RasterExporter), with a geometry (slice or full with an axis), a layout and a separate header or not. The export runs in the background: the answer is the new job (202), state assembling; follow it with GET /api/v2/data/exports/{exportJobId} (or the export-job events of /api/v2/users/me/events) and, once completed, download its file. Every simulation and job the request names must be readable by the caller, and have results. At most 4 of a user&#39;s exports run at once. Send an Idempotency-Key to make a retry safe: the same key and body within 24 hours answer the same job (200).

### Example

```java
// Import classes:
import org.vcell.restclient.ApiClient;
import org.vcell.restclient.ApiException;
import org.vcell.restclient.Configuration;
import org.vcell.restclient.auth.*;
import org.vcell.restclient.models.*;
import org.vcell.restclient.api.ExportsApi;

public class Example {
    public static void main(String[] args) {
        ApiClient defaultClient = Configuration.getDefaultApiClient();
        defaultClient.setBasePath("https://vcell.cam.uchc.edu");
        
        // Configure OAuth2 access token for authorization: openId
        OAuth openId = (OAuth) defaultClient.getAuthentication("openId");
        openId.setAccessToken("YOUR ACCESS TOKEN");

        ExportsApi apiInstance = new ExportsApi(defaultClient);
        org.vcell.api.dto.exports.VolumeExportRequest orgVcellApiDtoExportsVolumeExportRequest = new org.vcell.api.dto.exports.VolumeExportRequest(); // org.vcell.api.dto.exports.VolumeExportRequest | 
        String idempotencyKey = "idempotencyKey_example"; // String | Optional. 1 to 200 visible ASCII characters, one per user action: a retry with the same key and body within 24 hours answers the same job instead of starting another.
        try {
            org.vcell.api.dto.exports.ExportJob result = apiInstance.createNrrdExport(orgVcellApiDtoExportsVolumeExportRequest, idempotencyKey);
            System.out.println(result);
        } catch (ApiException e) {
            System.err.println("Exception when calling ExportsApi#createNrrdExport");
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
| **orgVcellApiDtoExportsVolumeExportRequest** | [**org.vcell.api.dto.exports.VolumeExportRequest**](org.vcell.api.dto.exports.VolumeExportRequest.md)|  | |
| **idempotencyKey** | **String**| Optional. 1 to 200 visible ASCII characters, one per user action: a retry with the same key and body within 24 hours answers the same job instead of starting another. | [optional] |

### Return type

[**org.vcell.api.dto.exports.ExportJob**](org.vcell.api.dto.exports.ExportJob.md)


### Authorization

[openId](../README.md#openId)

### HTTP request headers

- **Content-Type**: application/json
- **Accept**: application/json, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
| **200** | The job this Idempotency-Key created in the last 24 hours, for the same request. |  * Location - The request&#39;s path, to read it until it is decided. <br>  |
| **202** | Accepted: the new job, state assembling. |  * Location - The request&#39;s path, to read it until it is decided. <br>  |
| **400** | Problem bad-request: the body is not JSON of this shape. Problem validation-failed: a field is missing (code required) or not valid (code invalid-value), such as the Idempotency-Key; a simulation id (code invalid-id); a time index outside the results&#39; times (code out-of-range); a variable that is neither the results&#39; nor one of the request&#39;s functions (code unknown-name); a selection that cannot be exported (code unsupported-selection); a function that is not valid (code expression-rejected and the other function codes); options that do not fit the path (code invalid-options). |  -  |
| **401** | Problem not-authenticated: no valid sign-in. |  -  |
| **403** | Problem account-not-linked: the login has no linked VCell account. |  -  |
| **404** | Problem not-found: a simulation that does not exist or that the caller cannot read, or a job index outside its jobs (the detail names the field); also when this server does not serve exports (the capabilities list data.exports when it does). Problem no-results: a job without results. |  -  |
| **411** | Problem about:blank: the request has no Content-Length (a chunked body); send the body with its length. |  -  |
| **413** | Problem request-too-large: a body over 256 KB, or more selections, simulations, jobs or functions than one export takes (code too-many). |  -  |
| **415** | Problem about:blank: the body is not application/json. |  -  |
| **422** | Problem idempotency-key-reused: the Idempotency-Key was used in the last 24 hours for another request. |  -  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **429** | Problem too-many-requests, reason active-exports: the caller already has 4 exports that have not finished; wait for one. |  * Retry-After - Seconds to wait before retrying. <br>  |
| **500** | Problem internal-error: unexpected server error. |  -  |
| **503** | Problem service-unavailable: the export could not be queued (the job is recorded as failed; retry with a new Idempotency-Key), or storage did not answer in time. |  * Retry-After - Seconds to wait before retrying. <br>  |

## createNrrdExportWithHttpInfo

> ApiResponse<org.vcell.api.dto.exports.ExportJob> createNrrdExport createNrrdExportWithHttpInfo(orgVcellApiDtoExportsVolumeExportRequest, idempotencyKey)

Export NRRD volumes

NRRD volumes, zipped (RasterExporter), with a geometry (slice or full with an axis), a layout and a separate header or not. The export runs in the background: the answer is the new job (202), state assembling; follow it with GET /api/v2/data/exports/{exportJobId} (or the export-job events of /api/v2/users/me/events) and, once completed, download its file. Every simulation and job the request names must be readable by the caller, and have results. At most 4 of a user&#39;s exports run at once. Send an Idempotency-Key to make a retry safe: the same key and body within 24 hours answer the same job (200).

### Example

```java
// Import classes:
import org.vcell.restclient.ApiClient;
import org.vcell.restclient.ApiException;
import org.vcell.restclient.ApiResponse;
import org.vcell.restclient.Configuration;
import org.vcell.restclient.auth.*;
import org.vcell.restclient.models.*;
import org.vcell.restclient.api.ExportsApi;

public class Example {
    public static void main(String[] args) {
        ApiClient defaultClient = Configuration.getDefaultApiClient();
        defaultClient.setBasePath("https://vcell.cam.uchc.edu");
        
        // Configure OAuth2 access token for authorization: openId
        OAuth openId = (OAuth) defaultClient.getAuthentication("openId");
        openId.setAccessToken("YOUR ACCESS TOKEN");

        ExportsApi apiInstance = new ExportsApi(defaultClient);
        org.vcell.api.dto.exports.VolumeExportRequest orgVcellApiDtoExportsVolumeExportRequest = new org.vcell.api.dto.exports.VolumeExportRequest(); // org.vcell.api.dto.exports.VolumeExportRequest | 
        String idempotencyKey = "idempotencyKey_example"; // String | Optional. 1 to 200 visible ASCII characters, one per user action: a retry with the same key and body within 24 hours answers the same job instead of starting another.
        try {
            ApiResponse<org.vcell.api.dto.exports.ExportJob> response = apiInstance.createNrrdExportWithHttpInfo(orgVcellApiDtoExportsVolumeExportRequest, idempotencyKey);
            System.out.println("Status code: " + response.getStatusCode());
            System.out.println("Response headers: " + response.getHeaders());
            System.out.println("Response body: " + response.getData());
        } catch (ApiException e) {
            System.err.println("Exception when calling ExportsApi#createNrrdExport");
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
| **orgVcellApiDtoExportsVolumeExportRequest** | [**org.vcell.api.dto.exports.VolumeExportRequest**](org.vcell.api.dto.exports.VolumeExportRequest.md)|  | |
| **idempotencyKey** | **String**| Optional. 1 to 200 visible ASCII characters, one per user action: a retry with the same key and body within 24 hours answers the same job instead of starting another. | [optional] |

### Return type

ApiResponse<[**org.vcell.api.dto.exports.ExportJob**](org.vcell.api.dto.exports.ExportJob.md)>


### Authorization

[openId](../README.md#openId)

### HTTP request headers

- **Content-Type**: application/json
- **Accept**: application/json, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
| **200** | The job this Idempotency-Key created in the last 24 hours, for the same request. |  * Location - The request&#39;s path, to read it until it is decided. <br>  |
| **202** | Accepted: the new job, state assembling. |  * Location - The request&#39;s path, to read it until it is decided. <br>  |
| **400** | Problem bad-request: the body is not JSON of this shape. Problem validation-failed: a field is missing (code required) or not valid (code invalid-value), such as the Idempotency-Key; a simulation id (code invalid-id); a time index outside the results&#39; times (code out-of-range); a variable that is neither the results&#39; nor one of the request&#39;s functions (code unknown-name); a selection that cannot be exported (code unsupported-selection); a function that is not valid (code expression-rejected and the other function codes); options that do not fit the path (code invalid-options). |  -  |
| **401** | Problem not-authenticated: no valid sign-in. |  -  |
| **403** | Problem account-not-linked: the login has no linked VCell account. |  -  |
| **404** | Problem not-found: a simulation that does not exist or that the caller cannot read, or a job index outside its jobs (the detail names the field); also when this server does not serve exports (the capabilities list data.exports when it does). Problem no-results: a job without results. |  -  |
| **411** | Problem about:blank: the request has no Content-Length (a chunked body); send the body with its length. |  -  |
| **413** | Problem request-too-large: a body over 256 KB, or more selections, simulations, jobs or functions than one export takes (code too-many). |  -  |
| **415** | Problem about:blank: the body is not application/json. |  -  |
| **422** | Problem idempotency-key-reused: the Idempotency-Key was used in the last 24 hours for another request. |  -  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **429** | Problem too-many-requests, reason active-exports: the caller already has 4 exports that have not finished; wait for one. |  * Retry-After - Seconds to wait before retrying. <br>  |
| **500** | Problem internal-error: unexpected server error. |  -  |
| **503** | Problem service-unavailable: the export could not be queued (the job is recorded as failed; retry with a new Idempotency-Key), or storage did not answer in time. |  * Retry-After - Seconds to wait before retrying. <br>  |


## createPlyExport

> org.vcell.api.dto.exports.ExportJob createPlyExport(orgVcellApiDtoExportsVolumeExportRequest, idempotencyKey)

Export PLY surfaces

PLY surfaces with textures, zipped (RasterExporter), of one job, with one display per variable. The export runs in the background: the answer is the new job (202), state assembling; follow it with GET /api/v2/data/exports/{exportJobId} (or the export-job events of /api/v2/users/me/events) and, once completed, download its file. Every simulation and job the request names must be readable by the caller, and have results. At most 4 of a user&#39;s exports run at once. Send an Idempotency-Key to make a retry safe: the same key and body within 24 hours answer the same job (200).

### Example

```java
// Import classes:
import org.vcell.restclient.ApiClient;
import org.vcell.restclient.ApiException;
import org.vcell.restclient.Configuration;
import org.vcell.restclient.auth.*;
import org.vcell.restclient.models.*;
import org.vcell.restclient.api.ExportsApi;

public class Example {
    public static void main(String[] args) {
        ApiClient defaultClient = Configuration.getDefaultApiClient();
        defaultClient.setBasePath("https://vcell.cam.uchc.edu");
        
        // Configure OAuth2 access token for authorization: openId
        OAuth openId = (OAuth) defaultClient.getAuthentication("openId");
        openId.setAccessToken("YOUR ACCESS TOKEN");

        ExportsApi apiInstance = new ExportsApi(defaultClient);
        org.vcell.api.dto.exports.VolumeExportRequest orgVcellApiDtoExportsVolumeExportRequest = new org.vcell.api.dto.exports.VolumeExportRequest(); // org.vcell.api.dto.exports.VolumeExportRequest | 
        String idempotencyKey = "idempotencyKey_example"; // String | Optional. 1 to 200 visible ASCII characters, one per user action: a retry with the same key and body within 24 hours answers the same job instead of starting another.
        try {
            org.vcell.api.dto.exports.ExportJob result = apiInstance.createPlyExport(orgVcellApiDtoExportsVolumeExportRequest, idempotencyKey);
            System.out.println(result);
        } catch (ApiException e) {
            System.err.println("Exception when calling ExportsApi#createPlyExport");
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
| **orgVcellApiDtoExportsVolumeExportRequest** | [**org.vcell.api.dto.exports.VolumeExportRequest**](org.vcell.api.dto.exports.VolumeExportRequest.md)|  | |
| **idempotencyKey** | **String**| Optional. 1 to 200 visible ASCII characters, one per user action: a retry with the same key and body within 24 hours answers the same job instead of starting another. | [optional] |

### Return type

[**org.vcell.api.dto.exports.ExportJob**](org.vcell.api.dto.exports.ExportJob.md)


### Authorization

[openId](../README.md#openId)

### HTTP request headers

- **Content-Type**: application/json
- **Accept**: application/json, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
| **200** | The job this Idempotency-Key created in the last 24 hours, for the same request. |  * Location - The request&#39;s path, to read it until it is decided. <br>  |
| **202** | Accepted: the new job, state assembling. |  * Location - The request&#39;s path, to read it until it is decided. <br>  |
| **400** | Problem bad-request: the body is not JSON of this shape. Problem validation-failed: a field is missing (code required) or not valid (code invalid-value), such as the Idempotency-Key; a simulation id (code invalid-id); a time index outside the results&#39; times (code out-of-range); a variable that is neither the results&#39; nor one of the request&#39;s functions (code unknown-name); a selection that cannot be exported (code unsupported-selection); a function that is not valid (code expression-rejected and the other function codes); options that do not fit the path (code invalid-options). |  -  |
| **401** | Problem not-authenticated: no valid sign-in. |  -  |
| **403** | Problem account-not-linked: the login has no linked VCell account. |  -  |
| **404** | Problem not-found: a simulation that does not exist or that the caller cannot read, or a job index outside its jobs (the detail names the field); also when this server does not serve exports (the capabilities list data.exports when it does). Problem no-results: a job without results. |  -  |
| **411** | Problem about:blank: the request has no Content-Length (a chunked body); send the body with its length. |  -  |
| **413** | Problem request-too-large: a body over 256 KB, or more selections, simulations, jobs or functions than one export takes (code too-many). |  -  |
| **415** | Problem about:blank: the body is not application/json. |  -  |
| **422** | Problem idempotency-key-reused: the Idempotency-Key was used in the last 24 hours for another request. |  -  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **429** | Problem too-many-requests, reason active-exports: the caller already has 4 exports that have not finished; wait for one. |  * Retry-After - Seconds to wait before retrying. <br>  |
| **500** | Problem internal-error: unexpected server error. |  -  |
| **503** | Problem service-unavailable: the export could not be queued (the job is recorded as failed; retry with a new Idempotency-Key), or storage did not answer in time. |  * Retry-After - Seconds to wait before retrying. <br>  |

## createPlyExportWithHttpInfo

> ApiResponse<org.vcell.api.dto.exports.ExportJob> createPlyExport createPlyExportWithHttpInfo(orgVcellApiDtoExportsVolumeExportRequest, idempotencyKey)

Export PLY surfaces

PLY surfaces with textures, zipped (RasterExporter), of one job, with one display per variable. The export runs in the background: the answer is the new job (202), state assembling; follow it with GET /api/v2/data/exports/{exportJobId} (or the export-job events of /api/v2/users/me/events) and, once completed, download its file. Every simulation and job the request names must be readable by the caller, and have results. At most 4 of a user&#39;s exports run at once. Send an Idempotency-Key to make a retry safe: the same key and body within 24 hours answer the same job (200).

### Example

```java
// Import classes:
import org.vcell.restclient.ApiClient;
import org.vcell.restclient.ApiException;
import org.vcell.restclient.ApiResponse;
import org.vcell.restclient.Configuration;
import org.vcell.restclient.auth.*;
import org.vcell.restclient.models.*;
import org.vcell.restclient.api.ExportsApi;

public class Example {
    public static void main(String[] args) {
        ApiClient defaultClient = Configuration.getDefaultApiClient();
        defaultClient.setBasePath("https://vcell.cam.uchc.edu");
        
        // Configure OAuth2 access token for authorization: openId
        OAuth openId = (OAuth) defaultClient.getAuthentication("openId");
        openId.setAccessToken("YOUR ACCESS TOKEN");

        ExportsApi apiInstance = new ExportsApi(defaultClient);
        org.vcell.api.dto.exports.VolumeExportRequest orgVcellApiDtoExportsVolumeExportRequest = new org.vcell.api.dto.exports.VolumeExportRequest(); // org.vcell.api.dto.exports.VolumeExportRequest | 
        String idempotencyKey = "idempotencyKey_example"; // String | Optional. 1 to 200 visible ASCII characters, one per user action: a retry with the same key and body within 24 hours answers the same job instead of starting another.
        try {
            ApiResponse<org.vcell.api.dto.exports.ExportJob> response = apiInstance.createPlyExportWithHttpInfo(orgVcellApiDtoExportsVolumeExportRequest, idempotencyKey);
            System.out.println("Status code: " + response.getStatusCode());
            System.out.println("Response headers: " + response.getHeaders());
            System.out.println("Response body: " + response.getData());
        } catch (ApiException e) {
            System.err.println("Exception when calling ExportsApi#createPlyExport");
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
| **orgVcellApiDtoExportsVolumeExportRequest** | [**org.vcell.api.dto.exports.VolumeExportRequest**](org.vcell.api.dto.exports.VolumeExportRequest.md)|  | |
| **idempotencyKey** | **String**| Optional. 1 to 200 visible ASCII characters, one per user action: a retry with the same key and body within 24 hours answers the same job instead of starting another. | [optional] |

### Return type

ApiResponse<[**org.vcell.api.dto.exports.ExportJob**](org.vcell.api.dto.exports.ExportJob.md)>


### Authorization

[openId](../README.md#openId)

### HTTP request headers

- **Content-Type**: application/json
- **Accept**: application/json, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
| **200** | The job this Idempotency-Key created in the last 24 hours, for the same request. |  * Location - The request&#39;s path, to read it until it is decided. <br>  |
| **202** | Accepted: the new job, state assembling. |  * Location - The request&#39;s path, to read it until it is decided. <br>  |
| **400** | Problem bad-request: the body is not JSON of this shape. Problem validation-failed: a field is missing (code required) or not valid (code invalid-value), such as the Idempotency-Key; a simulation id (code invalid-id); a time index outside the results&#39; times (code out-of-range); a variable that is neither the results&#39; nor one of the request&#39;s functions (code unknown-name); a selection that cannot be exported (code unsupported-selection); a function that is not valid (code expression-rejected and the other function codes); options that do not fit the path (code invalid-options). |  -  |
| **401** | Problem not-authenticated: no valid sign-in. |  -  |
| **403** | Problem account-not-linked: the login has no linked VCell account. |  -  |
| **404** | Problem not-found: a simulation that does not exist or that the caller cannot read, or a job index outside its jobs (the detail names the field); also when this server does not serve exports (the capabilities list data.exports when it does). Problem no-results: a job without results. |  -  |
| **411** | Problem about:blank: the request has no Content-Length (a chunked body); send the body with its length. |  -  |
| **413** | Problem request-too-large: a body over 256 KB, or more selections, simulations, jobs or functions than one export takes (code too-many). |  -  |
| **415** | Problem about:blank: the body is not application/json. |  -  |
| **422** | Problem idempotency-key-reused: the Idempotency-Key was used in the last 24 hours for another request. |  -  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **429** | Problem too-many-requests, reason active-exports: the caller already has 4 exports that have not finished; wait for one. |  * Retry-After - Seconds to wait before retrying. <br>  |
| **500** | Problem internal-error: unexpected server error. |  -  |
| **503** | Problem service-unavailable: the export could not be queued (the job is recorded as failed; retry with a new Idempotency-Key), or storage did not answer in time. |  * Retry-After - Seconds to wait before retrying. <br>  |


## createQuicktimeExport

> org.vcell.api.dto.exports.ExportJob createQuicktimeExport(orgVcellApiDtoExportsAnimationExportRequest, idempotencyKey)

Export a QuickTime movie

QuickTime movies (IMGExporter), with a duration, a quality and QTVR. The export runs in the background: the answer is the new job (202), state assembling; follow it with GET /api/v2/data/exports/{exportJobId} (or the export-job events of /api/v2/users/me/events) and, once completed, download its file. Every simulation and job the request names must be readable by the caller, and have results. At most 4 of a user&#39;s exports run at once. Send an Idempotency-Key to make a retry safe: the same key and body within 24 hours answer the same job (200).

### Example

```java
// Import classes:
import org.vcell.restclient.ApiClient;
import org.vcell.restclient.ApiException;
import org.vcell.restclient.Configuration;
import org.vcell.restclient.auth.*;
import org.vcell.restclient.models.*;
import org.vcell.restclient.api.ExportsApi;

public class Example {
    public static void main(String[] args) {
        ApiClient defaultClient = Configuration.getDefaultApiClient();
        defaultClient.setBasePath("https://vcell.cam.uchc.edu");
        
        // Configure OAuth2 access token for authorization: openId
        OAuth openId = (OAuth) defaultClient.getAuthentication("openId");
        openId.setAccessToken("YOUR ACCESS TOKEN");

        ExportsApi apiInstance = new ExportsApi(defaultClient);
        org.vcell.api.dto.exports.AnimationExportRequest orgVcellApiDtoExportsAnimationExportRequest = new org.vcell.api.dto.exports.AnimationExportRequest(); // org.vcell.api.dto.exports.AnimationExportRequest | 
        String idempotencyKey = "idempotencyKey_example"; // String | Optional. 1 to 200 visible ASCII characters, one per user action: a retry with the same key and body within 24 hours answers the same job instead of starting another.
        try {
            org.vcell.api.dto.exports.ExportJob result = apiInstance.createQuicktimeExport(orgVcellApiDtoExportsAnimationExportRequest, idempotencyKey);
            System.out.println(result);
        } catch (ApiException e) {
            System.err.println("Exception when calling ExportsApi#createQuicktimeExport");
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
| **orgVcellApiDtoExportsAnimationExportRequest** | [**org.vcell.api.dto.exports.AnimationExportRequest**](org.vcell.api.dto.exports.AnimationExportRequest.md)|  | |
| **idempotencyKey** | **String**| Optional. 1 to 200 visible ASCII characters, one per user action: a retry with the same key and body within 24 hours answers the same job instead of starting another. | [optional] |

### Return type

[**org.vcell.api.dto.exports.ExportJob**](org.vcell.api.dto.exports.ExportJob.md)


### Authorization

[openId](../README.md#openId)

### HTTP request headers

- **Content-Type**: application/json
- **Accept**: application/json, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
| **200** | The job this Idempotency-Key created in the last 24 hours, for the same request. |  * Location - The request&#39;s path, to read it until it is decided. <br>  |
| **202** | Accepted: the new job, state assembling. |  * Location - The request&#39;s path, to read it until it is decided. <br>  |
| **400** | Problem bad-request: the body is not JSON of this shape. Problem validation-failed: a field is missing (code required) or not valid (code invalid-value), such as the Idempotency-Key; a simulation id (code invalid-id); a time index outside the results&#39; times (code out-of-range); a variable that is neither the results&#39; nor one of the request&#39;s functions (code unknown-name); a selection that cannot be exported (code unsupported-selection); a function that is not valid (code expression-rejected and the other function codes); options that do not fit the path (code invalid-options). |  -  |
| **401** | Problem not-authenticated: no valid sign-in. |  -  |
| **403** | Problem account-not-linked: the login has no linked VCell account. |  -  |
| **404** | Problem not-found: a simulation that does not exist or that the caller cannot read, or a job index outside its jobs (the detail names the field); also when this server does not serve exports (the capabilities list data.exports when it does). Problem no-results: a job without results. |  -  |
| **411** | Problem about:blank: the request has no Content-Length (a chunked body); send the body with its length. |  -  |
| **413** | Problem request-too-large: a body over 256 KB, or more selections, simulations, jobs or functions than one export takes (code too-many). |  -  |
| **415** | Problem about:blank: the body is not application/json. |  -  |
| **422** | Problem idempotency-key-reused: the Idempotency-Key was used in the last 24 hours for another request. |  -  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **429** | Problem too-many-requests, reason active-exports: the caller already has 4 exports that have not finished; wait for one. |  * Retry-After - Seconds to wait before retrying. <br>  |
| **500** | Problem internal-error: unexpected server error. |  -  |
| **503** | Problem service-unavailable: the export could not be queued (the job is recorded as failed; retry with a new Idempotency-Key), or storage did not answer in time. |  * Retry-After - Seconds to wait before retrying. <br>  |

## createQuicktimeExportWithHttpInfo

> ApiResponse<org.vcell.api.dto.exports.ExportJob> createQuicktimeExport createQuicktimeExportWithHttpInfo(orgVcellApiDtoExportsAnimationExportRequest, idempotencyKey)

Export a QuickTime movie

QuickTime movies (IMGExporter), with a duration, a quality and QTVR. The export runs in the background: the answer is the new job (202), state assembling; follow it with GET /api/v2/data/exports/{exportJobId} (or the export-job events of /api/v2/users/me/events) and, once completed, download its file. Every simulation and job the request names must be readable by the caller, and have results. At most 4 of a user&#39;s exports run at once. Send an Idempotency-Key to make a retry safe: the same key and body within 24 hours answer the same job (200).

### Example

```java
// Import classes:
import org.vcell.restclient.ApiClient;
import org.vcell.restclient.ApiException;
import org.vcell.restclient.ApiResponse;
import org.vcell.restclient.Configuration;
import org.vcell.restclient.auth.*;
import org.vcell.restclient.models.*;
import org.vcell.restclient.api.ExportsApi;

public class Example {
    public static void main(String[] args) {
        ApiClient defaultClient = Configuration.getDefaultApiClient();
        defaultClient.setBasePath("https://vcell.cam.uchc.edu");
        
        // Configure OAuth2 access token for authorization: openId
        OAuth openId = (OAuth) defaultClient.getAuthentication("openId");
        openId.setAccessToken("YOUR ACCESS TOKEN");

        ExportsApi apiInstance = new ExportsApi(defaultClient);
        org.vcell.api.dto.exports.AnimationExportRequest orgVcellApiDtoExportsAnimationExportRequest = new org.vcell.api.dto.exports.AnimationExportRequest(); // org.vcell.api.dto.exports.AnimationExportRequest | 
        String idempotencyKey = "idempotencyKey_example"; // String | Optional. 1 to 200 visible ASCII characters, one per user action: a retry with the same key and body within 24 hours answers the same job instead of starting another.
        try {
            ApiResponse<org.vcell.api.dto.exports.ExportJob> response = apiInstance.createQuicktimeExportWithHttpInfo(orgVcellApiDtoExportsAnimationExportRequest, idempotencyKey);
            System.out.println("Status code: " + response.getStatusCode());
            System.out.println("Response headers: " + response.getHeaders());
            System.out.println("Response body: " + response.getData());
        } catch (ApiException e) {
            System.err.println("Exception when calling ExportsApi#createQuicktimeExport");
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
| **orgVcellApiDtoExportsAnimationExportRequest** | [**org.vcell.api.dto.exports.AnimationExportRequest**](org.vcell.api.dto.exports.AnimationExportRequest.md)|  | |
| **idempotencyKey** | **String**| Optional. 1 to 200 visible ASCII characters, one per user action: a retry with the same key and body within 24 hours answers the same job instead of starting another. | [optional] |

### Return type

ApiResponse<[**org.vcell.api.dto.exports.ExportJob**](org.vcell.api.dto.exports.ExportJob.md)>


### Authorization

[openId](../README.md#openId)

### HTTP request headers

- **Content-Type**: application/json
- **Accept**: application/json, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
| **200** | The job this Idempotency-Key created in the last 24 hours, for the same request. |  * Location - The request&#39;s path, to read it until it is decided. <br>  |
| **202** | Accepted: the new job, state assembling. |  * Location - The request&#39;s path, to read it until it is decided. <br>  |
| **400** | Problem bad-request: the body is not JSON of this shape. Problem validation-failed: a field is missing (code required) or not valid (code invalid-value), such as the Idempotency-Key; a simulation id (code invalid-id); a time index outside the results&#39; times (code out-of-range); a variable that is neither the results&#39; nor one of the request&#39;s functions (code unknown-name); a selection that cannot be exported (code unsupported-selection); a function that is not valid (code expression-rejected and the other function codes); options that do not fit the path (code invalid-options). |  -  |
| **401** | Problem not-authenticated: no valid sign-in. |  -  |
| **403** | Problem account-not-linked: the login has no linked VCell account. |  -  |
| **404** | Problem not-found: a simulation that does not exist or that the caller cannot read, or a job index outside its jobs (the detail names the field); also when this server does not serve exports (the capabilities list data.exports when it does). Problem no-results: a job without results. |  -  |
| **411** | Problem about:blank: the request has no Content-Length (a chunked body); send the body with its length. |  -  |
| **413** | Problem request-too-large: a body over 256 KB, or more selections, simulations, jobs or functions than one export takes (code too-many). |  -  |
| **415** | Problem about:blank: the body is not application/json. |  -  |
| **422** | Problem idempotency-key-reused: the Idempotency-Key was used in the last 24 hours for another request. |  -  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **429** | Problem too-many-requests, reason active-exports: the caller already has 4 exports that have not finished; wait for one. |  * Retry-After - Seconds to wait before retrying. <br>  |
| **500** | Problem internal-error: unexpected server error. |  -  |
| **503** | Problem service-unavailable: the export could not be queued (the job is recorded as failed; retry with a new Idempotency-Key), or storage did not answer in time. |  * Retry-After - Seconds to wait before retrying. <br>  |


## createUcdExport

> org.vcell.api.dto.exports.ExportJob createUcdExport(orgVcellApiDtoExportsVolumeExportRequest, idempotencyKey)

Export UCD meshes

UCD meshes with values, zipped (RasterExporter), of one job; nothing beyond the shared fields. The export runs in the background: the answer is the new job (202), state assembling; follow it with GET /api/v2/data/exports/{exportJobId} (or the export-job events of /api/v2/users/me/events) and, once completed, download its file. Every simulation and job the request names must be readable by the caller, and have results. At most 4 of a user&#39;s exports run at once. Send an Idempotency-Key to make a retry safe: the same key and body within 24 hours answer the same job (200).

### Example

```java
// Import classes:
import org.vcell.restclient.ApiClient;
import org.vcell.restclient.ApiException;
import org.vcell.restclient.Configuration;
import org.vcell.restclient.auth.*;
import org.vcell.restclient.models.*;
import org.vcell.restclient.api.ExportsApi;

public class Example {
    public static void main(String[] args) {
        ApiClient defaultClient = Configuration.getDefaultApiClient();
        defaultClient.setBasePath("https://vcell.cam.uchc.edu");
        
        // Configure OAuth2 access token for authorization: openId
        OAuth openId = (OAuth) defaultClient.getAuthentication("openId");
        openId.setAccessToken("YOUR ACCESS TOKEN");

        ExportsApi apiInstance = new ExportsApi(defaultClient);
        org.vcell.api.dto.exports.VolumeExportRequest orgVcellApiDtoExportsVolumeExportRequest = new org.vcell.api.dto.exports.VolumeExportRequest(); // org.vcell.api.dto.exports.VolumeExportRequest | 
        String idempotencyKey = "idempotencyKey_example"; // String | Optional. 1 to 200 visible ASCII characters, one per user action: a retry with the same key and body within 24 hours answers the same job instead of starting another.
        try {
            org.vcell.api.dto.exports.ExportJob result = apiInstance.createUcdExport(orgVcellApiDtoExportsVolumeExportRequest, idempotencyKey);
            System.out.println(result);
        } catch (ApiException e) {
            System.err.println("Exception when calling ExportsApi#createUcdExport");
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
| **orgVcellApiDtoExportsVolumeExportRequest** | [**org.vcell.api.dto.exports.VolumeExportRequest**](org.vcell.api.dto.exports.VolumeExportRequest.md)|  | |
| **idempotencyKey** | **String**| Optional. 1 to 200 visible ASCII characters, one per user action: a retry with the same key and body within 24 hours answers the same job instead of starting another. | [optional] |

### Return type

[**org.vcell.api.dto.exports.ExportJob**](org.vcell.api.dto.exports.ExportJob.md)


### Authorization

[openId](../README.md#openId)

### HTTP request headers

- **Content-Type**: application/json
- **Accept**: application/json, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
| **200** | The job this Idempotency-Key created in the last 24 hours, for the same request. |  * Location - The request&#39;s path, to read it until it is decided. <br>  |
| **202** | Accepted: the new job, state assembling. |  * Location - The request&#39;s path, to read it until it is decided. <br>  |
| **400** | Problem bad-request: the body is not JSON of this shape. Problem validation-failed: a field is missing (code required) or not valid (code invalid-value), such as the Idempotency-Key; a simulation id (code invalid-id); a time index outside the results&#39; times (code out-of-range); a variable that is neither the results&#39; nor one of the request&#39;s functions (code unknown-name); a selection that cannot be exported (code unsupported-selection); a function that is not valid (code expression-rejected and the other function codes); options that do not fit the path (code invalid-options). |  -  |
| **401** | Problem not-authenticated: no valid sign-in. |  -  |
| **403** | Problem account-not-linked: the login has no linked VCell account. |  -  |
| **404** | Problem not-found: a simulation that does not exist or that the caller cannot read, or a job index outside its jobs (the detail names the field); also when this server does not serve exports (the capabilities list data.exports when it does). Problem no-results: a job without results. |  -  |
| **411** | Problem about:blank: the request has no Content-Length (a chunked body); send the body with its length. |  -  |
| **413** | Problem request-too-large: a body over 256 KB, or more selections, simulations, jobs or functions than one export takes (code too-many). |  -  |
| **415** | Problem about:blank: the body is not application/json. |  -  |
| **422** | Problem idempotency-key-reused: the Idempotency-Key was used in the last 24 hours for another request. |  -  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **429** | Problem too-many-requests, reason active-exports: the caller already has 4 exports that have not finished; wait for one. |  * Retry-After - Seconds to wait before retrying. <br>  |
| **500** | Problem internal-error: unexpected server error. |  -  |
| **503** | Problem service-unavailable: the export could not be queued (the job is recorded as failed; retry with a new Idempotency-Key), or storage did not answer in time. |  * Retry-After - Seconds to wait before retrying. <br>  |

## createUcdExportWithHttpInfo

> ApiResponse<org.vcell.api.dto.exports.ExportJob> createUcdExport createUcdExportWithHttpInfo(orgVcellApiDtoExportsVolumeExportRequest, idempotencyKey)

Export UCD meshes

UCD meshes with values, zipped (RasterExporter), of one job; nothing beyond the shared fields. The export runs in the background: the answer is the new job (202), state assembling; follow it with GET /api/v2/data/exports/{exportJobId} (or the export-job events of /api/v2/users/me/events) and, once completed, download its file. Every simulation and job the request names must be readable by the caller, and have results. At most 4 of a user&#39;s exports run at once. Send an Idempotency-Key to make a retry safe: the same key and body within 24 hours answer the same job (200).

### Example

```java
// Import classes:
import org.vcell.restclient.ApiClient;
import org.vcell.restclient.ApiException;
import org.vcell.restclient.ApiResponse;
import org.vcell.restclient.Configuration;
import org.vcell.restclient.auth.*;
import org.vcell.restclient.models.*;
import org.vcell.restclient.api.ExportsApi;

public class Example {
    public static void main(String[] args) {
        ApiClient defaultClient = Configuration.getDefaultApiClient();
        defaultClient.setBasePath("https://vcell.cam.uchc.edu");
        
        // Configure OAuth2 access token for authorization: openId
        OAuth openId = (OAuth) defaultClient.getAuthentication("openId");
        openId.setAccessToken("YOUR ACCESS TOKEN");

        ExportsApi apiInstance = new ExportsApi(defaultClient);
        org.vcell.api.dto.exports.VolumeExportRequest orgVcellApiDtoExportsVolumeExportRequest = new org.vcell.api.dto.exports.VolumeExportRequest(); // org.vcell.api.dto.exports.VolumeExportRequest | 
        String idempotencyKey = "idempotencyKey_example"; // String | Optional. 1 to 200 visible ASCII characters, one per user action: a retry with the same key and body within 24 hours answers the same job instead of starting another.
        try {
            ApiResponse<org.vcell.api.dto.exports.ExportJob> response = apiInstance.createUcdExportWithHttpInfo(orgVcellApiDtoExportsVolumeExportRequest, idempotencyKey);
            System.out.println("Status code: " + response.getStatusCode());
            System.out.println("Response headers: " + response.getHeaders());
            System.out.println("Response body: " + response.getData());
        } catch (ApiException e) {
            System.err.println("Exception when calling ExportsApi#createUcdExport");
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
| **orgVcellApiDtoExportsVolumeExportRequest** | [**org.vcell.api.dto.exports.VolumeExportRequest**](org.vcell.api.dto.exports.VolumeExportRequest.md)|  | |
| **idempotencyKey** | **String**| Optional. 1 to 200 visible ASCII characters, one per user action: a retry with the same key and body within 24 hours answers the same job instead of starting another. | [optional] |

### Return type

ApiResponse<[**org.vcell.api.dto.exports.ExportJob**](org.vcell.api.dto.exports.ExportJob.md)>


### Authorization

[openId](../README.md#openId)

### HTTP request headers

- **Content-Type**: application/json
- **Accept**: application/json, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
| **200** | The job this Idempotency-Key created in the last 24 hours, for the same request. |  * Location - The request&#39;s path, to read it until it is decided. <br>  |
| **202** | Accepted: the new job, state assembling. |  * Location - The request&#39;s path, to read it until it is decided. <br>  |
| **400** | Problem bad-request: the body is not JSON of this shape. Problem validation-failed: a field is missing (code required) or not valid (code invalid-value), such as the Idempotency-Key; a simulation id (code invalid-id); a time index outside the results&#39; times (code out-of-range); a variable that is neither the results&#39; nor one of the request&#39;s functions (code unknown-name); a selection that cannot be exported (code unsupported-selection); a function that is not valid (code expression-rejected and the other function codes); options that do not fit the path (code invalid-options). |  -  |
| **401** | Problem not-authenticated: no valid sign-in. |  -  |
| **403** | Problem account-not-linked: the login has no linked VCell account. |  -  |
| **404** | Problem not-found: a simulation that does not exist or that the caller cannot read, or a job index outside its jobs (the detail names the field); also when this server does not serve exports (the capabilities list data.exports when it does). Problem no-results: a job without results. |  -  |
| **411** | Problem about:blank: the request has no Content-Length (a chunked body); send the body with its length. |  -  |
| **413** | Problem request-too-large: a body over 256 KB, or more selections, simulations, jobs or functions than one export takes (code too-many). |  -  |
| **415** | Problem about:blank: the body is not application/json. |  -  |
| **422** | Problem idempotency-key-reused: the Idempotency-Key was used in the last 24 hours for another request. |  -  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **429** | Problem too-many-requests, reason active-exports: the caller already has 4 exports that have not finished; wait for one. |  * Retry-After - Seconds to wait before retrying. <br>  |
| **500** | Problem internal-error: unexpected server error. |  -  |
| **503** | Problem service-unavailable: the export could not be queued (the job is recorded as failed; retry with a new Idempotency-Key), or storage did not answer in time. |  * Retry-After - Seconds to wait before retrying. <br>  |


## createVtkImageExport

> org.vcell.api.dto.exports.ExportJob createVtkImageExport(orgVcellApiDtoExportsVolumeExportRequest, idempotencyKey)

Export VTK image data

VTK image data, zipped (RasterExporter), of one job; nothing beyond the shared fields. The export runs in the background: the answer is the new job (202), state assembling; follow it with GET /api/v2/data/exports/{exportJobId} (or the export-job events of /api/v2/users/me/events) and, once completed, download its file. Every simulation and job the request names must be readable by the caller, and have results. At most 4 of a user&#39;s exports run at once. Send an Idempotency-Key to make a retry safe: the same key and body within 24 hours answer the same job (200).

### Example

```java
// Import classes:
import org.vcell.restclient.ApiClient;
import org.vcell.restclient.ApiException;
import org.vcell.restclient.Configuration;
import org.vcell.restclient.auth.*;
import org.vcell.restclient.models.*;
import org.vcell.restclient.api.ExportsApi;

public class Example {
    public static void main(String[] args) {
        ApiClient defaultClient = Configuration.getDefaultApiClient();
        defaultClient.setBasePath("https://vcell.cam.uchc.edu");
        
        // Configure OAuth2 access token for authorization: openId
        OAuth openId = (OAuth) defaultClient.getAuthentication("openId");
        openId.setAccessToken("YOUR ACCESS TOKEN");

        ExportsApi apiInstance = new ExportsApi(defaultClient);
        org.vcell.api.dto.exports.VolumeExportRequest orgVcellApiDtoExportsVolumeExportRequest = new org.vcell.api.dto.exports.VolumeExportRequest(); // org.vcell.api.dto.exports.VolumeExportRequest | 
        String idempotencyKey = "idempotencyKey_example"; // String | Optional. 1 to 200 visible ASCII characters, one per user action: a retry with the same key and body within 24 hours answers the same job instead of starting another.
        try {
            org.vcell.api.dto.exports.ExportJob result = apiInstance.createVtkImageExport(orgVcellApiDtoExportsVolumeExportRequest, idempotencyKey);
            System.out.println(result);
        } catch (ApiException e) {
            System.err.println("Exception when calling ExportsApi#createVtkImageExport");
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
| **orgVcellApiDtoExportsVolumeExportRequest** | [**org.vcell.api.dto.exports.VolumeExportRequest**](org.vcell.api.dto.exports.VolumeExportRequest.md)|  | |
| **idempotencyKey** | **String**| Optional. 1 to 200 visible ASCII characters, one per user action: a retry with the same key and body within 24 hours answers the same job instead of starting another. | [optional] |

### Return type

[**org.vcell.api.dto.exports.ExportJob**](org.vcell.api.dto.exports.ExportJob.md)


### Authorization

[openId](../README.md#openId)

### HTTP request headers

- **Content-Type**: application/json
- **Accept**: application/json, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
| **200** | The job this Idempotency-Key created in the last 24 hours, for the same request. |  * Location - The request&#39;s path, to read it until it is decided. <br>  |
| **202** | Accepted: the new job, state assembling. |  * Location - The request&#39;s path, to read it until it is decided. <br>  |
| **400** | Problem bad-request: the body is not JSON of this shape. Problem validation-failed: a field is missing (code required) or not valid (code invalid-value), such as the Idempotency-Key; a simulation id (code invalid-id); a time index outside the results&#39; times (code out-of-range); a variable that is neither the results&#39; nor one of the request&#39;s functions (code unknown-name); a selection that cannot be exported (code unsupported-selection); a function that is not valid (code expression-rejected and the other function codes); options that do not fit the path (code invalid-options). |  -  |
| **401** | Problem not-authenticated: no valid sign-in. |  -  |
| **403** | Problem account-not-linked: the login has no linked VCell account. |  -  |
| **404** | Problem not-found: a simulation that does not exist or that the caller cannot read, or a job index outside its jobs (the detail names the field); also when this server does not serve exports (the capabilities list data.exports when it does). Problem no-results: a job without results. |  -  |
| **411** | Problem about:blank: the request has no Content-Length (a chunked body); send the body with its length. |  -  |
| **413** | Problem request-too-large: a body over 256 KB, or more selections, simulations, jobs or functions than one export takes (code too-many). |  -  |
| **415** | Problem about:blank: the body is not application/json. |  -  |
| **422** | Problem idempotency-key-reused: the Idempotency-Key was used in the last 24 hours for another request. |  -  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **429** | Problem too-many-requests, reason active-exports: the caller already has 4 exports that have not finished; wait for one. |  * Retry-After - Seconds to wait before retrying. <br>  |
| **500** | Problem internal-error: unexpected server error. |  -  |
| **503** | Problem service-unavailable: the export could not be queued (the job is recorded as failed; retry with a new Idempotency-Key), or storage did not answer in time. |  * Retry-After - Seconds to wait before retrying. <br>  |

## createVtkImageExportWithHttpInfo

> ApiResponse<org.vcell.api.dto.exports.ExportJob> createVtkImageExport createVtkImageExportWithHttpInfo(orgVcellApiDtoExportsVolumeExportRequest, idempotencyKey)

Export VTK image data

VTK image data, zipped (RasterExporter), of one job; nothing beyond the shared fields. The export runs in the background: the answer is the new job (202), state assembling; follow it with GET /api/v2/data/exports/{exportJobId} (or the export-job events of /api/v2/users/me/events) and, once completed, download its file. Every simulation and job the request names must be readable by the caller, and have results. At most 4 of a user&#39;s exports run at once. Send an Idempotency-Key to make a retry safe: the same key and body within 24 hours answer the same job (200).

### Example

```java
// Import classes:
import org.vcell.restclient.ApiClient;
import org.vcell.restclient.ApiException;
import org.vcell.restclient.ApiResponse;
import org.vcell.restclient.Configuration;
import org.vcell.restclient.auth.*;
import org.vcell.restclient.models.*;
import org.vcell.restclient.api.ExportsApi;

public class Example {
    public static void main(String[] args) {
        ApiClient defaultClient = Configuration.getDefaultApiClient();
        defaultClient.setBasePath("https://vcell.cam.uchc.edu");
        
        // Configure OAuth2 access token for authorization: openId
        OAuth openId = (OAuth) defaultClient.getAuthentication("openId");
        openId.setAccessToken("YOUR ACCESS TOKEN");

        ExportsApi apiInstance = new ExportsApi(defaultClient);
        org.vcell.api.dto.exports.VolumeExportRequest orgVcellApiDtoExportsVolumeExportRequest = new org.vcell.api.dto.exports.VolumeExportRequest(); // org.vcell.api.dto.exports.VolumeExportRequest | 
        String idempotencyKey = "idempotencyKey_example"; // String | Optional. 1 to 200 visible ASCII characters, one per user action: a retry with the same key and body within 24 hours answers the same job instead of starting another.
        try {
            ApiResponse<org.vcell.api.dto.exports.ExportJob> response = apiInstance.createVtkImageExportWithHttpInfo(orgVcellApiDtoExportsVolumeExportRequest, idempotencyKey);
            System.out.println("Status code: " + response.getStatusCode());
            System.out.println("Response headers: " + response.getHeaders());
            System.out.println("Response body: " + response.getData());
        } catch (ApiException e) {
            System.err.println("Exception when calling ExportsApi#createVtkImageExport");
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
| **orgVcellApiDtoExportsVolumeExportRequest** | [**org.vcell.api.dto.exports.VolumeExportRequest**](org.vcell.api.dto.exports.VolumeExportRequest.md)|  | |
| **idempotencyKey** | **String**| Optional. 1 to 200 visible ASCII characters, one per user action: a retry with the same key and body within 24 hours answers the same job instead of starting another. | [optional] |

### Return type

ApiResponse<[**org.vcell.api.dto.exports.ExportJob**](org.vcell.api.dto.exports.ExportJob.md)>


### Authorization

[openId](../README.md#openId)

### HTTP request headers

- **Content-Type**: application/json
- **Accept**: application/json, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
| **200** | The job this Idempotency-Key created in the last 24 hours, for the same request. |  * Location - The request&#39;s path, to read it until it is decided. <br>  |
| **202** | Accepted: the new job, state assembling. |  * Location - The request&#39;s path, to read it until it is decided. <br>  |
| **400** | Problem bad-request: the body is not JSON of this shape. Problem validation-failed: a field is missing (code required) or not valid (code invalid-value), such as the Idempotency-Key; a simulation id (code invalid-id); a time index outside the results&#39; times (code out-of-range); a variable that is neither the results&#39; nor one of the request&#39;s functions (code unknown-name); a selection that cannot be exported (code unsupported-selection); a function that is not valid (code expression-rejected and the other function codes); options that do not fit the path (code invalid-options). |  -  |
| **401** | Problem not-authenticated: no valid sign-in. |  -  |
| **403** | Problem account-not-linked: the login has no linked VCell account. |  -  |
| **404** | Problem not-found: a simulation that does not exist or that the caller cannot read, or a job index outside its jobs (the detail names the field); also when this server does not serve exports (the capabilities list data.exports when it does). Problem no-results: a job without results. |  -  |
| **411** | Problem about:blank: the request has no Content-Length (a chunked body); send the body with its length. |  -  |
| **413** | Problem request-too-large: a body over 256 KB, or more selections, simulations, jobs or functions than one export takes (code too-many). |  -  |
| **415** | Problem about:blank: the body is not application/json. |  -  |
| **422** | Problem idempotency-key-reused: the Idempotency-Key was used in the last 24 hours for another request. |  -  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **429** | Problem too-many-requests, reason active-exports: the caller already has 4 exports that have not finished; wait for one. |  * Retry-After - Seconds to wait before retrying. <br>  |
| **500** | Problem internal-error: unexpected server error. |  -  |
| **503** | Problem service-unavailable: the export could not be queued (the job is recorded as failed; retry with a new Idempotency-Key), or storage did not answer in time. |  * Retry-After - Seconds to wait before retrying. <br>  |


## createVtkUnstructuredExport

> org.vcell.api.dto.exports.ExportJob createVtkUnstructuredExport(orgVcellApiDtoExportsVolumeExportRequest, idempotencyKey)

Export VTK unstructured meshes

VTK unstructured meshes, zipped (RasterExporter), of one job; nothing beyond the shared fields. The export runs in the background: the answer is the new job (202), state assembling; follow it with GET /api/v2/data/exports/{exportJobId} (or the export-job events of /api/v2/users/me/events) and, once completed, download its file. Every simulation and job the request names must be readable by the caller, and have results. At most 4 of a user&#39;s exports run at once. Send an Idempotency-Key to make a retry safe: the same key and body within 24 hours answer the same job (200).

### Example

```java
// Import classes:
import org.vcell.restclient.ApiClient;
import org.vcell.restclient.ApiException;
import org.vcell.restclient.Configuration;
import org.vcell.restclient.auth.*;
import org.vcell.restclient.models.*;
import org.vcell.restclient.api.ExportsApi;

public class Example {
    public static void main(String[] args) {
        ApiClient defaultClient = Configuration.getDefaultApiClient();
        defaultClient.setBasePath("https://vcell.cam.uchc.edu");
        
        // Configure OAuth2 access token for authorization: openId
        OAuth openId = (OAuth) defaultClient.getAuthentication("openId");
        openId.setAccessToken("YOUR ACCESS TOKEN");

        ExportsApi apiInstance = new ExportsApi(defaultClient);
        org.vcell.api.dto.exports.VolumeExportRequest orgVcellApiDtoExportsVolumeExportRequest = new org.vcell.api.dto.exports.VolumeExportRequest(); // org.vcell.api.dto.exports.VolumeExportRequest | 
        String idempotencyKey = "idempotencyKey_example"; // String | Optional. 1 to 200 visible ASCII characters, one per user action: a retry with the same key and body within 24 hours answers the same job instead of starting another.
        try {
            org.vcell.api.dto.exports.ExportJob result = apiInstance.createVtkUnstructuredExport(orgVcellApiDtoExportsVolumeExportRequest, idempotencyKey);
            System.out.println(result);
        } catch (ApiException e) {
            System.err.println("Exception when calling ExportsApi#createVtkUnstructuredExport");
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
| **orgVcellApiDtoExportsVolumeExportRequest** | [**org.vcell.api.dto.exports.VolumeExportRequest**](org.vcell.api.dto.exports.VolumeExportRequest.md)|  | |
| **idempotencyKey** | **String**| Optional. 1 to 200 visible ASCII characters, one per user action: a retry with the same key and body within 24 hours answers the same job instead of starting another. | [optional] |

### Return type

[**org.vcell.api.dto.exports.ExportJob**](org.vcell.api.dto.exports.ExportJob.md)


### Authorization

[openId](../README.md#openId)

### HTTP request headers

- **Content-Type**: application/json
- **Accept**: application/json, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
| **200** | The job this Idempotency-Key created in the last 24 hours, for the same request. |  * Location - The request&#39;s path, to read it until it is decided. <br>  |
| **202** | Accepted: the new job, state assembling. |  * Location - The request&#39;s path, to read it until it is decided. <br>  |
| **400** | Problem bad-request: the body is not JSON of this shape. Problem validation-failed: a field is missing (code required) or not valid (code invalid-value), such as the Idempotency-Key; a simulation id (code invalid-id); a time index outside the results&#39; times (code out-of-range); a variable that is neither the results&#39; nor one of the request&#39;s functions (code unknown-name); a selection that cannot be exported (code unsupported-selection); a function that is not valid (code expression-rejected and the other function codes); options that do not fit the path (code invalid-options). |  -  |
| **401** | Problem not-authenticated: no valid sign-in. |  -  |
| **403** | Problem account-not-linked: the login has no linked VCell account. |  -  |
| **404** | Problem not-found: a simulation that does not exist or that the caller cannot read, or a job index outside its jobs (the detail names the field); also when this server does not serve exports (the capabilities list data.exports when it does). Problem no-results: a job without results. |  -  |
| **411** | Problem about:blank: the request has no Content-Length (a chunked body); send the body with its length. |  -  |
| **413** | Problem request-too-large: a body over 256 KB, or more selections, simulations, jobs or functions than one export takes (code too-many). |  -  |
| **415** | Problem about:blank: the body is not application/json. |  -  |
| **422** | Problem idempotency-key-reused: the Idempotency-Key was used in the last 24 hours for another request. |  -  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **429** | Problem too-many-requests, reason active-exports: the caller already has 4 exports that have not finished; wait for one. |  * Retry-After - Seconds to wait before retrying. <br>  |
| **500** | Problem internal-error: unexpected server error. |  -  |
| **503** | Problem service-unavailable: the export could not be queued (the job is recorded as failed; retry with a new Idempotency-Key), or storage did not answer in time. |  * Retry-After - Seconds to wait before retrying. <br>  |

## createVtkUnstructuredExportWithHttpInfo

> ApiResponse<org.vcell.api.dto.exports.ExportJob> createVtkUnstructuredExport createVtkUnstructuredExportWithHttpInfo(orgVcellApiDtoExportsVolumeExportRequest, idempotencyKey)

Export VTK unstructured meshes

VTK unstructured meshes, zipped (RasterExporter), of one job; nothing beyond the shared fields. The export runs in the background: the answer is the new job (202), state assembling; follow it with GET /api/v2/data/exports/{exportJobId} (or the export-job events of /api/v2/users/me/events) and, once completed, download its file. Every simulation and job the request names must be readable by the caller, and have results. At most 4 of a user&#39;s exports run at once. Send an Idempotency-Key to make a retry safe: the same key and body within 24 hours answer the same job (200).

### Example

```java
// Import classes:
import org.vcell.restclient.ApiClient;
import org.vcell.restclient.ApiException;
import org.vcell.restclient.ApiResponse;
import org.vcell.restclient.Configuration;
import org.vcell.restclient.auth.*;
import org.vcell.restclient.models.*;
import org.vcell.restclient.api.ExportsApi;

public class Example {
    public static void main(String[] args) {
        ApiClient defaultClient = Configuration.getDefaultApiClient();
        defaultClient.setBasePath("https://vcell.cam.uchc.edu");
        
        // Configure OAuth2 access token for authorization: openId
        OAuth openId = (OAuth) defaultClient.getAuthentication("openId");
        openId.setAccessToken("YOUR ACCESS TOKEN");

        ExportsApi apiInstance = new ExportsApi(defaultClient);
        org.vcell.api.dto.exports.VolumeExportRequest orgVcellApiDtoExportsVolumeExportRequest = new org.vcell.api.dto.exports.VolumeExportRequest(); // org.vcell.api.dto.exports.VolumeExportRequest | 
        String idempotencyKey = "idempotencyKey_example"; // String | Optional. 1 to 200 visible ASCII characters, one per user action: a retry with the same key and body within 24 hours answers the same job instead of starting another.
        try {
            ApiResponse<org.vcell.api.dto.exports.ExportJob> response = apiInstance.createVtkUnstructuredExportWithHttpInfo(orgVcellApiDtoExportsVolumeExportRequest, idempotencyKey);
            System.out.println("Status code: " + response.getStatusCode());
            System.out.println("Response headers: " + response.getHeaders());
            System.out.println("Response body: " + response.getData());
        } catch (ApiException e) {
            System.err.println("Exception when calling ExportsApi#createVtkUnstructuredExport");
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
| **orgVcellApiDtoExportsVolumeExportRequest** | [**org.vcell.api.dto.exports.VolumeExportRequest**](org.vcell.api.dto.exports.VolumeExportRequest.md)|  | |
| **idempotencyKey** | **String**| Optional. 1 to 200 visible ASCII characters, one per user action: a retry with the same key and body within 24 hours answers the same job instead of starting another. | [optional] |

### Return type

ApiResponse<[**org.vcell.api.dto.exports.ExportJob**](org.vcell.api.dto.exports.ExportJob.md)>


### Authorization

[openId](../README.md#openId)

### HTTP request headers

- **Content-Type**: application/json
- **Accept**: application/json, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
| **200** | The job this Idempotency-Key created in the last 24 hours, for the same request. |  * Location - The request&#39;s path, to read it until it is decided. <br>  |
| **202** | Accepted: the new job, state assembling. |  * Location - The request&#39;s path, to read it until it is decided. <br>  |
| **400** | Problem bad-request: the body is not JSON of this shape. Problem validation-failed: a field is missing (code required) or not valid (code invalid-value), such as the Idempotency-Key; a simulation id (code invalid-id); a time index outside the results&#39; times (code out-of-range); a variable that is neither the results&#39; nor one of the request&#39;s functions (code unknown-name); a selection that cannot be exported (code unsupported-selection); a function that is not valid (code expression-rejected and the other function codes); options that do not fit the path (code invalid-options). |  -  |
| **401** | Problem not-authenticated: no valid sign-in. |  -  |
| **403** | Problem account-not-linked: the login has no linked VCell account. |  -  |
| **404** | Problem not-found: a simulation that does not exist or that the caller cannot read, or a job index outside its jobs (the detail names the field); also when this server does not serve exports (the capabilities list data.exports when it does). Problem no-results: a job without results. |  -  |
| **411** | Problem about:blank: the request has no Content-Length (a chunked body); send the body with its length. |  -  |
| **413** | Problem request-too-large: a body over 256 KB, or more selections, simulations, jobs or functions than one export takes (code too-many). |  -  |
| **415** | Problem about:blank: the body is not application/json. |  -  |
| **422** | Problem idempotency-key-reused: the Idempotency-Key was used in the last 24 hours for another request. |  -  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **429** | Problem too-many-requests, reason active-exports: the caller already has 4 exports that have not finished; wait for one. |  * Retry-After - Seconds to wait before retrying. <br>  |
| **500** | Problem internal-error: unexpected server error. |  -  |
| **503** | Problem service-unavailable: the export could not be queued (the job is recorded as failed; retry with a new Idempotency-Key), or storage did not answer in time. |  * Retry-After - Seconds to wait before retrying. <br>  |


## getExport

> org.vcell.api.dto.exports.ExportJob getExport(exportJobId, ifNoneMatch)

Get an export job

Returns one of the caller&#39;s export jobs: its state, progress and, once completed, its file (or N5 location). Only the job&#39;s creator can read it. The ETag changes whenever the job does; send it back in If-None-Match to get 304 while it has not changed.

### Example

```java
// Import classes:
import org.vcell.restclient.ApiClient;
import org.vcell.restclient.ApiException;
import org.vcell.restclient.Configuration;
import org.vcell.restclient.auth.*;
import org.vcell.restclient.models.*;
import org.vcell.restclient.api.ExportsApi;

public class Example {
    public static void main(String[] args) {
        ApiClient defaultClient = Configuration.getDefaultApiClient();
        defaultClient.setBasePath("https://vcell.cam.uchc.edu");
        
        // Configure OAuth2 access token for authorization: openId
        OAuth openId = (OAuth) defaultClient.getAuthentication("openId");
        openId.setAccessToken("YOUR ACCESS TOKEN");

        ExportsApi apiInstance = new ExportsApi(defaultClient);
        String exportJobId = "4611686018427387904"; // String | The job's id, as X1 answered it.
        String ifNoneMatch = "\"51be0f9a2c7d4e18\""; // String | The ETag of a copy the caller already has; 304 if it has not changed since.
        try {
            org.vcell.api.dto.exports.ExportJob result = apiInstance.getExport(exportJobId, ifNoneMatch);
            System.out.println(result);
        } catch (ApiException e) {
            System.err.println("Exception when calling ExportsApi#getExport");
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
| **exportJobId** | **String**| The job&#39;s id, as X1 answered it. | |
| **ifNoneMatch** | **String**| The ETag of a copy the caller already has; 304 if it has not changed since. | [optional] |

### Return type

[**org.vcell.api.dto.exports.ExportJob**](org.vcell.api.dto.exports.ExportJob.md)


### Authorization

[openId](../README.md#openId)

### HTTP request headers

- **Content-Type**: Not defined
- **Accept**: application/json, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
| **200** | The job. |  * ETag - Identifies the version of the content returned (see the operation). <br>  * Cache-Control - private, no-cache: revalidate before reuse. <br>  |
| **304** | Not modified: If-None-Match names the current version. |  * ETag - Identifies the version of the content returned (see the operation). <br>  * Cache-Control - private, no-cache: revalidate before reuse. <br>  |
| **401** | Problem not-authenticated: no valid sign-in. |  -  |
| **403** | Problem account-not-linked: the login has no linked VCell account. |  -  |
| **404** | Problem not-found: no job of the caller&#39;s has this id (another user&#39;s job, an admin&#39;s included, is not found either); also when this server does not serve exports. |  -  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **500** | Problem internal-error: unexpected server error. |  -  |

## getExportWithHttpInfo

> ApiResponse<org.vcell.api.dto.exports.ExportJob> getExport getExportWithHttpInfo(exportJobId, ifNoneMatch)

Get an export job

Returns one of the caller&#39;s export jobs: its state, progress and, once completed, its file (or N5 location). Only the job&#39;s creator can read it. The ETag changes whenever the job does; send it back in If-None-Match to get 304 while it has not changed.

### Example

```java
// Import classes:
import org.vcell.restclient.ApiClient;
import org.vcell.restclient.ApiException;
import org.vcell.restclient.ApiResponse;
import org.vcell.restclient.Configuration;
import org.vcell.restclient.auth.*;
import org.vcell.restclient.models.*;
import org.vcell.restclient.api.ExportsApi;

public class Example {
    public static void main(String[] args) {
        ApiClient defaultClient = Configuration.getDefaultApiClient();
        defaultClient.setBasePath("https://vcell.cam.uchc.edu");
        
        // Configure OAuth2 access token for authorization: openId
        OAuth openId = (OAuth) defaultClient.getAuthentication("openId");
        openId.setAccessToken("YOUR ACCESS TOKEN");

        ExportsApi apiInstance = new ExportsApi(defaultClient);
        String exportJobId = "4611686018427387904"; // String | The job's id, as X1 answered it.
        String ifNoneMatch = "\"51be0f9a2c7d4e18\""; // String | The ETag of a copy the caller already has; 304 if it has not changed since.
        try {
            ApiResponse<org.vcell.api.dto.exports.ExportJob> response = apiInstance.getExportWithHttpInfo(exportJobId, ifNoneMatch);
            System.out.println("Status code: " + response.getStatusCode());
            System.out.println("Response headers: " + response.getHeaders());
            System.out.println("Response body: " + response.getData());
        } catch (ApiException e) {
            System.err.println("Exception when calling ExportsApi#getExport");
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
| **exportJobId** | **String**| The job&#39;s id, as X1 answered it. | |
| **ifNoneMatch** | **String**| The ETag of a copy the caller already has; 304 if it has not changed since. | [optional] |

### Return type

ApiResponse<[**org.vcell.api.dto.exports.ExportJob**](org.vcell.api.dto.exports.ExportJob.md)>


### Authorization

[openId](../README.md#openId)

### HTTP request headers

- **Content-Type**: Not defined
- **Accept**: application/json, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
| **200** | The job. |  * ETag - Identifies the version of the content returned (see the operation). <br>  * Cache-Control - private, no-cache: revalidate before reuse. <br>  |
| **304** | Not modified: If-None-Match names the current version. |  * ETag - Identifies the version of the content returned (see the operation). <br>  * Cache-Control - private, no-cache: revalidate before reuse. <br>  |
| **401** | Problem not-authenticated: no valid sign-in. |  -  |
| **403** | Problem account-not-linked: the login has no linked VCell account. |  -  |
| **404** | Problem not-found: no job of the caller&#39;s has this id (another user&#39;s job, an admin&#39;s included, is not found either); also when this server does not serve exports. |  -  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **500** | Problem internal-error: unexpected server error. |  -  |


## getExportFile

> File getExportFile(exportJobId, fileName, ifNoneMatch, ifRange, range)

Download an export&#39;s file

Returns a completed export&#39;s file (its name is the job&#39;s file.fileName), with its media type and Content-Disposition: attachment. One byte range may be asked for with Range (206). Only the job&#39;s creator can download it, and only while they can still read every simulation the export read. Files are removed 30 days after completion (then 410). An N5 export has no file (404): it is read at its n5 location.

### Example

```java
// Import classes:
import org.vcell.restclient.ApiClient;
import org.vcell.restclient.ApiException;
import org.vcell.restclient.Configuration;
import org.vcell.restclient.auth.*;
import org.vcell.restclient.models.*;
import org.vcell.restclient.api.ExportsApi;

public class Example {
    public static void main(String[] args) {
        ApiClient defaultClient = Configuration.getDefaultApiClient();
        defaultClient.setBasePath("https://vcell.cam.uchc.edu");
        
        // Configure OAuth2 access token for authorization: openId
        OAuth openId = (OAuth) defaultClient.getAuthentication("openId");
        openId.setAccessToken("YOUR ACCESS TOKEN");

        ExportsApi apiInstance = new ExportsApi(defaultClient);
        String exportJobId = "4611686018427387904"; // String | The job's id.
        String fileName = "SimID_301234567_0__exported.zip"; // String | The job's file name (file.fileName).
        String ifNoneMatch = "ifNoneMatch_example"; // String | The ETag of a copy the caller already has; 304 if it has not changed since.
        String ifRange = "ifRange_example"; // String | With Range: the ETag the range must belong to; another version gets the whole file.
        String range = "bytes=0-1048575"; // String | One byte range: bytes=first-last, bytes=first- or bytes=-suffixLength. Several ranges, or one that is not valid, get the whole file.
        try {
            File result = apiInstance.getExportFile(exportJobId, fileName, ifNoneMatch, ifRange, range);
            System.out.println(result);
        } catch (ApiException e) {
            System.err.println("Exception when calling ExportsApi#getExportFile");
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
| **exportJobId** | **String**| The job&#39;s id. | |
| **fileName** | **String**| The job&#39;s file name (file.fileName). | |
| **ifNoneMatch** | **String**| The ETag of a copy the caller already has; 304 if it has not changed since. | [optional] |
| **ifRange** | **String**| With Range: the ETag the range must belong to; another version gets the whole file. | [optional] |
| **range** | **String**| One byte range: bytes&#x3D;first-last, bytes&#x3D;first- or bytes&#x3D;-suffixLength. Several ranges, or one that is not valid, get the whole file. | [optional] |

### Return type

[**File**](File.md)


### Authorization

[openId](../README.md#openId)

### HTTP request headers

- **Content-Type**: Not defined
- **Accept**: application/zip, application/x-hdf5, video/quicktime, image/gif, image/jpeg, application/octet-stream, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
| **200** | The file. |  * ETag - Identifies the version of the content returned (see the operation). <br>  * Cache-Control - private, no-cache: revalidate before reuse. <br>  * Accept-Ranges - bytes. <br>  * Content-Disposition - attachment, with the file name. <br>  |
| **206** | The byte range Range asked for. |  * Content-Range - bytes *_/size. <br>  * ETag - Identifies the version of the content returned (see the operation). <br>  |
| **304** | Not modified: If-None-Match names the file&#39;s current version. |  * ETag - Identifies the version of the content returned (see the operation). <br>  |
| **401** | Problem not-authenticated: no valid sign-in. |  -  |
| **403** | Problem account-not-linked: the login has no linked VCell account. |  -  |
| **404** | Problem not-found: no job of the caller&#39;s has this id, the file name is not the job&#39;s, the job is an N5 export, or a simulation it read is no longer readable by the caller; also when this server does not serve exports. |  -  |
| **409** | Problem not-complete: the export has not completed (or failed). |  -  |
| **410** | Problem export-expired: the file was removed after its retention time; export again. |  -  |
| **416** | Problem about:blank: the range starts past the file&#39;s end. |  * Content-Range - bytes *_/size. <br>  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **500** | Problem internal-error: unexpected server error. |  -  |
| **503** | Problem service-unavailable: storage did not answer in time. |  * Retry-After - Seconds to wait before retrying. <br>  |

## getExportFileWithHttpInfo

> ApiResponse<File> getExportFile getExportFileWithHttpInfo(exportJobId, fileName, ifNoneMatch, ifRange, range)

Download an export&#39;s file

Returns a completed export&#39;s file (its name is the job&#39;s file.fileName), with its media type and Content-Disposition: attachment. One byte range may be asked for with Range (206). Only the job&#39;s creator can download it, and only while they can still read every simulation the export read. Files are removed 30 days after completion (then 410). An N5 export has no file (404): it is read at its n5 location.

### Example

```java
// Import classes:
import org.vcell.restclient.ApiClient;
import org.vcell.restclient.ApiException;
import org.vcell.restclient.ApiResponse;
import org.vcell.restclient.Configuration;
import org.vcell.restclient.auth.*;
import org.vcell.restclient.models.*;
import org.vcell.restclient.api.ExportsApi;

public class Example {
    public static void main(String[] args) {
        ApiClient defaultClient = Configuration.getDefaultApiClient();
        defaultClient.setBasePath("https://vcell.cam.uchc.edu");
        
        // Configure OAuth2 access token for authorization: openId
        OAuth openId = (OAuth) defaultClient.getAuthentication("openId");
        openId.setAccessToken("YOUR ACCESS TOKEN");

        ExportsApi apiInstance = new ExportsApi(defaultClient);
        String exportJobId = "4611686018427387904"; // String | The job's id.
        String fileName = "SimID_301234567_0__exported.zip"; // String | The job's file name (file.fileName).
        String ifNoneMatch = "ifNoneMatch_example"; // String | The ETag of a copy the caller already has; 304 if it has not changed since.
        String ifRange = "ifRange_example"; // String | With Range: the ETag the range must belong to; another version gets the whole file.
        String range = "bytes=0-1048575"; // String | One byte range: bytes=first-last, bytes=first- or bytes=-suffixLength. Several ranges, or one that is not valid, get the whole file.
        try {
            ApiResponse<File> response = apiInstance.getExportFileWithHttpInfo(exportJobId, fileName, ifNoneMatch, ifRange, range);
            System.out.println("Status code: " + response.getStatusCode());
            System.out.println("Response headers: " + response.getHeaders());
            System.out.println("Response body: " + response.getData());
        } catch (ApiException e) {
            System.err.println("Exception when calling ExportsApi#getExportFile");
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
| **exportJobId** | **String**| The job&#39;s id. | |
| **fileName** | **String**| The job&#39;s file name (file.fileName). | |
| **ifNoneMatch** | **String**| The ETag of a copy the caller already has; 304 if it has not changed since. | [optional] |
| **ifRange** | **String**| With Range: the ETag the range must belong to; another version gets the whole file. | [optional] |
| **range** | **String**| One byte range: bytes&#x3D;first-last, bytes&#x3D;first- or bytes&#x3D;-suffixLength. Several ranges, or one that is not valid, get the whole file. | [optional] |

### Return type

ApiResponse<[**File**](File.md)>


### Authorization

[openId](../README.md#openId)

### HTTP request headers

- **Content-Type**: Not defined
- **Accept**: application/zip, application/x-hdf5, video/quicktime, image/gif, image/jpeg, application/octet-stream, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
| **200** | The file. |  * ETag - Identifies the version of the content returned (see the operation). <br>  * Cache-Control - private, no-cache: revalidate before reuse. <br>  * Accept-Ranges - bytes. <br>  * Content-Disposition - attachment, with the file name. <br>  |
| **206** | The byte range Range asked for. |  * Content-Range - bytes *_/size. <br>  * ETag - Identifies the version of the content returned (see the operation). <br>  |
| **304** | Not modified: If-None-Match names the file&#39;s current version. |  * ETag - Identifies the version of the content returned (see the operation). <br>  |
| **401** | Problem not-authenticated: no valid sign-in. |  -  |
| **403** | Problem account-not-linked: the login has no linked VCell account. |  -  |
| **404** | Problem not-found: no job of the caller&#39;s has this id, the file name is not the job&#39;s, the job is an N5 export, or a simulation it read is no longer readable by the caller; also when this server does not serve exports. |  -  |
| **409** | Problem not-complete: the export has not completed (or failed). |  -  |
| **410** | Problem export-expired: the file was removed after its retention time; export again. |  -  |
| **416** | Problem about:blank: the range starts past the file&#39;s end. |  * Content-Range - bytes *_/size. <br>  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **500** | Problem internal-error: unexpected server error. |  -  |
| **503** | Problem service-unavailable: storage did not answer in time. |  * Retry-After - Seconds to wait before retrying. <br>  |

