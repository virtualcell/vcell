# vcell_client.ExportsApi

All URIs are relative to *https://vcell.cam.uchc.edu*

Method | HTTP request | Description
------------- | ------------- | -------------
[**create_animated_gif_export**](ExportsApi.md#create_animated_gif_export) | **POST** /api/v2/data/exports/animated-gif | Export an animated GIF
[**create_csv_export**](ExportsApi.md#create_csv_export) | **POST** /api/v2/data/exports/csv | Export tables as CSV
[**create_gif_export**](ExportsApi.md#create_gif_export) | **POST** /api/v2/data/exports/gif | Export images as GIF
[**create_hdf5_export**](ExportsApi.md#create_hdf5_export) | **POST** /api/v2/data/exports/hdf5 | Export tables as HDF5
[**create_jpeg_export**](ExportsApi.md#create_jpeg_export) | **POST** /api/v2/data/exports/jpeg | Export images as JPEG
[**create_n5_export**](ExportsApi.md#create_n5_export) | **POST** /api/v2/data/exports/n5 | Export an N5 dataset
[**create_nrrd_export**](ExportsApi.md#create_nrrd_export) | **POST** /api/v2/data/exports/nrrd | Export NRRD volumes
[**create_ply_export**](ExportsApi.md#create_ply_export) | **POST** /api/v2/data/exports/ply | Export PLY surfaces
[**create_quicktime_export**](ExportsApi.md#create_quicktime_export) | **POST** /api/v2/data/exports/quicktime | Export a QuickTime movie
[**create_ucd_export**](ExportsApi.md#create_ucd_export) | **POST** /api/v2/data/exports/ucd | Export UCD meshes
[**create_vtk_image_export**](ExportsApi.md#create_vtk_image_export) | **POST** /api/v2/data/exports/vtk-image | Export VTK image data
[**create_vtk_unstructured_export**](ExportsApi.md#create_vtk_unstructured_export) | **POST** /api/v2/data/exports/vtk-unstructured | Export VTK unstructured meshes
[**get_export**](ExportsApi.md#get_export) | **GET** /api/v2/data/exports/{exportJobId} | Get an export job
[**get_export_file**](ExportsApi.md#get_export_file) | **GET** /api/v2/data/exports/{exportJobId}/file/{fileName} | Download an export&#39;s file


# **create_animated_gif_export**
> ExportJob create_animated_gif_export(animation_export_request, idempotency_key=idempotency_key)

Export an animated GIF

Animated GIFs, zipped, one per variable over the times (IMGExporter), with a duration and looping. The export runs in the background: the answer is the new job (202), state assembling; follow it with GET /api/v2/data/exports/{exportJobId} (or the export-job events of /api/v2/users/me/events) and, once completed, download its file. Every simulation and job the request names must be readable by the caller, and have results. At most 4 of a user's exports run at once. Send an Idempotency-Key to make a retry safe: the same key and body within 24 hours answer the same job (200).

### Example

* OAuth Authentication (openId):
```python
import time
import os
import vcell_client
from vcell_client.models.animation_export_request import AnimationExportRequest
from vcell_client.models.export_job import ExportJob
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
    api_instance = vcell_client.ExportsApi(api_client)
    animation_export_request = vcell_client.AnimationExportRequest() # AnimationExportRequest | 
    idempotency_key = 'idempotency_key_example' # str | Optional. 1 to 200 visible ASCII characters, one per user action: a retry with the same key and body within 24 hours answers the same job instead of starting another. (optional)

    try:
        # Export an animated GIF
        api_response = api_instance.create_animated_gif_export(animation_export_request, idempotency_key=idempotency_key)
        print("The response of ExportsApi->create_animated_gif_export:\n")
        pprint(api_response)
    except Exception as e:
        print("Exception when calling ExportsApi->create_animated_gif_export: %s\n" % e)
```



### Parameters

Name | Type | Description  | Notes
------------- | ------------- | ------------- | -------------
 **animation_export_request** | [**AnimationExportRequest**](AnimationExportRequest.md)|  | 
 **idempotency_key** | **str**| Optional. 1 to 200 visible ASCII characters, one per user action: a retry with the same key and body within 24 hours answers the same job instead of starting another. | [optional] 

### Return type

[**ExportJob**](ExportJob.md)

### Authorization

[openId](../README.md#openId)

### HTTP request headers

 - **Content-Type**: application/json
 - **Accept**: application/json, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
**200** | The job this Idempotency-Key created in the last 24 hours, for the same request. |  * Location - The request&#39;s path, to read it until it is decided. <br>  |
**202** | Accepted: the new job, state assembling. |  * Location - The request&#39;s path, to read it until it is decided. <br>  |
**400** | Problem bad-request: the body is not JSON of this shape. Problem validation-failed: a field is missing (code required) or not valid (code invalid-value), such as the Idempotency-Key; a simulation id (code invalid-id); a time index outside the results&#39; times (code out-of-range); a variable that is neither the results&#39; nor one of the request&#39;s functions (code unknown-name); a selection that cannot be exported (code unsupported-selection); a function that is not valid (code expression-rejected and the other function codes); options that do not fit the path (code invalid-options). |  -  |
**401** | Problem not-authenticated: no valid sign-in. |  -  |
**403** | Problem account-not-linked: the login has no linked VCell account. |  -  |
**404** | Problem not-found: a simulation that does not exist or that the caller cannot read, or a job index outside its jobs (the detail names the field); also when this server does not serve exports (the capabilities list data.exports when it does). Problem no-results: a job without results. |  -  |
**411** | Problem about:blank: the request has no Content-Length (a chunked body); send the body with its length. |  -  |
**413** | Problem request-too-large: a body over 256 KB, or more selections, simulations, jobs or functions than one export takes (code too-many). |  -  |
**415** | Problem about:blank: the body is not application/json. |  -  |
**422** | Problem idempotency-key-reused: the Idempotency-Key was used in the last 24 hours for another request. |  -  |
**426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
**429** | Problem too-many-requests, reason active-exports: the caller already has 4 exports that have not finished; wait for one. |  * Retry-After - Seconds to wait before retrying. <br>  |
**500** | Problem internal-error: unexpected server error. |  -  |
**503** | Problem service-unavailable: the export could not be queued (the job is recorded as failed; retry with a new Idempotency-Key), or storage did not answer in time. |  * Retry-After - Seconds to wait before retrying. <br>  |

[[Back to top]](#) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to Model list]](../README.md#documentation-for-models) [[Back to README]](../README.md)

# **create_csv_export**
> ExportJob create_csv_export(table_export_request, idempotency_key=idempotency_key)

Export tables as CSV

CSV tables, zipped (ASCIIExporter): the variables over the times, at the geometry's selections, slice or full domain, or the particles of a particle run; one table per simulation and job named. Layout required. The export runs in the background: the answer is the new job (202), state assembling; follow it with GET /api/v2/data/exports/{exportJobId} (or the export-job events of /api/v2/users/me/events) and, once completed, download its file. Every simulation and job the request names must be readable by the caller, and have results. At most 4 of a user's exports run at once. Send an Idempotency-Key to make a retry safe: the same key and body within 24 hours answer the same job (200).

### Example

* OAuth Authentication (openId):
```python
import time
import os
import vcell_client
from vcell_client.models.export_job import ExportJob
from vcell_client.models.table_export_request import TableExportRequest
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
    api_instance = vcell_client.ExportsApi(api_client)
    table_export_request = vcell_client.TableExportRequest() # TableExportRequest | 
    idempotency_key = 'idempotency_key_example' # str | Optional. 1 to 200 visible ASCII characters, one per user action: a retry with the same key and body within 24 hours answers the same job instead of starting another. (optional)

    try:
        # Export tables as CSV
        api_response = api_instance.create_csv_export(table_export_request, idempotency_key=idempotency_key)
        print("The response of ExportsApi->create_csv_export:\n")
        pprint(api_response)
    except Exception as e:
        print("Exception when calling ExportsApi->create_csv_export: %s\n" % e)
```



### Parameters

Name | Type | Description  | Notes
------------- | ------------- | ------------- | -------------
 **table_export_request** | [**TableExportRequest**](TableExportRequest.md)|  | 
 **idempotency_key** | **str**| Optional. 1 to 200 visible ASCII characters, one per user action: a retry with the same key and body within 24 hours answers the same job instead of starting another. | [optional] 

### Return type

[**ExportJob**](ExportJob.md)

### Authorization

[openId](../README.md#openId)

### HTTP request headers

 - **Content-Type**: application/json
 - **Accept**: application/json, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
**200** | The job this Idempotency-Key created in the last 24 hours, for the same request. |  * Location - The request&#39;s path, to read it until it is decided. <br>  |
**202** | Accepted: the new job, state assembling. |  * Location - The request&#39;s path, to read it until it is decided. <br>  |
**400** | Problem bad-request: the body is not JSON of this shape. Problem validation-failed: a field is missing (code required) or not valid (code invalid-value), such as the Idempotency-Key; a simulation id (code invalid-id); a time index outside the results&#39; times (code out-of-range); a variable that is neither the results&#39; nor one of the request&#39;s functions (code unknown-name); a selection that cannot be exported (code unsupported-selection); a function that is not valid (code expression-rejected and the other function codes); options that do not fit the path (code invalid-options). |  -  |
**401** | Problem not-authenticated: no valid sign-in. |  -  |
**403** | Problem account-not-linked: the login has no linked VCell account. |  -  |
**404** | Problem not-found: a simulation that does not exist or that the caller cannot read, or a job index outside its jobs (the detail names the field); also when this server does not serve exports (the capabilities list data.exports when it does). Problem no-results: a job without results. |  -  |
**411** | Problem about:blank: the request has no Content-Length (a chunked body); send the body with its length. |  -  |
**413** | Problem request-too-large: a body over 256 KB, or more selections, simulations, jobs or functions than one export takes (code too-many). |  -  |
**415** | Problem about:blank: the body is not application/json. |  -  |
**422** | Problem idempotency-key-reused: the Idempotency-Key was used in the last 24 hours for another request. |  -  |
**426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
**429** | Problem too-many-requests, reason active-exports: the caller already has 4 exports that have not finished; wait for one. |  * Retry-After - Seconds to wait before retrying. <br>  |
**500** | Problem internal-error: unexpected server error. |  -  |
**503** | Problem service-unavailable: the export could not be queued (the job is recorded as failed; retry with a new Idempotency-Key), or storage did not answer in time. |  * Retry-After - Seconds to wait before retrying. <br>  |

[[Back to top]](#) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to Model list]](../README.md#documentation-for-models) [[Back to README]](../README.md)

# **create_gif_export**
> ExportJob create_gif_export(image_export_request, idempotency_key=idempotency_key)

Export images as GIF

GIF images, zipped, one per variable and time, of one job (IMGExporter), at a slice or the full domain, rendered as the request's displays say. No quality. The export runs in the background: the answer is the new job (202), state assembling; follow it with GET /api/v2/data/exports/{exportJobId} (or the export-job events of /api/v2/users/me/events) and, once completed, download its file. Every simulation and job the request names must be readable by the caller, and have results. At most 4 of a user's exports run at once. Send an Idempotency-Key to make a retry safe: the same key and body within 24 hours answer the same job (200).

### Example

* OAuth Authentication (openId):
```python
import time
import os
import vcell_client
from vcell_client.models.export_job import ExportJob
from vcell_client.models.image_export_request import ImageExportRequest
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
    api_instance = vcell_client.ExportsApi(api_client)
    image_export_request = vcell_client.ImageExportRequest() # ImageExportRequest | 
    idempotency_key = 'idempotency_key_example' # str | Optional. 1 to 200 visible ASCII characters, one per user action: a retry with the same key and body within 24 hours answers the same job instead of starting another. (optional)

    try:
        # Export images as GIF
        api_response = api_instance.create_gif_export(image_export_request, idempotency_key=idempotency_key)
        print("The response of ExportsApi->create_gif_export:\n")
        pprint(api_response)
    except Exception as e:
        print("Exception when calling ExportsApi->create_gif_export: %s\n" % e)
```



### Parameters

Name | Type | Description  | Notes
------------- | ------------- | ------------- | -------------
 **image_export_request** | [**ImageExportRequest**](ImageExportRequest.md)|  | 
 **idempotency_key** | **str**| Optional. 1 to 200 visible ASCII characters, one per user action: a retry with the same key and body within 24 hours answers the same job instead of starting another. | [optional] 

### Return type

[**ExportJob**](ExportJob.md)

### Authorization

[openId](../README.md#openId)

### HTTP request headers

 - **Content-Type**: application/json
 - **Accept**: application/json, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
**200** | The job this Idempotency-Key created in the last 24 hours, for the same request. |  * Location - The request&#39;s path, to read it until it is decided. <br>  |
**202** | Accepted: the new job, state assembling. |  * Location - The request&#39;s path, to read it until it is decided. <br>  |
**400** | Problem bad-request: the body is not JSON of this shape. Problem validation-failed: a field is missing (code required) or not valid (code invalid-value), such as the Idempotency-Key; a simulation id (code invalid-id); a time index outside the results&#39; times (code out-of-range); a variable that is neither the results&#39; nor one of the request&#39;s functions (code unknown-name); a selection that cannot be exported (code unsupported-selection); a function that is not valid (code expression-rejected and the other function codes); options that do not fit the path (code invalid-options). |  -  |
**401** | Problem not-authenticated: no valid sign-in. |  -  |
**403** | Problem account-not-linked: the login has no linked VCell account. |  -  |
**404** | Problem not-found: a simulation that does not exist or that the caller cannot read, or a job index outside its jobs (the detail names the field); also when this server does not serve exports (the capabilities list data.exports when it does). Problem no-results: a job without results. |  -  |
**411** | Problem about:blank: the request has no Content-Length (a chunked body); send the body with its length. |  -  |
**413** | Problem request-too-large: a body over 256 KB, or more selections, simulations, jobs or functions than one export takes (code too-many). |  -  |
**415** | Problem about:blank: the body is not application/json. |  -  |
**422** | Problem idempotency-key-reused: the Idempotency-Key was used in the last 24 hours for another request. |  -  |
**426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
**429** | Problem too-many-requests, reason active-exports: the caller already has 4 exports that have not finished; wait for one. |  * Retry-After - Seconds to wait before retrying. <br>  |
**500** | Problem internal-error: unexpected server error. |  -  |
**503** | Problem service-unavailable: the export could not be queued (the job is recorded as failed; retry with a new Idempotency-Key), or storage did not answer in time. |  * Retry-After - Seconds to wait before retrying. <br>  |

[[Back to top]](#) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to Model list]](../README.md#documentation-for-models) [[Back to README]](../README.md)

# **create_hdf5_export**
> ExportJob create_hdf5_export(table_export_request, idempotency_key=idempotency_key)

Export tables as HDF5

An HDF5 file (ASCIIExporter with HDF5 output): as csv, without a layout. The export runs in the background: the answer is the new job (202), state assembling; follow it with GET /api/v2/data/exports/{exportJobId} (or the export-job events of /api/v2/users/me/events) and, once completed, download its file. Every simulation and job the request names must be readable by the caller, and have results. At most 4 of a user's exports run at once. Send an Idempotency-Key to make a retry safe: the same key and body within 24 hours answer the same job (200).

### Example

* OAuth Authentication (openId):
```python
import time
import os
import vcell_client
from vcell_client.models.export_job import ExportJob
from vcell_client.models.table_export_request import TableExportRequest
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
    api_instance = vcell_client.ExportsApi(api_client)
    table_export_request = vcell_client.TableExportRequest() # TableExportRequest | 
    idempotency_key = 'idempotency_key_example' # str | Optional. 1 to 200 visible ASCII characters, one per user action: a retry with the same key and body within 24 hours answers the same job instead of starting another. (optional)

    try:
        # Export tables as HDF5
        api_response = api_instance.create_hdf5_export(table_export_request, idempotency_key=idempotency_key)
        print("The response of ExportsApi->create_hdf5_export:\n")
        pprint(api_response)
    except Exception as e:
        print("Exception when calling ExportsApi->create_hdf5_export: %s\n" % e)
```



### Parameters

Name | Type | Description  | Notes
------------- | ------------- | ------------- | -------------
 **table_export_request** | [**TableExportRequest**](TableExportRequest.md)|  | 
 **idempotency_key** | **str**| Optional. 1 to 200 visible ASCII characters, one per user action: a retry with the same key and body within 24 hours answers the same job instead of starting another. | [optional] 

### Return type

[**ExportJob**](ExportJob.md)

### Authorization

[openId](../README.md#openId)

### HTTP request headers

 - **Content-Type**: application/json
 - **Accept**: application/json, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
**200** | The job this Idempotency-Key created in the last 24 hours, for the same request. |  * Location - The request&#39;s path, to read it until it is decided. <br>  |
**202** | Accepted: the new job, state assembling. |  * Location - The request&#39;s path, to read it until it is decided. <br>  |
**400** | Problem bad-request: the body is not JSON of this shape. Problem validation-failed: a field is missing (code required) or not valid (code invalid-value), such as the Idempotency-Key; a simulation id (code invalid-id); a time index outside the results&#39; times (code out-of-range); a variable that is neither the results&#39; nor one of the request&#39;s functions (code unknown-name); a selection that cannot be exported (code unsupported-selection); a function that is not valid (code expression-rejected and the other function codes); options that do not fit the path (code invalid-options). |  -  |
**401** | Problem not-authenticated: no valid sign-in. |  -  |
**403** | Problem account-not-linked: the login has no linked VCell account. |  -  |
**404** | Problem not-found: a simulation that does not exist or that the caller cannot read, or a job index outside its jobs (the detail names the field); also when this server does not serve exports (the capabilities list data.exports when it does). Problem no-results: a job without results. |  -  |
**411** | Problem about:blank: the request has no Content-Length (a chunked body); send the body with its length. |  -  |
**413** | Problem request-too-large: a body over 256 KB, or more selections, simulations, jobs or functions than one export takes (code too-many). |  -  |
**415** | Problem about:blank: the body is not application/json. |  -  |
**422** | Problem idempotency-key-reused: the Idempotency-Key was used in the last 24 hours for another request. |  -  |
**426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
**429** | Problem too-many-requests, reason active-exports: the caller already has 4 exports that have not finished; wait for one. |  * Retry-After - Seconds to wait before retrying. <br>  |
**500** | Problem internal-error: unexpected server error. |  -  |
**503** | Problem service-unavailable: the export could not be queued (the job is recorded as failed; retry with a new Idempotency-Key), or storage did not answer in time. |  * Retry-After - Seconds to wait before retrying. <br>  |

[[Back to top]](#) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to Model list]](../README.md#documentation-for-models) [[Back to README]](../README.md)

# **create_jpeg_export**
> ExportJob create_jpeg_export(image_export_request, idempotency_key=idempotency_key)

Export images as JPEG

JPEG images, zipped, as gif, with a quality. The export runs in the background: the answer is the new job (202), state assembling; follow it with GET /api/v2/data/exports/{exportJobId} (or the export-job events of /api/v2/users/me/events) and, once completed, download its file. Every simulation and job the request names must be readable by the caller, and have results. At most 4 of a user's exports run at once. Send an Idempotency-Key to make a retry safe: the same key and body within 24 hours answer the same job (200).

### Example

* OAuth Authentication (openId):
```python
import time
import os
import vcell_client
from vcell_client.models.export_job import ExportJob
from vcell_client.models.image_export_request import ImageExportRequest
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
    api_instance = vcell_client.ExportsApi(api_client)
    image_export_request = vcell_client.ImageExportRequest() # ImageExportRequest | 
    idempotency_key = 'idempotency_key_example' # str | Optional. 1 to 200 visible ASCII characters, one per user action: a retry with the same key and body within 24 hours answers the same job instead of starting another. (optional)

    try:
        # Export images as JPEG
        api_response = api_instance.create_jpeg_export(image_export_request, idempotency_key=idempotency_key)
        print("The response of ExportsApi->create_jpeg_export:\n")
        pprint(api_response)
    except Exception as e:
        print("Exception when calling ExportsApi->create_jpeg_export: %s\n" % e)
```



### Parameters

Name | Type | Description  | Notes
------------- | ------------- | ------------- | -------------
 **image_export_request** | [**ImageExportRequest**](ImageExportRequest.md)|  | 
 **idempotency_key** | **str**| Optional. 1 to 200 visible ASCII characters, one per user action: a retry with the same key and body within 24 hours answers the same job instead of starting another. | [optional] 

### Return type

[**ExportJob**](ExportJob.md)

### Authorization

[openId](../README.md#openId)

### HTTP request headers

 - **Content-Type**: application/json
 - **Accept**: application/json, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
**200** | The job this Idempotency-Key created in the last 24 hours, for the same request. |  * Location - The request&#39;s path, to read it until it is decided. <br>  |
**202** | Accepted: the new job, state assembling. |  * Location - The request&#39;s path, to read it until it is decided. <br>  |
**400** | Problem bad-request: the body is not JSON of this shape. Problem validation-failed: a field is missing (code required) or not valid (code invalid-value), such as the Idempotency-Key; a simulation id (code invalid-id); a time index outside the results&#39; times (code out-of-range); a variable that is neither the results&#39; nor one of the request&#39;s functions (code unknown-name); a selection that cannot be exported (code unsupported-selection); a function that is not valid (code expression-rejected and the other function codes); options that do not fit the path (code invalid-options). |  -  |
**401** | Problem not-authenticated: no valid sign-in. |  -  |
**403** | Problem account-not-linked: the login has no linked VCell account. |  -  |
**404** | Problem not-found: a simulation that does not exist or that the caller cannot read, or a job index outside its jobs (the detail names the field); also when this server does not serve exports (the capabilities list data.exports when it does). Problem no-results: a job without results. |  -  |
**411** | Problem about:blank: the request has no Content-Length (a chunked body); send the body with its length. |  -  |
**413** | Problem request-too-large: a body over 256 KB, or more selections, simulations, jobs or functions than one export takes (code too-many). |  -  |
**415** | Problem about:blank: the body is not application/json. |  -  |
**422** | Problem idempotency-key-reused: the Idempotency-Key was used in the last 24 hours for another request. |  -  |
**426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
**429** | Problem too-many-requests, reason active-exports: the caller already has 4 exports that have not finished; wait for one. |  * Retry-After - Seconds to wait before retrying. <br>  |
**500** | Problem internal-error: unexpected server error. |  -  |
**503** | Problem service-unavailable: the export could not be queued (the job is recorded as failed; retry with a new Idempotency-Key), or storage did not answer in time. |  * Retry-After - Seconds to wait before retrying. <br>  |

[[Back to top]](#) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to Model list]](../README.md#documentation-for-models) [[Back to README]](../README.md)

# **create_n5_export**
> ExportJob create_n5_export(n5_dataset_export_request, idempotency_key=idempotency_key)

Export an N5 dataset

An N5 dataset of one job (N5Exporter), with a compression, a dataset name and the sub-volume names. It is read in place at the job's n5 location, never downloaded. The export runs in the background: the answer is the new job (202), state assembling; follow it with GET /api/v2/data/exports/{exportJobId} (or the export-job events of /api/v2/users/me/events) and, once completed, download its file. Every simulation and job the request names must be readable by the caller, and have results. At most 4 of a user's exports run at once. Send an Idempotency-Key to make a retry safe: the same key and body within 24 hours answer the same job (200).

### Example

* OAuth Authentication (openId):
```python
import time
import os
import vcell_client
from vcell_client.models.export_job import ExportJob
from vcell_client.models.n5_dataset_export_request import N5DatasetExportRequest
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
    api_instance = vcell_client.ExportsApi(api_client)
    n5_dataset_export_request = vcell_client.N5DatasetExportRequest() # N5DatasetExportRequest | 
    idempotency_key = 'idempotency_key_example' # str | Optional. 1 to 200 visible ASCII characters, one per user action: a retry with the same key and body within 24 hours answers the same job instead of starting another. (optional)

    try:
        # Export an N5 dataset
        api_response = api_instance.create_n5_export(n5_dataset_export_request, idempotency_key=idempotency_key)
        print("The response of ExportsApi->create_n5_export:\n")
        pprint(api_response)
    except Exception as e:
        print("Exception when calling ExportsApi->create_n5_export: %s\n" % e)
```



### Parameters

Name | Type | Description  | Notes
------------- | ------------- | ------------- | -------------
 **n5_dataset_export_request** | [**N5DatasetExportRequest**](N5DatasetExportRequest.md)|  | 
 **idempotency_key** | **str**| Optional. 1 to 200 visible ASCII characters, one per user action: a retry with the same key and body within 24 hours answers the same job instead of starting another. | [optional] 

### Return type

[**ExportJob**](ExportJob.md)

### Authorization

[openId](../README.md#openId)

### HTTP request headers

 - **Content-Type**: application/json
 - **Accept**: application/json, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
**200** | The job this Idempotency-Key created in the last 24 hours, for the same request. |  * Location - The request&#39;s path, to read it until it is decided. <br>  |
**202** | Accepted: the new job, state assembling. |  * Location - The request&#39;s path, to read it until it is decided. <br>  |
**400** | Problem bad-request: the body is not JSON of this shape. Problem validation-failed: a field is missing (code required) or not valid (code invalid-value), such as the Idempotency-Key; a simulation id (code invalid-id); a time index outside the results&#39; times (code out-of-range); a variable that is neither the results&#39; nor one of the request&#39;s functions (code unknown-name); a selection that cannot be exported (code unsupported-selection); a function that is not valid (code expression-rejected and the other function codes); options that do not fit the path (code invalid-options). |  -  |
**401** | Problem not-authenticated: no valid sign-in. |  -  |
**403** | Problem account-not-linked: the login has no linked VCell account. |  -  |
**404** | Problem not-found: a simulation that does not exist or that the caller cannot read, or a job index outside its jobs (the detail names the field); also when this server does not serve exports (the capabilities list data.exports when it does). Problem no-results: a job without results. |  -  |
**411** | Problem about:blank: the request has no Content-Length (a chunked body); send the body with its length. |  -  |
**413** | Problem request-too-large: a body over 256 KB, or more selections, simulations, jobs or functions than one export takes (code too-many). |  -  |
**415** | Problem about:blank: the body is not application/json. |  -  |
**422** | Problem idempotency-key-reused: the Idempotency-Key was used in the last 24 hours for another request. |  -  |
**426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
**429** | Problem too-many-requests, reason active-exports: the caller already has 4 exports that have not finished; wait for one. |  * Retry-After - Seconds to wait before retrying. <br>  |
**500** | Problem internal-error: unexpected server error. |  -  |
**503** | Problem service-unavailable: the export could not be queued (the job is recorded as failed; retry with a new Idempotency-Key), or storage did not answer in time. |  * Retry-After - Seconds to wait before retrying. <br>  |

[[Back to top]](#) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to Model list]](../README.md#documentation-for-models) [[Back to README]](../README.md)

# **create_nrrd_export**
> ExportJob create_nrrd_export(volume_export_request, idempotency_key=idempotency_key)

Export NRRD volumes

NRRD volumes, zipped (RasterExporter), with a geometry (slice or full with an axis), a layout and a separate header or not. The export runs in the background: the answer is the new job (202), state assembling; follow it with GET /api/v2/data/exports/{exportJobId} (or the export-job events of /api/v2/users/me/events) and, once completed, download its file. Every simulation and job the request names must be readable by the caller, and have results. At most 4 of a user's exports run at once. Send an Idempotency-Key to make a retry safe: the same key and body within 24 hours answer the same job (200).

### Example

* OAuth Authentication (openId):
```python
import time
import os
import vcell_client
from vcell_client.models.export_job import ExportJob
from vcell_client.models.volume_export_request import VolumeExportRequest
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
    api_instance = vcell_client.ExportsApi(api_client)
    volume_export_request = vcell_client.VolumeExportRequest() # VolumeExportRequest | 
    idempotency_key = 'idempotency_key_example' # str | Optional. 1 to 200 visible ASCII characters, one per user action: a retry with the same key and body within 24 hours answers the same job instead of starting another. (optional)

    try:
        # Export NRRD volumes
        api_response = api_instance.create_nrrd_export(volume_export_request, idempotency_key=idempotency_key)
        print("The response of ExportsApi->create_nrrd_export:\n")
        pprint(api_response)
    except Exception as e:
        print("Exception when calling ExportsApi->create_nrrd_export: %s\n" % e)
```



### Parameters

Name | Type | Description  | Notes
------------- | ------------- | ------------- | -------------
 **volume_export_request** | [**VolumeExportRequest**](VolumeExportRequest.md)|  | 
 **idempotency_key** | **str**| Optional. 1 to 200 visible ASCII characters, one per user action: a retry with the same key and body within 24 hours answers the same job instead of starting another. | [optional] 

### Return type

[**ExportJob**](ExportJob.md)

### Authorization

[openId](../README.md#openId)

### HTTP request headers

 - **Content-Type**: application/json
 - **Accept**: application/json, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
**200** | The job this Idempotency-Key created in the last 24 hours, for the same request. |  * Location - The request&#39;s path, to read it until it is decided. <br>  |
**202** | Accepted: the new job, state assembling. |  * Location - The request&#39;s path, to read it until it is decided. <br>  |
**400** | Problem bad-request: the body is not JSON of this shape. Problem validation-failed: a field is missing (code required) or not valid (code invalid-value), such as the Idempotency-Key; a simulation id (code invalid-id); a time index outside the results&#39; times (code out-of-range); a variable that is neither the results&#39; nor one of the request&#39;s functions (code unknown-name); a selection that cannot be exported (code unsupported-selection); a function that is not valid (code expression-rejected and the other function codes); options that do not fit the path (code invalid-options). |  -  |
**401** | Problem not-authenticated: no valid sign-in. |  -  |
**403** | Problem account-not-linked: the login has no linked VCell account. |  -  |
**404** | Problem not-found: a simulation that does not exist or that the caller cannot read, or a job index outside its jobs (the detail names the field); also when this server does not serve exports (the capabilities list data.exports when it does). Problem no-results: a job without results. |  -  |
**411** | Problem about:blank: the request has no Content-Length (a chunked body); send the body with its length. |  -  |
**413** | Problem request-too-large: a body over 256 KB, or more selections, simulations, jobs or functions than one export takes (code too-many). |  -  |
**415** | Problem about:blank: the body is not application/json. |  -  |
**422** | Problem idempotency-key-reused: the Idempotency-Key was used in the last 24 hours for another request. |  -  |
**426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
**429** | Problem too-many-requests, reason active-exports: the caller already has 4 exports that have not finished; wait for one. |  * Retry-After - Seconds to wait before retrying. <br>  |
**500** | Problem internal-error: unexpected server error. |  -  |
**503** | Problem service-unavailable: the export could not be queued (the job is recorded as failed; retry with a new Idempotency-Key), or storage did not answer in time. |  * Retry-After - Seconds to wait before retrying. <br>  |

[[Back to top]](#) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to Model list]](../README.md#documentation-for-models) [[Back to README]](../README.md)

# **create_ply_export**
> ExportJob create_ply_export(volume_export_request, idempotency_key=idempotency_key)

Export PLY surfaces

PLY surfaces with textures, zipped (RasterExporter), of one job, with one display per variable. The export runs in the background: the answer is the new job (202), state assembling; follow it with GET /api/v2/data/exports/{exportJobId} (or the export-job events of /api/v2/users/me/events) and, once completed, download its file. Every simulation and job the request names must be readable by the caller, and have results. At most 4 of a user's exports run at once. Send an Idempotency-Key to make a retry safe: the same key and body within 24 hours answer the same job (200).

### Example

* OAuth Authentication (openId):
```python
import time
import os
import vcell_client
from vcell_client.models.export_job import ExportJob
from vcell_client.models.volume_export_request import VolumeExportRequest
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
    api_instance = vcell_client.ExportsApi(api_client)
    volume_export_request = vcell_client.VolumeExportRequest() # VolumeExportRequest | 
    idempotency_key = 'idempotency_key_example' # str | Optional. 1 to 200 visible ASCII characters, one per user action: a retry with the same key and body within 24 hours answers the same job instead of starting another. (optional)

    try:
        # Export PLY surfaces
        api_response = api_instance.create_ply_export(volume_export_request, idempotency_key=idempotency_key)
        print("The response of ExportsApi->create_ply_export:\n")
        pprint(api_response)
    except Exception as e:
        print("Exception when calling ExportsApi->create_ply_export: %s\n" % e)
```



### Parameters

Name | Type | Description  | Notes
------------- | ------------- | ------------- | -------------
 **volume_export_request** | [**VolumeExportRequest**](VolumeExportRequest.md)|  | 
 **idempotency_key** | **str**| Optional. 1 to 200 visible ASCII characters, one per user action: a retry with the same key and body within 24 hours answers the same job instead of starting another. | [optional] 

### Return type

[**ExportJob**](ExportJob.md)

### Authorization

[openId](../README.md#openId)

### HTTP request headers

 - **Content-Type**: application/json
 - **Accept**: application/json, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
**200** | The job this Idempotency-Key created in the last 24 hours, for the same request. |  * Location - The request&#39;s path, to read it until it is decided. <br>  |
**202** | Accepted: the new job, state assembling. |  * Location - The request&#39;s path, to read it until it is decided. <br>  |
**400** | Problem bad-request: the body is not JSON of this shape. Problem validation-failed: a field is missing (code required) or not valid (code invalid-value), such as the Idempotency-Key; a simulation id (code invalid-id); a time index outside the results&#39; times (code out-of-range); a variable that is neither the results&#39; nor one of the request&#39;s functions (code unknown-name); a selection that cannot be exported (code unsupported-selection); a function that is not valid (code expression-rejected and the other function codes); options that do not fit the path (code invalid-options). |  -  |
**401** | Problem not-authenticated: no valid sign-in. |  -  |
**403** | Problem account-not-linked: the login has no linked VCell account. |  -  |
**404** | Problem not-found: a simulation that does not exist or that the caller cannot read, or a job index outside its jobs (the detail names the field); also when this server does not serve exports (the capabilities list data.exports when it does). Problem no-results: a job without results. |  -  |
**411** | Problem about:blank: the request has no Content-Length (a chunked body); send the body with its length. |  -  |
**413** | Problem request-too-large: a body over 256 KB, or more selections, simulations, jobs or functions than one export takes (code too-many). |  -  |
**415** | Problem about:blank: the body is not application/json. |  -  |
**422** | Problem idempotency-key-reused: the Idempotency-Key was used in the last 24 hours for another request. |  -  |
**426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
**429** | Problem too-many-requests, reason active-exports: the caller already has 4 exports that have not finished; wait for one. |  * Retry-After - Seconds to wait before retrying. <br>  |
**500** | Problem internal-error: unexpected server error. |  -  |
**503** | Problem service-unavailable: the export could not be queued (the job is recorded as failed; retry with a new Idempotency-Key), or storage did not answer in time. |  * Retry-After - Seconds to wait before retrying. <br>  |

[[Back to top]](#) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to Model list]](../README.md#documentation-for-models) [[Back to README]](../README.md)

# **create_quicktime_export**
> ExportJob create_quicktime_export(animation_export_request, idempotency_key=idempotency_key)

Export a QuickTime movie

QuickTime movies (IMGExporter), with a duration, a quality and QTVR. The export runs in the background: the answer is the new job (202), state assembling; follow it with GET /api/v2/data/exports/{exportJobId} (or the export-job events of /api/v2/users/me/events) and, once completed, download its file. Every simulation and job the request names must be readable by the caller, and have results. At most 4 of a user's exports run at once. Send an Idempotency-Key to make a retry safe: the same key and body within 24 hours answer the same job (200).

### Example

* OAuth Authentication (openId):
```python
import time
import os
import vcell_client
from vcell_client.models.animation_export_request import AnimationExportRequest
from vcell_client.models.export_job import ExportJob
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
    api_instance = vcell_client.ExportsApi(api_client)
    animation_export_request = vcell_client.AnimationExportRequest() # AnimationExportRequest | 
    idempotency_key = 'idempotency_key_example' # str | Optional. 1 to 200 visible ASCII characters, one per user action: a retry with the same key and body within 24 hours answers the same job instead of starting another. (optional)

    try:
        # Export a QuickTime movie
        api_response = api_instance.create_quicktime_export(animation_export_request, idempotency_key=idempotency_key)
        print("The response of ExportsApi->create_quicktime_export:\n")
        pprint(api_response)
    except Exception as e:
        print("Exception when calling ExportsApi->create_quicktime_export: %s\n" % e)
```



### Parameters

Name | Type | Description  | Notes
------------- | ------------- | ------------- | -------------
 **animation_export_request** | [**AnimationExportRequest**](AnimationExportRequest.md)|  | 
 **idempotency_key** | **str**| Optional. 1 to 200 visible ASCII characters, one per user action: a retry with the same key and body within 24 hours answers the same job instead of starting another. | [optional] 

### Return type

[**ExportJob**](ExportJob.md)

### Authorization

[openId](../README.md#openId)

### HTTP request headers

 - **Content-Type**: application/json
 - **Accept**: application/json, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
**200** | The job this Idempotency-Key created in the last 24 hours, for the same request. |  * Location - The request&#39;s path, to read it until it is decided. <br>  |
**202** | Accepted: the new job, state assembling. |  * Location - The request&#39;s path, to read it until it is decided. <br>  |
**400** | Problem bad-request: the body is not JSON of this shape. Problem validation-failed: a field is missing (code required) or not valid (code invalid-value), such as the Idempotency-Key; a simulation id (code invalid-id); a time index outside the results&#39; times (code out-of-range); a variable that is neither the results&#39; nor one of the request&#39;s functions (code unknown-name); a selection that cannot be exported (code unsupported-selection); a function that is not valid (code expression-rejected and the other function codes); options that do not fit the path (code invalid-options). |  -  |
**401** | Problem not-authenticated: no valid sign-in. |  -  |
**403** | Problem account-not-linked: the login has no linked VCell account. |  -  |
**404** | Problem not-found: a simulation that does not exist or that the caller cannot read, or a job index outside its jobs (the detail names the field); also when this server does not serve exports (the capabilities list data.exports when it does). Problem no-results: a job without results. |  -  |
**411** | Problem about:blank: the request has no Content-Length (a chunked body); send the body with its length. |  -  |
**413** | Problem request-too-large: a body over 256 KB, or more selections, simulations, jobs or functions than one export takes (code too-many). |  -  |
**415** | Problem about:blank: the body is not application/json. |  -  |
**422** | Problem idempotency-key-reused: the Idempotency-Key was used in the last 24 hours for another request. |  -  |
**426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
**429** | Problem too-many-requests, reason active-exports: the caller already has 4 exports that have not finished; wait for one. |  * Retry-After - Seconds to wait before retrying. <br>  |
**500** | Problem internal-error: unexpected server error. |  -  |
**503** | Problem service-unavailable: the export could not be queued (the job is recorded as failed; retry with a new Idempotency-Key), or storage did not answer in time. |  * Retry-After - Seconds to wait before retrying. <br>  |

[[Back to top]](#) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to Model list]](../README.md#documentation-for-models) [[Back to README]](../README.md)

# **create_ucd_export**
> ExportJob create_ucd_export(volume_export_request, idempotency_key=idempotency_key)

Export UCD meshes

UCD meshes with values, zipped (RasterExporter), of one job; nothing beyond the shared fields. The export runs in the background: the answer is the new job (202), state assembling; follow it with GET /api/v2/data/exports/{exportJobId} (or the export-job events of /api/v2/users/me/events) and, once completed, download its file. Every simulation and job the request names must be readable by the caller, and have results. At most 4 of a user's exports run at once. Send an Idempotency-Key to make a retry safe: the same key and body within 24 hours answer the same job (200).

### Example

* OAuth Authentication (openId):
```python
import time
import os
import vcell_client
from vcell_client.models.export_job import ExportJob
from vcell_client.models.volume_export_request import VolumeExportRequest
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
    api_instance = vcell_client.ExportsApi(api_client)
    volume_export_request = vcell_client.VolumeExportRequest() # VolumeExportRequest | 
    idempotency_key = 'idempotency_key_example' # str | Optional. 1 to 200 visible ASCII characters, one per user action: a retry with the same key and body within 24 hours answers the same job instead of starting another. (optional)

    try:
        # Export UCD meshes
        api_response = api_instance.create_ucd_export(volume_export_request, idempotency_key=idempotency_key)
        print("The response of ExportsApi->create_ucd_export:\n")
        pprint(api_response)
    except Exception as e:
        print("Exception when calling ExportsApi->create_ucd_export: %s\n" % e)
```



### Parameters

Name | Type | Description  | Notes
------------- | ------------- | ------------- | -------------
 **volume_export_request** | [**VolumeExportRequest**](VolumeExportRequest.md)|  | 
 **idempotency_key** | **str**| Optional. 1 to 200 visible ASCII characters, one per user action: a retry with the same key and body within 24 hours answers the same job instead of starting another. | [optional] 

### Return type

[**ExportJob**](ExportJob.md)

### Authorization

[openId](../README.md#openId)

### HTTP request headers

 - **Content-Type**: application/json
 - **Accept**: application/json, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
**200** | The job this Idempotency-Key created in the last 24 hours, for the same request. |  * Location - The request&#39;s path, to read it until it is decided. <br>  |
**202** | Accepted: the new job, state assembling. |  * Location - The request&#39;s path, to read it until it is decided. <br>  |
**400** | Problem bad-request: the body is not JSON of this shape. Problem validation-failed: a field is missing (code required) or not valid (code invalid-value), such as the Idempotency-Key; a simulation id (code invalid-id); a time index outside the results&#39; times (code out-of-range); a variable that is neither the results&#39; nor one of the request&#39;s functions (code unknown-name); a selection that cannot be exported (code unsupported-selection); a function that is not valid (code expression-rejected and the other function codes); options that do not fit the path (code invalid-options). |  -  |
**401** | Problem not-authenticated: no valid sign-in. |  -  |
**403** | Problem account-not-linked: the login has no linked VCell account. |  -  |
**404** | Problem not-found: a simulation that does not exist or that the caller cannot read, or a job index outside its jobs (the detail names the field); also when this server does not serve exports (the capabilities list data.exports when it does). Problem no-results: a job without results. |  -  |
**411** | Problem about:blank: the request has no Content-Length (a chunked body); send the body with its length. |  -  |
**413** | Problem request-too-large: a body over 256 KB, or more selections, simulations, jobs or functions than one export takes (code too-many). |  -  |
**415** | Problem about:blank: the body is not application/json. |  -  |
**422** | Problem idempotency-key-reused: the Idempotency-Key was used in the last 24 hours for another request. |  -  |
**426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
**429** | Problem too-many-requests, reason active-exports: the caller already has 4 exports that have not finished; wait for one. |  * Retry-After - Seconds to wait before retrying. <br>  |
**500** | Problem internal-error: unexpected server error. |  -  |
**503** | Problem service-unavailable: the export could not be queued (the job is recorded as failed; retry with a new Idempotency-Key), or storage did not answer in time. |  * Retry-After - Seconds to wait before retrying. <br>  |

[[Back to top]](#) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to Model list]](../README.md#documentation-for-models) [[Back to README]](../README.md)

# **create_vtk_image_export**
> ExportJob create_vtk_image_export(volume_export_request, idempotency_key=idempotency_key)

Export VTK image data

VTK image data, zipped (RasterExporter), of one job; nothing beyond the shared fields. The export runs in the background: the answer is the new job (202), state assembling; follow it with GET /api/v2/data/exports/{exportJobId} (or the export-job events of /api/v2/users/me/events) and, once completed, download its file. Every simulation and job the request names must be readable by the caller, and have results. At most 4 of a user's exports run at once. Send an Idempotency-Key to make a retry safe: the same key and body within 24 hours answer the same job (200).

### Example

* OAuth Authentication (openId):
```python
import time
import os
import vcell_client
from vcell_client.models.export_job import ExportJob
from vcell_client.models.volume_export_request import VolumeExportRequest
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
    api_instance = vcell_client.ExportsApi(api_client)
    volume_export_request = vcell_client.VolumeExportRequest() # VolumeExportRequest | 
    idempotency_key = 'idempotency_key_example' # str | Optional. 1 to 200 visible ASCII characters, one per user action: a retry with the same key and body within 24 hours answers the same job instead of starting another. (optional)

    try:
        # Export VTK image data
        api_response = api_instance.create_vtk_image_export(volume_export_request, idempotency_key=idempotency_key)
        print("The response of ExportsApi->create_vtk_image_export:\n")
        pprint(api_response)
    except Exception as e:
        print("Exception when calling ExportsApi->create_vtk_image_export: %s\n" % e)
```



### Parameters

Name | Type | Description  | Notes
------------- | ------------- | ------------- | -------------
 **volume_export_request** | [**VolumeExportRequest**](VolumeExportRequest.md)|  | 
 **idempotency_key** | **str**| Optional. 1 to 200 visible ASCII characters, one per user action: a retry with the same key and body within 24 hours answers the same job instead of starting another. | [optional] 

### Return type

[**ExportJob**](ExportJob.md)

### Authorization

[openId](../README.md#openId)

### HTTP request headers

 - **Content-Type**: application/json
 - **Accept**: application/json, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
**200** | The job this Idempotency-Key created in the last 24 hours, for the same request. |  * Location - The request&#39;s path, to read it until it is decided. <br>  |
**202** | Accepted: the new job, state assembling. |  * Location - The request&#39;s path, to read it until it is decided. <br>  |
**400** | Problem bad-request: the body is not JSON of this shape. Problem validation-failed: a field is missing (code required) or not valid (code invalid-value), such as the Idempotency-Key; a simulation id (code invalid-id); a time index outside the results&#39; times (code out-of-range); a variable that is neither the results&#39; nor one of the request&#39;s functions (code unknown-name); a selection that cannot be exported (code unsupported-selection); a function that is not valid (code expression-rejected and the other function codes); options that do not fit the path (code invalid-options). |  -  |
**401** | Problem not-authenticated: no valid sign-in. |  -  |
**403** | Problem account-not-linked: the login has no linked VCell account. |  -  |
**404** | Problem not-found: a simulation that does not exist or that the caller cannot read, or a job index outside its jobs (the detail names the field); also when this server does not serve exports (the capabilities list data.exports when it does). Problem no-results: a job without results. |  -  |
**411** | Problem about:blank: the request has no Content-Length (a chunked body); send the body with its length. |  -  |
**413** | Problem request-too-large: a body over 256 KB, or more selections, simulations, jobs or functions than one export takes (code too-many). |  -  |
**415** | Problem about:blank: the body is not application/json. |  -  |
**422** | Problem idempotency-key-reused: the Idempotency-Key was used in the last 24 hours for another request. |  -  |
**426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
**429** | Problem too-many-requests, reason active-exports: the caller already has 4 exports that have not finished; wait for one. |  * Retry-After - Seconds to wait before retrying. <br>  |
**500** | Problem internal-error: unexpected server error. |  -  |
**503** | Problem service-unavailable: the export could not be queued (the job is recorded as failed; retry with a new Idempotency-Key), or storage did not answer in time. |  * Retry-After - Seconds to wait before retrying. <br>  |

[[Back to top]](#) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to Model list]](../README.md#documentation-for-models) [[Back to README]](../README.md)

# **create_vtk_unstructured_export**
> ExportJob create_vtk_unstructured_export(volume_export_request, idempotency_key=idempotency_key)

Export VTK unstructured meshes

VTK unstructured meshes, zipped (RasterExporter), of one job; nothing beyond the shared fields. The export runs in the background: the answer is the new job (202), state assembling; follow it with GET /api/v2/data/exports/{exportJobId} (or the export-job events of /api/v2/users/me/events) and, once completed, download its file. Every simulation and job the request names must be readable by the caller, and have results. At most 4 of a user's exports run at once. Send an Idempotency-Key to make a retry safe: the same key and body within 24 hours answer the same job (200).

### Example

* OAuth Authentication (openId):
```python
import time
import os
import vcell_client
from vcell_client.models.export_job import ExportJob
from vcell_client.models.volume_export_request import VolumeExportRequest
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
    api_instance = vcell_client.ExportsApi(api_client)
    volume_export_request = vcell_client.VolumeExportRequest() # VolumeExportRequest | 
    idempotency_key = 'idempotency_key_example' # str | Optional. 1 to 200 visible ASCII characters, one per user action: a retry with the same key and body within 24 hours answers the same job instead of starting another. (optional)

    try:
        # Export VTK unstructured meshes
        api_response = api_instance.create_vtk_unstructured_export(volume_export_request, idempotency_key=idempotency_key)
        print("The response of ExportsApi->create_vtk_unstructured_export:\n")
        pprint(api_response)
    except Exception as e:
        print("Exception when calling ExportsApi->create_vtk_unstructured_export: %s\n" % e)
```



### Parameters

Name | Type | Description  | Notes
------------- | ------------- | ------------- | -------------
 **volume_export_request** | [**VolumeExportRequest**](VolumeExportRequest.md)|  | 
 **idempotency_key** | **str**| Optional. 1 to 200 visible ASCII characters, one per user action: a retry with the same key and body within 24 hours answers the same job instead of starting another. | [optional] 

### Return type

[**ExportJob**](ExportJob.md)

### Authorization

[openId](../README.md#openId)

### HTTP request headers

 - **Content-Type**: application/json
 - **Accept**: application/json, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
**200** | The job this Idempotency-Key created in the last 24 hours, for the same request. |  * Location - The request&#39;s path, to read it until it is decided. <br>  |
**202** | Accepted: the new job, state assembling. |  * Location - The request&#39;s path, to read it until it is decided. <br>  |
**400** | Problem bad-request: the body is not JSON of this shape. Problem validation-failed: a field is missing (code required) or not valid (code invalid-value), such as the Idempotency-Key; a simulation id (code invalid-id); a time index outside the results&#39; times (code out-of-range); a variable that is neither the results&#39; nor one of the request&#39;s functions (code unknown-name); a selection that cannot be exported (code unsupported-selection); a function that is not valid (code expression-rejected and the other function codes); options that do not fit the path (code invalid-options). |  -  |
**401** | Problem not-authenticated: no valid sign-in. |  -  |
**403** | Problem account-not-linked: the login has no linked VCell account. |  -  |
**404** | Problem not-found: a simulation that does not exist or that the caller cannot read, or a job index outside its jobs (the detail names the field); also when this server does not serve exports (the capabilities list data.exports when it does). Problem no-results: a job without results. |  -  |
**411** | Problem about:blank: the request has no Content-Length (a chunked body); send the body with its length. |  -  |
**413** | Problem request-too-large: a body over 256 KB, or more selections, simulations, jobs or functions than one export takes (code too-many). |  -  |
**415** | Problem about:blank: the body is not application/json. |  -  |
**422** | Problem idempotency-key-reused: the Idempotency-Key was used in the last 24 hours for another request. |  -  |
**426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
**429** | Problem too-many-requests, reason active-exports: the caller already has 4 exports that have not finished; wait for one. |  * Retry-After - Seconds to wait before retrying. <br>  |
**500** | Problem internal-error: unexpected server error. |  -  |
**503** | Problem service-unavailable: the export could not be queued (the job is recorded as failed; retry with a new Idempotency-Key), or storage did not answer in time. |  * Retry-After - Seconds to wait before retrying. <br>  |

[[Back to top]](#) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to Model list]](../README.md#documentation-for-models) [[Back to README]](../README.md)

# **get_export**
> ExportJob get_export(export_job_id, if_none_match=if_none_match)

Get an export job

Returns one of the caller's export jobs: its state, progress and, once completed, its file (or N5 location). Only the job's creator can read it. The ETag changes whenever the job does; send it back in If-None-Match to get 304 while it has not changed.

### Example

* OAuth Authentication (openId):
```python
import time
import os
import vcell_client
from vcell_client.models.export_job import ExportJob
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
    api_instance = vcell_client.ExportsApi(api_client)
    export_job_id = '4611686018427387904' # str | The job's id, as X1 answered it.
    if_none_match = '\"51be0f9a2c7d4e18\"' # str | The ETag of a copy the caller already has; 304 if it has not changed since. (optional)

    try:
        # Get an export job
        api_response = api_instance.get_export(export_job_id, if_none_match=if_none_match)
        print("The response of ExportsApi->get_export:\n")
        pprint(api_response)
    except Exception as e:
        print("Exception when calling ExportsApi->get_export: %s\n" % e)
```



### Parameters

Name | Type | Description  | Notes
------------- | ------------- | ------------- | -------------
 **export_job_id** | **str**| The job&#39;s id, as X1 answered it. | 
 **if_none_match** | **str**| The ETag of a copy the caller already has; 304 if it has not changed since. | [optional] 

### Return type

[**ExportJob**](ExportJob.md)

### Authorization

[openId](../README.md#openId)

### HTTP request headers

 - **Content-Type**: Not defined
 - **Accept**: application/json, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
**200** | The job. |  * ETag - Identifies the version of the content returned (see the operation). <br>  * Cache-Control - private, no-cache: revalidate before reuse. <br>  |
**304** | Not modified: If-None-Match names the current version. |  * ETag - Identifies the version of the content returned (see the operation). <br>  * Cache-Control - private, no-cache: revalidate before reuse. <br>  |
**401** | Problem not-authenticated: no valid sign-in. |  -  |
**403** | Problem account-not-linked: the login has no linked VCell account. |  -  |
**404** | Problem not-found: no job of the caller&#39;s has this id (another user&#39;s job, an admin&#39;s included, is not found either); also when this server does not serve exports. |  -  |
**426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
**500** | Problem internal-error: unexpected server error. |  -  |

[[Back to top]](#) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to Model list]](../README.md#documentation-for-models) [[Back to README]](../README.md)

# **get_export_file**
> bytearray get_export_file(export_job_id, file_name, if_none_match=if_none_match, if_range=if_range, range=range)

Download an export's file

Returns a completed export's file (its name is the job's file.fileName), with its media type and Content-Disposition: attachment. One byte range may be asked for with Range (206). Only the job's creator can download it, and only while they can still read every simulation the export read. Files are removed 30 days after completion (then 410). An N5 export has no file (404): it is read at its n5 location.

### Example

* OAuth Authentication (openId):
```python
import time
import os
import vcell_client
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
    api_instance = vcell_client.ExportsApi(api_client)
    export_job_id = '4611686018427387904' # str | The job's id.
    file_name = 'SimID_301234567_0__exported.zip' # str | The job's file name (file.fileName).
    if_none_match = 'if_none_match_example' # str | The ETag of a copy the caller already has; 304 if it has not changed since. (optional)
    if_range = 'if_range_example' # str | With Range: the ETag the range must belong to; another version gets the whole file. (optional)
    range = 'bytes=0-1048575' # str | One byte range: bytes=first-last, bytes=first- or bytes=-suffixLength. Several ranges, or one that is not valid, get the whole file. (optional)

    try:
        # Download an export's file
        api_response = api_instance.get_export_file(export_job_id, file_name, if_none_match=if_none_match, if_range=if_range, range=range)
        print("The response of ExportsApi->get_export_file:\n")
        pprint(api_response)
    except Exception as e:
        print("Exception when calling ExportsApi->get_export_file: %s\n" % e)
```



### Parameters

Name | Type | Description  | Notes
------------- | ------------- | ------------- | -------------
 **export_job_id** | **str**| The job&#39;s id. | 
 **file_name** | **str**| The job&#39;s file name (file.fileName). | 
 **if_none_match** | **str**| The ETag of a copy the caller already has; 304 if it has not changed since. | [optional] 
 **if_range** | **str**| With Range: the ETag the range must belong to; another version gets the whole file. | [optional] 
 **range** | **str**| One byte range: bytes&#x3D;first-last, bytes&#x3D;first- or bytes&#x3D;-suffixLength. Several ranges, or one that is not valid, get the whole file. | [optional] 

### Return type

**bytearray**

### Authorization

[openId](../README.md#openId)

### HTTP request headers

 - **Content-Type**: Not defined
 - **Accept**: application/zip, application/x-hdf5, video/quicktime, image/gif, image/jpeg, application/octet-stream, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
**200** | The file. |  * ETag - Identifies the version of the content returned (see the operation). <br>  * Cache-Control - private, no-cache: revalidate before reuse. <br>  * Accept-Ranges - bytes. <br>  * Content-Disposition - attachment, with the file name. <br>  |
**206** | The byte range Range asked for. |  * Content-Range - bytes */size. <br>  * ETag - Identifies the version of the content returned (see the operation). <br>  |
**304** | Not modified: If-None-Match names the file&#39;s current version. |  * ETag - Identifies the version of the content returned (see the operation). <br>  |
**401** | Problem not-authenticated: no valid sign-in. |  -  |
**403** | Problem account-not-linked: the login has no linked VCell account. |  -  |
**404** | Problem not-found: no job of the caller&#39;s has this id, the file name is not the job&#39;s, the job is an N5 export, or a simulation it read is no longer readable by the caller; also when this server does not serve exports. |  -  |
**409** | Problem not-complete: the export has not completed (or failed). |  -  |
**410** | Problem export-expired: the file was removed after its retention time; export again. |  -  |
**416** | Problem about:blank: the range starts past the file&#39;s end. |  * Content-Range - bytes */size. <br>  |
**426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
**500** | Problem internal-error: unexpected server error. |  -  |
**503** | Problem service-unavailable: storage did not answer in time. |  * Retry-After - Seconds to wait before retrying. <br>  |

[[Back to top]](#) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to Model list]](../README.md#documentation-for-models) [[Back to README]](../README.md)

