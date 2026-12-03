# SimulationDataApi

All URIs are relative to *https://vcell.cam.uchc.edu*

| Method | HTTP request | Description |
|------------- | ------------- | -------------|
| [**getDatasetInfo**](SimulationDataApi.md#getDatasetInfo) | **GET** /api/v2/data/simulations/{simulationId}/jobs/{jobIndex}/info | Get the metadata of one job&#39;s results |
| [**getDatasetInfoWithHttpInfo**](SimulationDataApi.md#getDatasetInfoWithHttpInfo) | **GET** /api/v2/data/simulations/{simulationId}/jobs/{jobIndex}/info | Get the metadata of one job&#39;s results |
| [**getFieldValues**](SimulationDataApi.md#getFieldValues) | **GET** /api/v2/data/simulations/{simulationId}/jobs/{jobIndex}/field-values | Get the values of one variable at one saved time |
| [**getFieldValuesWithHttpInfo**](SimulationDataApi.md#getFieldValuesWithHttpInfo) | **GET** /api/v2/data/simulations/{simulationId}/jobs/{jobIndex}/field-values | Get the values of one variable at one saved time |
| [**getMesh**](SimulationDataApi.md#getMesh) | **GET** /api/v2/data/simulations/{simulationId}/jobs/{jobIndex}/meshes/{meshId} | Get the structure of one mesh of a job&#39;s results |
| [**getMeshWithHttpInfo**](SimulationDataApi.md#getMeshWithHttpInfo) | **GET** /api/v2/data/simulations/{simulationId}/jobs/{jobIndex}/meshes/{meshId} | Get the structure of one mesh of a job&#39;s results |
| [**getMeshMembraneElements**](SimulationDataApi.md#getMeshMembraneElements) | **GET** /api/v2/data/simulations/{simulationId}/jobs/{jobIndex}/meshes/{meshId}/membrane-elements | Get the membrane element table of a mesh |
| [**getMeshMembraneElementsWithHttpInfo**](SimulationDataApi.md#getMeshMembraneElementsWithHttpInfo) | **GET** /api/v2/data/simulations/{simulationId}/jobs/{jobIndex}/meshes/{meshId}/membrane-elements | Get the membrane element table of a mesh |
| [**getMeshVolumeElements**](SimulationDataApi.md#getMeshVolumeElements) | **GET** /api/v2/data/simulations/{simulationId}/jobs/{jobIndex}/meshes/{meshId}/volume-elements | Get the volume element table of a mesh |
| [**getMeshVolumeElementsWithHttpInfo**](SimulationDataApi.md#getMeshVolumeElementsWithHttpInfo) | **GET** /api/v2/data/simulations/{simulationId}/jobs/{jobIndex}/meshes/{meshId}/volume-elements | Get the volume element table of a mesh |
| [**getParticles**](SimulationDataApi.md#getParticles) | **GET** /api/v2/data/simulations/{simulationId}/jobs/{jobIndex}/particles | Get the particle positions at one saved time |
| [**getParticlesWithHttpInfo**](SimulationDataApi.md#getParticlesWithHttpInfo) | **GET** /api/v2/data/simulations/{simulationId}/jobs/{jobIndex}/particles | Get the particle positions at one saved time |



## getDatasetInfo

> org.vcell.api.dto.data.DatasetInfo getDatasetInfo(simulationId, jobIndex, ifNoneMatch)

Get the metadata of one job&#39;s results

Returns the metadata of the results of one job of a simulation (one point of its parameter scan): the saved times, the variables and the functions stored with the results, and which other outputs exist. The simulation may be the one whose results are wanted or the one that holds them (a simulation saved as equivalent to an earlier one reads that one&#39;s results until it is run itself). Readable by whoever can read a document version that links the simulation, or a simulation of the same owner that inherits its results: its owner, administrators, members of a group such a document is shared with, and anyone, without signing in, when such a document is public (on servers that allow anonymous data reads). A login with no linked VCell account is treated as anonymous. Anyone else gets 404 (not-found), as for a simulation that does not exist. The response&#39;s ETag is its resultsVersion; send it back in If-None-Match to get 304 while the results have not changed (a running simulation&#39;s results change with every saved time).

### Example

```java
// Import classes:
import org.vcell.restclient.ApiClient;
import org.vcell.restclient.ApiException;
import org.vcell.restclient.Configuration;
import org.vcell.restclient.auth.*;
import org.vcell.restclient.models.*;
import org.vcell.restclient.api.SimulationDataApi;

public class Example {
    public static void main(String[] args) {
        ApiClient defaultClient = Configuration.getDefaultApiClient();
        defaultClient.setBasePath("https://vcell.cam.uchc.edu");
        
        // Configure OAuth2 access token for authorization: openId
        OAuth openId = (OAuth) defaultClient.getAuthentication("openId");
        openId.setAccessToken("YOUR ACCESS TOKEN");

        SimulationDataApi apiInstance = new SimulationDataApi(defaultClient);
        String simulationId = "301234567"; // String | The simulation.
        String jobIndex = "0"; // String | The job's index, from 0: its parameter scan point.
        String ifNoneMatch = "\"4f9c2a17e0b3d685\""; // String | The ETag of a copy the caller already has; 304 if the results have not changed since.
        try {
            org.vcell.api.dto.data.DatasetInfo result = apiInstance.getDatasetInfo(simulationId, jobIndex, ifNoneMatch);
            System.out.println(result);
        } catch (ApiException e) {
            System.err.println("Exception when calling SimulationDataApi#getDatasetInfo");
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
| **simulationId** | **String**| The simulation. | |
| **jobIndex** | **String**| The job&#39;s index, from 0: its parameter scan point. | |
| **ifNoneMatch** | **String**| The ETag of a copy the caller already has; 304 if the results have not changed since. | [optional] |

### Return type

[**org.vcell.api.dto.data.DatasetInfo**](org.vcell.api.dto.data.DatasetInfo.md)


### Authorization

[openId](../README.md#openId)

### HTTP request headers

- **Content-Type**: Not defined
- **Accept**: application/json, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
| **200** | The dataset&#39;s metadata. |  * ETag - Identifies the version of the content returned (see the operation). <br>  * Cache-Control - private, no-cache: revalidate before reuse. <br>  |
| **304** | Not modified: If-None-Match names the results&#39; current version. |  * ETag - Identifies the version of the content returned (see the operation). <br>  * Cache-Control - private, no-cache: revalidate before reuse. <br>  |
| **400** | Problem validation-failed: the simulation id is not a number, or the job index not a non-negative whole number (errors[] code invalid-id). |  -  |
| **401** | Problem not-authenticated: a token was sent but is invalid or expired, or this server does not allow anonymous data reads and the caller is anonymous or its login has no linked VCell account (signing in again does not help such a login). |  * WWW-Authenticate - Bearer <br>  |
| **403** | Problem forbidden: a token was sent for a login linked to more than one VCell account. (A login with no linked account reads as anonymous.) |  -  |
| **404** | Problem not-found: no such simulation, not one the caller can read, or no such job index. Problem no-results: the simulation has no results for this job (it has not run, or has written nothing yet). |  -  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **500** | Problem internal-error: unexpected server error. |  -  |
| **503** | Problem service-unavailable: simulation storage did not answer in time, or is busy. Retry after the Retry-After header&#39;s seconds. |  * Retry-After - Seconds to wait before retrying. <br>  |

## getDatasetInfoWithHttpInfo

> ApiResponse<org.vcell.api.dto.data.DatasetInfo> getDatasetInfo getDatasetInfoWithHttpInfo(simulationId, jobIndex, ifNoneMatch)

Get the metadata of one job&#39;s results

Returns the metadata of the results of one job of a simulation (one point of its parameter scan): the saved times, the variables and the functions stored with the results, and which other outputs exist. The simulation may be the one whose results are wanted or the one that holds them (a simulation saved as equivalent to an earlier one reads that one&#39;s results until it is run itself). Readable by whoever can read a document version that links the simulation, or a simulation of the same owner that inherits its results: its owner, administrators, members of a group such a document is shared with, and anyone, without signing in, when such a document is public (on servers that allow anonymous data reads). A login with no linked VCell account is treated as anonymous. Anyone else gets 404 (not-found), as for a simulation that does not exist. The response&#39;s ETag is its resultsVersion; send it back in If-None-Match to get 304 while the results have not changed (a running simulation&#39;s results change with every saved time).

### Example

```java
// Import classes:
import org.vcell.restclient.ApiClient;
import org.vcell.restclient.ApiException;
import org.vcell.restclient.ApiResponse;
import org.vcell.restclient.Configuration;
import org.vcell.restclient.auth.*;
import org.vcell.restclient.models.*;
import org.vcell.restclient.api.SimulationDataApi;

public class Example {
    public static void main(String[] args) {
        ApiClient defaultClient = Configuration.getDefaultApiClient();
        defaultClient.setBasePath("https://vcell.cam.uchc.edu");
        
        // Configure OAuth2 access token for authorization: openId
        OAuth openId = (OAuth) defaultClient.getAuthentication("openId");
        openId.setAccessToken("YOUR ACCESS TOKEN");

        SimulationDataApi apiInstance = new SimulationDataApi(defaultClient);
        String simulationId = "301234567"; // String | The simulation.
        String jobIndex = "0"; // String | The job's index, from 0: its parameter scan point.
        String ifNoneMatch = "\"4f9c2a17e0b3d685\""; // String | The ETag of a copy the caller already has; 304 if the results have not changed since.
        try {
            ApiResponse<org.vcell.api.dto.data.DatasetInfo> response = apiInstance.getDatasetInfoWithHttpInfo(simulationId, jobIndex, ifNoneMatch);
            System.out.println("Status code: " + response.getStatusCode());
            System.out.println("Response headers: " + response.getHeaders());
            System.out.println("Response body: " + response.getData());
        } catch (ApiException e) {
            System.err.println("Exception when calling SimulationDataApi#getDatasetInfo");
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
| **simulationId** | **String**| The simulation. | |
| **jobIndex** | **String**| The job&#39;s index, from 0: its parameter scan point. | |
| **ifNoneMatch** | **String**| The ETag of a copy the caller already has; 304 if the results have not changed since. | [optional] |

### Return type

ApiResponse<[**org.vcell.api.dto.data.DatasetInfo**](org.vcell.api.dto.data.DatasetInfo.md)>


### Authorization

[openId](../README.md#openId)

### HTTP request headers

- **Content-Type**: Not defined
- **Accept**: application/json, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
| **200** | The dataset&#39;s metadata. |  * ETag - Identifies the version of the content returned (see the operation). <br>  * Cache-Control - private, no-cache: revalidate before reuse. <br>  |
| **304** | Not modified: If-None-Match names the results&#39; current version. |  * ETag - Identifies the version of the content returned (see the operation). <br>  * Cache-Control - private, no-cache: revalidate before reuse. <br>  |
| **400** | Problem validation-failed: the simulation id is not a number, or the job index not a non-negative whole number (errors[] code invalid-id). |  -  |
| **401** | Problem not-authenticated: a token was sent but is invalid or expired, or this server does not allow anonymous data reads and the caller is anonymous or its login has no linked VCell account (signing in again does not help such a login). |  * WWW-Authenticate - Bearer <br>  |
| **403** | Problem forbidden: a token was sent for a login linked to more than one VCell account. (A login with no linked account reads as anonymous.) |  -  |
| **404** | Problem not-found: no such simulation, not one the caller can read, or no such job index. Problem no-results: the simulation has no results for this job (it has not run, or has written nothing yet). |  -  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **500** | Problem internal-error: unexpected server error. |  -  |
| **503** | Problem service-unavailable: simulation storage did not answer in time, or is busy. Retry after the Retry-After header&#39;s seconds. |  * Retry-After - Seconds to wait before retrying. <br>  |


## getFieldValues

> org.vcell.api.dto.data.FieldValues getFieldValues(simulationId, jobIndex, timeIndex, variable, subdomain, ifNoneMatch)

Get the values of one variable at one saved time

Returns the values of one variable, or one function stored with the results, at one saved time of a job&#39;s spatial results: one value per element of the variable&#39;s kind (volume elements, membrane elements, or regions), in element index order, as the mesh&#39;s element tables number them; or, with subdomain, only that compartment&#39;s or membrane&#39;s elements, in ascending element index. A value is missing (null in JSON, a cleared validity bit in Arrow) outside the variable&#39;s domain and where the results stored no value. As an Arrow IPC stream (Accept: application/vnd.apache.arrow.stream; one float64 column &#39;value&#39;; the schema metadata carries vcell.variable, vcell.kind, vcell.domain, vcell.timeIndex, vcell.time, vcell.meshId, vcell.subdomain, vcell.valuesVersion and vcell.rowCount, which a reader must check) or as JSON, up to the JSON limit of values (413 above it). Post-processing and contour variables, functions not stored with the results, and non-spatial results have no field values here (400). Readable by whoever can read the dataset&#39;s info. The ETag is the valuesVersion, which also depends on the subdomain and the representation; send it back in If-None-Match to get 304 while the values have not changed. Saving later times does not change it.

### Example

```java
// Import classes:
import org.vcell.restclient.ApiClient;
import org.vcell.restclient.ApiException;
import org.vcell.restclient.Configuration;
import org.vcell.restclient.auth.*;
import org.vcell.restclient.models.*;
import org.vcell.restclient.api.SimulationDataApi;

public class Example {
    public static void main(String[] args) {
        ApiClient defaultClient = Configuration.getDefaultApiClient();
        defaultClient.setBasePath("https://vcell.cam.uchc.edu");
        
        // Configure OAuth2 access token for authorization: openId
        OAuth openId = (OAuth) defaultClient.getAuthentication("openId");
        openId.setAccessToken("YOUR ACCESS TOKEN");

        SimulationDataApi apiInstance = new SimulationDataApi(defaultClient);
        String simulationId = "301234567"; // String | The simulation.
        String jobIndex = "0"; // String | The job's index, from 0: its parameter scan point.
        Integer timeIndex = 0; // Integer | The saved time: an index into the dataset's info.times, from 0.
        String variable = "Ca_cyt"; // String | The variable, or a function stored with the results, as the dataset's info lists it (variables[].name).
        String subdomain = "cyt"; // String | Only the elements of this compartment (a volume variable) or membrane (a membrane variable), as the mesh names them; omit it for the whole mesh.
        String ifNoneMatch = "\"51be0f9a2c7d4e18\""; // String | The ETag of a copy the caller already has; 304 if the values have not changed since.
        try {
            org.vcell.api.dto.data.FieldValues result = apiInstance.getFieldValues(simulationId, jobIndex, timeIndex, variable, subdomain, ifNoneMatch);
            System.out.println(result);
        } catch (ApiException e) {
            System.err.println("Exception when calling SimulationDataApi#getFieldValues");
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
| **simulationId** | **String**| The simulation. | |
| **jobIndex** | **String**| The job&#39;s index, from 0: its parameter scan point. | |
| **timeIndex** | **Integer**| The saved time: an index into the dataset&#39;s info.times, from 0. | |
| **variable** | **String**| The variable, or a function stored with the results, as the dataset&#39;s info lists it (variables[].name). | |
| **subdomain** | **String**| Only the elements of this compartment (a volume variable) or membrane (a membrane variable), as the mesh names them; omit it for the whole mesh. | [optional] |
| **ifNoneMatch** | **String**| The ETag of a copy the caller already has; 304 if the values have not changed since. | [optional] |

### Return type

[**org.vcell.api.dto.data.FieldValues**](org.vcell.api.dto.data.FieldValues.md)


### Authorization

[openId](../README.md#openId)

### HTTP request headers

- **Content-Type**: Not defined
- **Accept**: application/json, application/vnd.apache.arrow.stream, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
| **200** | The values. |  * ETag - Identifies the version of the content returned (see the operation). <br>  * Cache-Control - private, no-cache: revalidate before reuse. <br>  |
| **304** | Not modified: If-None-Match names the values&#39; current version. |  * ETag - Identifies the version of the content returned (see the operation). <br>  * Cache-Control - private, no-cache: revalidate before reuse. <br>  |
| **400** | Problem validation-failed: an id in the path is not valid (code invalid-id); variable or timeIndex is missing (code required); timeIndex is not a whole number, subdomain is empty, or a parameter is sent more than once (code invalid-value); timeIndex is not an index into the dataset&#39;s times (code out-of-range); the results have no such variable or stored function, or no such subdomain (code unknown-name); the subdomain is a membrane for a volume variable or a compartment for a membrane variable (code wrong-domain); the variable is a post-processing or contour variable, or the results&#39; format has no field values here (code unsupported-variable); the results are not spatial (code not-spatial). |  -  |
| **401** | Problem not-authenticated: a token was sent but is invalid or expired, or this server does not allow anonymous data reads and the caller is anonymous or its login has no linked VCell account. |  * WWW-Authenticate - Bearer <br>  |
| **403** | Problem forbidden: a token was sent for a login linked to more than one VCell account. |  -  |
| **404** | Problem not-found: no such simulation, not one the caller can read, or no such job index. Problem no-results: the simulation has no results for this job. |  -  |
| **406** | Problem about:blank: neither JSON nor the Arrow stream is acceptable. |  -  |
| **413** | Problem too-large: the JSON form would have more values than its limit (ask for application/vnd.apache.arrow.stream, or for one subdomain), or the field more values than one response may carry (export the results instead). |  -  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **500** | Problem internal-error: unexpected server error, such as stored values that cannot be read. |  -  |
| **503** | Problem service-unavailable: simulation storage did not answer in time or is busy, or the server is reading too much data now. Retry after the Retry-After header&#39;s seconds. |  * Retry-After - Seconds to wait before retrying. <br>  |

## getFieldValuesWithHttpInfo

> ApiResponse<org.vcell.api.dto.data.FieldValues> getFieldValues getFieldValuesWithHttpInfo(simulationId, jobIndex, timeIndex, variable, subdomain, ifNoneMatch)

Get the values of one variable at one saved time

Returns the values of one variable, or one function stored with the results, at one saved time of a job&#39;s spatial results: one value per element of the variable&#39;s kind (volume elements, membrane elements, or regions), in element index order, as the mesh&#39;s element tables number them; or, with subdomain, only that compartment&#39;s or membrane&#39;s elements, in ascending element index. A value is missing (null in JSON, a cleared validity bit in Arrow) outside the variable&#39;s domain and where the results stored no value. As an Arrow IPC stream (Accept: application/vnd.apache.arrow.stream; one float64 column &#39;value&#39;; the schema metadata carries vcell.variable, vcell.kind, vcell.domain, vcell.timeIndex, vcell.time, vcell.meshId, vcell.subdomain, vcell.valuesVersion and vcell.rowCount, which a reader must check) or as JSON, up to the JSON limit of values (413 above it). Post-processing and contour variables, functions not stored with the results, and non-spatial results have no field values here (400). Readable by whoever can read the dataset&#39;s info. The ETag is the valuesVersion, which also depends on the subdomain and the representation; send it back in If-None-Match to get 304 while the values have not changed. Saving later times does not change it.

### Example

```java
// Import classes:
import org.vcell.restclient.ApiClient;
import org.vcell.restclient.ApiException;
import org.vcell.restclient.ApiResponse;
import org.vcell.restclient.Configuration;
import org.vcell.restclient.auth.*;
import org.vcell.restclient.models.*;
import org.vcell.restclient.api.SimulationDataApi;

public class Example {
    public static void main(String[] args) {
        ApiClient defaultClient = Configuration.getDefaultApiClient();
        defaultClient.setBasePath("https://vcell.cam.uchc.edu");
        
        // Configure OAuth2 access token for authorization: openId
        OAuth openId = (OAuth) defaultClient.getAuthentication("openId");
        openId.setAccessToken("YOUR ACCESS TOKEN");

        SimulationDataApi apiInstance = new SimulationDataApi(defaultClient);
        String simulationId = "301234567"; // String | The simulation.
        String jobIndex = "0"; // String | The job's index, from 0: its parameter scan point.
        Integer timeIndex = 0; // Integer | The saved time: an index into the dataset's info.times, from 0.
        String variable = "Ca_cyt"; // String | The variable, or a function stored with the results, as the dataset's info lists it (variables[].name).
        String subdomain = "cyt"; // String | Only the elements of this compartment (a volume variable) or membrane (a membrane variable), as the mesh names them; omit it for the whole mesh.
        String ifNoneMatch = "\"51be0f9a2c7d4e18\""; // String | The ETag of a copy the caller already has; 304 if the values have not changed since.
        try {
            ApiResponse<org.vcell.api.dto.data.FieldValues> response = apiInstance.getFieldValuesWithHttpInfo(simulationId, jobIndex, timeIndex, variable, subdomain, ifNoneMatch);
            System.out.println("Status code: " + response.getStatusCode());
            System.out.println("Response headers: " + response.getHeaders());
            System.out.println("Response body: " + response.getData());
        } catch (ApiException e) {
            System.err.println("Exception when calling SimulationDataApi#getFieldValues");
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
| **simulationId** | **String**| The simulation. | |
| **jobIndex** | **String**| The job&#39;s index, from 0: its parameter scan point. | |
| **timeIndex** | **Integer**| The saved time: an index into the dataset&#39;s info.times, from 0. | |
| **variable** | **String**| The variable, or a function stored with the results, as the dataset&#39;s info lists it (variables[].name). | |
| **subdomain** | **String**| Only the elements of this compartment (a volume variable) or membrane (a membrane variable), as the mesh names them; omit it for the whole mesh. | [optional] |
| **ifNoneMatch** | **String**| The ETag of a copy the caller already has; 304 if the values have not changed since. | [optional] |

### Return type

ApiResponse<[**org.vcell.api.dto.data.FieldValues**](org.vcell.api.dto.data.FieldValues.md)>


### Authorization

[openId](../README.md#openId)

### HTTP request headers

- **Content-Type**: Not defined
- **Accept**: application/json, application/vnd.apache.arrow.stream, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
| **200** | The values. |  * ETag - Identifies the version of the content returned (see the operation). <br>  * Cache-Control - private, no-cache: revalidate before reuse. <br>  |
| **304** | Not modified: If-None-Match names the values&#39; current version. |  * ETag - Identifies the version of the content returned (see the operation). <br>  * Cache-Control - private, no-cache: revalidate before reuse. <br>  |
| **400** | Problem validation-failed: an id in the path is not valid (code invalid-id); variable or timeIndex is missing (code required); timeIndex is not a whole number, subdomain is empty, or a parameter is sent more than once (code invalid-value); timeIndex is not an index into the dataset&#39;s times (code out-of-range); the results have no such variable or stored function, or no such subdomain (code unknown-name); the subdomain is a membrane for a volume variable or a compartment for a membrane variable (code wrong-domain); the variable is a post-processing or contour variable, or the results&#39; format has no field values here (code unsupported-variable); the results are not spatial (code not-spatial). |  -  |
| **401** | Problem not-authenticated: a token was sent but is invalid or expired, or this server does not allow anonymous data reads and the caller is anonymous or its login has no linked VCell account. |  * WWW-Authenticate - Bearer <br>  |
| **403** | Problem forbidden: a token was sent for a login linked to more than one VCell account. |  -  |
| **404** | Problem not-found: no such simulation, not one the caller can read, or no such job index. Problem no-results: the simulation has no results for this job. |  -  |
| **406** | Problem about:blank: neither JSON nor the Arrow stream is acceptable. |  -  |
| **413** | Problem too-large: the JSON form would have more values than its limit (ask for application/vnd.apache.arrow.stream, or for one subdomain), or the field more values than one response may carry (export the results instead). |  -  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **500** | Problem internal-error: unexpected server error, such as stored values that cannot be read. |  -  |
| **503** | Problem service-unavailable: simulation storage did not answer in time or is busy, or the server is reading too much data now. Retry after the Retry-After header&#39;s seconds. |  * Retry-After - Seconds to wait before retrying. <br>  |


## getMesh

> org.vcell.api.dto.data.Mesh getMesh(simulationId, jobIndex, meshId, ifNoneMatch)

Get the structure of one mesh of a job&#39;s results

Returns one mesh of a job&#39;s results, as the dataset&#39;s info lists them (meshes): its grid (size, origin, extent, how an element index maps to a position), its volume and membrane regions, and the compartments and membranes they belong to. The per-element tables are separate resources (volume-elements, membrane-elements). Finite volume and moving boundary meshes are served; a Chombo mesh is not (400 unsupported-mesh). Readable by whoever can read the dataset&#39;s info. The ETag is the meshVersion; send it back in If-None-Match to get 304 while the mesh has not changed.

### Example

```java
// Import classes:
import org.vcell.restclient.ApiClient;
import org.vcell.restclient.ApiException;
import org.vcell.restclient.Configuration;
import org.vcell.restclient.auth.*;
import org.vcell.restclient.models.*;
import org.vcell.restclient.api.SimulationDataApi;

public class Example {
    public static void main(String[] args) {
        ApiClient defaultClient = Configuration.getDefaultApiClient();
        defaultClient.setBasePath("https://vcell.cam.uchc.edu");
        
        // Configure OAuth2 access token for authorization: openId
        OAuth openId = (OAuth) defaultClient.getAuthentication("openId");
        openId.setAccessToken("YOUR ACCESS TOKEN");

        SimulationDataApi apiInstance = new SimulationDataApi(defaultClient);
        String simulationId = "301234567"; // String | The simulation.
        String jobIndex = "0"; // String | The job's index, from 0: its parameter scan point.
        String meshId = "0"; // String | The mesh, as the dataset's info lists it (meshes[].meshId); opaque.
        String ifNoneMatch = "\"9a1c44e0b7d2f315\""; // String | The ETag of a copy the caller already has; 304 if the mesh has not changed since.
        try {
            org.vcell.api.dto.data.Mesh result = apiInstance.getMesh(simulationId, jobIndex, meshId, ifNoneMatch);
            System.out.println(result);
        } catch (ApiException e) {
            System.err.println("Exception when calling SimulationDataApi#getMesh");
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
| **simulationId** | **String**| The simulation. | |
| **jobIndex** | **String**| The job&#39;s index, from 0: its parameter scan point. | |
| **meshId** | **String**| The mesh, as the dataset&#39;s info lists it (meshes[].meshId); opaque. | |
| **ifNoneMatch** | **String**| The ETag of a copy the caller already has; 304 if the mesh has not changed since. | [optional] |

### Return type

[**org.vcell.api.dto.data.Mesh**](org.vcell.api.dto.data.Mesh.md)


### Authorization

[openId](../README.md#openId)

### HTTP request headers

- **Content-Type**: Not defined
- **Accept**: application/json, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
| **200** | The mesh&#39;s structure. |  * ETag - Identifies the version of the content returned (see the operation). <br>  * Cache-Control - private, no-cache: revalidate before reuse. <br>  |
| **304** | Not modified: If-None-Match names the mesh&#39;s current version. |  * ETag - Identifies the version of the content returned (see the operation). <br>  * Cache-Control - private, no-cache: revalidate before reuse. <br>  |
| **400** | Problem validation-failed: the simulation id is not a number, or the job index not a non-negative whole number (errors[] code invalid-id); or the mesh is not served here (code unsupported-mesh: a Chombo mesh). |  -  |
| **401** | Problem not-authenticated: a token was sent but is invalid or expired, or this server does not allow anonymous data reads and the caller is anonymous or its login has no linked VCell account. |  * WWW-Authenticate - Bearer <br>  |
| **403** | Problem forbidden: a token was sent for a login linked to more than one VCell account. |  -  |
| **404** | Problem not-found: no such simulation, not one the caller can read, no such job index, or no such mesh (non-spatial results have none). Problem no-results: the simulation has no results for this job. |  -  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **500** | Problem internal-error: unexpected server error. |  -  |
| **503** | Problem service-unavailable: simulation storage did not answer in time, or is busy. Retry after the Retry-After header&#39;s seconds. |  * Retry-After - Seconds to wait before retrying. <br>  |

## getMeshWithHttpInfo

> ApiResponse<org.vcell.api.dto.data.Mesh> getMesh getMeshWithHttpInfo(simulationId, jobIndex, meshId, ifNoneMatch)

Get the structure of one mesh of a job&#39;s results

Returns one mesh of a job&#39;s results, as the dataset&#39;s info lists them (meshes): its grid (size, origin, extent, how an element index maps to a position), its volume and membrane regions, and the compartments and membranes they belong to. The per-element tables are separate resources (volume-elements, membrane-elements). Finite volume and moving boundary meshes are served; a Chombo mesh is not (400 unsupported-mesh). Readable by whoever can read the dataset&#39;s info. The ETag is the meshVersion; send it back in If-None-Match to get 304 while the mesh has not changed.

### Example

```java
// Import classes:
import org.vcell.restclient.ApiClient;
import org.vcell.restclient.ApiException;
import org.vcell.restclient.ApiResponse;
import org.vcell.restclient.Configuration;
import org.vcell.restclient.auth.*;
import org.vcell.restclient.models.*;
import org.vcell.restclient.api.SimulationDataApi;

public class Example {
    public static void main(String[] args) {
        ApiClient defaultClient = Configuration.getDefaultApiClient();
        defaultClient.setBasePath("https://vcell.cam.uchc.edu");
        
        // Configure OAuth2 access token for authorization: openId
        OAuth openId = (OAuth) defaultClient.getAuthentication("openId");
        openId.setAccessToken("YOUR ACCESS TOKEN");

        SimulationDataApi apiInstance = new SimulationDataApi(defaultClient);
        String simulationId = "301234567"; // String | The simulation.
        String jobIndex = "0"; // String | The job's index, from 0: its parameter scan point.
        String meshId = "0"; // String | The mesh, as the dataset's info lists it (meshes[].meshId); opaque.
        String ifNoneMatch = "\"9a1c44e0b7d2f315\""; // String | The ETag of a copy the caller already has; 304 if the mesh has not changed since.
        try {
            ApiResponse<org.vcell.api.dto.data.Mesh> response = apiInstance.getMeshWithHttpInfo(simulationId, jobIndex, meshId, ifNoneMatch);
            System.out.println("Status code: " + response.getStatusCode());
            System.out.println("Response headers: " + response.getHeaders());
            System.out.println("Response body: " + response.getData());
        } catch (ApiException e) {
            System.err.println("Exception when calling SimulationDataApi#getMesh");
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
| **simulationId** | **String**| The simulation. | |
| **jobIndex** | **String**| The job&#39;s index, from 0: its parameter scan point. | |
| **meshId** | **String**| The mesh, as the dataset&#39;s info lists it (meshes[].meshId); opaque. | |
| **ifNoneMatch** | **String**| The ETag of a copy the caller already has; 304 if the mesh has not changed since. | [optional] |

### Return type

ApiResponse<[**org.vcell.api.dto.data.Mesh**](org.vcell.api.dto.data.Mesh.md)>


### Authorization

[openId](../README.md#openId)

### HTTP request headers

- **Content-Type**: Not defined
- **Accept**: application/json, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
| **200** | The mesh&#39;s structure. |  * ETag - Identifies the version of the content returned (see the operation). <br>  * Cache-Control - private, no-cache: revalidate before reuse. <br>  |
| **304** | Not modified: If-None-Match names the mesh&#39;s current version. |  * ETag - Identifies the version of the content returned (see the operation). <br>  * Cache-Control - private, no-cache: revalidate before reuse. <br>  |
| **400** | Problem validation-failed: the simulation id is not a number, or the job index not a non-negative whole number (errors[] code invalid-id); or the mesh is not served here (code unsupported-mesh: a Chombo mesh). |  -  |
| **401** | Problem not-authenticated: a token was sent but is invalid or expired, or this server does not allow anonymous data reads and the caller is anonymous or its login has no linked VCell account. |  * WWW-Authenticate - Bearer <br>  |
| **403** | Problem forbidden: a token was sent for a login linked to more than one VCell account. |  -  |
| **404** | Problem not-found: no such simulation, not one the caller can read, no such job index, or no such mesh (non-spatial results have none). Problem no-results: the simulation has no results for this job. |  -  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **500** | Problem internal-error: unexpected server error. |  -  |
| **503** | Problem service-unavailable: simulation storage did not answer in time, or is busy. Retry after the Retry-After header&#39;s seconds. |  * Retry-After - Seconds to wait before retrying. <br>  |


## getMeshMembraneElements

> org.vcell.api.dto.data.MeshMembraneElements getMeshMembraneElements(simulationId, jobIndex, meshId, columns, ifNoneMatch)

Get the membrane element table of a mesh

Returns one row per membrane element of a finite volume mesh, in element index order (the index field values use), with the columns named in columns, and only those: inside, outside (the volume elements on either side), region (the membrane region), n0-n3 (neighbouring membrane elements, -1 for none), all int32; area, normalX, normalY, normalZ, centroidX, centroidY, centroidZ, float64, null where the results stored no metrics. A viewer needs inside,outside,region; rebuilding the mesh needs all of them. As an Arrow IPC stream (Accept: application/vnd.apache.arrow.stream; the schema metadata carries vcell.meshId, vcell.meshVersion and vcell.rowCount, which a reader must check) or as JSON, column-major, up to the JSON limit of values, counted as rows times columns (413 above it). Moving boundary and Chombo meshes have no element tables (400 unsupported-mesh). Access, ETag and 304 as for the mesh; the ETag also depends on the columns and the representation.

### Example

```java
// Import classes:
import org.vcell.restclient.ApiClient;
import org.vcell.restclient.ApiException;
import org.vcell.restclient.Configuration;
import org.vcell.restclient.auth.*;
import org.vcell.restclient.models.*;
import org.vcell.restclient.api.SimulationDataApi;

public class Example {
    public static void main(String[] args) {
        ApiClient defaultClient = Configuration.getDefaultApiClient();
        defaultClient.setBasePath("https://vcell.cam.uchc.edu");
        
        // Configure OAuth2 access token for authorization: openId
        OAuth openId = (OAuth) defaultClient.getAuthentication("openId");
        openId.setAccessToken("YOUR ACCESS TOKEN");

        SimulationDataApi apiInstance = new SimulationDataApi(defaultClient);
        String simulationId = "301234567"; // String | The simulation.
        String jobIndex = "0"; // String | The job's index, from 0: its parameter scan point.
        String meshId = "0"; // String | The mesh, as the dataset's info lists it (meshes[].meshId); opaque.
        String columns = "inside,outside,region"; // String | The columns to return, comma-separated, in any order: inside, outside, region, n0, n1, n2, n3, area, normalX, normalY, normalZ, centroidX, centroidY, centroidZ. There is no default: name the columns you use.
        String ifNoneMatch = "\"5be09c71d2a4f803\""; // String | The ETag of a copy the caller already has; 304 if the table has not changed since.
        try {
            org.vcell.api.dto.data.MeshMembraneElements result = apiInstance.getMeshMembraneElements(simulationId, jobIndex, meshId, columns, ifNoneMatch);
            System.out.println(result);
        } catch (ApiException e) {
            System.err.println("Exception when calling SimulationDataApi#getMeshMembraneElements");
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
| **simulationId** | **String**| The simulation. | |
| **jobIndex** | **String**| The job&#39;s index, from 0: its parameter scan point. | |
| **meshId** | **String**| The mesh, as the dataset&#39;s info lists it (meshes[].meshId); opaque. | |
| **columns** | **String**| The columns to return, comma-separated, in any order: inside, outside, region, n0, n1, n2, n3, area, normalX, normalY, normalZ, centroidX, centroidY, centroidZ. There is no default: name the columns you use. | |
| **ifNoneMatch** | **String**| The ETag of a copy the caller already has; 304 if the table has not changed since. | [optional] |

### Return type

[**org.vcell.api.dto.data.MeshMembraneElements**](org.vcell.api.dto.data.MeshMembraneElements.md)


### Authorization

[openId](../README.md#openId)

### HTTP request headers

- **Content-Type**: Not defined
- **Accept**: application/json, application/vnd.apache.arrow.stream, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
| **200** | The membrane element table, with the columns asked for. |  * ETag - Identifies the version of the content returned (see the operation). <br>  * Cache-Control - private, no-cache: revalidate before reuse. <br>  |
| **304** | Not modified: If-None-Match names the table&#39;s current version. |  * ETag - Identifies the version of the content returned (see the operation). <br>  * Cache-Control - private, no-cache: revalidate before reuse. <br>  |
| **400** | Problem validation-failed: an id in the path is not valid (code invalid-id); columns names no column (code required) or one that is not a column (code unknown-name); or the mesh has no element tables here (code unsupported-mesh: a moving boundary or Chombo mesh). |  -  |
| **401** | Problem not-authenticated: as for the mesh. |  * WWW-Authenticate - Bearer <br>  |
| **403** | Problem forbidden: as for the mesh. |  -  |
| **404** | Problem not-found or no-results: as for the mesh. |  -  |
| **406** | Problem about:blank: neither JSON nor the Arrow stream is acceptable. |  -  |
| **413** | Problem too-large: the JSON form would have more values than its limit (ask for application/vnd.apache.arrow.stream, or for fewer columns), or the table more rows than one response may carry. |  -  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **500** | Problem internal-error: unexpected server error. |  -  |
| **503** | Problem service-unavailable: simulation storage did not answer in time or is busy, or the server is reading too much data now. Retry after the Retry-After header&#39;s seconds. |  * Retry-After - Seconds to wait before retrying. <br>  |

## getMeshMembraneElementsWithHttpInfo

> ApiResponse<org.vcell.api.dto.data.MeshMembraneElements> getMeshMembraneElements getMeshMembraneElementsWithHttpInfo(simulationId, jobIndex, meshId, columns, ifNoneMatch)

Get the membrane element table of a mesh

Returns one row per membrane element of a finite volume mesh, in element index order (the index field values use), with the columns named in columns, and only those: inside, outside (the volume elements on either side), region (the membrane region), n0-n3 (neighbouring membrane elements, -1 for none), all int32; area, normalX, normalY, normalZ, centroidX, centroidY, centroidZ, float64, null where the results stored no metrics. A viewer needs inside,outside,region; rebuilding the mesh needs all of them. As an Arrow IPC stream (Accept: application/vnd.apache.arrow.stream; the schema metadata carries vcell.meshId, vcell.meshVersion and vcell.rowCount, which a reader must check) or as JSON, column-major, up to the JSON limit of values, counted as rows times columns (413 above it). Moving boundary and Chombo meshes have no element tables (400 unsupported-mesh). Access, ETag and 304 as for the mesh; the ETag also depends on the columns and the representation.

### Example

```java
// Import classes:
import org.vcell.restclient.ApiClient;
import org.vcell.restclient.ApiException;
import org.vcell.restclient.ApiResponse;
import org.vcell.restclient.Configuration;
import org.vcell.restclient.auth.*;
import org.vcell.restclient.models.*;
import org.vcell.restclient.api.SimulationDataApi;

public class Example {
    public static void main(String[] args) {
        ApiClient defaultClient = Configuration.getDefaultApiClient();
        defaultClient.setBasePath("https://vcell.cam.uchc.edu");
        
        // Configure OAuth2 access token for authorization: openId
        OAuth openId = (OAuth) defaultClient.getAuthentication("openId");
        openId.setAccessToken("YOUR ACCESS TOKEN");

        SimulationDataApi apiInstance = new SimulationDataApi(defaultClient);
        String simulationId = "301234567"; // String | The simulation.
        String jobIndex = "0"; // String | The job's index, from 0: its parameter scan point.
        String meshId = "0"; // String | The mesh, as the dataset's info lists it (meshes[].meshId); opaque.
        String columns = "inside,outside,region"; // String | The columns to return, comma-separated, in any order: inside, outside, region, n0, n1, n2, n3, area, normalX, normalY, normalZ, centroidX, centroidY, centroidZ. There is no default: name the columns you use.
        String ifNoneMatch = "\"5be09c71d2a4f803\""; // String | The ETag of a copy the caller already has; 304 if the table has not changed since.
        try {
            ApiResponse<org.vcell.api.dto.data.MeshMembraneElements> response = apiInstance.getMeshMembraneElementsWithHttpInfo(simulationId, jobIndex, meshId, columns, ifNoneMatch);
            System.out.println("Status code: " + response.getStatusCode());
            System.out.println("Response headers: " + response.getHeaders());
            System.out.println("Response body: " + response.getData());
        } catch (ApiException e) {
            System.err.println("Exception when calling SimulationDataApi#getMeshMembraneElements");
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
| **simulationId** | **String**| The simulation. | |
| **jobIndex** | **String**| The job&#39;s index, from 0: its parameter scan point. | |
| **meshId** | **String**| The mesh, as the dataset&#39;s info lists it (meshes[].meshId); opaque. | |
| **columns** | **String**| The columns to return, comma-separated, in any order: inside, outside, region, n0, n1, n2, n3, area, normalX, normalY, normalZ, centroidX, centroidY, centroidZ. There is no default: name the columns you use. | |
| **ifNoneMatch** | **String**| The ETag of a copy the caller already has; 304 if the table has not changed since. | [optional] |

### Return type

ApiResponse<[**org.vcell.api.dto.data.MeshMembraneElements**](org.vcell.api.dto.data.MeshMembraneElements.md)>


### Authorization

[openId](../README.md#openId)

### HTTP request headers

- **Content-Type**: Not defined
- **Accept**: application/json, application/vnd.apache.arrow.stream, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
| **200** | The membrane element table, with the columns asked for. |  * ETag - Identifies the version of the content returned (see the operation). <br>  * Cache-Control - private, no-cache: revalidate before reuse. <br>  |
| **304** | Not modified: If-None-Match names the table&#39;s current version. |  * ETag - Identifies the version of the content returned (see the operation). <br>  * Cache-Control - private, no-cache: revalidate before reuse. <br>  |
| **400** | Problem validation-failed: an id in the path is not valid (code invalid-id); columns names no column (code required) or one that is not a column (code unknown-name); or the mesh has no element tables here (code unsupported-mesh: a moving boundary or Chombo mesh). |  -  |
| **401** | Problem not-authenticated: as for the mesh. |  * WWW-Authenticate - Bearer <br>  |
| **403** | Problem forbidden: as for the mesh. |  -  |
| **404** | Problem not-found or no-results: as for the mesh. |  -  |
| **406** | Problem about:blank: neither JSON nor the Arrow stream is acceptable. |  -  |
| **413** | Problem too-large: the JSON form would have more values than its limit (ask for application/vnd.apache.arrow.stream, or for fewer columns), or the table more rows than one response may carry. |  -  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **500** | Problem internal-error: unexpected server error. |  -  |
| **503** | Problem service-unavailable: simulation storage did not answer in time or is busy, or the server is reading too much data now. Retry after the Retry-After header&#39;s seconds. |  * Retry-After - Seconds to wait before retrying. <br>  |


## getMeshVolumeElements

> org.vcell.api.dto.data.MeshVolumeElements getMeshVolumeElements(simulationId, jobIndex, meshId, ifNoneMatch)

Get the volume element table of a mesh

Returns one row per volume element of a finite volume mesh, in element index order (the index field values use): its volume region (column region, int32). As an Arrow IPC stream (Accept: application/vnd.apache.arrow.stream; the schema metadata carries vcell.meshId, vcell.meshVersion and vcell.rowCount, which a reader must check) or as JSON, column-major, up to the JSON limit of values (413 above it). Moving boundary and Chombo meshes have no element tables (400 unsupported-mesh). Access, ETag and 304 as for the mesh; the ETag also depends on the representation.

### Example

```java
// Import classes:
import org.vcell.restclient.ApiClient;
import org.vcell.restclient.ApiException;
import org.vcell.restclient.Configuration;
import org.vcell.restclient.auth.*;
import org.vcell.restclient.models.*;
import org.vcell.restclient.api.SimulationDataApi;

public class Example {
    public static void main(String[] args) {
        ApiClient defaultClient = Configuration.getDefaultApiClient();
        defaultClient.setBasePath("https://vcell.cam.uchc.edu");
        
        // Configure OAuth2 access token for authorization: openId
        OAuth openId = (OAuth) defaultClient.getAuthentication("openId");
        openId.setAccessToken("YOUR ACCESS TOKEN");

        SimulationDataApi apiInstance = new SimulationDataApi(defaultClient);
        String simulationId = "301234567"; // String | The simulation.
        String jobIndex = "0"; // String | The job's index, from 0: its parameter scan point.
        String meshId = "0"; // String | The mesh, as the dataset's info lists it (meshes[].meshId); opaque.
        String ifNoneMatch = "\"5be09c71d2a4f803\""; // String | The ETag of a copy the caller already has; 304 if the table has not changed since.
        try {
            org.vcell.api.dto.data.MeshVolumeElements result = apiInstance.getMeshVolumeElements(simulationId, jobIndex, meshId, ifNoneMatch);
            System.out.println(result);
        } catch (ApiException e) {
            System.err.println("Exception when calling SimulationDataApi#getMeshVolumeElements");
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
| **simulationId** | **String**| The simulation. | |
| **jobIndex** | **String**| The job&#39;s index, from 0: its parameter scan point. | |
| **meshId** | **String**| The mesh, as the dataset&#39;s info lists it (meshes[].meshId); opaque. | |
| **ifNoneMatch** | **String**| The ETag of a copy the caller already has; 304 if the table has not changed since. | [optional] |

### Return type

[**org.vcell.api.dto.data.MeshVolumeElements**](org.vcell.api.dto.data.MeshVolumeElements.md)


### Authorization

[openId](../README.md#openId)

### HTTP request headers

- **Content-Type**: Not defined
- **Accept**: application/json, application/vnd.apache.arrow.stream, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
| **200** | The volume element table. |  * ETag - Identifies the version of the content returned (see the operation). <br>  * Cache-Control - private, no-cache: revalidate before reuse. <br>  |
| **304** | Not modified: If-None-Match names the table&#39;s current version. |  * ETag - Identifies the version of the content returned (see the operation). <br>  * Cache-Control - private, no-cache: revalidate before reuse. <br>  |
| **400** | Problem validation-failed: an id in the path is not valid (code invalid-id), or the mesh has no element tables here (code unsupported-mesh: a moving boundary or Chombo mesh). |  -  |
| **401** | Problem not-authenticated: as for the mesh. |  * WWW-Authenticate - Bearer <br>  |
| **403** | Problem forbidden: as for the mesh. |  -  |
| **404** | Problem not-found or no-results: as for the mesh. |  -  |
| **406** | Problem about:blank: neither JSON nor the Arrow stream is acceptable. |  -  |
| **413** | Problem too-large: the JSON form would have more values than its limit (ask for application/vnd.apache.arrow.stream), or the table more rows than one response may carry. |  -  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **500** | Problem internal-error: unexpected server error. |  -  |
| **503** | Problem service-unavailable: simulation storage did not answer in time or is busy, or the server is reading too much data now. Retry after the Retry-After header&#39;s seconds. |  * Retry-After - Seconds to wait before retrying. <br>  |

## getMeshVolumeElementsWithHttpInfo

> ApiResponse<org.vcell.api.dto.data.MeshVolumeElements> getMeshVolumeElements getMeshVolumeElementsWithHttpInfo(simulationId, jobIndex, meshId, ifNoneMatch)

Get the volume element table of a mesh

Returns one row per volume element of a finite volume mesh, in element index order (the index field values use): its volume region (column region, int32). As an Arrow IPC stream (Accept: application/vnd.apache.arrow.stream; the schema metadata carries vcell.meshId, vcell.meshVersion and vcell.rowCount, which a reader must check) or as JSON, column-major, up to the JSON limit of values (413 above it). Moving boundary and Chombo meshes have no element tables (400 unsupported-mesh). Access, ETag and 304 as for the mesh; the ETag also depends on the representation.

### Example

```java
// Import classes:
import org.vcell.restclient.ApiClient;
import org.vcell.restclient.ApiException;
import org.vcell.restclient.ApiResponse;
import org.vcell.restclient.Configuration;
import org.vcell.restclient.auth.*;
import org.vcell.restclient.models.*;
import org.vcell.restclient.api.SimulationDataApi;

public class Example {
    public static void main(String[] args) {
        ApiClient defaultClient = Configuration.getDefaultApiClient();
        defaultClient.setBasePath("https://vcell.cam.uchc.edu");
        
        // Configure OAuth2 access token for authorization: openId
        OAuth openId = (OAuth) defaultClient.getAuthentication("openId");
        openId.setAccessToken("YOUR ACCESS TOKEN");

        SimulationDataApi apiInstance = new SimulationDataApi(defaultClient);
        String simulationId = "301234567"; // String | The simulation.
        String jobIndex = "0"; // String | The job's index, from 0: its parameter scan point.
        String meshId = "0"; // String | The mesh, as the dataset's info lists it (meshes[].meshId); opaque.
        String ifNoneMatch = "\"5be09c71d2a4f803\""; // String | The ETag of a copy the caller already has; 304 if the table has not changed since.
        try {
            ApiResponse<org.vcell.api.dto.data.MeshVolumeElements> response = apiInstance.getMeshVolumeElementsWithHttpInfo(simulationId, jobIndex, meshId, ifNoneMatch);
            System.out.println("Status code: " + response.getStatusCode());
            System.out.println("Response headers: " + response.getHeaders());
            System.out.println("Response body: " + response.getData());
        } catch (ApiException e) {
            System.err.println("Exception when calling SimulationDataApi#getMeshVolumeElements");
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
| **simulationId** | **String**| The simulation. | |
| **jobIndex** | **String**| The job&#39;s index, from 0: its parameter scan point. | |
| **meshId** | **String**| The mesh, as the dataset&#39;s info lists it (meshes[].meshId); opaque. | |
| **ifNoneMatch** | **String**| The ETag of a copy the caller already has; 304 if the table has not changed since. | [optional] |

### Return type

ApiResponse<[**org.vcell.api.dto.data.MeshVolumeElements**](org.vcell.api.dto.data.MeshVolumeElements.md)>


### Authorization

[openId](../README.md#openId)

### HTTP request headers

- **Content-Type**: Not defined
- **Accept**: application/json, application/vnd.apache.arrow.stream, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
| **200** | The volume element table. |  * ETag - Identifies the version of the content returned (see the operation). <br>  * Cache-Control - private, no-cache: revalidate before reuse. <br>  |
| **304** | Not modified: If-None-Match names the table&#39;s current version. |  * ETag - Identifies the version of the content returned (see the operation). <br>  * Cache-Control - private, no-cache: revalidate before reuse. <br>  |
| **400** | Problem validation-failed: an id in the path is not valid (code invalid-id), or the mesh has no element tables here (code unsupported-mesh: a moving boundary or Chombo mesh). |  -  |
| **401** | Problem not-authenticated: as for the mesh. |  * WWW-Authenticate - Bearer <br>  |
| **403** | Problem forbidden: as for the mesh. |  -  |
| **404** | Problem not-found or no-results: as for the mesh. |  -  |
| **406** | Problem about:blank: neither JSON nor the Arrow stream is acceptable. |  -  |
| **413** | Problem too-large: the JSON form would have more values than its limit (ask for application/vnd.apache.arrow.stream), or the table more rows than one response may carry. |  -  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **500** | Problem internal-error: unexpected server error. |  -  |
| **503** | Problem service-unavailable: simulation storage did not answer in time or is busy, or the server is reading too much data now. Retry after the Retry-After header&#39;s seconds. |  * Retry-After - Seconds to wait before retrying. <br>  |


## getParticles

> org.vcell.api.dto.data.Particles getParticles(simulationId, jobIndex, timeIndex, species, ifNoneMatch)

Get the particle positions at one saved time

Returns the positions of the particles at one saved time of a job&#39;s spatial stochastic results (Smoldyn; the dataset&#39;s info.outputs.particles is true), per species: species sorted by name, each one&#39;s positions [x, y, z] in micrometres in the order the results store them; or, with species, only that species (no species at all when it has no particles at that time). As an Arrow IPC stream (Accept: application/vnd.apache.arrow.stream; one row per particle in the same order, columns &#39;species&#39; (dictionary-encoded string), &#39;x&#39;, &#39;y&#39;, &#39;z&#39; (float64); the schema metadata carries vcell.timeIndex, vcell.time, vcell.species when asked for, and vcell.rowCount, which a reader must check) or as JSON, up to the JSON limit of values, 3 a particle (413 above it). Results without particle positions have none here (400). Readable by whoever can read the dataset&#39;s info. The ETag depends on that time&#39;s particle file, the species and the representation; send it back in If-None-Match to get 304 while they have not changed. Saving later times does not change it.

### Example

```java
// Import classes:
import org.vcell.restclient.ApiClient;
import org.vcell.restclient.ApiException;
import org.vcell.restclient.Configuration;
import org.vcell.restclient.auth.*;
import org.vcell.restclient.models.*;
import org.vcell.restclient.api.SimulationDataApi;

public class Example {
    public static void main(String[] args) {
        ApiClient defaultClient = Configuration.getDefaultApiClient();
        defaultClient.setBasePath("https://vcell.cam.uchc.edu");
        
        // Configure OAuth2 access token for authorization: openId
        OAuth openId = (OAuth) defaultClient.getAuthentication("openId");
        openId.setAccessToken("YOUR ACCESS TOKEN");

        SimulationDataApi apiInstance = new SimulationDataApi(defaultClient);
        String simulationId = "301234567"; // String | The simulation.
        String jobIndex = "0"; // String | The job's index, from 0: its parameter scan point.
        Integer timeIndex = 0; // Integer | The saved time: an index into the dataset's info.times, from 0.
        String species = "A(solution)"; // String | Only the particles of this species, as the results name it; omit it for every species.
        String ifNoneMatch = "\"51be0f9a2c7d4e18\""; // String | The ETag of a copy the caller already has; 304 if the particles have not changed since.
        try {
            org.vcell.api.dto.data.Particles result = apiInstance.getParticles(simulationId, jobIndex, timeIndex, species, ifNoneMatch);
            System.out.println(result);
        } catch (ApiException e) {
            System.err.println("Exception when calling SimulationDataApi#getParticles");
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
| **simulationId** | **String**| The simulation. | |
| **jobIndex** | **String**| The job&#39;s index, from 0: its parameter scan point. | |
| **timeIndex** | **Integer**| The saved time: an index into the dataset&#39;s info.times, from 0. | |
| **species** | **String**| Only the particles of this species, as the results name it; omit it for every species. | [optional] |
| **ifNoneMatch** | **String**| The ETag of a copy the caller already has; 304 if the particles have not changed since. | [optional] |

### Return type

[**org.vcell.api.dto.data.Particles**](org.vcell.api.dto.data.Particles.md)


### Authorization

[openId](../README.md#openId)

### HTTP request headers

- **Content-Type**: Not defined
- **Accept**: application/json, application/vnd.apache.arrow.stream, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
| **200** | The particles. |  * ETag - Identifies the version of the content returned (see the operation). <br>  * Cache-Control - private, no-cache: revalidate before reuse. <br>  |
| **304** | Not modified: If-None-Match names the particles&#39; current version. |  * ETag - Identifies the version of the content returned (see the operation). <br>  * Cache-Control - private, no-cache: revalidate before reuse. <br>  |
| **400** | Problem validation-failed: an id in the path is not valid (code invalid-id); timeIndex is missing (code required); timeIndex is not a whole number, species is empty, or a parameter is sent more than once (code invalid-value); timeIndex is not an index into the dataset&#39;s times (code out-of-range); the results are not spatial (code not-spatial); the results saved no particle positions (code no-particles). |  -  |
| **401** | Problem not-authenticated: a token was sent but is invalid or expired, or this server does not allow anonymous data reads and the caller is anonymous or its login has no linked VCell account. |  * WWW-Authenticate - Bearer <br>  |
| **403** | Problem forbidden: a token was sent for a login linked to more than one VCell account. |  -  |
| **404** | Problem not-found: no such simulation, not one the caller can read, or no such job index. Problem no-results: the simulation has no results for this job. |  -  |
| **406** | Problem about:blank: neither JSON nor the Arrow stream is acceptable. |  -  |
| **413** | Problem too-large: the JSON form would have more values than its limit (ask for application/vnd.apache.arrow.stream, or for one species), or the set more particles than one response may carry (export the results instead). |  -  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **500** | Problem internal-error: unexpected server error, such as a particle file that cannot be read. |  -  |
| **503** | Problem service-unavailable: simulation storage did not answer in time or is busy, or the server is reading too much data now. Retry after the Retry-After header&#39;s seconds. |  * Retry-After - Seconds to wait before retrying. <br>  |

## getParticlesWithHttpInfo

> ApiResponse<org.vcell.api.dto.data.Particles> getParticles getParticlesWithHttpInfo(simulationId, jobIndex, timeIndex, species, ifNoneMatch)

Get the particle positions at one saved time

Returns the positions of the particles at one saved time of a job&#39;s spatial stochastic results (Smoldyn; the dataset&#39;s info.outputs.particles is true), per species: species sorted by name, each one&#39;s positions [x, y, z] in micrometres in the order the results store them; or, with species, only that species (no species at all when it has no particles at that time). As an Arrow IPC stream (Accept: application/vnd.apache.arrow.stream; one row per particle in the same order, columns &#39;species&#39; (dictionary-encoded string), &#39;x&#39;, &#39;y&#39;, &#39;z&#39; (float64); the schema metadata carries vcell.timeIndex, vcell.time, vcell.species when asked for, and vcell.rowCount, which a reader must check) or as JSON, up to the JSON limit of values, 3 a particle (413 above it). Results without particle positions have none here (400). Readable by whoever can read the dataset&#39;s info. The ETag depends on that time&#39;s particle file, the species and the representation; send it back in If-None-Match to get 304 while they have not changed. Saving later times does not change it.

### Example

```java
// Import classes:
import org.vcell.restclient.ApiClient;
import org.vcell.restclient.ApiException;
import org.vcell.restclient.ApiResponse;
import org.vcell.restclient.Configuration;
import org.vcell.restclient.auth.*;
import org.vcell.restclient.models.*;
import org.vcell.restclient.api.SimulationDataApi;

public class Example {
    public static void main(String[] args) {
        ApiClient defaultClient = Configuration.getDefaultApiClient();
        defaultClient.setBasePath("https://vcell.cam.uchc.edu");
        
        // Configure OAuth2 access token for authorization: openId
        OAuth openId = (OAuth) defaultClient.getAuthentication("openId");
        openId.setAccessToken("YOUR ACCESS TOKEN");

        SimulationDataApi apiInstance = new SimulationDataApi(defaultClient);
        String simulationId = "301234567"; // String | The simulation.
        String jobIndex = "0"; // String | The job's index, from 0: its parameter scan point.
        Integer timeIndex = 0; // Integer | The saved time: an index into the dataset's info.times, from 0.
        String species = "A(solution)"; // String | Only the particles of this species, as the results name it; omit it for every species.
        String ifNoneMatch = "\"51be0f9a2c7d4e18\""; // String | The ETag of a copy the caller already has; 304 if the particles have not changed since.
        try {
            ApiResponse<org.vcell.api.dto.data.Particles> response = apiInstance.getParticlesWithHttpInfo(simulationId, jobIndex, timeIndex, species, ifNoneMatch);
            System.out.println("Status code: " + response.getStatusCode());
            System.out.println("Response headers: " + response.getHeaders());
            System.out.println("Response body: " + response.getData());
        } catch (ApiException e) {
            System.err.println("Exception when calling SimulationDataApi#getParticles");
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
| **simulationId** | **String**| The simulation. | |
| **jobIndex** | **String**| The job&#39;s index, from 0: its parameter scan point. | |
| **timeIndex** | **Integer**| The saved time: an index into the dataset&#39;s info.times, from 0. | |
| **species** | **String**| Only the particles of this species, as the results name it; omit it for every species. | [optional] |
| **ifNoneMatch** | **String**| The ETag of a copy the caller already has; 304 if the particles have not changed since. | [optional] |

### Return type

ApiResponse<[**org.vcell.api.dto.data.Particles**](org.vcell.api.dto.data.Particles.md)>


### Authorization

[openId](../README.md#openId)

### HTTP request headers

- **Content-Type**: Not defined
- **Accept**: application/json, application/vnd.apache.arrow.stream, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
| **200** | The particles. |  * ETag - Identifies the version of the content returned (see the operation). <br>  * Cache-Control - private, no-cache: revalidate before reuse. <br>  |
| **304** | Not modified: If-None-Match names the particles&#39; current version. |  * ETag - Identifies the version of the content returned (see the operation). <br>  * Cache-Control - private, no-cache: revalidate before reuse. <br>  |
| **400** | Problem validation-failed: an id in the path is not valid (code invalid-id); timeIndex is missing (code required); timeIndex is not a whole number, species is empty, or a parameter is sent more than once (code invalid-value); timeIndex is not an index into the dataset&#39;s times (code out-of-range); the results are not spatial (code not-spatial); the results saved no particle positions (code no-particles). |  -  |
| **401** | Problem not-authenticated: a token was sent but is invalid or expired, or this server does not allow anonymous data reads and the caller is anonymous or its login has no linked VCell account. |  * WWW-Authenticate - Bearer <br>  |
| **403** | Problem forbidden: a token was sent for a login linked to more than one VCell account. |  -  |
| **404** | Problem not-found: no such simulation, not one the caller can read, or no such job index. Problem no-results: the simulation has no results for this job. |  -  |
| **406** | Problem about:blank: neither JSON nor the Arrow stream is acceptable. |  -  |
| **413** | Problem too-large: the JSON form would have more values than its limit (ask for application/vnd.apache.arrow.stream, or for one species), or the set more particles than one response may carry (export the results instead). |  -  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **500** | Problem internal-error: unexpected server error, such as a particle file that cannot be read. |  -  |
| **503** | Problem service-unavailable: simulation storage did not answer in time or is busy, or the server is reading too much data now. Retry after the Retry-After header&#39;s seconds. |  * Retry-After - Seconds to wait before retrying. <br>  |

