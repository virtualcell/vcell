# vcell_client.SimulationDataApi

All URIs are relative to *https://vcell.cam.uchc.edu*

Method | HTTP request | Description
------------- | ------------- | -------------
[**get_chombo_mesh_file**](SimulationDataApi.md#get_chombo_mesh_file) | **GET** /api/v2/data/simulations/{simulationId}/jobs/{jobIndex}/meshes/{meshId}/chombo-file | Get the mesh file of a job&#39;s Chombo results
[**get_dataset_info**](SimulationDataApi.md#get_dataset_info) | **GET** /api/v2/data/simulations/{simulationId}/jobs/{jobIndex}/info | Get the metadata of one job&#39;s results
[**get_fenics_bundle_file**](SimulationDataApi.md#get_fenics_bundle_file) | **GET** /api/v2/data/simulations/{simulationId}/jobs/{jobIndex}/fenics-bundle/file | Get one file of a job&#39;s FEniCSx results bundle
[**get_field_data_field_values**](SimulationDataApi.md#get_field_data_field_values) | **GET** /api/v2/data/field-data/{fieldDataId}/field-values | Get the values of one field data variable at one saved time
[**get_field_data_info**](SimulationDataApi.md#get_field_data_info) | **GET** /api/v2/data/field-data/{fieldDataId}/info | Get the metadata of one field data set
[**get_field_data_mesh**](SimulationDataApi.md#get_field_data_mesh) | **GET** /api/v2/data/field-data/{fieldDataId}/meshes/{meshId} | Get the structure of one mesh of a field data set
[**get_field_data_mesh_membrane_elements**](SimulationDataApi.md#get_field_data_mesh_membrane_elements) | **GET** /api/v2/data/field-data/{fieldDataId}/meshes/{meshId}/membrane-elements | Get the membrane element table of a field data mesh
[**get_field_data_mesh_volume_elements**](SimulationDataApi.md#get_field_data_mesh_volume_elements) | **GET** /api/v2/data/field-data/{fieldDataId}/meshes/{meshId}/volume-elements | Get the volume element table of a field data mesh
[**get_field_values**](SimulationDataApi.md#get_field_values) | **GET** /api/v2/data/simulations/{simulationId}/jobs/{jobIndex}/field-values | Get the values of one variable at one saved time
[**get_langevin_site_ids**](SimulationDataApi.md#get_langevin_site_ids) | **GET** /api/v2/data/simulations/{simulationId}/jobs/{jobIndex}/langevin-trajectory/site-ids | Get the names of a SpringSaLaD trajectory&#39;s sites
[**get_langevin_trajectory**](SimulationDataApi.md#get_langevin_trajectory) | **GET** /api/v2/data/simulations/{simulationId}/jobs/{jobIndex}/langevin-trajectory | Get a SpringSaLaD run&#39;s trajectory file
[**get_mesh**](SimulationDataApi.md#get_mesh) | **GET** /api/v2/data/simulations/{simulationId}/jobs/{jobIndex}/meshes/{meshId} | Get the structure of one mesh of a job&#39;s results
[**get_mesh_membrane_elements**](SimulationDataApi.md#get_mesh_membrane_elements) | **GET** /api/v2/data/simulations/{simulationId}/jobs/{jobIndex}/meshes/{meshId}/membrane-elements | Get the membrane element table of a mesh
[**get_mesh_volume_elements**](SimulationDataApi.md#get_mesh_volume_elements) | **GET** /api/v2/data/simulations/{simulationId}/jobs/{jobIndex}/meshes/{meshId}/volume-elements | Get the volume element table of a mesh
[**get_nfsim_species**](SimulationDataApi.md#get_nfsim_species) | **GET** /api/v2/data/simulations/{simulationId}/jobs/{jobIndex}/nfsim-species | Get an NFSim run&#39;s species at its end
[**get_non_spatial_table**](SimulationDataApi.md#get_non_spatial_table) | **GET** /api/v2/data/simulations/{simulationId}/jobs/{jobIndex}/tables/{table} | Get a table of a job&#39;s non-spatial results
[**get_particles**](SimulationDataApi.md#get_particles) | **GET** /api/v2/data/simulations/{simulationId}/jobs/{jobIndex}/particles | Get the particle positions at one saved time
[**get_post_processing_image**](SimulationDataApi.md#get_post_processing_image) | **GET** /api/v2/data/simulations/{simulationId}/jobs/{jobIndex}/post-processing/images/{variable} | Get a post-processing image at one post-processing time
[**get_post_processing_info**](SimulationDataApi.md#get_post_processing_info) | **GET** /api/v2/data/simulations/{simulationId}/jobs/{jobIndex}/post-processing | Get a job&#39;s post-processing results: times, statistics, images
[**get_vtu_field_values**](SimulationDataApi.md#get_vtu_field_values) | **GET** /api/v2/data/simulations/{simulationId}/jobs/{jobIndex}/vtu/field-values | Get the values of one VTU variable at one saved time
[**get_vtu_meshes**](SimulationDataApi.md#get_vtu_meshes) | **GET** /api/v2/data/simulations/{simulationId}/jobs/{jobIndex}/vtu/meshes | Get a job&#39;s VTU meshes at one saved time
[**get_vtu_variables**](SimulationDataApi.md#get_vtu_variables) | **GET** /api/v2/data/simulations/{simulationId}/jobs/{jobIndex}/vtu/variables | Get the variables of a job&#39;s VTU meshes
[**query_fenics_bundle_files**](SimulationDataApi.md#query_fenics_bundle_files) | **POST** /api/v2/data/simulations/{simulationId}/jobs/{jobIndex}/fenics-bundle/files/query | Get several files of a job&#39;s FEniCSx results bundle
[**query_fenics_bundle_located_samples**](SimulationDataApi.md#query_fenics_bundle_located_samples) | **POST** /api/v2/data/simulations/{simulationId}/jobs/{jobIndex}/fenics-bundle/located-samples/query | Locate points in a job&#39;s moving FEniCSx mesh row by row
[**query_fenics_bundle_samples**](SimulationDataApi.md#query_fenics_bundle_samples) | **POST** /api/v2/data/simulations/{simulationId}/jobs/{jobIndex}/fenics-bundle/samples/query | Get some values of some arrays of a job&#39;s FEniCSx results bundle
[**query_field_data_field_values**](SimulationDataApi.md#query_field_data_field_values) | **POST** /api/v2/data/field-data/{fieldDataId}/field-values/query | Get the values of one field data variable at one saved time, with functions of the caller&#39;s own
[**query_field_data_line_scan**](SimulationDataApi.md#query_field_data_line_scan) | **POST** /api/v2/data/field-data/{fieldDataId}/line-scan/query | Get the values of field data along a sampled curve at one saved time
[**query_field_data_region_statistics**](SimulationDataApi.md#query_field_data_region_statistics) | **POST** /api/v2/data/field-data/{fieldDataId}/region-statistics/query | Get statistics of field data element regions over saved times
[**query_field_data_time_series**](SimulationDataApi.md#query_field_data_time_series) | **POST** /api/v2/data/field-data/{fieldDataId}/time-series/query | Get the values of field data at element indexes over saved times
[**query_field_values**](SimulationDataApi.md#query_field_values) | **POST** /api/v2/data/simulations/{simulationId}/jobs/{jobIndex}/field-values/query | Get the values of one variable at one saved time, with functions of the caller&#39;s own
[**query_line_scan**](SimulationDataApi.md#query_line_scan) | **POST** /api/v2/data/simulations/{simulationId}/jobs/{jobIndex}/line-scan/query | Get the values along a sampled curve at one saved time
[**query_post_processing_time_series**](SimulationDataApi.md#query_post_processing_time_series) | **POST** /api/v2/data/simulations/{simulationId}/jobs/{jobIndex}/post-processing/time-series/query | Get post-processing image values at pixels over post-processing times
[**query_region_statistics**](SimulationDataApi.md#query_region_statistics) | **POST** /api/v2/data/simulations/{simulationId}/jobs/{jobIndex}/region-statistics/query | Get statistics of element regions over saved times
[**query_time_series**](SimulationDataApi.md#query_time_series) | **POST** /api/v2/data/simulations/{simulationId}/jobs/{jobIndex}/time-series/query | Get the values at element indexes over saved times


# **get_chombo_mesh_file**
> bytearray get_chombo_mesh_file(simulation_id, job_index, mesh_id, if_none_match=if_none_match)

Get the mesh file of a job's Chombo results

**Transitional (RPC-shaped).** Temporary port of RPC D5 `getMesh` (Chombo meshes) for the 2027-01-05 RPC-free desktop cutover; not the final shape of this API. Do not copy this shape or add capabilities to it; see the style guide §0, \"Transitional RPC-shaped operations\".  Returns the Chombo results' mesh file (.mesh.hdf5) unchanged, as application/x-hdf5, for the desktop to read with VCell's own Chombo mesh reader (docs/api-v2-3d-viewer-data-design.md VD-4): the Chombo mesh getMesh does not serve. The format is the retired Chombo solver's. Files over the server's size limit are 413. Readable by whoever can read the dataset's info. The ETag depends on the file's size and modification time; send it back in If-None-Match to get 304 while it has not changed.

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
    api_instance = vcell_client.SimulationDataApi(api_client)
    simulation_id = '301234567' # str | The simulation.
    job_index = '0' # str | The job's index, from 0: its parameter scan point.
    mesh_id = '0' # str | The mesh, as the dataset's info lists it (meshes[].meshId); opaque.
    if_none_match = '\"9a1c44e0b7d2f315\"' # str | The ETag of a copy the caller already has; 304 if the file has not changed since. (optional)

    try:
        # Get the mesh file of a job's Chombo results
        api_response = api_instance.get_chombo_mesh_file(simulation_id, job_index, mesh_id, if_none_match=if_none_match)
        print("The response of SimulationDataApi->get_chombo_mesh_file:\n")
        pprint(api_response)
    except Exception as e:
        print("Exception when calling SimulationDataApi->get_chombo_mesh_file: %s\n" % e)
```



### Parameters

Name | Type | Description  | Notes
------------- | ------------- | ------------- | -------------
 **simulation_id** | **str**| The simulation. | 
 **job_index** | **str**| The job&#39;s index, from 0: its parameter scan point. | 
 **mesh_id** | **str**| The mesh, as the dataset&#39;s info lists it (meshes[].meshId); opaque. | 
 **if_none_match** | **str**| The ETag of a copy the caller already has; 304 if the file has not changed since. | [optional] 

### Return type

**bytearray**

### Authorization

[openId](../README.md#openId)

### HTTP request headers

 - **Content-Type**: Not defined
 - **Accept**: application/x-hdf5, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
**200** | The mesh file&#39;s bytes. |  * ETag - Identifies the version of the content returned (see the operation). <br>  * Cache-Control - private, no-cache: revalidate before reuse. <br>  |
**304** | Not modified: If-None-Match names the file&#39;s current version. |  * ETag - Identifies the version of the content returned (see the operation). <br>  * Cache-Control - private, no-cache: revalidate before reuse. <br>  |
**400** | Problem validation-failed: the simulation id is not a number, or the job index not a non-negative whole number (errors[] code invalid-id); the results are not Chombo results (code unsupported-format). |  -  |
**401** | Problem not-authenticated: a token was sent but is invalid or expired, or this server does not allow anonymous data reads and the caller is anonymous or its login has no linked VCell account. |  * WWW-Authenticate - Bearer <br>  |
**403** | Problem forbidden: a token was sent for a login linked to more than one VCell account. |  -  |
**404** | Problem not-found: no such simulation, not one the caller can read, no such job index, no such mesh, or no mesh file. Problem no-results: the simulation has no results for this job yet (it has not run, or has written nothing readable yet). While a run of the simulation is active this can turn into results: ask again later; it does not mean the run failed. |  -  |
**413** | Problem too-large: the file is larger than one response may carry. Also when a caller who is not signed in (no token, or a login with no linked VCell account) asks for more than this server reads for such callers at once: sign in. |  -  |
**426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
**429** | Problem too-many-requests: an anonymous caller (no token, or a login with no linked VCell account) is over its share of this server, per client address: a burst of requests, a rate a second or an hour, or a number of requests at once. The limits are this server&#39;s settings (per server instance; heavier requests cost more). The member &#39;reason&#39; says which: rate, hourly or concurrency. Wait Retry-After seconds and retry, or sign in, which removes these limits. |  * Retry-After - Seconds to wait before retrying. <br>  |
**500** | Problem internal-error: unexpected server error. |  -  |
**503** | Problem service-unavailable: simulation storage did not answer in time or is busy, or the server is reading too much data now. Retry after the Retry-After header&#39;s seconds. Also when this server&#39;s capacity for anonymous callers is full (sign in, or retry after Retry-After seconds). |  * Retry-After - Seconds to wait before retrying. <br>  |

[[Back to top]](#) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to Model list]](../README.md#documentation-for-models) [[Back to README]](../README.md)

# **get_dataset_info**
> DatasetInfo get_dataset_info(simulation_id, job_index, if_none_match=if_none_match)

Get the metadata of one job's results

Returns the metadata of the results of one job of a simulation (one point of its parameter scan): the saved times, the variables and the functions stored with the results, and which other outputs exist. The simulation may be the one whose results are wanted or the one that holds them (a simulation saved as equivalent to an earlier one reads that one's results until it is run itself). Readable by whoever can read a document version that links the simulation, or a simulation of the same owner that inherits its results: its owner, administrators, members of a group such a document is shared with, and anyone, without signing in, when such a document is public (on servers that allow anonymous data reads). A login with no linked VCell account is treated as anonymous. Anyone else gets 404 (not-found), as for a simulation that does not exist. The response's ETag is its resultsVersion; send it back in If-None-Match to get 304 while the results have not changed (a running simulation's results change with every saved time).

### Example

* OAuth Authentication (openId):
```python
import time
import os
import vcell_client
from vcell_client.models.dataset_info import DatasetInfo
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
    api_instance = vcell_client.SimulationDataApi(api_client)
    simulation_id = '301234567' # str | The simulation.
    job_index = '0' # str | The job's index, from 0: its parameter scan point.
    if_none_match = '\"4f9c2a17e0b3d685\"' # str | The ETag of a copy the caller already has; 304 if the results have not changed since. (optional)

    try:
        # Get the metadata of one job's results
        api_response = api_instance.get_dataset_info(simulation_id, job_index, if_none_match=if_none_match)
        print("The response of SimulationDataApi->get_dataset_info:\n")
        pprint(api_response)
    except Exception as e:
        print("Exception when calling SimulationDataApi->get_dataset_info: %s\n" % e)
```



### Parameters

Name | Type | Description  | Notes
------------- | ------------- | ------------- | -------------
 **simulation_id** | **str**| The simulation. | 
 **job_index** | **str**| The job&#39;s index, from 0: its parameter scan point. | 
 **if_none_match** | **str**| The ETag of a copy the caller already has; 304 if the results have not changed since. | [optional] 

### Return type

[**DatasetInfo**](DatasetInfo.md)

### Authorization

[openId](../README.md#openId)

### HTTP request headers

 - **Content-Type**: Not defined
 - **Accept**: application/json, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
**200** | The dataset&#39;s metadata. |  * ETag - Identifies the version of the content returned (see the operation). <br>  * Cache-Control - private, no-cache: revalidate before reuse. <br>  |
**304** | Not modified: If-None-Match names the results&#39; current version. |  * ETag - Identifies the version of the content returned (see the operation). <br>  * Cache-Control - private, no-cache: revalidate before reuse. <br>  |
**400** | Problem validation-failed: the simulation id is not a number, or the job index not a non-negative whole number (errors[] code invalid-id). |  -  |
**401** | Problem not-authenticated: a token was sent but is invalid or expired, or this server does not allow anonymous data reads and the caller is anonymous or its login has no linked VCell account (signing in again does not help such a login). |  * WWW-Authenticate - Bearer <br>  |
**403** | Problem forbidden: a token was sent for a login linked to more than one VCell account. (A login with no linked account reads as anonymous.) |  -  |
**404** | Problem not-found: no such simulation, not one the caller can read, or no such job index. Problem no-results: the simulation has no results for this job yet (it has not run, or has written nothing readable yet). While a run of the simulation is active this can turn into results: ask again later; it does not mean the run failed. |  -  |
**426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
**429** | Problem too-many-requests: an anonymous caller (no token, or a login with no linked VCell account) is over its share of this server, per client address: a burst of requests, a rate a second or an hour, or a number of requests at once. The limits are this server&#39;s settings (per server instance; heavier requests cost more). The member &#39;reason&#39; says which: rate, hourly or concurrency. Wait Retry-After seconds and retry, or sign in, which removes these limits. |  * Retry-After - Seconds to wait before retrying. <br>  |
**500** | Problem internal-error: unexpected server error. |  -  |
**503** | Problem service-unavailable: simulation storage did not answer in time, or is busy. Retry after the Retry-After header&#39;s seconds. Also when this server&#39;s capacity for anonymous callers is full (sign in, or retry after Retry-After seconds). |  * Retry-After - Seconds to wait before retrying. <br>  |

[[Back to top]](#) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to Model list]](../README.md#documentation-for-models) [[Back to README]](../README.md)

# **get_fenics_bundle_file**
> bytearray get_fenics_bundle_file(simulation_id, job_index, path, if_none_match=if_none_match)

Get one file of a job's FEniCSx results bundle

**Transitional (RPC-shaped).** Temporary port of RPC D9 `getFenicsBundleFile` for the 2027-01-05 RPC-free desktop cutover; not the final shape of this API. Do not copy this shape or add capabilities to it; see the style guide §0, \"Transitional RPC-shaped operations\".  Returns one file of a job's FEniCSx results bundle, by its path relative to the bundle, its bytes unchanged: a .vtu mesh as application/xml, the bundle's .zattrs, .zarray and .zgroup metadata as application/json, anything else (zlib-compressed array chunks) as application/octet-stream. A file the bundle does not have (yet) is 404 not-found: normal for a chunk a running solver has not written. Files over the server's size limit are 413. Readable by whoever can read the dataset's info. The ETag depends on the file's size and modification time: a written chunk never changes, while the bundle's manifest changes as a run writes. Desktop transport: the bundle's layout is the FEniCSx solver's, not a stable public contract; it may change with the solver.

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
    api_instance = vcell_client.SimulationDataApi(api_client)
    simulation_id = '301234567' # str | The simulation.
    job_index = '0' # str | The job's index, from 0: its parameter scan point.
    path = 'cyto/u/3.0' # str | The file's path relative to the bundle, such as cyto/u/3.0 or .zattrs.
    if_none_match = '\"51be0f9a2c7d4e18\"' # str | The ETag of a copy the caller already has; 304 if the file has not changed since. (optional)

    try:
        # Get one file of a job's FEniCSx results bundle
        api_response = api_instance.get_fenics_bundle_file(simulation_id, job_index, path, if_none_match=if_none_match)
        print("The response of SimulationDataApi->get_fenics_bundle_file:\n")
        pprint(api_response)
    except Exception as e:
        print("Exception when calling SimulationDataApi->get_fenics_bundle_file: %s\n" % e)
```



### Parameters

Name | Type | Description  | Notes
------------- | ------------- | ------------- | -------------
 **simulation_id** | **str**| The simulation. | 
 **job_index** | **str**| The job&#39;s index, from 0: its parameter scan point. | 
 **path** | **str**| The file&#39;s path relative to the bundle, such as cyto/u/3.0 or .zattrs. | 
 **if_none_match** | **str**| The ETag of a copy the caller already has; 304 if the file has not changed since. | [optional] 

### Return type

**bytearray**

### Authorization

[openId](../README.md#openId)

### HTTP request headers

 - **Content-Type**: Not defined
 - **Accept**: application/octet-stream, application/xml, application/json, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
**200** | The file&#39;s bytes. |  * ETag - Identifies the version of the content returned (see the operation). <br>  * Cache-Control - private, no-cache: revalidate before reuse. <br>  |
**304** | Not modified: If-None-Match names the file&#39;s current version. |  * ETag - Identifies the version of the content returned (see the operation). <br>  * Cache-Control - private, no-cache: revalidate before reuse. <br>  |
**400** | Problem validation-failed: an id in the path is not valid (code invalid-id); path is missing (code required); path is sent more than once, is not a plain path relative to the bundle, escapes it or is not a regular file of it (code invalid-value); the results are not FEniCSx results (code unsupported-format). |  -  |
**401** | Problem not-authenticated: a token was sent but is invalid or expired, or this server does not allow anonymous data reads and the caller is anonymous or its login has no linked VCell account. |  * WWW-Authenticate - Bearer <br>  |
**403** | Problem forbidden: a token was sent for a login linked to more than one VCell account. |  -  |
**404** | Problem not-found: no such simulation, not one the caller can read, or no such job index. Problem no-results: the simulation has no results for this job yet (it has not run, or has written nothing readable yet). While a run of the simulation is active this can turn into results: ask again later; it does not mean the run failed. Problem not-found also when the bundle has no such file (yet). |  -  |
**413** | Problem too-large: the file is larger than one response may carry. Also when a caller who is not signed in (no token, or a login with no linked VCell account) asks for more than this server reads for such callers at once: sign in. |  -  |
**426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
**429** | Problem too-many-requests: an anonymous caller (no token, or a login with no linked VCell account) is over its share of this server, per client address: a burst of requests, a rate a second or an hour, or a number of requests at once. The limits are this server&#39;s settings (per server instance; heavier requests cost more). The member &#39;reason&#39; says which: rate, hourly or concurrency. Wait Retry-After seconds and retry, or sign in, which removes these limits. |  * Retry-After - Seconds to wait before retrying. <br>  |
**500** | Problem internal-error: unexpected server error, such as a file that cannot be read. |  -  |
**503** | Problem service-unavailable: simulation storage did not answer in time or is busy, or the server is reading too much data now. Retry after the Retry-After header&#39;s seconds. Also when this server&#39;s capacity for anonymous callers is full (sign in, or retry after Retry-After seconds). |  * Retry-After - Seconds to wait before retrying. <br>  |

[[Back to top]](#) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to Model list]](../README.md#documentation-for-models) [[Back to README]](../README.md)

# **get_field_data_field_values**
> FieldValues get_field_data_field_values(field_data_id, time_index, variable, subdomain=subdomain, if_none_match=if_none_match)

Get the values of one field data variable at one saved time

Returns the values of one variable of a field data set at one saved time, as getFieldValues returns a job's: one value per element of the variable's kind, in element index order, or, with subdomain, only that compartment's or membrane's elements. A value is missing (null in JSON, a cleared validity bit in Arrow) outside the variable's domain and where no value was stored. As an Arrow IPC stream (one float64 column 'value'; the schema metadata carries vcell.variable, vcell.kind, vcell.domain, vcell.timeIndex, vcell.time, vcell.meshId, vcell.subdomain, vcell.valuesVersion and vcell.rowCount, which a reader must check) or as JSON, up to the JSON limit of values (413 above it). The variable may be a function stored with the field data, evaluated as getFieldValues evaluates a stored function; queryFieldDataFieldValues takes functions of the caller's own. Readable by the field data's owner and administrators only; anyone else, anonymous callers included, gets 404 (not-found), as for field data that does not exist. The ETag is the valuesVersion, which also depends on the subdomain and the representation; send it back in If-None-Match to get 304 while the values have not changed. Format: with no Accept header, or JSON and the Arrow stream at equal quality, the answer is JSON. A client that reads Arrow should send Accept: application/vnd.apache.arrow.stream alone (or rank JSON lower, for example application/json;q=0.5).

### Example

* OAuth Authentication (openId):
```python
import time
import os
import vcell_client
from vcell_client.models.field_values import FieldValues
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
    api_instance = vcell_client.SimulationDataApi(api_client)
    field_data_id = '301234568' # str | The field data set.
    time_index = 0 # int | The saved time: an index into the field data's info.times, from 0.
    variable = 'channel0' # str | The variable, as the field data's info lists it (variables[].name).
    subdomain = 'cyt' # str | Only the elements of this compartment (a volume variable) or membrane (a membrane variable), as the mesh names them; omit it for the whole mesh. (optional)
    if_none_match = '\"51be0f9a2c7d4e18\"' # str | The ETag of a copy the caller already has; 304 if the values have not changed since. (optional)

    try:
        # Get the values of one field data variable at one saved time
        api_response = api_instance.get_field_data_field_values(field_data_id, time_index, variable, subdomain=subdomain, if_none_match=if_none_match)
        print("The response of SimulationDataApi->get_field_data_field_values:\n")
        pprint(api_response)
    except Exception as e:
        print("Exception when calling SimulationDataApi->get_field_data_field_values: %s\n" % e)
```



### Parameters

Name | Type | Description  | Notes
------------- | ------------- | ------------- | -------------
 **field_data_id** | **str**| The field data set. | 
 **time_index** | **int**| The saved time: an index into the field data&#39;s info.times, from 0. | 
 **variable** | **str**| The variable, as the field data&#39;s info lists it (variables[].name). | 
 **subdomain** | **str**| Only the elements of this compartment (a volume variable) or membrane (a membrane variable), as the mesh names them; omit it for the whole mesh. | [optional] 
 **if_none_match** | **str**| The ETag of a copy the caller already has; 304 if the values have not changed since. | [optional] 

### Return type

[**FieldValues**](FieldValues.md)

### Authorization

[openId](../README.md#openId)

### HTTP request headers

 - **Content-Type**: Not defined
 - **Accept**: application/json, application/vnd.apache.arrow.stream, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
**200** | The values. |  * ETag - Identifies the version of the content returned (see the operation). <br>  * Cache-Control - private, no-cache: revalidate before reuse. <br>  |
**304** | Not modified: If-None-Match names the values&#39; current version. |  * ETag - Identifies the version of the content returned (see the operation). <br>  * Cache-Control - private, no-cache: revalidate before reuse. <br>  |
**400** | Problem validation-failed: the field data id is not a number (code invalid-id); variable or timeIndex is missing (code required); timeIndex is not a whole number, subdomain is empty, or a parameter is sent more than once (code invalid-value); timeIndex is not an index into the field data&#39;s times (code out-of-range); the field data has no such variable or stored function, or no such subdomain (code unknown-name); the subdomain is a membrane for a volume variable or a compartment for a membrane variable (code wrong-domain); a post-processing or contour variable (code unsupported-variable). |  -  |
**401** | Problem not-authenticated: as for the field data&#39;s info. |  * WWW-Authenticate - Bearer <br>  |
**403** | Problem forbidden: as for the field data&#39;s info. |  -  |
**404** | Problem not-found: no such field data, or not field data the caller can read. Problem no-results: the field data&#39;s files are missing. |  -  |
**406** | Problem about:blank: neither JSON nor the Arrow stream is acceptable. |  -  |
**413** | Problem too-large: the JSON form would have more values than its limit (ask for application/vnd.apache.arrow.stream, or for one subdomain), or the field more values than one response may carry. |  -  |
**426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
**429** | Problem too-many-requests: an anonymous caller (no token, or a login with no linked VCell account) is over its share of this server, per client address: a burst of requests, a rate a second or an hour, or a number of requests at once. The limits are this server&#39;s settings (per server instance; heavier requests cost more). The member &#39;reason&#39; says which: rate, hourly or concurrency. Wait Retry-After seconds and retry, or sign in, which removes these limits. |  * Retry-After - Seconds to wait before retrying. <br>  |
**500** | Problem internal-error: unexpected server error, such as stored values that cannot be read or a stored function that cannot be evaluated. |  -  |
**503** | Problem service-unavailable: simulation storage did not answer in time or is busy, or the server is reading too much data now. Retry after the Retry-After header&#39;s seconds. Also when this server&#39;s capacity for anonymous callers is full (sign in, or retry after Retry-After seconds). |  * Retry-After - Seconds to wait before retrying. <br>  |

[[Back to top]](#) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to Model list]](../README.md#documentation-for-models) [[Back to README]](../README.md)

# **get_field_data_info**
> DatasetInfo get_field_data_info(field_data_id, if_none_match=if_none_match)

Get the metadata of one field data set

Returns the metadata of a field data set, as getDatasetInfo returns a job's: its saved times, its variables and its mesh. simulationId and dataSimulationId are the field data id, jobIndex is 0, resultsFinal is true. The functions stored with the field data are listed (field data copied from a simulation's results has that simulation's; field data made from an image has none). Readable by the field data's owner and administrators only; anyone else, anonymous callers included, gets 404 (not-found), as for field data that does not exist. The response's ETag is its resultsVersion; send it back in If-None-Match to get 304 while the field data has not changed.

### Example

* OAuth Authentication (openId):
```python
import time
import os
import vcell_client
from vcell_client.models.dataset_info import DatasetInfo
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
    api_instance = vcell_client.SimulationDataApi(api_client)
    field_data_id = '301234568' # str | The field data set.
    if_none_match = '\"4f9c2a17e0b3d685\"' # str | The ETag of a copy the caller already has; 304 if the field data has not changed since. (optional)

    try:
        # Get the metadata of one field data set
        api_response = api_instance.get_field_data_info(field_data_id, if_none_match=if_none_match)
        print("The response of SimulationDataApi->get_field_data_info:\n")
        pprint(api_response)
    except Exception as e:
        print("Exception when calling SimulationDataApi->get_field_data_info: %s\n" % e)
```



### Parameters

Name | Type | Description  | Notes
------------- | ------------- | ------------- | -------------
 **field_data_id** | **str**| The field data set. | 
 **if_none_match** | **str**| The ETag of a copy the caller already has; 304 if the field data has not changed since. | [optional] 

### Return type

[**DatasetInfo**](DatasetInfo.md)

### Authorization

[openId](../README.md#openId)

### HTTP request headers

 - **Content-Type**: Not defined
 - **Accept**: application/json, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
**200** | The field data&#39;s metadata. |  * ETag - Identifies the version of the content returned (see the operation). <br>  * Cache-Control - private, no-cache: revalidate before reuse. <br>  |
**304** | Not modified: If-None-Match names the field data&#39;s current version. |  * ETag - Identifies the version of the content returned (see the operation). <br>  * Cache-Control - private, no-cache: revalidate before reuse. <br>  |
**400** | Problem validation-failed: the field data id is not a number (errors[] code invalid-id). |  -  |
**401** | Problem not-authenticated: a token was sent but is invalid or expired, or this server does not allow anonymous data reads and the caller is anonymous or its login has no linked VCell account. |  * WWW-Authenticate - Bearer <br>  |
**403** | Problem forbidden: a token was sent for a login linked to more than one VCell account. |  -  |
**404** | Problem not-found: no such field data, or not field data the caller can read (only its owner and administrators can). Problem no-results: the field data&#39;s files are missing. |  -  |
**426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
**429** | Problem too-many-requests: an anonymous caller (no token, or a login with no linked VCell account) is over its share of this server, per client address: a burst of requests, a rate a second or an hour, or a number of requests at once. The limits are this server&#39;s settings (per server instance; heavier requests cost more). The member &#39;reason&#39; says which: rate, hourly or concurrency. Wait Retry-After seconds and retry, or sign in, which removes these limits. |  * Retry-After - Seconds to wait before retrying. <br>  |
**500** | Problem internal-error: unexpected server error. |  -  |
**503** | Problem service-unavailable: simulation storage did not answer in time, or is busy. Retry after the Retry-After header&#39;s seconds. Also when this server&#39;s capacity for anonymous callers is full (sign in, or retry after Retry-After seconds). |  * Retry-After - Seconds to wait before retrying. <br>  |

[[Back to top]](#) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to Model list]](../README.md#documentation-for-models) [[Back to README]](../README.md)

# **get_field_data_mesh**
> Mesh get_field_data_mesh(field_data_id, mesh_id, if_none_match=if_none_match)

Get the structure of one mesh of a field data set

Returns one mesh of a field data set, as its info lists them (meshes), as getMesh returns a job's: its grid, its volume and membrane regions, and the compartments and membranes they belong to. Readable by the field data's owner and administrators only; anyone else, anonymous callers included, gets 404 (not-found), as for field data that does not exist. The ETag is the meshVersion; send it back in If-None-Match to get 304 while the mesh has not changed.

### Example

* OAuth Authentication (openId):
```python
import time
import os
import vcell_client
from vcell_client.models.mesh import Mesh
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
    api_instance = vcell_client.SimulationDataApi(api_client)
    field_data_id = '301234568' # str | The field data set.
    mesh_id = '0' # str | The mesh, as the field data's info lists it (meshes[].meshId); opaque.
    if_none_match = '\"9a1c44e0b7d2f315\"' # str | The ETag of a copy the caller already has; 304 if the mesh has not changed since. (optional)

    try:
        # Get the structure of one mesh of a field data set
        api_response = api_instance.get_field_data_mesh(field_data_id, mesh_id, if_none_match=if_none_match)
        print("The response of SimulationDataApi->get_field_data_mesh:\n")
        pprint(api_response)
    except Exception as e:
        print("Exception when calling SimulationDataApi->get_field_data_mesh: %s\n" % e)
```



### Parameters

Name | Type | Description  | Notes
------------- | ------------- | ------------- | -------------
 **field_data_id** | **str**| The field data set. | 
 **mesh_id** | **str**| The mesh, as the field data&#39;s info lists it (meshes[].meshId); opaque. | 
 **if_none_match** | **str**| The ETag of a copy the caller already has; 304 if the mesh has not changed since. | [optional] 

### Return type

[**Mesh**](Mesh.md)

### Authorization

[openId](../README.md#openId)

### HTTP request headers

 - **Content-Type**: Not defined
 - **Accept**: application/json, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
**200** | The mesh&#39;s structure. |  * ETag - Identifies the version of the content returned (see the operation). <br>  * Cache-Control - private, no-cache: revalidate before reuse. <br>  |
**304** | Not modified: If-None-Match names the mesh&#39;s current version. |  * ETag - Identifies the version of the content returned (see the operation). <br>  * Cache-Control - private, no-cache: revalidate before reuse. <br>  |
**400** | Problem validation-failed: the field data id is not a number (errors[] code invalid-id), or the mesh is not served here (code unsupported-mesh). |  -  |
**401** | Problem not-authenticated: as for the field data&#39;s info. |  * WWW-Authenticate - Bearer <br>  |
**403** | Problem forbidden: as for the field data&#39;s info. |  -  |
**404** | Problem not-found: no such field data, not field data the caller can read, or no such mesh. Problem no-results: the field data&#39;s files are missing. |  -  |
**426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
**429** | Problem too-many-requests: an anonymous caller (no token, or a login with no linked VCell account) is over its share of this server, per client address: a burst of requests, a rate a second or an hour, or a number of requests at once. The limits are this server&#39;s settings (per server instance; heavier requests cost more). The member &#39;reason&#39; says which: rate, hourly or concurrency. Wait Retry-After seconds and retry, or sign in, which removes these limits. |  * Retry-After - Seconds to wait before retrying. <br>  |
**500** | Problem internal-error: unexpected server error. |  -  |
**503** | Problem service-unavailable: simulation storage did not answer in time, or is busy. Retry after the Retry-After header&#39;s seconds. Also when this server&#39;s capacity for anonymous callers is full (sign in, or retry after Retry-After seconds). |  * Retry-After - Seconds to wait before retrying. <br>  |

[[Back to top]](#) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to Model list]](../README.md#documentation-for-models) [[Back to README]](../README.md)

# **get_field_data_mesh_membrane_elements**
> MeshMembraneElements get_field_data_mesh_membrane_elements(field_data_id, mesh_id, columns, if_none_match=if_none_match)

Get the membrane element table of a field data mesh

Returns one row per membrane element of a field data set's mesh, in element index order, with the columns named in columns, and only those, as getMeshMembraneElements returns a job's (field data made from an image has no membrane elements: an empty table). As an Arrow IPC stream or as JSON, column-major, up to the JSON limit of values, counted as rows times columns (413 above it). Readable by the field data's owner and administrators only; anyone else, anonymous callers included, gets 404 (not-found), as for field data that does not exist. ETag and 304 as for the mesh; the ETag also depends on the columns and the representation. Format: with no Accept header, or JSON and the Arrow stream at equal quality, the answer is JSON. A client that reads Arrow should send Accept: application/vnd.apache.arrow.stream alone (or rank JSON lower, for example application/json;q=0.5).

### Example

* OAuth Authentication (openId):
```python
import time
import os
import vcell_client
from vcell_client.models.mesh_membrane_elements import MeshMembraneElements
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
    api_instance = vcell_client.SimulationDataApi(api_client)
    field_data_id = '301234568' # str | The field data set.
    mesh_id = '0' # str | The mesh, as the field data's info lists it (meshes[].meshId); opaque.
    columns = 'inside,outside,region' # str | The columns to return, comma-separated, in any order: inside, outside, region, n0, n1, n2, n3, area, normalX, normalY, normalZ, centroidX, centroidY, centroidZ. There is no default: name the columns you use.
    if_none_match = '\"5be09c71d2a4f803\"' # str | The ETag of a copy the caller already has; 304 if the table has not changed since. (optional)

    try:
        # Get the membrane element table of a field data mesh
        api_response = api_instance.get_field_data_mesh_membrane_elements(field_data_id, mesh_id, columns, if_none_match=if_none_match)
        print("The response of SimulationDataApi->get_field_data_mesh_membrane_elements:\n")
        pprint(api_response)
    except Exception as e:
        print("Exception when calling SimulationDataApi->get_field_data_mesh_membrane_elements: %s\n" % e)
```



### Parameters

Name | Type | Description  | Notes
------------- | ------------- | ------------- | -------------
 **field_data_id** | **str**| The field data set. | 
 **mesh_id** | **str**| The mesh, as the field data&#39;s info lists it (meshes[].meshId); opaque. | 
 **columns** | **str**| The columns to return, comma-separated, in any order: inside, outside, region, n0, n1, n2, n3, area, normalX, normalY, normalZ, centroidX, centroidY, centroidZ. There is no default: name the columns you use. | 
 **if_none_match** | **str**| The ETag of a copy the caller already has; 304 if the table has not changed since. | [optional] 

### Return type

[**MeshMembraneElements**](MeshMembraneElements.md)

### Authorization

[openId](../README.md#openId)

### HTTP request headers

 - **Content-Type**: Not defined
 - **Accept**: application/json, application/vnd.apache.arrow.stream, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
**200** | The membrane element table, with the columns asked for. |  * ETag - Identifies the version of the content returned (see the operation). <br>  * Cache-Control - private, no-cache: revalidate before reuse. <br>  |
**304** | Not modified: If-None-Match names the table&#39;s current version. |  * ETag - Identifies the version of the content returned (see the operation). <br>  * Cache-Control - private, no-cache: revalidate before reuse. <br>  |
**400** | Problem validation-failed: the field data id is not a number (code invalid-id); columns names no column (code required) or one that is not a column (code unknown-name); or the mesh has no element tables here (code unsupported-mesh). |  -  |
**401** | Problem not-authenticated: as for the field data&#39;s info. |  * WWW-Authenticate - Bearer <br>  |
**403** | Problem forbidden: as for the field data&#39;s info. |  -  |
**404** | Problem not-found or no-results: as for the mesh. |  -  |
**406** | Problem about:blank: neither JSON nor the Arrow stream is acceptable. |  -  |
**413** | Problem too-large: the JSON form would have more values than its limit (ask for application/vnd.apache.arrow.stream, or for fewer columns), or the table more rows than one response may carry. |  -  |
**426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
**429** | Problem too-many-requests: an anonymous caller (no token, or a login with no linked VCell account) is over its share of this server, per client address: a burst of requests, a rate a second or an hour, or a number of requests at once. The limits are this server&#39;s settings (per server instance; heavier requests cost more). The member &#39;reason&#39; says which: rate, hourly or concurrency. Wait Retry-After seconds and retry, or sign in, which removes these limits. |  * Retry-After - Seconds to wait before retrying. <br>  |
**500** | Problem internal-error: unexpected server error. |  -  |
**503** | Problem service-unavailable: simulation storage did not answer in time or is busy, or the server is reading too much data now. Retry after the Retry-After header&#39;s seconds. Also when this server&#39;s capacity for anonymous callers is full (sign in, or retry after Retry-After seconds). |  * Retry-After - Seconds to wait before retrying. <br>  |

[[Back to top]](#) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to Model list]](../README.md#documentation-for-models) [[Back to README]](../README.md)

# **get_field_data_mesh_volume_elements**
> MeshVolumeElements get_field_data_mesh_volume_elements(field_data_id, mesh_id, if_none_match=if_none_match)

Get the volume element table of a field data mesh

Returns one row per volume element of a field data set's mesh, in element index order, as getMeshVolumeElements returns a job's: its volume region (column region, int32). As an Arrow IPC stream (Accept: application/vnd.apache.arrow.stream; the schema metadata carries vcell.meshId, vcell.meshVersion and vcell.rowCount, which a reader must check) or as JSON, column-major, up to the JSON limit of values (413 above it). Readable by the field data's owner and administrators only; anyone else, anonymous callers included, gets 404 (not-found), as for field data that does not exist. ETag and 304 as for the mesh; the ETag also depends on the representation. Format: with no Accept header, or JSON and the Arrow stream at equal quality, the answer is JSON. A client that reads Arrow should send Accept: application/vnd.apache.arrow.stream alone (or rank JSON lower, for example application/json;q=0.5).

### Example

* OAuth Authentication (openId):
```python
import time
import os
import vcell_client
from vcell_client.models.mesh_volume_elements import MeshVolumeElements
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
    api_instance = vcell_client.SimulationDataApi(api_client)
    field_data_id = '301234568' # str | The field data set.
    mesh_id = '0' # str | The mesh, as the field data's info lists it (meshes[].meshId); opaque.
    if_none_match = '\"5be09c71d2a4f803\"' # str | The ETag of a copy the caller already has; 304 if the table has not changed since. (optional)

    try:
        # Get the volume element table of a field data mesh
        api_response = api_instance.get_field_data_mesh_volume_elements(field_data_id, mesh_id, if_none_match=if_none_match)
        print("The response of SimulationDataApi->get_field_data_mesh_volume_elements:\n")
        pprint(api_response)
    except Exception as e:
        print("Exception when calling SimulationDataApi->get_field_data_mesh_volume_elements: %s\n" % e)
```



### Parameters

Name | Type | Description  | Notes
------------- | ------------- | ------------- | -------------
 **field_data_id** | **str**| The field data set. | 
 **mesh_id** | **str**| The mesh, as the field data&#39;s info lists it (meshes[].meshId); opaque. | 
 **if_none_match** | **str**| The ETag of a copy the caller already has; 304 if the table has not changed since. | [optional] 

### Return type

[**MeshVolumeElements**](MeshVolumeElements.md)

### Authorization

[openId](../README.md#openId)

### HTTP request headers

 - **Content-Type**: Not defined
 - **Accept**: application/json, application/vnd.apache.arrow.stream, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
**200** | The volume element table. |  * ETag - Identifies the version of the content returned (see the operation). <br>  * Cache-Control - private, no-cache: revalidate before reuse. <br>  |
**304** | Not modified: If-None-Match names the table&#39;s current version. |  * ETag - Identifies the version of the content returned (see the operation). <br>  * Cache-Control - private, no-cache: revalidate before reuse. <br>  |
**400** | Problem validation-failed: the field data id is not a number (code invalid-id), or the mesh has no element tables here (code unsupported-mesh). |  -  |
**401** | Problem not-authenticated: as for the field data&#39;s info. |  * WWW-Authenticate - Bearer <br>  |
**403** | Problem forbidden: as for the field data&#39;s info. |  -  |
**404** | Problem not-found or no-results: as for the mesh. |  -  |
**406** | Problem about:blank: neither JSON nor the Arrow stream is acceptable. |  -  |
**413** | Problem too-large: the JSON form would have more values than its limit (ask for application/vnd.apache.arrow.stream), or the table more rows than one response may carry. |  -  |
**426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
**429** | Problem too-many-requests: an anonymous caller (no token, or a login with no linked VCell account) is over its share of this server, per client address: a burst of requests, a rate a second or an hour, or a number of requests at once. The limits are this server&#39;s settings (per server instance; heavier requests cost more). The member &#39;reason&#39; says which: rate, hourly or concurrency. Wait Retry-After seconds and retry, or sign in, which removes these limits. |  * Retry-After - Seconds to wait before retrying. <br>  |
**500** | Problem internal-error: unexpected server error. |  -  |
**503** | Problem service-unavailable: simulation storage did not answer in time or is busy, or the server is reading too much data now. Retry after the Retry-After header&#39;s seconds. Also when this server&#39;s capacity for anonymous callers is full (sign in, or retry after Retry-After seconds). |  * Retry-After - Seconds to wait before retrying. <br>  |

[[Back to top]](#) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to Model list]](../README.md#documentation-for-models) [[Back to README]](../README.md)

# **get_field_values**
> FieldValues get_field_values(simulation_id, job_index, time_index, variable, subdomain=subdomain, if_none_match=if_none_match)

Get the values of one variable at one saved time

Returns the values of one variable, or one function stored with the results, at one saved time of a job's spatial results: one value per element of the variable's kind (volume elements, membrane elements, or regions), in element index order, as the mesh's element tables number them; or, with subdomain, only that compartment's or membrane's elements, in ascending element index. A value is missing (null in JSON, a cleared validity bit in Arrow) outside the variable's domain and where the results stored no value. As an Arrow IPC stream (Accept: application/vnd.apache.arrow.stream; one float64 column 'value'; the schema metadata carries vcell.variable, vcell.kind, vcell.domain, vcell.timeIndex, vcell.time, vcell.meshId, vcell.subdomain, vcell.valuesVersion and vcell.rowCount, which a reader must check) or as JSON, up to the JSON limit of values (413 above it). A post-processing variable's values are served as stored, on the variable's own grid (meshId 'post-processing'; no subdomain). Contour variables, functions not stored with the results, and non-spatial results have no field values here (400). Readable by whoever can read the dataset's info. The ETag is the valuesVersion, which also depends on the subdomain and the representation; send it back in If-None-Match to get 304 while the values have not changed. Saving later times does not change it. Format: with no Accept header, or JSON and the Arrow stream at equal quality, the answer is JSON. A client that reads Arrow should send Accept: application/vnd.apache.arrow.stream alone (or rank JSON lower, for example application/json;q=0.5).

### Example

* OAuth Authentication (openId):
```python
import time
import os
import vcell_client
from vcell_client.models.field_values import FieldValues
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
    api_instance = vcell_client.SimulationDataApi(api_client)
    simulation_id = '301234567' # str | The simulation.
    job_index = '0' # str | The job's index, from 0: its parameter scan point.
    time_index = 0 # int | The saved time: an index into the dataset's info.times, from 0.
    variable = 'Ca_cyt' # str | The variable, or a function stored with the results, as the dataset's info lists it (variables[].name).
    subdomain = 'cyt' # str | Only the elements of this compartment (a volume variable) or membrane (a membrane variable), as the mesh names them; omit it for the whole mesh. (optional)
    if_none_match = '\"51be0f9a2c7d4e18\"' # str | The ETag of a copy the caller already has; 304 if the values have not changed since. (optional)

    try:
        # Get the values of one variable at one saved time
        api_response = api_instance.get_field_values(simulation_id, job_index, time_index, variable, subdomain=subdomain, if_none_match=if_none_match)
        print("The response of SimulationDataApi->get_field_values:\n")
        pprint(api_response)
    except Exception as e:
        print("Exception when calling SimulationDataApi->get_field_values: %s\n" % e)
```



### Parameters

Name | Type | Description  | Notes
------------- | ------------- | ------------- | -------------
 **simulation_id** | **str**| The simulation. | 
 **job_index** | **str**| The job&#39;s index, from 0: its parameter scan point. | 
 **time_index** | **int**| The saved time: an index into the dataset&#39;s info.times, from 0. | 
 **variable** | **str**| The variable, or a function stored with the results, as the dataset&#39;s info lists it (variables[].name). | 
 **subdomain** | **str**| Only the elements of this compartment (a volume variable) or membrane (a membrane variable), as the mesh names them; omit it for the whole mesh. | [optional] 
 **if_none_match** | **str**| The ETag of a copy the caller already has; 304 if the values have not changed since. | [optional] 

### Return type

[**FieldValues**](FieldValues.md)

### Authorization

[openId](../README.md#openId)

### HTTP request headers

 - **Content-Type**: Not defined
 - **Accept**: application/json, application/vnd.apache.arrow.stream, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
**200** | The values. |  * ETag - Identifies the version of the content returned (see the operation). <br>  * Cache-Control - private, no-cache: revalidate before reuse. <br>  |
**304** | Not modified: If-None-Match names the values&#39; current version. |  * ETag - Identifies the version of the content returned (see the operation). <br>  * Cache-Control - private, no-cache: revalidate before reuse. <br>  |
**400** | Problem validation-failed: an id in the path is not valid (code invalid-id); variable or timeIndex is missing (code required); timeIndex is not a whole number, subdomain is empty, or a parameter is sent more than once (code invalid-value); timeIndex is not an index into the dataset&#39;s times (code out-of-range); the results have no such variable or stored function, or no such subdomain (code unknown-name); the subdomain is a membrane for a volume variable or a compartment for a membrane variable (code wrong-domain); a subdomain for a post-processing variable (code invalid-value); the variable is a contour variable, or the results&#39; format has no field values here (code unsupported-variable); the results are not spatial (code not-spatial). |  -  |
**401** | Problem not-authenticated: a token was sent but is invalid or expired, or this server does not allow anonymous data reads and the caller is anonymous or its login has no linked VCell account. |  * WWW-Authenticate - Bearer <br>  |
**403** | Problem forbidden: a token was sent for a login linked to more than one VCell account. |  -  |
**404** | Problem not-found: no such simulation, not one the caller can read, or no such job index. Problem no-results: the simulation has no results for this job yet (it has not run, or has written nothing readable yet). While a run of the simulation is active this can turn into results: ask again later; it does not mean the run failed. |  -  |
**406** | Problem about:blank: neither JSON nor the Arrow stream is acceptable. |  -  |
**413** | Problem too-large: the JSON form would have more values than its limit (ask for application/vnd.apache.arrow.stream, or for one subdomain), or the field more values than one response may carry (export the results instead). Also when a caller who is not signed in (no token, or a login with no linked VCell account) asks for more than this server reads for such callers at once: sign in. |  -  |
**426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
**429** | Problem too-many-requests: an anonymous caller (no token, or a login with no linked VCell account) is over its share of this server, per client address: a burst of requests, a rate a second or an hour, or a number of requests at once. The limits are this server&#39;s settings (per server instance; heavier requests cost more). The member &#39;reason&#39; says which: rate, hourly or concurrency. Wait Retry-After seconds and retry, or sign in, which removes these limits. |  * Retry-After - Seconds to wait before retrying. <br>  |
**500** | Problem internal-error: unexpected server error, such as stored values that cannot be read. |  -  |
**503** | Problem service-unavailable: simulation storage did not answer in time or is busy, or the server is reading too much data now. Retry after the Retry-After header&#39;s seconds. Also when this server&#39;s capacity for anonymous callers is full (sign in, or retry after Retry-After seconds). |  * Retry-After - Seconds to wait before retrying. <br>  |

[[Back to top]](#) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to Model list]](../README.md#documentation-for-models) [[Back to README]](../README.md)

# **get_langevin_site_ids**
> str get_langevin_site_ids(simulation_id, job_index, if_none_match=if_none_match)

Get the names of a SpringSaLaD trajectory's sites

**Transitional (RPC-shaped).** Temporary port of RPC D8 `getLangevinTrajectory` (its site ids) for the 2027-01-05 RPC-free desktop cutover; not the final shape of this API. Do not copy this shape or add capabilities to it; see the style guide §0, \"Transitional RPC-shaped operations\".  Returns the SiteIDs.csv the solver wrote beside the trajectory of the first run: one line per site, '<siteId>,<Molecule> Site <n> SiteType <Type>'. The dataset's info.outputs.langevinSiteIds says whether it has one; runs from before the solver saved it have none (404), and a client then shows the sites unnamed. Readable by whoever can read the dataset's info. The ETag depends on the file; send it back in If-None-Match to get 304 while it has not changed.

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
    api_instance = vcell_client.SimulationDataApi(api_client)
    simulation_id = '301234567' # str | The simulation.
    job_index = '0' # str | The job's index, from 0: its parameter scan point.
    if_none_match = '\"51be0f9a2c7d4e18\"' # str | The ETag of a copy the caller already has; 304 if the file has not changed since. (optional)

    try:
        # Get the names of a SpringSaLaD trajectory's sites
        api_response = api_instance.get_langevin_site_ids(simulation_id, job_index, if_none_match=if_none_match)
        print("The response of SimulationDataApi->get_langevin_site_ids:\n")
        pprint(api_response)
    except Exception as e:
        print("Exception when calling SimulationDataApi->get_langevin_site_ids: %s\n" % e)
```



### Parameters

Name | Type | Description  | Notes
------------- | ------------- | ------------- | -------------
 **simulation_id** | **str**| The simulation. | 
 **job_index** | **str**| The job&#39;s index, from 0: its parameter scan point. | 
 **if_none_match** | **str**| The ETag of a copy the caller already has; 304 if the file has not changed since. | [optional] 

### Return type

**str**

### Authorization

[openId](../README.md#openId)

### HTTP request headers

 - **Content-Type**: Not defined
 - **Accept**: text/csv; charset=utf-8, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
**200** | The site names. |  * ETag - Identifies the version of the content returned (see the operation). <br>  * Cache-Control - private, no-cache: revalidate before reuse. <br>  |
**304** | Not modified: If-None-Match names the file&#39;s current version. |  * ETag - Identifies the version of the content returned (see the operation). <br>  * Cache-Control - private, no-cache: revalidate before reuse. <br>  |
**400** | Problem validation-failed: an id in the path is not valid (code invalid-id); the results saved no trajectory (code no-output). |  -  |
**401** | Problem not-authenticated: a token was sent but is invalid or expired, or this server does not allow anonymous data reads and the caller is anonymous or its login has no linked VCell account. |  * WWW-Authenticate - Bearer <br>  |
**403** | Problem forbidden: a token was sent for a login linked to more than one VCell account. |  -  |
**404** | Problem not-found: no such simulation, not one the caller can read, no such job index, or the run saved no site names. Problem no-results: the simulation has no results for this job yet (it has not run, or has written nothing readable yet). While a run of the simulation is active this can turn into results: ask again later; it does not mean the run failed. |  -  |
**406** | Problem about:blank: text/csv is not acceptable. |  -  |
**413** | Problem too-large: the file is longer than one response may carry. Also when a caller who is not signed in (no token, or a login with no linked VCell account) asks for more than this server reads for such callers at once: sign in. |  -  |
**426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
**429** | Problem too-many-requests: an anonymous caller (no token, or a login with no linked VCell account) is over its share of this server, per client address: a burst of requests, a rate a second or an hour, or a number of requests at once. The limits are this server&#39;s settings (per server instance; heavier requests cost more). The member &#39;reason&#39; says which: rate, hourly or concurrency. Wait Retry-After seconds and retry, or sign in, which removes these limits. |  * Retry-After - Seconds to wait before retrying. <br>  |
**500** | Problem internal-error: unexpected server error. |  -  |
**503** | Problem service-unavailable: simulation storage did not answer in time or is busy, or the server is reading too much data now. Retry after the Retry-After header&#39;s seconds. Also when this server&#39;s capacity for anonymous callers is full (sign in, or retry after Retry-After seconds). |  * Retry-After - Seconds to wait before retrying. <br>  |

[[Back to top]](#) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to Model list]](../README.md#documentation-for-models) [[Back to README]](../README.md)

# **get_langevin_trajectory**
> str get_langevin_trajectory(simulation_id, job_index, if_none_match=if_none_match)

Get a SpringSaLaD run's trajectory file

**Transitional (RPC-shaped).** Temporary port of RPC D8 `getLangevinTrajectory` for the 2027-01-05 RPC-free desktop cutover; not the final shape of this API. Do not copy this shape or add capabilities to it; see the style guide §0, \"Transitional RPC-shaped operations\".  Returns the trajectory of the first run of a job's SpringSaLaD (Langevin) results as the solver wrote it (the viewer file: per saved frame, every site's id, radius, color and position, and the links between sites; docs/salad-3d-renderer-design.md §5 describes the format). The dataset's info.outputs.langevinTrajectory says whether it has one. Readable by whoever can read the dataset's info. A file longer than one response may carry is 413. The ETag depends on the file; send it back in If-None-Match to get 304 while it has not changed.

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
    api_instance = vcell_client.SimulationDataApi(api_client)
    simulation_id = '301234567' # str | The simulation.
    job_index = '0' # str | The job's index, from 0: its parameter scan point.
    if_none_match = '\"51be0f9a2c7d4e18\"' # str | The ETag of a copy the caller already has; 304 if the file has not changed since. (optional)

    try:
        # Get a SpringSaLaD run's trajectory file
        api_response = api_instance.get_langevin_trajectory(simulation_id, job_index, if_none_match=if_none_match)
        print("The response of SimulationDataApi->get_langevin_trajectory:\n")
        pprint(api_response)
    except Exception as e:
        print("Exception when calling SimulationDataApi->get_langevin_trajectory: %s\n" % e)
```



### Parameters

Name | Type | Description  | Notes
------------- | ------------- | ------------- | -------------
 **simulation_id** | **str**| The simulation. | 
 **job_index** | **str**| The job&#39;s index, from 0: its parameter scan point. | 
 **if_none_match** | **str**| The ETag of a copy the caller already has; 304 if the file has not changed since. | [optional] 

### Return type

**str**

### Authorization

[openId](../README.md#openId)

### HTTP request headers

 - **Content-Type**: Not defined
 - **Accept**: text/plain; charset=utf-8, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
**200** | The trajectory file. |  * ETag - Identifies the version of the content returned (see the operation). <br>  * Cache-Control - private, no-cache: revalidate before reuse. <br>  |
**304** | Not modified: If-None-Match names the file&#39;s current version. |  * ETag - Identifies the version of the content returned (see the operation). <br>  * Cache-Control - private, no-cache: revalidate before reuse. <br>  |
**400** | Problem validation-failed: an id in the path is not valid (code invalid-id); the results saved no trajectory (code no-output). |  -  |
**401** | Problem not-authenticated: a token was sent but is invalid or expired, or this server does not allow anonymous data reads and the caller is anonymous or its login has no linked VCell account. |  * WWW-Authenticate - Bearer <br>  |
**403** | Problem forbidden: a token was sent for a login linked to more than one VCell account. |  -  |
**404** | Problem not-found: no such simulation, not one the caller can read, or no such job index. Problem no-results: the simulation has no results for this job yet (it has not run, or has written nothing readable yet). While a run of the simulation is active this can turn into results: ask again later; it does not mean the run failed. |  -  |
**406** | Problem about:blank: text/plain is not acceptable. |  -  |
**413** | Problem too-large: the file is longer than one response may carry (export the results instead). Also when a caller who is not signed in (no token, or a login with no linked VCell account) asks for more than this server reads for such callers at once: sign in. |  -  |
**426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
**429** | Problem too-many-requests: an anonymous caller (no token, or a login with no linked VCell account) is over its share of this server, per client address: a burst of requests, a rate a second or an hour, or a number of requests at once. The limits are this server&#39;s settings (per server instance; heavier requests cost more). The member &#39;reason&#39; says which: rate, hourly or concurrency. Wait Retry-After seconds and retry, or sign in, which removes these limits. |  * Retry-After - Seconds to wait before retrying. <br>  |
**500** | Problem internal-error: unexpected server error. |  -  |
**503** | Problem service-unavailable: simulation storage did not answer in time or is busy, or the server is reading too much data now. Retry after the Retry-After header&#39;s seconds. Also when this server&#39;s capacity for anonymous callers is full (sign in, or retry after Retry-After seconds). |  * Retry-After - Seconds to wait before retrying. <br>  |

[[Back to top]](#) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to Model list]](../README.md#documentation-for-models) [[Back to README]](../README.md)

# **get_mesh**
> Mesh get_mesh(simulation_id, job_index, mesh_id, if_none_match=if_none_match)

Get the structure of one mesh of a job's results

Returns one mesh of a job's results, as the dataset's info lists them (meshes): its grid (size, origin, extent, how an element index maps to a position), its volume and membrane regions, and the compartments and membranes they belong to. The per-element tables are separate resources (volume-elements, membrane-elements). Finite volume and moving boundary meshes are served; a Chombo mesh is not (400 unsupported-mesh: its mesh file is chombo-file). Readable by whoever can read the dataset's info. The ETag is the meshVersion; send it back in If-None-Match to get 304 while the mesh has not changed.

### Example

* OAuth Authentication (openId):
```python
import time
import os
import vcell_client
from vcell_client.models.mesh import Mesh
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
    api_instance = vcell_client.SimulationDataApi(api_client)
    simulation_id = '301234567' # str | The simulation.
    job_index = '0' # str | The job's index, from 0: its parameter scan point.
    mesh_id = '0' # str | The mesh, as the dataset's info lists it (meshes[].meshId); opaque.
    if_none_match = '\"9a1c44e0b7d2f315\"' # str | The ETag of a copy the caller already has; 304 if the mesh has not changed since. (optional)

    try:
        # Get the structure of one mesh of a job's results
        api_response = api_instance.get_mesh(simulation_id, job_index, mesh_id, if_none_match=if_none_match)
        print("The response of SimulationDataApi->get_mesh:\n")
        pprint(api_response)
    except Exception as e:
        print("Exception when calling SimulationDataApi->get_mesh: %s\n" % e)
```



### Parameters

Name | Type | Description  | Notes
------------- | ------------- | ------------- | -------------
 **simulation_id** | **str**| The simulation. | 
 **job_index** | **str**| The job&#39;s index, from 0: its parameter scan point. | 
 **mesh_id** | **str**| The mesh, as the dataset&#39;s info lists it (meshes[].meshId); opaque. | 
 **if_none_match** | **str**| The ETag of a copy the caller already has; 304 if the mesh has not changed since. | [optional] 

### Return type

[**Mesh**](Mesh.md)

### Authorization

[openId](../README.md#openId)

### HTTP request headers

 - **Content-Type**: Not defined
 - **Accept**: application/json, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
**200** | The mesh&#39;s structure. |  * ETag - Identifies the version of the content returned (see the operation). <br>  * Cache-Control - private, no-cache: revalidate before reuse. <br>  |
**304** | Not modified: If-None-Match names the mesh&#39;s current version. |  * ETag - Identifies the version of the content returned (see the operation). <br>  * Cache-Control - private, no-cache: revalidate before reuse. <br>  |
**400** | Problem validation-failed: the simulation id is not a number, or the job index not a non-negative whole number (errors[] code invalid-id); or the mesh is not served here (code unsupported-mesh: a Chombo mesh). |  -  |
**401** | Problem not-authenticated: a token was sent but is invalid or expired, or this server does not allow anonymous data reads and the caller is anonymous or its login has no linked VCell account. |  * WWW-Authenticate - Bearer <br>  |
**403** | Problem forbidden: a token was sent for a login linked to more than one VCell account. |  -  |
**404** | Problem not-found: no such simulation, not one the caller can read, no such job index, or no such mesh (non-spatial results have none). Problem no-results: the simulation has no results for this job yet (it has not run, or has written nothing readable yet). While a run of the simulation is active this can turn into results: ask again later; it does not mean the run failed. |  -  |
**426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
**429** | Problem too-many-requests: an anonymous caller (no token, or a login with no linked VCell account) is over its share of this server, per client address: a burst of requests, a rate a second or an hour, or a number of requests at once. The limits are this server&#39;s settings (per server instance; heavier requests cost more). The member &#39;reason&#39; says which: rate, hourly or concurrency. Wait Retry-After seconds and retry, or sign in, which removes these limits. |  * Retry-After - Seconds to wait before retrying. <br>  |
**500** | Problem internal-error: unexpected server error. |  -  |
**503** | Problem service-unavailable: simulation storage did not answer in time, or is busy. Retry after the Retry-After header&#39;s seconds. Also when this server&#39;s capacity for anonymous callers is full (sign in, or retry after Retry-After seconds). |  * Retry-After - Seconds to wait before retrying. <br>  |

[[Back to top]](#) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to Model list]](../README.md#documentation-for-models) [[Back to README]](../README.md)

# **get_mesh_membrane_elements**
> MeshMembraneElements get_mesh_membrane_elements(simulation_id, job_index, mesh_id, columns, if_none_match=if_none_match)

Get the membrane element table of a mesh

Returns one row per membrane element of a finite volume mesh, in element index order (the index field values use), with the columns named in columns, and only those: inside, outside (the volume elements on either side), region (the membrane region), n0-n3 (neighbouring membrane elements, -1 for none), all int32; area, normalX, normalY, normalZ, centroidX, centroidY, centroidZ, float64, null where the results stored no metrics. A viewer needs inside,outside,region; rebuilding the mesh needs all of them. As an Arrow IPC stream (Accept: application/vnd.apache.arrow.stream; the schema metadata carries vcell.meshId, vcell.meshVersion and vcell.rowCount, which a reader must check) or as JSON, column-major, up to the JSON limit of values, counted as rows times columns (413 above it). Moving boundary and Chombo meshes have no element tables (400 unsupported-mesh). Access, ETag and 304 as for the mesh; the ETag also depends on the columns and the representation. Format: with no Accept header, or JSON and the Arrow stream at equal quality, the answer is JSON. A client that reads Arrow should send Accept: application/vnd.apache.arrow.stream alone (or rank JSON lower, for example application/json;q=0.5).

### Example

* OAuth Authentication (openId):
```python
import time
import os
import vcell_client
from vcell_client.models.mesh_membrane_elements import MeshMembraneElements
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
    api_instance = vcell_client.SimulationDataApi(api_client)
    simulation_id = '301234567' # str | The simulation.
    job_index = '0' # str | The job's index, from 0: its parameter scan point.
    mesh_id = '0' # str | The mesh, as the dataset's info lists it (meshes[].meshId); opaque.
    columns = 'inside,outside,region' # str | The columns to return, comma-separated, in any order: inside, outside, region, n0, n1, n2, n3, area, normalX, normalY, normalZ, centroidX, centroidY, centroidZ. There is no default: name the columns you use.
    if_none_match = '\"5be09c71d2a4f803\"' # str | The ETag of a copy the caller already has; 304 if the table has not changed since. (optional)

    try:
        # Get the membrane element table of a mesh
        api_response = api_instance.get_mesh_membrane_elements(simulation_id, job_index, mesh_id, columns, if_none_match=if_none_match)
        print("The response of SimulationDataApi->get_mesh_membrane_elements:\n")
        pprint(api_response)
    except Exception as e:
        print("Exception when calling SimulationDataApi->get_mesh_membrane_elements: %s\n" % e)
```



### Parameters

Name | Type | Description  | Notes
------------- | ------------- | ------------- | -------------
 **simulation_id** | **str**| The simulation. | 
 **job_index** | **str**| The job&#39;s index, from 0: its parameter scan point. | 
 **mesh_id** | **str**| The mesh, as the dataset&#39;s info lists it (meshes[].meshId); opaque. | 
 **columns** | **str**| The columns to return, comma-separated, in any order: inside, outside, region, n0, n1, n2, n3, area, normalX, normalY, normalZ, centroidX, centroidY, centroidZ. There is no default: name the columns you use. | 
 **if_none_match** | **str**| The ETag of a copy the caller already has; 304 if the table has not changed since. | [optional] 

### Return type

[**MeshMembraneElements**](MeshMembraneElements.md)

### Authorization

[openId](../README.md#openId)

### HTTP request headers

 - **Content-Type**: Not defined
 - **Accept**: application/json, application/vnd.apache.arrow.stream, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
**200** | The membrane element table, with the columns asked for. |  * ETag - Identifies the version of the content returned (see the operation). <br>  * Cache-Control - private, no-cache: revalidate before reuse. <br>  |
**304** | Not modified: If-None-Match names the table&#39;s current version. |  * ETag - Identifies the version of the content returned (see the operation). <br>  * Cache-Control - private, no-cache: revalidate before reuse. <br>  |
**400** | Problem validation-failed: an id in the path is not valid (code invalid-id); columns names no column (code required) or one that is not a column (code unknown-name); or the mesh has no element tables here (code unsupported-mesh: a moving boundary or Chombo mesh). |  -  |
**401** | Problem not-authenticated: as for the mesh. |  * WWW-Authenticate - Bearer <br>  |
**403** | Problem forbidden: as for the mesh. |  -  |
**404** | Problem not-found or no-results: as for the mesh. |  -  |
**406** | Problem about:blank: neither JSON nor the Arrow stream is acceptable. |  -  |
**413** | Problem too-large: the JSON form would have more values than its limit (ask for application/vnd.apache.arrow.stream, or for fewer columns), or the table more rows than one response may carry. Also when a caller who is not signed in (no token, or a login with no linked VCell account) asks for more than this server reads for such callers at once: sign in. |  -  |
**426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
**429** | Problem too-many-requests: an anonymous caller (no token, or a login with no linked VCell account) is over its share of this server, per client address: a burst of requests, a rate a second or an hour, or a number of requests at once. The limits are this server&#39;s settings (per server instance; heavier requests cost more). The member &#39;reason&#39; says which: rate, hourly or concurrency. Wait Retry-After seconds and retry, or sign in, which removes these limits. |  * Retry-After - Seconds to wait before retrying. <br>  |
**500** | Problem internal-error: unexpected server error. |  -  |
**503** | Problem service-unavailable: simulation storage did not answer in time or is busy, or the server is reading too much data now. Retry after the Retry-After header&#39;s seconds. Also when this server&#39;s capacity for anonymous callers is full (sign in, or retry after Retry-After seconds). |  * Retry-After - Seconds to wait before retrying. <br>  |

[[Back to top]](#) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to Model list]](../README.md#documentation-for-models) [[Back to README]](../README.md)

# **get_mesh_volume_elements**
> MeshVolumeElements get_mesh_volume_elements(simulation_id, job_index, mesh_id, if_none_match=if_none_match)

Get the volume element table of a mesh

Returns one row per volume element of a finite volume mesh, in element index order (the index field values use): its volume region (column region, int32). As an Arrow IPC stream (Accept: application/vnd.apache.arrow.stream; the schema metadata carries vcell.meshId, vcell.meshVersion and vcell.rowCount, which a reader must check) or as JSON, column-major, up to the JSON limit of values (413 above it). Moving boundary and Chombo meshes have no element tables (400 unsupported-mesh). Access, ETag and 304 as for the mesh; the ETag also depends on the representation. Format: with no Accept header, or JSON and the Arrow stream at equal quality, the answer is JSON. A client that reads Arrow should send Accept: application/vnd.apache.arrow.stream alone (or rank JSON lower, for example application/json;q=0.5).

### Example

* OAuth Authentication (openId):
```python
import time
import os
import vcell_client
from vcell_client.models.mesh_volume_elements import MeshVolumeElements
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
    api_instance = vcell_client.SimulationDataApi(api_client)
    simulation_id = '301234567' # str | The simulation.
    job_index = '0' # str | The job's index, from 0: its parameter scan point.
    mesh_id = '0' # str | The mesh, as the dataset's info lists it (meshes[].meshId); opaque.
    if_none_match = '\"5be09c71d2a4f803\"' # str | The ETag of a copy the caller already has; 304 if the table has not changed since. (optional)

    try:
        # Get the volume element table of a mesh
        api_response = api_instance.get_mesh_volume_elements(simulation_id, job_index, mesh_id, if_none_match=if_none_match)
        print("The response of SimulationDataApi->get_mesh_volume_elements:\n")
        pprint(api_response)
    except Exception as e:
        print("Exception when calling SimulationDataApi->get_mesh_volume_elements: %s\n" % e)
```



### Parameters

Name | Type | Description  | Notes
------------- | ------------- | ------------- | -------------
 **simulation_id** | **str**| The simulation. | 
 **job_index** | **str**| The job&#39;s index, from 0: its parameter scan point. | 
 **mesh_id** | **str**| The mesh, as the dataset&#39;s info lists it (meshes[].meshId); opaque. | 
 **if_none_match** | **str**| The ETag of a copy the caller already has; 304 if the table has not changed since. | [optional] 

### Return type

[**MeshVolumeElements**](MeshVolumeElements.md)

### Authorization

[openId](../README.md#openId)

### HTTP request headers

 - **Content-Type**: Not defined
 - **Accept**: application/json, application/vnd.apache.arrow.stream, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
**200** | The volume element table. |  * ETag - Identifies the version of the content returned (see the operation). <br>  * Cache-Control - private, no-cache: revalidate before reuse. <br>  |
**304** | Not modified: If-None-Match names the table&#39;s current version. |  * ETag - Identifies the version of the content returned (see the operation). <br>  * Cache-Control - private, no-cache: revalidate before reuse. <br>  |
**400** | Problem validation-failed: an id in the path is not valid (code invalid-id), or the mesh has no element tables here (code unsupported-mesh: a moving boundary or Chombo mesh). |  -  |
**401** | Problem not-authenticated: as for the mesh. |  * WWW-Authenticate - Bearer <br>  |
**403** | Problem forbidden: as for the mesh. |  -  |
**404** | Problem not-found or no-results: as for the mesh. |  -  |
**406** | Problem about:blank: neither JSON nor the Arrow stream is acceptable. |  -  |
**413** | Problem too-large: the JSON form would have more values than its limit (ask for application/vnd.apache.arrow.stream), or the table more rows than one response may carry. Also when a caller who is not signed in (no token, or a login with no linked VCell account) asks for more than this server reads for such callers at once: sign in. |  -  |
**426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
**429** | Problem too-many-requests: an anonymous caller (no token, or a login with no linked VCell account) is over its share of this server, per client address: a burst of requests, a rate a second or an hour, or a number of requests at once. The limits are this server&#39;s settings (per server instance; heavier requests cost more). The member &#39;reason&#39; says which: rate, hourly or concurrency. Wait Retry-After seconds and retry, or sign in, which removes these limits. |  * Retry-After - Seconds to wait before retrying. <br>  |
**500** | Problem internal-error: unexpected server error. |  -  |
**503** | Problem service-unavailable: simulation storage did not answer in time or is busy, or the server is reading too much data now. Retry after the Retry-After header&#39;s seconds. Also when this server&#39;s capacity for anonymous callers is full (sign in, or retry after Retry-After seconds). |  * Retry-After - Seconds to wait before retrying. <br>  |

[[Back to top]](#) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to Model list]](../README.md#documentation-for-models) [[Back to README]](../README.md)

# **get_nfsim_species**
> NfsimSpecies get_nfsim_species(simulation_id, job_index, if_none_match=if_none_match)

Get an NFSim run's species at its end

**Transitional (RPC-shaped).** Temporary port of RPC D25 `getNFSimMolecularConfigurations` for the 2027-01-05 RPC-free desktop cutover; not the final shape of this API. Do not copy this shape or add capabilities to it; see the style guide §0, \"Transitional RPC-shaped operations\".  Returns the species an NFSim (rule-based) run listed at its end, each with its count, in the order the run listed them. The dataset's info.outputs.nfsimMolecularConfigurations says whether it has them. Readable by whoever can read the dataset's info. A list whose file is longer than one response may carry is 413. The ETag depends on the file; send it back in If-None-Match to get 304 while it has not changed.

### Example

* OAuth Authentication (openId):
```python
import time
import os
import vcell_client
from vcell_client.models.nfsim_species import NfsimSpecies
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
    api_instance = vcell_client.SimulationDataApi(api_client)
    simulation_id = '301234567' # str | The simulation.
    job_index = '0' # str | The job's index, from 0: its parameter scan point.
    if_none_match = '\"51be0f9a2c7d4e18\"' # str | The ETag of a copy the caller already has; 304 if the list has not changed since. (optional)

    try:
        # Get an NFSim run's species at its end
        api_response = api_instance.get_nfsim_species(simulation_id, job_index, if_none_match=if_none_match)
        print("The response of SimulationDataApi->get_nfsim_species:\n")
        pprint(api_response)
    except Exception as e:
        print("Exception when calling SimulationDataApi->get_nfsim_species: %s\n" % e)
```



### Parameters

Name | Type | Description  | Notes
------------- | ------------- | ------------- | -------------
 **simulation_id** | **str**| The simulation. | 
 **job_index** | **str**| The job&#39;s index, from 0: its parameter scan point. | 
 **if_none_match** | **str**| The ETag of a copy the caller already has; 304 if the list has not changed since. | [optional] 

### Return type

[**NfsimSpecies**](NfsimSpecies.md)

### Authorization

[openId](../README.md#openId)

### HTTP request headers

 - **Content-Type**: Not defined
 - **Accept**: application/json, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
**200** | The species. |  * ETag - Identifies the version of the content returned (see the operation). <br>  * Cache-Control - private, no-cache: revalidate before reuse. <br>  |
**304** | Not modified: If-None-Match names the list&#39;s current version. |  * ETag - Identifies the version of the content returned (see the operation). <br>  * Cache-Control - private, no-cache: revalidate before reuse. <br>  |
**400** | Problem validation-failed: an id in the path is not valid (code invalid-id); the results saved no NFSim species (code no-output). |  -  |
**401** | Problem not-authenticated: a token was sent but is invalid or expired, or this server does not allow anonymous data reads and the caller is anonymous or its login has no linked VCell account. |  * WWW-Authenticate - Bearer <br>  |
**403** | Problem forbidden: a token was sent for a login linked to more than one VCell account. |  -  |
**404** | Problem not-found: no such simulation, not one the caller can read, or no such job index. Problem no-results: the simulation has no results for this job yet (it has not run, or has written nothing readable yet). While a run of the simulation is active this can turn into results: ask again later; it does not mean the run failed. |  -  |
**406** | Problem about:blank: JSON is not acceptable. |  -  |
**413** | Problem too-large: the species file is longer than one response may carry. Also when a caller who is not signed in (no token, or a login with no linked VCell account) asks for more than this server reads for such callers at once: sign in. |  -  |
**426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
**429** | Problem too-many-requests: an anonymous caller (no token, or a login with no linked VCell account) is over its share of this server, per client address: a burst of requests, a rate a second or an hour, or a number of requests at once. The limits are this server&#39;s settings (per server instance; heavier requests cost more). The member &#39;reason&#39; says which: rate, hourly or concurrency. Wait Retry-After seconds and retry, or sign in, which removes these limits. |  * Retry-After - Seconds to wait before retrying. <br>  |
**500** | Problem internal-error: unexpected server error, such as a species file that cannot be parsed. |  -  |
**503** | Problem service-unavailable: simulation storage did not answer in time or is busy, or the server is reading too much data now. Retry after the Retry-After header&#39;s seconds. Also when this server&#39;s capacity for anonymous callers is full (sign in, or retry after Retry-After seconds). |  * Retry-After - Seconds to wait before retrying. <br>  |

[[Back to top]](#) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to Model list]](../README.md#documentation-for-models) [[Back to README]](../README.md)

# **get_non_spatial_table**
> NonSpatialTable get_non_spatial_table(simulation_id, job_index, table, if_none_match=if_none_match)

Get a table of a job's non-spatial results

**Transitional (RPC-shaped).** Temporary port of RPC D6 `getODEData` and D7 `getLangevinBatchResultSet` for the 2027-01-05 RPC-free desktop cutover; not the final shape of this API. Do not copy this shape or add capabilities to it; see the style guide §0, \"Transitional RPC-shaped operations\".  Returns one table of a job's non-spatial results (ODE, stochastic, rule-based and Langevin results: the dataset's info.format is 'nonspatial'): 'values', the results table, or a table of a Langevin batch run ('mean', 'min', 'max', 'std-dev', 'cluster-counts', 'cluster-mean', 'cluster-overall'). The dataset's info.outputs.tables lists the tables it has. Data columns carry their stored values; function columns carry only their expression (of the data columns), which the client evaluates row by row. As an Arrow IPC stream (Accept: application/vnd.apache.arrow.stream; one non-nullable float64 column per data column, in order, with the field metadata vcell.displayName and, for sensitivity columns, vcell.parameterName; the schema metadata carries vcell.table, vcell.tableVersion, vcell.modified, vcell.columns (the JSON list of every column without values) and vcell.rowCount, which a reader must check) or as JSON, up to the JSON limit of values (413 above it). A table with more values than one response may carry is 413: export it instead. Readable by whoever can read the dataset's info. The ETag depends on the table's files and the representation; send it back in If-None-Match to get 304 while they have not changed. Format: with no Accept header, or JSON and the Arrow stream at equal quality, the answer is JSON. A client that reads Arrow should send Accept: application/vnd.apache.arrow.stream alone (or rank JSON lower, for example application/json;q=0.5).

### Example

* OAuth Authentication (openId):
```python
import time
import os
import vcell_client
from vcell_client.models.non_spatial_table import NonSpatialTable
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
    api_instance = vcell_client.SimulationDataApi(api_client)
    simulation_id = '301234567' # str | The simulation.
    job_index = '0' # str | The job's index, from 0: its parameter scan point.
    table = 'values' # str | The table: 'values', or a Langevin batch table, 'mean', 'min', 'max', 'std-dev', 'cluster-counts', 'cluster-mean', 'cluster-overall'.
    if_none_match = '\"51be0f9a2c7d4e18\"' # str | The ETag of a copy the caller already has; 304 if the table has not changed since. (optional)

    try:
        # Get a table of a job's non-spatial results
        api_response = api_instance.get_non_spatial_table(simulation_id, job_index, table, if_none_match=if_none_match)
        print("The response of SimulationDataApi->get_non_spatial_table:\n")
        pprint(api_response)
    except Exception as e:
        print("Exception when calling SimulationDataApi->get_non_spatial_table: %s\n" % e)
```



### Parameters

Name | Type | Description  | Notes
------------- | ------------- | ------------- | -------------
 **simulation_id** | **str**| The simulation. | 
 **job_index** | **str**| The job&#39;s index, from 0: its parameter scan point. | 
 **table** | **str**| The table: &#39;values&#39;, or a Langevin batch table, &#39;mean&#39;, &#39;min&#39;, &#39;max&#39;, &#39;std-dev&#39;, &#39;cluster-counts&#39;, &#39;cluster-mean&#39;, &#39;cluster-overall&#39;. | 
 **if_none_match** | **str**| The ETag of a copy the caller already has; 304 if the table has not changed since. | [optional] 

### Return type

[**NonSpatialTable**](NonSpatialTable.md)

### Authorization

[openId](../README.md#openId)

### HTTP request headers

 - **Content-Type**: Not defined
 - **Accept**: application/json, application/vnd.apache.arrow.stream, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
**200** | The table. |  * ETag - Identifies the version of the content returned (see the operation). <br>  * Cache-Control - private, no-cache: revalidate before reuse. <br>  |
**304** | Not modified: If-None-Match names the table&#39;s current version. |  * ETag - Identifies the version of the content returned (see the operation). <br>  * Cache-Control - private, no-cache: revalidate before reuse. <br>  |
**400** | Problem validation-failed: an id in the path is not valid (code invalid-id); the table is not one of the tables named above (code invalid-value); the results are not non-spatial (code not-nonspatial). |  -  |
**401** | Problem not-authenticated: a token was sent but is invalid or expired, or this server does not allow anonymous data reads and the caller is anonymous or its login has no linked VCell account. |  * WWW-Authenticate - Bearer <br>  |
**403** | Problem forbidden: a token was sent for a login linked to more than one VCell account. |  -  |
**404** | Problem not-found: no such simulation, not one the caller can read, no such job index, or a table the dataset does not have (info.outputs.tables lists those it has). Problem no-results: the simulation has no results for this job yet (it has not run, or has written nothing readable yet). While a run of the simulation is active this can turn into results: ask again later; it does not mean the run failed. |  -  |
**406** | Problem about:blank: neither JSON nor the Arrow stream is acceptable. |  -  |
**413** | Problem too-large: the JSON form would have more values than its limit (ask for application/vnd.apache.arrow.stream), or the table has more values than one response may carry (export the results instead). Also when a caller who is not signed in (no token, or a login with no linked VCell account) asks for more than this server reads for such callers at once: sign in. |  -  |
**426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
**429** | Problem too-many-requests: an anonymous caller (no token, or a login with no linked VCell account) is over its share of this server, per client address: a burst of requests, a rate a second or an hour, or a number of requests at once. The limits are this server&#39;s settings (per server instance; heavier requests cost more). The member &#39;reason&#39; says which: rate, hourly or concurrency. Wait Retry-After seconds and retry, or sign in, which removes these limits. |  * Retry-After - Seconds to wait before retrying. <br>  |
**500** | Problem internal-error: unexpected server error, such as a results file that cannot be read or parsed. |  -  |
**503** | Problem service-unavailable: simulation storage did not answer in time or is busy, or the server is reading too much data now. Retry after the Retry-After header&#39;s seconds. Also when this server&#39;s capacity for anonymous callers is full (sign in, or retry after Retry-After seconds). |  * Retry-After - Seconds to wait before retrying. <br>  |

[[Back to top]](#) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to Model list]](../README.md#documentation-for-models) [[Back to README]](../README.md)

# **get_particles**
> Particles get_particles(simulation_id, job_index, time_index, species=species, if_none_match=if_none_match)

Get the particle positions at one saved time

Returns the positions of the particles at one saved time of a job's spatial stochastic results (Smoldyn; the dataset's info.outputs.particles is true), per species: species sorted by name, each one's positions [x, y, z] in micrometres in the order the results store them; or, with species, only that species (no species at all when it has no particles at that time). As an Arrow IPC stream (Accept: application/vnd.apache.arrow.stream; one row per particle in the same order, columns 'species' (dictionary-encoded string), 'x', 'y', 'z' (float64); the schema metadata carries vcell.timeIndex, vcell.time, vcell.species when asked for, and vcell.rowCount, which a reader must check) or as JSON, up to the JSON limit of values, 3 a particle (413 above it). Results without particle positions have none here (400). Readable by whoever can read the dataset's info. The ETag depends on that time's particle file, the species and the representation; send it back in If-None-Match to get 304 while they have not changed. Saving later times does not change it. Format: with no Accept header, or JSON and the Arrow stream at equal quality, the answer is JSON. A client that reads Arrow should send Accept: application/vnd.apache.arrow.stream alone (or rank JSON lower, for example application/json;q=0.5).

### Example

* OAuth Authentication (openId):
```python
import time
import os
import vcell_client
from vcell_client.models.particles import Particles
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
    api_instance = vcell_client.SimulationDataApi(api_client)
    simulation_id = '301234567' # str | The simulation.
    job_index = '0' # str | The job's index, from 0: its parameter scan point.
    time_index = 0 # int | The saved time: an index into the dataset's info.times, from 0.
    species = 'A(solution)' # str | Only the particles of this species, as the results name it; omit it for every species. (optional)
    if_none_match = '\"51be0f9a2c7d4e18\"' # str | The ETag of a copy the caller already has; 304 if the particles have not changed since. (optional)

    try:
        # Get the particle positions at one saved time
        api_response = api_instance.get_particles(simulation_id, job_index, time_index, species=species, if_none_match=if_none_match)
        print("The response of SimulationDataApi->get_particles:\n")
        pprint(api_response)
    except Exception as e:
        print("Exception when calling SimulationDataApi->get_particles: %s\n" % e)
```



### Parameters

Name | Type | Description  | Notes
------------- | ------------- | ------------- | -------------
 **simulation_id** | **str**| The simulation. | 
 **job_index** | **str**| The job&#39;s index, from 0: its parameter scan point. | 
 **time_index** | **int**| The saved time: an index into the dataset&#39;s info.times, from 0. | 
 **species** | **str**| Only the particles of this species, as the results name it; omit it for every species. | [optional] 
 **if_none_match** | **str**| The ETag of a copy the caller already has; 304 if the particles have not changed since. | [optional] 

### Return type

[**Particles**](Particles.md)

### Authorization

[openId](../README.md#openId)

### HTTP request headers

 - **Content-Type**: Not defined
 - **Accept**: application/json, application/vnd.apache.arrow.stream, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
**200** | The particles. |  * ETag - Identifies the version of the content returned (see the operation). <br>  * Cache-Control - private, no-cache: revalidate before reuse. <br>  |
**304** | Not modified: If-None-Match names the particles&#39; current version. |  * ETag - Identifies the version of the content returned (see the operation). <br>  * Cache-Control - private, no-cache: revalidate before reuse. <br>  |
**400** | Problem validation-failed: an id in the path is not valid (code invalid-id); timeIndex is missing (code required); timeIndex is not a whole number, species is empty, or a parameter is sent more than once (code invalid-value); timeIndex is not an index into the dataset&#39;s times (code out-of-range); the results are not spatial (code not-spatial); the results saved no particle positions (code no-particles). |  -  |
**401** | Problem not-authenticated: a token was sent but is invalid or expired, or this server does not allow anonymous data reads and the caller is anonymous or its login has no linked VCell account. |  * WWW-Authenticate - Bearer <br>  |
**403** | Problem forbidden: a token was sent for a login linked to more than one VCell account. |  -  |
**404** | Problem not-found: no such simulation, not one the caller can read, or no such job index. Problem no-results: the simulation has no results for this job yet (it has not run, or has written nothing readable yet). While a run of the simulation is active this can turn into results: ask again later; it does not mean the run failed. |  -  |
**406** | Problem about:blank: neither JSON nor the Arrow stream is acceptable. |  -  |
**413** | Problem too-large: the JSON form would have more values than its limit (ask for application/vnd.apache.arrow.stream, or for one species), or the set more particles than one response may carry (export the results instead). Also when a caller who is not signed in (no token, or a login with no linked VCell account) asks for more than this server reads for such callers at once: sign in. |  -  |
**426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
**429** | Problem too-many-requests: an anonymous caller (no token, or a login with no linked VCell account) is over its share of this server, per client address: a burst of requests, a rate a second or an hour, or a number of requests at once. The limits are this server&#39;s settings (per server instance; heavier requests cost more). The member &#39;reason&#39; says which: rate, hourly or concurrency. Wait Retry-After seconds and retry, or sign in, which removes these limits. |  * Retry-After - Seconds to wait before retrying. <br>  |
**500** | Problem internal-error: unexpected server error, such as a particle file that cannot be read. |  -  |
**503** | Problem service-unavailable: simulation storage did not answer in time or is busy, or the server is reading too much data now. Retry after the Retry-After header&#39;s seconds. Also when this server&#39;s capacity for anonymous callers is full (sign in, or retry after Retry-After seconds). |  * Retry-After - Seconds to wait before retrying. <br>  |

[[Back to top]](#) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to Model list]](../README.md#documentation-for-models) [[Back to README]](../README.md)

# **get_post_processing_image**
> PostProcessingImageValues get_post_processing_image(simulation_id, job_index, variable, time_index, if_none_match=if_none_match)

Get a post-processing image at one post-processing time

**Transitional (RPC-shaped).** Temporary port of RPC D18 `doDataOperation` (`DataProcessingOutputDataValuesOP`) for the 2027-01-05 RPC-free desktop cutover; not the final shape of this API. Do not copy this shape or add capabilities to it; see the style guide §0, \"Transitional RPC-shaped operations\".  Returns every pixel's value of a post-processing image variable at one post-processing time (timeIndex, an index into …/post-processing's times, not info.times), x fastest, then y, then z, as the desktop's post-processing viewer reads it. As an Arrow IPC stream (one non-nullable float64 column 'value'; schema metadata vcell.variable, vcell.timeIndex, vcell.time, vcell.valuesVersion and vcell.rowCount, which a reader must check) or JSON, up to the JSON limit of values. Readable by whoever can read the dataset's info. The ETag depends on the post-processing file, the variable, the time and the representation; send it back in If-None-Match to get 304 while they have not changed. Format: with no Accept header, or JSON and the Arrow stream at equal quality, the answer is JSON. A client that reads Arrow should send Accept: application/vnd.apache.arrow.stream alone (or rank JSON lower, for example application/json;q=0.5).

### Example

* OAuth Authentication (openId):
```python
import time
import os
import vcell_client
from vcell_client.models.post_processing_image_values import PostProcessingImageValues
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
    api_instance = vcell_client.SimulationDataApi(api_client)
    simulation_id = '301234567' # str | The simulation.
    job_index = '0' # str | The job's index, from 0: its parameter scan point.
    variable = 'fluor' # str | The image variable, as …/post-processing lists it (images[].name).
    time_index = 0 # int | The post-processing time: an index into …/post-processing's times, from 0.
    if_none_match = '\"51be0f9a2c7d4e18\"' # str | The ETag of a copy the caller already has; 304 if the values have not changed since. (optional)

    try:
        # Get a post-processing image at one post-processing time
        api_response = api_instance.get_post_processing_image(simulation_id, job_index, variable, time_index, if_none_match=if_none_match)
        print("The response of SimulationDataApi->get_post_processing_image:\n")
        pprint(api_response)
    except Exception as e:
        print("Exception when calling SimulationDataApi->get_post_processing_image: %s\n" % e)
```



### Parameters

Name | Type | Description  | Notes
------------- | ------------- | ------------- | -------------
 **simulation_id** | **str**| The simulation. | 
 **job_index** | **str**| The job&#39;s index, from 0: its parameter scan point. | 
 **variable** | **str**| The image variable, as …/post-processing lists it (images[].name). | 
 **time_index** | **int**| The post-processing time: an index into …/post-processing&#39;s times, from 0. | 
 **if_none_match** | **str**| The ETag of a copy the caller already has; 304 if the values have not changed since. | [optional] 

### Return type

[**PostProcessingImageValues**](PostProcessingImageValues.md)

### Authorization

[openId](../README.md#openId)

### HTTP request headers

 - **Content-Type**: Not defined
 - **Accept**: application/json, application/vnd.apache.arrow.stream, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
**200** | The image&#39;s values. |  * ETag - Identifies the version of the content returned (see the operation). <br>  * Cache-Control - private, no-cache: revalidate before reuse. <br>  |
**304** | Not modified: If-None-Match names the values&#39; current version. |  * ETag - Identifies the version of the content returned (see the operation). <br>  * Cache-Control - private, no-cache: revalidate before reuse. <br>  |
**400** | Problem validation-failed: an id in the path is not valid (code invalid-id); timeIndex is missing (code required), not a whole number or sent more than once (code invalid-value), or not an index into the post-processing times (code out-of-range); the variable is not an image of the post-processing results (code unknown-name). The dataset has no post-processing results (code no-output; info.outputs.postProcessing says whether it does). |  -  |
**401** | Problem not-authenticated: a token was sent but is invalid or expired, or this server does not allow anonymous data reads and the caller is anonymous or its login has no linked VCell account. |  * WWW-Authenticate - Bearer <br>  |
**403** | Problem forbidden: a token was sent for a login linked to more than one VCell account. |  -  |
**404** | Problem not-found: no such simulation, not one the caller can read, or no such job index. Problem no-results: the simulation has no results for this job yet (it has not run, or has written nothing readable yet). While a run of the simulation is active this can turn into results: ask again later; it does not mean the run failed. Also 404 not-found when this server does not serve post-processing results (the capabilities list data.post-processing when it does). |  -  |
**406** | Problem about:blank: neither JSON nor the Arrow stream is acceptable. |  -  |
**413** | Problem too-large: the image has more values than one response may carry (export the results instead), or the JSON form would be over its limit (ask for application/vnd.apache.arrow.stream). Also when a caller who is not signed in (no token, or a login with no linked VCell account) asks for more than this server reads for such callers at once: sign in. |  -  |
**426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
**429** | Problem too-many-requests: an anonymous caller (no token, or a login with no linked VCell account) is over its share of this server, per client address: a burst of requests, a rate a second or an hour, or a number of requests at once. The limits are this server&#39;s settings (per server instance; heavier requests cost more). The member &#39;reason&#39; says which: rate, hourly or concurrency. Wait Retry-After seconds and retry, or sign in, which removes these limits. |  * Retry-After - Seconds to wait before retrying. <br>  |
**500** | Problem internal-error: unexpected server error, such as a post-processing file that cannot be read. |  -  |
**503** | Problem service-unavailable: simulation storage did not answer in time or is busy, or the server is reading too much data now. Retry after the Retry-After header&#39;s seconds. Also when this server&#39;s capacity for anonymous callers is full (sign in, or retry after Retry-After seconds). |  * Retry-After - Seconds to wait before retrying. <br>  |

[[Back to top]](#) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to Model list]](../README.md#documentation-for-models) [[Back to README]](../README.md)

# **get_post_processing_info**
> PostProcessingInfo get_post_processing_info(simulation_id, job_index, statistics_from_time_index=statistics_from_time_index, if_none_match=if_none_match)

Get a job's post-processing results: times, statistics, images

**Transitional (RPC-shaped).** Temporary port of RPC D18 `doDataOperation` (`DataProcessingOutputInfoOP`) for the 2027-01-05 RPC-free desktop cutover; not the final shape of this API. Do not copy this shape or add capabilities to it; see the style guide §0, \"Transitional RPC-shaped operations\".  Returns the post-processing results a run saved (info.outputs.postProcessing is true): the post-processing times, every statistic channel with its value at each of those times, and each image variable's grid (sizes, origin, extent). The post-processing times can differ from info.times; the images and time series of the post-processing results are indexed by these. Readable by whoever can read the dataset's info. The ETag depends on the post-processing file; send it back in If-None-Match to get 304 while it has not changed. Statistics too many for one response are read a page at a time with statisticsFromTimeIndex.

### Example

* OAuth Authentication (openId):
```python
import time
import os
import vcell_client
from vcell_client.models.post_processing_info import PostProcessingInfo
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
    api_instance = vcell_client.SimulationDataApi(api_client)
    simulation_id = '301234567' # str | The simulation.
    job_index = '0' # str | The job's index, from 0: its parameter scan point.
    statistics_from_time_index = 0 # int | Optional. The statistics' values start at this post-processing time index and carry as many whole times as fit in one response: every statistic has the same number n of values, those of times from to from + n - 1, so the next page starts at from + n; check that every page has the same postProcessingVersion (the results did not change between pages). At or past the last time, the statistics' names and units without values (the times and images alone). Absent: every value, or 413 if they do not fit. (optional)
    if_none_match = '\"51be0f9a2c7d4e18\"' # str | The ETag of a copy the caller already has; 304 if it has not changed since. (optional)

    try:
        # Get a job's post-processing results: times, statistics, images
        api_response = api_instance.get_post_processing_info(simulation_id, job_index, statistics_from_time_index=statistics_from_time_index, if_none_match=if_none_match)
        print("The response of SimulationDataApi->get_post_processing_info:\n")
        pprint(api_response)
    except Exception as e:
        print("Exception when calling SimulationDataApi->get_post_processing_info: %s\n" % e)
```



### Parameters

Name | Type | Description  | Notes
------------- | ------------- | ------------- | -------------
 **simulation_id** | **str**| The simulation. | 
 **job_index** | **str**| The job&#39;s index, from 0: its parameter scan point. | 
 **statistics_from_time_index** | **int**| Optional. The statistics&#39; values start at this post-processing time index and carry as many whole times as fit in one response: every statistic has the same number n of values, those of times from to from + n - 1, so the next page starts at from + n; check that every page has the same postProcessingVersion (the results did not change between pages). At or past the last time, the statistics&#39; names and units without values (the times and images alone). Absent: every value, or 413 if they do not fit. | [optional] 
 **if_none_match** | **str**| The ETag of a copy the caller already has; 304 if it has not changed since. | [optional] 

### Return type

[**PostProcessingInfo**](PostProcessingInfo.md)

### Authorization

[openId](../README.md#openId)

### HTTP request headers

 - **Content-Type**: Not defined
 - **Accept**: application/json, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
**200** | The post-processing results&#39; catalogue. |  * ETag - Identifies the version of the content returned (see the operation). <br>  * Cache-Control - private, no-cache: revalidate before reuse. <br>  |
**304** | Not modified: If-None-Match names the current version. |  * ETag - Identifies the version of the content returned (see the operation). <br>  * Cache-Control - private, no-cache: revalidate before reuse. <br>  |
**400** | Problem validation-failed: an id in the path is not valid (code invalid-id); statisticsFromTimeIndex is repeated or not a whole number from 0 (code invalid-value). The dataset has no post-processing results (code no-output; info.outputs.postProcessing says whether it does). |  -  |
**401** | Problem not-authenticated: a token was sent but is invalid or expired, or this server does not allow anonymous data reads and the caller is anonymous or its login has no linked VCell account. |  * WWW-Authenticate - Bearer <br>  |
**403** | Problem forbidden: a token was sent for a login linked to more than one VCell account. |  -  |
**404** | Problem not-found: no such simulation, not one the caller can read, or no such job index. Problem no-results: the simulation has no results for this job yet (it has not run, or has written nothing readable yet). While a run of the simulation is active this can turn into results: ask again later; it does not mean the run failed. Also 404 not-found when this server does not serve post-processing results (the capabilities list data.post-processing when it does). |  -  |
**406** | Problem about:blank: JSON is not acceptable. |  -  |
**413** | Problem too-large: without statisticsFromTimeIndex, the statistics have more values than the JSON limit (ask for them a page at a time); with it, more statistics than the limit at a single time (export the results instead). Also when a caller who is not signed in (no token, or a login with no linked VCell account) asks for more than this server reads for such callers at once: sign in. |  -  |
**426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
**429** | Problem too-many-requests: an anonymous caller (no token, or a login with no linked VCell account) is over its share of this server, per client address: a burst of requests, a rate a second or an hour, or a number of requests at once. The limits are this server&#39;s settings (per server instance; heavier requests cost more). The member &#39;reason&#39; says which: rate, hourly or concurrency. Wait Retry-After seconds and retry, or sign in, which removes these limits. |  * Retry-After - Seconds to wait before retrying. <br>  |
**500** | Problem internal-error: unexpected server error, such as a post-processing file that cannot be read. |  -  |
**503** | Problem service-unavailable: simulation storage did not answer in time or is busy, or the server is reading too much data now. Retry after the Retry-After header&#39;s seconds. Also when this server&#39;s capacity for anonymous callers is full (sign in, or retry after Retry-After seconds). |  * Retry-After - Seconds to wait before retrying. <br>  |

[[Back to top]](#) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to Model list]](../README.md#documentation-for-models) [[Back to README]](../README.md)

# **get_vtu_field_values**
> VtuFieldValues get_vtu_field_values(simulation_id, job_index, domain, time_index, variable, if_none_match=if_none_match)

Get the values of one VTU variable at one saved time

**Transitional (RPC-shaped).** Temporary port of RPC D22 `getVtuMeshData` for the 2027-01-05 RPC-free desktop cutover; not the final shape of this API. Do not copy this shape or add capabilities to it; see the style guide §0, \"Transitional RPC-shaped operations\".  Returns the values of one variable of a job's VTU meshes at one saved time, one per cell (or point) of the variable's VTU mesh, in the mesh's order, as the desktop's 3D viewer reads them. The variable is named by its name and domain, as getVtuVariables lists it; functions stored with the results are evaluated on the server. A value is missing (null in JSON, a cleared validity bit in Arrow) where the results stored none. As an Arrow IPC stream (one float64 column 'value'; the schema metadata carries vcell.variable, vcell.domain, vcell.timeIndex, vcell.time, vcell.valuesVersion and vcell.rowCount, which a reader must check) or as JSON, up to the JSON limit of values (413 above it). Only results with VTU meshes, as the dataset's info.outputs.vtu says: Chombo results saved in Chombo's format, and moving boundary results (finite volume results have the mesh endpoints instead, and Chombo results saved only in VCell's format the field values and the Chombo mesh file); others are 400 unsupported-format. Readable by whoever can read the dataset's info. The ETag is the valuesVersion, which also depends on the representation; send it back in If-None-Match to get 304 while the values have not changed. Format: with no Accept header, or JSON and the Arrow stream at equal quality, the answer is JSON. A client that reads Arrow should send Accept: application/vnd.apache.arrow.stream alone (or rank JSON lower, for example application/json;q=0.5).

### Example

* OAuth Authentication (openId):
```python
import time
import os
import vcell_client
from vcell_client.models.vtu_field_values import VtuFieldValues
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
    api_instance = vcell_client.SimulationDataApi(api_client)
    simulation_id = '301234567' # str | The simulation.
    job_index = '0' # str | The job's index, from 0: its parameter scan point.
    domain = 'subdomain1' # str | The variable's VTU domain, as getVtuVariables lists it.
    time_index = 0 # int | The saved time: an index into the dataset's info.times, from 0.
    variable = 'C_cyt' # str | The variable's name, as getVtuVariables lists it.
    if_none_match = '\"51be0f9a2c7d4e18\"' # str | The ETag of a copy the caller already has; 304 if the values have not changed since. (optional)

    try:
        # Get the values of one VTU variable at one saved time
        api_response = api_instance.get_vtu_field_values(simulation_id, job_index, domain, time_index, variable, if_none_match=if_none_match)
        print("The response of SimulationDataApi->get_vtu_field_values:\n")
        pprint(api_response)
    except Exception as e:
        print("Exception when calling SimulationDataApi->get_vtu_field_values: %s\n" % e)
```



### Parameters

Name | Type | Description  | Notes
------------- | ------------- | ------------- | -------------
 **simulation_id** | **str**| The simulation. | 
 **job_index** | **str**| The job&#39;s index, from 0: its parameter scan point. | 
 **domain** | **str**| The variable&#39;s VTU domain, as getVtuVariables lists it. | 
 **time_index** | **int**| The saved time: an index into the dataset&#39;s info.times, from 0. | 
 **variable** | **str**| The variable&#39;s name, as getVtuVariables lists it. | 
 **if_none_match** | **str**| The ETag of a copy the caller already has; 304 if the values have not changed since. | [optional] 

### Return type

[**VtuFieldValues**](VtuFieldValues.md)

### Authorization

[openId](../README.md#openId)

### HTTP request headers

 - **Content-Type**: Not defined
 - **Accept**: application/json, application/vnd.apache.arrow.stream, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
**200** | The values. |  * ETag - Identifies the version of the content returned (see the operation). <br>  * Cache-Control - private, no-cache: revalidate before reuse. <br>  |
**304** | Not modified: If-None-Match names the values&#39; current version. |  * ETag - Identifies the version of the content returned (see the operation). <br>  * Cache-Control - private, no-cache: revalidate before reuse. <br>  |
**400** | Problem validation-failed: an id in the path is not valid (code invalid-id); variable, domain or timeIndex is missing (code required); timeIndex is not a whole number, or a parameter is sent more than once (code invalid-value); timeIndex is not an index into the dataset&#39;s times (code out-of-range); getVtuVariables lists no such variable in that domain (code unknown-name); the results have no VTU values of the variable (code unsupported-variable); the results have no VTU meshes (info.outputs.vtu is false; code unsupported-format). |  -  |
**401** | Problem not-authenticated: a token was sent but is invalid or expired, or this server does not allow anonymous data reads and the caller is anonymous or its login has no linked VCell account. |  * WWW-Authenticate - Bearer <br>  |
**403** | Problem forbidden: a token was sent for a login linked to more than one VCell account. |  -  |
**404** | Problem not-found: no such simulation, not one the caller can read, or no such job index. Problem no-results: the simulation has no results for this job yet (it has not run, or has written nothing readable yet). While a run of the simulation is active this can turn into results: ask again later; it does not mean the run failed. |  -  |
**406** | Problem about:blank: neither JSON nor the Arrow stream is acceptable. |  -  |
**413** | Problem too-large: the JSON form would have more values than its limit (ask for application/vnd.apache.arrow.stream), or the variable more values than one response may carry. Also when a caller who is not signed in (no token, or a login with no linked VCell account) asks for more than this server reads for such callers at once: sign in. |  -  |
**426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
**429** | Problem too-many-requests: an anonymous caller (no token, or a login with no linked VCell account) is over its share of this server, per client address: a burst of requests, a rate a second or an hour, or a number of requests at once. The limits are this server&#39;s settings (per server instance; heavier requests cost more). The member &#39;reason&#39; says which: rate, hourly or concurrency. Wait Retry-After seconds and retry, or sign in, which removes these limits. |  * Retry-After - Seconds to wait before retrying. <br>  |
**500** | Problem internal-error: unexpected server error, such as values that cannot be read or a stored function that cannot be evaluated. |  -  |
**503** | Problem service-unavailable: simulation storage did not answer in time or is busy, or the server is reading too much data now. Retry after the Retry-After header&#39;s seconds. Also when this server&#39;s capacity for anonymous callers is full (sign in, or retry after Retry-After seconds). |  * Retry-After - Seconds to wait before retrying. <br>  |

[[Back to top]](#) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to Model list]](../README.md#documentation-for-models) [[Back to README]](../README.md)

# **get_vtu_meshes**
> VtuMeshes get_vtu_meshes(simulation_id, job_index, time_index, if_none_match=if_none_match)

Get a job's VTU meshes at one saved time

**Transitional (RPC-shaped).** Temporary port of RPC D21 `getEmptyVtuMeshFiles` for the 2027-01-05 RPC-free desktop cutover; not the final shape of this API. Do not copy this shape or add capabilities to it; see the style guide §0, \"Transitional RPC-shaped operations\".  Returns the VTU meshes of one saved time of a job's results, one per VTU domain, as the desktop's 3D viewer reads them: as an Arrow IPC stream (Accept: application/vnd.apache.arrow.stream; one row per domain, with columns 'domain' (string), 'time' (float64) and 'content' (binary, the VTU file's bytes unchanged); the schema metadata carries vcell.timeIndex, vcell.meshVersion and vcell.rowCount, which a reader must check) or as JSON (the files in base64), up to the JSON limit of bytes (413 above it). Chombo results have one mesh, at time index 0; moving boundary results one per saved time. The server writes the VTU files on first use, into its own scratch space, never into the results. Only results with VTU meshes, as the dataset's info.outputs.vtu says: Chombo results saved in Chombo's format, and moving boundary results (finite volume results have the mesh endpoints instead, and Chombo results saved only in VCell's format the field values and the Chombo mesh file); others are 400 unsupported-format. Readable by whoever can read the dataset's info. The ETag depends on the meshVersion and the representation; send it back in If-None-Match to get 304 while the mesh has not changed. Format: with no Accept header, or JSON and the Arrow stream at equal quality, the answer is JSON. A client that reads Arrow should send Accept: application/vnd.apache.arrow.stream alone (or rank JSON lower, for example application/json;q=0.5).

### Example

* OAuth Authentication (openId):
```python
import time
import os
import vcell_client
from vcell_client.models.vtu_meshes import VtuMeshes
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
    api_instance = vcell_client.SimulationDataApi(api_client)
    simulation_id = '301234567' # str | The simulation.
    job_index = '0' # str | The job's index, from 0: its parameter scan point.
    time_index = 0 # int | The saved time: an index into the dataset's info.times, from 0 (only 0 for Chombo results).
    if_none_match = '\"51be0f9a2c7d4e18\"' # str | The ETag of a copy the caller already has; 304 if the meshes have not changed since. (optional)

    try:
        # Get a job's VTU meshes at one saved time
        api_response = api_instance.get_vtu_meshes(simulation_id, job_index, time_index, if_none_match=if_none_match)
        print("The response of SimulationDataApi->get_vtu_meshes:\n")
        pprint(api_response)
    except Exception as e:
        print("Exception when calling SimulationDataApi->get_vtu_meshes: %s\n" % e)
```



### Parameters

Name | Type | Description  | Notes
------------- | ------------- | ------------- | -------------
 **simulation_id** | **str**| The simulation. | 
 **job_index** | **str**| The job&#39;s index, from 0: its parameter scan point. | 
 **time_index** | **int**| The saved time: an index into the dataset&#39;s info.times, from 0 (only 0 for Chombo results). | 
 **if_none_match** | **str**| The ETag of a copy the caller already has; 304 if the meshes have not changed since. | [optional] 

### Return type

[**VtuMeshes**](VtuMeshes.md)

### Authorization

[openId](../README.md#openId)

### HTTP request headers

 - **Content-Type**: Not defined
 - **Accept**: application/json, application/vnd.apache.arrow.stream, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
**200** | The meshes. |  * ETag - Identifies the version of the content returned (see the operation). <br>  * Cache-Control - private, no-cache: revalidate before reuse. <br>  |
**304** | Not modified: If-None-Match names the meshes&#39; current version. |  * ETag - Identifies the version of the content returned (see the operation). <br>  * Cache-Control - private, no-cache: revalidate before reuse. <br>  |
**400** | Problem validation-failed: an id in the path is not valid (code invalid-id); timeIndex is missing (code required); timeIndex is not a whole number, or is sent more than once (code invalid-value); timeIndex is not an index into the dataset&#39;s times, or is not 0 for Chombo results (code out-of-range); the results have no VTU meshes (info.outputs.vtu is false; code unsupported-format). |  -  |
**401** | Problem not-authenticated: a token was sent but is invalid or expired, or this server does not allow anonymous data reads and the caller is anonymous or its login has no linked VCell account. |  * WWW-Authenticate - Bearer <br>  |
**403** | Problem forbidden: a token was sent for a login linked to more than one VCell account. |  -  |
**404** | Problem not-found: no such simulation, not one the caller can read, or no such job index. Problem no-results: the simulation has no results for this job yet (it has not run, or has written nothing readable yet). While a run of the simulation is active this can turn into results: ask again later; it does not mean the run failed. |  -  |
**406** | Problem about:blank: neither JSON nor the Arrow stream is acceptable. |  -  |
**413** | Problem too-large: the JSON form would carry more bytes than its limit (ask for application/vnd.apache.arrow.stream), or the meshes are larger than one response may carry. Also when a caller who is not signed in (no token, or a login with no linked VCell account) asks for more than this server reads for such callers at once: sign in. |  -  |
**426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
**429** | Problem too-many-requests: an anonymous caller (no token, or a login with no linked VCell account) is over its share of this server, per client address: a burst of requests, a rate a second or an hour, or a number of requests at once. The limits are this server&#39;s settings (per server instance; heavier requests cost more). The member &#39;reason&#39; says which: rate, hourly or concurrency. Wait Retry-After seconds and retry, or sign in, which removes these limits. |  * Retry-After - Seconds to wait before retrying. <br>  |
**500** | Problem internal-error: unexpected server error, such as results whose VTU meshes cannot be written. |  -  |
**503** | Problem service-unavailable: simulation storage did not answer in time or is busy, or the server is reading too much data now. Retry after the Retry-After header&#39;s seconds. Also when this server&#39;s capacity for anonymous callers is full (sign in, or retry after Retry-After seconds). |  * Retry-After - Seconds to wait before retrying. <br>  |

[[Back to top]](#) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to Model list]](../README.md#documentation-for-models) [[Back to README]](../README.md)

# **get_vtu_variables**
> VtuVariables get_vtu_variables(simulation_id, job_index, if_none_match=if_none_match)

Get the variables of a job's VTU meshes

**Transitional (RPC-shaped).** Temporary port of RPC D23 `getVtuVarInfos` for the 2027-01-05 RPC-free desktop cutover; not the final shape of this API. Do not copy this shape or add capabilities to it; see the style guide §0, \"Transitional RPC-shaped operations\".  Returns the variables of the VTU meshes of a job's results, as the desktop's 3D viewer lists them: each named by its name and VTU domain, with the kind of domain, whether its values are on cells or points, and whether it is a quantity of the mesh itself. Only results with VTU meshes, as the dataset's info.outputs.vtu says: Chombo results saved in Chombo's format, and moving boundary results (finite volume results have the mesh endpoints instead, and Chombo results saved only in VCell's format the field values and the Chombo mesh file); others are 400 unsupported-format. Readable by whoever can read the dataset's info. The ETag depends on the results' version; send it back in If-None-Match to get 304 while they have not changed.

### Example

* OAuth Authentication (openId):
```python
import time
import os
import vcell_client
from vcell_client.models.vtu_variables import VtuVariables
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
    api_instance = vcell_client.SimulationDataApi(api_client)
    simulation_id = '301234567' # str | The simulation.
    job_index = '0' # str | The job's index, from 0: its parameter scan point.
    if_none_match = '\"51be0f9a2c7d4e18\"' # str | The ETag of a copy the caller already has; 304 if the variables have not changed since. (optional)

    try:
        # Get the variables of a job's VTU meshes
        api_response = api_instance.get_vtu_variables(simulation_id, job_index, if_none_match=if_none_match)
        print("The response of SimulationDataApi->get_vtu_variables:\n")
        pprint(api_response)
    except Exception as e:
        print("Exception when calling SimulationDataApi->get_vtu_variables: %s\n" % e)
```



### Parameters

Name | Type | Description  | Notes
------------- | ------------- | ------------- | -------------
 **simulation_id** | **str**| The simulation. | 
 **job_index** | **str**| The job&#39;s index, from 0: its parameter scan point. | 
 **if_none_match** | **str**| The ETag of a copy the caller already has; 304 if the variables have not changed since. | [optional] 

### Return type

[**VtuVariables**](VtuVariables.md)

### Authorization

[openId](../README.md#openId)

### HTTP request headers

 - **Content-Type**: Not defined
 - **Accept**: application/json, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
**200** | The variables. |  * ETag - Identifies the version of the content returned (see the operation). <br>  * Cache-Control - private, no-cache: revalidate before reuse. <br>  |
**304** | Not modified: If-None-Match names the variables&#39; current version. |  * ETag - Identifies the version of the content returned (see the operation). <br>  * Cache-Control - private, no-cache: revalidate before reuse. <br>  |
**400** | Problem validation-failed: an id in the path is not valid (code invalid-id); the results have no VTU meshes (info.outputs.vtu is false; code unsupported-format). |  -  |
**401** | Problem not-authenticated: a token was sent but is invalid or expired, or this server does not allow anonymous data reads and the caller is anonymous or its login has no linked VCell account. |  * WWW-Authenticate - Bearer <br>  |
**403** | Problem forbidden: a token was sent for a login linked to more than one VCell account. |  -  |
**404** | Problem not-found: no such simulation, not one the caller can read, or no such job index. Problem no-results: the simulation has no results for this job yet (it has not run, or has written nothing readable yet). While a run of the simulation is active this can turn into results: ask again later; it does not mean the run failed. |  -  |
**426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
**429** | Problem too-many-requests: an anonymous caller (no token, or a login with no linked VCell account) is over its share of this server, per client address: a burst of requests, a rate a second or an hour, or a number of requests at once. The limits are this server&#39;s settings (per server instance; heavier requests cost more). The member &#39;reason&#39; says which: rate, hourly or concurrency. Wait Retry-After seconds and retry, or sign in, which removes these limits. |  * Retry-After - Seconds to wait before retrying. <br>  |
**500** | Problem internal-error: unexpected server error, such as results that cannot be read. |  -  |
**503** | Problem service-unavailable: simulation storage did not answer in time or is busy, or the server is reading too much data now. Retry after the Retry-After header&#39;s seconds. Also when this server&#39;s capacity for anonymous callers is full (sign in, or retry after Retry-After seconds). |  * Retry-After - Seconds to wait before retrying. <br>  |

[[Back to top]](#) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to Model list]](../README.md#documentation-for-models) [[Back to README]](../README.md)

# **query_fenics_bundle_files**
> FenicsBundleFiles query_fenics_bundle_files(simulation_id, job_index, fenics_bundle_files_query)

Get several files of a job's FEniCSx results bundle

**Transitional (RPC-shaped).** Temporary port of RPC D12 `getFenicsBundleFiles` for the 2027-01-05 RPC-free desktop cutover; not the final shape of this API. Do not copy this shape or add capabilities to it; see the style guide §0, \"Transitional RPC-shaped operations\".  Returns files of a job's FEniCSx results bundle, by their paths relative to the bundle (1 to 256): for the longest prefix of the paths that fits in one reply (8 MB of files, the first file always), one entry per path in request order, without content where the bundle has no such file (yet); the client asks again for the rest. As an Arrow IPC stream (Accept: application/vnd.apache.arrow.stream; columns 'path' (string) and 'content' (binary, null when absent); the schema metadata carries vcell.rowCount, which a reader must check) or as JSON (the files in base64, within the JSON limit of bytes). A safe, side-effect-free query: POST only because its body may be long. Readable by whoever can read the dataset's info; not cached. Desktop transport: the bundle's layout is the FEniCSx solver's, not a stable public contract; it may change with the solver. Format: with no Accept header, or JSON and the Arrow stream at equal quality, the answer is JSON. A client that reads Arrow should send Accept: application/vnd.apache.arrow.stream alone (or rank JSON lower, for example application/json;q=0.5).

### Example

* OAuth Authentication (openId):
```python
import time
import os
import vcell_client
from vcell_client.models.fenics_bundle_files import FenicsBundleFiles
from vcell_client.models.fenics_bundle_files_query import FenicsBundleFilesQuery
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
    api_instance = vcell_client.SimulationDataApi(api_client)
    simulation_id = '301234567' # str | The simulation.
    job_index = '0' # str | The job's index, from 0: its parameter scan point.
    fenics_bundle_files_query = vcell_client.FenicsBundleFilesQuery() # FenicsBundleFilesQuery | 

    try:
        # Get several files of a job's FEniCSx results bundle
        api_response = api_instance.query_fenics_bundle_files(simulation_id, job_index, fenics_bundle_files_query)
        print("The response of SimulationDataApi->query_fenics_bundle_files:\n")
        pprint(api_response)
    except Exception as e:
        print("Exception when calling SimulationDataApi->query_fenics_bundle_files: %s\n" % e)
```



### Parameters

Name | Type | Description  | Notes
------------- | ------------- | ------------- | -------------
 **simulation_id** | **str**| The simulation. | 
 **job_index** | **str**| The job&#39;s index, from 0: its parameter scan point. | 
 **fenics_bundle_files_query** | [**FenicsBundleFilesQuery**](FenicsBundleFilesQuery.md)|  | 

### Return type

[**FenicsBundleFiles**](FenicsBundleFiles.md)

### Authorization

[openId](../README.md#openId)

### HTTP request headers

 - **Content-Type**: application/json
 - **Accept**: application/json, application/vnd.apache.arrow.stream, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
**200** | The files of a prefix of the paths. |  * Cache-Control - private, no-cache: revalidate before reuse. <br>  |
**400** | Problem bad-request: the body is not JSON of this shape. Problem validation-failed: an id in the path is not valid (code invalid-id); paths is missing or empty (code required); more than 256 paths (code too-many); a path is not a plain path relative to the bundle, escapes it or is not a regular file of it (code invalid-value); the results are not FEniCSx results (code unsupported-format). |  -  |
**401** | Problem not-authenticated: a token was sent but is invalid or expired, or this server does not allow anonymous data reads and the caller is anonymous or its login has no linked VCell account. |  * WWW-Authenticate - Bearer <br>  |
**403** | Problem forbidden: a token was sent for a login linked to more than one VCell account. |  -  |
**404** | Problem not-found: no such simulation, not one the caller can read, or no such job index. Problem no-results: the simulation has no results for this job yet (it has not run, or has written nothing readable yet). While a run of the simulation is active this can turn into results: ask again later; it does not mean the run failed. |  -  |
**406** | Problem about:blank: neither JSON nor the Arrow stream is acceptable. |  -  |
**411** | Problem about:blank: the request has no Content-Length (a chunked body); send the body with its length. |  -  |
**413** | Problem request-too-large: a body over 1 MB (code too-many on field body). Problem too-large: a file is larger than one response may carry, or than the JSON limit (ask for application/vnd.apache.arrow.stream). Also when a caller who is not signed in (no token, or a login with no linked VCell account) asks for more than this server reads for such callers at once: sign in. |  -  |
**415** | Problem about:blank: the body is not application/json. |  -  |
**426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
**429** | Problem too-many-requests: an anonymous caller (no token, or a login with no linked VCell account) is over its share of this server, per client address: a burst of requests, a rate a second or an hour, or a number of requests at once. The limits are this server&#39;s settings (per server instance; heavier requests cost more). The member &#39;reason&#39; says which: rate, hourly or concurrency. Wait Retry-After seconds and retry, or sign in, which removes these limits. |  * Retry-After - Seconds to wait before retrying. <br>  |
**500** | Problem internal-error: unexpected server error, such as a file that cannot be read. |  -  |
**503** | Problem service-unavailable: simulation storage did not answer in time or is busy, or the server is reading too much data now. Retry after the Retry-After header&#39;s seconds. Also when this server&#39;s capacity for anonymous callers is full (sign in, or retry after Retry-After seconds). |  * Retry-After - Seconds to wait before retrying. <br>  |

[[Back to top]](#) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to Model list]](../README.md#documentation-for-models) [[Back to README]](../README.md)

# **query_fenics_bundle_located_samples**
> FenicsLocatedSamples query_fenics_bundle_located_samples(simulation_id, job_index, fenics_located_samples_query)

Locate points in a job's moving FEniCSx mesh row by row

**Transitional (RPC-shaped).** Temporary port of RPC D10 `getFenicsBundleLocatedSamples` for the 2027-01-05 RPC-free desktop cutover; not the final shape of this API. Do not copy this shape or add capabilities to it; see the style guide §0, \"Transitional RPC-shaped operations\".  Locates lab-frame points (1 to 4,096, x, y, z) in a moving FEniCSx mesh at each row (1 to 1,000), as the desktop locates them, and returns per answered row the cell each point fell in (its index, VTK type and vertices), the located cells' vertices with their positions in that row, and the arrays' values (0 to 16 arrays) at those vertices, for the longest prefix of the rows that fits in one reply's values and work; the client asks again for the rest. A safe, side-effect-free query: POST only because its body may be long. Readable by whoever can read the dataset's info; not cached. Desktop transport: the bundle's layout is the FEniCSx solver's, not a stable public contract; it may change with the solver.

### Example

* OAuth Authentication (openId):
```python
import time
import os
import vcell_client
from vcell_client.models.fenics_located_samples import FenicsLocatedSamples
from vcell_client.models.fenics_located_samples_query import FenicsLocatedSamplesQuery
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
    api_instance = vcell_client.SimulationDataApi(api_client)
    simulation_id = '301234567' # str | The simulation.
    job_index = '0' # str | The job's index, from 0: its parameter scan point.
    fenics_located_samples_query = vcell_client.FenicsLocatedSamplesQuery() # FenicsLocatedSamplesQuery | 

    try:
        # Locate points in a job's moving FEniCSx mesh row by row
        api_response = api_instance.query_fenics_bundle_located_samples(simulation_id, job_index, fenics_located_samples_query)
        print("The response of SimulationDataApi->query_fenics_bundle_located_samples:\n")
        pprint(api_response)
    except Exception as e:
        print("Exception when calling SimulationDataApi->query_fenics_bundle_located_samples: %s\n" % e)
```



### Parameters

Name | Type | Description  | Notes
------------- | ------------- | ------------- | -------------
 **simulation_id** | **str**| The simulation. | 
 **job_index** | **str**| The job&#39;s index, from 0: its parameter scan point. | 
 **fenics_located_samples_query** | [**FenicsLocatedSamplesQuery**](FenicsLocatedSamplesQuery.md)|  | 

### Return type

[**FenicsLocatedSamples**](FenicsLocatedSamples.md)

### Authorization

[openId](../README.md#openId)

### HTTP request headers

 - **Content-Type**: application/json
 - **Accept**: application/json, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
**200** | The located samples of a prefix of the rows. |  * Cache-Control - private, no-cache: revalidate before reuse. <br>  |
**400** | Problem bad-request: the body is not JSON of this shape. Problem validation-failed: an id in the path is not valid (code invalid-id); meshPath, coordsPath, arrays, points or rows is missing (code required); more than 16 arrays, 4,096 points or 1,000 rows (code too-many); a path is not a plain relative path or names no file of the bundle, points are not finite x, y, z triples, the arrays do not fit the mesh, or a row is negative (code invalid-value); a row is past the arrays&#39; rows (code out-of-range); the results are not FEniCSx results (code unsupported-format). |  -  |
**401** | Problem not-authenticated: a token was sent but is invalid or expired, or this server does not allow anonymous data reads and the caller is anonymous or its login has no linked VCell account. |  * WWW-Authenticate - Bearer <br>  |
**403** | Problem forbidden: a token was sent for a login linked to more than one VCell account. |  -  |
**404** | Problem not-found: no such simulation, not one the caller can read, or no such job index. Problem no-results: the simulation has no results for this job yet (it has not run, or has written nothing readable yet). While a run of the simulation is active this can turn into results: ask again later; it does not mean the run failed. |  -  |
**411** | Problem about:blank: the request has no Content-Length (a chunked body); send the body with its length. |  -  |
**413** | Problem request-too-large: a body over 1 MB (code too-many on field body). Problem too-large: the reply needs more server memory than one read may hold, or the first row&#39;s located samples are more values than one reply (ask for fewer points or arrays). Also when a caller who is not signed in (no token, or a login with no linked VCell account) asks for more than this server reads for such callers at once: sign in. |  -  |
**415** | Problem about:blank: the body is not application/json. |  -  |
**426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
**429** | Problem too-many-requests: an anonymous caller (no token, or a login with no linked VCell account) is over its share of this server, per client address: a burst of requests, a rate a second or an hour, or a number of requests at once. The limits are this server&#39;s settings (per server instance; heavier requests cost more). The member &#39;reason&#39; says which: rate, hourly or concurrency. Wait Retry-After seconds and retry, or sign in, which removes these limits. |  * Retry-After - Seconds to wait before retrying. <br>  |
**500** | Problem internal-error: unexpected server error, such as a mesh that cannot be parsed. |  -  |
**503** | Problem service-unavailable: simulation storage did not answer in time or is busy, or the server is reading too much data now. Retry after the Retry-After header&#39;s seconds. Also when this server&#39;s capacity for anonymous callers is full (sign in, or retry after Retry-After seconds). |  * Retry-After - Seconds to wait before retrying. <br>  |

[[Back to top]](#) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to Model list]](../README.md#documentation-for-models) [[Back to README]](../README.md)

# **query_fenics_bundle_samples**
> FenicsSamples query_fenics_bundle_samples(simulation_id, job_index, fenics_samples_query)

Get some values of some arrays of a job's FEniCSx results bundle

**Transitional (RPC-shaped).** Temporary port of RPC D11 `getFenicsBundleSamples` for the 2027-01-05 RPC-free desktop cutover; not the final shape of this API. Do not copy this shape or add capabilities to it; see the style guide §0, \"Transitional RPC-shaped operations\".  Returns, for each array (1 to 16, relative to the bundle, all of one row length), at each row (1 to 1,000), its values at the indices (1 to 65,536, strictly increasing), decoded on the server, for the longest prefix of the rows that fits in one reply (2^20 values for Arrow, the JSON limit for JSON); the client asks again for the rest. An unwritten row holds the array's fill value and is marked unwritten. As an Arrow IPC stream (Accept: application/vnd.apache.arrow.stream; one row per (array, answered row), array-major, with columns 'array' (int32, an index into arrays), 'row' (int32), 'written' (bool) and 'values' (fixed-size list of float64, one per index); the schema metadata carries vcell.arrays, vcell.indices and vcell.rowCount, which a reader must check) or as JSON. A safe, side-effect-free query: POST only because its body may be long. Readable by whoever can read the dataset's info; not cached. Desktop transport: the bundle's layout is the FEniCSx solver's, not a stable public contract; it may change with the solver. Format: with no Accept header, or JSON and the Arrow stream at equal quality, the answer is JSON. A client that reads Arrow should send Accept: application/vnd.apache.arrow.stream alone (or rank JSON lower, for example application/json;q=0.5).

### Example

* OAuth Authentication (openId):
```python
import time
import os
import vcell_client
from vcell_client.models.fenics_samples import FenicsSamples
from vcell_client.models.fenics_samples_query import FenicsSamplesQuery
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
    api_instance = vcell_client.SimulationDataApi(api_client)
    simulation_id = '301234567' # str | The simulation.
    job_index = '0' # str | The job's index, from 0: its parameter scan point.
    fenics_samples_query = vcell_client.FenicsSamplesQuery() # FenicsSamplesQuery | 

    try:
        # Get some values of some arrays of a job's FEniCSx results bundle
        api_response = api_instance.query_fenics_bundle_samples(simulation_id, job_index, fenics_samples_query)
        print("The response of SimulationDataApi->query_fenics_bundle_samples:\n")
        pprint(api_response)
    except Exception as e:
        print("Exception when calling SimulationDataApi->query_fenics_bundle_samples: %s\n" % e)
```



### Parameters

Name | Type | Description  | Notes
------------- | ------------- | ------------- | -------------
 **simulation_id** | **str**| The simulation. | 
 **job_index** | **str**| The job&#39;s index, from 0: its parameter scan point. | 
 **fenics_samples_query** | [**FenicsSamplesQuery**](FenicsSamplesQuery.md)|  | 

### Return type

[**FenicsSamples**](FenicsSamples.md)

### Authorization

[openId](../README.md#openId)

### HTTP request headers

 - **Content-Type**: application/json
 - **Accept**: application/json, application/vnd.apache.arrow.stream, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
**200** | The samples of a prefix of the rows. |  * Cache-Control - private, no-cache: revalidate before reuse. <br>  |
**400** | Problem bad-request: the body is not JSON of this shape. Problem validation-failed: an id in the path is not valid (code invalid-id); arrays, indices or rows is missing or empty (code required); more than 16 arrays, 65,536 indices or 1,000 rows (code too-many); an array path is not a plain relative path or names no array of the bundle, indices are not strictly increasing from 0 or lie outside a row, the arrays&#39; rows differ in length, or a row is negative (code invalid-value); a row is past the arrays&#39; rows (code out-of-range); the results are not FEniCSx results (code unsupported-format). |  -  |
**401** | Problem not-authenticated: a token was sent but is invalid or expired, or this server does not allow anonymous data reads and the caller is anonymous or its login has no linked VCell account. |  * WWW-Authenticate - Bearer <br>  |
**403** | Problem forbidden: a token was sent for a login linked to more than one VCell account. |  -  |
**404** | Problem not-found: no such simulation, not one the caller can read, or no such job index. Problem no-results: the simulation has no results for this job yet (it has not run, or has written nothing readable yet). While a run of the simulation is active this can turn into results: ask again later; it does not mean the run failed. |  -  |
**406** | Problem about:blank: neither JSON nor the Arrow stream is acceptable. |  -  |
**411** | Problem about:blank: the request has no Content-Length (a chunked body); send the body with its length. |  -  |
**413** | Problem request-too-large: a body over 1 MB (code too-many on field body). Problem too-large: the samples need more server memory than one read may hold, or one row of the JSON form is more values than one JSON reply (ask for Arrow). Also when a caller who is not signed in (no token, or a login with no linked VCell account) asks for more than this server reads for such callers at once: sign in. |  -  |
**415** | Problem about:blank: the body is not application/json. |  -  |
**426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
**429** | Problem too-many-requests: an anonymous caller (no token, or a login with no linked VCell account) is over its share of this server, per client address: a burst of requests, a rate a second or an hour, or a number of requests at once. The limits are this server&#39;s settings (per server instance; heavier requests cost more). The member &#39;reason&#39; says which: rate, hourly or concurrency. Wait Retry-After seconds and retry, or sign in, which removes these limits. |  * Retry-After - Seconds to wait before retrying. <br>  |
**500** | Problem internal-error: unexpected server error, such as an array that cannot be decoded. |  -  |
**503** | Problem service-unavailable: simulation storage did not answer in time or is busy, or the server is reading too much data now. Retry after the Retry-After header&#39;s seconds. Also when this server&#39;s capacity for anonymous callers is full (sign in, or retry after Retry-After seconds). |  * Retry-After - Seconds to wait before retrying. <br>  |

[[Back to top]](#) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to Model list]](../README.md#documentation-for-models) [[Back to README]](../README.md)

# **query_field_data_field_values**
> FieldValues query_field_data_field_values(field_data_id, field_values_query)

Get the values of one field data variable at one saved time, with functions of the caller's own

Returns what getFieldDataFieldValues returns, for a variable that may also be one of the functions the body defines, exactly as queryFieldValues does for a job's results (docs/api-v2-3d-viewer-data-design.md §4 E2): the same body, limits and evaluation. Readable by the field data's owner and administrators only; anyone else, anonymous callers included, gets 404 (not-found), as for field data that does not exist. A POST is not cached: the response carries the valuesVersion but no ETag. Format: with no Accept header, or JSON and the Arrow stream at equal quality, the answer is JSON. A client that reads Arrow should send Accept: application/vnd.apache.arrow.stream alone (or rank JSON lower, for example application/json;q=0.5).

### Example

* OAuth Authentication (openId):
```python
import time
import os
import vcell_client
from vcell_client.models.field_values import FieldValues
from vcell_client.models.field_values_query import FieldValuesQuery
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
    api_instance = vcell_client.SimulationDataApi(api_client)
    field_data_id = '301234568' # str | The field data set.
    field_values_query = vcell_client.FieldValuesQuery() # FieldValuesQuery | 

    try:
        # Get the values of one field data variable at one saved time, with functions of the caller's own
        api_response = api_instance.query_field_data_field_values(field_data_id, field_values_query)
        print("The response of SimulationDataApi->query_field_data_field_values:\n")
        pprint(api_response)
    except Exception as e:
        print("Exception when calling SimulationDataApi->query_field_data_field_values: %s\n" % e)
```



### Parameters

Name | Type | Description  | Notes
------------- | ------------- | ------------- | -------------
 **field_data_id** | **str**| The field data set. | 
 **field_values_query** | [**FieldValuesQuery**](FieldValuesQuery.md)|  | 

### Return type

[**FieldValues**](FieldValues.md)

### Authorization

[openId](../README.md#openId)

### HTTP request headers

 - **Content-Type**: application/json
 - **Accept**: application/json, application/vnd.apache.arrow.stream, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
**200** | The values. |  * Cache-Control - private, no-cache: revalidate before reuse. <br>  |
**400** | Problem bad-request: the body is not JSON of this shape. Problem validation-failed: as for queryFieldValues; and the field data id is not a number (code invalid-id). |  -  |
**401** | Problem not-authenticated: as for the field data&#39;s info. |  * WWW-Authenticate - Bearer <br>  |
**403** | Problem forbidden: as for the field data&#39;s info. |  -  |
**404** | Problem not-found: no such field data, or not field data the caller can read. Problem no-results: the field data&#39;s files are missing. |  -  |
**406** | Problem about:blank: neither JSON nor the Arrow stream is acceptable. |  -  |
**411** | Problem about:blank: the request has no Content-Length (a chunked body); send the body with its length. |  -  |
**413** | Problem request-too-large: a body over 64 KB (code too-many on field body). Problem too-large: a function that, with the functions it uses substituted, has more than 10,000 operations or is more than 250 levels deep (code too-many on functions[i].expression; simplify the function), evaluating the functions would take more work than one request may (simplify the function), the JSON form would have more values than its limit (ask for application/vnd.apache.arrow.stream, or for one subdomain), or the field more values than one response may carry (export the results instead). |  -  |
**415** | Problem about:blank: the body is not application/json. |  -  |
**426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
**429** | Problem too-many-requests: an anonymous caller (no token, or a login with no linked VCell account) is over its share of this server, per client address: a burst of requests, a rate a second or an hour, or a number of requests at once. The limits are this server&#39;s settings (per server instance; heavier requests cost more). The member &#39;reason&#39; says which: rate, hourly or concurrency. Wait Retry-After seconds and retry, or sign in, which removes these limits. |  * Retry-After - Seconds to wait before retrying. <br>  |
**500** | Problem internal-error: unexpected server error, such as stored values that cannot be read. |  -  |
**503** | Problem service-unavailable: simulation storage did not answer in time or is busy, or the server is reading too much data now. Retry after the Retry-After header&#39;s seconds. Also when this server&#39;s capacity for anonymous callers is full (sign in, or retry after Retry-After seconds). |  * Retry-After - Seconds to wait before retrying. <br>  |

[[Back to top]](#) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to Model list]](../README.md#documentation-for-models) [[Back to README]](../README.md)

# **query_field_data_line_scan**
> LineScan query_field_data_line_scan(field_data_id, line_scan_query)

Get the values of field data along a sampled curve at one saved time

**Transitional (RPC-shaped).** Temporary port of RPC D4 `getLineScan` (field data) for the 2027-01-05 RPC-free desktop cutover; not the final shape of this API. Do not copy this shape or add capabilities to it; see the style guide §0, \"Transitional RPC-shaped operations\".  Returns the values of a variable, a stored function or one of the body's functions at one saved time at the elements the client sampled along a drawn curve, in order: volume elements or regions of a volume selection (with, per sample, the membrane element crossed there or -1), membrane elements or regions of a membrane selection. Functions are evaluated over the whole field, as the desktop's line scans show them. JSON only. A safe, side-effect-free query: POST only because its body may be long. Readable by whoever can read the dataset's info; not cached. Finite-volume, Chombo and moving-boundary results only. As for a job's results; Readable by the field data's owner and administrators only; anyone else, anonymous callers included, gets 404 (not-found), as for field data that does not exist.

### Example

* OAuth Authentication (openId):
```python
import time
import os
import vcell_client
from vcell_client.models.line_scan import LineScan
from vcell_client.models.line_scan_query import LineScanQuery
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
    api_instance = vcell_client.SimulationDataApi(api_client)
    field_data_id = '301234568' # str | The field data set.
    line_scan_query = vcell_client.LineScanQuery() # LineScanQuery | 

    try:
        # Get the values of field data along a sampled curve at one saved time
        api_response = api_instance.query_field_data_line_scan(field_data_id, line_scan_query)
        print("The response of SimulationDataApi->query_field_data_line_scan:\n")
        pprint(api_response)
    except Exception as e:
        print("Exception when calling SimulationDataApi->query_field_data_line_scan: %s\n" % e)
```



### Parameters

Name | Type | Description  | Notes
------------- | ------------- | ------------- | -------------
 **field_data_id** | **str**| The field data set. | 
 **line_scan_query** | [**LineScanQuery**](LineScanQuery.md)|  | 

### Return type

[**LineScan**](LineScan.md)

### Authorization

[openId](../README.md#openId)

### HTTP request headers

 - **Content-Type**: application/json
 - **Accept**: application/json, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
**200** | The answer. |  * Cache-Control - private, no-cache: revalidate before reuse. <br>  |
**400** | Problem bad-request: the body is not JSON of this shape. Problem validation-failed: an id in the path is not valid (code invalid-id); meshId, the window, a series, region or sample list, or a variable is missing (code required); an unknown points or region kind or selection, crossings with several series, of the wrong length or on a membrane selection, a range that is not a pair with 0 &lt;&#x3D; start &lt;&#x3D; end, a negative index, or every below 1 (code invalid-value); a time index outside info.times, toTimeIndex before fromTimeIndex, or an index outside the variable&#39;s values (code out-of-range); a name the results do not have (code unknown-name); a variable whose kind does not fit the selection or crossings, or a region with no element in its variable&#39;s domain (code wrong-domain); results that are not spatial or of another format than finite volume, Chombo or moving boundary (codes not-spatial, unsupported-format); a variable without element values here (post-processing, contour: code unsupported-variable); more elements in a region than its variable has values, or more than 50 functions (code too-many); and the function codes of queryFieldValues (expression-rejected, duplicate). The field data id is not a number (code invalid-id). |  -  |
**401** | Problem not-authenticated: as for the field data&#39;s info. |  * WWW-Authenticate - Bearer <br>  |
**403** | Problem forbidden: as for the field data&#39;s info. |  -  |
**404** | Problem not-found: no such field data, not field data the caller can read, or no mesh of that meshId. Problem no-results: the field data&#39;s files are missing. |  -  |
**406** | Problem about:blank: no representation offered is acceptable. |  -  |
**411** | Problem about:blank: the request has no Content-Length (a chunked body); send the body with its length. |  -  |
**413** | Problem request-too-large: a body over its limit (1 MB), more than 64 series or regions, more than 65,536 points a series, or more than 65,536 samples in a line scan (code too-many). Problem too-large: the answer would have more values than one response may carry (a line scan: more samples than the server&#39;s JSON limit), the request would read more values from storage than one request may (ask for fewer saved times per request), a time series or region statistics whose window has more saved times, counted after every, than the server&#39;s cap (512 by default; the problem&#39;s maxTimes carries it: split the window into requests of at most that many), RPC&#39;s own job-size rule, the JSON form over its limit (ask for application/vnd.apache.arrow.stream), or a function that, with the functions it uses substituted, has more than 10,000 operations or is more than 250 levels deep (code too-many on functions[i].expression; simplify the function). Also when a caller who is not signed in (no token, or a login with no linked VCell account) asks for more than this server reads for such callers at once: sign in. |  -  |
**415** | Problem about:blank: the body is not application/json. |  -  |
**426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
**429** | Problem too-many-requests: an anonymous caller (no token, or a login with no linked VCell account) is over its share of this server, per client address: a burst of requests, a rate a second or an hour, or a number of requests at once. The limits are this server&#39;s settings (per server instance; heavier requests cost more). The member &#39;reason&#39; says which: rate, hourly or concurrency. Wait Retry-After seconds and retry, or sign in, which removes these limits. |  * Retry-After - Seconds to wait before retrying. <br>  |
**500** | Problem internal-error: unexpected server error, such as stored values that cannot be read. |  -  |
**503** | Problem service-unavailable: simulation storage did not answer in time or is busy, or the server is reading too much data now. Retry after the Retry-After header&#39;s seconds. Also when this server&#39;s capacity for anonymous callers is full (sign in, or retry after Retry-After seconds). |  * Retry-After - Seconds to wait before retrying. <br>  |

[[Back to top]](#) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to Model list]](../README.md#documentation-for-models) [[Back to README]](../README.md)

# **query_field_data_region_statistics**
> RegionStatistics query_field_data_region_statistics(field_data_id, region_statistics_query)

Get statistics of field data element regions over saved times

**Transitional (RPC-shaped).** Temporary port of RPC D16 `getTimeSeriesValues` (field data region statistics) for the 2027-01-05 RPC-free desktop cutover; not the final shape of this API. Do not copy this shape or add capabilities to it; see the style guide §0, \"Transitional RPC-shaped operations\".  Returns, for each region of the body (1 to 64, answered in order: a variable and element ranges [start, end] into its values, order and repeats kept), per saved time of the window: min, max, mean and sum, and, when the mesh's element sizes are known, weightedMean and integral (weighted by element volume or membrane area) with the region's size. Only the region's elements in its variable's own domain are used (count; the others are missingCount), and a non-finite value makes every statistic of that time non-finite (the statistics contract; these differ from the desktop's RPC answers where a region crosses compartments or holds NaN). As an Arrow IPC stream (one row per region and time, region-major: 'region' int32, 'min', 'max', 'mean', 'sum', nullable 'weightedMean' and 'integral'; metadata vcell.meshId, vcell.timeIndexes, vcell.times, vcell.regions and vcell.rowCount) or JSON. One request reads at most the server's cap of saved times (512 by default), counted after every; a larger window is 413 too-large with the cap as the problem's maxTimes. A safe, side-effect-free query: POST only because its body may be long. Readable by whoever can read the dataset's info; not cached. Finite-volume, Chombo and moving-boundary results only. As for a job's results; Readable by the field data's owner and administrators only; anyone else, anonymous callers included, gets 404 (not-found), as for field data that does not exist. Format: with no Accept header, or JSON and the Arrow stream at equal quality, the answer is JSON. A client that reads Arrow should send Accept: application/vnd.apache.arrow.stream alone (or rank JSON lower, for example application/json;q=0.5).

### Example

* OAuth Authentication (openId):
```python
import time
import os
import vcell_client
from vcell_client.models.region_statistics import RegionStatistics
from vcell_client.models.region_statistics_query import RegionStatisticsQuery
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
    api_instance = vcell_client.SimulationDataApi(api_client)
    field_data_id = '301234568' # str | The field data set.
    region_statistics_query = vcell_client.RegionStatisticsQuery() # RegionStatisticsQuery | 

    try:
        # Get statistics of field data element regions over saved times
        api_response = api_instance.query_field_data_region_statistics(field_data_id, region_statistics_query)
        print("The response of SimulationDataApi->query_field_data_region_statistics:\n")
        pprint(api_response)
    except Exception as e:
        print("Exception when calling SimulationDataApi->query_field_data_region_statistics: %s\n" % e)
```



### Parameters

Name | Type | Description  | Notes
------------- | ------------- | ------------- | -------------
 **field_data_id** | **str**| The field data set. | 
 **region_statistics_query** | [**RegionStatisticsQuery**](RegionStatisticsQuery.md)|  | 

### Return type

[**RegionStatistics**](RegionStatistics.md)

### Authorization

[openId](../README.md#openId)

### HTTP request headers

 - **Content-Type**: application/json
 - **Accept**: application/json, application/vnd.apache.arrow.stream, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
**200** | The answer. |  * Cache-Control - private, no-cache: revalidate before reuse. <br>  |
**400** | Problem bad-request: the body is not JSON of this shape. Problem validation-failed: an id in the path is not valid (code invalid-id); meshId, the window, a series, region or sample list, or a variable is missing (code required); an unknown points or region kind or selection, crossings with several series, of the wrong length or on a membrane selection, a range that is not a pair with 0 &lt;&#x3D; start &lt;&#x3D; end, a negative index, or every below 1 (code invalid-value); a time index outside info.times, toTimeIndex before fromTimeIndex, or an index outside the variable&#39;s values (code out-of-range); a name the results do not have (code unknown-name); a variable whose kind does not fit the selection or crossings, or a region with no element in its variable&#39;s domain (code wrong-domain); results that are not spatial or of another format than finite volume, Chombo or moving boundary (codes not-spatial, unsupported-format); a variable without element values here (post-processing, contour: code unsupported-variable); more elements in a region than its variable has values, or more than 50 functions (code too-many); and the function codes of queryFieldValues (expression-rejected, duplicate). The field data id is not a number (code invalid-id). |  -  |
**401** | Problem not-authenticated: as for the field data&#39;s info. |  * WWW-Authenticate - Bearer <br>  |
**403** | Problem forbidden: as for the field data&#39;s info. |  -  |
**404** | Problem not-found: no such field data, not field data the caller can read, or no mesh of that meshId. Problem no-results: the field data&#39;s files are missing. |  -  |
**406** | Problem about:blank: no representation offered is acceptable. |  -  |
**411** | Problem about:blank: the request has no Content-Length (a chunked body); send the body with its length. |  -  |
**413** | Problem request-too-large: a body over its limit (1 MB), more than 64 series or regions, more than 65,536 points a series, or more than 65,536 samples in a line scan (code too-many). Problem too-large: the answer would have more values than one response may carry (a line scan: more samples than the server&#39;s JSON limit), the request would read more values from storage than one request may (ask for fewer saved times per request), a time series or region statistics whose window has more saved times, counted after every, than the server&#39;s cap (512 by default; the problem&#39;s maxTimes carries it: split the window into requests of at most that many), RPC&#39;s own job-size rule, the JSON form over its limit (ask for application/vnd.apache.arrow.stream), or a function that, with the functions it uses substituted, has more than 10,000 operations or is more than 250 levels deep (code too-many on functions[i].expression; simplify the function). Also when a caller who is not signed in (no token, or a login with no linked VCell account) asks for more than this server reads for such callers at once: sign in. |  -  |
**415** | Problem about:blank: the body is not application/json. |  -  |
**426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
**429** | Problem too-many-requests: an anonymous caller (no token, or a login with no linked VCell account) is over its share of this server, per client address: a burst of requests, a rate a second or an hour, or a number of requests at once. The limits are this server&#39;s settings (per server instance; heavier requests cost more). The member &#39;reason&#39; says which: rate, hourly or concurrency. Wait Retry-After seconds and retry, or sign in, which removes these limits. |  * Retry-After - Seconds to wait before retrying. <br>  |
**500** | Problem internal-error: unexpected server error, such as stored values that cannot be read. |  -  |
**503** | Problem service-unavailable: simulation storage did not answer in time or is busy, or the server is reading too much data now. Retry after the Retry-After header&#39;s seconds. Also when this server&#39;s capacity for anonymous callers is full (sign in, or retry after Retry-After seconds). |  * Retry-After - Seconds to wait before retrying. <br>  |

[[Back to top]](#) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to Model list]](../README.md#documentation-for-models) [[Back to README]](../README.md)

# **query_field_data_time_series**
> TimeSeries query_field_data_time_series(field_data_id, time_series_query)

Get the values of field data at element indexes over saved times

**Transitional (RPC-shaped).** Temporary port of RPC D16 `getTimeSeriesValues` (field data) for the 2027-01-05 RPC-free desktop cutover; not the final shape of this API. Do not copy this shape or add capabilities to it; see the style guide §0, \"Transitional RPC-shaped operations\".  Returns, for each series of the body (1 to 64, answered in order: a variable, a stored function or one of the body's functions, and up to 65,536 element indexes into its values: volume elements, membrane elements, volume regions or membrane regions by its kind), its values at those elements at each saved time of the window (fromTimeIndex to toTimeIndex, every every-th), as the desktop's time plots and kymographs read them. A single series may give, per index, the membrane element crossed there (crossingMembraneIndices, -1 for none), whose adjacent value replaces the volume value as the desktop's line plots show it. Values are in [series][point][time] order. As an Arrow IPC stream (one float64 column 'value'; schema metadata vcell.meshId, vcell.timeIndexes, vcell.times, vcell.series and vcell.rowCount, which a reader must check) or JSON. One request reads at most the server's cap of saved times (512 by default), counted after every; a larger window is 413 too-large with the cap as the problem's maxTimes: split it into requests of at most that many. A safe, side-effect-free query: POST only because its body may be long. Readable by whoever can read the dataset's info; not cached. Finite-volume, Chombo and moving-boundary results only. As for a job's results; Readable by the field data's owner and administrators only; anyone else, anonymous callers included, gets 404 (not-found), as for field data that does not exist. Format: with no Accept header, or JSON and the Arrow stream at equal quality, the answer is JSON. A client that reads Arrow should send Accept: application/vnd.apache.arrow.stream alone (or rank JSON lower, for example application/json;q=0.5).

### Example

* OAuth Authentication (openId):
```python
import time
import os
import vcell_client
from vcell_client.models.time_series import TimeSeries
from vcell_client.models.time_series_query import TimeSeriesQuery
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
    api_instance = vcell_client.SimulationDataApi(api_client)
    field_data_id = '301234568' # str | The field data set.
    time_series_query = vcell_client.TimeSeriesQuery() # TimeSeriesQuery | 

    try:
        # Get the values of field data at element indexes over saved times
        api_response = api_instance.query_field_data_time_series(field_data_id, time_series_query)
        print("The response of SimulationDataApi->query_field_data_time_series:\n")
        pprint(api_response)
    except Exception as e:
        print("Exception when calling SimulationDataApi->query_field_data_time_series: %s\n" % e)
```



### Parameters

Name | Type | Description  | Notes
------------- | ------------- | ------------- | -------------
 **field_data_id** | **str**| The field data set. | 
 **time_series_query** | [**TimeSeriesQuery**](TimeSeriesQuery.md)|  | 

### Return type

[**TimeSeries**](TimeSeries.md)

### Authorization

[openId](../README.md#openId)

### HTTP request headers

 - **Content-Type**: application/json
 - **Accept**: application/json, application/vnd.apache.arrow.stream, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
**200** | The answer. |  * Cache-Control - private, no-cache: revalidate before reuse. <br>  |
**400** | Problem bad-request: the body is not JSON of this shape. Problem validation-failed: an id in the path is not valid (code invalid-id); meshId, the window, a series, region or sample list, or a variable is missing (code required); an unknown points or region kind or selection, crossings with several series, of the wrong length or on a membrane selection, a range that is not a pair with 0 &lt;&#x3D; start &lt;&#x3D; end, a negative index, or every below 1 (code invalid-value); a time index outside info.times, toTimeIndex before fromTimeIndex, or an index outside the variable&#39;s values (code out-of-range); a name the results do not have (code unknown-name); a variable whose kind does not fit the selection or crossings, or a region with no element in its variable&#39;s domain (code wrong-domain); results that are not spatial or of another format than finite volume, Chombo or moving boundary (codes not-spatial, unsupported-format); a variable without element values here (post-processing, contour: code unsupported-variable); more elements in a region than its variable has values, or more than 50 functions (code too-many); and the function codes of queryFieldValues (expression-rejected, duplicate). The field data id is not a number (code invalid-id). |  -  |
**401** | Problem not-authenticated: as for the field data&#39;s info. |  * WWW-Authenticate - Bearer <br>  |
**403** | Problem forbidden: as for the field data&#39;s info. |  -  |
**404** | Problem not-found: no such field data, not field data the caller can read, or no mesh of that meshId. Problem no-results: the field data&#39;s files are missing. |  -  |
**406** | Problem about:blank: no representation offered is acceptable. |  -  |
**411** | Problem about:blank: the request has no Content-Length (a chunked body); send the body with its length. |  -  |
**413** | Problem request-too-large: a body over its limit (1 MB), more than 64 series or regions, more than 65,536 points a series, or more than 65,536 samples in a line scan (code too-many). Problem too-large: the answer would have more values than one response may carry (a line scan: more samples than the server&#39;s JSON limit), the request would read more values from storage than one request may (ask for fewer saved times per request), a time series or region statistics whose window has more saved times, counted after every, than the server&#39;s cap (512 by default; the problem&#39;s maxTimes carries it: split the window into requests of at most that many), RPC&#39;s own job-size rule, the JSON form over its limit (ask for application/vnd.apache.arrow.stream), or a function that, with the functions it uses substituted, has more than 10,000 operations or is more than 250 levels deep (code too-many on functions[i].expression; simplify the function). Also when a caller who is not signed in (no token, or a login with no linked VCell account) asks for more than this server reads for such callers at once: sign in. |  -  |
**415** | Problem about:blank: the body is not application/json. |  -  |
**426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
**429** | Problem too-many-requests: an anonymous caller (no token, or a login with no linked VCell account) is over its share of this server, per client address: a burst of requests, a rate a second or an hour, or a number of requests at once. The limits are this server&#39;s settings (per server instance; heavier requests cost more). The member &#39;reason&#39; says which: rate, hourly or concurrency. Wait Retry-After seconds and retry, or sign in, which removes these limits. |  * Retry-After - Seconds to wait before retrying. <br>  |
**500** | Problem internal-error: unexpected server error, such as stored values that cannot be read. |  -  |
**503** | Problem service-unavailable: simulation storage did not answer in time or is busy, or the server is reading too much data now. Retry after the Retry-After header&#39;s seconds. Also when this server&#39;s capacity for anonymous callers is full (sign in, or retry after Retry-After seconds). |  * Retry-After - Seconds to wait before retrying. <br>  |

[[Back to top]](#) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to Model list]](../README.md#documentation-for-models) [[Back to README]](../README.md)

# **query_field_values**
> FieldValues query_field_values(simulation_id, job_index, field_values_query)

Get the values of one variable at one saved time, with functions of the caller's own

Returns what getFieldValues returns, for a variable that may also be one of the functions the body defines: expressions of the dataset's variables, its stored functions, t, x, y, z and each other, in VCell's infix syntax, evaluated on the server as the desktop's own output functions are. Each function may give the compartment or membrane it is defined on (values outside it are missing) and its kind (one value per volume element, membrane element, volume region or membrane region; inferred from its variables when absent). At most 50 functions in a body of at most 64 KB; an expression calls only the built-in math functions and vcRegionVolume, vcRegionArea, normalX, normalY and vcGrad (field data functions are refused); each, with the functions it uses substituted, has at most 10,000 operations 250 levels deep, and its evaluation over the field's values is limited in work. Readable by whoever can read the dataset's info. A POST is not cached: the response carries the valuesVersion but no ETag, and conditional headers are ignored. Format: with no Accept header, or JSON and the Arrow stream at equal quality, the answer is JSON. A client that reads Arrow should send Accept: application/vnd.apache.arrow.stream alone (or rank JSON lower, for example application/json;q=0.5).

### Example

* OAuth Authentication (openId):
```python
import time
import os
import vcell_client
from vcell_client.models.field_values import FieldValues
from vcell_client.models.field_values_query import FieldValuesQuery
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
    api_instance = vcell_client.SimulationDataApi(api_client)
    simulation_id = '301234567' # str | The simulation.
    job_index = '0' # str | The job's index, from 0: its parameter scan point.
    field_values_query = vcell_client.FieldValuesQuery() # FieldValuesQuery | 

    try:
        # Get the values of one variable at one saved time, with functions of the caller's own
        api_response = api_instance.query_field_values(simulation_id, job_index, field_values_query)
        print("The response of SimulationDataApi->query_field_values:\n")
        pprint(api_response)
    except Exception as e:
        print("Exception when calling SimulationDataApi->query_field_values: %s\n" % e)
```



### Parameters

Name | Type | Description  | Notes
------------- | ------------- | ------------- | -------------
 **simulation_id** | **str**| The simulation. | 
 **job_index** | **str**| The job&#39;s index, from 0: its parameter scan point. | 
 **field_values_query** | [**FieldValuesQuery**](FieldValuesQuery.md)|  | 

### Return type

[**FieldValues**](FieldValues.md)

### Authorization

[openId](../README.md#openId)

### HTTP request headers

 - **Content-Type**: application/json
 - **Accept**: application/json, application/vnd.apache.arrow.stream, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
**200** | The values. |  * Cache-Control - private, no-cache: revalidate before reuse. <br>  |
**400** | Problem bad-request: the body is not JSON of this shape. Problem validation-failed: an id in the path is not valid (code invalid-id); variable or timeIndex is missing, or a function has no name or expression (code required); subdomain is empty, a function&#39;s name is not an identifier or is reserved, its domain is empty or its kind has no field values (code invalid-value); two functions, or a function and the results, have the same name (code duplicate); a function does not parse, calls a function it may not call, uses a name that is neither the results&#39; nor the query&#39;s, uses functions in a cycle, or cannot be evaluated on these results (code expression-rejected); more than 50 functions (code too-many); and, as for getFieldValues, out-of-range, unknown-name (also for a function&#39;s domain), wrong-domain, unsupported-variable and not-spatial. |  -  |
**401** | Problem not-authenticated: a token was sent but is invalid or expired, or this server does not allow anonymous data reads and the caller is anonymous or its login has no linked VCell account. |  * WWW-Authenticate - Bearer <br>  |
**403** | Problem forbidden: a token was sent for a login linked to more than one VCell account. |  -  |
**404** | Problem not-found: no such simulation, not one the caller can read, or no such job index. Problem no-results: the simulation has no results for this job yet (it has not run, or has written nothing readable yet). While a run of the simulation is active this can turn into results: ask again later; it does not mean the run failed. |  -  |
**406** | Problem about:blank: neither JSON nor the Arrow stream is acceptable. |  -  |
**411** | Problem about:blank: the request has no Content-Length (a chunked body); send the body with its length. |  -  |
**413** | Problem request-too-large: a body over 64 KB (code too-many on field body). Problem too-large: a function that, with the functions it uses substituted, has more than 10,000 operations or is more than 250 levels deep (code too-many on functions[i].expression; simplify the function), evaluating the functions would take more work than one request may (simplify the function), the JSON form would have more values than its limit (ask for application/vnd.apache.arrow.stream, or for one subdomain), or the field more values than one response may carry (export the results instead). Also when a caller who is not signed in (no token, or a login with no linked VCell account) asks for more than this server reads for such callers at once: sign in. |  -  |
**415** | Problem about:blank: the body is not application/json. |  -  |
**426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
**429** | Problem too-many-requests: an anonymous caller (no token, or a login with no linked VCell account) is over its share of this server, per client address: a burst of requests, a rate a second or an hour, or a number of requests at once. The limits are this server&#39;s settings (per server instance; heavier requests cost more). The member &#39;reason&#39; says which: rate, hourly or concurrency. Wait Retry-After seconds and retry, or sign in, which removes these limits. |  * Retry-After - Seconds to wait before retrying. <br>  |
**500** | Problem internal-error: unexpected server error, such as stored values that cannot be read. |  -  |
**503** | Problem service-unavailable: simulation storage did not answer in time or is busy, or the server is reading too much data now. Retry after the Retry-After header&#39;s seconds. Also when this server&#39;s capacity for anonymous callers is full (sign in, or retry after Retry-After seconds). |  * Retry-After - Seconds to wait before retrying. <br>  |

[[Back to top]](#) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to Model list]](../README.md#documentation-for-models) [[Back to README]](../README.md)

# **query_line_scan**
> LineScan query_line_scan(simulation_id, job_index, line_scan_query)

Get the values along a sampled curve at one saved time

**Transitional (RPC-shaped).** Temporary port of RPC D4 `getLineScan` for the 2027-01-05 RPC-free desktop cutover; not the final shape of this API. Do not copy this shape or add capabilities to it; see the style guide §0, \"Transitional RPC-shaped operations\".  Returns the values of a variable, a stored function or one of the body's functions at one saved time at the elements the client sampled along a drawn curve, in order: volume elements or regions of a volume selection (with, per sample, the membrane element crossed there or -1), membrane elements or regions of a membrane selection. Functions are evaluated over the whole field, as the desktop's line scans show them. JSON only. A safe, side-effect-free query: POST only because its body may be long. Readable by whoever can read the dataset's info; not cached. Finite-volume, Chombo and moving-boundary results only.

### Example

* OAuth Authentication (openId):
```python
import time
import os
import vcell_client
from vcell_client.models.line_scan import LineScan
from vcell_client.models.line_scan_query import LineScanQuery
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
    api_instance = vcell_client.SimulationDataApi(api_client)
    simulation_id = '301234567' # str | The simulation.
    job_index = '0' # str | The job's index, from 0: its parameter scan point.
    line_scan_query = vcell_client.LineScanQuery() # LineScanQuery | 

    try:
        # Get the values along a sampled curve at one saved time
        api_response = api_instance.query_line_scan(simulation_id, job_index, line_scan_query)
        print("The response of SimulationDataApi->query_line_scan:\n")
        pprint(api_response)
    except Exception as e:
        print("Exception when calling SimulationDataApi->query_line_scan: %s\n" % e)
```



### Parameters

Name | Type | Description  | Notes
------------- | ------------- | ------------- | -------------
 **simulation_id** | **str**| The simulation. | 
 **job_index** | **str**| The job&#39;s index, from 0: its parameter scan point. | 
 **line_scan_query** | [**LineScanQuery**](LineScanQuery.md)|  | 

### Return type

[**LineScan**](LineScan.md)

### Authorization

[openId](../README.md#openId)

### HTTP request headers

 - **Content-Type**: application/json
 - **Accept**: application/json, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
**200** | The values, one per sample. |  * Cache-Control - private, no-cache: revalidate before reuse. <br>  |
**400** | Problem bad-request: the body is not JSON of this shape. Problem validation-failed: an id in the path is not valid (code invalid-id); meshId, the window, a series, region or sample list, or a variable is missing (code required); an unknown points or region kind or selection, crossings with several series, of the wrong length or on a membrane selection, a range that is not a pair with 0 &lt;&#x3D; start &lt;&#x3D; end, a negative index, or every below 1 (code invalid-value); a time index outside info.times, toTimeIndex before fromTimeIndex, or an index outside the variable&#39;s values (code out-of-range); a name the results do not have (code unknown-name); a variable whose kind does not fit the selection or crossings, or a region with no element in its variable&#39;s domain (code wrong-domain); results that are not spatial or of another format than finite volume, Chombo or moving boundary (codes not-spatial, unsupported-format); a variable without element values here (post-processing, contour: code unsupported-variable); more elements in a region than its variable has values, or more than 50 functions (code too-many); and the function codes of queryFieldValues (expression-rejected, duplicate). |  -  |
**401** | Problem not-authenticated: a token was sent but is invalid or expired, or this server does not allow anonymous data reads and the caller is anonymous or its login has no linked VCell account. |  * WWW-Authenticate - Bearer <br>  |
**403** | Problem forbidden: a token was sent for a login linked to more than one VCell account. |  -  |
**404** | Problem not-found: no such simulation, not one the caller can read, or no such job index. Problem no-results: the simulation has no results for this job yet (it has not run, or has written nothing readable yet). While a run of the simulation is active this can turn into results: ask again later; it does not mean the run failed. Also no mesh of that meshId, and for a line scan no values of the variable at that time. |  -  |
**406** | Problem about:blank: JSON is not acceptable. |  -  |
**411** | Problem about:blank: the request has no Content-Length (a chunked body); send the body with its length. |  -  |
**413** | Problem request-too-large: a body over its limit (1 MB), more than 64 series or regions, more than 65,536 points a series, or more than 65,536 samples in a line scan (code too-many). Problem too-large: the answer would have more values than one response may carry (a line scan: more samples than the server&#39;s JSON limit), the request would read more values from storage than one request may (ask for fewer saved times per request), a time series or region statistics whose window has more saved times, counted after every, than the server&#39;s cap (512 by default; the problem&#39;s maxTimes carries it: split the window into requests of at most that many), RPC&#39;s own job-size rule, the JSON form over its limit (ask for application/vnd.apache.arrow.stream), or a function that, with the functions it uses substituted, has more than 10,000 operations or is more than 250 levels deep (code too-many on functions[i].expression; simplify the function). Also when a caller who is not signed in (no token, or a login with no linked VCell account) asks for more than this server reads for such callers at once: sign in. |  -  |
**415** | Problem about:blank: the body is not application/json. |  -  |
**426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
**429** | Problem too-many-requests: an anonymous caller (no token, or a login with no linked VCell account) is over its share of this server, per client address: a burst of requests, a rate a second or an hour, or a number of requests at once. The limits are this server&#39;s settings (per server instance; heavier requests cost more). The member &#39;reason&#39; says which: rate, hourly or concurrency. Wait Retry-After seconds and retry, or sign in, which removes these limits. |  * Retry-After - Seconds to wait before retrying. <br>  |
**500** | Problem internal-error: unexpected server error, such as stored values that cannot be read. |  -  |
**503** | Problem service-unavailable: simulation storage did not answer in time or is busy, or the server is reading too much data now. Retry after the Retry-After header&#39;s seconds. Also when this server&#39;s capacity for anonymous callers is full (sign in, or retry after Retry-After seconds). |  * Retry-After - Seconds to wait before retrying. <br>  |

[[Back to top]](#) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to Model list]](../README.md#documentation-for-models) [[Back to README]](../README.md)

# **query_post_processing_time_series**
> PostProcessingTimeSeries query_post_processing_time_series(simulation_id, job_index, post_processing_time_series_query)

Get post-processing image values at pixels over post-processing times

**Transitional (RPC-shaped).** Temporary port of RPC D18 `doDataOperation` (`DataProcessingOutputTimeSeriesOP`) for the 2027-01-05 RPC-free desktop cutover; not the final shape of this API. Do not copy this shape or add capabilities to it; see the style guide §0, \"Transitional RPC-shaped operations\".  Returns, for each image variable of the body (1 to 16) and each of its pixel indices (at most 65,536 in all; x fastest, then y, then z), its values at the post-processing times of the window (fromTimeIndex to toTimeIndex, every step-th; indexes into …/post-processing's times), as the desktop's post-processing time plots read them. As an Arrow IPC stream (one row per time; a float64 column 'time', then one float64 column per variable and index named '<variable>[<index>]'; schema metadata vcell.columns (the JSON list of {variable, index}), vcell.timeIndexes and vcell.rowCount, which a reader must check) or JSON. A safe, side-effect-free query: POST only because its body may be long (at most 64 KB). Readable by whoever can read the dataset's info; not cached. Format: with no Accept header, or JSON and the Arrow stream at equal quality, the answer is JSON. A client that reads Arrow should send Accept: application/vnd.apache.arrow.stream alone (or rank JSON lower, for example application/json;q=0.5).

### Example

* OAuth Authentication (openId):
```python
import time
import os
import vcell_client
from vcell_client.models.post_processing_time_series import PostProcessingTimeSeries
from vcell_client.models.post_processing_time_series_query import PostProcessingTimeSeriesQuery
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
    api_instance = vcell_client.SimulationDataApi(api_client)
    simulation_id = '301234567' # str | The simulation.
    job_index = '0' # str | The job's index, from 0: its parameter scan point.
    post_processing_time_series_query = vcell_client.PostProcessingTimeSeriesQuery() # PostProcessingTimeSeriesQuery | 

    try:
        # Get post-processing image values at pixels over post-processing times
        api_response = api_instance.query_post_processing_time_series(simulation_id, job_index, post_processing_time_series_query)
        print("The response of SimulationDataApi->query_post_processing_time_series:\n")
        pprint(api_response)
    except Exception as e:
        print("Exception when calling SimulationDataApi->query_post_processing_time_series: %s\n" % e)
```



### Parameters

Name | Type | Description  | Notes
------------- | ------------- | ------------- | -------------
 **simulation_id** | **str**| The simulation. | 
 **job_index** | **str**| The job&#39;s index, from 0: its parameter scan point. | 
 **post_processing_time_series_query** | [**PostProcessingTimeSeriesQuery**](PostProcessingTimeSeriesQuery.md)|  | 

### Return type

[**PostProcessingTimeSeries**](PostProcessingTimeSeries.md)

### Authorization

[openId](../README.md#openId)

### HTTP request headers

 - **Content-Type**: application/json
 - **Accept**: application/json, application/vnd.apache.arrow.stream, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
**200** | The values. |  * Cache-Control - private, no-cache: revalidate before reuse. <br>  |
**400** | Problem bad-request: the body is not JSON of this shape. Problem validation-failed: an id in the path is not valid (code invalid-id); variables, indices, fromTimeIndex or toTimeIndex is missing, or a variable has no index (code required); indices is not one list per variable, an index is negative, or step is below 1 (code invalid-value); a time index outside the post-processing times, toTimeIndex before fromTimeIndex, or an index outside its image&#39;s pixels (code out-of-range); a variable that is not an image of the post-processing results (code unknown-name). The dataset has no post-processing results (code no-output; info.outputs.postProcessing says whether it does). |  -  |
**401** | Problem not-authenticated: a token was sent but is invalid or expired, or this server does not allow anonymous data reads and the caller is anonymous or its login has no linked VCell account. |  * WWW-Authenticate - Bearer <br>  |
**403** | Problem forbidden: a token was sent for a login linked to more than one VCell account. |  -  |
**404** | Problem not-found: no such simulation, not one the caller can read, or no such job index. Problem no-results: the simulation has no results for this job yet (it has not run, or has written nothing readable yet). While a run of the simulation is active this can turn into results: ask again later; it does not mean the run failed. Also 404 not-found when this server does not serve post-processing results (the capabilities list data.post-processing when it does). |  -  |
**406** | Problem about:blank: neither JSON nor the Arrow stream is acceptable. |  -  |
**411** | Problem about:blank: the request has no Content-Length (a chunked body); send the body with its length. |  -  |
**413** | Problem request-too-large: more than 16 variables or 65,536 indices, or a body over 64 KB (code too-many). Problem too-large: the answer would have more values than one response may carry, the request would read more values from storage than one request may (ask for fewer times or variables), or the JSON form over its limit (ask for application/vnd.apache.arrow.stream). Also when a caller who is not signed in (no token, or a login with no linked VCell account) asks for more than this server reads for such callers at once: sign in. |  -  |
**415** | Problem about:blank: the body is not application/json. |  -  |
**426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
**429** | Problem too-many-requests: an anonymous caller (no token, or a login with no linked VCell account) is over its share of this server, per client address: a burst of requests, a rate a second or an hour, or a number of requests at once. The limits are this server&#39;s settings (per server instance; heavier requests cost more). The member &#39;reason&#39; says which: rate, hourly or concurrency. Wait Retry-After seconds and retry, or sign in, which removes these limits. |  * Retry-After - Seconds to wait before retrying. <br>  |
**500** | Problem internal-error: unexpected server error, such as a post-processing file that cannot be read. |  -  |
**503** | Problem service-unavailable: simulation storage did not answer in time or is busy, or the server is reading too much data now. Retry after the Retry-After header&#39;s seconds. Also when this server&#39;s capacity for anonymous callers is full (sign in, or retry after Retry-After seconds). |  * Retry-After - Seconds to wait before retrying. <br>  |

[[Back to top]](#) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to Model list]](../README.md#documentation-for-models) [[Back to README]](../README.md)

# **query_region_statistics**
> RegionStatistics query_region_statistics(simulation_id, job_index, region_statistics_query)

Get statistics of element regions over saved times

**Transitional (RPC-shaped).** Temporary port of RPC D16 `getTimeSeriesValues` (region statistics) for the 2027-01-05 RPC-free desktop cutover; not the final shape of this API. Do not copy this shape or add capabilities to it; see the style guide §0, \"Transitional RPC-shaped operations\".  Returns, for each region of the body (1 to 64, answered in order: a variable and element ranges [start, end] into its values, order and repeats kept), per saved time of the window: min, max, mean and sum, and, when the mesh's element sizes are known, weightedMean and integral (weighted by element volume or membrane area) with the region's size. Only the region's elements in its variable's own domain are used (count; the others are missingCount), and a non-finite value makes every statistic of that time non-finite (the statistics contract; these differ from the desktop's RPC answers where a region crosses compartments or holds NaN). As an Arrow IPC stream (one row per region and time, region-major: 'region' int32, 'min', 'max', 'mean', 'sum', nullable 'weightedMean' and 'integral'; metadata vcell.meshId, vcell.timeIndexes, vcell.times, vcell.regions and vcell.rowCount) or JSON. One request reads at most the server's cap of saved times (512 by default), counted after every; a larger window is 413 too-large with the cap as the problem's maxTimes. A safe, side-effect-free query: POST only because its body may be long. Readable by whoever can read the dataset's info; not cached. Finite-volume, Chombo and moving-boundary results only. Format: with no Accept header, or JSON and the Arrow stream at equal quality, the answer is JSON. A client that reads Arrow should send Accept: application/vnd.apache.arrow.stream alone (or rank JSON lower, for example application/json;q=0.5).

### Example

* OAuth Authentication (openId):
```python
import time
import os
import vcell_client
from vcell_client.models.region_statistics import RegionStatistics
from vcell_client.models.region_statistics_query import RegionStatisticsQuery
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
    api_instance = vcell_client.SimulationDataApi(api_client)
    simulation_id = '301234567' # str | The simulation.
    job_index = '0' # str | The job's index, from 0: its parameter scan point.
    region_statistics_query = vcell_client.RegionStatisticsQuery() # RegionStatisticsQuery | 

    try:
        # Get statistics of element regions over saved times
        api_response = api_instance.query_region_statistics(simulation_id, job_index, region_statistics_query)
        print("The response of SimulationDataApi->query_region_statistics:\n")
        pprint(api_response)
    except Exception as e:
        print("Exception when calling SimulationDataApi->query_region_statistics: %s\n" % e)
```



### Parameters

Name | Type | Description  | Notes
------------- | ------------- | ------------- | -------------
 **simulation_id** | **str**| The simulation. | 
 **job_index** | **str**| The job&#39;s index, from 0: its parameter scan point. | 
 **region_statistics_query** | [**RegionStatisticsQuery**](RegionStatisticsQuery.md)|  | 

### Return type

[**RegionStatistics**](RegionStatistics.md)

### Authorization

[openId](../README.md#openId)

### HTTP request headers

 - **Content-Type**: application/json
 - **Accept**: application/json, application/vnd.apache.arrow.stream, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
**200** | The statistics. |  * Cache-Control - private, no-cache: revalidate before reuse. <br>  |
**400** | Problem bad-request: the body is not JSON of this shape. Problem validation-failed: an id in the path is not valid (code invalid-id); meshId, the window, a series, region or sample list, or a variable is missing (code required); an unknown points or region kind or selection, crossings with several series, of the wrong length or on a membrane selection, a range that is not a pair with 0 &lt;&#x3D; start &lt;&#x3D; end, a negative index, or every below 1 (code invalid-value); a time index outside info.times, toTimeIndex before fromTimeIndex, or an index outside the variable&#39;s values (code out-of-range); a name the results do not have (code unknown-name); a variable whose kind does not fit the selection or crossings, or a region with no element in its variable&#39;s domain (code wrong-domain); results that are not spatial or of another format than finite volume, Chombo or moving boundary (codes not-spatial, unsupported-format); a variable without element values here (post-processing, contour: code unsupported-variable); more elements in a region than its variable has values, or more than 50 functions (code too-many); and the function codes of queryFieldValues (expression-rejected, duplicate). |  -  |
**401** | Problem not-authenticated: a token was sent but is invalid or expired, or this server does not allow anonymous data reads and the caller is anonymous or its login has no linked VCell account. |  * WWW-Authenticate - Bearer <br>  |
**403** | Problem forbidden: a token was sent for a login linked to more than one VCell account. |  -  |
**404** | Problem not-found: no such simulation, not one the caller can read, or no such job index. Problem no-results: the simulation has no results for this job yet (it has not run, or has written nothing readable yet). While a run of the simulation is active this can turn into results: ask again later; it does not mean the run failed. Also no mesh of that meshId, and for a line scan no values of the variable at that time. |  -  |
**406** | Problem about:blank: neither JSON nor the Arrow stream is acceptable. |  -  |
**411** | Problem about:blank: the request has no Content-Length (a chunked body); send the body with its length. |  -  |
**413** | Problem request-too-large: a body over its limit (1 MB), more than 64 series or regions, more than 65,536 points a series, or more than 65,536 samples in a line scan (code too-many). Problem too-large: the answer would have more values than one response may carry (a line scan: more samples than the server&#39;s JSON limit), the request would read more values from storage than one request may (ask for fewer saved times per request), a time series or region statistics whose window has more saved times, counted after every, than the server&#39;s cap (512 by default; the problem&#39;s maxTimes carries it: split the window into requests of at most that many), RPC&#39;s own job-size rule, the JSON form over its limit (ask for application/vnd.apache.arrow.stream), or a function that, with the functions it uses substituted, has more than 10,000 operations or is more than 250 levels deep (code too-many on functions[i].expression; simplify the function). Also when a caller who is not signed in (no token, or a login with no linked VCell account) asks for more than this server reads for such callers at once: sign in. |  -  |
**415** | Problem about:blank: the body is not application/json. |  -  |
**426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
**429** | Problem too-many-requests: an anonymous caller (no token, or a login with no linked VCell account) is over its share of this server, per client address: a burst of requests, a rate a second or an hour, or a number of requests at once. The limits are this server&#39;s settings (per server instance; heavier requests cost more). The member &#39;reason&#39; says which: rate, hourly or concurrency. Wait Retry-After seconds and retry, or sign in, which removes these limits. |  * Retry-After - Seconds to wait before retrying. <br>  |
**500** | Problem internal-error: unexpected server error, such as stored values that cannot be read. |  -  |
**503** | Problem service-unavailable: simulation storage did not answer in time or is busy, or the server is reading too much data now. Retry after the Retry-After header&#39;s seconds. Also when this server&#39;s capacity for anonymous callers is full (sign in, or retry after Retry-After seconds). |  * Retry-After - Seconds to wait before retrying. <br>  |

[[Back to top]](#) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to Model list]](../README.md#documentation-for-models) [[Back to README]](../README.md)

# **query_time_series**
> TimeSeries query_time_series(simulation_id, job_index, time_series_query)

Get the values at element indexes over saved times

**Transitional (RPC-shaped).** Temporary port of RPC D16 `getTimeSeriesValues` for the 2027-01-05 RPC-free desktop cutover; not the final shape of this API. Do not copy this shape or add capabilities to it; see the style guide §0, \"Transitional RPC-shaped operations\".  Returns, for each series of the body (1 to 64, answered in order: a variable, a stored function or one of the body's functions, and up to 65,536 element indexes into its values: volume elements, membrane elements, volume regions or membrane regions by its kind), its values at those elements at each saved time of the window (fromTimeIndex to toTimeIndex, every every-th), as the desktop's time plots and kymographs read them. A single series may give, per index, the membrane element crossed there (crossingMembraneIndices, -1 for none), whose adjacent value replaces the volume value as the desktop's line plots show it. Values are in [series][point][time] order. As an Arrow IPC stream (one float64 column 'value'; schema metadata vcell.meshId, vcell.timeIndexes, vcell.times, vcell.series and vcell.rowCount, which a reader must check) or JSON. One request reads at most the server's cap of saved times (512 by default), counted after every; a larger window is 413 too-large with the cap as the problem's maxTimes: split it into requests of at most that many. A safe, side-effect-free query: POST only because its body may be long. Readable by whoever can read the dataset's info; not cached. Finite-volume, Chombo and moving-boundary results only. Format: with no Accept header, or JSON and the Arrow stream at equal quality, the answer is JSON. A client that reads Arrow should send Accept: application/vnd.apache.arrow.stream alone (or rank JSON lower, for example application/json;q=0.5).

### Example

* OAuth Authentication (openId):
```python
import time
import os
import vcell_client
from vcell_client.models.time_series import TimeSeries
from vcell_client.models.time_series_query import TimeSeriesQuery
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
    api_instance = vcell_client.SimulationDataApi(api_client)
    simulation_id = '301234567' # str | The simulation.
    job_index = '0' # str | The job's index, from 0: its parameter scan point.
    time_series_query = vcell_client.TimeSeriesQuery() # TimeSeriesQuery | 

    try:
        # Get the values at element indexes over saved times
        api_response = api_instance.query_time_series(simulation_id, job_index, time_series_query)
        print("The response of SimulationDataApi->query_time_series:\n")
        pprint(api_response)
    except Exception as e:
        print("Exception when calling SimulationDataApi->query_time_series: %s\n" % e)
```



### Parameters

Name | Type | Description  | Notes
------------- | ------------- | ------------- | -------------
 **simulation_id** | **str**| The simulation. | 
 **job_index** | **str**| The job&#39;s index, from 0: its parameter scan point. | 
 **time_series_query** | [**TimeSeriesQuery**](TimeSeriesQuery.md)|  | 

### Return type

[**TimeSeries**](TimeSeries.md)

### Authorization

[openId](../README.md#openId)

### HTTP request headers

 - **Content-Type**: application/json
 - **Accept**: application/json, application/vnd.apache.arrow.stream, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
**200** | The values. |  * Cache-Control - private, no-cache: revalidate before reuse. <br>  |
**400** | Problem bad-request: the body is not JSON of this shape. Problem validation-failed: an id in the path is not valid (code invalid-id); meshId, the window, a series, region or sample list, or a variable is missing (code required); an unknown points or region kind or selection, crossings with several series, of the wrong length or on a membrane selection, a range that is not a pair with 0 &lt;&#x3D; start &lt;&#x3D; end, a negative index, or every below 1 (code invalid-value); a time index outside info.times, toTimeIndex before fromTimeIndex, or an index outside the variable&#39;s values (code out-of-range); a name the results do not have (code unknown-name); a variable whose kind does not fit the selection or crossings, or a region with no element in its variable&#39;s domain (code wrong-domain); results that are not spatial or of another format than finite volume, Chombo or moving boundary (codes not-spatial, unsupported-format); a variable without element values here (post-processing, contour: code unsupported-variable); more elements in a region than its variable has values, or more than 50 functions (code too-many); and the function codes of queryFieldValues (expression-rejected, duplicate). |  -  |
**401** | Problem not-authenticated: a token was sent but is invalid or expired, or this server does not allow anonymous data reads and the caller is anonymous or its login has no linked VCell account. |  * WWW-Authenticate - Bearer <br>  |
**403** | Problem forbidden: a token was sent for a login linked to more than one VCell account. |  -  |
**404** | Problem not-found: no such simulation, not one the caller can read, or no such job index. Problem no-results: the simulation has no results for this job yet (it has not run, or has written nothing readable yet). While a run of the simulation is active this can turn into results: ask again later; it does not mean the run failed. Also no mesh of that meshId, and for a line scan no values of the variable at that time. |  -  |
**406** | Problem about:blank: neither JSON nor the Arrow stream is acceptable. |  -  |
**411** | Problem about:blank: the request has no Content-Length (a chunked body); send the body with its length. |  -  |
**413** | Problem request-too-large: a body over its limit (1 MB), more than 64 series or regions, more than 65,536 points a series, or more than 65,536 samples in a line scan (code too-many). Problem too-large: the answer would have more values than one response may carry (a line scan: more samples than the server&#39;s JSON limit), the request would read more values from storage than one request may (ask for fewer saved times per request), a time series or region statistics whose window has more saved times, counted after every, than the server&#39;s cap (512 by default; the problem&#39;s maxTimes carries it: split the window into requests of at most that many), RPC&#39;s own job-size rule, the JSON form over its limit (ask for application/vnd.apache.arrow.stream), or a function that, with the functions it uses substituted, has more than 10,000 operations or is more than 250 levels deep (code too-many on functions[i].expression; simplify the function). Also when a caller who is not signed in (no token, or a login with no linked VCell account) asks for more than this server reads for such callers at once: sign in. |  -  |
**415** | Problem about:blank: the body is not application/json. |  -  |
**426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
**429** | Problem too-many-requests: an anonymous caller (no token, or a login with no linked VCell account) is over its share of this server, per client address: a burst of requests, a rate a second or an hour, or a number of requests at once. The limits are this server&#39;s settings (per server instance; heavier requests cost more). The member &#39;reason&#39; says which: rate, hourly or concurrency. Wait Retry-After seconds and retry, or sign in, which removes these limits. |  * Retry-After - Seconds to wait before retrying. <br>  |
**500** | Problem internal-error: unexpected server error, such as stored values that cannot be read. |  -  |
**503** | Problem service-unavailable: simulation storage did not answer in time or is busy, or the server is reading too much data now. Retry after the Retry-After header&#39;s seconds. Also when this server&#39;s capacity for anonymous callers is full (sign in, or retry after Retry-After seconds). |  * Retry-After - Seconds to wait before retrying. <br>  |

[[Back to top]](#) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to Model list]](../README.md#documentation-for-models) [[Back to README]](../README.md)

