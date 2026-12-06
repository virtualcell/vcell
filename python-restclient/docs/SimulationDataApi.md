# vcell_client.SimulationDataApi

All URIs are relative to *https://vcell.cam.uchc.edu*

Method | HTTP request | Description
------------- | ------------- | -------------
[**get_dataset_info**](SimulationDataApi.md#get_dataset_info) | **GET** /api/v2/data/simulations/{simulationId}/jobs/{jobIndex}/info | Get the metadata of one job&#39;s results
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
[**query_field_values**](SimulationDataApi.md#query_field_values) | **POST** /api/v2/data/simulations/{simulationId}/jobs/{jobIndex}/field-values/query | Get the values of one variable at one saved time, with functions of the caller&#39;s own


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
**404** | Problem not-found: no such simulation, not one the caller can read, or no such job index. Problem no-results: the simulation has no results for this job (it has not run, or has written nothing yet). |  -  |
**426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
**429** | Problem too-many-requests: an anonymous caller (no token, or a login with no linked VCell account) is over its share of this server, per client address: about 120 requests in a burst, 3 a second and 3,000 an hour, 4 at once (per server instance; heavier requests cost more). The member &#39;reason&#39; says which: rate, hourly or concurrency. Wait Retry-After seconds and retry, or sign in. |  * Retry-After - Seconds to wait before retrying. <br>  |
**500** | Problem internal-error: unexpected server error. |  -  |
**503** | Problem service-unavailable: simulation storage did not answer in time, or is busy. Retry after the Retry-After header&#39;s seconds. Also when this server&#39;s capacity for anonymous callers is full (sign in, or retry after Retry-After seconds). |  * Retry-After - Seconds to wait before retrying. <br>  |

[[Back to top]](#) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to Model list]](../README.md#documentation-for-models) [[Back to README]](../README.md)

# **get_field_data_field_values**
> FieldValues get_field_data_field_values(field_data_id, time_index, variable, subdomain=subdomain, if_none_match=if_none_match)

Get the values of one field data variable at one saved time

Returns the values of one variable of a field data set at one saved time, as getFieldValues returns a job's: one value per element of the variable's kind, in element index order, or, with subdomain, only that compartment's or membrane's elements. A value is missing (null in JSON, a cleared validity bit in Arrow) outside the variable's domain and where no value was stored. As an Arrow IPC stream (one float64 column 'value'; the schema metadata carries vcell.variable, vcell.kind, vcell.domain, vcell.timeIndex, vcell.time, vcell.meshId, vcell.subdomain, vcell.valuesVersion and vcell.rowCount, which a reader must check) or as JSON, up to the JSON limit of values (413 above it). The variable may be a function stored with the field data, evaluated as getFieldValues evaluates a stored function; there is no query form with the caller's own functions here. Readable by the field data's owner and administrators only; anyone else, anonymous callers included, gets 404 (not-found), as for field data that does not exist. The ETag is the valuesVersion, which also depends on the subdomain and the representation; send it back in If-None-Match to get 304 while the values have not changed.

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
**429** | Problem too-many-requests: an anonymous caller (no token, or a login with no linked VCell account) is over its share of this server, per client address: about 120 requests in a burst, 3 a second and 3,000 an hour, 4 at once (per server instance; heavier requests cost more). The member &#39;reason&#39; says which: rate, hourly or concurrency. Wait Retry-After seconds and retry, or sign in. |  * Retry-After - Seconds to wait before retrying. <br>  |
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
**429** | Problem too-many-requests: an anonymous caller (no token, or a login with no linked VCell account) is over its share of this server, per client address: about 120 requests in a burst, 3 a second and 3,000 an hour, 4 at once (per server instance; heavier requests cost more). The member &#39;reason&#39; says which: rate, hourly or concurrency. Wait Retry-After seconds and retry, or sign in. |  * Retry-After - Seconds to wait before retrying. <br>  |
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
**429** | Problem too-many-requests: an anonymous caller (no token, or a login with no linked VCell account) is over its share of this server, per client address: about 120 requests in a burst, 3 a second and 3,000 an hour, 4 at once (per server instance; heavier requests cost more). The member &#39;reason&#39; says which: rate, hourly or concurrency. Wait Retry-After seconds and retry, or sign in. |  * Retry-After - Seconds to wait before retrying. <br>  |
**500** | Problem internal-error: unexpected server error. |  -  |
**503** | Problem service-unavailable: simulation storage did not answer in time, or is busy. Retry after the Retry-After header&#39;s seconds. Also when this server&#39;s capacity for anonymous callers is full (sign in, or retry after Retry-After seconds). |  * Retry-After - Seconds to wait before retrying. <br>  |

[[Back to top]](#) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to Model list]](../README.md#documentation-for-models) [[Back to README]](../README.md)

# **get_field_data_mesh_membrane_elements**
> MeshMembraneElements get_field_data_mesh_membrane_elements(field_data_id, mesh_id, columns, if_none_match=if_none_match)

Get the membrane element table of a field data mesh

Returns one row per membrane element of a field data set's mesh, in element index order, with the columns named in columns, and only those, as getMeshMembraneElements returns a job's (field data made from an image has no membrane elements: an empty table). As an Arrow IPC stream or as JSON, column-major, up to the JSON limit of values, counted as rows times columns (413 above it). Readable by the field data's owner and administrators only; anyone else, anonymous callers included, gets 404 (not-found), as for field data that does not exist. ETag and 304 as for the mesh; the ETag also depends on the columns and the representation.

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
**429** | Problem too-many-requests: an anonymous caller (no token, or a login with no linked VCell account) is over its share of this server, per client address: about 120 requests in a burst, 3 a second and 3,000 an hour, 4 at once (per server instance; heavier requests cost more). The member &#39;reason&#39; says which: rate, hourly or concurrency. Wait Retry-After seconds and retry, or sign in. |  * Retry-After - Seconds to wait before retrying. <br>  |
**500** | Problem internal-error: unexpected server error. |  -  |
**503** | Problem service-unavailable: simulation storage did not answer in time or is busy, or the server is reading too much data now. Retry after the Retry-After header&#39;s seconds. Also when this server&#39;s capacity for anonymous callers is full (sign in, or retry after Retry-After seconds). |  * Retry-After - Seconds to wait before retrying. <br>  |

[[Back to top]](#) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to Model list]](../README.md#documentation-for-models) [[Back to README]](../README.md)

# **get_field_data_mesh_volume_elements**
> MeshVolumeElements get_field_data_mesh_volume_elements(field_data_id, mesh_id, if_none_match=if_none_match)

Get the volume element table of a field data mesh

Returns one row per volume element of a field data set's mesh, in element index order, as getMeshVolumeElements returns a job's: its volume region (column region, int32). As an Arrow IPC stream (Accept: application/vnd.apache.arrow.stream; the schema metadata carries vcell.meshId, vcell.meshVersion and vcell.rowCount, which a reader must check) or as JSON, column-major, up to the JSON limit of values (413 above it). Readable by the field data's owner and administrators only; anyone else, anonymous callers included, gets 404 (not-found), as for field data that does not exist. ETag and 304 as for the mesh; the ETag also depends on the representation.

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
**429** | Problem too-many-requests: an anonymous caller (no token, or a login with no linked VCell account) is over its share of this server, per client address: about 120 requests in a burst, 3 a second and 3,000 an hour, 4 at once (per server instance; heavier requests cost more). The member &#39;reason&#39; says which: rate, hourly or concurrency. Wait Retry-After seconds and retry, or sign in. |  * Retry-After - Seconds to wait before retrying. <br>  |
**500** | Problem internal-error: unexpected server error. |  -  |
**503** | Problem service-unavailable: simulation storage did not answer in time or is busy, or the server is reading too much data now. Retry after the Retry-After header&#39;s seconds. Also when this server&#39;s capacity for anonymous callers is full (sign in, or retry after Retry-After seconds). |  * Retry-After - Seconds to wait before retrying. <br>  |

[[Back to top]](#) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to Model list]](../README.md#documentation-for-models) [[Back to README]](../README.md)

# **get_field_values**
> FieldValues get_field_values(simulation_id, job_index, time_index, variable, subdomain=subdomain, if_none_match=if_none_match)

Get the values of one variable at one saved time

Returns the values of one variable, or one function stored with the results, at one saved time of a job's spatial results: one value per element of the variable's kind (volume elements, membrane elements, or regions), in element index order, as the mesh's element tables number them; or, with subdomain, only that compartment's or membrane's elements, in ascending element index. A value is missing (null in JSON, a cleared validity bit in Arrow) outside the variable's domain and where the results stored no value. As an Arrow IPC stream (Accept: application/vnd.apache.arrow.stream; one float64 column 'value'; the schema metadata carries vcell.variable, vcell.kind, vcell.domain, vcell.timeIndex, vcell.time, vcell.meshId, vcell.subdomain, vcell.valuesVersion and vcell.rowCount, which a reader must check) or as JSON, up to the JSON limit of values (413 above it). Post-processing and contour variables, functions not stored with the results, and non-spatial results have no field values here (400). Readable by whoever can read the dataset's info. The ETag is the valuesVersion, which also depends on the subdomain and the representation; send it back in If-None-Match to get 304 while the values have not changed. Saving later times does not change it.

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
**400** | Problem validation-failed: an id in the path is not valid (code invalid-id); variable or timeIndex is missing (code required); timeIndex is not a whole number, subdomain is empty, or a parameter is sent more than once (code invalid-value); timeIndex is not an index into the dataset&#39;s times (code out-of-range); the results have no such variable or stored function, or no such subdomain (code unknown-name); the subdomain is a membrane for a volume variable or a compartment for a membrane variable (code wrong-domain); the variable is a post-processing or contour variable, or the results&#39; format has no field values here (code unsupported-variable); the results are not spatial (code not-spatial). |  -  |
**401** | Problem not-authenticated: a token was sent but is invalid or expired, or this server does not allow anonymous data reads and the caller is anonymous or its login has no linked VCell account. |  * WWW-Authenticate - Bearer <br>  |
**403** | Problem forbidden: a token was sent for a login linked to more than one VCell account. |  -  |
**404** | Problem not-found: no such simulation, not one the caller can read, or no such job index. Problem no-results: the simulation has no results for this job. |  -  |
**406** | Problem about:blank: neither JSON nor the Arrow stream is acceptable. |  -  |
**413** | Problem too-large: the JSON form would have more values than its limit (ask for application/vnd.apache.arrow.stream, or for one subdomain), or the field more values than one response may carry (export the results instead). Also when a caller who is not signed in (no token, or a login with no linked VCell account) asks for more than this server reads for such callers at once: sign in. |  -  |
**426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
**429** | Problem too-many-requests: an anonymous caller (no token, or a login with no linked VCell account) is over its share of this server, per client address: about 120 requests in a burst, 3 a second and 3,000 an hour, 4 at once (per server instance; heavier requests cost more). The member &#39;reason&#39; says which: rate, hourly or concurrency. Wait Retry-After seconds and retry, or sign in. |  * Retry-After - Seconds to wait before retrying. <br>  |
**500** | Problem internal-error: unexpected server error, such as stored values that cannot be read. |  -  |
**503** | Problem service-unavailable: simulation storage did not answer in time or is busy, or the server is reading too much data now. Retry after the Retry-After header&#39;s seconds. Also when this server&#39;s capacity for anonymous callers is full (sign in, or retry after Retry-After seconds). |  * Retry-After - Seconds to wait before retrying. <br>  |

[[Back to top]](#) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to Model list]](../README.md#documentation-for-models) [[Back to README]](../README.md)

# **get_langevin_site_ids**
> str get_langevin_site_ids(simulation_id, job_index, if_none_match=if_none_match)

Get the names of a SpringSaLaD trajectory's sites

Returns the SiteIDs.csv the solver wrote beside the trajectory of the first run: one line per site, '<siteId>,<Molecule> Site <n> SiteType <Type>'. The dataset's info.outputs.langevinSiteIds says whether it has one; runs from before the solver saved it have none (404), and a client then shows the sites unnamed. Readable by whoever can read the dataset's info. The ETag depends on the file; send it back in If-None-Match to get 304 while it has not changed.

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
**404** | Problem not-found: no such simulation, not one the caller can read, no such job index, or the run saved no site names. Problem no-results: the simulation has no results for this job. |  -  |
**406** | Problem about:blank: text/csv is not acceptable. |  -  |
**413** | Problem too-large: the file is longer than one response may carry. Also when a caller who is not signed in (no token, or a login with no linked VCell account) asks for more than this server reads for such callers at once: sign in. |  -  |
**426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
**429** | Problem too-many-requests: an anonymous caller (no token, or a login with no linked VCell account) is over its share of this server, per client address: about 120 requests in a burst, 3 a second and 3,000 an hour, 4 at once (per server instance; heavier requests cost more). The member &#39;reason&#39; says which: rate, hourly or concurrency. Wait Retry-After seconds and retry, or sign in. |  * Retry-After - Seconds to wait before retrying. <br>  |
**500** | Problem internal-error: unexpected server error. |  -  |
**503** | Problem service-unavailable: simulation storage did not answer in time or is busy, or the server is reading too much data now. Retry after the Retry-After header&#39;s seconds. Also when this server&#39;s capacity for anonymous callers is full (sign in, or retry after Retry-After seconds). |  * Retry-After - Seconds to wait before retrying. <br>  |

[[Back to top]](#) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to Model list]](../README.md#documentation-for-models) [[Back to README]](../README.md)

# **get_langevin_trajectory**
> str get_langevin_trajectory(simulation_id, job_index, if_none_match=if_none_match)

Get a SpringSaLaD run's trajectory file

Returns the trajectory of the first run of a job's SpringSaLaD (Langevin) results as the solver wrote it (the viewer file: per saved frame, every site's id, radius, color and position, and the links between sites; docs/salad-3d-renderer-design.md §5 describes the format). The dataset's info.outputs.langevinTrajectory says whether it has one. Readable by whoever can read the dataset's info. A file longer than one response may carry is 413. The ETag depends on the file; send it back in If-None-Match to get 304 while it has not changed.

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
**404** | Problem not-found: no such simulation, not one the caller can read, or no such job index. Problem no-results: the simulation has no results for this job. |  -  |
**406** | Problem about:blank: text/plain is not acceptable. |  -  |
**413** | Problem too-large: the file is longer than one response may carry (export the results instead). Also when a caller who is not signed in (no token, or a login with no linked VCell account) asks for more than this server reads for such callers at once: sign in. |  -  |
**426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
**429** | Problem too-many-requests: an anonymous caller (no token, or a login with no linked VCell account) is over its share of this server, per client address: about 120 requests in a burst, 3 a second and 3,000 an hour, 4 at once (per server instance; heavier requests cost more). The member &#39;reason&#39; says which: rate, hourly or concurrency. Wait Retry-After seconds and retry, or sign in. |  * Retry-After - Seconds to wait before retrying. <br>  |
**500** | Problem internal-error: unexpected server error. |  -  |
**503** | Problem service-unavailable: simulation storage did not answer in time or is busy, or the server is reading too much data now. Retry after the Retry-After header&#39;s seconds. Also when this server&#39;s capacity for anonymous callers is full (sign in, or retry after Retry-After seconds). |  * Retry-After - Seconds to wait before retrying. <br>  |

[[Back to top]](#) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to Model list]](../README.md#documentation-for-models) [[Back to README]](../README.md)

# **get_mesh**
> Mesh get_mesh(simulation_id, job_index, mesh_id, if_none_match=if_none_match)

Get the structure of one mesh of a job's results

Returns one mesh of a job's results, as the dataset's info lists them (meshes): its grid (size, origin, extent, how an element index maps to a position), its volume and membrane regions, and the compartments and membranes they belong to. The per-element tables are separate resources (volume-elements, membrane-elements). Finite volume and moving boundary meshes are served; a Chombo mesh is not (400 unsupported-mesh). Readable by whoever can read the dataset's info. The ETag is the meshVersion; send it back in If-None-Match to get 304 while the mesh has not changed.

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
**404** | Problem not-found: no such simulation, not one the caller can read, no such job index, or no such mesh (non-spatial results have none). Problem no-results: the simulation has no results for this job. |  -  |
**426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
**429** | Problem too-many-requests: an anonymous caller (no token, or a login with no linked VCell account) is over its share of this server, per client address: about 120 requests in a burst, 3 a second and 3,000 an hour, 4 at once (per server instance; heavier requests cost more). The member &#39;reason&#39; says which: rate, hourly or concurrency. Wait Retry-After seconds and retry, or sign in. |  * Retry-After - Seconds to wait before retrying. <br>  |
**500** | Problem internal-error: unexpected server error. |  -  |
**503** | Problem service-unavailable: simulation storage did not answer in time, or is busy. Retry after the Retry-After header&#39;s seconds. Also when this server&#39;s capacity for anonymous callers is full (sign in, or retry after Retry-After seconds). |  * Retry-After - Seconds to wait before retrying. <br>  |

[[Back to top]](#) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to Model list]](../README.md#documentation-for-models) [[Back to README]](../README.md)

# **get_mesh_membrane_elements**
> MeshMembraneElements get_mesh_membrane_elements(simulation_id, job_index, mesh_id, columns, if_none_match=if_none_match)

Get the membrane element table of a mesh

Returns one row per membrane element of a finite volume mesh, in element index order (the index field values use), with the columns named in columns, and only those: inside, outside (the volume elements on either side), region (the membrane region), n0-n3 (neighbouring membrane elements, -1 for none), all int32; area, normalX, normalY, normalZ, centroidX, centroidY, centroidZ, float64, null where the results stored no metrics. A viewer needs inside,outside,region; rebuilding the mesh needs all of them. As an Arrow IPC stream (Accept: application/vnd.apache.arrow.stream; the schema metadata carries vcell.meshId, vcell.meshVersion and vcell.rowCount, which a reader must check) or as JSON, column-major, up to the JSON limit of values, counted as rows times columns (413 above it). Moving boundary and Chombo meshes have no element tables (400 unsupported-mesh). Access, ETag and 304 as for the mesh; the ETag also depends on the columns and the representation.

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
**429** | Problem too-many-requests: an anonymous caller (no token, or a login with no linked VCell account) is over its share of this server, per client address: about 120 requests in a burst, 3 a second and 3,000 an hour, 4 at once (per server instance; heavier requests cost more). The member &#39;reason&#39; says which: rate, hourly or concurrency. Wait Retry-After seconds and retry, or sign in. |  * Retry-After - Seconds to wait before retrying. <br>  |
**500** | Problem internal-error: unexpected server error. |  -  |
**503** | Problem service-unavailable: simulation storage did not answer in time or is busy, or the server is reading too much data now. Retry after the Retry-After header&#39;s seconds. Also when this server&#39;s capacity for anonymous callers is full (sign in, or retry after Retry-After seconds). |  * Retry-After - Seconds to wait before retrying. <br>  |

[[Back to top]](#) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to Model list]](../README.md#documentation-for-models) [[Back to README]](../README.md)

# **get_mesh_volume_elements**
> MeshVolumeElements get_mesh_volume_elements(simulation_id, job_index, mesh_id, if_none_match=if_none_match)

Get the volume element table of a mesh

Returns one row per volume element of a finite volume mesh, in element index order (the index field values use): its volume region (column region, int32). As an Arrow IPC stream (Accept: application/vnd.apache.arrow.stream; the schema metadata carries vcell.meshId, vcell.meshVersion and vcell.rowCount, which a reader must check) or as JSON, column-major, up to the JSON limit of values (413 above it). Moving boundary and Chombo meshes have no element tables (400 unsupported-mesh). Access, ETag and 304 as for the mesh; the ETag also depends on the representation.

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
**429** | Problem too-many-requests: an anonymous caller (no token, or a login with no linked VCell account) is over its share of this server, per client address: about 120 requests in a burst, 3 a second and 3,000 an hour, 4 at once (per server instance; heavier requests cost more). The member &#39;reason&#39; says which: rate, hourly or concurrency. Wait Retry-After seconds and retry, or sign in. |  * Retry-After - Seconds to wait before retrying. <br>  |
**500** | Problem internal-error: unexpected server error. |  -  |
**503** | Problem service-unavailable: simulation storage did not answer in time or is busy, or the server is reading too much data now. Retry after the Retry-After header&#39;s seconds. Also when this server&#39;s capacity for anonymous callers is full (sign in, or retry after Retry-After seconds). |  * Retry-After - Seconds to wait before retrying. <br>  |

[[Back to top]](#) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to Model list]](../README.md#documentation-for-models) [[Back to README]](../README.md)

# **get_nfsim_species**
> NfsimSpecies get_nfsim_species(simulation_id, job_index, if_none_match=if_none_match)

Get an NFSim run's species at its end

Returns the species an NFSim (rule-based) run listed at its end, each with its count, in the order the run listed them. The dataset's info.outputs.nfsimMolecularConfigurations says whether it has them. Readable by whoever can read the dataset's info. A list whose file is longer than one response may carry is 413. The ETag depends on the file; send it back in If-None-Match to get 304 while it has not changed.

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
**404** | Problem not-found: no such simulation, not one the caller can read, or no such job index. Problem no-results: the simulation has no results for this job. |  -  |
**406** | Problem about:blank: JSON is not acceptable. |  -  |
**413** | Problem too-large: the species file is longer than one response may carry. Also when a caller who is not signed in (no token, or a login with no linked VCell account) asks for more than this server reads for such callers at once: sign in. |  -  |
**426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
**429** | Problem too-many-requests: an anonymous caller (no token, or a login with no linked VCell account) is over its share of this server, per client address: about 120 requests in a burst, 3 a second and 3,000 an hour, 4 at once (per server instance; heavier requests cost more). The member &#39;reason&#39; says which: rate, hourly or concurrency. Wait Retry-After seconds and retry, or sign in. |  * Retry-After - Seconds to wait before retrying. <br>  |
**500** | Problem internal-error: unexpected server error, such as a species file that cannot be parsed. |  -  |
**503** | Problem service-unavailable: simulation storage did not answer in time or is busy, or the server is reading too much data now. Retry after the Retry-After header&#39;s seconds. Also when this server&#39;s capacity for anonymous callers is full (sign in, or retry after Retry-After seconds). |  * Retry-After - Seconds to wait before retrying. <br>  |

[[Back to top]](#) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to Model list]](../README.md#documentation-for-models) [[Back to README]](../README.md)

# **get_non_spatial_table**
> NonSpatialTable get_non_spatial_table(simulation_id, job_index, table, if_none_match=if_none_match)

Get a table of a job's non-spatial results

Returns one table of a job's non-spatial results (ODE, stochastic, rule-based and Langevin results: the dataset's info.format is 'nonspatial'): 'values', the results table, or a table of a Langevin batch run ('mean', 'min', 'max', 'std-dev', 'cluster-counts', 'cluster-mean', 'cluster-overall'). The dataset's info.outputs.tables lists the tables it has. Data columns carry their stored values; function columns carry only their expression (of the data columns), which the client evaluates row by row. As an Arrow IPC stream (Accept: application/vnd.apache.arrow.stream; one non-nullable float64 column per data column, in order, with the field metadata vcell.displayName and, for sensitivity columns, vcell.parameterName; the schema metadata carries vcell.table, vcell.tableVersion, vcell.modified, vcell.columns (the JSON list of every column without values) and vcell.rowCount, which a reader must check) or as JSON, up to the JSON limit of values (413 above it). A table with more values than one response may carry is 413: export it instead. Readable by whoever can read the dataset's info. The ETag depends on the table's files and the representation; send it back in If-None-Match to get 304 while they have not changed.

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
**404** | Problem not-found: no such simulation, not one the caller can read, no such job index, or a table the dataset does not have (info.outputs.tables lists those it has). Problem no-results: the simulation has no results for this job. |  -  |
**406** | Problem about:blank: neither JSON nor the Arrow stream is acceptable. |  -  |
**413** | Problem too-large: the JSON form would have more values than its limit (ask for application/vnd.apache.arrow.stream), or the table has more values than one response may carry (export the results instead). Also when a caller who is not signed in (no token, or a login with no linked VCell account) asks for more than this server reads for such callers at once: sign in. |  -  |
**426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
**429** | Problem too-many-requests: an anonymous caller (no token, or a login with no linked VCell account) is over its share of this server, per client address: about 120 requests in a burst, 3 a second and 3,000 an hour, 4 at once (per server instance; heavier requests cost more). The member &#39;reason&#39; says which: rate, hourly or concurrency. Wait Retry-After seconds and retry, or sign in. |  * Retry-After - Seconds to wait before retrying. <br>  |
**500** | Problem internal-error: unexpected server error, such as a results file that cannot be read or parsed. |  -  |
**503** | Problem service-unavailable: simulation storage did not answer in time or is busy, or the server is reading too much data now. Retry after the Retry-After header&#39;s seconds. Also when this server&#39;s capacity for anonymous callers is full (sign in, or retry after Retry-After seconds). |  * Retry-After - Seconds to wait before retrying. <br>  |

[[Back to top]](#) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to Model list]](../README.md#documentation-for-models) [[Back to README]](../README.md)

# **get_particles**
> Particles get_particles(simulation_id, job_index, time_index, species=species, if_none_match=if_none_match)

Get the particle positions at one saved time

Returns the positions of the particles at one saved time of a job's spatial stochastic results (Smoldyn; the dataset's info.outputs.particles is true), per species: species sorted by name, each one's positions [x, y, z] in micrometres in the order the results store them; or, with species, only that species (no species at all when it has no particles at that time). As an Arrow IPC stream (Accept: application/vnd.apache.arrow.stream; one row per particle in the same order, columns 'species' (dictionary-encoded string), 'x', 'y', 'z' (float64); the schema metadata carries vcell.timeIndex, vcell.time, vcell.species when asked for, and vcell.rowCount, which a reader must check) or as JSON, up to the JSON limit of values, 3 a particle (413 above it). Results without particle positions have none here (400). Readable by whoever can read the dataset's info. The ETag depends on that time's particle file, the species and the representation; send it back in If-None-Match to get 304 while they have not changed. Saving later times does not change it.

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
**404** | Problem not-found: no such simulation, not one the caller can read, or no such job index. Problem no-results: the simulation has no results for this job. |  -  |
**406** | Problem about:blank: neither JSON nor the Arrow stream is acceptable. |  -  |
**413** | Problem too-large: the JSON form would have more values than its limit (ask for application/vnd.apache.arrow.stream, or for one species), or the set more particles than one response may carry (export the results instead). Also when a caller who is not signed in (no token, or a login with no linked VCell account) asks for more than this server reads for such callers at once: sign in. |  -  |
**426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
**429** | Problem too-many-requests: an anonymous caller (no token, or a login with no linked VCell account) is over its share of this server, per client address: about 120 requests in a burst, 3 a second and 3,000 an hour, 4 at once (per server instance; heavier requests cost more). The member &#39;reason&#39; says which: rate, hourly or concurrency. Wait Retry-After seconds and retry, or sign in. |  * Retry-After - Seconds to wait before retrying. <br>  |
**500** | Problem internal-error: unexpected server error, such as a particle file that cannot be read. |  -  |
**503** | Problem service-unavailable: simulation storage did not answer in time or is busy, or the server is reading too much data now. Retry after the Retry-After header&#39;s seconds. Also when this server&#39;s capacity for anonymous callers is full (sign in, or retry after Retry-After seconds). |  * Retry-After - Seconds to wait before retrying. <br>  |

[[Back to top]](#) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to Model list]](../README.md#documentation-for-models) [[Back to README]](../README.md)

# **query_field_values**
> FieldValues query_field_values(simulation_id, job_index, field_values_query)

Get the values of one variable at one saved time, with functions of the caller's own

Returns what getFieldValues returns, for a variable that may also be one of the functions the body defines: expressions of the dataset's variables, its stored functions, t, x, y, z and each other, in VCell's infix syntax, evaluated on the server as the desktop's own output functions are. Each function may give the compartment or membrane it is defined on (values outside it are missing) and its kind (one value per volume element, membrane element, volume region or membrane region; inferred from its variables when absent). At most 50 functions in a body of at most 64 KB; an expression calls only the built-in math functions and vcRegionVolume, vcRegionArea, normalX, normalY and vcGrad (field data functions are refused); each, with the functions it uses substituted, has at most 10,000 operations 250 levels deep, and its evaluation over the field's values is limited in work. Readable by whoever can read the dataset's info. A POST is not cached: the response carries the valuesVersion but no ETag, and conditional headers are ignored.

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
**400** | Problem bad-request: the body is not JSON of this shape. Problem validation-failed: an id in the path is not valid (code invalid-id); variable or timeIndex is missing, or a function has no name or expression (code required); subdomain is empty, a function&#39;s name is not an identifier or is reserved, its domain is empty or its kind has no field values (code invalid-value); two functions, or a function and the results, have the same name (code duplicate); a function does not parse, calls a function it may not call, uses a name that is neither the results&#39; nor the query&#39;s, uses functions in a cycle, or cannot be evaluated on these results (code expression-rejected); more than 50 functions, a body over 64 KB, an expression too large or too deep, or an evaluation over the work limit (code too-many); and, as for getFieldValues, out-of-range, unknown-name (also for a function&#39;s domain), wrong-domain, unsupported-variable and not-spatial. |  -  |
**401** | Problem not-authenticated: a token was sent but is invalid or expired, or this server does not allow anonymous data reads and the caller is anonymous or its login has no linked VCell account. |  * WWW-Authenticate - Bearer <br>  |
**403** | Problem forbidden: a token was sent for a login linked to more than one VCell account. |  -  |
**404** | Problem not-found: no such simulation, not one the caller can read, or no such job index. Problem no-results: the simulation has no results for this job. |  -  |
**406** | Problem about:blank: neither JSON nor the Arrow stream is acceptable. |  -  |
**411** | Problem about:blank: the request has no Content-Length (a chunked body); send the body with its length. |  -  |
**413** | Problem too-large: the JSON form would have more values than its limit (ask for application/vnd.apache.arrow.stream, or for one subdomain), or the field more values than one response may carry (export the results instead). Also when a caller who is not signed in (no token, or a login with no linked VCell account) asks for more than this server reads for such callers at once: sign in. |  -  |
**415** | Problem about:blank: the body is not application/json. |  -  |
**426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
**429** | Problem too-many-requests: an anonymous caller (no token, or a login with no linked VCell account) is over its share of this server, per client address: about 120 requests in a burst, 3 a second and 3,000 an hour, 4 at once (per server instance; heavier requests cost more). The member &#39;reason&#39; says which: rate, hourly or concurrency. Wait Retry-After seconds and retry, or sign in. |  * Retry-After - Seconds to wait before retrying. <br>  |
**500** | Problem internal-error: unexpected server error, such as stored values that cannot be read. |  -  |
**503** | Problem service-unavailable: simulation storage did not answer in time or is busy, or the server is reading too much data now. Retry after the Retry-After header&#39;s seconds. Also when this server&#39;s capacity for anonymous callers is full (sign in, or retry after Retry-After seconds). |  * Retry-After - Seconds to wait before retrying. <br>  |

[[Back to top]](#) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to Model list]](../README.md#documentation-for-models) [[Back to README]](../README.md)

