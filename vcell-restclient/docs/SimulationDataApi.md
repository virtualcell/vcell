# SimulationDataApi

All URIs are relative to *https://vcell.cam.uchc.edu*

| Method | HTTP request | Description |
|------------- | ------------- | -------------|
| [**getChomboMeshFile**](SimulationDataApi.md#getChomboMeshFile) | **GET** /api/v2/data/simulations/{simulationId}/jobs/{jobIndex}/meshes/{meshId}/chombo-file | Get the mesh file of a job&#39;s Chombo results |
| [**getChomboMeshFileWithHttpInfo**](SimulationDataApi.md#getChomboMeshFileWithHttpInfo) | **GET** /api/v2/data/simulations/{simulationId}/jobs/{jobIndex}/meshes/{meshId}/chombo-file | Get the mesh file of a job&#39;s Chombo results |
| [**getDatasetInfo**](SimulationDataApi.md#getDatasetInfo) | **GET** /api/v2/data/simulations/{simulationId}/jobs/{jobIndex}/info | Get the metadata of one job&#39;s results |
| [**getDatasetInfoWithHttpInfo**](SimulationDataApi.md#getDatasetInfoWithHttpInfo) | **GET** /api/v2/data/simulations/{simulationId}/jobs/{jobIndex}/info | Get the metadata of one job&#39;s results |
| [**getFenicsBundleFile**](SimulationDataApi.md#getFenicsBundleFile) | **GET** /api/v2/data/simulations/{simulationId}/jobs/{jobIndex}/fenics-bundle/file | Get one file of a job&#39;s FEniCSx results bundle |
| [**getFenicsBundleFileWithHttpInfo**](SimulationDataApi.md#getFenicsBundleFileWithHttpInfo) | **GET** /api/v2/data/simulations/{simulationId}/jobs/{jobIndex}/fenics-bundle/file | Get one file of a job&#39;s FEniCSx results bundle |
| [**getFieldDataFieldValues**](SimulationDataApi.md#getFieldDataFieldValues) | **GET** /api/v2/data/field-data/{fieldDataId}/field-values | Get the values of one field data variable at one saved time |
| [**getFieldDataFieldValuesWithHttpInfo**](SimulationDataApi.md#getFieldDataFieldValuesWithHttpInfo) | **GET** /api/v2/data/field-data/{fieldDataId}/field-values | Get the values of one field data variable at one saved time |
| [**getFieldDataInfo**](SimulationDataApi.md#getFieldDataInfo) | **GET** /api/v2/data/field-data/{fieldDataId}/info | Get the metadata of one field data set |
| [**getFieldDataInfoWithHttpInfo**](SimulationDataApi.md#getFieldDataInfoWithHttpInfo) | **GET** /api/v2/data/field-data/{fieldDataId}/info | Get the metadata of one field data set |
| [**getFieldDataMesh**](SimulationDataApi.md#getFieldDataMesh) | **GET** /api/v2/data/field-data/{fieldDataId}/meshes/{meshId} | Get the structure of one mesh of a field data set |
| [**getFieldDataMeshWithHttpInfo**](SimulationDataApi.md#getFieldDataMeshWithHttpInfo) | **GET** /api/v2/data/field-data/{fieldDataId}/meshes/{meshId} | Get the structure of one mesh of a field data set |
| [**getFieldDataMeshMembraneElements**](SimulationDataApi.md#getFieldDataMeshMembraneElements) | **GET** /api/v2/data/field-data/{fieldDataId}/meshes/{meshId}/membrane-elements | Get the membrane element table of a field data mesh |
| [**getFieldDataMeshMembraneElementsWithHttpInfo**](SimulationDataApi.md#getFieldDataMeshMembraneElementsWithHttpInfo) | **GET** /api/v2/data/field-data/{fieldDataId}/meshes/{meshId}/membrane-elements | Get the membrane element table of a field data mesh |
| [**getFieldDataMeshVolumeElements**](SimulationDataApi.md#getFieldDataMeshVolumeElements) | **GET** /api/v2/data/field-data/{fieldDataId}/meshes/{meshId}/volume-elements | Get the volume element table of a field data mesh |
| [**getFieldDataMeshVolumeElementsWithHttpInfo**](SimulationDataApi.md#getFieldDataMeshVolumeElementsWithHttpInfo) | **GET** /api/v2/data/field-data/{fieldDataId}/meshes/{meshId}/volume-elements | Get the volume element table of a field data mesh |
| [**getFieldValues**](SimulationDataApi.md#getFieldValues) | **GET** /api/v2/data/simulations/{simulationId}/jobs/{jobIndex}/field-values | Get the values of one variable at one saved time |
| [**getFieldValuesWithHttpInfo**](SimulationDataApi.md#getFieldValuesWithHttpInfo) | **GET** /api/v2/data/simulations/{simulationId}/jobs/{jobIndex}/field-values | Get the values of one variable at one saved time |
| [**getLangevinSiteIds**](SimulationDataApi.md#getLangevinSiteIds) | **GET** /api/v2/data/simulations/{simulationId}/jobs/{jobIndex}/langevin-trajectory/site-ids | Get the names of a SpringSaLaD trajectory&#39;s sites |
| [**getLangevinSiteIdsWithHttpInfo**](SimulationDataApi.md#getLangevinSiteIdsWithHttpInfo) | **GET** /api/v2/data/simulations/{simulationId}/jobs/{jobIndex}/langevin-trajectory/site-ids | Get the names of a SpringSaLaD trajectory&#39;s sites |
| [**getLangevinTrajectory**](SimulationDataApi.md#getLangevinTrajectory) | **GET** /api/v2/data/simulations/{simulationId}/jobs/{jobIndex}/langevin-trajectory | Get a SpringSaLaD run&#39;s trajectory file |
| [**getLangevinTrajectoryWithHttpInfo**](SimulationDataApi.md#getLangevinTrajectoryWithHttpInfo) | **GET** /api/v2/data/simulations/{simulationId}/jobs/{jobIndex}/langevin-trajectory | Get a SpringSaLaD run&#39;s trajectory file |
| [**getMesh**](SimulationDataApi.md#getMesh) | **GET** /api/v2/data/simulations/{simulationId}/jobs/{jobIndex}/meshes/{meshId} | Get the structure of one mesh of a job&#39;s results |
| [**getMeshWithHttpInfo**](SimulationDataApi.md#getMeshWithHttpInfo) | **GET** /api/v2/data/simulations/{simulationId}/jobs/{jobIndex}/meshes/{meshId} | Get the structure of one mesh of a job&#39;s results |
| [**getMeshMembraneElements**](SimulationDataApi.md#getMeshMembraneElements) | **GET** /api/v2/data/simulations/{simulationId}/jobs/{jobIndex}/meshes/{meshId}/membrane-elements | Get the membrane element table of a mesh |
| [**getMeshMembraneElementsWithHttpInfo**](SimulationDataApi.md#getMeshMembraneElementsWithHttpInfo) | **GET** /api/v2/data/simulations/{simulationId}/jobs/{jobIndex}/meshes/{meshId}/membrane-elements | Get the membrane element table of a mesh |
| [**getMeshVolumeElements**](SimulationDataApi.md#getMeshVolumeElements) | **GET** /api/v2/data/simulations/{simulationId}/jobs/{jobIndex}/meshes/{meshId}/volume-elements | Get the volume element table of a mesh |
| [**getMeshVolumeElementsWithHttpInfo**](SimulationDataApi.md#getMeshVolumeElementsWithHttpInfo) | **GET** /api/v2/data/simulations/{simulationId}/jobs/{jobIndex}/meshes/{meshId}/volume-elements | Get the volume element table of a mesh |
| [**getNfsimSpecies**](SimulationDataApi.md#getNfsimSpecies) | **GET** /api/v2/data/simulations/{simulationId}/jobs/{jobIndex}/nfsim-species | Get an NFSim run&#39;s species at its end |
| [**getNfsimSpeciesWithHttpInfo**](SimulationDataApi.md#getNfsimSpeciesWithHttpInfo) | **GET** /api/v2/data/simulations/{simulationId}/jobs/{jobIndex}/nfsim-species | Get an NFSim run&#39;s species at its end |
| [**getNonSpatialTable**](SimulationDataApi.md#getNonSpatialTable) | **GET** /api/v2/data/simulations/{simulationId}/jobs/{jobIndex}/tables/{table} | Get a table of a job&#39;s non-spatial results |
| [**getNonSpatialTableWithHttpInfo**](SimulationDataApi.md#getNonSpatialTableWithHttpInfo) | **GET** /api/v2/data/simulations/{simulationId}/jobs/{jobIndex}/tables/{table} | Get a table of a job&#39;s non-spatial results |
| [**getParticles**](SimulationDataApi.md#getParticles) | **GET** /api/v2/data/simulations/{simulationId}/jobs/{jobIndex}/particles | Get the particle positions at one saved time |
| [**getParticlesWithHttpInfo**](SimulationDataApi.md#getParticlesWithHttpInfo) | **GET** /api/v2/data/simulations/{simulationId}/jobs/{jobIndex}/particles | Get the particle positions at one saved time |
| [**getPostProcessingImage**](SimulationDataApi.md#getPostProcessingImage) | **GET** /api/v2/data/simulations/{simulationId}/jobs/{jobIndex}/post-processing/images/{variable} | Get a post-processing image at one post-processing time |
| [**getPostProcessingImageWithHttpInfo**](SimulationDataApi.md#getPostProcessingImageWithHttpInfo) | **GET** /api/v2/data/simulations/{simulationId}/jobs/{jobIndex}/post-processing/images/{variable} | Get a post-processing image at one post-processing time |
| [**getPostProcessingInfo**](SimulationDataApi.md#getPostProcessingInfo) | **GET** /api/v2/data/simulations/{simulationId}/jobs/{jobIndex}/post-processing | Get a job&#39;s post-processing results: times, statistics, images |
| [**getPostProcessingInfoWithHttpInfo**](SimulationDataApi.md#getPostProcessingInfoWithHttpInfo) | **GET** /api/v2/data/simulations/{simulationId}/jobs/{jobIndex}/post-processing | Get a job&#39;s post-processing results: times, statistics, images |
| [**getVtuFieldValues**](SimulationDataApi.md#getVtuFieldValues) | **GET** /api/v2/data/simulations/{simulationId}/jobs/{jobIndex}/vtu/field-values | Get the values of one VTU variable at one saved time |
| [**getVtuFieldValuesWithHttpInfo**](SimulationDataApi.md#getVtuFieldValuesWithHttpInfo) | **GET** /api/v2/data/simulations/{simulationId}/jobs/{jobIndex}/vtu/field-values | Get the values of one VTU variable at one saved time |
| [**getVtuMeshes**](SimulationDataApi.md#getVtuMeshes) | **GET** /api/v2/data/simulations/{simulationId}/jobs/{jobIndex}/vtu/meshes | Get a job&#39;s VTU meshes at one saved time |
| [**getVtuMeshesWithHttpInfo**](SimulationDataApi.md#getVtuMeshesWithHttpInfo) | **GET** /api/v2/data/simulations/{simulationId}/jobs/{jobIndex}/vtu/meshes | Get a job&#39;s VTU meshes at one saved time |
| [**getVtuVariables**](SimulationDataApi.md#getVtuVariables) | **GET** /api/v2/data/simulations/{simulationId}/jobs/{jobIndex}/vtu/variables | Get the variables of a job&#39;s VTU meshes |
| [**getVtuVariablesWithHttpInfo**](SimulationDataApi.md#getVtuVariablesWithHttpInfo) | **GET** /api/v2/data/simulations/{simulationId}/jobs/{jobIndex}/vtu/variables | Get the variables of a job&#39;s VTU meshes |
| [**queryFenicsBundleFiles**](SimulationDataApi.md#queryFenicsBundleFiles) | **POST** /api/v2/data/simulations/{simulationId}/jobs/{jobIndex}/fenics-bundle/files/query | Get several files of a job&#39;s FEniCSx results bundle |
| [**queryFenicsBundleFilesWithHttpInfo**](SimulationDataApi.md#queryFenicsBundleFilesWithHttpInfo) | **POST** /api/v2/data/simulations/{simulationId}/jobs/{jobIndex}/fenics-bundle/files/query | Get several files of a job&#39;s FEniCSx results bundle |
| [**queryFenicsBundleLocatedSamples**](SimulationDataApi.md#queryFenicsBundleLocatedSamples) | **POST** /api/v2/data/simulations/{simulationId}/jobs/{jobIndex}/fenics-bundle/located-samples/query | Locate points in a job&#39;s moving FEniCSx mesh row by row |
| [**queryFenicsBundleLocatedSamplesWithHttpInfo**](SimulationDataApi.md#queryFenicsBundleLocatedSamplesWithHttpInfo) | **POST** /api/v2/data/simulations/{simulationId}/jobs/{jobIndex}/fenics-bundle/located-samples/query | Locate points in a job&#39;s moving FEniCSx mesh row by row |
| [**queryFenicsBundleSamples**](SimulationDataApi.md#queryFenicsBundleSamples) | **POST** /api/v2/data/simulations/{simulationId}/jobs/{jobIndex}/fenics-bundle/samples/query | Get some values of some arrays of a job&#39;s FEniCSx results bundle |
| [**queryFenicsBundleSamplesWithHttpInfo**](SimulationDataApi.md#queryFenicsBundleSamplesWithHttpInfo) | **POST** /api/v2/data/simulations/{simulationId}/jobs/{jobIndex}/fenics-bundle/samples/query | Get some values of some arrays of a job&#39;s FEniCSx results bundle |
| [**queryFieldDataFieldValues**](SimulationDataApi.md#queryFieldDataFieldValues) | **POST** /api/v2/data/field-data/{fieldDataId}/field-values/query | Get the values of one field data variable at one saved time, with functions of the caller&#39;s own |
| [**queryFieldDataFieldValuesWithHttpInfo**](SimulationDataApi.md#queryFieldDataFieldValuesWithHttpInfo) | **POST** /api/v2/data/field-data/{fieldDataId}/field-values/query | Get the values of one field data variable at one saved time, with functions of the caller&#39;s own |
| [**queryFieldDataLineScan**](SimulationDataApi.md#queryFieldDataLineScan) | **POST** /api/v2/data/field-data/{fieldDataId}/line-scan/query | Get the values of field data along a sampled curve at one saved time |
| [**queryFieldDataLineScanWithHttpInfo**](SimulationDataApi.md#queryFieldDataLineScanWithHttpInfo) | **POST** /api/v2/data/field-data/{fieldDataId}/line-scan/query | Get the values of field data along a sampled curve at one saved time |
| [**queryFieldDataRegionStatistics**](SimulationDataApi.md#queryFieldDataRegionStatistics) | **POST** /api/v2/data/field-data/{fieldDataId}/region-statistics/query | Get statistics of field data element regions over saved times |
| [**queryFieldDataRegionStatisticsWithHttpInfo**](SimulationDataApi.md#queryFieldDataRegionStatisticsWithHttpInfo) | **POST** /api/v2/data/field-data/{fieldDataId}/region-statistics/query | Get statistics of field data element regions over saved times |
| [**queryFieldDataTimeSeries**](SimulationDataApi.md#queryFieldDataTimeSeries) | **POST** /api/v2/data/field-data/{fieldDataId}/time-series/query | Get the values of field data at element indexes over saved times |
| [**queryFieldDataTimeSeriesWithHttpInfo**](SimulationDataApi.md#queryFieldDataTimeSeriesWithHttpInfo) | **POST** /api/v2/data/field-data/{fieldDataId}/time-series/query | Get the values of field data at element indexes over saved times |
| [**queryFieldValues**](SimulationDataApi.md#queryFieldValues) | **POST** /api/v2/data/simulations/{simulationId}/jobs/{jobIndex}/field-values/query | Get the values of one variable at one saved time, with functions of the caller&#39;s own |
| [**queryFieldValuesWithHttpInfo**](SimulationDataApi.md#queryFieldValuesWithHttpInfo) | **POST** /api/v2/data/simulations/{simulationId}/jobs/{jobIndex}/field-values/query | Get the values of one variable at one saved time, with functions of the caller&#39;s own |
| [**queryLineScan**](SimulationDataApi.md#queryLineScan) | **POST** /api/v2/data/simulations/{simulationId}/jobs/{jobIndex}/line-scan/query | Get the values along a sampled curve at one saved time |
| [**queryLineScanWithHttpInfo**](SimulationDataApi.md#queryLineScanWithHttpInfo) | **POST** /api/v2/data/simulations/{simulationId}/jobs/{jobIndex}/line-scan/query | Get the values along a sampled curve at one saved time |
| [**queryPostProcessingTimeSeries**](SimulationDataApi.md#queryPostProcessingTimeSeries) | **POST** /api/v2/data/simulations/{simulationId}/jobs/{jobIndex}/post-processing/time-series/query | Get post-processing image values at pixels over post-processing times |
| [**queryPostProcessingTimeSeriesWithHttpInfo**](SimulationDataApi.md#queryPostProcessingTimeSeriesWithHttpInfo) | **POST** /api/v2/data/simulations/{simulationId}/jobs/{jobIndex}/post-processing/time-series/query | Get post-processing image values at pixels over post-processing times |
| [**queryRegionStatistics**](SimulationDataApi.md#queryRegionStatistics) | **POST** /api/v2/data/simulations/{simulationId}/jobs/{jobIndex}/region-statistics/query | Get statistics of element regions over saved times |
| [**queryRegionStatisticsWithHttpInfo**](SimulationDataApi.md#queryRegionStatisticsWithHttpInfo) | **POST** /api/v2/data/simulations/{simulationId}/jobs/{jobIndex}/region-statistics/query | Get statistics of element regions over saved times |
| [**queryTimeSeries**](SimulationDataApi.md#queryTimeSeries) | **POST** /api/v2/data/simulations/{simulationId}/jobs/{jobIndex}/time-series/query | Get the values at element indexes over saved times |
| [**queryTimeSeriesWithHttpInfo**](SimulationDataApi.md#queryTimeSeriesWithHttpInfo) | **POST** /api/v2/data/simulations/{simulationId}/jobs/{jobIndex}/time-series/query | Get the values at element indexes over saved times |



## getChomboMeshFile

> File getChomboMeshFile(simulationId, jobIndex, meshId, ifNoneMatch)

Get the mesh file of a job&#39;s Chombo results

**Transitional (RPC-shaped).** Temporary port of RPC D5 &#x60;getMesh&#x60; (Chombo meshes) for the 2027-01-05 RPC-free desktop cutover; not the final shape of this API. Do not copy this shape or add capabilities to it; see the style guide §0, \&quot;Transitional RPC-shaped operations\&quot;.  Returns the Chombo results&#39; mesh file (.mesh.hdf5) unchanged, as application/x-hdf5, for the desktop to read with VCell&#39;s own Chombo mesh reader (docs/api-v2-3d-viewer-data-design.md VD-4): the Chombo mesh getMesh does not serve. The format is the retired Chombo solver&#39;s. Files over the server&#39;s size limit are 413. Readable by whoever can read the dataset&#39;s info. The ETag depends on the file&#39;s size and modification time; send it back in If-None-Match to get 304 while it has not changed.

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
        String ifNoneMatch = "\"9a1c44e0b7d2f315\""; // String | The ETag of a copy the caller already has; 304 if the file has not changed since.
        try {
            File result = apiInstance.getChomboMeshFile(simulationId, jobIndex, meshId, ifNoneMatch);
            System.out.println(result);
        } catch (ApiException e) {
            System.err.println("Exception when calling SimulationDataApi#getChomboMeshFile");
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
| **ifNoneMatch** | **String**| The ETag of a copy the caller already has; 304 if the file has not changed since. | [optional] |

### Return type

[**File**](File.md)


### Authorization

[openId](../README.md#openId)

### HTTP request headers

- **Content-Type**: Not defined
- **Accept**: application/x-hdf5, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
| **200** | The mesh file&#39;s bytes. |  * ETag - Identifies the version of the content returned (see the operation). <br>  * Cache-Control - private, no-cache: revalidate before reuse. <br>  |
| **304** | Not modified: If-None-Match names the file&#39;s current version. |  * ETag - Identifies the version of the content returned (see the operation). <br>  * Cache-Control - private, no-cache: revalidate before reuse. <br>  |
| **400** | Problem validation-failed: the simulation id is not a number, or the job index not a non-negative whole number (errors[] code invalid-id); the results are not Chombo results (code unsupported-format). |  -  |
| **401** | Problem not-authenticated: a token was sent but is invalid or expired, or this server does not allow anonymous data reads and the caller is anonymous or its login has no linked VCell account. |  * WWW-Authenticate - Bearer <br>  |
| **403** | Problem forbidden: a token was sent for a login linked to more than one VCell account. |  -  |
| **404** | Problem not-found: no such simulation, not one the caller can read, no such job index, no such mesh, or no mesh file. Problem no-results: the simulation has no results for this job yet (it has not run, or has written nothing readable yet). While a run of the simulation is active this can turn into results: ask again later; it does not mean the run failed. |  -  |
| **413** | Problem too-large: the file is larger than one response may carry. Also when a caller who is not signed in (no token, or a login with no linked VCell account) asks for more than this server reads for such callers at once: sign in. |  -  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **429** | Problem too-many-requests: an anonymous caller (no token, or a login with no linked VCell account) is over its share of this server, per client address: a burst of requests, a rate a second or an hour, or a number of requests at once. The limits are this server&#39;s settings (per server instance; heavier requests cost more). The member &#39;reason&#39; says which: rate, hourly or concurrency. Wait Retry-After seconds and retry, or sign in, which removes these limits. |  * Retry-After - Seconds to wait before retrying. <br>  |
| **500** | Problem internal-error: unexpected server error. |  -  |
| **503** | Problem service-unavailable: simulation storage did not answer in time or is busy, or the server is reading too much data now. Retry after the Retry-After header&#39;s seconds. Also when this server&#39;s capacity for anonymous callers is full (sign in, or retry after Retry-After seconds). |  * Retry-After - Seconds to wait before retrying. <br>  |

## getChomboMeshFileWithHttpInfo

> ApiResponse<File> getChomboMeshFile getChomboMeshFileWithHttpInfo(simulationId, jobIndex, meshId, ifNoneMatch)

Get the mesh file of a job&#39;s Chombo results

**Transitional (RPC-shaped).** Temporary port of RPC D5 &#x60;getMesh&#x60; (Chombo meshes) for the 2027-01-05 RPC-free desktop cutover; not the final shape of this API. Do not copy this shape or add capabilities to it; see the style guide §0, \&quot;Transitional RPC-shaped operations\&quot;.  Returns the Chombo results&#39; mesh file (.mesh.hdf5) unchanged, as application/x-hdf5, for the desktop to read with VCell&#39;s own Chombo mesh reader (docs/api-v2-3d-viewer-data-design.md VD-4): the Chombo mesh getMesh does not serve. The format is the retired Chombo solver&#39;s. Files over the server&#39;s size limit are 413. Readable by whoever can read the dataset&#39;s info. The ETag depends on the file&#39;s size and modification time; send it back in If-None-Match to get 304 while it has not changed.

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
        String ifNoneMatch = "\"9a1c44e0b7d2f315\""; // String | The ETag of a copy the caller already has; 304 if the file has not changed since.
        try {
            ApiResponse<File> response = apiInstance.getChomboMeshFileWithHttpInfo(simulationId, jobIndex, meshId, ifNoneMatch);
            System.out.println("Status code: " + response.getStatusCode());
            System.out.println("Response headers: " + response.getHeaders());
            System.out.println("Response body: " + response.getData());
        } catch (ApiException e) {
            System.err.println("Exception when calling SimulationDataApi#getChomboMeshFile");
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
| **ifNoneMatch** | **String**| The ETag of a copy the caller already has; 304 if the file has not changed since. | [optional] |

### Return type

ApiResponse<[**File**](File.md)>


### Authorization

[openId](../README.md#openId)

### HTTP request headers

- **Content-Type**: Not defined
- **Accept**: application/x-hdf5, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
| **200** | The mesh file&#39;s bytes. |  * ETag - Identifies the version of the content returned (see the operation). <br>  * Cache-Control - private, no-cache: revalidate before reuse. <br>  |
| **304** | Not modified: If-None-Match names the file&#39;s current version. |  * ETag - Identifies the version of the content returned (see the operation). <br>  * Cache-Control - private, no-cache: revalidate before reuse. <br>  |
| **400** | Problem validation-failed: the simulation id is not a number, or the job index not a non-negative whole number (errors[] code invalid-id); the results are not Chombo results (code unsupported-format). |  -  |
| **401** | Problem not-authenticated: a token was sent but is invalid or expired, or this server does not allow anonymous data reads and the caller is anonymous or its login has no linked VCell account. |  * WWW-Authenticate - Bearer <br>  |
| **403** | Problem forbidden: a token was sent for a login linked to more than one VCell account. |  -  |
| **404** | Problem not-found: no such simulation, not one the caller can read, no such job index, no such mesh, or no mesh file. Problem no-results: the simulation has no results for this job yet (it has not run, or has written nothing readable yet). While a run of the simulation is active this can turn into results: ask again later; it does not mean the run failed. |  -  |
| **413** | Problem too-large: the file is larger than one response may carry. Also when a caller who is not signed in (no token, or a login with no linked VCell account) asks for more than this server reads for such callers at once: sign in. |  -  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **429** | Problem too-many-requests: an anonymous caller (no token, or a login with no linked VCell account) is over its share of this server, per client address: a burst of requests, a rate a second or an hour, or a number of requests at once. The limits are this server&#39;s settings (per server instance; heavier requests cost more). The member &#39;reason&#39; says which: rate, hourly or concurrency. Wait Retry-After seconds and retry, or sign in, which removes these limits. |  * Retry-After - Seconds to wait before retrying. <br>  |
| **500** | Problem internal-error: unexpected server error. |  -  |
| **503** | Problem service-unavailable: simulation storage did not answer in time or is busy, or the server is reading too much data now. Retry after the Retry-After header&#39;s seconds. Also when this server&#39;s capacity for anonymous callers is full (sign in, or retry after Retry-After seconds). |  * Retry-After - Seconds to wait before retrying. <br>  |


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
| **404** | Problem not-found: no such simulation, not one the caller can read, or no such job index. Problem no-results: the simulation has no results for this job yet (it has not run, or has written nothing readable yet). While a run of the simulation is active this can turn into results: ask again later; it does not mean the run failed. |  -  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **429** | Problem too-many-requests: an anonymous caller (no token, or a login with no linked VCell account) is over its share of this server, per client address: a burst of requests, a rate a second or an hour, or a number of requests at once. The limits are this server&#39;s settings (per server instance; heavier requests cost more). The member &#39;reason&#39; says which: rate, hourly or concurrency. Wait Retry-After seconds and retry, or sign in, which removes these limits. |  * Retry-After - Seconds to wait before retrying. <br>  |
| **500** | Problem internal-error: unexpected server error. |  -  |
| **503** | Problem service-unavailable: simulation storage did not answer in time, or is busy. Retry after the Retry-After header&#39;s seconds. Also when this server&#39;s capacity for anonymous callers is full (sign in, or retry after Retry-After seconds). |  * Retry-After - Seconds to wait before retrying. <br>  |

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
| **404** | Problem not-found: no such simulation, not one the caller can read, or no such job index. Problem no-results: the simulation has no results for this job yet (it has not run, or has written nothing readable yet). While a run of the simulation is active this can turn into results: ask again later; it does not mean the run failed. |  -  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **429** | Problem too-many-requests: an anonymous caller (no token, or a login with no linked VCell account) is over its share of this server, per client address: a burst of requests, a rate a second or an hour, or a number of requests at once. The limits are this server&#39;s settings (per server instance; heavier requests cost more). The member &#39;reason&#39; says which: rate, hourly or concurrency. Wait Retry-After seconds and retry, or sign in, which removes these limits. |  * Retry-After - Seconds to wait before retrying. <br>  |
| **500** | Problem internal-error: unexpected server error. |  -  |
| **503** | Problem service-unavailable: simulation storage did not answer in time, or is busy. Retry after the Retry-After header&#39;s seconds. Also when this server&#39;s capacity for anonymous callers is full (sign in, or retry after Retry-After seconds). |  * Retry-After - Seconds to wait before retrying. <br>  |


## getFenicsBundleFile

> File getFenicsBundleFile(simulationId, jobIndex, path, ifNoneMatch)

Get one file of a job&#39;s FEniCSx results bundle

**Transitional (RPC-shaped).** Temporary port of RPC D9 &#x60;getFenicsBundleFile&#x60; for the 2027-01-05 RPC-free desktop cutover; not the final shape of this API. Do not copy this shape or add capabilities to it; see the style guide §0, \&quot;Transitional RPC-shaped operations\&quot;.  Returns one file of a job&#39;s FEniCSx results bundle, by its path relative to the bundle, its bytes unchanged: a .vtu mesh as application/xml, the bundle&#39;s .zattrs, .zarray and .zgroup metadata as application/json, anything else (zlib-compressed array chunks) as application/octet-stream. A file the bundle does not have (yet) is 404 not-found: normal for a chunk a running solver has not written. Files over the server&#39;s size limit are 413. Readable by whoever can read the dataset&#39;s info. The ETag depends on the file&#39;s size and modification time: a written chunk never changes, while the bundle&#39;s manifest changes as a run writes. Desktop transport: the bundle&#39;s layout is the FEniCSx solver&#39;s, not a stable public contract; it may change with the solver.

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
        String path = "cyto/u/3.0"; // String | The file's path relative to the bundle, such as cyto/u/3.0 or .zattrs.
        String ifNoneMatch = "\"51be0f9a2c7d4e18\""; // String | The ETag of a copy the caller already has; 304 if the file has not changed since.
        try {
            File result = apiInstance.getFenicsBundleFile(simulationId, jobIndex, path, ifNoneMatch);
            System.out.println(result);
        } catch (ApiException e) {
            System.err.println("Exception when calling SimulationDataApi#getFenicsBundleFile");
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
| **path** | **String**| The file&#39;s path relative to the bundle, such as cyto/u/3.0 or .zattrs. | |
| **ifNoneMatch** | **String**| The ETag of a copy the caller already has; 304 if the file has not changed since. | [optional] |

### Return type

[**File**](File.md)


### Authorization

[openId](../README.md#openId)

### HTTP request headers

- **Content-Type**: Not defined
- **Accept**: application/octet-stream, application/xml, application/json, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
| **200** | The file&#39;s bytes. |  * ETag - Identifies the version of the content returned (see the operation). <br>  * Cache-Control - private, no-cache: revalidate before reuse. <br>  |
| **304** | Not modified: If-None-Match names the file&#39;s current version. |  * ETag - Identifies the version of the content returned (see the operation). <br>  * Cache-Control - private, no-cache: revalidate before reuse. <br>  |
| **400** | Problem validation-failed: an id in the path is not valid (code invalid-id); path is missing (code required); path is sent more than once, is not a plain path relative to the bundle, escapes it or is not a regular file of it (code invalid-value); the results are not FEniCSx results (code unsupported-format). |  -  |
| **401** | Problem not-authenticated: a token was sent but is invalid or expired, or this server does not allow anonymous data reads and the caller is anonymous or its login has no linked VCell account. |  * WWW-Authenticate - Bearer <br>  |
| **403** | Problem forbidden: a token was sent for a login linked to more than one VCell account. |  -  |
| **404** | Problem not-found: no such simulation, not one the caller can read, or no such job index. Problem no-results: the simulation has no results for this job yet (it has not run, or has written nothing readable yet). While a run of the simulation is active this can turn into results: ask again later; it does not mean the run failed. Problem not-found also when the bundle has no such file (yet). |  -  |
| **413** | Problem too-large: the file is larger than one response may carry. Also when a caller who is not signed in (no token, or a login with no linked VCell account) asks for more than this server reads for such callers at once: sign in. |  -  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **429** | Problem too-many-requests: an anonymous caller (no token, or a login with no linked VCell account) is over its share of this server, per client address: a burst of requests, a rate a second or an hour, or a number of requests at once. The limits are this server&#39;s settings (per server instance; heavier requests cost more). The member &#39;reason&#39; says which: rate, hourly or concurrency. Wait Retry-After seconds and retry, or sign in, which removes these limits. |  * Retry-After - Seconds to wait before retrying. <br>  |
| **500** | Problem internal-error: unexpected server error, such as a file that cannot be read. |  -  |
| **503** | Problem service-unavailable: simulation storage did not answer in time or is busy, or the server is reading too much data now. Retry after the Retry-After header&#39;s seconds. Also when this server&#39;s capacity for anonymous callers is full (sign in, or retry after Retry-After seconds). |  * Retry-After - Seconds to wait before retrying. <br>  |

## getFenicsBundleFileWithHttpInfo

> ApiResponse<File> getFenicsBundleFile getFenicsBundleFileWithHttpInfo(simulationId, jobIndex, path, ifNoneMatch)

Get one file of a job&#39;s FEniCSx results bundle

**Transitional (RPC-shaped).** Temporary port of RPC D9 &#x60;getFenicsBundleFile&#x60; for the 2027-01-05 RPC-free desktop cutover; not the final shape of this API. Do not copy this shape or add capabilities to it; see the style guide §0, \&quot;Transitional RPC-shaped operations\&quot;.  Returns one file of a job&#39;s FEniCSx results bundle, by its path relative to the bundle, its bytes unchanged: a .vtu mesh as application/xml, the bundle&#39;s .zattrs, .zarray and .zgroup metadata as application/json, anything else (zlib-compressed array chunks) as application/octet-stream. A file the bundle does not have (yet) is 404 not-found: normal for a chunk a running solver has not written. Files over the server&#39;s size limit are 413. Readable by whoever can read the dataset&#39;s info. The ETag depends on the file&#39;s size and modification time: a written chunk never changes, while the bundle&#39;s manifest changes as a run writes. Desktop transport: the bundle&#39;s layout is the FEniCSx solver&#39;s, not a stable public contract; it may change with the solver.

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
        String path = "cyto/u/3.0"; // String | The file's path relative to the bundle, such as cyto/u/3.0 or .zattrs.
        String ifNoneMatch = "\"51be0f9a2c7d4e18\""; // String | The ETag of a copy the caller already has; 304 if the file has not changed since.
        try {
            ApiResponse<File> response = apiInstance.getFenicsBundleFileWithHttpInfo(simulationId, jobIndex, path, ifNoneMatch);
            System.out.println("Status code: " + response.getStatusCode());
            System.out.println("Response headers: " + response.getHeaders());
            System.out.println("Response body: " + response.getData());
        } catch (ApiException e) {
            System.err.println("Exception when calling SimulationDataApi#getFenicsBundleFile");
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
| **path** | **String**| The file&#39;s path relative to the bundle, such as cyto/u/3.0 or .zattrs. | |
| **ifNoneMatch** | **String**| The ETag of a copy the caller already has; 304 if the file has not changed since. | [optional] |

### Return type

ApiResponse<[**File**](File.md)>


### Authorization

[openId](../README.md#openId)

### HTTP request headers

- **Content-Type**: Not defined
- **Accept**: application/octet-stream, application/xml, application/json, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
| **200** | The file&#39;s bytes. |  * ETag - Identifies the version of the content returned (see the operation). <br>  * Cache-Control - private, no-cache: revalidate before reuse. <br>  |
| **304** | Not modified: If-None-Match names the file&#39;s current version. |  * ETag - Identifies the version of the content returned (see the operation). <br>  * Cache-Control - private, no-cache: revalidate before reuse. <br>  |
| **400** | Problem validation-failed: an id in the path is not valid (code invalid-id); path is missing (code required); path is sent more than once, is not a plain path relative to the bundle, escapes it or is not a regular file of it (code invalid-value); the results are not FEniCSx results (code unsupported-format). |  -  |
| **401** | Problem not-authenticated: a token was sent but is invalid or expired, or this server does not allow anonymous data reads and the caller is anonymous or its login has no linked VCell account. |  * WWW-Authenticate - Bearer <br>  |
| **403** | Problem forbidden: a token was sent for a login linked to more than one VCell account. |  -  |
| **404** | Problem not-found: no such simulation, not one the caller can read, or no such job index. Problem no-results: the simulation has no results for this job yet (it has not run, or has written nothing readable yet). While a run of the simulation is active this can turn into results: ask again later; it does not mean the run failed. Problem not-found also when the bundle has no such file (yet). |  -  |
| **413** | Problem too-large: the file is larger than one response may carry. Also when a caller who is not signed in (no token, or a login with no linked VCell account) asks for more than this server reads for such callers at once: sign in. |  -  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **429** | Problem too-many-requests: an anonymous caller (no token, or a login with no linked VCell account) is over its share of this server, per client address: a burst of requests, a rate a second or an hour, or a number of requests at once. The limits are this server&#39;s settings (per server instance; heavier requests cost more). The member &#39;reason&#39; says which: rate, hourly or concurrency. Wait Retry-After seconds and retry, or sign in, which removes these limits. |  * Retry-After - Seconds to wait before retrying. <br>  |
| **500** | Problem internal-error: unexpected server error, such as a file that cannot be read. |  -  |
| **503** | Problem service-unavailable: simulation storage did not answer in time or is busy, or the server is reading too much data now. Retry after the Retry-After header&#39;s seconds. Also when this server&#39;s capacity for anonymous callers is full (sign in, or retry after Retry-After seconds). |  * Retry-After - Seconds to wait before retrying. <br>  |


## getFieldDataFieldValues

> org.vcell.api.dto.data.FieldValues getFieldDataFieldValues(fieldDataId, timeIndex, variable, subdomain, ifNoneMatch)

Get the values of one field data variable at one saved time

Returns the values of one variable of a field data set at one saved time, as getFieldValues returns a job&#39;s: one value per element of the variable&#39;s kind, in element index order, or, with subdomain, only that compartment&#39;s or membrane&#39;s elements. A value is missing (null in JSON, a cleared validity bit in Arrow) outside the variable&#39;s domain and where no value was stored. As an Arrow IPC stream (one float64 column &#39;value&#39;; the schema metadata carries vcell.variable, vcell.kind, vcell.domain, vcell.timeIndex, vcell.time, vcell.meshId, vcell.subdomain, vcell.valuesVersion and vcell.rowCount, which a reader must check) or as JSON, up to the JSON limit of values (413 above it). The variable may be a function stored with the field data, evaluated as getFieldValues evaluates a stored function; queryFieldDataFieldValues takes functions of the caller&#39;s own. Readable by the field data&#39;s owner and administrators only; anyone else, anonymous callers included, gets 404 (not-found), as for field data that does not exist. The ETag is the valuesVersion, which also depends on the subdomain and the representation; send it back in If-None-Match to get 304 while the values have not changed. Format: with no Accept header, or JSON and the Arrow stream at equal quality, the answer is JSON. A client that reads Arrow should send Accept: application/vnd.apache.arrow.stream alone (or rank JSON lower, for example application/json;q&#x3D;0.5).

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
        String fieldDataId = "301234568"; // String | The field data set.
        Integer timeIndex = 0; // Integer | The saved time: an index into the field data's info.times, from 0.
        String variable = "channel0"; // String | The variable, as the field data's info lists it (variables[].name).
        String subdomain = "cyt"; // String | Only the elements of this compartment (a volume variable) or membrane (a membrane variable), as the mesh names them; omit it for the whole mesh.
        String ifNoneMatch = "\"51be0f9a2c7d4e18\""; // String | The ETag of a copy the caller already has; 304 if the values have not changed since.
        try {
            org.vcell.api.dto.data.FieldValues result = apiInstance.getFieldDataFieldValues(fieldDataId, timeIndex, variable, subdomain, ifNoneMatch);
            System.out.println(result);
        } catch (ApiException e) {
            System.err.println("Exception when calling SimulationDataApi#getFieldDataFieldValues");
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
| **fieldDataId** | **String**| The field data set. | |
| **timeIndex** | **Integer**| The saved time: an index into the field data&#39;s info.times, from 0. | |
| **variable** | **String**| The variable, as the field data&#39;s info lists it (variables[].name). | |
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
| **400** | Problem validation-failed: the field data id is not a number (code invalid-id); variable or timeIndex is missing (code required); timeIndex is not a whole number, subdomain is empty, or a parameter is sent more than once (code invalid-value); timeIndex is not an index into the field data&#39;s times (code out-of-range); the field data has no such variable or stored function, or no such subdomain (code unknown-name); the subdomain is a membrane for a volume variable or a compartment for a membrane variable (code wrong-domain); a post-processing or contour variable (code unsupported-variable). |  -  |
| **401** | Problem not-authenticated: as for the field data&#39;s info. |  * WWW-Authenticate - Bearer <br>  |
| **403** | Problem forbidden: as for the field data&#39;s info. |  -  |
| **404** | Problem not-found: no such field data, or not field data the caller can read. Problem no-results: the field data&#39;s files are missing. |  -  |
| **406** | Problem about:blank: neither JSON nor the Arrow stream is acceptable. |  -  |
| **413** | Problem too-large: the JSON form would have more values than its limit (ask for application/vnd.apache.arrow.stream, or for one subdomain), or the field more values than one response may carry. |  -  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **429** | Problem too-many-requests: an anonymous caller (no token, or a login with no linked VCell account) is over its share of this server, per client address: a burst of requests, a rate a second or an hour, or a number of requests at once. The limits are this server&#39;s settings (per server instance; heavier requests cost more). The member &#39;reason&#39; says which: rate, hourly or concurrency. Wait Retry-After seconds and retry, or sign in, which removes these limits. |  * Retry-After - Seconds to wait before retrying. <br>  |
| **500** | Problem internal-error: unexpected server error, such as stored values that cannot be read or a stored function that cannot be evaluated. |  -  |
| **503** | Problem service-unavailable: simulation storage did not answer in time or is busy, or the server is reading too much data now. Retry after the Retry-After header&#39;s seconds. Also when this server&#39;s capacity for anonymous callers is full (sign in, or retry after Retry-After seconds). |  * Retry-After - Seconds to wait before retrying. <br>  |

## getFieldDataFieldValuesWithHttpInfo

> ApiResponse<org.vcell.api.dto.data.FieldValues> getFieldDataFieldValues getFieldDataFieldValuesWithHttpInfo(fieldDataId, timeIndex, variable, subdomain, ifNoneMatch)

Get the values of one field data variable at one saved time

Returns the values of one variable of a field data set at one saved time, as getFieldValues returns a job&#39;s: one value per element of the variable&#39;s kind, in element index order, or, with subdomain, only that compartment&#39;s or membrane&#39;s elements. A value is missing (null in JSON, a cleared validity bit in Arrow) outside the variable&#39;s domain and where no value was stored. As an Arrow IPC stream (one float64 column &#39;value&#39;; the schema metadata carries vcell.variable, vcell.kind, vcell.domain, vcell.timeIndex, vcell.time, vcell.meshId, vcell.subdomain, vcell.valuesVersion and vcell.rowCount, which a reader must check) or as JSON, up to the JSON limit of values (413 above it). The variable may be a function stored with the field data, evaluated as getFieldValues evaluates a stored function; queryFieldDataFieldValues takes functions of the caller&#39;s own. Readable by the field data&#39;s owner and administrators only; anyone else, anonymous callers included, gets 404 (not-found), as for field data that does not exist. The ETag is the valuesVersion, which also depends on the subdomain and the representation; send it back in If-None-Match to get 304 while the values have not changed. Format: with no Accept header, or JSON and the Arrow stream at equal quality, the answer is JSON. A client that reads Arrow should send Accept: application/vnd.apache.arrow.stream alone (or rank JSON lower, for example application/json;q&#x3D;0.5).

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
        String fieldDataId = "301234568"; // String | The field data set.
        Integer timeIndex = 0; // Integer | The saved time: an index into the field data's info.times, from 0.
        String variable = "channel0"; // String | The variable, as the field data's info lists it (variables[].name).
        String subdomain = "cyt"; // String | Only the elements of this compartment (a volume variable) or membrane (a membrane variable), as the mesh names them; omit it for the whole mesh.
        String ifNoneMatch = "\"51be0f9a2c7d4e18\""; // String | The ETag of a copy the caller already has; 304 if the values have not changed since.
        try {
            ApiResponse<org.vcell.api.dto.data.FieldValues> response = apiInstance.getFieldDataFieldValuesWithHttpInfo(fieldDataId, timeIndex, variable, subdomain, ifNoneMatch);
            System.out.println("Status code: " + response.getStatusCode());
            System.out.println("Response headers: " + response.getHeaders());
            System.out.println("Response body: " + response.getData());
        } catch (ApiException e) {
            System.err.println("Exception when calling SimulationDataApi#getFieldDataFieldValues");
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
| **fieldDataId** | **String**| The field data set. | |
| **timeIndex** | **Integer**| The saved time: an index into the field data&#39;s info.times, from 0. | |
| **variable** | **String**| The variable, as the field data&#39;s info lists it (variables[].name). | |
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
| **400** | Problem validation-failed: the field data id is not a number (code invalid-id); variable or timeIndex is missing (code required); timeIndex is not a whole number, subdomain is empty, or a parameter is sent more than once (code invalid-value); timeIndex is not an index into the field data&#39;s times (code out-of-range); the field data has no such variable or stored function, or no such subdomain (code unknown-name); the subdomain is a membrane for a volume variable or a compartment for a membrane variable (code wrong-domain); a post-processing or contour variable (code unsupported-variable). |  -  |
| **401** | Problem not-authenticated: as for the field data&#39;s info. |  * WWW-Authenticate - Bearer <br>  |
| **403** | Problem forbidden: as for the field data&#39;s info. |  -  |
| **404** | Problem not-found: no such field data, or not field data the caller can read. Problem no-results: the field data&#39;s files are missing. |  -  |
| **406** | Problem about:blank: neither JSON nor the Arrow stream is acceptable. |  -  |
| **413** | Problem too-large: the JSON form would have more values than its limit (ask for application/vnd.apache.arrow.stream, or for one subdomain), or the field more values than one response may carry. |  -  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **429** | Problem too-many-requests: an anonymous caller (no token, or a login with no linked VCell account) is over its share of this server, per client address: a burst of requests, a rate a second or an hour, or a number of requests at once. The limits are this server&#39;s settings (per server instance; heavier requests cost more). The member &#39;reason&#39; says which: rate, hourly or concurrency. Wait Retry-After seconds and retry, or sign in, which removes these limits. |  * Retry-After - Seconds to wait before retrying. <br>  |
| **500** | Problem internal-error: unexpected server error, such as stored values that cannot be read or a stored function that cannot be evaluated. |  -  |
| **503** | Problem service-unavailable: simulation storage did not answer in time or is busy, or the server is reading too much data now. Retry after the Retry-After header&#39;s seconds. Also when this server&#39;s capacity for anonymous callers is full (sign in, or retry after Retry-After seconds). |  * Retry-After - Seconds to wait before retrying. <br>  |


## getFieldDataInfo

> org.vcell.api.dto.data.DatasetInfo getFieldDataInfo(fieldDataId, ifNoneMatch)

Get the metadata of one field data set

Returns the metadata of a field data set, as getDatasetInfo returns a job&#39;s: its saved times, its variables and its mesh. simulationId and dataSimulationId are the field data id, jobIndex is 0, resultsFinal is true. The functions stored with the field data are listed (field data copied from a simulation&#39;s results has that simulation&#39;s; field data made from an image has none). Readable by the field data&#39;s owner and administrators only; anyone else, anonymous callers included, gets 404 (not-found), as for field data that does not exist. The response&#39;s ETag is its resultsVersion; send it back in If-None-Match to get 304 while the field data has not changed.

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
        String fieldDataId = "301234568"; // String | The field data set.
        String ifNoneMatch = "\"4f9c2a17e0b3d685\""; // String | The ETag of a copy the caller already has; 304 if the field data has not changed since.
        try {
            org.vcell.api.dto.data.DatasetInfo result = apiInstance.getFieldDataInfo(fieldDataId, ifNoneMatch);
            System.out.println(result);
        } catch (ApiException e) {
            System.err.println("Exception when calling SimulationDataApi#getFieldDataInfo");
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
| **fieldDataId** | **String**| The field data set. | |
| **ifNoneMatch** | **String**| The ETag of a copy the caller already has; 304 if the field data has not changed since. | [optional] |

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
| **200** | The field data&#39;s metadata. |  * ETag - Identifies the version of the content returned (see the operation). <br>  * Cache-Control - private, no-cache: revalidate before reuse. <br>  |
| **304** | Not modified: If-None-Match names the field data&#39;s current version. |  * ETag - Identifies the version of the content returned (see the operation). <br>  * Cache-Control - private, no-cache: revalidate before reuse. <br>  |
| **400** | Problem validation-failed: the field data id is not a number (errors[] code invalid-id). |  -  |
| **401** | Problem not-authenticated: a token was sent but is invalid or expired, or this server does not allow anonymous data reads and the caller is anonymous or its login has no linked VCell account. |  * WWW-Authenticate - Bearer <br>  |
| **403** | Problem forbidden: a token was sent for a login linked to more than one VCell account. |  -  |
| **404** | Problem not-found: no such field data, or not field data the caller can read (only its owner and administrators can). Problem no-results: the field data&#39;s files are missing. |  -  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **429** | Problem too-many-requests: an anonymous caller (no token, or a login with no linked VCell account) is over its share of this server, per client address: a burst of requests, a rate a second or an hour, or a number of requests at once. The limits are this server&#39;s settings (per server instance; heavier requests cost more). The member &#39;reason&#39; says which: rate, hourly or concurrency. Wait Retry-After seconds and retry, or sign in, which removes these limits. |  * Retry-After - Seconds to wait before retrying. <br>  |
| **500** | Problem internal-error: unexpected server error. |  -  |
| **503** | Problem service-unavailable: simulation storage did not answer in time, or is busy. Retry after the Retry-After header&#39;s seconds. Also when this server&#39;s capacity for anonymous callers is full (sign in, or retry after Retry-After seconds). |  * Retry-After - Seconds to wait before retrying. <br>  |

## getFieldDataInfoWithHttpInfo

> ApiResponse<org.vcell.api.dto.data.DatasetInfo> getFieldDataInfo getFieldDataInfoWithHttpInfo(fieldDataId, ifNoneMatch)

Get the metadata of one field data set

Returns the metadata of a field data set, as getDatasetInfo returns a job&#39;s: its saved times, its variables and its mesh. simulationId and dataSimulationId are the field data id, jobIndex is 0, resultsFinal is true. The functions stored with the field data are listed (field data copied from a simulation&#39;s results has that simulation&#39;s; field data made from an image has none). Readable by the field data&#39;s owner and administrators only; anyone else, anonymous callers included, gets 404 (not-found), as for field data that does not exist. The response&#39;s ETag is its resultsVersion; send it back in If-None-Match to get 304 while the field data has not changed.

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
        String fieldDataId = "301234568"; // String | The field data set.
        String ifNoneMatch = "\"4f9c2a17e0b3d685\""; // String | The ETag of a copy the caller already has; 304 if the field data has not changed since.
        try {
            ApiResponse<org.vcell.api.dto.data.DatasetInfo> response = apiInstance.getFieldDataInfoWithHttpInfo(fieldDataId, ifNoneMatch);
            System.out.println("Status code: " + response.getStatusCode());
            System.out.println("Response headers: " + response.getHeaders());
            System.out.println("Response body: " + response.getData());
        } catch (ApiException e) {
            System.err.println("Exception when calling SimulationDataApi#getFieldDataInfo");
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
| **fieldDataId** | **String**| The field data set. | |
| **ifNoneMatch** | **String**| The ETag of a copy the caller already has; 304 if the field data has not changed since. | [optional] |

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
| **200** | The field data&#39;s metadata. |  * ETag - Identifies the version of the content returned (see the operation). <br>  * Cache-Control - private, no-cache: revalidate before reuse. <br>  |
| **304** | Not modified: If-None-Match names the field data&#39;s current version. |  * ETag - Identifies the version of the content returned (see the operation). <br>  * Cache-Control - private, no-cache: revalidate before reuse. <br>  |
| **400** | Problem validation-failed: the field data id is not a number (errors[] code invalid-id). |  -  |
| **401** | Problem not-authenticated: a token was sent but is invalid or expired, or this server does not allow anonymous data reads and the caller is anonymous or its login has no linked VCell account. |  * WWW-Authenticate - Bearer <br>  |
| **403** | Problem forbidden: a token was sent for a login linked to more than one VCell account. |  -  |
| **404** | Problem not-found: no such field data, or not field data the caller can read (only its owner and administrators can). Problem no-results: the field data&#39;s files are missing. |  -  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **429** | Problem too-many-requests: an anonymous caller (no token, or a login with no linked VCell account) is over its share of this server, per client address: a burst of requests, a rate a second or an hour, or a number of requests at once. The limits are this server&#39;s settings (per server instance; heavier requests cost more). The member &#39;reason&#39; says which: rate, hourly or concurrency. Wait Retry-After seconds and retry, or sign in, which removes these limits. |  * Retry-After - Seconds to wait before retrying. <br>  |
| **500** | Problem internal-error: unexpected server error. |  -  |
| **503** | Problem service-unavailable: simulation storage did not answer in time, or is busy. Retry after the Retry-After header&#39;s seconds. Also when this server&#39;s capacity for anonymous callers is full (sign in, or retry after Retry-After seconds). |  * Retry-After - Seconds to wait before retrying. <br>  |


## getFieldDataMesh

> org.vcell.api.dto.data.Mesh getFieldDataMesh(fieldDataId, meshId, ifNoneMatch)

Get the structure of one mesh of a field data set

Returns one mesh of a field data set, as its info lists them (meshes), as getMesh returns a job&#39;s: its grid, its volume and membrane regions, and the compartments and membranes they belong to. Readable by the field data&#39;s owner and administrators only; anyone else, anonymous callers included, gets 404 (not-found), as for field data that does not exist. The ETag is the meshVersion; send it back in If-None-Match to get 304 while the mesh has not changed.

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
        String fieldDataId = "301234568"; // String | The field data set.
        String meshId = "0"; // String | The mesh, as the field data's info lists it (meshes[].meshId); opaque.
        String ifNoneMatch = "\"9a1c44e0b7d2f315\""; // String | The ETag of a copy the caller already has; 304 if the mesh has not changed since.
        try {
            org.vcell.api.dto.data.Mesh result = apiInstance.getFieldDataMesh(fieldDataId, meshId, ifNoneMatch);
            System.out.println(result);
        } catch (ApiException e) {
            System.err.println("Exception when calling SimulationDataApi#getFieldDataMesh");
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
| **fieldDataId** | **String**| The field data set. | |
| **meshId** | **String**| The mesh, as the field data&#39;s info lists it (meshes[].meshId); opaque. | |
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
| **400** | Problem validation-failed: the field data id is not a number (errors[] code invalid-id), or the mesh is not served here (code unsupported-mesh). |  -  |
| **401** | Problem not-authenticated: as for the field data&#39;s info. |  * WWW-Authenticate - Bearer <br>  |
| **403** | Problem forbidden: as for the field data&#39;s info. |  -  |
| **404** | Problem not-found: no such field data, not field data the caller can read, or no such mesh. Problem no-results: the field data&#39;s files are missing. |  -  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **429** | Problem too-many-requests: an anonymous caller (no token, or a login with no linked VCell account) is over its share of this server, per client address: a burst of requests, a rate a second or an hour, or a number of requests at once. The limits are this server&#39;s settings (per server instance; heavier requests cost more). The member &#39;reason&#39; says which: rate, hourly or concurrency. Wait Retry-After seconds and retry, or sign in, which removes these limits. |  * Retry-After - Seconds to wait before retrying. <br>  |
| **500** | Problem internal-error: unexpected server error. |  -  |
| **503** | Problem service-unavailable: simulation storage did not answer in time, or is busy. Retry after the Retry-After header&#39;s seconds. Also when this server&#39;s capacity for anonymous callers is full (sign in, or retry after Retry-After seconds). |  * Retry-After - Seconds to wait before retrying. <br>  |

## getFieldDataMeshWithHttpInfo

> ApiResponse<org.vcell.api.dto.data.Mesh> getFieldDataMesh getFieldDataMeshWithHttpInfo(fieldDataId, meshId, ifNoneMatch)

Get the structure of one mesh of a field data set

Returns one mesh of a field data set, as its info lists them (meshes), as getMesh returns a job&#39;s: its grid, its volume and membrane regions, and the compartments and membranes they belong to. Readable by the field data&#39;s owner and administrators only; anyone else, anonymous callers included, gets 404 (not-found), as for field data that does not exist. The ETag is the meshVersion; send it back in If-None-Match to get 304 while the mesh has not changed.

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
        String fieldDataId = "301234568"; // String | The field data set.
        String meshId = "0"; // String | The mesh, as the field data's info lists it (meshes[].meshId); opaque.
        String ifNoneMatch = "\"9a1c44e0b7d2f315\""; // String | The ETag of a copy the caller already has; 304 if the mesh has not changed since.
        try {
            ApiResponse<org.vcell.api.dto.data.Mesh> response = apiInstance.getFieldDataMeshWithHttpInfo(fieldDataId, meshId, ifNoneMatch);
            System.out.println("Status code: " + response.getStatusCode());
            System.out.println("Response headers: " + response.getHeaders());
            System.out.println("Response body: " + response.getData());
        } catch (ApiException e) {
            System.err.println("Exception when calling SimulationDataApi#getFieldDataMesh");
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
| **fieldDataId** | **String**| The field data set. | |
| **meshId** | **String**| The mesh, as the field data&#39;s info lists it (meshes[].meshId); opaque. | |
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
| **400** | Problem validation-failed: the field data id is not a number (errors[] code invalid-id), or the mesh is not served here (code unsupported-mesh). |  -  |
| **401** | Problem not-authenticated: as for the field data&#39;s info. |  * WWW-Authenticate - Bearer <br>  |
| **403** | Problem forbidden: as for the field data&#39;s info. |  -  |
| **404** | Problem not-found: no such field data, not field data the caller can read, or no such mesh. Problem no-results: the field data&#39;s files are missing. |  -  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **429** | Problem too-many-requests: an anonymous caller (no token, or a login with no linked VCell account) is over its share of this server, per client address: a burst of requests, a rate a second or an hour, or a number of requests at once. The limits are this server&#39;s settings (per server instance; heavier requests cost more). The member &#39;reason&#39; says which: rate, hourly or concurrency. Wait Retry-After seconds and retry, or sign in, which removes these limits. |  * Retry-After - Seconds to wait before retrying. <br>  |
| **500** | Problem internal-error: unexpected server error. |  -  |
| **503** | Problem service-unavailable: simulation storage did not answer in time, or is busy. Retry after the Retry-After header&#39;s seconds. Also when this server&#39;s capacity for anonymous callers is full (sign in, or retry after Retry-After seconds). |  * Retry-After - Seconds to wait before retrying. <br>  |


## getFieldDataMeshMembraneElements

> org.vcell.api.dto.data.MeshMembraneElements getFieldDataMeshMembraneElements(fieldDataId, meshId, columns, ifNoneMatch)

Get the membrane element table of a field data mesh

Returns one row per membrane element of a field data set&#39;s mesh, in element index order, with the columns named in columns, and only those, as getMeshMembraneElements returns a job&#39;s (field data made from an image has no membrane elements: an empty table). As an Arrow IPC stream or as JSON, column-major, up to the JSON limit of values, counted as rows times columns (413 above it). Readable by the field data&#39;s owner and administrators only; anyone else, anonymous callers included, gets 404 (not-found), as for field data that does not exist. ETag and 304 as for the mesh; the ETag also depends on the columns and the representation. Format: with no Accept header, or JSON and the Arrow stream at equal quality, the answer is JSON. A client that reads Arrow should send Accept: application/vnd.apache.arrow.stream alone (or rank JSON lower, for example application/json;q&#x3D;0.5).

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
        String fieldDataId = "301234568"; // String | The field data set.
        String meshId = "0"; // String | The mesh, as the field data's info lists it (meshes[].meshId); opaque.
        String columns = "inside,outside,region"; // String | The columns to return, comma-separated, in any order: inside, outside, region, n0, n1, n2, n3, area, normalX, normalY, normalZ, centroidX, centroidY, centroidZ. There is no default: name the columns you use.
        String ifNoneMatch = "\"5be09c71d2a4f803\""; // String | The ETag of a copy the caller already has; 304 if the table has not changed since.
        try {
            org.vcell.api.dto.data.MeshMembraneElements result = apiInstance.getFieldDataMeshMembraneElements(fieldDataId, meshId, columns, ifNoneMatch);
            System.out.println(result);
        } catch (ApiException e) {
            System.err.println("Exception when calling SimulationDataApi#getFieldDataMeshMembraneElements");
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
| **fieldDataId** | **String**| The field data set. | |
| **meshId** | **String**| The mesh, as the field data&#39;s info lists it (meshes[].meshId); opaque. | |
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
| **400** | Problem validation-failed: the field data id is not a number (code invalid-id); columns names no column (code required) or one that is not a column (code unknown-name); or the mesh has no element tables here (code unsupported-mesh). |  -  |
| **401** | Problem not-authenticated: as for the field data&#39;s info. |  * WWW-Authenticate - Bearer <br>  |
| **403** | Problem forbidden: as for the field data&#39;s info. |  -  |
| **404** | Problem not-found or no-results: as for the mesh. |  -  |
| **406** | Problem about:blank: neither JSON nor the Arrow stream is acceptable. |  -  |
| **413** | Problem too-large: the JSON form would have more values than its limit (ask for application/vnd.apache.arrow.stream, or for fewer columns), or the table more rows than one response may carry. |  -  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **429** | Problem too-many-requests: an anonymous caller (no token, or a login with no linked VCell account) is over its share of this server, per client address: a burst of requests, a rate a second or an hour, or a number of requests at once. The limits are this server&#39;s settings (per server instance; heavier requests cost more). The member &#39;reason&#39; says which: rate, hourly or concurrency. Wait Retry-After seconds and retry, or sign in, which removes these limits. |  * Retry-After - Seconds to wait before retrying. <br>  |
| **500** | Problem internal-error: unexpected server error. |  -  |
| **503** | Problem service-unavailable: simulation storage did not answer in time or is busy, or the server is reading too much data now. Retry after the Retry-After header&#39;s seconds. Also when this server&#39;s capacity for anonymous callers is full (sign in, or retry after Retry-After seconds). |  * Retry-After - Seconds to wait before retrying. <br>  |

## getFieldDataMeshMembraneElementsWithHttpInfo

> ApiResponse<org.vcell.api.dto.data.MeshMembraneElements> getFieldDataMeshMembraneElements getFieldDataMeshMembraneElementsWithHttpInfo(fieldDataId, meshId, columns, ifNoneMatch)

Get the membrane element table of a field data mesh

Returns one row per membrane element of a field data set&#39;s mesh, in element index order, with the columns named in columns, and only those, as getMeshMembraneElements returns a job&#39;s (field data made from an image has no membrane elements: an empty table). As an Arrow IPC stream or as JSON, column-major, up to the JSON limit of values, counted as rows times columns (413 above it). Readable by the field data&#39;s owner and administrators only; anyone else, anonymous callers included, gets 404 (not-found), as for field data that does not exist. ETag and 304 as for the mesh; the ETag also depends on the columns and the representation. Format: with no Accept header, or JSON and the Arrow stream at equal quality, the answer is JSON. A client that reads Arrow should send Accept: application/vnd.apache.arrow.stream alone (or rank JSON lower, for example application/json;q&#x3D;0.5).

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
        String fieldDataId = "301234568"; // String | The field data set.
        String meshId = "0"; // String | The mesh, as the field data's info lists it (meshes[].meshId); opaque.
        String columns = "inside,outside,region"; // String | The columns to return, comma-separated, in any order: inside, outside, region, n0, n1, n2, n3, area, normalX, normalY, normalZ, centroidX, centroidY, centroidZ. There is no default: name the columns you use.
        String ifNoneMatch = "\"5be09c71d2a4f803\""; // String | The ETag of a copy the caller already has; 304 if the table has not changed since.
        try {
            ApiResponse<org.vcell.api.dto.data.MeshMembraneElements> response = apiInstance.getFieldDataMeshMembraneElementsWithHttpInfo(fieldDataId, meshId, columns, ifNoneMatch);
            System.out.println("Status code: " + response.getStatusCode());
            System.out.println("Response headers: " + response.getHeaders());
            System.out.println("Response body: " + response.getData());
        } catch (ApiException e) {
            System.err.println("Exception when calling SimulationDataApi#getFieldDataMeshMembraneElements");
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
| **fieldDataId** | **String**| The field data set. | |
| **meshId** | **String**| The mesh, as the field data&#39;s info lists it (meshes[].meshId); opaque. | |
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
| **400** | Problem validation-failed: the field data id is not a number (code invalid-id); columns names no column (code required) or one that is not a column (code unknown-name); or the mesh has no element tables here (code unsupported-mesh). |  -  |
| **401** | Problem not-authenticated: as for the field data&#39;s info. |  * WWW-Authenticate - Bearer <br>  |
| **403** | Problem forbidden: as for the field data&#39;s info. |  -  |
| **404** | Problem not-found or no-results: as for the mesh. |  -  |
| **406** | Problem about:blank: neither JSON nor the Arrow stream is acceptable. |  -  |
| **413** | Problem too-large: the JSON form would have more values than its limit (ask for application/vnd.apache.arrow.stream, or for fewer columns), or the table more rows than one response may carry. |  -  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **429** | Problem too-many-requests: an anonymous caller (no token, or a login with no linked VCell account) is over its share of this server, per client address: a burst of requests, a rate a second or an hour, or a number of requests at once. The limits are this server&#39;s settings (per server instance; heavier requests cost more). The member &#39;reason&#39; says which: rate, hourly or concurrency. Wait Retry-After seconds and retry, or sign in, which removes these limits. |  * Retry-After - Seconds to wait before retrying. <br>  |
| **500** | Problem internal-error: unexpected server error. |  -  |
| **503** | Problem service-unavailable: simulation storage did not answer in time or is busy, or the server is reading too much data now. Retry after the Retry-After header&#39;s seconds. Also when this server&#39;s capacity for anonymous callers is full (sign in, or retry after Retry-After seconds). |  * Retry-After - Seconds to wait before retrying. <br>  |


## getFieldDataMeshVolumeElements

> org.vcell.api.dto.data.MeshVolumeElements getFieldDataMeshVolumeElements(fieldDataId, meshId, ifNoneMatch)

Get the volume element table of a field data mesh

Returns one row per volume element of a field data set&#39;s mesh, in element index order, as getMeshVolumeElements returns a job&#39;s: its volume region (column region, int32). As an Arrow IPC stream (Accept: application/vnd.apache.arrow.stream; the schema metadata carries vcell.meshId, vcell.meshVersion and vcell.rowCount, which a reader must check) or as JSON, column-major, up to the JSON limit of values (413 above it). Readable by the field data&#39;s owner and administrators only; anyone else, anonymous callers included, gets 404 (not-found), as for field data that does not exist. ETag and 304 as for the mesh; the ETag also depends on the representation. Format: with no Accept header, or JSON and the Arrow stream at equal quality, the answer is JSON. A client that reads Arrow should send Accept: application/vnd.apache.arrow.stream alone (or rank JSON lower, for example application/json;q&#x3D;0.5).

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
        String fieldDataId = "301234568"; // String | The field data set.
        String meshId = "0"; // String | The mesh, as the field data's info lists it (meshes[].meshId); opaque.
        String ifNoneMatch = "\"5be09c71d2a4f803\""; // String | The ETag of a copy the caller already has; 304 if the table has not changed since.
        try {
            org.vcell.api.dto.data.MeshVolumeElements result = apiInstance.getFieldDataMeshVolumeElements(fieldDataId, meshId, ifNoneMatch);
            System.out.println(result);
        } catch (ApiException e) {
            System.err.println("Exception when calling SimulationDataApi#getFieldDataMeshVolumeElements");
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
| **fieldDataId** | **String**| The field data set. | |
| **meshId** | **String**| The mesh, as the field data&#39;s info lists it (meshes[].meshId); opaque. | |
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
| **400** | Problem validation-failed: the field data id is not a number (code invalid-id), or the mesh has no element tables here (code unsupported-mesh). |  -  |
| **401** | Problem not-authenticated: as for the field data&#39;s info. |  * WWW-Authenticate - Bearer <br>  |
| **403** | Problem forbidden: as for the field data&#39;s info. |  -  |
| **404** | Problem not-found or no-results: as for the mesh. |  -  |
| **406** | Problem about:blank: neither JSON nor the Arrow stream is acceptable. |  -  |
| **413** | Problem too-large: the JSON form would have more values than its limit (ask for application/vnd.apache.arrow.stream), or the table more rows than one response may carry. |  -  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **429** | Problem too-many-requests: an anonymous caller (no token, or a login with no linked VCell account) is over its share of this server, per client address: a burst of requests, a rate a second or an hour, or a number of requests at once. The limits are this server&#39;s settings (per server instance; heavier requests cost more). The member &#39;reason&#39; says which: rate, hourly or concurrency. Wait Retry-After seconds and retry, or sign in, which removes these limits. |  * Retry-After - Seconds to wait before retrying. <br>  |
| **500** | Problem internal-error: unexpected server error. |  -  |
| **503** | Problem service-unavailable: simulation storage did not answer in time or is busy, or the server is reading too much data now. Retry after the Retry-After header&#39;s seconds. Also when this server&#39;s capacity for anonymous callers is full (sign in, or retry after Retry-After seconds). |  * Retry-After - Seconds to wait before retrying. <br>  |

## getFieldDataMeshVolumeElementsWithHttpInfo

> ApiResponse<org.vcell.api.dto.data.MeshVolumeElements> getFieldDataMeshVolumeElements getFieldDataMeshVolumeElementsWithHttpInfo(fieldDataId, meshId, ifNoneMatch)

Get the volume element table of a field data mesh

Returns one row per volume element of a field data set&#39;s mesh, in element index order, as getMeshVolumeElements returns a job&#39;s: its volume region (column region, int32). As an Arrow IPC stream (Accept: application/vnd.apache.arrow.stream; the schema metadata carries vcell.meshId, vcell.meshVersion and vcell.rowCount, which a reader must check) or as JSON, column-major, up to the JSON limit of values (413 above it). Readable by the field data&#39;s owner and administrators only; anyone else, anonymous callers included, gets 404 (not-found), as for field data that does not exist. ETag and 304 as for the mesh; the ETag also depends on the representation. Format: with no Accept header, or JSON and the Arrow stream at equal quality, the answer is JSON. A client that reads Arrow should send Accept: application/vnd.apache.arrow.stream alone (or rank JSON lower, for example application/json;q&#x3D;0.5).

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
        String fieldDataId = "301234568"; // String | The field data set.
        String meshId = "0"; // String | The mesh, as the field data's info lists it (meshes[].meshId); opaque.
        String ifNoneMatch = "\"5be09c71d2a4f803\""; // String | The ETag of a copy the caller already has; 304 if the table has not changed since.
        try {
            ApiResponse<org.vcell.api.dto.data.MeshVolumeElements> response = apiInstance.getFieldDataMeshVolumeElementsWithHttpInfo(fieldDataId, meshId, ifNoneMatch);
            System.out.println("Status code: " + response.getStatusCode());
            System.out.println("Response headers: " + response.getHeaders());
            System.out.println("Response body: " + response.getData());
        } catch (ApiException e) {
            System.err.println("Exception when calling SimulationDataApi#getFieldDataMeshVolumeElements");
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
| **fieldDataId** | **String**| The field data set. | |
| **meshId** | **String**| The mesh, as the field data&#39;s info lists it (meshes[].meshId); opaque. | |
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
| **400** | Problem validation-failed: the field data id is not a number (code invalid-id), or the mesh has no element tables here (code unsupported-mesh). |  -  |
| **401** | Problem not-authenticated: as for the field data&#39;s info. |  * WWW-Authenticate - Bearer <br>  |
| **403** | Problem forbidden: as for the field data&#39;s info. |  -  |
| **404** | Problem not-found or no-results: as for the mesh. |  -  |
| **406** | Problem about:blank: neither JSON nor the Arrow stream is acceptable. |  -  |
| **413** | Problem too-large: the JSON form would have more values than its limit (ask for application/vnd.apache.arrow.stream), or the table more rows than one response may carry. |  -  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **429** | Problem too-many-requests: an anonymous caller (no token, or a login with no linked VCell account) is over its share of this server, per client address: a burst of requests, a rate a second or an hour, or a number of requests at once. The limits are this server&#39;s settings (per server instance; heavier requests cost more). The member &#39;reason&#39; says which: rate, hourly or concurrency. Wait Retry-After seconds and retry, or sign in, which removes these limits. |  * Retry-After - Seconds to wait before retrying. <br>  |
| **500** | Problem internal-error: unexpected server error. |  -  |
| **503** | Problem service-unavailable: simulation storage did not answer in time or is busy, or the server is reading too much data now. Retry after the Retry-After header&#39;s seconds. Also when this server&#39;s capacity for anonymous callers is full (sign in, or retry after Retry-After seconds). |  * Retry-After - Seconds to wait before retrying. <br>  |


## getFieldValues

> org.vcell.api.dto.data.FieldValues getFieldValues(simulationId, jobIndex, timeIndex, variable, subdomain, ifNoneMatch)

Get the values of one variable at one saved time

Returns the values of one variable, or one function stored with the results, at one saved time of a job&#39;s spatial results: one value per element of the variable&#39;s kind (volume elements, membrane elements, or regions), in element index order, as the mesh&#39;s element tables number them; or, with subdomain, only that compartment&#39;s or membrane&#39;s elements, in ascending element index. A value is missing (null in JSON, a cleared validity bit in Arrow) outside the variable&#39;s domain and where the results stored no value. As an Arrow IPC stream (Accept: application/vnd.apache.arrow.stream; one float64 column &#39;value&#39;; the schema metadata carries vcell.variable, vcell.kind, vcell.domain, vcell.timeIndex, vcell.time, vcell.meshId, vcell.subdomain, vcell.valuesVersion and vcell.rowCount, which a reader must check) or as JSON, up to the JSON limit of values (413 above it). A post-processing variable&#39;s values are served as stored, on the variable&#39;s own grid (meshId &#39;post-processing&#39;; no subdomain). Contour variables, functions not stored with the results, and non-spatial results have no field values here (400). Readable by whoever can read the dataset&#39;s info. The ETag is the valuesVersion, which also depends on the subdomain and the representation; send it back in If-None-Match to get 304 while the values have not changed. Saving later times does not change it. Format: with no Accept header, or JSON and the Arrow stream at equal quality, the answer is JSON. A client that reads Arrow should send Accept: application/vnd.apache.arrow.stream alone (or rank JSON lower, for example application/json;q&#x3D;0.5).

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
| **400** | Problem validation-failed: an id in the path is not valid (code invalid-id); variable or timeIndex is missing (code required); timeIndex is not a whole number, subdomain is empty, or a parameter is sent more than once (code invalid-value); timeIndex is not an index into the dataset&#39;s times (code out-of-range); the results have no such variable or stored function, or no such subdomain (code unknown-name); the subdomain is a membrane for a volume variable or a compartment for a membrane variable (code wrong-domain); a subdomain for a post-processing variable (code invalid-value); the variable is a contour variable, or the results&#39; format has no field values here (code unsupported-variable); the results are not spatial (code not-spatial). |  -  |
| **401** | Problem not-authenticated: a token was sent but is invalid or expired, or this server does not allow anonymous data reads and the caller is anonymous or its login has no linked VCell account. |  * WWW-Authenticate - Bearer <br>  |
| **403** | Problem forbidden: a token was sent for a login linked to more than one VCell account. |  -  |
| **404** | Problem not-found: no such simulation, not one the caller can read, or no such job index. Problem no-results: the simulation has no results for this job yet (it has not run, or has written nothing readable yet). While a run of the simulation is active this can turn into results: ask again later; it does not mean the run failed. |  -  |
| **406** | Problem about:blank: neither JSON nor the Arrow stream is acceptable. |  -  |
| **413** | Problem too-large: the JSON form would have more values than its limit (ask for application/vnd.apache.arrow.stream, or for one subdomain), or the field more values than one response may carry (export the results instead). Also when a caller who is not signed in (no token, or a login with no linked VCell account) asks for more than this server reads for such callers at once: sign in. |  -  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **429** | Problem too-many-requests: an anonymous caller (no token, or a login with no linked VCell account) is over its share of this server, per client address: a burst of requests, a rate a second or an hour, or a number of requests at once. The limits are this server&#39;s settings (per server instance; heavier requests cost more). The member &#39;reason&#39; says which: rate, hourly or concurrency. Wait Retry-After seconds and retry, or sign in, which removes these limits. |  * Retry-After - Seconds to wait before retrying. <br>  |
| **500** | Problem internal-error: unexpected server error, such as stored values that cannot be read. |  -  |
| **503** | Problem service-unavailable: simulation storage did not answer in time or is busy, or the server is reading too much data now. Retry after the Retry-After header&#39;s seconds. Also when this server&#39;s capacity for anonymous callers is full (sign in, or retry after Retry-After seconds). |  * Retry-After - Seconds to wait before retrying. <br>  |

## getFieldValuesWithHttpInfo

> ApiResponse<org.vcell.api.dto.data.FieldValues> getFieldValues getFieldValuesWithHttpInfo(simulationId, jobIndex, timeIndex, variable, subdomain, ifNoneMatch)

Get the values of one variable at one saved time

Returns the values of one variable, or one function stored with the results, at one saved time of a job&#39;s spatial results: one value per element of the variable&#39;s kind (volume elements, membrane elements, or regions), in element index order, as the mesh&#39;s element tables number them; or, with subdomain, only that compartment&#39;s or membrane&#39;s elements, in ascending element index. A value is missing (null in JSON, a cleared validity bit in Arrow) outside the variable&#39;s domain and where the results stored no value. As an Arrow IPC stream (Accept: application/vnd.apache.arrow.stream; one float64 column &#39;value&#39;; the schema metadata carries vcell.variable, vcell.kind, vcell.domain, vcell.timeIndex, vcell.time, vcell.meshId, vcell.subdomain, vcell.valuesVersion and vcell.rowCount, which a reader must check) or as JSON, up to the JSON limit of values (413 above it). A post-processing variable&#39;s values are served as stored, on the variable&#39;s own grid (meshId &#39;post-processing&#39;; no subdomain). Contour variables, functions not stored with the results, and non-spatial results have no field values here (400). Readable by whoever can read the dataset&#39;s info. The ETag is the valuesVersion, which also depends on the subdomain and the representation; send it back in If-None-Match to get 304 while the values have not changed. Saving later times does not change it. Format: with no Accept header, or JSON and the Arrow stream at equal quality, the answer is JSON. A client that reads Arrow should send Accept: application/vnd.apache.arrow.stream alone (or rank JSON lower, for example application/json;q&#x3D;0.5).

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
| **400** | Problem validation-failed: an id in the path is not valid (code invalid-id); variable or timeIndex is missing (code required); timeIndex is not a whole number, subdomain is empty, or a parameter is sent more than once (code invalid-value); timeIndex is not an index into the dataset&#39;s times (code out-of-range); the results have no such variable or stored function, or no such subdomain (code unknown-name); the subdomain is a membrane for a volume variable or a compartment for a membrane variable (code wrong-domain); a subdomain for a post-processing variable (code invalid-value); the variable is a contour variable, or the results&#39; format has no field values here (code unsupported-variable); the results are not spatial (code not-spatial). |  -  |
| **401** | Problem not-authenticated: a token was sent but is invalid or expired, or this server does not allow anonymous data reads and the caller is anonymous or its login has no linked VCell account. |  * WWW-Authenticate - Bearer <br>  |
| **403** | Problem forbidden: a token was sent for a login linked to more than one VCell account. |  -  |
| **404** | Problem not-found: no such simulation, not one the caller can read, or no such job index. Problem no-results: the simulation has no results for this job yet (it has not run, or has written nothing readable yet). While a run of the simulation is active this can turn into results: ask again later; it does not mean the run failed. |  -  |
| **406** | Problem about:blank: neither JSON nor the Arrow stream is acceptable. |  -  |
| **413** | Problem too-large: the JSON form would have more values than its limit (ask for application/vnd.apache.arrow.stream, or for one subdomain), or the field more values than one response may carry (export the results instead). Also when a caller who is not signed in (no token, or a login with no linked VCell account) asks for more than this server reads for such callers at once: sign in. |  -  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **429** | Problem too-many-requests: an anonymous caller (no token, or a login with no linked VCell account) is over its share of this server, per client address: a burst of requests, a rate a second or an hour, or a number of requests at once. The limits are this server&#39;s settings (per server instance; heavier requests cost more). The member &#39;reason&#39; says which: rate, hourly or concurrency. Wait Retry-After seconds and retry, or sign in, which removes these limits. |  * Retry-After - Seconds to wait before retrying. <br>  |
| **500** | Problem internal-error: unexpected server error, such as stored values that cannot be read. |  -  |
| **503** | Problem service-unavailable: simulation storage did not answer in time or is busy, or the server is reading too much data now. Retry after the Retry-After header&#39;s seconds. Also when this server&#39;s capacity for anonymous callers is full (sign in, or retry after Retry-After seconds). |  * Retry-After - Seconds to wait before retrying. <br>  |


## getLangevinSiteIds

> String getLangevinSiteIds(simulationId, jobIndex, ifNoneMatch)

Get the names of a SpringSaLaD trajectory&#39;s sites

**Transitional (RPC-shaped).** Temporary port of RPC D8 &#x60;getLangevinTrajectory&#x60; (its site ids) for the 2027-01-05 RPC-free desktop cutover; not the final shape of this API. Do not copy this shape or add capabilities to it; see the style guide §0, \&quot;Transitional RPC-shaped operations\&quot;.  Returns the SiteIDs.csv the solver wrote beside the trajectory of the first run: one line per site, &#39;&lt;siteId&gt;,&lt;Molecule&gt; Site &lt;n&gt; SiteType &lt;Type&gt;&#39;. The dataset&#39;s info.outputs.langevinSiteIds says whether it has one; runs from before the solver saved it have none (404), and a client then shows the sites unnamed. Readable by whoever can read the dataset&#39;s info. The ETag depends on the file; send it back in If-None-Match to get 304 while it has not changed.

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
        String ifNoneMatch = "\"51be0f9a2c7d4e18\""; // String | The ETag of a copy the caller already has; 304 if the file has not changed since.
        try {
            String result = apiInstance.getLangevinSiteIds(simulationId, jobIndex, ifNoneMatch);
            System.out.println(result);
        } catch (ApiException e) {
            System.err.println("Exception when calling SimulationDataApi#getLangevinSiteIds");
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
| **ifNoneMatch** | **String**| The ETag of a copy the caller already has; 304 if the file has not changed since. | [optional] |

### Return type

**String**


### Authorization

[openId](../README.md#openId)

### HTTP request headers

- **Content-Type**: Not defined
- **Accept**: text/csv; charset=utf-8, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
| **200** | The site names. |  * ETag - Identifies the version of the content returned (see the operation). <br>  * Cache-Control - private, no-cache: revalidate before reuse. <br>  |
| **304** | Not modified: If-None-Match names the file&#39;s current version. |  * ETag - Identifies the version of the content returned (see the operation). <br>  * Cache-Control - private, no-cache: revalidate before reuse. <br>  |
| **400** | Problem validation-failed: an id in the path is not valid (code invalid-id); the results saved no trajectory (code no-output). |  -  |
| **401** | Problem not-authenticated: a token was sent but is invalid or expired, or this server does not allow anonymous data reads and the caller is anonymous or its login has no linked VCell account. |  * WWW-Authenticate - Bearer <br>  |
| **403** | Problem forbidden: a token was sent for a login linked to more than one VCell account. |  -  |
| **404** | Problem not-found: no such simulation, not one the caller can read, no such job index, or the run saved no site names. Problem no-results: the simulation has no results for this job yet (it has not run, or has written nothing readable yet). While a run of the simulation is active this can turn into results: ask again later; it does not mean the run failed. |  -  |
| **406** | Problem about:blank: text/csv is not acceptable. |  -  |
| **413** | Problem too-large: the file is longer than one response may carry. Also when a caller who is not signed in (no token, or a login with no linked VCell account) asks for more than this server reads for such callers at once: sign in. |  -  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **429** | Problem too-many-requests: an anonymous caller (no token, or a login with no linked VCell account) is over its share of this server, per client address: a burst of requests, a rate a second or an hour, or a number of requests at once. The limits are this server&#39;s settings (per server instance; heavier requests cost more). The member &#39;reason&#39; says which: rate, hourly or concurrency. Wait Retry-After seconds and retry, or sign in, which removes these limits. |  * Retry-After - Seconds to wait before retrying. <br>  |
| **500** | Problem internal-error: unexpected server error. |  -  |
| **503** | Problem service-unavailable: simulation storage did not answer in time or is busy, or the server is reading too much data now. Retry after the Retry-After header&#39;s seconds. Also when this server&#39;s capacity for anonymous callers is full (sign in, or retry after Retry-After seconds). |  * Retry-After - Seconds to wait before retrying. <br>  |

## getLangevinSiteIdsWithHttpInfo

> ApiResponse<String> getLangevinSiteIds getLangevinSiteIdsWithHttpInfo(simulationId, jobIndex, ifNoneMatch)

Get the names of a SpringSaLaD trajectory&#39;s sites

**Transitional (RPC-shaped).** Temporary port of RPC D8 &#x60;getLangevinTrajectory&#x60; (its site ids) for the 2027-01-05 RPC-free desktop cutover; not the final shape of this API. Do not copy this shape or add capabilities to it; see the style guide §0, \&quot;Transitional RPC-shaped operations\&quot;.  Returns the SiteIDs.csv the solver wrote beside the trajectory of the first run: one line per site, &#39;&lt;siteId&gt;,&lt;Molecule&gt; Site &lt;n&gt; SiteType &lt;Type&gt;&#39;. The dataset&#39;s info.outputs.langevinSiteIds says whether it has one; runs from before the solver saved it have none (404), and a client then shows the sites unnamed. Readable by whoever can read the dataset&#39;s info. The ETag depends on the file; send it back in If-None-Match to get 304 while it has not changed.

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
        String ifNoneMatch = "\"51be0f9a2c7d4e18\""; // String | The ETag of a copy the caller already has; 304 if the file has not changed since.
        try {
            ApiResponse<String> response = apiInstance.getLangevinSiteIdsWithHttpInfo(simulationId, jobIndex, ifNoneMatch);
            System.out.println("Status code: " + response.getStatusCode());
            System.out.println("Response headers: " + response.getHeaders());
            System.out.println("Response body: " + response.getData());
        } catch (ApiException e) {
            System.err.println("Exception when calling SimulationDataApi#getLangevinSiteIds");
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
| **ifNoneMatch** | **String**| The ETag of a copy the caller already has; 304 if the file has not changed since. | [optional] |

### Return type

ApiResponse<**String**>


### Authorization

[openId](../README.md#openId)

### HTTP request headers

- **Content-Type**: Not defined
- **Accept**: text/csv; charset=utf-8, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
| **200** | The site names. |  * ETag - Identifies the version of the content returned (see the operation). <br>  * Cache-Control - private, no-cache: revalidate before reuse. <br>  |
| **304** | Not modified: If-None-Match names the file&#39;s current version. |  * ETag - Identifies the version of the content returned (see the operation). <br>  * Cache-Control - private, no-cache: revalidate before reuse. <br>  |
| **400** | Problem validation-failed: an id in the path is not valid (code invalid-id); the results saved no trajectory (code no-output). |  -  |
| **401** | Problem not-authenticated: a token was sent but is invalid or expired, or this server does not allow anonymous data reads and the caller is anonymous or its login has no linked VCell account. |  * WWW-Authenticate - Bearer <br>  |
| **403** | Problem forbidden: a token was sent for a login linked to more than one VCell account. |  -  |
| **404** | Problem not-found: no such simulation, not one the caller can read, no such job index, or the run saved no site names. Problem no-results: the simulation has no results for this job yet (it has not run, or has written nothing readable yet). While a run of the simulation is active this can turn into results: ask again later; it does not mean the run failed. |  -  |
| **406** | Problem about:blank: text/csv is not acceptable. |  -  |
| **413** | Problem too-large: the file is longer than one response may carry. Also when a caller who is not signed in (no token, or a login with no linked VCell account) asks for more than this server reads for such callers at once: sign in. |  -  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **429** | Problem too-many-requests: an anonymous caller (no token, or a login with no linked VCell account) is over its share of this server, per client address: a burst of requests, a rate a second or an hour, or a number of requests at once. The limits are this server&#39;s settings (per server instance; heavier requests cost more). The member &#39;reason&#39; says which: rate, hourly or concurrency. Wait Retry-After seconds and retry, or sign in, which removes these limits. |  * Retry-After - Seconds to wait before retrying. <br>  |
| **500** | Problem internal-error: unexpected server error. |  -  |
| **503** | Problem service-unavailable: simulation storage did not answer in time or is busy, or the server is reading too much data now. Retry after the Retry-After header&#39;s seconds. Also when this server&#39;s capacity for anonymous callers is full (sign in, or retry after Retry-After seconds). |  * Retry-After - Seconds to wait before retrying. <br>  |


## getLangevinTrajectory

> String getLangevinTrajectory(simulationId, jobIndex, ifNoneMatch)

Get a SpringSaLaD run&#39;s trajectory file

**Transitional (RPC-shaped).** Temporary port of RPC D8 &#x60;getLangevinTrajectory&#x60; for the 2027-01-05 RPC-free desktop cutover; not the final shape of this API. Do not copy this shape or add capabilities to it; see the style guide §0, \&quot;Transitional RPC-shaped operations\&quot;.  Returns the trajectory of the first run of a job&#39;s SpringSaLaD (Langevin) results as the solver wrote it (the viewer file: per saved frame, every site&#39;s id, radius, color and position, and the links between sites; docs/salad-3d-renderer-design.md §5 describes the format). The dataset&#39;s info.outputs.langevinTrajectory says whether it has one. Readable by whoever can read the dataset&#39;s info. A file longer than one response may carry is 413. The ETag depends on the file; send it back in If-None-Match to get 304 while it has not changed.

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
        String ifNoneMatch = "\"51be0f9a2c7d4e18\""; // String | The ETag of a copy the caller already has; 304 if the file has not changed since.
        try {
            String result = apiInstance.getLangevinTrajectory(simulationId, jobIndex, ifNoneMatch);
            System.out.println(result);
        } catch (ApiException e) {
            System.err.println("Exception when calling SimulationDataApi#getLangevinTrajectory");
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
| **ifNoneMatch** | **String**| The ETag of a copy the caller already has; 304 if the file has not changed since. | [optional] |

### Return type

**String**


### Authorization

[openId](../README.md#openId)

### HTTP request headers

- **Content-Type**: Not defined
- **Accept**: text/plain; charset=utf-8, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
| **200** | The trajectory file. |  * ETag - Identifies the version of the content returned (see the operation). <br>  * Cache-Control - private, no-cache: revalidate before reuse. <br>  |
| **304** | Not modified: If-None-Match names the file&#39;s current version. |  * ETag - Identifies the version of the content returned (see the operation). <br>  * Cache-Control - private, no-cache: revalidate before reuse. <br>  |
| **400** | Problem validation-failed: an id in the path is not valid (code invalid-id); the results saved no trajectory (code no-output). |  -  |
| **401** | Problem not-authenticated: a token was sent but is invalid or expired, or this server does not allow anonymous data reads and the caller is anonymous or its login has no linked VCell account. |  * WWW-Authenticate - Bearer <br>  |
| **403** | Problem forbidden: a token was sent for a login linked to more than one VCell account. |  -  |
| **404** | Problem not-found: no such simulation, not one the caller can read, or no such job index. Problem no-results: the simulation has no results for this job yet (it has not run, or has written nothing readable yet). While a run of the simulation is active this can turn into results: ask again later; it does not mean the run failed. |  -  |
| **406** | Problem about:blank: text/plain is not acceptable. |  -  |
| **413** | Problem too-large: the file is longer than one response may carry (export the results instead). Also when a caller who is not signed in (no token, or a login with no linked VCell account) asks for more than this server reads for such callers at once: sign in. |  -  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **429** | Problem too-many-requests: an anonymous caller (no token, or a login with no linked VCell account) is over its share of this server, per client address: a burst of requests, a rate a second or an hour, or a number of requests at once. The limits are this server&#39;s settings (per server instance; heavier requests cost more). The member &#39;reason&#39; says which: rate, hourly or concurrency. Wait Retry-After seconds and retry, or sign in, which removes these limits. |  * Retry-After - Seconds to wait before retrying. <br>  |
| **500** | Problem internal-error: unexpected server error. |  -  |
| **503** | Problem service-unavailable: simulation storage did not answer in time or is busy, or the server is reading too much data now. Retry after the Retry-After header&#39;s seconds. Also when this server&#39;s capacity for anonymous callers is full (sign in, or retry after Retry-After seconds). |  * Retry-After - Seconds to wait before retrying. <br>  |

## getLangevinTrajectoryWithHttpInfo

> ApiResponse<String> getLangevinTrajectory getLangevinTrajectoryWithHttpInfo(simulationId, jobIndex, ifNoneMatch)

Get a SpringSaLaD run&#39;s trajectory file

**Transitional (RPC-shaped).** Temporary port of RPC D8 &#x60;getLangevinTrajectory&#x60; for the 2027-01-05 RPC-free desktop cutover; not the final shape of this API. Do not copy this shape or add capabilities to it; see the style guide §0, \&quot;Transitional RPC-shaped operations\&quot;.  Returns the trajectory of the first run of a job&#39;s SpringSaLaD (Langevin) results as the solver wrote it (the viewer file: per saved frame, every site&#39;s id, radius, color and position, and the links between sites; docs/salad-3d-renderer-design.md §5 describes the format). The dataset&#39;s info.outputs.langevinTrajectory says whether it has one. Readable by whoever can read the dataset&#39;s info. A file longer than one response may carry is 413. The ETag depends on the file; send it back in If-None-Match to get 304 while it has not changed.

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
        String ifNoneMatch = "\"51be0f9a2c7d4e18\""; // String | The ETag of a copy the caller already has; 304 if the file has not changed since.
        try {
            ApiResponse<String> response = apiInstance.getLangevinTrajectoryWithHttpInfo(simulationId, jobIndex, ifNoneMatch);
            System.out.println("Status code: " + response.getStatusCode());
            System.out.println("Response headers: " + response.getHeaders());
            System.out.println("Response body: " + response.getData());
        } catch (ApiException e) {
            System.err.println("Exception when calling SimulationDataApi#getLangevinTrajectory");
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
| **ifNoneMatch** | **String**| The ETag of a copy the caller already has; 304 if the file has not changed since. | [optional] |

### Return type

ApiResponse<**String**>


### Authorization

[openId](../README.md#openId)

### HTTP request headers

- **Content-Type**: Not defined
- **Accept**: text/plain; charset=utf-8, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
| **200** | The trajectory file. |  * ETag - Identifies the version of the content returned (see the operation). <br>  * Cache-Control - private, no-cache: revalidate before reuse. <br>  |
| **304** | Not modified: If-None-Match names the file&#39;s current version. |  * ETag - Identifies the version of the content returned (see the operation). <br>  * Cache-Control - private, no-cache: revalidate before reuse. <br>  |
| **400** | Problem validation-failed: an id in the path is not valid (code invalid-id); the results saved no trajectory (code no-output). |  -  |
| **401** | Problem not-authenticated: a token was sent but is invalid or expired, or this server does not allow anonymous data reads and the caller is anonymous or its login has no linked VCell account. |  * WWW-Authenticate - Bearer <br>  |
| **403** | Problem forbidden: a token was sent for a login linked to more than one VCell account. |  -  |
| **404** | Problem not-found: no such simulation, not one the caller can read, or no such job index. Problem no-results: the simulation has no results for this job yet (it has not run, or has written nothing readable yet). While a run of the simulation is active this can turn into results: ask again later; it does not mean the run failed. |  -  |
| **406** | Problem about:blank: text/plain is not acceptable. |  -  |
| **413** | Problem too-large: the file is longer than one response may carry (export the results instead). Also when a caller who is not signed in (no token, or a login with no linked VCell account) asks for more than this server reads for such callers at once: sign in. |  -  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **429** | Problem too-many-requests: an anonymous caller (no token, or a login with no linked VCell account) is over its share of this server, per client address: a burst of requests, a rate a second or an hour, or a number of requests at once. The limits are this server&#39;s settings (per server instance; heavier requests cost more). The member &#39;reason&#39; says which: rate, hourly or concurrency. Wait Retry-After seconds and retry, or sign in, which removes these limits. |  * Retry-After - Seconds to wait before retrying. <br>  |
| **500** | Problem internal-error: unexpected server error. |  -  |
| **503** | Problem service-unavailable: simulation storage did not answer in time or is busy, or the server is reading too much data now. Retry after the Retry-After header&#39;s seconds. Also when this server&#39;s capacity for anonymous callers is full (sign in, or retry after Retry-After seconds). |  * Retry-After - Seconds to wait before retrying. <br>  |


## getMesh

> org.vcell.api.dto.data.Mesh getMesh(simulationId, jobIndex, meshId, ifNoneMatch)

Get the structure of one mesh of a job&#39;s results

Returns one mesh of a job&#39;s results, as the dataset&#39;s info lists them (meshes): its grid (size, origin, extent, how an element index maps to a position), its volume and membrane regions, and the compartments and membranes they belong to. The per-element tables are separate resources (volume-elements, membrane-elements). Finite volume and moving boundary meshes are served; a Chombo mesh is not (400 unsupported-mesh: its mesh file is chombo-file). Readable by whoever can read the dataset&#39;s info. The ETag is the meshVersion; send it back in If-None-Match to get 304 while the mesh has not changed.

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
| **404** | Problem not-found: no such simulation, not one the caller can read, no such job index, or no such mesh (non-spatial results have none). Problem no-results: the simulation has no results for this job yet (it has not run, or has written nothing readable yet). While a run of the simulation is active this can turn into results: ask again later; it does not mean the run failed. |  -  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **429** | Problem too-many-requests: an anonymous caller (no token, or a login with no linked VCell account) is over its share of this server, per client address: a burst of requests, a rate a second or an hour, or a number of requests at once. The limits are this server&#39;s settings (per server instance; heavier requests cost more). The member &#39;reason&#39; says which: rate, hourly or concurrency. Wait Retry-After seconds and retry, or sign in, which removes these limits. |  * Retry-After - Seconds to wait before retrying. <br>  |
| **500** | Problem internal-error: unexpected server error. |  -  |
| **503** | Problem service-unavailable: simulation storage did not answer in time, or is busy. Retry after the Retry-After header&#39;s seconds. Also when this server&#39;s capacity for anonymous callers is full (sign in, or retry after Retry-After seconds). |  * Retry-After - Seconds to wait before retrying. <br>  |

## getMeshWithHttpInfo

> ApiResponse<org.vcell.api.dto.data.Mesh> getMesh getMeshWithHttpInfo(simulationId, jobIndex, meshId, ifNoneMatch)

Get the structure of one mesh of a job&#39;s results

Returns one mesh of a job&#39;s results, as the dataset&#39;s info lists them (meshes): its grid (size, origin, extent, how an element index maps to a position), its volume and membrane regions, and the compartments and membranes they belong to. The per-element tables are separate resources (volume-elements, membrane-elements). Finite volume and moving boundary meshes are served; a Chombo mesh is not (400 unsupported-mesh: its mesh file is chombo-file). Readable by whoever can read the dataset&#39;s info. The ETag is the meshVersion; send it back in If-None-Match to get 304 while the mesh has not changed.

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
| **404** | Problem not-found: no such simulation, not one the caller can read, no such job index, or no such mesh (non-spatial results have none). Problem no-results: the simulation has no results for this job yet (it has not run, or has written nothing readable yet). While a run of the simulation is active this can turn into results: ask again later; it does not mean the run failed. |  -  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **429** | Problem too-many-requests: an anonymous caller (no token, or a login with no linked VCell account) is over its share of this server, per client address: a burst of requests, a rate a second or an hour, or a number of requests at once. The limits are this server&#39;s settings (per server instance; heavier requests cost more). The member &#39;reason&#39; says which: rate, hourly or concurrency. Wait Retry-After seconds and retry, or sign in, which removes these limits. |  * Retry-After - Seconds to wait before retrying. <br>  |
| **500** | Problem internal-error: unexpected server error. |  -  |
| **503** | Problem service-unavailable: simulation storage did not answer in time, or is busy. Retry after the Retry-After header&#39;s seconds. Also when this server&#39;s capacity for anonymous callers is full (sign in, or retry after Retry-After seconds). |  * Retry-After - Seconds to wait before retrying. <br>  |


## getMeshMembraneElements

> org.vcell.api.dto.data.MeshMembraneElements getMeshMembraneElements(simulationId, jobIndex, meshId, columns, ifNoneMatch)

Get the membrane element table of a mesh

Returns one row per membrane element of a finite volume mesh, in element index order (the index field values use), with the columns named in columns, and only those: inside, outside (the volume elements on either side), region (the membrane region), n0-n3 (neighbouring membrane elements, -1 for none), all int32; area, normalX, normalY, normalZ, centroidX, centroidY, centroidZ, float64, null where the results stored no metrics. A viewer needs inside,outside,region; rebuilding the mesh needs all of them. As an Arrow IPC stream (Accept: application/vnd.apache.arrow.stream; the schema metadata carries vcell.meshId, vcell.meshVersion and vcell.rowCount, which a reader must check) or as JSON, column-major, up to the JSON limit of values, counted as rows times columns (413 above it). Moving boundary and Chombo meshes have no element tables (400 unsupported-mesh). Access, ETag and 304 as for the mesh; the ETag also depends on the columns and the representation. Format: with no Accept header, or JSON and the Arrow stream at equal quality, the answer is JSON. A client that reads Arrow should send Accept: application/vnd.apache.arrow.stream alone (or rank JSON lower, for example application/json;q&#x3D;0.5).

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
| **413** | Problem too-large: the JSON form would have more values than its limit (ask for application/vnd.apache.arrow.stream, or for fewer columns), or the table more rows than one response may carry. Also when a caller who is not signed in (no token, or a login with no linked VCell account) asks for more than this server reads for such callers at once: sign in. |  -  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **429** | Problem too-many-requests: an anonymous caller (no token, or a login with no linked VCell account) is over its share of this server, per client address: a burst of requests, a rate a second or an hour, or a number of requests at once. The limits are this server&#39;s settings (per server instance; heavier requests cost more). The member &#39;reason&#39; says which: rate, hourly or concurrency. Wait Retry-After seconds and retry, or sign in, which removes these limits. |  * Retry-After - Seconds to wait before retrying. <br>  |
| **500** | Problem internal-error: unexpected server error. |  -  |
| **503** | Problem service-unavailable: simulation storage did not answer in time or is busy, or the server is reading too much data now. Retry after the Retry-After header&#39;s seconds. Also when this server&#39;s capacity for anonymous callers is full (sign in, or retry after Retry-After seconds). |  * Retry-After - Seconds to wait before retrying. <br>  |

## getMeshMembraneElementsWithHttpInfo

> ApiResponse<org.vcell.api.dto.data.MeshMembraneElements> getMeshMembraneElements getMeshMembraneElementsWithHttpInfo(simulationId, jobIndex, meshId, columns, ifNoneMatch)

Get the membrane element table of a mesh

Returns one row per membrane element of a finite volume mesh, in element index order (the index field values use), with the columns named in columns, and only those: inside, outside (the volume elements on either side), region (the membrane region), n0-n3 (neighbouring membrane elements, -1 for none), all int32; area, normalX, normalY, normalZ, centroidX, centroidY, centroidZ, float64, null where the results stored no metrics. A viewer needs inside,outside,region; rebuilding the mesh needs all of them. As an Arrow IPC stream (Accept: application/vnd.apache.arrow.stream; the schema metadata carries vcell.meshId, vcell.meshVersion and vcell.rowCount, which a reader must check) or as JSON, column-major, up to the JSON limit of values, counted as rows times columns (413 above it). Moving boundary and Chombo meshes have no element tables (400 unsupported-mesh). Access, ETag and 304 as for the mesh; the ETag also depends on the columns and the representation. Format: with no Accept header, or JSON and the Arrow stream at equal quality, the answer is JSON. A client that reads Arrow should send Accept: application/vnd.apache.arrow.stream alone (or rank JSON lower, for example application/json;q&#x3D;0.5).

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
| **413** | Problem too-large: the JSON form would have more values than its limit (ask for application/vnd.apache.arrow.stream, or for fewer columns), or the table more rows than one response may carry. Also when a caller who is not signed in (no token, or a login with no linked VCell account) asks for more than this server reads for such callers at once: sign in. |  -  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **429** | Problem too-many-requests: an anonymous caller (no token, or a login with no linked VCell account) is over its share of this server, per client address: a burst of requests, a rate a second or an hour, or a number of requests at once. The limits are this server&#39;s settings (per server instance; heavier requests cost more). The member &#39;reason&#39; says which: rate, hourly or concurrency. Wait Retry-After seconds and retry, or sign in, which removes these limits. |  * Retry-After - Seconds to wait before retrying. <br>  |
| **500** | Problem internal-error: unexpected server error. |  -  |
| **503** | Problem service-unavailable: simulation storage did not answer in time or is busy, or the server is reading too much data now. Retry after the Retry-After header&#39;s seconds. Also when this server&#39;s capacity for anonymous callers is full (sign in, or retry after Retry-After seconds). |  * Retry-After - Seconds to wait before retrying. <br>  |


## getMeshVolumeElements

> org.vcell.api.dto.data.MeshVolumeElements getMeshVolumeElements(simulationId, jobIndex, meshId, ifNoneMatch)

Get the volume element table of a mesh

Returns one row per volume element of a finite volume mesh, in element index order (the index field values use): its volume region (column region, int32). As an Arrow IPC stream (Accept: application/vnd.apache.arrow.stream; the schema metadata carries vcell.meshId, vcell.meshVersion and vcell.rowCount, which a reader must check) or as JSON, column-major, up to the JSON limit of values (413 above it). Moving boundary and Chombo meshes have no element tables (400 unsupported-mesh). Access, ETag and 304 as for the mesh; the ETag also depends on the representation. Format: with no Accept header, or JSON and the Arrow stream at equal quality, the answer is JSON. A client that reads Arrow should send Accept: application/vnd.apache.arrow.stream alone (or rank JSON lower, for example application/json;q&#x3D;0.5).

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
| **413** | Problem too-large: the JSON form would have more values than its limit (ask for application/vnd.apache.arrow.stream), or the table more rows than one response may carry. Also when a caller who is not signed in (no token, or a login with no linked VCell account) asks for more than this server reads for such callers at once: sign in. |  -  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **429** | Problem too-many-requests: an anonymous caller (no token, or a login with no linked VCell account) is over its share of this server, per client address: a burst of requests, a rate a second or an hour, or a number of requests at once. The limits are this server&#39;s settings (per server instance; heavier requests cost more). The member &#39;reason&#39; says which: rate, hourly or concurrency. Wait Retry-After seconds and retry, or sign in, which removes these limits. |  * Retry-After - Seconds to wait before retrying. <br>  |
| **500** | Problem internal-error: unexpected server error. |  -  |
| **503** | Problem service-unavailable: simulation storage did not answer in time or is busy, or the server is reading too much data now. Retry after the Retry-After header&#39;s seconds. Also when this server&#39;s capacity for anonymous callers is full (sign in, or retry after Retry-After seconds). |  * Retry-After - Seconds to wait before retrying. <br>  |

## getMeshVolumeElementsWithHttpInfo

> ApiResponse<org.vcell.api.dto.data.MeshVolumeElements> getMeshVolumeElements getMeshVolumeElementsWithHttpInfo(simulationId, jobIndex, meshId, ifNoneMatch)

Get the volume element table of a mesh

Returns one row per volume element of a finite volume mesh, in element index order (the index field values use): its volume region (column region, int32). As an Arrow IPC stream (Accept: application/vnd.apache.arrow.stream; the schema metadata carries vcell.meshId, vcell.meshVersion and vcell.rowCount, which a reader must check) or as JSON, column-major, up to the JSON limit of values (413 above it). Moving boundary and Chombo meshes have no element tables (400 unsupported-mesh). Access, ETag and 304 as for the mesh; the ETag also depends on the representation. Format: with no Accept header, or JSON and the Arrow stream at equal quality, the answer is JSON. A client that reads Arrow should send Accept: application/vnd.apache.arrow.stream alone (or rank JSON lower, for example application/json;q&#x3D;0.5).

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
| **413** | Problem too-large: the JSON form would have more values than its limit (ask for application/vnd.apache.arrow.stream), or the table more rows than one response may carry. Also when a caller who is not signed in (no token, or a login with no linked VCell account) asks for more than this server reads for such callers at once: sign in. |  -  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **429** | Problem too-many-requests: an anonymous caller (no token, or a login with no linked VCell account) is over its share of this server, per client address: a burst of requests, a rate a second or an hour, or a number of requests at once. The limits are this server&#39;s settings (per server instance; heavier requests cost more). The member &#39;reason&#39; says which: rate, hourly or concurrency. Wait Retry-After seconds and retry, or sign in, which removes these limits. |  * Retry-After - Seconds to wait before retrying. <br>  |
| **500** | Problem internal-error: unexpected server error. |  -  |
| **503** | Problem service-unavailable: simulation storage did not answer in time or is busy, or the server is reading too much data now. Retry after the Retry-After header&#39;s seconds. Also when this server&#39;s capacity for anonymous callers is full (sign in, or retry after Retry-After seconds). |  * Retry-After - Seconds to wait before retrying. <br>  |


## getNfsimSpecies

> org.vcell.api.dto.data.NfsimSpecies getNfsimSpecies(simulationId, jobIndex, ifNoneMatch)

Get an NFSim run&#39;s species at its end

**Transitional (RPC-shaped).** Temporary port of RPC D25 &#x60;getNFSimMolecularConfigurations&#x60; for the 2027-01-05 RPC-free desktop cutover; not the final shape of this API. Do not copy this shape or add capabilities to it; see the style guide §0, \&quot;Transitional RPC-shaped operations\&quot;.  Returns the species an NFSim (rule-based) run listed at its end, each with its count, in the order the run listed them. The dataset&#39;s info.outputs.nfsimMolecularConfigurations says whether it has them. Readable by whoever can read the dataset&#39;s info. A list whose file is longer than one response may carry is 413. The ETag depends on the file; send it back in If-None-Match to get 304 while it has not changed.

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
        String ifNoneMatch = "\"51be0f9a2c7d4e18\""; // String | The ETag of a copy the caller already has; 304 if the list has not changed since.
        try {
            org.vcell.api.dto.data.NfsimSpecies result = apiInstance.getNfsimSpecies(simulationId, jobIndex, ifNoneMatch);
            System.out.println(result);
        } catch (ApiException e) {
            System.err.println("Exception when calling SimulationDataApi#getNfsimSpecies");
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
| **ifNoneMatch** | **String**| The ETag of a copy the caller already has; 304 if the list has not changed since. | [optional] |

### Return type

[**org.vcell.api.dto.data.NfsimSpecies**](org.vcell.api.dto.data.NfsimSpecies.md)


### Authorization

[openId](../README.md#openId)

### HTTP request headers

- **Content-Type**: Not defined
- **Accept**: application/json, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
| **200** | The species. |  * ETag - Identifies the version of the content returned (see the operation). <br>  * Cache-Control - private, no-cache: revalidate before reuse. <br>  |
| **304** | Not modified: If-None-Match names the list&#39;s current version. |  * ETag - Identifies the version of the content returned (see the operation). <br>  * Cache-Control - private, no-cache: revalidate before reuse. <br>  |
| **400** | Problem validation-failed: an id in the path is not valid (code invalid-id); the results saved no NFSim species (code no-output). |  -  |
| **401** | Problem not-authenticated: a token was sent but is invalid or expired, or this server does not allow anonymous data reads and the caller is anonymous or its login has no linked VCell account. |  * WWW-Authenticate - Bearer <br>  |
| **403** | Problem forbidden: a token was sent for a login linked to more than one VCell account. |  -  |
| **404** | Problem not-found: no such simulation, not one the caller can read, or no such job index. Problem no-results: the simulation has no results for this job yet (it has not run, or has written nothing readable yet). While a run of the simulation is active this can turn into results: ask again later; it does not mean the run failed. |  -  |
| **406** | Problem about:blank: JSON is not acceptable. |  -  |
| **413** | Problem too-large: the species file is longer than one response may carry. Also when a caller who is not signed in (no token, or a login with no linked VCell account) asks for more than this server reads for such callers at once: sign in. |  -  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **429** | Problem too-many-requests: an anonymous caller (no token, or a login with no linked VCell account) is over its share of this server, per client address: a burst of requests, a rate a second or an hour, or a number of requests at once. The limits are this server&#39;s settings (per server instance; heavier requests cost more). The member &#39;reason&#39; says which: rate, hourly or concurrency. Wait Retry-After seconds and retry, or sign in, which removes these limits. |  * Retry-After - Seconds to wait before retrying. <br>  |
| **500** | Problem internal-error: unexpected server error, such as a species file that cannot be parsed. |  -  |
| **503** | Problem service-unavailable: simulation storage did not answer in time or is busy, or the server is reading too much data now. Retry after the Retry-After header&#39;s seconds. Also when this server&#39;s capacity for anonymous callers is full (sign in, or retry after Retry-After seconds). |  * Retry-After - Seconds to wait before retrying. <br>  |

## getNfsimSpeciesWithHttpInfo

> ApiResponse<org.vcell.api.dto.data.NfsimSpecies> getNfsimSpecies getNfsimSpeciesWithHttpInfo(simulationId, jobIndex, ifNoneMatch)

Get an NFSim run&#39;s species at its end

**Transitional (RPC-shaped).** Temporary port of RPC D25 &#x60;getNFSimMolecularConfigurations&#x60; for the 2027-01-05 RPC-free desktop cutover; not the final shape of this API. Do not copy this shape or add capabilities to it; see the style guide §0, \&quot;Transitional RPC-shaped operations\&quot;.  Returns the species an NFSim (rule-based) run listed at its end, each with its count, in the order the run listed them. The dataset&#39;s info.outputs.nfsimMolecularConfigurations says whether it has them. Readable by whoever can read the dataset&#39;s info. A list whose file is longer than one response may carry is 413. The ETag depends on the file; send it back in If-None-Match to get 304 while it has not changed.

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
        String ifNoneMatch = "\"51be0f9a2c7d4e18\""; // String | The ETag of a copy the caller already has; 304 if the list has not changed since.
        try {
            ApiResponse<org.vcell.api.dto.data.NfsimSpecies> response = apiInstance.getNfsimSpeciesWithHttpInfo(simulationId, jobIndex, ifNoneMatch);
            System.out.println("Status code: " + response.getStatusCode());
            System.out.println("Response headers: " + response.getHeaders());
            System.out.println("Response body: " + response.getData());
        } catch (ApiException e) {
            System.err.println("Exception when calling SimulationDataApi#getNfsimSpecies");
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
| **ifNoneMatch** | **String**| The ETag of a copy the caller already has; 304 if the list has not changed since. | [optional] |

### Return type

ApiResponse<[**org.vcell.api.dto.data.NfsimSpecies**](org.vcell.api.dto.data.NfsimSpecies.md)>


### Authorization

[openId](../README.md#openId)

### HTTP request headers

- **Content-Type**: Not defined
- **Accept**: application/json, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
| **200** | The species. |  * ETag - Identifies the version of the content returned (see the operation). <br>  * Cache-Control - private, no-cache: revalidate before reuse. <br>  |
| **304** | Not modified: If-None-Match names the list&#39;s current version. |  * ETag - Identifies the version of the content returned (see the operation). <br>  * Cache-Control - private, no-cache: revalidate before reuse. <br>  |
| **400** | Problem validation-failed: an id in the path is not valid (code invalid-id); the results saved no NFSim species (code no-output). |  -  |
| **401** | Problem not-authenticated: a token was sent but is invalid or expired, or this server does not allow anonymous data reads and the caller is anonymous or its login has no linked VCell account. |  * WWW-Authenticate - Bearer <br>  |
| **403** | Problem forbidden: a token was sent for a login linked to more than one VCell account. |  -  |
| **404** | Problem not-found: no such simulation, not one the caller can read, or no such job index. Problem no-results: the simulation has no results for this job yet (it has not run, or has written nothing readable yet). While a run of the simulation is active this can turn into results: ask again later; it does not mean the run failed. |  -  |
| **406** | Problem about:blank: JSON is not acceptable. |  -  |
| **413** | Problem too-large: the species file is longer than one response may carry. Also when a caller who is not signed in (no token, or a login with no linked VCell account) asks for more than this server reads for such callers at once: sign in. |  -  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **429** | Problem too-many-requests: an anonymous caller (no token, or a login with no linked VCell account) is over its share of this server, per client address: a burst of requests, a rate a second or an hour, or a number of requests at once. The limits are this server&#39;s settings (per server instance; heavier requests cost more). The member &#39;reason&#39; says which: rate, hourly or concurrency. Wait Retry-After seconds and retry, or sign in, which removes these limits. |  * Retry-After - Seconds to wait before retrying. <br>  |
| **500** | Problem internal-error: unexpected server error, such as a species file that cannot be parsed. |  -  |
| **503** | Problem service-unavailable: simulation storage did not answer in time or is busy, or the server is reading too much data now. Retry after the Retry-After header&#39;s seconds. Also when this server&#39;s capacity for anonymous callers is full (sign in, or retry after Retry-After seconds). |  * Retry-After - Seconds to wait before retrying. <br>  |


## getNonSpatialTable

> org.vcell.api.dto.data.NonSpatialTable getNonSpatialTable(simulationId, jobIndex, table, ifNoneMatch)

Get a table of a job&#39;s non-spatial results

**Transitional (RPC-shaped).** Temporary port of RPC D6 &#x60;getODEData&#x60; and D7 &#x60;getLangevinBatchResultSet&#x60; for the 2027-01-05 RPC-free desktop cutover; not the final shape of this API. Do not copy this shape or add capabilities to it; see the style guide §0, \&quot;Transitional RPC-shaped operations\&quot;.  Returns one table of a job&#39;s non-spatial results (ODE, stochastic, rule-based and Langevin results: the dataset&#39;s info.format is &#39;nonspatial&#39;): &#39;values&#39;, the results table, or a table of a Langevin batch run (&#39;mean&#39;, &#39;min&#39;, &#39;max&#39;, &#39;std-dev&#39;, &#39;cluster-counts&#39;, &#39;cluster-mean&#39;, &#39;cluster-overall&#39;). The dataset&#39;s info.outputs.tables lists the tables it has. Data columns carry their stored values; function columns carry only their expression (of the data columns), which the client evaluates row by row. As an Arrow IPC stream (Accept: application/vnd.apache.arrow.stream; one non-nullable float64 column per data column, in order, with the field metadata vcell.displayName and, for sensitivity columns, vcell.parameterName; the schema metadata carries vcell.table, vcell.tableVersion, vcell.modified, vcell.columns (the JSON list of every column without values) and vcell.rowCount, which a reader must check) or as JSON, up to the JSON limit of values (413 above it). A table with more values than one response may carry is 413: export it instead. Readable by whoever can read the dataset&#39;s info. The ETag depends on the table&#39;s files and the representation; send it back in If-None-Match to get 304 while they have not changed. Format: with no Accept header, or JSON and the Arrow stream at equal quality, the answer is JSON. A client that reads Arrow should send Accept: application/vnd.apache.arrow.stream alone (or rank JSON lower, for example application/json;q&#x3D;0.5).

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
        String table = "values"; // String | The table: 'values', or a Langevin batch table, 'mean', 'min', 'max', 'std-dev', 'cluster-counts', 'cluster-mean', 'cluster-overall'.
        String ifNoneMatch = "\"51be0f9a2c7d4e18\""; // String | The ETag of a copy the caller already has; 304 if the table has not changed since.
        try {
            org.vcell.api.dto.data.NonSpatialTable result = apiInstance.getNonSpatialTable(simulationId, jobIndex, table, ifNoneMatch);
            System.out.println(result);
        } catch (ApiException e) {
            System.err.println("Exception when calling SimulationDataApi#getNonSpatialTable");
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
| **table** | **String**| The table: &#39;values&#39;, or a Langevin batch table, &#39;mean&#39;, &#39;min&#39;, &#39;max&#39;, &#39;std-dev&#39;, &#39;cluster-counts&#39;, &#39;cluster-mean&#39;, &#39;cluster-overall&#39;. | |
| **ifNoneMatch** | **String**| The ETag of a copy the caller already has; 304 if the table has not changed since. | [optional] |

### Return type

[**org.vcell.api.dto.data.NonSpatialTable**](org.vcell.api.dto.data.NonSpatialTable.md)


### Authorization

[openId](../README.md#openId)

### HTTP request headers

- **Content-Type**: Not defined
- **Accept**: application/json, application/vnd.apache.arrow.stream, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
| **200** | The table. |  * ETag - Identifies the version of the content returned (see the operation). <br>  * Cache-Control - private, no-cache: revalidate before reuse. <br>  |
| **304** | Not modified: If-None-Match names the table&#39;s current version. |  * ETag - Identifies the version of the content returned (see the operation). <br>  * Cache-Control - private, no-cache: revalidate before reuse. <br>  |
| **400** | Problem validation-failed: an id in the path is not valid (code invalid-id); the table is not one of the tables named above (code invalid-value); the results are not non-spatial (code not-nonspatial). |  -  |
| **401** | Problem not-authenticated: a token was sent but is invalid or expired, or this server does not allow anonymous data reads and the caller is anonymous or its login has no linked VCell account. |  * WWW-Authenticate - Bearer <br>  |
| **403** | Problem forbidden: a token was sent for a login linked to more than one VCell account. |  -  |
| **404** | Problem not-found: no such simulation, not one the caller can read, no such job index, or a table the dataset does not have (info.outputs.tables lists those it has). Problem no-results: the simulation has no results for this job yet (it has not run, or has written nothing readable yet). While a run of the simulation is active this can turn into results: ask again later; it does not mean the run failed. |  -  |
| **406** | Problem about:blank: neither JSON nor the Arrow stream is acceptable. |  -  |
| **413** | Problem too-large: the JSON form would have more values than its limit (ask for application/vnd.apache.arrow.stream), or the table has more values than one response may carry (export the results instead). Also when a caller who is not signed in (no token, or a login with no linked VCell account) asks for more than this server reads for such callers at once: sign in. |  -  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **429** | Problem too-many-requests: an anonymous caller (no token, or a login with no linked VCell account) is over its share of this server, per client address: a burst of requests, a rate a second or an hour, or a number of requests at once. The limits are this server&#39;s settings (per server instance; heavier requests cost more). The member &#39;reason&#39; says which: rate, hourly or concurrency. Wait Retry-After seconds and retry, or sign in, which removes these limits. |  * Retry-After - Seconds to wait before retrying. <br>  |
| **500** | Problem internal-error: unexpected server error, such as a results file that cannot be read or parsed. |  -  |
| **503** | Problem service-unavailable: simulation storage did not answer in time or is busy, or the server is reading too much data now. Retry after the Retry-After header&#39;s seconds. Also when this server&#39;s capacity for anonymous callers is full (sign in, or retry after Retry-After seconds). |  * Retry-After - Seconds to wait before retrying. <br>  |

## getNonSpatialTableWithHttpInfo

> ApiResponse<org.vcell.api.dto.data.NonSpatialTable> getNonSpatialTable getNonSpatialTableWithHttpInfo(simulationId, jobIndex, table, ifNoneMatch)

Get a table of a job&#39;s non-spatial results

**Transitional (RPC-shaped).** Temporary port of RPC D6 &#x60;getODEData&#x60; and D7 &#x60;getLangevinBatchResultSet&#x60; for the 2027-01-05 RPC-free desktop cutover; not the final shape of this API. Do not copy this shape or add capabilities to it; see the style guide §0, \&quot;Transitional RPC-shaped operations\&quot;.  Returns one table of a job&#39;s non-spatial results (ODE, stochastic, rule-based and Langevin results: the dataset&#39;s info.format is &#39;nonspatial&#39;): &#39;values&#39;, the results table, or a table of a Langevin batch run (&#39;mean&#39;, &#39;min&#39;, &#39;max&#39;, &#39;std-dev&#39;, &#39;cluster-counts&#39;, &#39;cluster-mean&#39;, &#39;cluster-overall&#39;). The dataset&#39;s info.outputs.tables lists the tables it has. Data columns carry their stored values; function columns carry only their expression (of the data columns), which the client evaluates row by row. As an Arrow IPC stream (Accept: application/vnd.apache.arrow.stream; one non-nullable float64 column per data column, in order, with the field metadata vcell.displayName and, for sensitivity columns, vcell.parameterName; the schema metadata carries vcell.table, vcell.tableVersion, vcell.modified, vcell.columns (the JSON list of every column without values) and vcell.rowCount, which a reader must check) or as JSON, up to the JSON limit of values (413 above it). A table with more values than one response may carry is 413: export it instead. Readable by whoever can read the dataset&#39;s info. The ETag depends on the table&#39;s files and the representation; send it back in If-None-Match to get 304 while they have not changed. Format: with no Accept header, or JSON and the Arrow stream at equal quality, the answer is JSON. A client that reads Arrow should send Accept: application/vnd.apache.arrow.stream alone (or rank JSON lower, for example application/json;q&#x3D;0.5).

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
        String table = "values"; // String | The table: 'values', or a Langevin batch table, 'mean', 'min', 'max', 'std-dev', 'cluster-counts', 'cluster-mean', 'cluster-overall'.
        String ifNoneMatch = "\"51be0f9a2c7d4e18\""; // String | The ETag of a copy the caller already has; 304 if the table has not changed since.
        try {
            ApiResponse<org.vcell.api.dto.data.NonSpatialTable> response = apiInstance.getNonSpatialTableWithHttpInfo(simulationId, jobIndex, table, ifNoneMatch);
            System.out.println("Status code: " + response.getStatusCode());
            System.out.println("Response headers: " + response.getHeaders());
            System.out.println("Response body: " + response.getData());
        } catch (ApiException e) {
            System.err.println("Exception when calling SimulationDataApi#getNonSpatialTable");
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
| **table** | **String**| The table: &#39;values&#39;, or a Langevin batch table, &#39;mean&#39;, &#39;min&#39;, &#39;max&#39;, &#39;std-dev&#39;, &#39;cluster-counts&#39;, &#39;cluster-mean&#39;, &#39;cluster-overall&#39;. | |
| **ifNoneMatch** | **String**| The ETag of a copy the caller already has; 304 if the table has not changed since. | [optional] |

### Return type

ApiResponse<[**org.vcell.api.dto.data.NonSpatialTable**](org.vcell.api.dto.data.NonSpatialTable.md)>


### Authorization

[openId](../README.md#openId)

### HTTP request headers

- **Content-Type**: Not defined
- **Accept**: application/json, application/vnd.apache.arrow.stream, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
| **200** | The table. |  * ETag - Identifies the version of the content returned (see the operation). <br>  * Cache-Control - private, no-cache: revalidate before reuse. <br>  |
| **304** | Not modified: If-None-Match names the table&#39;s current version. |  * ETag - Identifies the version of the content returned (see the operation). <br>  * Cache-Control - private, no-cache: revalidate before reuse. <br>  |
| **400** | Problem validation-failed: an id in the path is not valid (code invalid-id); the table is not one of the tables named above (code invalid-value); the results are not non-spatial (code not-nonspatial). |  -  |
| **401** | Problem not-authenticated: a token was sent but is invalid or expired, or this server does not allow anonymous data reads and the caller is anonymous or its login has no linked VCell account. |  * WWW-Authenticate - Bearer <br>  |
| **403** | Problem forbidden: a token was sent for a login linked to more than one VCell account. |  -  |
| **404** | Problem not-found: no such simulation, not one the caller can read, no such job index, or a table the dataset does not have (info.outputs.tables lists those it has). Problem no-results: the simulation has no results for this job yet (it has not run, or has written nothing readable yet). While a run of the simulation is active this can turn into results: ask again later; it does not mean the run failed. |  -  |
| **406** | Problem about:blank: neither JSON nor the Arrow stream is acceptable. |  -  |
| **413** | Problem too-large: the JSON form would have more values than its limit (ask for application/vnd.apache.arrow.stream), or the table has more values than one response may carry (export the results instead). Also when a caller who is not signed in (no token, or a login with no linked VCell account) asks for more than this server reads for such callers at once: sign in. |  -  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **429** | Problem too-many-requests: an anonymous caller (no token, or a login with no linked VCell account) is over its share of this server, per client address: a burst of requests, a rate a second or an hour, or a number of requests at once. The limits are this server&#39;s settings (per server instance; heavier requests cost more). The member &#39;reason&#39; says which: rate, hourly or concurrency. Wait Retry-After seconds and retry, or sign in, which removes these limits. |  * Retry-After - Seconds to wait before retrying. <br>  |
| **500** | Problem internal-error: unexpected server error, such as a results file that cannot be read or parsed. |  -  |
| **503** | Problem service-unavailable: simulation storage did not answer in time or is busy, or the server is reading too much data now. Retry after the Retry-After header&#39;s seconds. Also when this server&#39;s capacity for anonymous callers is full (sign in, or retry after Retry-After seconds). |  * Retry-After - Seconds to wait before retrying. <br>  |


## getParticles

> org.vcell.api.dto.data.Particles getParticles(simulationId, jobIndex, timeIndex, species, ifNoneMatch)

Get the particle positions at one saved time

Returns the positions of the particles at one saved time of a job&#39;s spatial stochastic results (Smoldyn; the dataset&#39;s info.outputs.particles is true), per species: species sorted by name, each one&#39;s positions [x, y, z] in micrometres in the order the results store them; or, with species, only that species (no species at all when it has no particles at that time). As an Arrow IPC stream (Accept: application/vnd.apache.arrow.stream; one row per particle in the same order, columns &#39;species&#39; (dictionary-encoded string), &#39;x&#39;, &#39;y&#39;, &#39;z&#39; (float64); the schema metadata carries vcell.timeIndex, vcell.time, vcell.species when asked for, and vcell.rowCount, which a reader must check) or as JSON, up to the JSON limit of values, 3 a particle (413 above it). Results without particle positions have none here (400). Readable by whoever can read the dataset&#39;s info. The ETag depends on that time&#39;s particle file, the species and the representation; send it back in If-None-Match to get 304 while they have not changed. Saving later times does not change it. Format: with no Accept header, or JSON and the Arrow stream at equal quality, the answer is JSON. A client that reads Arrow should send Accept: application/vnd.apache.arrow.stream alone (or rank JSON lower, for example application/json;q&#x3D;0.5).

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
| **404** | Problem not-found: no such simulation, not one the caller can read, or no such job index. Problem no-results: the simulation has no results for this job yet (it has not run, or has written nothing readable yet). While a run of the simulation is active this can turn into results: ask again later; it does not mean the run failed. |  -  |
| **406** | Problem about:blank: neither JSON nor the Arrow stream is acceptable. |  -  |
| **413** | Problem too-large: the JSON form would have more values than its limit (ask for application/vnd.apache.arrow.stream, or for one species), or the set more particles than one response may carry (export the results instead). Also when a caller who is not signed in (no token, or a login with no linked VCell account) asks for more than this server reads for such callers at once: sign in. |  -  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **429** | Problem too-many-requests: an anonymous caller (no token, or a login with no linked VCell account) is over its share of this server, per client address: a burst of requests, a rate a second or an hour, or a number of requests at once. The limits are this server&#39;s settings (per server instance; heavier requests cost more). The member &#39;reason&#39; says which: rate, hourly or concurrency. Wait Retry-After seconds and retry, or sign in, which removes these limits. |  * Retry-After - Seconds to wait before retrying. <br>  |
| **500** | Problem internal-error: unexpected server error, such as a particle file that cannot be read. |  -  |
| **503** | Problem service-unavailable: simulation storage did not answer in time or is busy, or the server is reading too much data now. Retry after the Retry-After header&#39;s seconds. Also when this server&#39;s capacity for anonymous callers is full (sign in, or retry after Retry-After seconds). |  * Retry-After - Seconds to wait before retrying. <br>  |

## getParticlesWithHttpInfo

> ApiResponse<org.vcell.api.dto.data.Particles> getParticles getParticlesWithHttpInfo(simulationId, jobIndex, timeIndex, species, ifNoneMatch)

Get the particle positions at one saved time

Returns the positions of the particles at one saved time of a job&#39;s spatial stochastic results (Smoldyn; the dataset&#39;s info.outputs.particles is true), per species: species sorted by name, each one&#39;s positions [x, y, z] in micrometres in the order the results store them; or, with species, only that species (no species at all when it has no particles at that time). As an Arrow IPC stream (Accept: application/vnd.apache.arrow.stream; one row per particle in the same order, columns &#39;species&#39; (dictionary-encoded string), &#39;x&#39;, &#39;y&#39;, &#39;z&#39; (float64); the schema metadata carries vcell.timeIndex, vcell.time, vcell.species when asked for, and vcell.rowCount, which a reader must check) or as JSON, up to the JSON limit of values, 3 a particle (413 above it). Results without particle positions have none here (400). Readable by whoever can read the dataset&#39;s info. The ETag depends on that time&#39;s particle file, the species and the representation; send it back in If-None-Match to get 304 while they have not changed. Saving later times does not change it. Format: with no Accept header, or JSON and the Arrow stream at equal quality, the answer is JSON. A client that reads Arrow should send Accept: application/vnd.apache.arrow.stream alone (or rank JSON lower, for example application/json;q&#x3D;0.5).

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
| **404** | Problem not-found: no such simulation, not one the caller can read, or no such job index. Problem no-results: the simulation has no results for this job yet (it has not run, or has written nothing readable yet). While a run of the simulation is active this can turn into results: ask again later; it does not mean the run failed. |  -  |
| **406** | Problem about:blank: neither JSON nor the Arrow stream is acceptable. |  -  |
| **413** | Problem too-large: the JSON form would have more values than its limit (ask for application/vnd.apache.arrow.stream, or for one species), or the set more particles than one response may carry (export the results instead). Also when a caller who is not signed in (no token, or a login with no linked VCell account) asks for more than this server reads for such callers at once: sign in. |  -  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **429** | Problem too-many-requests: an anonymous caller (no token, or a login with no linked VCell account) is over its share of this server, per client address: a burst of requests, a rate a second or an hour, or a number of requests at once. The limits are this server&#39;s settings (per server instance; heavier requests cost more). The member &#39;reason&#39; says which: rate, hourly or concurrency. Wait Retry-After seconds and retry, or sign in, which removes these limits. |  * Retry-After - Seconds to wait before retrying. <br>  |
| **500** | Problem internal-error: unexpected server error, such as a particle file that cannot be read. |  -  |
| **503** | Problem service-unavailable: simulation storage did not answer in time or is busy, or the server is reading too much data now. Retry after the Retry-After header&#39;s seconds. Also when this server&#39;s capacity for anonymous callers is full (sign in, or retry after Retry-After seconds). |  * Retry-After - Seconds to wait before retrying. <br>  |


## getPostProcessingImage

> org.vcell.api.dto.data.PostProcessingImageValues getPostProcessingImage(simulationId, jobIndex, variable, timeIndex, ifNoneMatch)

Get a post-processing image at one post-processing time

**Transitional (RPC-shaped).** Temporary port of RPC D18 &#x60;doDataOperation&#x60; (&#x60;DataProcessingOutputDataValuesOP&#x60;) for the 2027-01-05 RPC-free desktop cutover; not the final shape of this API. Do not copy this shape or add capabilities to it; see the style guide §0, \&quot;Transitional RPC-shaped operations\&quot;.  Returns every pixel&#39;s value of a post-processing image variable at one post-processing time (timeIndex, an index into …/post-processing&#39;s times, not info.times), x fastest, then y, then z, as the desktop&#39;s post-processing viewer reads it. As an Arrow IPC stream (one non-nullable float64 column &#39;value&#39;; schema metadata vcell.variable, vcell.timeIndex, vcell.time, vcell.valuesVersion and vcell.rowCount, which a reader must check) or JSON, up to the JSON limit of values. Readable by whoever can read the dataset&#39;s info. The ETag depends on the post-processing file, the variable, the time and the representation; send it back in If-None-Match to get 304 while they have not changed. Format: with no Accept header, or JSON and the Arrow stream at equal quality, the answer is JSON. A client that reads Arrow should send Accept: application/vnd.apache.arrow.stream alone (or rank JSON lower, for example application/json;q&#x3D;0.5).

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
        String variable = "fluor"; // String | The image variable, as …/post-processing lists it (images[].name).
        Integer timeIndex = 0; // Integer | The post-processing time: an index into …/post-processing's times, from 0.
        String ifNoneMatch = "\"51be0f9a2c7d4e18\""; // String | The ETag of a copy the caller already has; 304 if the values have not changed since.
        try {
            org.vcell.api.dto.data.PostProcessingImageValues result = apiInstance.getPostProcessingImage(simulationId, jobIndex, variable, timeIndex, ifNoneMatch);
            System.out.println(result);
        } catch (ApiException e) {
            System.err.println("Exception when calling SimulationDataApi#getPostProcessingImage");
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
| **variable** | **String**| The image variable, as …/post-processing lists it (images[].name). | |
| **timeIndex** | **Integer**| The post-processing time: an index into …/post-processing&#39;s times, from 0. | |
| **ifNoneMatch** | **String**| The ETag of a copy the caller already has; 304 if the values have not changed since. | [optional] |

### Return type

[**org.vcell.api.dto.data.PostProcessingImageValues**](org.vcell.api.dto.data.PostProcessingImageValues.md)


### Authorization

[openId](../README.md#openId)

### HTTP request headers

- **Content-Type**: Not defined
- **Accept**: application/json, application/vnd.apache.arrow.stream, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
| **200** | The image&#39;s values. |  * ETag - Identifies the version of the content returned (see the operation). <br>  * Cache-Control - private, no-cache: revalidate before reuse. <br>  |
| **304** | Not modified: If-None-Match names the values&#39; current version. |  * ETag - Identifies the version of the content returned (see the operation). <br>  * Cache-Control - private, no-cache: revalidate before reuse. <br>  |
| **400** | Problem validation-failed: an id in the path is not valid (code invalid-id); timeIndex is missing (code required), not a whole number or sent more than once (code invalid-value), or not an index into the post-processing times (code out-of-range); the variable is not an image of the post-processing results (code unknown-name). The dataset has no post-processing results (code no-output; info.outputs.postProcessing says whether it does). |  -  |
| **401** | Problem not-authenticated: a token was sent but is invalid or expired, or this server does not allow anonymous data reads and the caller is anonymous or its login has no linked VCell account. |  * WWW-Authenticate - Bearer <br>  |
| **403** | Problem forbidden: a token was sent for a login linked to more than one VCell account. |  -  |
| **404** | Problem not-found: no such simulation, not one the caller can read, or no such job index. Problem no-results: the simulation has no results for this job yet (it has not run, or has written nothing readable yet). While a run of the simulation is active this can turn into results: ask again later; it does not mean the run failed. Also 404 not-found when this server does not serve post-processing results (the capabilities list data.post-processing when it does). |  -  |
| **406** | Problem about:blank: neither JSON nor the Arrow stream is acceptable. |  -  |
| **413** | Problem too-large: the image has more values than one response may carry (export the results instead), or the JSON form would be over its limit (ask for application/vnd.apache.arrow.stream). Also when a caller who is not signed in (no token, or a login with no linked VCell account) asks for more than this server reads for such callers at once: sign in. |  -  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **429** | Problem too-many-requests: an anonymous caller (no token, or a login with no linked VCell account) is over its share of this server, per client address: a burst of requests, a rate a second or an hour, or a number of requests at once. The limits are this server&#39;s settings (per server instance; heavier requests cost more). The member &#39;reason&#39; says which: rate, hourly or concurrency. Wait Retry-After seconds and retry, or sign in, which removes these limits. |  * Retry-After - Seconds to wait before retrying. <br>  |
| **500** | Problem internal-error: unexpected server error, such as a post-processing file that cannot be read. |  -  |
| **503** | Problem service-unavailable: simulation storage did not answer in time or is busy, or the server is reading too much data now. Retry after the Retry-After header&#39;s seconds. Also when this server&#39;s capacity for anonymous callers is full (sign in, or retry after Retry-After seconds). |  * Retry-After - Seconds to wait before retrying. <br>  |

## getPostProcessingImageWithHttpInfo

> ApiResponse<org.vcell.api.dto.data.PostProcessingImageValues> getPostProcessingImage getPostProcessingImageWithHttpInfo(simulationId, jobIndex, variable, timeIndex, ifNoneMatch)

Get a post-processing image at one post-processing time

**Transitional (RPC-shaped).** Temporary port of RPC D18 &#x60;doDataOperation&#x60; (&#x60;DataProcessingOutputDataValuesOP&#x60;) for the 2027-01-05 RPC-free desktop cutover; not the final shape of this API. Do not copy this shape or add capabilities to it; see the style guide §0, \&quot;Transitional RPC-shaped operations\&quot;.  Returns every pixel&#39;s value of a post-processing image variable at one post-processing time (timeIndex, an index into …/post-processing&#39;s times, not info.times), x fastest, then y, then z, as the desktop&#39;s post-processing viewer reads it. As an Arrow IPC stream (one non-nullable float64 column &#39;value&#39;; schema metadata vcell.variable, vcell.timeIndex, vcell.time, vcell.valuesVersion and vcell.rowCount, which a reader must check) or JSON, up to the JSON limit of values. Readable by whoever can read the dataset&#39;s info. The ETag depends on the post-processing file, the variable, the time and the representation; send it back in If-None-Match to get 304 while they have not changed. Format: with no Accept header, or JSON and the Arrow stream at equal quality, the answer is JSON. A client that reads Arrow should send Accept: application/vnd.apache.arrow.stream alone (or rank JSON lower, for example application/json;q&#x3D;0.5).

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
        String variable = "fluor"; // String | The image variable, as …/post-processing lists it (images[].name).
        Integer timeIndex = 0; // Integer | The post-processing time: an index into …/post-processing's times, from 0.
        String ifNoneMatch = "\"51be0f9a2c7d4e18\""; // String | The ETag of a copy the caller already has; 304 if the values have not changed since.
        try {
            ApiResponse<org.vcell.api.dto.data.PostProcessingImageValues> response = apiInstance.getPostProcessingImageWithHttpInfo(simulationId, jobIndex, variable, timeIndex, ifNoneMatch);
            System.out.println("Status code: " + response.getStatusCode());
            System.out.println("Response headers: " + response.getHeaders());
            System.out.println("Response body: " + response.getData());
        } catch (ApiException e) {
            System.err.println("Exception when calling SimulationDataApi#getPostProcessingImage");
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
| **variable** | **String**| The image variable, as …/post-processing lists it (images[].name). | |
| **timeIndex** | **Integer**| The post-processing time: an index into …/post-processing&#39;s times, from 0. | |
| **ifNoneMatch** | **String**| The ETag of a copy the caller already has; 304 if the values have not changed since. | [optional] |

### Return type

ApiResponse<[**org.vcell.api.dto.data.PostProcessingImageValues**](org.vcell.api.dto.data.PostProcessingImageValues.md)>


### Authorization

[openId](../README.md#openId)

### HTTP request headers

- **Content-Type**: Not defined
- **Accept**: application/json, application/vnd.apache.arrow.stream, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
| **200** | The image&#39;s values. |  * ETag - Identifies the version of the content returned (see the operation). <br>  * Cache-Control - private, no-cache: revalidate before reuse. <br>  |
| **304** | Not modified: If-None-Match names the values&#39; current version. |  * ETag - Identifies the version of the content returned (see the operation). <br>  * Cache-Control - private, no-cache: revalidate before reuse. <br>  |
| **400** | Problem validation-failed: an id in the path is not valid (code invalid-id); timeIndex is missing (code required), not a whole number or sent more than once (code invalid-value), or not an index into the post-processing times (code out-of-range); the variable is not an image of the post-processing results (code unknown-name). The dataset has no post-processing results (code no-output; info.outputs.postProcessing says whether it does). |  -  |
| **401** | Problem not-authenticated: a token was sent but is invalid or expired, or this server does not allow anonymous data reads and the caller is anonymous or its login has no linked VCell account. |  * WWW-Authenticate - Bearer <br>  |
| **403** | Problem forbidden: a token was sent for a login linked to more than one VCell account. |  -  |
| **404** | Problem not-found: no such simulation, not one the caller can read, or no such job index. Problem no-results: the simulation has no results for this job yet (it has not run, or has written nothing readable yet). While a run of the simulation is active this can turn into results: ask again later; it does not mean the run failed. Also 404 not-found when this server does not serve post-processing results (the capabilities list data.post-processing when it does). |  -  |
| **406** | Problem about:blank: neither JSON nor the Arrow stream is acceptable. |  -  |
| **413** | Problem too-large: the image has more values than one response may carry (export the results instead), or the JSON form would be over its limit (ask for application/vnd.apache.arrow.stream). Also when a caller who is not signed in (no token, or a login with no linked VCell account) asks for more than this server reads for such callers at once: sign in. |  -  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **429** | Problem too-many-requests: an anonymous caller (no token, or a login with no linked VCell account) is over its share of this server, per client address: a burst of requests, a rate a second or an hour, or a number of requests at once. The limits are this server&#39;s settings (per server instance; heavier requests cost more). The member &#39;reason&#39; says which: rate, hourly or concurrency. Wait Retry-After seconds and retry, or sign in, which removes these limits. |  * Retry-After - Seconds to wait before retrying. <br>  |
| **500** | Problem internal-error: unexpected server error, such as a post-processing file that cannot be read. |  -  |
| **503** | Problem service-unavailable: simulation storage did not answer in time or is busy, or the server is reading too much data now. Retry after the Retry-After header&#39;s seconds. Also when this server&#39;s capacity for anonymous callers is full (sign in, or retry after Retry-After seconds). |  * Retry-After - Seconds to wait before retrying. <br>  |


## getPostProcessingInfo

> org.vcell.api.dto.data.PostProcessingInfo getPostProcessingInfo(simulationId, jobIndex, statisticsFromTimeIndex, ifNoneMatch)

Get a job&#39;s post-processing results: times, statistics, images

**Transitional (RPC-shaped).** Temporary port of RPC D18 &#x60;doDataOperation&#x60; (&#x60;DataProcessingOutputInfoOP&#x60;) for the 2027-01-05 RPC-free desktop cutover; not the final shape of this API. Do not copy this shape or add capabilities to it; see the style guide §0, \&quot;Transitional RPC-shaped operations\&quot;.  Returns the post-processing results a run saved (info.outputs.postProcessing is true): the post-processing times, every statistic channel with its value at each of those times, and each image variable&#39;s grid (sizes, origin, extent). The post-processing times can differ from info.times; the images and time series of the post-processing results are indexed by these. Readable by whoever can read the dataset&#39;s info. The ETag depends on the post-processing file; send it back in If-None-Match to get 304 while it has not changed. Statistics too many for one response are read a page at a time with statisticsFromTimeIndex.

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
        Integer statisticsFromTimeIndex = 0; // Integer | Optional. The statistics' values start at this post-processing time index and carry as many whole times as fit in one response: every statistic has the same number n of values, those of times from to from + n - 1, so the next page starts at from + n; check that every page has the same postProcessingVersion (the results did not change between pages). At or past the last time, the statistics' names and units without values (the times and images alone). Absent: every value, or 413 if they do not fit.
        String ifNoneMatch = "\"51be0f9a2c7d4e18\""; // String | The ETag of a copy the caller already has; 304 if it has not changed since.
        try {
            org.vcell.api.dto.data.PostProcessingInfo result = apiInstance.getPostProcessingInfo(simulationId, jobIndex, statisticsFromTimeIndex, ifNoneMatch);
            System.out.println(result);
        } catch (ApiException e) {
            System.err.println("Exception when calling SimulationDataApi#getPostProcessingInfo");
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
| **statisticsFromTimeIndex** | **Integer**| Optional. The statistics&#39; values start at this post-processing time index and carry as many whole times as fit in one response: every statistic has the same number n of values, those of times from to from + n - 1, so the next page starts at from + n; check that every page has the same postProcessingVersion (the results did not change between pages). At or past the last time, the statistics&#39; names and units without values (the times and images alone). Absent: every value, or 413 if they do not fit. | [optional] |
| **ifNoneMatch** | **String**| The ETag of a copy the caller already has; 304 if it has not changed since. | [optional] |

### Return type

[**org.vcell.api.dto.data.PostProcessingInfo**](org.vcell.api.dto.data.PostProcessingInfo.md)


### Authorization

[openId](../README.md#openId)

### HTTP request headers

- **Content-Type**: Not defined
- **Accept**: application/json, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
| **200** | The post-processing results&#39; catalogue. |  * ETag - Identifies the version of the content returned (see the operation). <br>  * Cache-Control - private, no-cache: revalidate before reuse. <br>  |
| **304** | Not modified: If-None-Match names the current version. |  * ETag - Identifies the version of the content returned (see the operation). <br>  * Cache-Control - private, no-cache: revalidate before reuse. <br>  |
| **400** | Problem validation-failed: an id in the path is not valid (code invalid-id); statisticsFromTimeIndex is repeated or not a whole number from 0 (code invalid-value). The dataset has no post-processing results (code no-output; info.outputs.postProcessing says whether it does). |  -  |
| **401** | Problem not-authenticated: a token was sent but is invalid or expired, or this server does not allow anonymous data reads and the caller is anonymous or its login has no linked VCell account. |  * WWW-Authenticate - Bearer <br>  |
| **403** | Problem forbidden: a token was sent for a login linked to more than one VCell account. |  -  |
| **404** | Problem not-found: no such simulation, not one the caller can read, or no such job index. Problem no-results: the simulation has no results for this job yet (it has not run, or has written nothing readable yet). While a run of the simulation is active this can turn into results: ask again later; it does not mean the run failed. Also 404 not-found when this server does not serve post-processing results (the capabilities list data.post-processing when it does). |  -  |
| **406** | Problem about:blank: JSON is not acceptable. |  -  |
| **413** | Problem too-large: without statisticsFromTimeIndex, the statistics have more values than the JSON limit (ask for them a page at a time); with it, more statistics than the limit at a single time (export the results instead). Also when a caller who is not signed in (no token, or a login with no linked VCell account) asks for more than this server reads for such callers at once: sign in. |  -  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **429** | Problem too-many-requests: an anonymous caller (no token, or a login with no linked VCell account) is over its share of this server, per client address: a burst of requests, a rate a second or an hour, or a number of requests at once. The limits are this server&#39;s settings (per server instance; heavier requests cost more). The member &#39;reason&#39; says which: rate, hourly or concurrency. Wait Retry-After seconds and retry, or sign in, which removes these limits. |  * Retry-After - Seconds to wait before retrying. <br>  |
| **500** | Problem internal-error: unexpected server error, such as a post-processing file that cannot be read. |  -  |
| **503** | Problem service-unavailable: simulation storage did not answer in time or is busy, or the server is reading too much data now. Retry after the Retry-After header&#39;s seconds. Also when this server&#39;s capacity for anonymous callers is full (sign in, or retry after Retry-After seconds). |  * Retry-After - Seconds to wait before retrying. <br>  |

## getPostProcessingInfoWithHttpInfo

> ApiResponse<org.vcell.api.dto.data.PostProcessingInfo> getPostProcessingInfo getPostProcessingInfoWithHttpInfo(simulationId, jobIndex, statisticsFromTimeIndex, ifNoneMatch)

Get a job&#39;s post-processing results: times, statistics, images

**Transitional (RPC-shaped).** Temporary port of RPC D18 &#x60;doDataOperation&#x60; (&#x60;DataProcessingOutputInfoOP&#x60;) for the 2027-01-05 RPC-free desktop cutover; not the final shape of this API. Do not copy this shape or add capabilities to it; see the style guide §0, \&quot;Transitional RPC-shaped operations\&quot;.  Returns the post-processing results a run saved (info.outputs.postProcessing is true): the post-processing times, every statistic channel with its value at each of those times, and each image variable&#39;s grid (sizes, origin, extent). The post-processing times can differ from info.times; the images and time series of the post-processing results are indexed by these. Readable by whoever can read the dataset&#39;s info. The ETag depends on the post-processing file; send it back in If-None-Match to get 304 while it has not changed. Statistics too many for one response are read a page at a time with statisticsFromTimeIndex.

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
        Integer statisticsFromTimeIndex = 0; // Integer | Optional. The statistics' values start at this post-processing time index and carry as many whole times as fit in one response: every statistic has the same number n of values, those of times from to from + n - 1, so the next page starts at from + n; check that every page has the same postProcessingVersion (the results did not change between pages). At or past the last time, the statistics' names and units without values (the times and images alone). Absent: every value, or 413 if they do not fit.
        String ifNoneMatch = "\"51be0f9a2c7d4e18\""; // String | The ETag of a copy the caller already has; 304 if it has not changed since.
        try {
            ApiResponse<org.vcell.api.dto.data.PostProcessingInfo> response = apiInstance.getPostProcessingInfoWithHttpInfo(simulationId, jobIndex, statisticsFromTimeIndex, ifNoneMatch);
            System.out.println("Status code: " + response.getStatusCode());
            System.out.println("Response headers: " + response.getHeaders());
            System.out.println("Response body: " + response.getData());
        } catch (ApiException e) {
            System.err.println("Exception when calling SimulationDataApi#getPostProcessingInfo");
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
| **statisticsFromTimeIndex** | **Integer**| Optional. The statistics&#39; values start at this post-processing time index and carry as many whole times as fit in one response: every statistic has the same number n of values, those of times from to from + n - 1, so the next page starts at from + n; check that every page has the same postProcessingVersion (the results did not change between pages). At or past the last time, the statistics&#39; names and units without values (the times and images alone). Absent: every value, or 413 if they do not fit. | [optional] |
| **ifNoneMatch** | **String**| The ETag of a copy the caller already has; 304 if it has not changed since. | [optional] |

### Return type

ApiResponse<[**org.vcell.api.dto.data.PostProcessingInfo**](org.vcell.api.dto.data.PostProcessingInfo.md)>


### Authorization

[openId](../README.md#openId)

### HTTP request headers

- **Content-Type**: Not defined
- **Accept**: application/json, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
| **200** | The post-processing results&#39; catalogue. |  * ETag - Identifies the version of the content returned (see the operation). <br>  * Cache-Control - private, no-cache: revalidate before reuse. <br>  |
| **304** | Not modified: If-None-Match names the current version. |  * ETag - Identifies the version of the content returned (see the operation). <br>  * Cache-Control - private, no-cache: revalidate before reuse. <br>  |
| **400** | Problem validation-failed: an id in the path is not valid (code invalid-id); statisticsFromTimeIndex is repeated or not a whole number from 0 (code invalid-value). The dataset has no post-processing results (code no-output; info.outputs.postProcessing says whether it does). |  -  |
| **401** | Problem not-authenticated: a token was sent but is invalid or expired, or this server does not allow anonymous data reads and the caller is anonymous or its login has no linked VCell account. |  * WWW-Authenticate - Bearer <br>  |
| **403** | Problem forbidden: a token was sent for a login linked to more than one VCell account. |  -  |
| **404** | Problem not-found: no such simulation, not one the caller can read, or no such job index. Problem no-results: the simulation has no results for this job yet (it has not run, or has written nothing readable yet). While a run of the simulation is active this can turn into results: ask again later; it does not mean the run failed. Also 404 not-found when this server does not serve post-processing results (the capabilities list data.post-processing when it does). |  -  |
| **406** | Problem about:blank: JSON is not acceptable. |  -  |
| **413** | Problem too-large: without statisticsFromTimeIndex, the statistics have more values than the JSON limit (ask for them a page at a time); with it, more statistics than the limit at a single time (export the results instead). Also when a caller who is not signed in (no token, or a login with no linked VCell account) asks for more than this server reads for such callers at once: sign in. |  -  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **429** | Problem too-many-requests: an anonymous caller (no token, or a login with no linked VCell account) is over its share of this server, per client address: a burst of requests, a rate a second or an hour, or a number of requests at once. The limits are this server&#39;s settings (per server instance; heavier requests cost more). The member &#39;reason&#39; says which: rate, hourly or concurrency. Wait Retry-After seconds and retry, or sign in, which removes these limits. |  * Retry-After - Seconds to wait before retrying. <br>  |
| **500** | Problem internal-error: unexpected server error, such as a post-processing file that cannot be read. |  -  |
| **503** | Problem service-unavailable: simulation storage did not answer in time or is busy, or the server is reading too much data now. Retry after the Retry-After header&#39;s seconds. Also when this server&#39;s capacity for anonymous callers is full (sign in, or retry after Retry-After seconds). |  * Retry-After - Seconds to wait before retrying. <br>  |


## getVtuFieldValues

> org.vcell.api.dto.data.VtuFieldValues getVtuFieldValues(simulationId, jobIndex, domain, timeIndex, variable, ifNoneMatch)

Get the values of one VTU variable at one saved time

**Transitional (RPC-shaped).** Temporary port of RPC D22 &#x60;getVtuMeshData&#x60; for the 2027-01-05 RPC-free desktop cutover; not the final shape of this API. Do not copy this shape or add capabilities to it; see the style guide §0, \&quot;Transitional RPC-shaped operations\&quot;.  Returns the values of one variable of a job&#39;s VTU meshes at one saved time, one per cell (or point) of the variable&#39;s VTU mesh, in the mesh&#39;s order, as the desktop&#39;s 3D viewer reads them. The variable is named by its name and domain, as getVtuVariables lists it; functions stored with the results are evaluated on the server. A value is missing (null in JSON, a cleared validity bit in Arrow) where the results stored none. As an Arrow IPC stream (one float64 column &#39;value&#39;; the schema metadata carries vcell.variable, vcell.domain, vcell.timeIndex, vcell.time, vcell.valuesVersion and vcell.rowCount, which a reader must check) or as JSON, up to the JSON limit of values (413 above it). Only results with VTU meshes, as the dataset&#39;s info.outputs.vtu says: Chombo results saved in Chombo&#39;s format, and moving boundary results (finite volume results have the mesh endpoints instead, and Chombo results saved only in VCell&#39;s format the field values and the Chombo mesh file); others are 400 unsupported-format. Readable by whoever can read the dataset&#39;s info. The ETag is the valuesVersion, which also depends on the representation; send it back in If-None-Match to get 304 while the values have not changed. Format: with no Accept header, or JSON and the Arrow stream at equal quality, the answer is JSON. A client that reads Arrow should send Accept: application/vnd.apache.arrow.stream alone (or rank JSON lower, for example application/json;q&#x3D;0.5).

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
        String domain = "subdomain1"; // String | The variable's VTU domain, as getVtuVariables lists it.
        Integer timeIndex = 0; // Integer | The saved time: an index into the dataset's info.times, from 0.
        String variable = "C_cyt"; // String | The variable's name, as getVtuVariables lists it.
        String ifNoneMatch = "\"51be0f9a2c7d4e18\""; // String | The ETag of a copy the caller already has; 304 if the values have not changed since.
        try {
            org.vcell.api.dto.data.VtuFieldValues result = apiInstance.getVtuFieldValues(simulationId, jobIndex, domain, timeIndex, variable, ifNoneMatch);
            System.out.println(result);
        } catch (ApiException e) {
            System.err.println("Exception when calling SimulationDataApi#getVtuFieldValues");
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
| **domain** | **String**| The variable&#39;s VTU domain, as getVtuVariables lists it. | |
| **timeIndex** | **Integer**| The saved time: an index into the dataset&#39;s info.times, from 0. | |
| **variable** | **String**| The variable&#39;s name, as getVtuVariables lists it. | |
| **ifNoneMatch** | **String**| The ETag of a copy the caller already has; 304 if the values have not changed since. | [optional] |

### Return type

[**org.vcell.api.dto.data.VtuFieldValues**](org.vcell.api.dto.data.VtuFieldValues.md)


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
| **400** | Problem validation-failed: an id in the path is not valid (code invalid-id); variable, domain or timeIndex is missing (code required); timeIndex is not a whole number, or a parameter is sent more than once (code invalid-value); timeIndex is not an index into the dataset&#39;s times (code out-of-range); getVtuVariables lists no such variable in that domain (code unknown-name); the results have no VTU values of the variable (code unsupported-variable); the results have no VTU meshes (info.outputs.vtu is false; code unsupported-format). |  -  |
| **401** | Problem not-authenticated: a token was sent but is invalid or expired, or this server does not allow anonymous data reads and the caller is anonymous or its login has no linked VCell account. |  * WWW-Authenticate - Bearer <br>  |
| **403** | Problem forbidden: a token was sent for a login linked to more than one VCell account. |  -  |
| **404** | Problem not-found: no such simulation, not one the caller can read, or no such job index. Problem no-results: the simulation has no results for this job yet (it has not run, or has written nothing readable yet). While a run of the simulation is active this can turn into results: ask again later; it does not mean the run failed. |  -  |
| **406** | Problem about:blank: neither JSON nor the Arrow stream is acceptable. |  -  |
| **413** | Problem too-large: the JSON form would have more values than its limit (ask for application/vnd.apache.arrow.stream), or the variable more values than one response may carry. Also when a caller who is not signed in (no token, or a login with no linked VCell account) asks for more than this server reads for such callers at once: sign in. |  -  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **429** | Problem too-many-requests: an anonymous caller (no token, or a login with no linked VCell account) is over its share of this server, per client address: a burst of requests, a rate a second or an hour, or a number of requests at once. The limits are this server&#39;s settings (per server instance; heavier requests cost more). The member &#39;reason&#39; says which: rate, hourly or concurrency. Wait Retry-After seconds and retry, or sign in, which removes these limits. |  * Retry-After - Seconds to wait before retrying. <br>  |
| **500** | Problem internal-error: unexpected server error, such as values that cannot be read or a stored function that cannot be evaluated. |  -  |
| **503** | Problem service-unavailable: simulation storage did not answer in time or is busy, or the server is reading too much data now. Retry after the Retry-After header&#39;s seconds. Also when this server&#39;s capacity for anonymous callers is full (sign in, or retry after Retry-After seconds). |  * Retry-After - Seconds to wait before retrying. <br>  |

## getVtuFieldValuesWithHttpInfo

> ApiResponse<org.vcell.api.dto.data.VtuFieldValues> getVtuFieldValues getVtuFieldValuesWithHttpInfo(simulationId, jobIndex, domain, timeIndex, variable, ifNoneMatch)

Get the values of one VTU variable at one saved time

**Transitional (RPC-shaped).** Temporary port of RPC D22 &#x60;getVtuMeshData&#x60; for the 2027-01-05 RPC-free desktop cutover; not the final shape of this API. Do not copy this shape or add capabilities to it; see the style guide §0, \&quot;Transitional RPC-shaped operations\&quot;.  Returns the values of one variable of a job&#39;s VTU meshes at one saved time, one per cell (or point) of the variable&#39;s VTU mesh, in the mesh&#39;s order, as the desktop&#39;s 3D viewer reads them. The variable is named by its name and domain, as getVtuVariables lists it; functions stored with the results are evaluated on the server. A value is missing (null in JSON, a cleared validity bit in Arrow) where the results stored none. As an Arrow IPC stream (one float64 column &#39;value&#39;; the schema metadata carries vcell.variable, vcell.domain, vcell.timeIndex, vcell.time, vcell.valuesVersion and vcell.rowCount, which a reader must check) or as JSON, up to the JSON limit of values (413 above it). Only results with VTU meshes, as the dataset&#39;s info.outputs.vtu says: Chombo results saved in Chombo&#39;s format, and moving boundary results (finite volume results have the mesh endpoints instead, and Chombo results saved only in VCell&#39;s format the field values and the Chombo mesh file); others are 400 unsupported-format. Readable by whoever can read the dataset&#39;s info. The ETag is the valuesVersion, which also depends on the representation; send it back in If-None-Match to get 304 while the values have not changed. Format: with no Accept header, or JSON and the Arrow stream at equal quality, the answer is JSON. A client that reads Arrow should send Accept: application/vnd.apache.arrow.stream alone (or rank JSON lower, for example application/json;q&#x3D;0.5).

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
        String domain = "subdomain1"; // String | The variable's VTU domain, as getVtuVariables lists it.
        Integer timeIndex = 0; // Integer | The saved time: an index into the dataset's info.times, from 0.
        String variable = "C_cyt"; // String | The variable's name, as getVtuVariables lists it.
        String ifNoneMatch = "\"51be0f9a2c7d4e18\""; // String | The ETag of a copy the caller already has; 304 if the values have not changed since.
        try {
            ApiResponse<org.vcell.api.dto.data.VtuFieldValues> response = apiInstance.getVtuFieldValuesWithHttpInfo(simulationId, jobIndex, domain, timeIndex, variable, ifNoneMatch);
            System.out.println("Status code: " + response.getStatusCode());
            System.out.println("Response headers: " + response.getHeaders());
            System.out.println("Response body: " + response.getData());
        } catch (ApiException e) {
            System.err.println("Exception when calling SimulationDataApi#getVtuFieldValues");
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
| **domain** | **String**| The variable&#39;s VTU domain, as getVtuVariables lists it. | |
| **timeIndex** | **Integer**| The saved time: an index into the dataset&#39;s info.times, from 0. | |
| **variable** | **String**| The variable&#39;s name, as getVtuVariables lists it. | |
| **ifNoneMatch** | **String**| The ETag of a copy the caller already has; 304 if the values have not changed since. | [optional] |

### Return type

ApiResponse<[**org.vcell.api.dto.data.VtuFieldValues**](org.vcell.api.dto.data.VtuFieldValues.md)>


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
| **400** | Problem validation-failed: an id in the path is not valid (code invalid-id); variable, domain or timeIndex is missing (code required); timeIndex is not a whole number, or a parameter is sent more than once (code invalid-value); timeIndex is not an index into the dataset&#39;s times (code out-of-range); getVtuVariables lists no such variable in that domain (code unknown-name); the results have no VTU values of the variable (code unsupported-variable); the results have no VTU meshes (info.outputs.vtu is false; code unsupported-format). |  -  |
| **401** | Problem not-authenticated: a token was sent but is invalid or expired, or this server does not allow anonymous data reads and the caller is anonymous or its login has no linked VCell account. |  * WWW-Authenticate - Bearer <br>  |
| **403** | Problem forbidden: a token was sent for a login linked to more than one VCell account. |  -  |
| **404** | Problem not-found: no such simulation, not one the caller can read, or no such job index. Problem no-results: the simulation has no results for this job yet (it has not run, or has written nothing readable yet). While a run of the simulation is active this can turn into results: ask again later; it does not mean the run failed. |  -  |
| **406** | Problem about:blank: neither JSON nor the Arrow stream is acceptable. |  -  |
| **413** | Problem too-large: the JSON form would have more values than its limit (ask for application/vnd.apache.arrow.stream), or the variable more values than one response may carry. Also when a caller who is not signed in (no token, or a login with no linked VCell account) asks for more than this server reads for such callers at once: sign in. |  -  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **429** | Problem too-many-requests: an anonymous caller (no token, or a login with no linked VCell account) is over its share of this server, per client address: a burst of requests, a rate a second or an hour, or a number of requests at once. The limits are this server&#39;s settings (per server instance; heavier requests cost more). The member &#39;reason&#39; says which: rate, hourly or concurrency. Wait Retry-After seconds and retry, or sign in, which removes these limits. |  * Retry-After - Seconds to wait before retrying. <br>  |
| **500** | Problem internal-error: unexpected server error, such as values that cannot be read or a stored function that cannot be evaluated. |  -  |
| **503** | Problem service-unavailable: simulation storage did not answer in time or is busy, or the server is reading too much data now. Retry after the Retry-After header&#39;s seconds. Also when this server&#39;s capacity for anonymous callers is full (sign in, or retry after Retry-After seconds). |  * Retry-After - Seconds to wait before retrying. <br>  |


## getVtuMeshes

> org.vcell.api.dto.data.VtuMeshes getVtuMeshes(simulationId, jobIndex, timeIndex, ifNoneMatch)

Get a job&#39;s VTU meshes at one saved time

**Transitional (RPC-shaped).** Temporary port of RPC D21 &#x60;getEmptyVtuMeshFiles&#x60; for the 2027-01-05 RPC-free desktop cutover; not the final shape of this API. Do not copy this shape or add capabilities to it; see the style guide §0, \&quot;Transitional RPC-shaped operations\&quot;.  Returns the VTU meshes of one saved time of a job&#39;s results, one per VTU domain, as the desktop&#39;s 3D viewer reads them: as an Arrow IPC stream (Accept: application/vnd.apache.arrow.stream; one row per domain, with columns &#39;domain&#39; (string), &#39;time&#39; (float64) and &#39;content&#39; (binary, the VTU file&#39;s bytes unchanged); the schema metadata carries vcell.timeIndex, vcell.meshVersion and vcell.rowCount, which a reader must check) or as JSON (the files in base64), up to the JSON limit of bytes (413 above it). Chombo results have one mesh, at time index 0; moving boundary results one per saved time. The server writes the VTU files on first use, into its own scratch space, never into the results. Only results with VTU meshes, as the dataset&#39;s info.outputs.vtu says: Chombo results saved in Chombo&#39;s format, and moving boundary results (finite volume results have the mesh endpoints instead, and Chombo results saved only in VCell&#39;s format the field values and the Chombo mesh file); others are 400 unsupported-format. Readable by whoever can read the dataset&#39;s info. The ETag depends on the meshVersion and the representation; send it back in If-None-Match to get 304 while the mesh has not changed. Format: with no Accept header, or JSON and the Arrow stream at equal quality, the answer is JSON. A client that reads Arrow should send Accept: application/vnd.apache.arrow.stream alone (or rank JSON lower, for example application/json;q&#x3D;0.5).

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
        Integer timeIndex = 0; // Integer | The saved time: an index into the dataset's info.times, from 0 (only 0 for Chombo results).
        String ifNoneMatch = "\"51be0f9a2c7d4e18\""; // String | The ETag of a copy the caller already has; 304 if the meshes have not changed since.
        try {
            org.vcell.api.dto.data.VtuMeshes result = apiInstance.getVtuMeshes(simulationId, jobIndex, timeIndex, ifNoneMatch);
            System.out.println(result);
        } catch (ApiException e) {
            System.err.println("Exception when calling SimulationDataApi#getVtuMeshes");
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
| **timeIndex** | **Integer**| The saved time: an index into the dataset&#39;s info.times, from 0 (only 0 for Chombo results). | |
| **ifNoneMatch** | **String**| The ETag of a copy the caller already has; 304 if the meshes have not changed since. | [optional] |

### Return type

[**org.vcell.api.dto.data.VtuMeshes**](org.vcell.api.dto.data.VtuMeshes.md)


### Authorization

[openId](../README.md#openId)

### HTTP request headers

- **Content-Type**: Not defined
- **Accept**: application/json, application/vnd.apache.arrow.stream, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
| **200** | The meshes. |  * ETag - Identifies the version of the content returned (see the operation). <br>  * Cache-Control - private, no-cache: revalidate before reuse. <br>  |
| **304** | Not modified: If-None-Match names the meshes&#39; current version. |  * ETag - Identifies the version of the content returned (see the operation). <br>  * Cache-Control - private, no-cache: revalidate before reuse. <br>  |
| **400** | Problem validation-failed: an id in the path is not valid (code invalid-id); timeIndex is missing (code required); timeIndex is not a whole number, or is sent more than once (code invalid-value); timeIndex is not an index into the dataset&#39;s times, or is not 0 for Chombo results (code out-of-range); the results have no VTU meshes (info.outputs.vtu is false; code unsupported-format). |  -  |
| **401** | Problem not-authenticated: a token was sent but is invalid or expired, or this server does not allow anonymous data reads and the caller is anonymous or its login has no linked VCell account. |  * WWW-Authenticate - Bearer <br>  |
| **403** | Problem forbidden: a token was sent for a login linked to more than one VCell account. |  -  |
| **404** | Problem not-found: no such simulation, not one the caller can read, or no such job index. Problem no-results: the simulation has no results for this job yet (it has not run, or has written nothing readable yet). While a run of the simulation is active this can turn into results: ask again later; it does not mean the run failed. |  -  |
| **406** | Problem about:blank: neither JSON nor the Arrow stream is acceptable. |  -  |
| **413** | Problem too-large: the JSON form would carry more bytes than its limit (ask for application/vnd.apache.arrow.stream), or the meshes are larger than one response may carry. Also when a caller who is not signed in (no token, or a login with no linked VCell account) asks for more than this server reads for such callers at once: sign in. |  -  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **429** | Problem too-many-requests: an anonymous caller (no token, or a login with no linked VCell account) is over its share of this server, per client address: a burst of requests, a rate a second or an hour, or a number of requests at once. The limits are this server&#39;s settings (per server instance; heavier requests cost more). The member &#39;reason&#39; says which: rate, hourly or concurrency. Wait Retry-After seconds and retry, or sign in, which removes these limits. |  * Retry-After - Seconds to wait before retrying. <br>  |
| **500** | Problem internal-error: unexpected server error, such as results whose VTU meshes cannot be written. |  -  |
| **503** | Problem service-unavailable: simulation storage did not answer in time or is busy, or the server is reading too much data now. Retry after the Retry-After header&#39;s seconds. Also when this server&#39;s capacity for anonymous callers is full (sign in, or retry after Retry-After seconds). |  * Retry-After - Seconds to wait before retrying. <br>  |

## getVtuMeshesWithHttpInfo

> ApiResponse<org.vcell.api.dto.data.VtuMeshes> getVtuMeshes getVtuMeshesWithHttpInfo(simulationId, jobIndex, timeIndex, ifNoneMatch)

Get a job&#39;s VTU meshes at one saved time

**Transitional (RPC-shaped).** Temporary port of RPC D21 &#x60;getEmptyVtuMeshFiles&#x60; for the 2027-01-05 RPC-free desktop cutover; not the final shape of this API. Do not copy this shape or add capabilities to it; see the style guide §0, \&quot;Transitional RPC-shaped operations\&quot;.  Returns the VTU meshes of one saved time of a job&#39;s results, one per VTU domain, as the desktop&#39;s 3D viewer reads them: as an Arrow IPC stream (Accept: application/vnd.apache.arrow.stream; one row per domain, with columns &#39;domain&#39; (string), &#39;time&#39; (float64) and &#39;content&#39; (binary, the VTU file&#39;s bytes unchanged); the schema metadata carries vcell.timeIndex, vcell.meshVersion and vcell.rowCount, which a reader must check) or as JSON (the files in base64), up to the JSON limit of bytes (413 above it). Chombo results have one mesh, at time index 0; moving boundary results one per saved time. The server writes the VTU files on first use, into its own scratch space, never into the results. Only results with VTU meshes, as the dataset&#39;s info.outputs.vtu says: Chombo results saved in Chombo&#39;s format, and moving boundary results (finite volume results have the mesh endpoints instead, and Chombo results saved only in VCell&#39;s format the field values and the Chombo mesh file); others are 400 unsupported-format. Readable by whoever can read the dataset&#39;s info. The ETag depends on the meshVersion and the representation; send it back in If-None-Match to get 304 while the mesh has not changed. Format: with no Accept header, or JSON and the Arrow stream at equal quality, the answer is JSON. A client that reads Arrow should send Accept: application/vnd.apache.arrow.stream alone (or rank JSON lower, for example application/json;q&#x3D;0.5).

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
        Integer timeIndex = 0; // Integer | The saved time: an index into the dataset's info.times, from 0 (only 0 for Chombo results).
        String ifNoneMatch = "\"51be0f9a2c7d4e18\""; // String | The ETag of a copy the caller already has; 304 if the meshes have not changed since.
        try {
            ApiResponse<org.vcell.api.dto.data.VtuMeshes> response = apiInstance.getVtuMeshesWithHttpInfo(simulationId, jobIndex, timeIndex, ifNoneMatch);
            System.out.println("Status code: " + response.getStatusCode());
            System.out.println("Response headers: " + response.getHeaders());
            System.out.println("Response body: " + response.getData());
        } catch (ApiException e) {
            System.err.println("Exception when calling SimulationDataApi#getVtuMeshes");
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
| **timeIndex** | **Integer**| The saved time: an index into the dataset&#39;s info.times, from 0 (only 0 for Chombo results). | |
| **ifNoneMatch** | **String**| The ETag of a copy the caller already has; 304 if the meshes have not changed since. | [optional] |

### Return type

ApiResponse<[**org.vcell.api.dto.data.VtuMeshes**](org.vcell.api.dto.data.VtuMeshes.md)>


### Authorization

[openId](../README.md#openId)

### HTTP request headers

- **Content-Type**: Not defined
- **Accept**: application/json, application/vnd.apache.arrow.stream, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
| **200** | The meshes. |  * ETag - Identifies the version of the content returned (see the operation). <br>  * Cache-Control - private, no-cache: revalidate before reuse. <br>  |
| **304** | Not modified: If-None-Match names the meshes&#39; current version. |  * ETag - Identifies the version of the content returned (see the operation). <br>  * Cache-Control - private, no-cache: revalidate before reuse. <br>  |
| **400** | Problem validation-failed: an id in the path is not valid (code invalid-id); timeIndex is missing (code required); timeIndex is not a whole number, or is sent more than once (code invalid-value); timeIndex is not an index into the dataset&#39;s times, or is not 0 for Chombo results (code out-of-range); the results have no VTU meshes (info.outputs.vtu is false; code unsupported-format). |  -  |
| **401** | Problem not-authenticated: a token was sent but is invalid or expired, or this server does not allow anonymous data reads and the caller is anonymous or its login has no linked VCell account. |  * WWW-Authenticate - Bearer <br>  |
| **403** | Problem forbidden: a token was sent for a login linked to more than one VCell account. |  -  |
| **404** | Problem not-found: no such simulation, not one the caller can read, or no such job index. Problem no-results: the simulation has no results for this job yet (it has not run, or has written nothing readable yet). While a run of the simulation is active this can turn into results: ask again later; it does not mean the run failed. |  -  |
| **406** | Problem about:blank: neither JSON nor the Arrow stream is acceptable. |  -  |
| **413** | Problem too-large: the JSON form would carry more bytes than its limit (ask for application/vnd.apache.arrow.stream), or the meshes are larger than one response may carry. Also when a caller who is not signed in (no token, or a login with no linked VCell account) asks for more than this server reads for such callers at once: sign in. |  -  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **429** | Problem too-many-requests: an anonymous caller (no token, or a login with no linked VCell account) is over its share of this server, per client address: a burst of requests, a rate a second or an hour, or a number of requests at once. The limits are this server&#39;s settings (per server instance; heavier requests cost more). The member &#39;reason&#39; says which: rate, hourly or concurrency. Wait Retry-After seconds and retry, or sign in, which removes these limits. |  * Retry-After - Seconds to wait before retrying. <br>  |
| **500** | Problem internal-error: unexpected server error, such as results whose VTU meshes cannot be written. |  -  |
| **503** | Problem service-unavailable: simulation storage did not answer in time or is busy, or the server is reading too much data now. Retry after the Retry-After header&#39;s seconds. Also when this server&#39;s capacity for anonymous callers is full (sign in, or retry after Retry-After seconds). |  * Retry-After - Seconds to wait before retrying. <br>  |


## getVtuVariables

> org.vcell.api.dto.data.VtuVariables getVtuVariables(simulationId, jobIndex, ifNoneMatch)

Get the variables of a job&#39;s VTU meshes

**Transitional (RPC-shaped).** Temporary port of RPC D23 &#x60;getVtuVarInfos&#x60; for the 2027-01-05 RPC-free desktop cutover; not the final shape of this API. Do not copy this shape or add capabilities to it; see the style guide §0, \&quot;Transitional RPC-shaped operations\&quot;.  Returns the variables of the VTU meshes of a job&#39;s results, as the desktop&#39;s 3D viewer lists them: each named by its name and VTU domain, with the kind of domain, whether its values are on cells or points, and whether it is a quantity of the mesh itself. Only results with VTU meshes, as the dataset&#39;s info.outputs.vtu says: Chombo results saved in Chombo&#39;s format, and moving boundary results (finite volume results have the mesh endpoints instead, and Chombo results saved only in VCell&#39;s format the field values and the Chombo mesh file); others are 400 unsupported-format. Readable by whoever can read the dataset&#39;s info. The ETag depends on the results&#39; version; send it back in If-None-Match to get 304 while they have not changed.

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
        String ifNoneMatch = "\"51be0f9a2c7d4e18\""; // String | The ETag of a copy the caller already has; 304 if the variables have not changed since.
        try {
            org.vcell.api.dto.data.VtuVariables result = apiInstance.getVtuVariables(simulationId, jobIndex, ifNoneMatch);
            System.out.println(result);
        } catch (ApiException e) {
            System.err.println("Exception when calling SimulationDataApi#getVtuVariables");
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
| **ifNoneMatch** | **String**| The ETag of a copy the caller already has; 304 if the variables have not changed since. | [optional] |

### Return type

[**org.vcell.api.dto.data.VtuVariables**](org.vcell.api.dto.data.VtuVariables.md)


### Authorization

[openId](../README.md#openId)

### HTTP request headers

- **Content-Type**: Not defined
- **Accept**: application/json, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
| **200** | The variables. |  * ETag - Identifies the version of the content returned (see the operation). <br>  * Cache-Control - private, no-cache: revalidate before reuse. <br>  |
| **304** | Not modified: If-None-Match names the variables&#39; current version. |  * ETag - Identifies the version of the content returned (see the operation). <br>  * Cache-Control - private, no-cache: revalidate before reuse. <br>  |
| **400** | Problem validation-failed: an id in the path is not valid (code invalid-id); the results have no VTU meshes (info.outputs.vtu is false; code unsupported-format). |  -  |
| **401** | Problem not-authenticated: a token was sent but is invalid or expired, or this server does not allow anonymous data reads and the caller is anonymous or its login has no linked VCell account. |  * WWW-Authenticate - Bearer <br>  |
| **403** | Problem forbidden: a token was sent for a login linked to more than one VCell account. |  -  |
| **404** | Problem not-found: no such simulation, not one the caller can read, or no such job index. Problem no-results: the simulation has no results for this job yet (it has not run, or has written nothing readable yet). While a run of the simulation is active this can turn into results: ask again later; it does not mean the run failed. |  -  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **429** | Problem too-many-requests: an anonymous caller (no token, or a login with no linked VCell account) is over its share of this server, per client address: a burst of requests, a rate a second or an hour, or a number of requests at once. The limits are this server&#39;s settings (per server instance; heavier requests cost more). The member &#39;reason&#39; says which: rate, hourly or concurrency. Wait Retry-After seconds and retry, or sign in, which removes these limits. |  * Retry-After - Seconds to wait before retrying. <br>  |
| **500** | Problem internal-error: unexpected server error, such as results that cannot be read. |  -  |
| **503** | Problem service-unavailable: simulation storage did not answer in time or is busy, or the server is reading too much data now. Retry after the Retry-After header&#39;s seconds. Also when this server&#39;s capacity for anonymous callers is full (sign in, or retry after Retry-After seconds). |  * Retry-After - Seconds to wait before retrying. <br>  |

## getVtuVariablesWithHttpInfo

> ApiResponse<org.vcell.api.dto.data.VtuVariables> getVtuVariables getVtuVariablesWithHttpInfo(simulationId, jobIndex, ifNoneMatch)

Get the variables of a job&#39;s VTU meshes

**Transitional (RPC-shaped).** Temporary port of RPC D23 &#x60;getVtuVarInfos&#x60; for the 2027-01-05 RPC-free desktop cutover; not the final shape of this API. Do not copy this shape or add capabilities to it; see the style guide §0, \&quot;Transitional RPC-shaped operations\&quot;.  Returns the variables of the VTU meshes of a job&#39;s results, as the desktop&#39;s 3D viewer lists them: each named by its name and VTU domain, with the kind of domain, whether its values are on cells or points, and whether it is a quantity of the mesh itself. Only results with VTU meshes, as the dataset&#39;s info.outputs.vtu says: Chombo results saved in Chombo&#39;s format, and moving boundary results (finite volume results have the mesh endpoints instead, and Chombo results saved only in VCell&#39;s format the field values and the Chombo mesh file); others are 400 unsupported-format. Readable by whoever can read the dataset&#39;s info. The ETag depends on the results&#39; version; send it back in If-None-Match to get 304 while they have not changed.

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
        String ifNoneMatch = "\"51be0f9a2c7d4e18\""; // String | The ETag of a copy the caller already has; 304 if the variables have not changed since.
        try {
            ApiResponse<org.vcell.api.dto.data.VtuVariables> response = apiInstance.getVtuVariablesWithHttpInfo(simulationId, jobIndex, ifNoneMatch);
            System.out.println("Status code: " + response.getStatusCode());
            System.out.println("Response headers: " + response.getHeaders());
            System.out.println("Response body: " + response.getData());
        } catch (ApiException e) {
            System.err.println("Exception when calling SimulationDataApi#getVtuVariables");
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
| **ifNoneMatch** | **String**| The ETag of a copy the caller already has; 304 if the variables have not changed since. | [optional] |

### Return type

ApiResponse<[**org.vcell.api.dto.data.VtuVariables**](org.vcell.api.dto.data.VtuVariables.md)>


### Authorization

[openId](../README.md#openId)

### HTTP request headers

- **Content-Type**: Not defined
- **Accept**: application/json, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
| **200** | The variables. |  * ETag - Identifies the version of the content returned (see the operation). <br>  * Cache-Control - private, no-cache: revalidate before reuse. <br>  |
| **304** | Not modified: If-None-Match names the variables&#39; current version. |  * ETag - Identifies the version of the content returned (see the operation). <br>  * Cache-Control - private, no-cache: revalidate before reuse. <br>  |
| **400** | Problem validation-failed: an id in the path is not valid (code invalid-id); the results have no VTU meshes (info.outputs.vtu is false; code unsupported-format). |  -  |
| **401** | Problem not-authenticated: a token was sent but is invalid or expired, or this server does not allow anonymous data reads and the caller is anonymous or its login has no linked VCell account. |  * WWW-Authenticate - Bearer <br>  |
| **403** | Problem forbidden: a token was sent for a login linked to more than one VCell account. |  -  |
| **404** | Problem not-found: no such simulation, not one the caller can read, or no such job index. Problem no-results: the simulation has no results for this job yet (it has not run, or has written nothing readable yet). While a run of the simulation is active this can turn into results: ask again later; it does not mean the run failed. |  -  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **429** | Problem too-many-requests: an anonymous caller (no token, or a login with no linked VCell account) is over its share of this server, per client address: a burst of requests, a rate a second or an hour, or a number of requests at once. The limits are this server&#39;s settings (per server instance; heavier requests cost more). The member &#39;reason&#39; says which: rate, hourly or concurrency. Wait Retry-After seconds and retry, or sign in, which removes these limits. |  * Retry-After - Seconds to wait before retrying. <br>  |
| **500** | Problem internal-error: unexpected server error, such as results that cannot be read. |  -  |
| **503** | Problem service-unavailable: simulation storage did not answer in time or is busy, or the server is reading too much data now. Retry after the Retry-After header&#39;s seconds. Also when this server&#39;s capacity for anonymous callers is full (sign in, or retry after Retry-After seconds). |  * Retry-After - Seconds to wait before retrying. <br>  |


## queryFenicsBundleFiles

> org.vcell.api.dto.data.FenicsBundleFiles queryFenicsBundleFiles(simulationId, jobIndex, orgVcellApiDtoDataFenicsBundleFilesQuery)

Get several files of a job&#39;s FEniCSx results bundle

**Transitional (RPC-shaped).** Temporary port of RPC D12 &#x60;getFenicsBundleFiles&#x60; for the 2027-01-05 RPC-free desktop cutover; not the final shape of this API. Do not copy this shape or add capabilities to it; see the style guide §0, \&quot;Transitional RPC-shaped operations\&quot;.  Returns files of a job&#39;s FEniCSx results bundle, by their paths relative to the bundle (1 to 256): for the longest prefix of the paths that fits in one reply (8 MB of files, the first file always), one entry per path in request order, without content where the bundle has no such file (yet); the client asks again for the rest. As an Arrow IPC stream (Accept: application/vnd.apache.arrow.stream; columns &#39;path&#39; (string) and &#39;content&#39; (binary, null when absent); the schema metadata carries vcell.rowCount, which a reader must check) or as JSON (the files in base64, within the JSON limit of bytes). A safe, side-effect-free query: POST only because its body may be long. Readable by whoever can read the dataset&#39;s info; not cached. Desktop transport: the bundle&#39;s layout is the FEniCSx solver&#39;s, not a stable public contract; it may change with the solver. Format: with no Accept header, or JSON and the Arrow stream at equal quality, the answer is JSON. A client that reads Arrow should send Accept: application/vnd.apache.arrow.stream alone (or rank JSON lower, for example application/json;q&#x3D;0.5).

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
        org.vcell.api.dto.data.FenicsBundleFilesQuery orgVcellApiDtoDataFenicsBundleFilesQuery = new org.vcell.api.dto.data.FenicsBundleFilesQuery(); // org.vcell.api.dto.data.FenicsBundleFilesQuery | 
        try {
            org.vcell.api.dto.data.FenicsBundleFiles result = apiInstance.queryFenicsBundleFiles(simulationId, jobIndex, orgVcellApiDtoDataFenicsBundleFilesQuery);
            System.out.println(result);
        } catch (ApiException e) {
            System.err.println("Exception when calling SimulationDataApi#queryFenicsBundleFiles");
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
| **orgVcellApiDtoDataFenicsBundleFilesQuery** | [**org.vcell.api.dto.data.FenicsBundleFilesQuery**](org.vcell.api.dto.data.FenicsBundleFilesQuery.md)|  | |

### Return type

[**org.vcell.api.dto.data.FenicsBundleFiles**](org.vcell.api.dto.data.FenicsBundleFiles.md)


### Authorization

[openId](../README.md#openId)

### HTTP request headers

- **Content-Type**: application/json
- **Accept**: application/json, application/vnd.apache.arrow.stream, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
| **200** | The files of a prefix of the paths. |  * Cache-Control - private, no-cache: revalidate before reuse. <br>  |
| **400** | Problem bad-request: the body is not JSON of this shape. Problem validation-failed: an id in the path is not valid (code invalid-id); paths is missing or empty (code required); more than 256 paths (code too-many); a path is not a plain path relative to the bundle, escapes it or is not a regular file of it (code invalid-value); the results are not FEniCSx results (code unsupported-format). |  -  |
| **401** | Problem not-authenticated: a token was sent but is invalid or expired, or this server does not allow anonymous data reads and the caller is anonymous or its login has no linked VCell account. |  * WWW-Authenticate - Bearer <br>  |
| **403** | Problem forbidden: a token was sent for a login linked to more than one VCell account. |  -  |
| **404** | Problem not-found: no such simulation, not one the caller can read, or no such job index. Problem no-results: the simulation has no results for this job yet (it has not run, or has written nothing readable yet). While a run of the simulation is active this can turn into results: ask again later; it does not mean the run failed. |  -  |
| **406** | Problem about:blank: neither JSON nor the Arrow stream is acceptable. |  -  |
| **411** | Problem about:blank: the request has no Content-Length (a chunked body); send the body with its length. |  -  |
| **413** | Problem request-too-large: a body over 1 MB (code too-many on field body). Problem too-large: a file is larger than one response may carry, or than the JSON limit (ask for application/vnd.apache.arrow.stream). Also when a caller who is not signed in (no token, or a login with no linked VCell account) asks for more than this server reads for such callers at once: sign in. |  -  |
| **415** | Problem about:blank: the body is not application/json. |  -  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **429** | Problem too-many-requests: an anonymous caller (no token, or a login with no linked VCell account) is over its share of this server, per client address: a burst of requests, a rate a second or an hour, or a number of requests at once. The limits are this server&#39;s settings (per server instance; heavier requests cost more). The member &#39;reason&#39; says which: rate, hourly or concurrency. Wait Retry-After seconds and retry, or sign in, which removes these limits. |  * Retry-After - Seconds to wait before retrying. <br>  |
| **500** | Problem internal-error: unexpected server error, such as a file that cannot be read. |  -  |
| **503** | Problem service-unavailable: simulation storage did not answer in time or is busy, or the server is reading too much data now. Retry after the Retry-After header&#39;s seconds. Also when this server&#39;s capacity for anonymous callers is full (sign in, or retry after Retry-After seconds). |  * Retry-After - Seconds to wait before retrying. <br>  |

## queryFenicsBundleFilesWithHttpInfo

> ApiResponse<org.vcell.api.dto.data.FenicsBundleFiles> queryFenicsBundleFiles queryFenicsBundleFilesWithHttpInfo(simulationId, jobIndex, orgVcellApiDtoDataFenicsBundleFilesQuery)

Get several files of a job&#39;s FEniCSx results bundle

**Transitional (RPC-shaped).** Temporary port of RPC D12 &#x60;getFenicsBundleFiles&#x60; for the 2027-01-05 RPC-free desktop cutover; not the final shape of this API. Do not copy this shape or add capabilities to it; see the style guide §0, \&quot;Transitional RPC-shaped operations\&quot;.  Returns files of a job&#39;s FEniCSx results bundle, by their paths relative to the bundle (1 to 256): for the longest prefix of the paths that fits in one reply (8 MB of files, the first file always), one entry per path in request order, without content where the bundle has no such file (yet); the client asks again for the rest. As an Arrow IPC stream (Accept: application/vnd.apache.arrow.stream; columns &#39;path&#39; (string) and &#39;content&#39; (binary, null when absent); the schema metadata carries vcell.rowCount, which a reader must check) or as JSON (the files in base64, within the JSON limit of bytes). A safe, side-effect-free query: POST only because its body may be long. Readable by whoever can read the dataset&#39;s info; not cached. Desktop transport: the bundle&#39;s layout is the FEniCSx solver&#39;s, not a stable public contract; it may change with the solver. Format: with no Accept header, or JSON and the Arrow stream at equal quality, the answer is JSON. A client that reads Arrow should send Accept: application/vnd.apache.arrow.stream alone (or rank JSON lower, for example application/json;q&#x3D;0.5).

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
        org.vcell.api.dto.data.FenicsBundleFilesQuery orgVcellApiDtoDataFenicsBundleFilesQuery = new org.vcell.api.dto.data.FenicsBundleFilesQuery(); // org.vcell.api.dto.data.FenicsBundleFilesQuery | 
        try {
            ApiResponse<org.vcell.api.dto.data.FenicsBundleFiles> response = apiInstance.queryFenicsBundleFilesWithHttpInfo(simulationId, jobIndex, orgVcellApiDtoDataFenicsBundleFilesQuery);
            System.out.println("Status code: " + response.getStatusCode());
            System.out.println("Response headers: " + response.getHeaders());
            System.out.println("Response body: " + response.getData());
        } catch (ApiException e) {
            System.err.println("Exception when calling SimulationDataApi#queryFenicsBundleFiles");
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
| **orgVcellApiDtoDataFenicsBundleFilesQuery** | [**org.vcell.api.dto.data.FenicsBundleFilesQuery**](org.vcell.api.dto.data.FenicsBundleFilesQuery.md)|  | |

### Return type

ApiResponse<[**org.vcell.api.dto.data.FenicsBundleFiles**](org.vcell.api.dto.data.FenicsBundleFiles.md)>


### Authorization

[openId](../README.md#openId)

### HTTP request headers

- **Content-Type**: application/json
- **Accept**: application/json, application/vnd.apache.arrow.stream, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
| **200** | The files of a prefix of the paths. |  * Cache-Control - private, no-cache: revalidate before reuse. <br>  |
| **400** | Problem bad-request: the body is not JSON of this shape. Problem validation-failed: an id in the path is not valid (code invalid-id); paths is missing or empty (code required); more than 256 paths (code too-many); a path is not a plain path relative to the bundle, escapes it or is not a regular file of it (code invalid-value); the results are not FEniCSx results (code unsupported-format). |  -  |
| **401** | Problem not-authenticated: a token was sent but is invalid or expired, or this server does not allow anonymous data reads and the caller is anonymous or its login has no linked VCell account. |  * WWW-Authenticate - Bearer <br>  |
| **403** | Problem forbidden: a token was sent for a login linked to more than one VCell account. |  -  |
| **404** | Problem not-found: no such simulation, not one the caller can read, or no such job index. Problem no-results: the simulation has no results for this job yet (it has not run, or has written nothing readable yet). While a run of the simulation is active this can turn into results: ask again later; it does not mean the run failed. |  -  |
| **406** | Problem about:blank: neither JSON nor the Arrow stream is acceptable. |  -  |
| **411** | Problem about:blank: the request has no Content-Length (a chunked body); send the body with its length. |  -  |
| **413** | Problem request-too-large: a body over 1 MB (code too-many on field body). Problem too-large: a file is larger than one response may carry, or than the JSON limit (ask for application/vnd.apache.arrow.stream). Also when a caller who is not signed in (no token, or a login with no linked VCell account) asks for more than this server reads for such callers at once: sign in. |  -  |
| **415** | Problem about:blank: the body is not application/json. |  -  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **429** | Problem too-many-requests: an anonymous caller (no token, or a login with no linked VCell account) is over its share of this server, per client address: a burst of requests, a rate a second or an hour, or a number of requests at once. The limits are this server&#39;s settings (per server instance; heavier requests cost more). The member &#39;reason&#39; says which: rate, hourly or concurrency. Wait Retry-After seconds and retry, or sign in, which removes these limits. |  * Retry-After - Seconds to wait before retrying. <br>  |
| **500** | Problem internal-error: unexpected server error, such as a file that cannot be read. |  -  |
| **503** | Problem service-unavailable: simulation storage did not answer in time or is busy, or the server is reading too much data now. Retry after the Retry-After header&#39;s seconds. Also when this server&#39;s capacity for anonymous callers is full (sign in, or retry after Retry-After seconds). |  * Retry-After - Seconds to wait before retrying. <br>  |


## queryFenicsBundleLocatedSamples

> org.vcell.api.dto.data.FenicsLocatedSamples queryFenicsBundleLocatedSamples(simulationId, jobIndex, orgVcellApiDtoDataFenicsLocatedSamplesQuery)

Locate points in a job&#39;s moving FEniCSx mesh row by row

**Transitional (RPC-shaped).** Temporary port of RPC D10 &#x60;getFenicsBundleLocatedSamples&#x60; for the 2027-01-05 RPC-free desktop cutover; not the final shape of this API. Do not copy this shape or add capabilities to it; see the style guide §0, \&quot;Transitional RPC-shaped operations\&quot;.  Locates lab-frame points (1 to 4,096, x, y, z) in a moving FEniCSx mesh at each row (1 to 1,000), as the desktop locates them, and returns per answered row the cell each point fell in (its index, VTK type and vertices), the located cells&#39; vertices with their positions in that row, and the arrays&#39; values (0 to 16 arrays) at those vertices, for the longest prefix of the rows that fits in one reply&#39;s values and work; the client asks again for the rest. A safe, side-effect-free query: POST only because its body may be long. Readable by whoever can read the dataset&#39;s info; not cached. Desktop transport: the bundle&#39;s layout is the FEniCSx solver&#39;s, not a stable public contract; it may change with the solver.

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
        org.vcell.api.dto.data.FenicsLocatedSamplesQuery orgVcellApiDtoDataFenicsLocatedSamplesQuery = new org.vcell.api.dto.data.FenicsLocatedSamplesQuery(); // org.vcell.api.dto.data.FenicsLocatedSamplesQuery | 
        try {
            org.vcell.api.dto.data.FenicsLocatedSamples result = apiInstance.queryFenicsBundleLocatedSamples(simulationId, jobIndex, orgVcellApiDtoDataFenicsLocatedSamplesQuery);
            System.out.println(result);
        } catch (ApiException e) {
            System.err.println("Exception when calling SimulationDataApi#queryFenicsBundleLocatedSamples");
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
| **orgVcellApiDtoDataFenicsLocatedSamplesQuery** | [**org.vcell.api.dto.data.FenicsLocatedSamplesQuery**](org.vcell.api.dto.data.FenicsLocatedSamplesQuery.md)|  | |

### Return type

[**org.vcell.api.dto.data.FenicsLocatedSamples**](org.vcell.api.dto.data.FenicsLocatedSamples.md)


### Authorization

[openId](../README.md#openId)

### HTTP request headers

- **Content-Type**: application/json
- **Accept**: application/json, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
| **200** | The located samples of a prefix of the rows. |  * Cache-Control - private, no-cache: revalidate before reuse. <br>  |
| **400** | Problem bad-request: the body is not JSON of this shape. Problem validation-failed: an id in the path is not valid (code invalid-id); meshPath, coordsPath, arrays, points or rows is missing (code required); more than 16 arrays, 4,096 points or 1,000 rows (code too-many); a path is not a plain relative path or names no file of the bundle, points are not finite x, y, z triples, the arrays do not fit the mesh, or a row is negative (code invalid-value); a row is past the arrays&#39; rows (code out-of-range); the results are not FEniCSx results (code unsupported-format). |  -  |
| **401** | Problem not-authenticated: a token was sent but is invalid or expired, or this server does not allow anonymous data reads and the caller is anonymous or its login has no linked VCell account. |  * WWW-Authenticate - Bearer <br>  |
| **403** | Problem forbidden: a token was sent for a login linked to more than one VCell account. |  -  |
| **404** | Problem not-found: no such simulation, not one the caller can read, or no such job index. Problem no-results: the simulation has no results for this job yet (it has not run, or has written nothing readable yet). While a run of the simulation is active this can turn into results: ask again later; it does not mean the run failed. |  -  |
| **411** | Problem about:blank: the request has no Content-Length (a chunked body); send the body with its length. |  -  |
| **413** | Problem request-too-large: a body over 1 MB (code too-many on field body). Problem too-large: the reply needs more server memory than one read may hold, or the first row&#39;s located samples are more values than one reply (ask for fewer points or arrays). Also when a caller who is not signed in (no token, or a login with no linked VCell account) asks for more than this server reads for such callers at once: sign in. |  -  |
| **415** | Problem about:blank: the body is not application/json. |  -  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **429** | Problem too-many-requests: an anonymous caller (no token, or a login with no linked VCell account) is over its share of this server, per client address: a burst of requests, a rate a second or an hour, or a number of requests at once. The limits are this server&#39;s settings (per server instance; heavier requests cost more). The member &#39;reason&#39; says which: rate, hourly or concurrency. Wait Retry-After seconds and retry, or sign in, which removes these limits. |  * Retry-After - Seconds to wait before retrying. <br>  |
| **500** | Problem internal-error: unexpected server error, such as a mesh that cannot be parsed. |  -  |
| **503** | Problem service-unavailable: simulation storage did not answer in time or is busy, or the server is reading too much data now. Retry after the Retry-After header&#39;s seconds. Also when this server&#39;s capacity for anonymous callers is full (sign in, or retry after Retry-After seconds). |  * Retry-After - Seconds to wait before retrying. <br>  |

## queryFenicsBundleLocatedSamplesWithHttpInfo

> ApiResponse<org.vcell.api.dto.data.FenicsLocatedSamples> queryFenicsBundleLocatedSamples queryFenicsBundleLocatedSamplesWithHttpInfo(simulationId, jobIndex, orgVcellApiDtoDataFenicsLocatedSamplesQuery)

Locate points in a job&#39;s moving FEniCSx mesh row by row

**Transitional (RPC-shaped).** Temporary port of RPC D10 &#x60;getFenicsBundleLocatedSamples&#x60; for the 2027-01-05 RPC-free desktop cutover; not the final shape of this API. Do not copy this shape or add capabilities to it; see the style guide §0, \&quot;Transitional RPC-shaped operations\&quot;.  Locates lab-frame points (1 to 4,096, x, y, z) in a moving FEniCSx mesh at each row (1 to 1,000), as the desktop locates them, and returns per answered row the cell each point fell in (its index, VTK type and vertices), the located cells&#39; vertices with their positions in that row, and the arrays&#39; values (0 to 16 arrays) at those vertices, for the longest prefix of the rows that fits in one reply&#39;s values and work; the client asks again for the rest. A safe, side-effect-free query: POST only because its body may be long. Readable by whoever can read the dataset&#39;s info; not cached. Desktop transport: the bundle&#39;s layout is the FEniCSx solver&#39;s, not a stable public contract; it may change with the solver.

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
        org.vcell.api.dto.data.FenicsLocatedSamplesQuery orgVcellApiDtoDataFenicsLocatedSamplesQuery = new org.vcell.api.dto.data.FenicsLocatedSamplesQuery(); // org.vcell.api.dto.data.FenicsLocatedSamplesQuery | 
        try {
            ApiResponse<org.vcell.api.dto.data.FenicsLocatedSamples> response = apiInstance.queryFenicsBundleLocatedSamplesWithHttpInfo(simulationId, jobIndex, orgVcellApiDtoDataFenicsLocatedSamplesQuery);
            System.out.println("Status code: " + response.getStatusCode());
            System.out.println("Response headers: " + response.getHeaders());
            System.out.println("Response body: " + response.getData());
        } catch (ApiException e) {
            System.err.println("Exception when calling SimulationDataApi#queryFenicsBundleLocatedSamples");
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
| **orgVcellApiDtoDataFenicsLocatedSamplesQuery** | [**org.vcell.api.dto.data.FenicsLocatedSamplesQuery**](org.vcell.api.dto.data.FenicsLocatedSamplesQuery.md)|  | |

### Return type

ApiResponse<[**org.vcell.api.dto.data.FenicsLocatedSamples**](org.vcell.api.dto.data.FenicsLocatedSamples.md)>


### Authorization

[openId](../README.md#openId)

### HTTP request headers

- **Content-Type**: application/json
- **Accept**: application/json, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
| **200** | The located samples of a prefix of the rows. |  * Cache-Control - private, no-cache: revalidate before reuse. <br>  |
| **400** | Problem bad-request: the body is not JSON of this shape. Problem validation-failed: an id in the path is not valid (code invalid-id); meshPath, coordsPath, arrays, points or rows is missing (code required); more than 16 arrays, 4,096 points or 1,000 rows (code too-many); a path is not a plain relative path or names no file of the bundle, points are not finite x, y, z triples, the arrays do not fit the mesh, or a row is negative (code invalid-value); a row is past the arrays&#39; rows (code out-of-range); the results are not FEniCSx results (code unsupported-format). |  -  |
| **401** | Problem not-authenticated: a token was sent but is invalid or expired, or this server does not allow anonymous data reads and the caller is anonymous or its login has no linked VCell account. |  * WWW-Authenticate - Bearer <br>  |
| **403** | Problem forbidden: a token was sent for a login linked to more than one VCell account. |  -  |
| **404** | Problem not-found: no such simulation, not one the caller can read, or no such job index. Problem no-results: the simulation has no results for this job yet (it has not run, or has written nothing readable yet). While a run of the simulation is active this can turn into results: ask again later; it does not mean the run failed. |  -  |
| **411** | Problem about:blank: the request has no Content-Length (a chunked body); send the body with its length. |  -  |
| **413** | Problem request-too-large: a body over 1 MB (code too-many on field body). Problem too-large: the reply needs more server memory than one read may hold, or the first row&#39;s located samples are more values than one reply (ask for fewer points or arrays). Also when a caller who is not signed in (no token, or a login with no linked VCell account) asks for more than this server reads for such callers at once: sign in. |  -  |
| **415** | Problem about:blank: the body is not application/json. |  -  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **429** | Problem too-many-requests: an anonymous caller (no token, or a login with no linked VCell account) is over its share of this server, per client address: a burst of requests, a rate a second or an hour, or a number of requests at once. The limits are this server&#39;s settings (per server instance; heavier requests cost more). The member &#39;reason&#39; says which: rate, hourly or concurrency. Wait Retry-After seconds and retry, or sign in, which removes these limits. |  * Retry-After - Seconds to wait before retrying. <br>  |
| **500** | Problem internal-error: unexpected server error, such as a mesh that cannot be parsed. |  -  |
| **503** | Problem service-unavailable: simulation storage did not answer in time or is busy, or the server is reading too much data now. Retry after the Retry-After header&#39;s seconds. Also when this server&#39;s capacity for anonymous callers is full (sign in, or retry after Retry-After seconds). |  * Retry-After - Seconds to wait before retrying. <br>  |


## queryFenicsBundleSamples

> org.vcell.api.dto.data.FenicsSamples queryFenicsBundleSamples(simulationId, jobIndex, orgVcellApiDtoDataFenicsSamplesQuery)

Get some values of some arrays of a job&#39;s FEniCSx results bundle

**Transitional (RPC-shaped).** Temporary port of RPC D11 &#x60;getFenicsBundleSamples&#x60; for the 2027-01-05 RPC-free desktop cutover; not the final shape of this API. Do not copy this shape or add capabilities to it; see the style guide §0, \&quot;Transitional RPC-shaped operations\&quot;.  Returns, for each array (1 to 16, relative to the bundle, all of one row length), at each row (1 to 1,000), its values at the indices (1 to 65,536, strictly increasing), decoded on the server, for the longest prefix of the rows that fits in one reply (2^20 values for Arrow, the JSON limit for JSON); the client asks again for the rest. An unwritten row holds the array&#39;s fill value and is marked unwritten. As an Arrow IPC stream (Accept: application/vnd.apache.arrow.stream; one row per (array, answered row), array-major, with columns &#39;array&#39; (int32, an index into arrays), &#39;row&#39; (int32), &#39;written&#39; (bool) and &#39;values&#39; (fixed-size list of float64, one per index); the schema metadata carries vcell.arrays, vcell.indices and vcell.rowCount, which a reader must check) or as JSON. A safe, side-effect-free query: POST only because its body may be long. Readable by whoever can read the dataset&#39;s info; not cached. Desktop transport: the bundle&#39;s layout is the FEniCSx solver&#39;s, not a stable public contract; it may change with the solver. Format: with no Accept header, or JSON and the Arrow stream at equal quality, the answer is JSON. A client that reads Arrow should send Accept: application/vnd.apache.arrow.stream alone (or rank JSON lower, for example application/json;q&#x3D;0.5).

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
        org.vcell.api.dto.data.FenicsSamplesQuery orgVcellApiDtoDataFenicsSamplesQuery = new org.vcell.api.dto.data.FenicsSamplesQuery(); // org.vcell.api.dto.data.FenicsSamplesQuery | 
        try {
            org.vcell.api.dto.data.FenicsSamples result = apiInstance.queryFenicsBundleSamples(simulationId, jobIndex, orgVcellApiDtoDataFenicsSamplesQuery);
            System.out.println(result);
        } catch (ApiException e) {
            System.err.println("Exception when calling SimulationDataApi#queryFenicsBundleSamples");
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
| **orgVcellApiDtoDataFenicsSamplesQuery** | [**org.vcell.api.dto.data.FenicsSamplesQuery**](org.vcell.api.dto.data.FenicsSamplesQuery.md)|  | |

### Return type

[**org.vcell.api.dto.data.FenicsSamples**](org.vcell.api.dto.data.FenicsSamples.md)


### Authorization

[openId](../README.md#openId)

### HTTP request headers

- **Content-Type**: application/json
- **Accept**: application/json, application/vnd.apache.arrow.stream, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
| **200** | The samples of a prefix of the rows. |  * Cache-Control - private, no-cache: revalidate before reuse. <br>  |
| **400** | Problem bad-request: the body is not JSON of this shape. Problem validation-failed: an id in the path is not valid (code invalid-id); arrays, indices or rows is missing or empty (code required); more than 16 arrays, 65,536 indices or 1,000 rows (code too-many); an array path is not a plain relative path or names no array of the bundle, indices are not strictly increasing from 0 or lie outside a row, the arrays&#39; rows differ in length, or a row is negative (code invalid-value); a row is past the arrays&#39; rows (code out-of-range); the results are not FEniCSx results (code unsupported-format). |  -  |
| **401** | Problem not-authenticated: a token was sent but is invalid or expired, or this server does not allow anonymous data reads and the caller is anonymous or its login has no linked VCell account. |  * WWW-Authenticate - Bearer <br>  |
| **403** | Problem forbidden: a token was sent for a login linked to more than one VCell account. |  -  |
| **404** | Problem not-found: no such simulation, not one the caller can read, or no such job index. Problem no-results: the simulation has no results for this job yet (it has not run, or has written nothing readable yet). While a run of the simulation is active this can turn into results: ask again later; it does not mean the run failed. |  -  |
| **406** | Problem about:blank: neither JSON nor the Arrow stream is acceptable. |  -  |
| **411** | Problem about:blank: the request has no Content-Length (a chunked body); send the body with its length. |  -  |
| **413** | Problem request-too-large: a body over 1 MB (code too-many on field body). Problem too-large: the samples need more server memory than one read may hold, or one row of the JSON form is more values than one JSON reply (ask for Arrow). Also when a caller who is not signed in (no token, or a login with no linked VCell account) asks for more than this server reads for such callers at once: sign in. |  -  |
| **415** | Problem about:blank: the body is not application/json. |  -  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **429** | Problem too-many-requests: an anonymous caller (no token, or a login with no linked VCell account) is over its share of this server, per client address: a burst of requests, a rate a second or an hour, or a number of requests at once. The limits are this server&#39;s settings (per server instance; heavier requests cost more). The member &#39;reason&#39; says which: rate, hourly or concurrency. Wait Retry-After seconds and retry, or sign in, which removes these limits. |  * Retry-After - Seconds to wait before retrying. <br>  |
| **500** | Problem internal-error: unexpected server error, such as an array that cannot be decoded. |  -  |
| **503** | Problem service-unavailable: simulation storage did not answer in time or is busy, or the server is reading too much data now. Retry after the Retry-After header&#39;s seconds. Also when this server&#39;s capacity for anonymous callers is full (sign in, or retry after Retry-After seconds). |  * Retry-After - Seconds to wait before retrying. <br>  |

## queryFenicsBundleSamplesWithHttpInfo

> ApiResponse<org.vcell.api.dto.data.FenicsSamples> queryFenicsBundleSamples queryFenicsBundleSamplesWithHttpInfo(simulationId, jobIndex, orgVcellApiDtoDataFenicsSamplesQuery)

Get some values of some arrays of a job&#39;s FEniCSx results bundle

**Transitional (RPC-shaped).** Temporary port of RPC D11 &#x60;getFenicsBundleSamples&#x60; for the 2027-01-05 RPC-free desktop cutover; not the final shape of this API. Do not copy this shape or add capabilities to it; see the style guide §0, \&quot;Transitional RPC-shaped operations\&quot;.  Returns, for each array (1 to 16, relative to the bundle, all of one row length), at each row (1 to 1,000), its values at the indices (1 to 65,536, strictly increasing), decoded on the server, for the longest prefix of the rows that fits in one reply (2^20 values for Arrow, the JSON limit for JSON); the client asks again for the rest. An unwritten row holds the array&#39;s fill value and is marked unwritten. As an Arrow IPC stream (Accept: application/vnd.apache.arrow.stream; one row per (array, answered row), array-major, with columns &#39;array&#39; (int32, an index into arrays), &#39;row&#39; (int32), &#39;written&#39; (bool) and &#39;values&#39; (fixed-size list of float64, one per index); the schema metadata carries vcell.arrays, vcell.indices and vcell.rowCount, which a reader must check) or as JSON. A safe, side-effect-free query: POST only because its body may be long. Readable by whoever can read the dataset&#39;s info; not cached. Desktop transport: the bundle&#39;s layout is the FEniCSx solver&#39;s, not a stable public contract; it may change with the solver. Format: with no Accept header, or JSON and the Arrow stream at equal quality, the answer is JSON. A client that reads Arrow should send Accept: application/vnd.apache.arrow.stream alone (or rank JSON lower, for example application/json;q&#x3D;0.5).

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
        org.vcell.api.dto.data.FenicsSamplesQuery orgVcellApiDtoDataFenicsSamplesQuery = new org.vcell.api.dto.data.FenicsSamplesQuery(); // org.vcell.api.dto.data.FenicsSamplesQuery | 
        try {
            ApiResponse<org.vcell.api.dto.data.FenicsSamples> response = apiInstance.queryFenicsBundleSamplesWithHttpInfo(simulationId, jobIndex, orgVcellApiDtoDataFenicsSamplesQuery);
            System.out.println("Status code: " + response.getStatusCode());
            System.out.println("Response headers: " + response.getHeaders());
            System.out.println("Response body: " + response.getData());
        } catch (ApiException e) {
            System.err.println("Exception when calling SimulationDataApi#queryFenicsBundleSamples");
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
| **orgVcellApiDtoDataFenicsSamplesQuery** | [**org.vcell.api.dto.data.FenicsSamplesQuery**](org.vcell.api.dto.data.FenicsSamplesQuery.md)|  | |

### Return type

ApiResponse<[**org.vcell.api.dto.data.FenicsSamples**](org.vcell.api.dto.data.FenicsSamples.md)>


### Authorization

[openId](../README.md#openId)

### HTTP request headers

- **Content-Type**: application/json
- **Accept**: application/json, application/vnd.apache.arrow.stream, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
| **200** | The samples of a prefix of the rows. |  * Cache-Control - private, no-cache: revalidate before reuse. <br>  |
| **400** | Problem bad-request: the body is not JSON of this shape. Problem validation-failed: an id in the path is not valid (code invalid-id); arrays, indices or rows is missing or empty (code required); more than 16 arrays, 65,536 indices or 1,000 rows (code too-many); an array path is not a plain relative path or names no array of the bundle, indices are not strictly increasing from 0 or lie outside a row, the arrays&#39; rows differ in length, or a row is negative (code invalid-value); a row is past the arrays&#39; rows (code out-of-range); the results are not FEniCSx results (code unsupported-format). |  -  |
| **401** | Problem not-authenticated: a token was sent but is invalid or expired, or this server does not allow anonymous data reads and the caller is anonymous or its login has no linked VCell account. |  * WWW-Authenticate - Bearer <br>  |
| **403** | Problem forbidden: a token was sent for a login linked to more than one VCell account. |  -  |
| **404** | Problem not-found: no such simulation, not one the caller can read, or no such job index. Problem no-results: the simulation has no results for this job yet (it has not run, or has written nothing readable yet). While a run of the simulation is active this can turn into results: ask again later; it does not mean the run failed. |  -  |
| **406** | Problem about:blank: neither JSON nor the Arrow stream is acceptable. |  -  |
| **411** | Problem about:blank: the request has no Content-Length (a chunked body); send the body with its length. |  -  |
| **413** | Problem request-too-large: a body over 1 MB (code too-many on field body). Problem too-large: the samples need more server memory than one read may hold, or one row of the JSON form is more values than one JSON reply (ask for Arrow). Also when a caller who is not signed in (no token, or a login with no linked VCell account) asks for more than this server reads for such callers at once: sign in. |  -  |
| **415** | Problem about:blank: the body is not application/json. |  -  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **429** | Problem too-many-requests: an anonymous caller (no token, or a login with no linked VCell account) is over its share of this server, per client address: a burst of requests, a rate a second or an hour, or a number of requests at once. The limits are this server&#39;s settings (per server instance; heavier requests cost more). The member &#39;reason&#39; says which: rate, hourly or concurrency. Wait Retry-After seconds and retry, or sign in, which removes these limits. |  * Retry-After - Seconds to wait before retrying. <br>  |
| **500** | Problem internal-error: unexpected server error, such as an array that cannot be decoded. |  -  |
| **503** | Problem service-unavailable: simulation storage did not answer in time or is busy, or the server is reading too much data now. Retry after the Retry-After header&#39;s seconds. Also when this server&#39;s capacity for anonymous callers is full (sign in, or retry after Retry-After seconds). |  * Retry-After - Seconds to wait before retrying. <br>  |


## queryFieldDataFieldValues

> org.vcell.api.dto.data.FieldValues queryFieldDataFieldValues(fieldDataId, orgVcellApiDtoDataFieldValuesQuery)

Get the values of one field data variable at one saved time, with functions of the caller&#39;s own

Returns what getFieldDataFieldValues returns, for a variable that may also be one of the functions the body defines, exactly as queryFieldValues does for a job&#39;s results (docs/api-v2-3d-viewer-data-design.md §4 E2): the same body, limits and evaluation. Readable by the field data&#39;s owner and administrators only; anyone else, anonymous callers included, gets 404 (not-found), as for field data that does not exist. A POST is not cached: the response carries the valuesVersion but no ETag. Format: with no Accept header, or JSON and the Arrow stream at equal quality, the answer is JSON. A client that reads Arrow should send Accept: application/vnd.apache.arrow.stream alone (or rank JSON lower, for example application/json;q&#x3D;0.5).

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
        String fieldDataId = "301234568"; // String | The field data set.
        org.vcell.api.dto.data.FieldValuesQuery orgVcellApiDtoDataFieldValuesQuery = new org.vcell.api.dto.data.FieldValuesQuery(); // org.vcell.api.dto.data.FieldValuesQuery | 
        try {
            org.vcell.api.dto.data.FieldValues result = apiInstance.queryFieldDataFieldValues(fieldDataId, orgVcellApiDtoDataFieldValuesQuery);
            System.out.println(result);
        } catch (ApiException e) {
            System.err.println("Exception when calling SimulationDataApi#queryFieldDataFieldValues");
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
| **fieldDataId** | **String**| The field data set. | |
| **orgVcellApiDtoDataFieldValuesQuery** | [**org.vcell.api.dto.data.FieldValuesQuery**](org.vcell.api.dto.data.FieldValuesQuery.md)|  | |

### Return type

[**org.vcell.api.dto.data.FieldValues**](org.vcell.api.dto.data.FieldValues.md)


### Authorization

[openId](../README.md#openId)

### HTTP request headers

- **Content-Type**: application/json
- **Accept**: application/json, application/vnd.apache.arrow.stream, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
| **200** | The values. |  * Cache-Control - private, no-cache: revalidate before reuse. <br>  |
| **400** | Problem bad-request: the body is not JSON of this shape. Problem validation-failed: as for queryFieldValues; and the field data id is not a number (code invalid-id). |  -  |
| **401** | Problem not-authenticated: as for the field data&#39;s info. |  * WWW-Authenticate - Bearer <br>  |
| **403** | Problem forbidden: as for the field data&#39;s info. |  -  |
| **404** | Problem not-found: no such field data, or not field data the caller can read. Problem no-results: the field data&#39;s files are missing. |  -  |
| **406** | Problem about:blank: neither JSON nor the Arrow stream is acceptable. |  -  |
| **411** | Problem about:blank: the request has no Content-Length (a chunked body); send the body with its length. |  -  |
| **413** | Problem request-too-large: a body over 64 KB (code too-many on field body). Problem too-large: a function that, with the functions it uses substituted, has more than 10,000 operations or is more than 250 levels deep (code too-many on functions[i].expression; simplify the function), evaluating the functions would take more work than one request may (simplify the function), the JSON form would have more values than its limit (ask for application/vnd.apache.arrow.stream, or for one subdomain), or the field more values than one response may carry (export the results instead). |  -  |
| **415** | Problem about:blank: the body is not application/json. |  -  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **429** | Problem too-many-requests: an anonymous caller (no token, or a login with no linked VCell account) is over its share of this server, per client address: a burst of requests, a rate a second or an hour, or a number of requests at once. The limits are this server&#39;s settings (per server instance; heavier requests cost more). The member &#39;reason&#39; says which: rate, hourly or concurrency. Wait Retry-After seconds and retry, or sign in, which removes these limits. |  * Retry-After - Seconds to wait before retrying. <br>  |
| **500** | Problem internal-error: unexpected server error, such as stored values that cannot be read. |  -  |
| **503** | Problem service-unavailable: simulation storage did not answer in time or is busy, or the server is reading too much data now. Retry after the Retry-After header&#39;s seconds. Also when this server&#39;s capacity for anonymous callers is full (sign in, or retry after Retry-After seconds). |  * Retry-After - Seconds to wait before retrying. <br>  |

## queryFieldDataFieldValuesWithHttpInfo

> ApiResponse<org.vcell.api.dto.data.FieldValues> queryFieldDataFieldValues queryFieldDataFieldValuesWithHttpInfo(fieldDataId, orgVcellApiDtoDataFieldValuesQuery)

Get the values of one field data variable at one saved time, with functions of the caller&#39;s own

Returns what getFieldDataFieldValues returns, for a variable that may also be one of the functions the body defines, exactly as queryFieldValues does for a job&#39;s results (docs/api-v2-3d-viewer-data-design.md §4 E2): the same body, limits and evaluation. Readable by the field data&#39;s owner and administrators only; anyone else, anonymous callers included, gets 404 (not-found), as for field data that does not exist. A POST is not cached: the response carries the valuesVersion but no ETag. Format: with no Accept header, or JSON and the Arrow stream at equal quality, the answer is JSON. A client that reads Arrow should send Accept: application/vnd.apache.arrow.stream alone (or rank JSON lower, for example application/json;q&#x3D;0.5).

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
        String fieldDataId = "301234568"; // String | The field data set.
        org.vcell.api.dto.data.FieldValuesQuery orgVcellApiDtoDataFieldValuesQuery = new org.vcell.api.dto.data.FieldValuesQuery(); // org.vcell.api.dto.data.FieldValuesQuery | 
        try {
            ApiResponse<org.vcell.api.dto.data.FieldValues> response = apiInstance.queryFieldDataFieldValuesWithHttpInfo(fieldDataId, orgVcellApiDtoDataFieldValuesQuery);
            System.out.println("Status code: " + response.getStatusCode());
            System.out.println("Response headers: " + response.getHeaders());
            System.out.println("Response body: " + response.getData());
        } catch (ApiException e) {
            System.err.println("Exception when calling SimulationDataApi#queryFieldDataFieldValues");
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
| **fieldDataId** | **String**| The field data set. | |
| **orgVcellApiDtoDataFieldValuesQuery** | [**org.vcell.api.dto.data.FieldValuesQuery**](org.vcell.api.dto.data.FieldValuesQuery.md)|  | |

### Return type

ApiResponse<[**org.vcell.api.dto.data.FieldValues**](org.vcell.api.dto.data.FieldValues.md)>


### Authorization

[openId](../README.md#openId)

### HTTP request headers

- **Content-Type**: application/json
- **Accept**: application/json, application/vnd.apache.arrow.stream, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
| **200** | The values. |  * Cache-Control - private, no-cache: revalidate before reuse. <br>  |
| **400** | Problem bad-request: the body is not JSON of this shape. Problem validation-failed: as for queryFieldValues; and the field data id is not a number (code invalid-id). |  -  |
| **401** | Problem not-authenticated: as for the field data&#39;s info. |  * WWW-Authenticate - Bearer <br>  |
| **403** | Problem forbidden: as for the field data&#39;s info. |  -  |
| **404** | Problem not-found: no such field data, or not field data the caller can read. Problem no-results: the field data&#39;s files are missing. |  -  |
| **406** | Problem about:blank: neither JSON nor the Arrow stream is acceptable. |  -  |
| **411** | Problem about:blank: the request has no Content-Length (a chunked body); send the body with its length. |  -  |
| **413** | Problem request-too-large: a body over 64 KB (code too-many on field body). Problem too-large: a function that, with the functions it uses substituted, has more than 10,000 operations or is more than 250 levels deep (code too-many on functions[i].expression; simplify the function), evaluating the functions would take more work than one request may (simplify the function), the JSON form would have more values than its limit (ask for application/vnd.apache.arrow.stream, or for one subdomain), or the field more values than one response may carry (export the results instead). |  -  |
| **415** | Problem about:blank: the body is not application/json. |  -  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **429** | Problem too-many-requests: an anonymous caller (no token, or a login with no linked VCell account) is over its share of this server, per client address: a burst of requests, a rate a second or an hour, or a number of requests at once. The limits are this server&#39;s settings (per server instance; heavier requests cost more). The member &#39;reason&#39; says which: rate, hourly or concurrency. Wait Retry-After seconds and retry, or sign in, which removes these limits. |  * Retry-After - Seconds to wait before retrying. <br>  |
| **500** | Problem internal-error: unexpected server error, such as stored values that cannot be read. |  -  |
| **503** | Problem service-unavailable: simulation storage did not answer in time or is busy, or the server is reading too much data now. Retry after the Retry-After header&#39;s seconds. Also when this server&#39;s capacity for anonymous callers is full (sign in, or retry after Retry-After seconds). |  * Retry-After - Seconds to wait before retrying. <br>  |


## queryFieldDataLineScan

> org.vcell.api.dto.data.LineScan queryFieldDataLineScan(fieldDataId, orgVcellApiDtoDataLineScanQuery)

Get the values of field data along a sampled curve at one saved time

**Transitional (RPC-shaped).** Temporary port of RPC D4 &#x60;getLineScan&#x60; (field data) for the 2027-01-05 RPC-free desktop cutover; not the final shape of this API. Do not copy this shape or add capabilities to it; see the style guide §0, \&quot;Transitional RPC-shaped operations\&quot;.  Returns the values of a variable, a stored function or one of the body&#39;s functions at one saved time at the elements the client sampled along a drawn curve, in order: volume elements or regions of a volume selection (with, per sample, the membrane element crossed there or -1), membrane elements or regions of a membrane selection. Functions are evaluated over the whole field, as the desktop&#39;s line scans show them. JSON only. A safe, side-effect-free query: POST only because its body may be long. Readable by whoever can read the dataset&#39;s info; not cached. Finite-volume, Chombo and moving-boundary results only. As for a job&#39;s results; Readable by the field data&#39;s owner and administrators only; anyone else, anonymous callers included, gets 404 (not-found), as for field data that does not exist.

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
        String fieldDataId = "301234568"; // String | The field data set.
        org.vcell.api.dto.data.LineScanQuery orgVcellApiDtoDataLineScanQuery = new org.vcell.api.dto.data.LineScanQuery(); // org.vcell.api.dto.data.LineScanQuery | 
        try {
            org.vcell.api.dto.data.LineScan result = apiInstance.queryFieldDataLineScan(fieldDataId, orgVcellApiDtoDataLineScanQuery);
            System.out.println(result);
        } catch (ApiException e) {
            System.err.println("Exception when calling SimulationDataApi#queryFieldDataLineScan");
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
| **fieldDataId** | **String**| The field data set. | |
| **orgVcellApiDtoDataLineScanQuery** | [**org.vcell.api.dto.data.LineScanQuery**](org.vcell.api.dto.data.LineScanQuery.md)|  | |

### Return type

[**org.vcell.api.dto.data.LineScan**](org.vcell.api.dto.data.LineScan.md)


### Authorization

[openId](../README.md#openId)

### HTTP request headers

- **Content-Type**: application/json
- **Accept**: application/json, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
| **200** | The answer. |  * Cache-Control - private, no-cache: revalidate before reuse. <br>  |
| **400** | Problem bad-request: the body is not JSON of this shape. Problem validation-failed: an id in the path is not valid (code invalid-id); meshId, the window, a series, region or sample list, or a variable is missing (code required); an unknown points or region kind or selection, crossings with several series, of the wrong length or on a membrane selection, a range that is not a pair with 0 &lt;&#x3D; start &lt;&#x3D; end, a negative index, or every below 1 (code invalid-value); a time index outside info.times, toTimeIndex before fromTimeIndex, or an index outside the variable&#39;s values (code out-of-range); a name the results do not have (code unknown-name); a variable whose kind does not fit the selection or crossings, or a region with no element in its variable&#39;s domain (code wrong-domain); results that are not spatial or of another format than finite volume, Chombo or moving boundary (codes not-spatial, unsupported-format); a variable without element values here (post-processing, contour: code unsupported-variable); more elements in a region than its variable has values, or more than 50 functions (code too-many); and the function codes of queryFieldValues (expression-rejected, duplicate). The field data id is not a number (code invalid-id). |  -  |
| **401** | Problem not-authenticated: as for the field data&#39;s info. |  * WWW-Authenticate - Bearer <br>  |
| **403** | Problem forbidden: as for the field data&#39;s info. |  -  |
| **404** | Problem not-found: no such field data, not field data the caller can read, or no mesh of that meshId. Problem no-results: the field data&#39;s files are missing. |  -  |
| **406** | Problem about:blank: no representation offered is acceptable. |  -  |
| **411** | Problem about:blank: the request has no Content-Length (a chunked body); send the body with its length. |  -  |
| **413** | Problem request-too-large: a body over its limit (1 MB), more than 64 series or regions, more than 65,536 points a series, or more than 65,536 samples in a line scan (code too-many). Problem too-large: the answer would have more values than one response may carry (a line scan: more samples than the server&#39;s JSON limit), the request would read more values from storage than one request may (ask for fewer saved times per request), a time series or region statistics whose window has more saved times, counted after every, than the server&#39;s cap (512 by default; the problem&#39;s maxTimes carries it: split the window into requests of at most that many), RPC&#39;s own job-size rule, the JSON form over its limit (ask for application/vnd.apache.arrow.stream), or a function that, with the functions it uses substituted, has more than 10,000 operations or is more than 250 levels deep (code too-many on functions[i].expression; simplify the function). Also when a caller who is not signed in (no token, or a login with no linked VCell account) asks for more than this server reads for such callers at once: sign in. |  -  |
| **415** | Problem about:blank: the body is not application/json. |  -  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **429** | Problem too-many-requests: an anonymous caller (no token, or a login with no linked VCell account) is over its share of this server, per client address: a burst of requests, a rate a second or an hour, or a number of requests at once. The limits are this server&#39;s settings (per server instance; heavier requests cost more). The member &#39;reason&#39; says which: rate, hourly or concurrency. Wait Retry-After seconds and retry, or sign in, which removes these limits. |  * Retry-After - Seconds to wait before retrying. <br>  |
| **500** | Problem internal-error: unexpected server error, such as stored values that cannot be read. |  -  |
| **503** | Problem service-unavailable: simulation storage did not answer in time or is busy, or the server is reading too much data now. Retry after the Retry-After header&#39;s seconds. Also when this server&#39;s capacity for anonymous callers is full (sign in, or retry after Retry-After seconds). |  * Retry-After - Seconds to wait before retrying. <br>  |

## queryFieldDataLineScanWithHttpInfo

> ApiResponse<org.vcell.api.dto.data.LineScan> queryFieldDataLineScan queryFieldDataLineScanWithHttpInfo(fieldDataId, orgVcellApiDtoDataLineScanQuery)

Get the values of field data along a sampled curve at one saved time

**Transitional (RPC-shaped).** Temporary port of RPC D4 &#x60;getLineScan&#x60; (field data) for the 2027-01-05 RPC-free desktop cutover; not the final shape of this API. Do not copy this shape or add capabilities to it; see the style guide §0, \&quot;Transitional RPC-shaped operations\&quot;.  Returns the values of a variable, a stored function or one of the body&#39;s functions at one saved time at the elements the client sampled along a drawn curve, in order: volume elements or regions of a volume selection (with, per sample, the membrane element crossed there or -1), membrane elements or regions of a membrane selection. Functions are evaluated over the whole field, as the desktop&#39;s line scans show them. JSON only. A safe, side-effect-free query: POST only because its body may be long. Readable by whoever can read the dataset&#39;s info; not cached. Finite-volume, Chombo and moving-boundary results only. As for a job&#39;s results; Readable by the field data&#39;s owner and administrators only; anyone else, anonymous callers included, gets 404 (not-found), as for field data that does not exist.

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
        String fieldDataId = "301234568"; // String | The field data set.
        org.vcell.api.dto.data.LineScanQuery orgVcellApiDtoDataLineScanQuery = new org.vcell.api.dto.data.LineScanQuery(); // org.vcell.api.dto.data.LineScanQuery | 
        try {
            ApiResponse<org.vcell.api.dto.data.LineScan> response = apiInstance.queryFieldDataLineScanWithHttpInfo(fieldDataId, orgVcellApiDtoDataLineScanQuery);
            System.out.println("Status code: " + response.getStatusCode());
            System.out.println("Response headers: " + response.getHeaders());
            System.out.println("Response body: " + response.getData());
        } catch (ApiException e) {
            System.err.println("Exception when calling SimulationDataApi#queryFieldDataLineScan");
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
| **fieldDataId** | **String**| The field data set. | |
| **orgVcellApiDtoDataLineScanQuery** | [**org.vcell.api.dto.data.LineScanQuery**](org.vcell.api.dto.data.LineScanQuery.md)|  | |

### Return type

ApiResponse<[**org.vcell.api.dto.data.LineScan**](org.vcell.api.dto.data.LineScan.md)>


### Authorization

[openId](../README.md#openId)

### HTTP request headers

- **Content-Type**: application/json
- **Accept**: application/json, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
| **200** | The answer. |  * Cache-Control - private, no-cache: revalidate before reuse. <br>  |
| **400** | Problem bad-request: the body is not JSON of this shape. Problem validation-failed: an id in the path is not valid (code invalid-id); meshId, the window, a series, region or sample list, or a variable is missing (code required); an unknown points or region kind or selection, crossings with several series, of the wrong length or on a membrane selection, a range that is not a pair with 0 &lt;&#x3D; start &lt;&#x3D; end, a negative index, or every below 1 (code invalid-value); a time index outside info.times, toTimeIndex before fromTimeIndex, or an index outside the variable&#39;s values (code out-of-range); a name the results do not have (code unknown-name); a variable whose kind does not fit the selection or crossings, or a region with no element in its variable&#39;s domain (code wrong-domain); results that are not spatial or of another format than finite volume, Chombo or moving boundary (codes not-spatial, unsupported-format); a variable without element values here (post-processing, contour: code unsupported-variable); more elements in a region than its variable has values, or more than 50 functions (code too-many); and the function codes of queryFieldValues (expression-rejected, duplicate). The field data id is not a number (code invalid-id). |  -  |
| **401** | Problem not-authenticated: as for the field data&#39;s info. |  * WWW-Authenticate - Bearer <br>  |
| **403** | Problem forbidden: as for the field data&#39;s info. |  -  |
| **404** | Problem not-found: no such field data, not field data the caller can read, or no mesh of that meshId. Problem no-results: the field data&#39;s files are missing. |  -  |
| **406** | Problem about:blank: no representation offered is acceptable. |  -  |
| **411** | Problem about:blank: the request has no Content-Length (a chunked body); send the body with its length. |  -  |
| **413** | Problem request-too-large: a body over its limit (1 MB), more than 64 series or regions, more than 65,536 points a series, or more than 65,536 samples in a line scan (code too-many). Problem too-large: the answer would have more values than one response may carry (a line scan: more samples than the server&#39;s JSON limit), the request would read more values from storage than one request may (ask for fewer saved times per request), a time series or region statistics whose window has more saved times, counted after every, than the server&#39;s cap (512 by default; the problem&#39;s maxTimes carries it: split the window into requests of at most that many), RPC&#39;s own job-size rule, the JSON form over its limit (ask for application/vnd.apache.arrow.stream), or a function that, with the functions it uses substituted, has more than 10,000 operations or is more than 250 levels deep (code too-many on functions[i].expression; simplify the function). Also when a caller who is not signed in (no token, or a login with no linked VCell account) asks for more than this server reads for such callers at once: sign in. |  -  |
| **415** | Problem about:blank: the body is not application/json. |  -  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **429** | Problem too-many-requests: an anonymous caller (no token, or a login with no linked VCell account) is over its share of this server, per client address: a burst of requests, a rate a second or an hour, or a number of requests at once. The limits are this server&#39;s settings (per server instance; heavier requests cost more). The member &#39;reason&#39; says which: rate, hourly or concurrency. Wait Retry-After seconds and retry, or sign in, which removes these limits. |  * Retry-After - Seconds to wait before retrying. <br>  |
| **500** | Problem internal-error: unexpected server error, such as stored values that cannot be read. |  -  |
| **503** | Problem service-unavailable: simulation storage did not answer in time or is busy, or the server is reading too much data now. Retry after the Retry-After header&#39;s seconds. Also when this server&#39;s capacity for anonymous callers is full (sign in, or retry after Retry-After seconds). |  * Retry-After - Seconds to wait before retrying. <br>  |


## queryFieldDataRegionStatistics

> org.vcell.api.dto.data.RegionStatistics queryFieldDataRegionStatistics(fieldDataId, orgVcellApiDtoDataRegionStatisticsQuery)

Get statistics of field data element regions over saved times

**Transitional (RPC-shaped).** Temporary port of RPC D16 &#x60;getTimeSeriesValues&#x60; (field data region statistics) for the 2027-01-05 RPC-free desktop cutover; not the final shape of this API. Do not copy this shape or add capabilities to it; see the style guide §0, \&quot;Transitional RPC-shaped operations\&quot;.  Returns, for each region of the body (1 to 64, answered in order: a variable and element ranges [start, end] into its values, order and repeats kept), per saved time of the window: min, max, mean and sum, and, when the mesh&#39;s element sizes are known, weightedMean and integral (weighted by element volume or membrane area) with the region&#39;s size. Only the region&#39;s elements in its variable&#39;s own domain are used (count; the others are missingCount), and a non-finite value makes every statistic of that time non-finite (the statistics contract; these differ from the desktop&#39;s RPC answers where a region crosses compartments or holds NaN). As an Arrow IPC stream (one row per region and time, region-major: &#39;region&#39; int32, &#39;min&#39;, &#39;max&#39;, &#39;mean&#39;, &#39;sum&#39;, nullable &#39;weightedMean&#39; and &#39;integral&#39;; metadata vcell.meshId, vcell.timeIndexes, vcell.times, vcell.regions and vcell.rowCount) or JSON. One request reads at most the server&#39;s cap of saved times (512 by default), counted after every; a larger window is 413 too-large with the cap as the problem&#39;s maxTimes. A safe, side-effect-free query: POST only because its body may be long. Readable by whoever can read the dataset&#39;s info; not cached. Finite-volume, Chombo and moving-boundary results only. As for a job&#39;s results; Readable by the field data&#39;s owner and administrators only; anyone else, anonymous callers included, gets 404 (not-found), as for field data that does not exist. Format: with no Accept header, or JSON and the Arrow stream at equal quality, the answer is JSON. A client that reads Arrow should send Accept: application/vnd.apache.arrow.stream alone (or rank JSON lower, for example application/json;q&#x3D;0.5).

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
        String fieldDataId = "301234568"; // String | The field data set.
        org.vcell.api.dto.data.RegionStatisticsQuery orgVcellApiDtoDataRegionStatisticsQuery = new org.vcell.api.dto.data.RegionStatisticsQuery(); // org.vcell.api.dto.data.RegionStatisticsQuery | 
        try {
            org.vcell.api.dto.data.RegionStatistics result = apiInstance.queryFieldDataRegionStatistics(fieldDataId, orgVcellApiDtoDataRegionStatisticsQuery);
            System.out.println(result);
        } catch (ApiException e) {
            System.err.println("Exception when calling SimulationDataApi#queryFieldDataRegionStatistics");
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
| **fieldDataId** | **String**| The field data set. | |
| **orgVcellApiDtoDataRegionStatisticsQuery** | [**org.vcell.api.dto.data.RegionStatisticsQuery**](org.vcell.api.dto.data.RegionStatisticsQuery.md)|  | |

### Return type

[**org.vcell.api.dto.data.RegionStatistics**](org.vcell.api.dto.data.RegionStatistics.md)


### Authorization

[openId](../README.md#openId)

### HTTP request headers

- **Content-Type**: application/json
- **Accept**: application/json, application/vnd.apache.arrow.stream, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
| **200** | The answer. |  * Cache-Control - private, no-cache: revalidate before reuse. <br>  |
| **400** | Problem bad-request: the body is not JSON of this shape. Problem validation-failed: an id in the path is not valid (code invalid-id); meshId, the window, a series, region or sample list, or a variable is missing (code required); an unknown points or region kind or selection, crossings with several series, of the wrong length or on a membrane selection, a range that is not a pair with 0 &lt;&#x3D; start &lt;&#x3D; end, a negative index, or every below 1 (code invalid-value); a time index outside info.times, toTimeIndex before fromTimeIndex, or an index outside the variable&#39;s values (code out-of-range); a name the results do not have (code unknown-name); a variable whose kind does not fit the selection or crossings, or a region with no element in its variable&#39;s domain (code wrong-domain); results that are not spatial or of another format than finite volume, Chombo or moving boundary (codes not-spatial, unsupported-format); a variable without element values here (post-processing, contour: code unsupported-variable); more elements in a region than its variable has values, or more than 50 functions (code too-many); and the function codes of queryFieldValues (expression-rejected, duplicate). The field data id is not a number (code invalid-id). |  -  |
| **401** | Problem not-authenticated: as for the field data&#39;s info. |  * WWW-Authenticate - Bearer <br>  |
| **403** | Problem forbidden: as for the field data&#39;s info. |  -  |
| **404** | Problem not-found: no such field data, not field data the caller can read, or no mesh of that meshId. Problem no-results: the field data&#39;s files are missing. |  -  |
| **406** | Problem about:blank: no representation offered is acceptable. |  -  |
| **411** | Problem about:blank: the request has no Content-Length (a chunked body); send the body with its length. |  -  |
| **413** | Problem request-too-large: a body over its limit (1 MB), more than 64 series or regions, more than 65,536 points a series, or more than 65,536 samples in a line scan (code too-many). Problem too-large: the answer would have more values than one response may carry (a line scan: more samples than the server&#39;s JSON limit), the request would read more values from storage than one request may (ask for fewer saved times per request), a time series or region statistics whose window has more saved times, counted after every, than the server&#39;s cap (512 by default; the problem&#39;s maxTimes carries it: split the window into requests of at most that many), RPC&#39;s own job-size rule, the JSON form over its limit (ask for application/vnd.apache.arrow.stream), or a function that, with the functions it uses substituted, has more than 10,000 operations or is more than 250 levels deep (code too-many on functions[i].expression; simplify the function). Also when a caller who is not signed in (no token, or a login with no linked VCell account) asks for more than this server reads for such callers at once: sign in. |  -  |
| **415** | Problem about:blank: the body is not application/json. |  -  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **429** | Problem too-many-requests: an anonymous caller (no token, or a login with no linked VCell account) is over its share of this server, per client address: a burst of requests, a rate a second or an hour, or a number of requests at once. The limits are this server&#39;s settings (per server instance; heavier requests cost more). The member &#39;reason&#39; says which: rate, hourly or concurrency. Wait Retry-After seconds and retry, or sign in, which removes these limits. |  * Retry-After - Seconds to wait before retrying. <br>  |
| **500** | Problem internal-error: unexpected server error, such as stored values that cannot be read. |  -  |
| **503** | Problem service-unavailable: simulation storage did not answer in time or is busy, or the server is reading too much data now. Retry after the Retry-After header&#39;s seconds. Also when this server&#39;s capacity for anonymous callers is full (sign in, or retry after Retry-After seconds). |  * Retry-After - Seconds to wait before retrying. <br>  |

## queryFieldDataRegionStatisticsWithHttpInfo

> ApiResponse<org.vcell.api.dto.data.RegionStatistics> queryFieldDataRegionStatistics queryFieldDataRegionStatisticsWithHttpInfo(fieldDataId, orgVcellApiDtoDataRegionStatisticsQuery)

Get statistics of field data element regions over saved times

**Transitional (RPC-shaped).** Temporary port of RPC D16 &#x60;getTimeSeriesValues&#x60; (field data region statistics) for the 2027-01-05 RPC-free desktop cutover; not the final shape of this API. Do not copy this shape or add capabilities to it; see the style guide §0, \&quot;Transitional RPC-shaped operations\&quot;.  Returns, for each region of the body (1 to 64, answered in order: a variable and element ranges [start, end] into its values, order and repeats kept), per saved time of the window: min, max, mean and sum, and, when the mesh&#39;s element sizes are known, weightedMean and integral (weighted by element volume or membrane area) with the region&#39;s size. Only the region&#39;s elements in its variable&#39;s own domain are used (count; the others are missingCount), and a non-finite value makes every statistic of that time non-finite (the statistics contract; these differ from the desktop&#39;s RPC answers where a region crosses compartments or holds NaN). As an Arrow IPC stream (one row per region and time, region-major: &#39;region&#39; int32, &#39;min&#39;, &#39;max&#39;, &#39;mean&#39;, &#39;sum&#39;, nullable &#39;weightedMean&#39; and &#39;integral&#39;; metadata vcell.meshId, vcell.timeIndexes, vcell.times, vcell.regions and vcell.rowCount) or JSON. One request reads at most the server&#39;s cap of saved times (512 by default), counted after every; a larger window is 413 too-large with the cap as the problem&#39;s maxTimes. A safe, side-effect-free query: POST only because its body may be long. Readable by whoever can read the dataset&#39;s info; not cached. Finite-volume, Chombo and moving-boundary results only. As for a job&#39;s results; Readable by the field data&#39;s owner and administrators only; anyone else, anonymous callers included, gets 404 (not-found), as for field data that does not exist. Format: with no Accept header, or JSON and the Arrow stream at equal quality, the answer is JSON. A client that reads Arrow should send Accept: application/vnd.apache.arrow.stream alone (or rank JSON lower, for example application/json;q&#x3D;0.5).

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
        String fieldDataId = "301234568"; // String | The field data set.
        org.vcell.api.dto.data.RegionStatisticsQuery orgVcellApiDtoDataRegionStatisticsQuery = new org.vcell.api.dto.data.RegionStatisticsQuery(); // org.vcell.api.dto.data.RegionStatisticsQuery | 
        try {
            ApiResponse<org.vcell.api.dto.data.RegionStatistics> response = apiInstance.queryFieldDataRegionStatisticsWithHttpInfo(fieldDataId, orgVcellApiDtoDataRegionStatisticsQuery);
            System.out.println("Status code: " + response.getStatusCode());
            System.out.println("Response headers: " + response.getHeaders());
            System.out.println("Response body: " + response.getData());
        } catch (ApiException e) {
            System.err.println("Exception when calling SimulationDataApi#queryFieldDataRegionStatistics");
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
| **fieldDataId** | **String**| The field data set. | |
| **orgVcellApiDtoDataRegionStatisticsQuery** | [**org.vcell.api.dto.data.RegionStatisticsQuery**](org.vcell.api.dto.data.RegionStatisticsQuery.md)|  | |

### Return type

ApiResponse<[**org.vcell.api.dto.data.RegionStatistics**](org.vcell.api.dto.data.RegionStatistics.md)>


### Authorization

[openId](../README.md#openId)

### HTTP request headers

- **Content-Type**: application/json
- **Accept**: application/json, application/vnd.apache.arrow.stream, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
| **200** | The answer. |  * Cache-Control - private, no-cache: revalidate before reuse. <br>  |
| **400** | Problem bad-request: the body is not JSON of this shape. Problem validation-failed: an id in the path is not valid (code invalid-id); meshId, the window, a series, region or sample list, or a variable is missing (code required); an unknown points or region kind or selection, crossings with several series, of the wrong length or on a membrane selection, a range that is not a pair with 0 &lt;&#x3D; start &lt;&#x3D; end, a negative index, or every below 1 (code invalid-value); a time index outside info.times, toTimeIndex before fromTimeIndex, or an index outside the variable&#39;s values (code out-of-range); a name the results do not have (code unknown-name); a variable whose kind does not fit the selection or crossings, or a region with no element in its variable&#39;s domain (code wrong-domain); results that are not spatial or of another format than finite volume, Chombo or moving boundary (codes not-spatial, unsupported-format); a variable without element values here (post-processing, contour: code unsupported-variable); more elements in a region than its variable has values, or more than 50 functions (code too-many); and the function codes of queryFieldValues (expression-rejected, duplicate). The field data id is not a number (code invalid-id). |  -  |
| **401** | Problem not-authenticated: as for the field data&#39;s info. |  * WWW-Authenticate - Bearer <br>  |
| **403** | Problem forbidden: as for the field data&#39;s info. |  -  |
| **404** | Problem not-found: no such field data, not field data the caller can read, or no mesh of that meshId. Problem no-results: the field data&#39;s files are missing. |  -  |
| **406** | Problem about:blank: no representation offered is acceptable. |  -  |
| **411** | Problem about:blank: the request has no Content-Length (a chunked body); send the body with its length. |  -  |
| **413** | Problem request-too-large: a body over its limit (1 MB), more than 64 series or regions, more than 65,536 points a series, or more than 65,536 samples in a line scan (code too-many). Problem too-large: the answer would have more values than one response may carry (a line scan: more samples than the server&#39;s JSON limit), the request would read more values from storage than one request may (ask for fewer saved times per request), a time series or region statistics whose window has more saved times, counted after every, than the server&#39;s cap (512 by default; the problem&#39;s maxTimes carries it: split the window into requests of at most that many), RPC&#39;s own job-size rule, the JSON form over its limit (ask for application/vnd.apache.arrow.stream), or a function that, with the functions it uses substituted, has more than 10,000 operations or is more than 250 levels deep (code too-many on functions[i].expression; simplify the function). Also when a caller who is not signed in (no token, or a login with no linked VCell account) asks for more than this server reads for such callers at once: sign in. |  -  |
| **415** | Problem about:blank: the body is not application/json. |  -  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **429** | Problem too-many-requests: an anonymous caller (no token, or a login with no linked VCell account) is over its share of this server, per client address: a burst of requests, a rate a second or an hour, or a number of requests at once. The limits are this server&#39;s settings (per server instance; heavier requests cost more). The member &#39;reason&#39; says which: rate, hourly or concurrency. Wait Retry-After seconds and retry, or sign in, which removes these limits. |  * Retry-After - Seconds to wait before retrying. <br>  |
| **500** | Problem internal-error: unexpected server error, such as stored values that cannot be read. |  -  |
| **503** | Problem service-unavailable: simulation storage did not answer in time or is busy, or the server is reading too much data now. Retry after the Retry-After header&#39;s seconds. Also when this server&#39;s capacity for anonymous callers is full (sign in, or retry after Retry-After seconds). |  * Retry-After - Seconds to wait before retrying. <br>  |


## queryFieldDataTimeSeries

> org.vcell.api.dto.data.TimeSeries queryFieldDataTimeSeries(fieldDataId, orgVcellApiDtoDataTimeSeriesQuery)

Get the values of field data at element indexes over saved times

**Transitional (RPC-shaped).** Temporary port of RPC D16 &#x60;getTimeSeriesValues&#x60; (field data) for the 2027-01-05 RPC-free desktop cutover; not the final shape of this API. Do not copy this shape or add capabilities to it; see the style guide §0, \&quot;Transitional RPC-shaped operations\&quot;.  Returns, for each series of the body (1 to 64, answered in order: a variable, a stored function or one of the body&#39;s functions, and up to 65,536 element indexes into its values: volume elements, membrane elements, volume regions or membrane regions by its kind), its values at those elements at each saved time of the window (fromTimeIndex to toTimeIndex, every every-th), as the desktop&#39;s time plots and kymographs read them. A single series may give, per index, the membrane element crossed there (crossingMembraneIndices, -1 for none), whose adjacent value replaces the volume value as the desktop&#39;s line plots show it. Values are in [series][point][time] order. As an Arrow IPC stream (one float64 column &#39;value&#39;; schema metadata vcell.meshId, vcell.timeIndexes, vcell.times, vcell.series and vcell.rowCount, which a reader must check) or JSON. One request reads at most the server&#39;s cap of saved times (512 by default), counted after every; a larger window is 413 too-large with the cap as the problem&#39;s maxTimes: split it into requests of at most that many. A safe, side-effect-free query: POST only because its body may be long. Readable by whoever can read the dataset&#39;s info; not cached. Finite-volume, Chombo and moving-boundary results only. As for a job&#39;s results; Readable by the field data&#39;s owner and administrators only; anyone else, anonymous callers included, gets 404 (not-found), as for field data that does not exist. Format: with no Accept header, or JSON and the Arrow stream at equal quality, the answer is JSON. A client that reads Arrow should send Accept: application/vnd.apache.arrow.stream alone (or rank JSON lower, for example application/json;q&#x3D;0.5).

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
        String fieldDataId = "301234568"; // String | The field data set.
        org.vcell.api.dto.data.TimeSeriesQuery orgVcellApiDtoDataTimeSeriesQuery = new org.vcell.api.dto.data.TimeSeriesQuery(); // org.vcell.api.dto.data.TimeSeriesQuery | 
        try {
            org.vcell.api.dto.data.TimeSeries result = apiInstance.queryFieldDataTimeSeries(fieldDataId, orgVcellApiDtoDataTimeSeriesQuery);
            System.out.println(result);
        } catch (ApiException e) {
            System.err.println("Exception when calling SimulationDataApi#queryFieldDataTimeSeries");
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
| **fieldDataId** | **String**| The field data set. | |
| **orgVcellApiDtoDataTimeSeriesQuery** | [**org.vcell.api.dto.data.TimeSeriesQuery**](org.vcell.api.dto.data.TimeSeriesQuery.md)|  | |

### Return type

[**org.vcell.api.dto.data.TimeSeries**](org.vcell.api.dto.data.TimeSeries.md)


### Authorization

[openId](../README.md#openId)

### HTTP request headers

- **Content-Type**: application/json
- **Accept**: application/json, application/vnd.apache.arrow.stream, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
| **200** | The answer. |  * Cache-Control - private, no-cache: revalidate before reuse. <br>  |
| **400** | Problem bad-request: the body is not JSON of this shape. Problem validation-failed: an id in the path is not valid (code invalid-id); meshId, the window, a series, region or sample list, or a variable is missing (code required); an unknown points or region kind or selection, crossings with several series, of the wrong length or on a membrane selection, a range that is not a pair with 0 &lt;&#x3D; start &lt;&#x3D; end, a negative index, or every below 1 (code invalid-value); a time index outside info.times, toTimeIndex before fromTimeIndex, or an index outside the variable&#39;s values (code out-of-range); a name the results do not have (code unknown-name); a variable whose kind does not fit the selection or crossings, or a region with no element in its variable&#39;s domain (code wrong-domain); results that are not spatial or of another format than finite volume, Chombo or moving boundary (codes not-spatial, unsupported-format); a variable without element values here (post-processing, contour: code unsupported-variable); more elements in a region than its variable has values, or more than 50 functions (code too-many); and the function codes of queryFieldValues (expression-rejected, duplicate). The field data id is not a number (code invalid-id). |  -  |
| **401** | Problem not-authenticated: as for the field data&#39;s info. |  * WWW-Authenticate - Bearer <br>  |
| **403** | Problem forbidden: as for the field data&#39;s info. |  -  |
| **404** | Problem not-found: no such field data, not field data the caller can read, or no mesh of that meshId. Problem no-results: the field data&#39;s files are missing. |  -  |
| **406** | Problem about:blank: no representation offered is acceptable. |  -  |
| **411** | Problem about:blank: the request has no Content-Length (a chunked body); send the body with its length. |  -  |
| **413** | Problem request-too-large: a body over its limit (1 MB), more than 64 series or regions, more than 65,536 points a series, or more than 65,536 samples in a line scan (code too-many). Problem too-large: the answer would have more values than one response may carry (a line scan: more samples than the server&#39;s JSON limit), the request would read more values from storage than one request may (ask for fewer saved times per request), a time series or region statistics whose window has more saved times, counted after every, than the server&#39;s cap (512 by default; the problem&#39;s maxTimes carries it: split the window into requests of at most that many), RPC&#39;s own job-size rule, the JSON form over its limit (ask for application/vnd.apache.arrow.stream), or a function that, with the functions it uses substituted, has more than 10,000 operations or is more than 250 levels deep (code too-many on functions[i].expression; simplify the function). Also when a caller who is not signed in (no token, or a login with no linked VCell account) asks for more than this server reads for such callers at once: sign in. |  -  |
| **415** | Problem about:blank: the body is not application/json. |  -  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **429** | Problem too-many-requests: an anonymous caller (no token, or a login with no linked VCell account) is over its share of this server, per client address: a burst of requests, a rate a second or an hour, or a number of requests at once. The limits are this server&#39;s settings (per server instance; heavier requests cost more). The member &#39;reason&#39; says which: rate, hourly or concurrency. Wait Retry-After seconds and retry, or sign in, which removes these limits. |  * Retry-After - Seconds to wait before retrying. <br>  |
| **500** | Problem internal-error: unexpected server error, such as stored values that cannot be read. |  -  |
| **503** | Problem service-unavailable: simulation storage did not answer in time or is busy, or the server is reading too much data now. Retry after the Retry-After header&#39;s seconds. Also when this server&#39;s capacity for anonymous callers is full (sign in, or retry after Retry-After seconds). |  * Retry-After - Seconds to wait before retrying. <br>  |

## queryFieldDataTimeSeriesWithHttpInfo

> ApiResponse<org.vcell.api.dto.data.TimeSeries> queryFieldDataTimeSeries queryFieldDataTimeSeriesWithHttpInfo(fieldDataId, orgVcellApiDtoDataTimeSeriesQuery)

Get the values of field data at element indexes over saved times

**Transitional (RPC-shaped).** Temporary port of RPC D16 &#x60;getTimeSeriesValues&#x60; (field data) for the 2027-01-05 RPC-free desktop cutover; not the final shape of this API. Do not copy this shape or add capabilities to it; see the style guide §0, \&quot;Transitional RPC-shaped operations\&quot;.  Returns, for each series of the body (1 to 64, answered in order: a variable, a stored function or one of the body&#39;s functions, and up to 65,536 element indexes into its values: volume elements, membrane elements, volume regions or membrane regions by its kind), its values at those elements at each saved time of the window (fromTimeIndex to toTimeIndex, every every-th), as the desktop&#39;s time plots and kymographs read them. A single series may give, per index, the membrane element crossed there (crossingMembraneIndices, -1 for none), whose adjacent value replaces the volume value as the desktop&#39;s line plots show it. Values are in [series][point][time] order. As an Arrow IPC stream (one float64 column &#39;value&#39;; schema metadata vcell.meshId, vcell.timeIndexes, vcell.times, vcell.series and vcell.rowCount, which a reader must check) or JSON. One request reads at most the server&#39;s cap of saved times (512 by default), counted after every; a larger window is 413 too-large with the cap as the problem&#39;s maxTimes: split it into requests of at most that many. A safe, side-effect-free query: POST only because its body may be long. Readable by whoever can read the dataset&#39;s info; not cached. Finite-volume, Chombo and moving-boundary results only. As for a job&#39;s results; Readable by the field data&#39;s owner and administrators only; anyone else, anonymous callers included, gets 404 (not-found), as for field data that does not exist. Format: with no Accept header, or JSON and the Arrow stream at equal quality, the answer is JSON. A client that reads Arrow should send Accept: application/vnd.apache.arrow.stream alone (or rank JSON lower, for example application/json;q&#x3D;0.5).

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
        String fieldDataId = "301234568"; // String | The field data set.
        org.vcell.api.dto.data.TimeSeriesQuery orgVcellApiDtoDataTimeSeriesQuery = new org.vcell.api.dto.data.TimeSeriesQuery(); // org.vcell.api.dto.data.TimeSeriesQuery | 
        try {
            ApiResponse<org.vcell.api.dto.data.TimeSeries> response = apiInstance.queryFieldDataTimeSeriesWithHttpInfo(fieldDataId, orgVcellApiDtoDataTimeSeriesQuery);
            System.out.println("Status code: " + response.getStatusCode());
            System.out.println("Response headers: " + response.getHeaders());
            System.out.println("Response body: " + response.getData());
        } catch (ApiException e) {
            System.err.println("Exception when calling SimulationDataApi#queryFieldDataTimeSeries");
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
| **fieldDataId** | **String**| The field data set. | |
| **orgVcellApiDtoDataTimeSeriesQuery** | [**org.vcell.api.dto.data.TimeSeriesQuery**](org.vcell.api.dto.data.TimeSeriesQuery.md)|  | |

### Return type

ApiResponse<[**org.vcell.api.dto.data.TimeSeries**](org.vcell.api.dto.data.TimeSeries.md)>


### Authorization

[openId](../README.md#openId)

### HTTP request headers

- **Content-Type**: application/json
- **Accept**: application/json, application/vnd.apache.arrow.stream, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
| **200** | The answer. |  * Cache-Control - private, no-cache: revalidate before reuse. <br>  |
| **400** | Problem bad-request: the body is not JSON of this shape. Problem validation-failed: an id in the path is not valid (code invalid-id); meshId, the window, a series, region or sample list, or a variable is missing (code required); an unknown points or region kind or selection, crossings with several series, of the wrong length or on a membrane selection, a range that is not a pair with 0 &lt;&#x3D; start &lt;&#x3D; end, a negative index, or every below 1 (code invalid-value); a time index outside info.times, toTimeIndex before fromTimeIndex, or an index outside the variable&#39;s values (code out-of-range); a name the results do not have (code unknown-name); a variable whose kind does not fit the selection or crossings, or a region with no element in its variable&#39;s domain (code wrong-domain); results that are not spatial or of another format than finite volume, Chombo or moving boundary (codes not-spatial, unsupported-format); a variable without element values here (post-processing, contour: code unsupported-variable); more elements in a region than its variable has values, or more than 50 functions (code too-many); and the function codes of queryFieldValues (expression-rejected, duplicate). The field data id is not a number (code invalid-id). |  -  |
| **401** | Problem not-authenticated: as for the field data&#39;s info. |  * WWW-Authenticate - Bearer <br>  |
| **403** | Problem forbidden: as for the field data&#39;s info. |  -  |
| **404** | Problem not-found: no such field data, not field data the caller can read, or no mesh of that meshId. Problem no-results: the field data&#39;s files are missing. |  -  |
| **406** | Problem about:blank: no representation offered is acceptable. |  -  |
| **411** | Problem about:blank: the request has no Content-Length (a chunked body); send the body with its length. |  -  |
| **413** | Problem request-too-large: a body over its limit (1 MB), more than 64 series or regions, more than 65,536 points a series, or more than 65,536 samples in a line scan (code too-many). Problem too-large: the answer would have more values than one response may carry (a line scan: more samples than the server&#39;s JSON limit), the request would read more values from storage than one request may (ask for fewer saved times per request), a time series or region statistics whose window has more saved times, counted after every, than the server&#39;s cap (512 by default; the problem&#39;s maxTimes carries it: split the window into requests of at most that many), RPC&#39;s own job-size rule, the JSON form over its limit (ask for application/vnd.apache.arrow.stream), or a function that, with the functions it uses substituted, has more than 10,000 operations or is more than 250 levels deep (code too-many on functions[i].expression; simplify the function). Also when a caller who is not signed in (no token, or a login with no linked VCell account) asks for more than this server reads for such callers at once: sign in. |  -  |
| **415** | Problem about:blank: the body is not application/json. |  -  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **429** | Problem too-many-requests: an anonymous caller (no token, or a login with no linked VCell account) is over its share of this server, per client address: a burst of requests, a rate a second or an hour, or a number of requests at once. The limits are this server&#39;s settings (per server instance; heavier requests cost more). The member &#39;reason&#39; says which: rate, hourly or concurrency. Wait Retry-After seconds and retry, or sign in, which removes these limits. |  * Retry-After - Seconds to wait before retrying. <br>  |
| **500** | Problem internal-error: unexpected server error, such as stored values that cannot be read. |  -  |
| **503** | Problem service-unavailable: simulation storage did not answer in time or is busy, or the server is reading too much data now. Retry after the Retry-After header&#39;s seconds. Also when this server&#39;s capacity for anonymous callers is full (sign in, or retry after Retry-After seconds). |  * Retry-After - Seconds to wait before retrying. <br>  |


## queryFieldValues

> org.vcell.api.dto.data.FieldValues queryFieldValues(simulationId, jobIndex, orgVcellApiDtoDataFieldValuesQuery)

Get the values of one variable at one saved time, with functions of the caller&#39;s own

Returns what getFieldValues returns, for a variable that may also be one of the functions the body defines: expressions of the dataset&#39;s variables, its stored functions, t, x, y, z and each other, in VCell&#39;s infix syntax, evaluated on the server as the desktop&#39;s own output functions are. Each function may give the compartment or membrane it is defined on (values outside it are missing) and its kind (one value per volume element, membrane element, volume region or membrane region; inferred from its variables when absent). At most 50 functions in a body of at most 64 KB; an expression calls only the built-in math functions and vcRegionVolume, vcRegionArea, normalX, normalY and vcGrad (field data functions are refused); each, with the functions it uses substituted, has at most 10,000 operations 250 levels deep, and its evaluation over the field&#39;s values is limited in work. Readable by whoever can read the dataset&#39;s info. A POST is not cached: the response carries the valuesVersion but no ETag, and conditional headers are ignored. Format: with no Accept header, or JSON and the Arrow stream at equal quality, the answer is JSON. A client that reads Arrow should send Accept: application/vnd.apache.arrow.stream alone (or rank JSON lower, for example application/json;q&#x3D;0.5).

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
        org.vcell.api.dto.data.FieldValuesQuery orgVcellApiDtoDataFieldValuesQuery = new org.vcell.api.dto.data.FieldValuesQuery(); // org.vcell.api.dto.data.FieldValuesQuery | 
        try {
            org.vcell.api.dto.data.FieldValues result = apiInstance.queryFieldValues(simulationId, jobIndex, orgVcellApiDtoDataFieldValuesQuery);
            System.out.println(result);
        } catch (ApiException e) {
            System.err.println("Exception when calling SimulationDataApi#queryFieldValues");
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
| **orgVcellApiDtoDataFieldValuesQuery** | [**org.vcell.api.dto.data.FieldValuesQuery**](org.vcell.api.dto.data.FieldValuesQuery.md)|  | |

### Return type

[**org.vcell.api.dto.data.FieldValues**](org.vcell.api.dto.data.FieldValues.md)


### Authorization

[openId](../README.md#openId)

### HTTP request headers

- **Content-Type**: application/json
- **Accept**: application/json, application/vnd.apache.arrow.stream, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
| **200** | The values. |  * Cache-Control - private, no-cache: revalidate before reuse. <br>  |
| **400** | Problem bad-request: the body is not JSON of this shape. Problem validation-failed: an id in the path is not valid (code invalid-id); variable or timeIndex is missing, or a function has no name or expression (code required); subdomain is empty, a function&#39;s name is not an identifier or is reserved, its domain is empty or its kind has no field values (code invalid-value); two functions, or a function and the results, have the same name (code duplicate); a function does not parse, calls a function it may not call, uses a name that is neither the results&#39; nor the query&#39;s, uses functions in a cycle, or cannot be evaluated on these results (code expression-rejected); more than 50 functions (code too-many); and, as for getFieldValues, out-of-range, unknown-name (also for a function&#39;s domain), wrong-domain, unsupported-variable and not-spatial. |  -  |
| **401** | Problem not-authenticated: a token was sent but is invalid or expired, or this server does not allow anonymous data reads and the caller is anonymous or its login has no linked VCell account. |  * WWW-Authenticate - Bearer <br>  |
| **403** | Problem forbidden: a token was sent for a login linked to more than one VCell account. |  -  |
| **404** | Problem not-found: no such simulation, not one the caller can read, or no such job index. Problem no-results: the simulation has no results for this job yet (it has not run, or has written nothing readable yet). While a run of the simulation is active this can turn into results: ask again later; it does not mean the run failed. |  -  |
| **406** | Problem about:blank: neither JSON nor the Arrow stream is acceptable. |  -  |
| **411** | Problem about:blank: the request has no Content-Length (a chunked body); send the body with its length. |  -  |
| **413** | Problem request-too-large: a body over 64 KB (code too-many on field body). Problem too-large: a function that, with the functions it uses substituted, has more than 10,000 operations or is more than 250 levels deep (code too-many on functions[i].expression; simplify the function), evaluating the functions would take more work than one request may (simplify the function), the JSON form would have more values than its limit (ask for application/vnd.apache.arrow.stream, or for one subdomain), or the field more values than one response may carry (export the results instead). Also when a caller who is not signed in (no token, or a login with no linked VCell account) asks for more than this server reads for such callers at once: sign in. |  -  |
| **415** | Problem about:blank: the body is not application/json. |  -  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **429** | Problem too-many-requests: an anonymous caller (no token, or a login with no linked VCell account) is over its share of this server, per client address: a burst of requests, a rate a second or an hour, or a number of requests at once. The limits are this server&#39;s settings (per server instance; heavier requests cost more). The member &#39;reason&#39; says which: rate, hourly or concurrency. Wait Retry-After seconds and retry, or sign in, which removes these limits. |  * Retry-After - Seconds to wait before retrying. <br>  |
| **500** | Problem internal-error: unexpected server error, such as stored values that cannot be read. |  -  |
| **503** | Problem service-unavailable: simulation storage did not answer in time or is busy, or the server is reading too much data now. Retry after the Retry-After header&#39;s seconds. Also when this server&#39;s capacity for anonymous callers is full (sign in, or retry after Retry-After seconds). |  * Retry-After - Seconds to wait before retrying. <br>  |

## queryFieldValuesWithHttpInfo

> ApiResponse<org.vcell.api.dto.data.FieldValues> queryFieldValues queryFieldValuesWithHttpInfo(simulationId, jobIndex, orgVcellApiDtoDataFieldValuesQuery)

Get the values of one variable at one saved time, with functions of the caller&#39;s own

Returns what getFieldValues returns, for a variable that may also be one of the functions the body defines: expressions of the dataset&#39;s variables, its stored functions, t, x, y, z and each other, in VCell&#39;s infix syntax, evaluated on the server as the desktop&#39;s own output functions are. Each function may give the compartment or membrane it is defined on (values outside it are missing) and its kind (one value per volume element, membrane element, volume region or membrane region; inferred from its variables when absent). At most 50 functions in a body of at most 64 KB; an expression calls only the built-in math functions and vcRegionVolume, vcRegionArea, normalX, normalY and vcGrad (field data functions are refused); each, with the functions it uses substituted, has at most 10,000 operations 250 levels deep, and its evaluation over the field&#39;s values is limited in work. Readable by whoever can read the dataset&#39;s info. A POST is not cached: the response carries the valuesVersion but no ETag, and conditional headers are ignored. Format: with no Accept header, or JSON and the Arrow stream at equal quality, the answer is JSON. A client that reads Arrow should send Accept: application/vnd.apache.arrow.stream alone (or rank JSON lower, for example application/json;q&#x3D;0.5).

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
        org.vcell.api.dto.data.FieldValuesQuery orgVcellApiDtoDataFieldValuesQuery = new org.vcell.api.dto.data.FieldValuesQuery(); // org.vcell.api.dto.data.FieldValuesQuery | 
        try {
            ApiResponse<org.vcell.api.dto.data.FieldValues> response = apiInstance.queryFieldValuesWithHttpInfo(simulationId, jobIndex, orgVcellApiDtoDataFieldValuesQuery);
            System.out.println("Status code: " + response.getStatusCode());
            System.out.println("Response headers: " + response.getHeaders());
            System.out.println("Response body: " + response.getData());
        } catch (ApiException e) {
            System.err.println("Exception when calling SimulationDataApi#queryFieldValues");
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
| **orgVcellApiDtoDataFieldValuesQuery** | [**org.vcell.api.dto.data.FieldValuesQuery**](org.vcell.api.dto.data.FieldValuesQuery.md)|  | |

### Return type

ApiResponse<[**org.vcell.api.dto.data.FieldValues**](org.vcell.api.dto.data.FieldValues.md)>


### Authorization

[openId](../README.md#openId)

### HTTP request headers

- **Content-Type**: application/json
- **Accept**: application/json, application/vnd.apache.arrow.stream, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
| **200** | The values. |  * Cache-Control - private, no-cache: revalidate before reuse. <br>  |
| **400** | Problem bad-request: the body is not JSON of this shape. Problem validation-failed: an id in the path is not valid (code invalid-id); variable or timeIndex is missing, or a function has no name or expression (code required); subdomain is empty, a function&#39;s name is not an identifier or is reserved, its domain is empty or its kind has no field values (code invalid-value); two functions, or a function and the results, have the same name (code duplicate); a function does not parse, calls a function it may not call, uses a name that is neither the results&#39; nor the query&#39;s, uses functions in a cycle, or cannot be evaluated on these results (code expression-rejected); more than 50 functions (code too-many); and, as for getFieldValues, out-of-range, unknown-name (also for a function&#39;s domain), wrong-domain, unsupported-variable and not-spatial. |  -  |
| **401** | Problem not-authenticated: a token was sent but is invalid or expired, or this server does not allow anonymous data reads and the caller is anonymous or its login has no linked VCell account. |  * WWW-Authenticate - Bearer <br>  |
| **403** | Problem forbidden: a token was sent for a login linked to more than one VCell account. |  -  |
| **404** | Problem not-found: no such simulation, not one the caller can read, or no such job index. Problem no-results: the simulation has no results for this job yet (it has not run, or has written nothing readable yet). While a run of the simulation is active this can turn into results: ask again later; it does not mean the run failed. |  -  |
| **406** | Problem about:blank: neither JSON nor the Arrow stream is acceptable. |  -  |
| **411** | Problem about:blank: the request has no Content-Length (a chunked body); send the body with its length. |  -  |
| **413** | Problem request-too-large: a body over 64 KB (code too-many on field body). Problem too-large: a function that, with the functions it uses substituted, has more than 10,000 operations or is more than 250 levels deep (code too-many on functions[i].expression; simplify the function), evaluating the functions would take more work than one request may (simplify the function), the JSON form would have more values than its limit (ask for application/vnd.apache.arrow.stream, or for one subdomain), or the field more values than one response may carry (export the results instead). Also when a caller who is not signed in (no token, or a login with no linked VCell account) asks for more than this server reads for such callers at once: sign in. |  -  |
| **415** | Problem about:blank: the body is not application/json. |  -  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **429** | Problem too-many-requests: an anonymous caller (no token, or a login with no linked VCell account) is over its share of this server, per client address: a burst of requests, a rate a second or an hour, or a number of requests at once. The limits are this server&#39;s settings (per server instance; heavier requests cost more). The member &#39;reason&#39; says which: rate, hourly or concurrency. Wait Retry-After seconds and retry, or sign in, which removes these limits. |  * Retry-After - Seconds to wait before retrying. <br>  |
| **500** | Problem internal-error: unexpected server error, such as stored values that cannot be read. |  -  |
| **503** | Problem service-unavailable: simulation storage did not answer in time or is busy, or the server is reading too much data now. Retry after the Retry-After header&#39;s seconds. Also when this server&#39;s capacity for anonymous callers is full (sign in, or retry after Retry-After seconds). |  * Retry-After - Seconds to wait before retrying. <br>  |


## queryLineScan

> org.vcell.api.dto.data.LineScan queryLineScan(simulationId, jobIndex, orgVcellApiDtoDataLineScanQuery)

Get the values along a sampled curve at one saved time

**Transitional (RPC-shaped).** Temporary port of RPC D4 &#x60;getLineScan&#x60; for the 2027-01-05 RPC-free desktop cutover; not the final shape of this API. Do not copy this shape or add capabilities to it; see the style guide §0, \&quot;Transitional RPC-shaped operations\&quot;.  Returns the values of a variable, a stored function or one of the body&#39;s functions at one saved time at the elements the client sampled along a drawn curve, in order: volume elements or regions of a volume selection (with, per sample, the membrane element crossed there or -1), membrane elements or regions of a membrane selection. Functions are evaluated over the whole field, as the desktop&#39;s line scans show them. JSON only. A safe, side-effect-free query: POST only because its body may be long. Readable by whoever can read the dataset&#39;s info; not cached. Finite-volume, Chombo and moving-boundary results only.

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
        org.vcell.api.dto.data.LineScanQuery orgVcellApiDtoDataLineScanQuery = new org.vcell.api.dto.data.LineScanQuery(); // org.vcell.api.dto.data.LineScanQuery | 
        try {
            org.vcell.api.dto.data.LineScan result = apiInstance.queryLineScan(simulationId, jobIndex, orgVcellApiDtoDataLineScanQuery);
            System.out.println(result);
        } catch (ApiException e) {
            System.err.println("Exception when calling SimulationDataApi#queryLineScan");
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
| **orgVcellApiDtoDataLineScanQuery** | [**org.vcell.api.dto.data.LineScanQuery**](org.vcell.api.dto.data.LineScanQuery.md)|  | |

### Return type

[**org.vcell.api.dto.data.LineScan**](org.vcell.api.dto.data.LineScan.md)


### Authorization

[openId](../README.md#openId)

### HTTP request headers

- **Content-Type**: application/json
- **Accept**: application/json, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
| **200** | The values, one per sample. |  * Cache-Control - private, no-cache: revalidate before reuse. <br>  |
| **400** | Problem bad-request: the body is not JSON of this shape. Problem validation-failed: an id in the path is not valid (code invalid-id); meshId, the window, a series, region or sample list, or a variable is missing (code required); an unknown points or region kind or selection, crossings with several series, of the wrong length or on a membrane selection, a range that is not a pair with 0 &lt;&#x3D; start &lt;&#x3D; end, a negative index, or every below 1 (code invalid-value); a time index outside info.times, toTimeIndex before fromTimeIndex, or an index outside the variable&#39;s values (code out-of-range); a name the results do not have (code unknown-name); a variable whose kind does not fit the selection or crossings, or a region with no element in its variable&#39;s domain (code wrong-domain); results that are not spatial or of another format than finite volume, Chombo or moving boundary (codes not-spatial, unsupported-format); a variable without element values here (post-processing, contour: code unsupported-variable); more elements in a region than its variable has values, or more than 50 functions (code too-many); and the function codes of queryFieldValues (expression-rejected, duplicate). |  -  |
| **401** | Problem not-authenticated: a token was sent but is invalid or expired, or this server does not allow anonymous data reads and the caller is anonymous or its login has no linked VCell account. |  * WWW-Authenticate - Bearer <br>  |
| **403** | Problem forbidden: a token was sent for a login linked to more than one VCell account. |  -  |
| **404** | Problem not-found: no such simulation, not one the caller can read, or no such job index. Problem no-results: the simulation has no results for this job yet (it has not run, or has written nothing readable yet). While a run of the simulation is active this can turn into results: ask again later; it does not mean the run failed. Also no mesh of that meshId, and for a line scan no values of the variable at that time. |  -  |
| **406** | Problem about:blank: JSON is not acceptable. |  -  |
| **411** | Problem about:blank: the request has no Content-Length (a chunked body); send the body with its length. |  -  |
| **413** | Problem request-too-large: a body over its limit (1 MB), more than 64 series or regions, more than 65,536 points a series, or more than 65,536 samples in a line scan (code too-many). Problem too-large: the answer would have more values than one response may carry (a line scan: more samples than the server&#39;s JSON limit), the request would read more values from storage than one request may (ask for fewer saved times per request), a time series or region statistics whose window has more saved times, counted after every, than the server&#39;s cap (512 by default; the problem&#39;s maxTimes carries it: split the window into requests of at most that many), RPC&#39;s own job-size rule, the JSON form over its limit (ask for application/vnd.apache.arrow.stream), or a function that, with the functions it uses substituted, has more than 10,000 operations or is more than 250 levels deep (code too-many on functions[i].expression; simplify the function). Also when a caller who is not signed in (no token, or a login with no linked VCell account) asks for more than this server reads for such callers at once: sign in. |  -  |
| **415** | Problem about:blank: the body is not application/json. |  -  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **429** | Problem too-many-requests: an anonymous caller (no token, or a login with no linked VCell account) is over its share of this server, per client address: a burst of requests, a rate a second or an hour, or a number of requests at once. The limits are this server&#39;s settings (per server instance; heavier requests cost more). The member &#39;reason&#39; says which: rate, hourly or concurrency. Wait Retry-After seconds and retry, or sign in, which removes these limits. |  * Retry-After - Seconds to wait before retrying. <br>  |
| **500** | Problem internal-error: unexpected server error, such as stored values that cannot be read. |  -  |
| **503** | Problem service-unavailable: simulation storage did not answer in time or is busy, or the server is reading too much data now. Retry after the Retry-After header&#39;s seconds. Also when this server&#39;s capacity for anonymous callers is full (sign in, or retry after Retry-After seconds). |  * Retry-After - Seconds to wait before retrying. <br>  |

## queryLineScanWithHttpInfo

> ApiResponse<org.vcell.api.dto.data.LineScan> queryLineScan queryLineScanWithHttpInfo(simulationId, jobIndex, orgVcellApiDtoDataLineScanQuery)

Get the values along a sampled curve at one saved time

**Transitional (RPC-shaped).** Temporary port of RPC D4 &#x60;getLineScan&#x60; for the 2027-01-05 RPC-free desktop cutover; not the final shape of this API. Do not copy this shape or add capabilities to it; see the style guide §0, \&quot;Transitional RPC-shaped operations\&quot;.  Returns the values of a variable, a stored function or one of the body&#39;s functions at one saved time at the elements the client sampled along a drawn curve, in order: volume elements or regions of a volume selection (with, per sample, the membrane element crossed there or -1), membrane elements or regions of a membrane selection. Functions are evaluated over the whole field, as the desktop&#39;s line scans show them. JSON only. A safe, side-effect-free query: POST only because its body may be long. Readable by whoever can read the dataset&#39;s info; not cached. Finite-volume, Chombo and moving-boundary results only.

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
        org.vcell.api.dto.data.LineScanQuery orgVcellApiDtoDataLineScanQuery = new org.vcell.api.dto.data.LineScanQuery(); // org.vcell.api.dto.data.LineScanQuery | 
        try {
            ApiResponse<org.vcell.api.dto.data.LineScan> response = apiInstance.queryLineScanWithHttpInfo(simulationId, jobIndex, orgVcellApiDtoDataLineScanQuery);
            System.out.println("Status code: " + response.getStatusCode());
            System.out.println("Response headers: " + response.getHeaders());
            System.out.println("Response body: " + response.getData());
        } catch (ApiException e) {
            System.err.println("Exception when calling SimulationDataApi#queryLineScan");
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
| **orgVcellApiDtoDataLineScanQuery** | [**org.vcell.api.dto.data.LineScanQuery**](org.vcell.api.dto.data.LineScanQuery.md)|  | |

### Return type

ApiResponse<[**org.vcell.api.dto.data.LineScan**](org.vcell.api.dto.data.LineScan.md)>


### Authorization

[openId](../README.md#openId)

### HTTP request headers

- **Content-Type**: application/json
- **Accept**: application/json, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
| **200** | The values, one per sample. |  * Cache-Control - private, no-cache: revalidate before reuse. <br>  |
| **400** | Problem bad-request: the body is not JSON of this shape. Problem validation-failed: an id in the path is not valid (code invalid-id); meshId, the window, a series, region or sample list, or a variable is missing (code required); an unknown points or region kind or selection, crossings with several series, of the wrong length or on a membrane selection, a range that is not a pair with 0 &lt;&#x3D; start &lt;&#x3D; end, a negative index, or every below 1 (code invalid-value); a time index outside info.times, toTimeIndex before fromTimeIndex, or an index outside the variable&#39;s values (code out-of-range); a name the results do not have (code unknown-name); a variable whose kind does not fit the selection or crossings, or a region with no element in its variable&#39;s domain (code wrong-domain); results that are not spatial or of another format than finite volume, Chombo or moving boundary (codes not-spatial, unsupported-format); a variable without element values here (post-processing, contour: code unsupported-variable); more elements in a region than its variable has values, or more than 50 functions (code too-many); and the function codes of queryFieldValues (expression-rejected, duplicate). |  -  |
| **401** | Problem not-authenticated: a token was sent but is invalid or expired, or this server does not allow anonymous data reads and the caller is anonymous or its login has no linked VCell account. |  * WWW-Authenticate - Bearer <br>  |
| **403** | Problem forbidden: a token was sent for a login linked to more than one VCell account. |  -  |
| **404** | Problem not-found: no such simulation, not one the caller can read, or no such job index. Problem no-results: the simulation has no results for this job yet (it has not run, or has written nothing readable yet). While a run of the simulation is active this can turn into results: ask again later; it does not mean the run failed. Also no mesh of that meshId, and for a line scan no values of the variable at that time. |  -  |
| **406** | Problem about:blank: JSON is not acceptable. |  -  |
| **411** | Problem about:blank: the request has no Content-Length (a chunked body); send the body with its length. |  -  |
| **413** | Problem request-too-large: a body over its limit (1 MB), more than 64 series or regions, more than 65,536 points a series, or more than 65,536 samples in a line scan (code too-many). Problem too-large: the answer would have more values than one response may carry (a line scan: more samples than the server&#39;s JSON limit), the request would read more values from storage than one request may (ask for fewer saved times per request), a time series or region statistics whose window has more saved times, counted after every, than the server&#39;s cap (512 by default; the problem&#39;s maxTimes carries it: split the window into requests of at most that many), RPC&#39;s own job-size rule, the JSON form over its limit (ask for application/vnd.apache.arrow.stream), or a function that, with the functions it uses substituted, has more than 10,000 operations or is more than 250 levels deep (code too-many on functions[i].expression; simplify the function). Also when a caller who is not signed in (no token, or a login with no linked VCell account) asks for more than this server reads for such callers at once: sign in. |  -  |
| **415** | Problem about:blank: the body is not application/json. |  -  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **429** | Problem too-many-requests: an anonymous caller (no token, or a login with no linked VCell account) is over its share of this server, per client address: a burst of requests, a rate a second or an hour, or a number of requests at once. The limits are this server&#39;s settings (per server instance; heavier requests cost more). The member &#39;reason&#39; says which: rate, hourly or concurrency. Wait Retry-After seconds and retry, or sign in, which removes these limits. |  * Retry-After - Seconds to wait before retrying. <br>  |
| **500** | Problem internal-error: unexpected server error, such as stored values that cannot be read. |  -  |
| **503** | Problem service-unavailable: simulation storage did not answer in time or is busy, or the server is reading too much data now. Retry after the Retry-After header&#39;s seconds. Also when this server&#39;s capacity for anonymous callers is full (sign in, or retry after Retry-After seconds). |  * Retry-After - Seconds to wait before retrying. <br>  |


## queryPostProcessingTimeSeries

> org.vcell.api.dto.data.PostProcessingTimeSeries queryPostProcessingTimeSeries(simulationId, jobIndex, orgVcellApiDtoDataPostProcessingTimeSeriesQuery)

Get post-processing image values at pixels over post-processing times

**Transitional (RPC-shaped).** Temporary port of RPC D18 &#x60;doDataOperation&#x60; (&#x60;DataProcessingOutputTimeSeriesOP&#x60;) for the 2027-01-05 RPC-free desktop cutover; not the final shape of this API. Do not copy this shape or add capabilities to it; see the style guide §0, \&quot;Transitional RPC-shaped operations\&quot;.  Returns, for each image variable of the body (1 to 16) and each of its pixel indices (at most 65,536 in all; x fastest, then y, then z), its values at the post-processing times of the window (fromTimeIndex to toTimeIndex, every step-th; indexes into …/post-processing&#39;s times), as the desktop&#39;s post-processing time plots read them. As an Arrow IPC stream (one row per time; a float64 column &#39;time&#39;, then one float64 column per variable and index named &#39;&lt;variable&gt;[&lt;index&gt;]&#39;; schema metadata vcell.columns (the JSON list of {variable, index}), vcell.timeIndexes and vcell.rowCount, which a reader must check) or JSON. A safe, side-effect-free query: POST only because its body may be long (at most 64 KB). Readable by whoever can read the dataset&#39;s info; not cached. Format: with no Accept header, or JSON and the Arrow stream at equal quality, the answer is JSON. A client that reads Arrow should send Accept: application/vnd.apache.arrow.stream alone (or rank JSON lower, for example application/json;q&#x3D;0.5).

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
        org.vcell.api.dto.data.PostProcessingTimeSeriesQuery orgVcellApiDtoDataPostProcessingTimeSeriesQuery = new org.vcell.api.dto.data.PostProcessingTimeSeriesQuery(); // org.vcell.api.dto.data.PostProcessingTimeSeriesQuery | 
        try {
            org.vcell.api.dto.data.PostProcessingTimeSeries result = apiInstance.queryPostProcessingTimeSeries(simulationId, jobIndex, orgVcellApiDtoDataPostProcessingTimeSeriesQuery);
            System.out.println(result);
        } catch (ApiException e) {
            System.err.println("Exception when calling SimulationDataApi#queryPostProcessingTimeSeries");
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
| **orgVcellApiDtoDataPostProcessingTimeSeriesQuery** | [**org.vcell.api.dto.data.PostProcessingTimeSeriesQuery**](org.vcell.api.dto.data.PostProcessingTimeSeriesQuery.md)|  | |

### Return type

[**org.vcell.api.dto.data.PostProcessingTimeSeries**](org.vcell.api.dto.data.PostProcessingTimeSeries.md)


### Authorization

[openId](../README.md#openId)

### HTTP request headers

- **Content-Type**: application/json
- **Accept**: application/json, application/vnd.apache.arrow.stream, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
| **200** | The values. |  * Cache-Control - private, no-cache: revalidate before reuse. <br>  |
| **400** | Problem bad-request: the body is not JSON of this shape. Problem validation-failed: an id in the path is not valid (code invalid-id); variables, indices, fromTimeIndex or toTimeIndex is missing, or a variable has no index (code required); indices is not one list per variable, an index is negative, or step is below 1 (code invalid-value); a time index outside the post-processing times, toTimeIndex before fromTimeIndex, or an index outside its image&#39;s pixels (code out-of-range); a variable that is not an image of the post-processing results (code unknown-name). The dataset has no post-processing results (code no-output; info.outputs.postProcessing says whether it does). |  -  |
| **401** | Problem not-authenticated: a token was sent but is invalid or expired, or this server does not allow anonymous data reads and the caller is anonymous or its login has no linked VCell account. |  * WWW-Authenticate - Bearer <br>  |
| **403** | Problem forbidden: a token was sent for a login linked to more than one VCell account. |  -  |
| **404** | Problem not-found: no such simulation, not one the caller can read, or no such job index. Problem no-results: the simulation has no results for this job yet (it has not run, or has written nothing readable yet). While a run of the simulation is active this can turn into results: ask again later; it does not mean the run failed. Also 404 not-found when this server does not serve post-processing results (the capabilities list data.post-processing when it does). |  -  |
| **406** | Problem about:blank: neither JSON nor the Arrow stream is acceptable. |  -  |
| **411** | Problem about:blank: the request has no Content-Length (a chunked body); send the body with its length. |  -  |
| **413** | Problem request-too-large: more than 16 variables or 65,536 indices, or a body over 64 KB (code too-many). Problem too-large: the answer would have more values than one response may carry, the request would read more values from storage than one request may (ask for fewer times or variables), or the JSON form over its limit (ask for application/vnd.apache.arrow.stream). Also when a caller who is not signed in (no token, or a login with no linked VCell account) asks for more than this server reads for such callers at once: sign in. |  -  |
| **415** | Problem about:blank: the body is not application/json. |  -  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **429** | Problem too-many-requests: an anonymous caller (no token, or a login with no linked VCell account) is over its share of this server, per client address: a burst of requests, a rate a second or an hour, or a number of requests at once. The limits are this server&#39;s settings (per server instance; heavier requests cost more). The member &#39;reason&#39; says which: rate, hourly or concurrency. Wait Retry-After seconds and retry, or sign in, which removes these limits. |  * Retry-After - Seconds to wait before retrying. <br>  |
| **500** | Problem internal-error: unexpected server error, such as a post-processing file that cannot be read. |  -  |
| **503** | Problem service-unavailable: simulation storage did not answer in time or is busy, or the server is reading too much data now. Retry after the Retry-After header&#39;s seconds. Also when this server&#39;s capacity for anonymous callers is full (sign in, or retry after Retry-After seconds). |  * Retry-After - Seconds to wait before retrying. <br>  |

## queryPostProcessingTimeSeriesWithHttpInfo

> ApiResponse<org.vcell.api.dto.data.PostProcessingTimeSeries> queryPostProcessingTimeSeries queryPostProcessingTimeSeriesWithHttpInfo(simulationId, jobIndex, orgVcellApiDtoDataPostProcessingTimeSeriesQuery)

Get post-processing image values at pixels over post-processing times

**Transitional (RPC-shaped).** Temporary port of RPC D18 &#x60;doDataOperation&#x60; (&#x60;DataProcessingOutputTimeSeriesOP&#x60;) for the 2027-01-05 RPC-free desktop cutover; not the final shape of this API. Do not copy this shape or add capabilities to it; see the style guide §0, \&quot;Transitional RPC-shaped operations\&quot;.  Returns, for each image variable of the body (1 to 16) and each of its pixel indices (at most 65,536 in all; x fastest, then y, then z), its values at the post-processing times of the window (fromTimeIndex to toTimeIndex, every step-th; indexes into …/post-processing&#39;s times), as the desktop&#39;s post-processing time plots read them. As an Arrow IPC stream (one row per time; a float64 column &#39;time&#39;, then one float64 column per variable and index named &#39;&lt;variable&gt;[&lt;index&gt;]&#39;; schema metadata vcell.columns (the JSON list of {variable, index}), vcell.timeIndexes and vcell.rowCount, which a reader must check) or JSON. A safe, side-effect-free query: POST only because its body may be long (at most 64 KB). Readable by whoever can read the dataset&#39;s info; not cached. Format: with no Accept header, or JSON and the Arrow stream at equal quality, the answer is JSON. A client that reads Arrow should send Accept: application/vnd.apache.arrow.stream alone (or rank JSON lower, for example application/json;q&#x3D;0.5).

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
        org.vcell.api.dto.data.PostProcessingTimeSeriesQuery orgVcellApiDtoDataPostProcessingTimeSeriesQuery = new org.vcell.api.dto.data.PostProcessingTimeSeriesQuery(); // org.vcell.api.dto.data.PostProcessingTimeSeriesQuery | 
        try {
            ApiResponse<org.vcell.api.dto.data.PostProcessingTimeSeries> response = apiInstance.queryPostProcessingTimeSeriesWithHttpInfo(simulationId, jobIndex, orgVcellApiDtoDataPostProcessingTimeSeriesQuery);
            System.out.println("Status code: " + response.getStatusCode());
            System.out.println("Response headers: " + response.getHeaders());
            System.out.println("Response body: " + response.getData());
        } catch (ApiException e) {
            System.err.println("Exception when calling SimulationDataApi#queryPostProcessingTimeSeries");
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
| **orgVcellApiDtoDataPostProcessingTimeSeriesQuery** | [**org.vcell.api.dto.data.PostProcessingTimeSeriesQuery**](org.vcell.api.dto.data.PostProcessingTimeSeriesQuery.md)|  | |

### Return type

ApiResponse<[**org.vcell.api.dto.data.PostProcessingTimeSeries**](org.vcell.api.dto.data.PostProcessingTimeSeries.md)>


### Authorization

[openId](../README.md#openId)

### HTTP request headers

- **Content-Type**: application/json
- **Accept**: application/json, application/vnd.apache.arrow.stream, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
| **200** | The values. |  * Cache-Control - private, no-cache: revalidate before reuse. <br>  |
| **400** | Problem bad-request: the body is not JSON of this shape. Problem validation-failed: an id in the path is not valid (code invalid-id); variables, indices, fromTimeIndex or toTimeIndex is missing, or a variable has no index (code required); indices is not one list per variable, an index is negative, or step is below 1 (code invalid-value); a time index outside the post-processing times, toTimeIndex before fromTimeIndex, or an index outside its image&#39;s pixels (code out-of-range); a variable that is not an image of the post-processing results (code unknown-name). The dataset has no post-processing results (code no-output; info.outputs.postProcessing says whether it does). |  -  |
| **401** | Problem not-authenticated: a token was sent but is invalid or expired, or this server does not allow anonymous data reads and the caller is anonymous or its login has no linked VCell account. |  * WWW-Authenticate - Bearer <br>  |
| **403** | Problem forbidden: a token was sent for a login linked to more than one VCell account. |  -  |
| **404** | Problem not-found: no such simulation, not one the caller can read, or no such job index. Problem no-results: the simulation has no results for this job yet (it has not run, or has written nothing readable yet). While a run of the simulation is active this can turn into results: ask again later; it does not mean the run failed. Also 404 not-found when this server does not serve post-processing results (the capabilities list data.post-processing when it does). |  -  |
| **406** | Problem about:blank: neither JSON nor the Arrow stream is acceptable. |  -  |
| **411** | Problem about:blank: the request has no Content-Length (a chunked body); send the body with its length. |  -  |
| **413** | Problem request-too-large: more than 16 variables or 65,536 indices, or a body over 64 KB (code too-many). Problem too-large: the answer would have more values than one response may carry, the request would read more values from storage than one request may (ask for fewer times or variables), or the JSON form over its limit (ask for application/vnd.apache.arrow.stream). Also when a caller who is not signed in (no token, or a login with no linked VCell account) asks for more than this server reads for such callers at once: sign in. |  -  |
| **415** | Problem about:blank: the body is not application/json. |  -  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **429** | Problem too-many-requests: an anonymous caller (no token, or a login with no linked VCell account) is over its share of this server, per client address: a burst of requests, a rate a second or an hour, or a number of requests at once. The limits are this server&#39;s settings (per server instance; heavier requests cost more). The member &#39;reason&#39; says which: rate, hourly or concurrency. Wait Retry-After seconds and retry, or sign in, which removes these limits. |  * Retry-After - Seconds to wait before retrying. <br>  |
| **500** | Problem internal-error: unexpected server error, such as a post-processing file that cannot be read. |  -  |
| **503** | Problem service-unavailable: simulation storage did not answer in time or is busy, or the server is reading too much data now. Retry after the Retry-After header&#39;s seconds. Also when this server&#39;s capacity for anonymous callers is full (sign in, or retry after Retry-After seconds). |  * Retry-After - Seconds to wait before retrying. <br>  |


## queryRegionStatistics

> org.vcell.api.dto.data.RegionStatistics queryRegionStatistics(simulationId, jobIndex, orgVcellApiDtoDataRegionStatisticsQuery)

Get statistics of element regions over saved times

**Transitional (RPC-shaped).** Temporary port of RPC D16 &#x60;getTimeSeriesValues&#x60; (region statistics) for the 2027-01-05 RPC-free desktop cutover; not the final shape of this API. Do not copy this shape or add capabilities to it; see the style guide §0, \&quot;Transitional RPC-shaped operations\&quot;.  Returns, for each region of the body (1 to 64, answered in order: a variable and element ranges [start, end] into its values, order and repeats kept), per saved time of the window: min, max, mean and sum, and, when the mesh&#39;s element sizes are known, weightedMean and integral (weighted by element volume or membrane area) with the region&#39;s size. Only the region&#39;s elements in its variable&#39;s own domain are used (count; the others are missingCount), and a non-finite value makes every statistic of that time non-finite (the statistics contract; these differ from the desktop&#39;s RPC answers where a region crosses compartments or holds NaN). As an Arrow IPC stream (one row per region and time, region-major: &#39;region&#39; int32, &#39;min&#39;, &#39;max&#39;, &#39;mean&#39;, &#39;sum&#39;, nullable &#39;weightedMean&#39; and &#39;integral&#39;; metadata vcell.meshId, vcell.timeIndexes, vcell.times, vcell.regions and vcell.rowCount) or JSON. One request reads at most the server&#39;s cap of saved times (512 by default), counted after every; a larger window is 413 too-large with the cap as the problem&#39;s maxTimes. A safe, side-effect-free query: POST only because its body may be long. Readable by whoever can read the dataset&#39;s info; not cached. Finite-volume, Chombo and moving-boundary results only. Format: with no Accept header, or JSON and the Arrow stream at equal quality, the answer is JSON. A client that reads Arrow should send Accept: application/vnd.apache.arrow.stream alone (or rank JSON lower, for example application/json;q&#x3D;0.5).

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
        org.vcell.api.dto.data.RegionStatisticsQuery orgVcellApiDtoDataRegionStatisticsQuery = new org.vcell.api.dto.data.RegionStatisticsQuery(); // org.vcell.api.dto.data.RegionStatisticsQuery | 
        try {
            org.vcell.api.dto.data.RegionStatistics result = apiInstance.queryRegionStatistics(simulationId, jobIndex, orgVcellApiDtoDataRegionStatisticsQuery);
            System.out.println(result);
        } catch (ApiException e) {
            System.err.println("Exception when calling SimulationDataApi#queryRegionStatistics");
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
| **orgVcellApiDtoDataRegionStatisticsQuery** | [**org.vcell.api.dto.data.RegionStatisticsQuery**](org.vcell.api.dto.data.RegionStatisticsQuery.md)|  | |

### Return type

[**org.vcell.api.dto.data.RegionStatistics**](org.vcell.api.dto.data.RegionStatistics.md)


### Authorization

[openId](../README.md#openId)

### HTTP request headers

- **Content-Type**: application/json
- **Accept**: application/json, application/vnd.apache.arrow.stream, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
| **200** | The statistics. |  * Cache-Control - private, no-cache: revalidate before reuse. <br>  |
| **400** | Problem bad-request: the body is not JSON of this shape. Problem validation-failed: an id in the path is not valid (code invalid-id); meshId, the window, a series, region or sample list, or a variable is missing (code required); an unknown points or region kind or selection, crossings with several series, of the wrong length or on a membrane selection, a range that is not a pair with 0 &lt;&#x3D; start &lt;&#x3D; end, a negative index, or every below 1 (code invalid-value); a time index outside info.times, toTimeIndex before fromTimeIndex, or an index outside the variable&#39;s values (code out-of-range); a name the results do not have (code unknown-name); a variable whose kind does not fit the selection or crossings, or a region with no element in its variable&#39;s domain (code wrong-domain); results that are not spatial or of another format than finite volume, Chombo or moving boundary (codes not-spatial, unsupported-format); a variable without element values here (post-processing, contour: code unsupported-variable); more elements in a region than its variable has values, or more than 50 functions (code too-many); and the function codes of queryFieldValues (expression-rejected, duplicate). |  -  |
| **401** | Problem not-authenticated: a token was sent but is invalid or expired, or this server does not allow anonymous data reads and the caller is anonymous or its login has no linked VCell account. |  * WWW-Authenticate - Bearer <br>  |
| **403** | Problem forbidden: a token was sent for a login linked to more than one VCell account. |  -  |
| **404** | Problem not-found: no such simulation, not one the caller can read, or no such job index. Problem no-results: the simulation has no results for this job yet (it has not run, or has written nothing readable yet). While a run of the simulation is active this can turn into results: ask again later; it does not mean the run failed. Also no mesh of that meshId, and for a line scan no values of the variable at that time. |  -  |
| **406** | Problem about:blank: neither JSON nor the Arrow stream is acceptable. |  -  |
| **411** | Problem about:blank: the request has no Content-Length (a chunked body); send the body with its length. |  -  |
| **413** | Problem request-too-large: a body over its limit (1 MB), more than 64 series or regions, more than 65,536 points a series, or more than 65,536 samples in a line scan (code too-many). Problem too-large: the answer would have more values than one response may carry (a line scan: more samples than the server&#39;s JSON limit), the request would read more values from storage than one request may (ask for fewer saved times per request), a time series or region statistics whose window has more saved times, counted after every, than the server&#39;s cap (512 by default; the problem&#39;s maxTimes carries it: split the window into requests of at most that many), RPC&#39;s own job-size rule, the JSON form over its limit (ask for application/vnd.apache.arrow.stream), or a function that, with the functions it uses substituted, has more than 10,000 operations or is more than 250 levels deep (code too-many on functions[i].expression; simplify the function). Also when a caller who is not signed in (no token, or a login with no linked VCell account) asks for more than this server reads for such callers at once: sign in. |  -  |
| **415** | Problem about:blank: the body is not application/json. |  -  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **429** | Problem too-many-requests: an anonymous caller (no token, or a login with no linked VCell account) is over its share of this server, per client address: a burst of requests, a rate a second or an hour, or a number of requests at once. The limits are this server&#39;s settings (per server instance; heavier requests cost more). The member &#39;reason&#39; says which: rate, hourly or concurrency. Wait Retry-After seconds and retry, or sign in, which removes these limits. |  * Retry-After - Seconds to wait before retrying. <br>  |
| **500** | Problem internal-error: unexpected server error, such as stored values that cannot be read. |  -  |
| **503** | Problem service-unavailable: simulation storage did not answer in time or is busy, or the server is reading too much data now. Retry after the Retry-After header&#39;s seconds. Also when this server&#39;s capacity for anonymous callers is full (sign in, or retry after Retry-After seconds). |  * Retry-After - Seconds to wait before retrying. <br>  |

## queryRegionStatisticsWithHttpInfo

> ApiResponse<org.vcell.api.dto.data.RegionStatistics> queryRegionStatistics queryRegionStatisticsWithHttpInfo(simulationId, jobIndex, orgVcellApiDtoDataRegionStatisticsQuery)

Get statistics of element regions over saved times

**Transitional (RPC-shaped).** Temporary port of RPC D16 &#x60;getTimeSeriesValues&#x60; (region statistics) for the 2027-01-05 RPC-free desktop cutover; not the final shape of this API. Do not copy this shape or add capabilities to it; see the style guide §0, \&quot;Transitional RPC-shaped operations\&quot;.  Returns, for each region of the body (1 to 64, answered in order: a variable and element ranges [start, end] into its values, order and repeats kept), per saved time of the window: min, max, mean and sum, and, when the mesh&#39;s element sizes are known, weightedMean and integral (weighted by element volume or membrane area) with the region&#39;s size. Only the region&#39;s elements in its variable&#39;s own domain are used (count; the others are missingCount), and a non-finite value makes every statistic of that time non-finite (the statistics contract; these differ from the desktop&#39;s RPC answers where a region crosses compartments or holds NaN). As an Arrow IPC stream (one row per region and time, region-major: &#39;region&#39; int32, &#39;min&#39;, &#39;max&#39;, &#39;mean&#39;, &#39;sum&#39;, nullable &#39;weightedMean&#39; and &#39;integral&#39;; metadata vcell.meshId, vcell.timeIndexes, vcell.times, vcell.regions and vcell.rowCount) or JSON. One request reads at most the server&#39;s cap of saved times (512 by default), counted after every; a larger window is 413 too-large with the cap as the problem&#39;s maxTimes. A safe, side-effect-free query: POST only because its body may be long. Readable by whoever can read the dataset&#39;s info; not cached. Finite-volume, Chombo and moving-boundary results only. Format: with no Accept header, or JSON and the Arrow stream at equal quality, the answer is JSON. A client that reads Arrow should send Accept: application/vnd.apache.arrow.stream alone (or rank JSON lower, for example application/json;q&#x3D;0.5).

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
        org.vcell.api.dto.data.RegionStatisticsQuery orgVcellApiDtoDataRegionStatisticsQuery = new org.vcell.api.dto.data.RegionStatisticsQuery(); // org.vcell.api.dto.data.RegionStatisticsQuery | 
        try {
            ApiResponse<org.vcell.api.dto.data.RegionStatistics> response = apiInstance.queryRegionStatisticsWithHttpInfo(simulationId, jobIndex, orgVcellApiDtoDataRegionStatisticsQuery);
            System.out.println("Status code: " + response.getStatusCode());
            System.out.println("Response headers: " + response.getHeaders());
            System.out.println("Response body: " + response.getData());
        } catch (ApiException e) {
            System.err.println("Exception when calling SimulationDataApi#queryRegionStatistics");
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
| **orgVcellApiDtoDataRegionStatisticsQuery** | [**org.vcell.api.dto.data.RegionStatisticsQuery**](org.vcell.api.dto.data.RegionStatisticsQuery.md)|  | |

### Return type

ApiResponse<[**org.vcell.api.dto.data.RegionStatistics**](org.vcell.api.dto.data.RegionStatistics.md)>


### Authorization

[openId](../README.md#openId)

### HTTP request headers

- **Content-Type**: application/json
- **Accept**: application/json, application/vnd.apache.arrow.stream, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
| **200** | The statistics. |  * Cache-Control - private, no-cache: revalidate before reuse. <br>  |
| **400** | Problem bad-request: the body is not JSON of this shape. Problem validation-failed: an id in the path is not valid (code invalid-id); meshId, the window, a series, region or sample list, or a variable is missing (code required); an unknown points or region kind or selection, crossings with several series, of the wrong length or on a membrane selection, a range that is not a pair with 0 &lt;&#x3D; start &lt;&#x3D; end, a negative index, or every below 1 (code invalid-value); a time index outside info.times, toTimeIndex before fromTimeIndex, or an index outside the variable&#39;s values (code out-of-range); a name the results do not have (code unknown-name); a variable whose kind does not fit the selection or crossings, or a region with no element in its variable&#39;s domain (code wrong-domain); results that are not spatial or of another format than finite volume, Chombo or moving boundary (codes not-spatial, unsupported-format); a variable without element values here (post-processing, contour: code unsupported-variable); more elements in a region than its variable has values, or more than 50 functions (code too-many); and the function codes of queryFieldValues (expression-rejected, duplicate). |  -  |
| **401** | Problem not-authenticated: a token was sent but is invalid or expired, or this server does not allow anonymous data reads and the caller is anonymous or its login has no linked VCell account. |  * WWW-Authenticate - Bearer <br>  |
| **403** | Problem forbidden: a token was sent for a login linked to more than one VCell account. |  -  |
| **404** | Problem not-found: no such simulation, not one the caller can read, or no such job index. Problem no-results: the simulation has no results for this job yet (it has not run, or has written nothing readable yet). While a run of the simulation is active this can turn into results: ask again later; it does not mean the run failed. Also no mesh of that meshId, and for a line scan no values of the variable at that time. |  -  |
| **406** | Problem about:blank: neither JSON nor the Arrow stream is acceptable. |  -  |
| **411** | Problem about:blank: the request has no Content-Length (a chunked body); send the body with its length. |  -  |
| **413** | Problem request-too-large: a body over its limit (1 MB), more than 64 series or regions, more than 65,536 points a series, or more than 65,536 samples in a line scan (code too-many). Problem too-large: the answer would have more values than one response may carry (a line scan: more samples than the server&#39;s JSON limit), the request would read more values from storage than one request may (ask for fewer saved times per request), a time series or region statistics whose window has more saved times, counted after every, than the server&#39;s cap (512 by default; the problem&#39;s maxTimes carries it: split the window into requests of at most that many), RPC&#39;s own job-size rule, the JSON form over its limit (ask for application/vnd.apache.arrow.stream), or a function that, with the functions it uses substituted, has more than 10,000 operations or is more than 250 levels deep (code too-many on functions[i].expression; simplify the function). Also when a caller who is not signed in (no token, or a login with no linked VCell account) asks for more than this server reads for such callers at once: sign in. |  -  |
| **415** | Problem about:blank: the body is not application/json. |  -  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **429** | Problem too-many-requests: an anonymous caller (no token, or a login with no linked VCell account) is over its share of this server, per client address: a burst of requests, a rate a second or an hour, or a number of requests at once. The limits are this server&#39;s settings (per server instance; heavier requests cost more). The member &#39;reason&#39; says which: rate, hourly or concurrency. Wait Retry-After seconds and retry, or sign in, which removes these limits. |  * Retry-After - Seconds to wait before retrying. <br>  |
| **500** | Problem internal-error: unexpected server error, such as stored values that cannot be read. |  -  |
| **503** | Problem service-unavailable: simulation storage did not answer in time or is busy, or the server is reading too much data now. Retry after the Retry-After header&#39;s seconds. Also when this server&#39;s capacity for anonymous callers is full (sign in, or retry after Retry-After seconds). |  * Retry-After - Seconds to wait before retrying. <br>  |


## queryTimeSeries

> org.vcell.api.dto.data.TimeSeries queryTimeSeries(simulationId, jobIndex, orgVcellApiDtoDataTimeSeriesQuery)

Get the values at element indexes over saved times

**Transitional (RPC-shaped).** Temporary port of RPC D16 &#x60;getTimeSeriesValues&#x60; for the 2027-01-05 RPC-free desktop cutover; not the final shape of this API. Do not copy this shape or add capabilities to it; see the style guide §0, \&quot;Transitional RPC-shaped operations\&quot;.  Returns, for each series of the body (1 to 64, answered in order: a variable, a stored function or one of the body&#39;s functions, and up to 65,536 element indexes into its values: volume elements, membrane elements, volume regions or membrane regions by its kind), its values at those elements at each saved time of the window (fromTimeIndex to toTimeIndex, every every-th), as the desktop&#39;s time plots and kymographs read them. A single series may give, per index, the membrane element crossed there (crossingMembraneIndices, -1 for none), whose adjacent value replaces the volume value as the desktop&#39;s line plots show it. Values are in [series][point][time] order. As an Arrow IPC stream (one float64 column &#39;value&#39;; schema metadata vcell.meshId, vcell.timeIndexes, vcell.times, vcell.series and vcell.rowCount, which a reader must check) or JSON. One request reads at most the server&#39;s cap of saved times (512 by default), counted after every; a larger window is 413 too-large with the cap as the problem&#39;s maxTimes: split it into requests of at most that many. A safe, side-effect-free query: POST only because its body may be long. Readable by whoever can read the dataset&#39;s info; not cached. Finite-volume, Chombo and moving-boundary results only. Format: with no Accept header, or JSON and the Arrow stream at equal quality, the answer is JSON. A client that reads Arrow should send Accept: application/vnd.apache.arrow.stream alone (or rank JSON lower, for example application/json;q&#x3D;0.5).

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
        org.vcell.api.dto.data.TimeSeriesQuery orgVcellApiDtoDataTimeSeriesQuery = new org.vcell.api.dto.data.TimeSeriesQuery(); // org.vcell.api.dto.data.TimeSeriesQuery | 
        try {
            org.vcell.api.dto.data.TimeSeries result = apiInstance.queryTimeSeries(simulationId, jobIndex, orgVcellApiDtoDataTimeSeriesQuery);
            System.out.println(result);
        } catch (ApiException e) {
            System.err.println("Exception when calling SimulationDataApi#queryTimeSeries");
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
| **orgVcellApiDtoDataTimeSeriesQuery** | [**org.vcell.api.dto.data.TimeSeriesQuery**](org.vcell.api.dto.data.TimeSeriesQuery.md)|  | |

### Return type

[**org.vcell.api.dto.data.TimeSeries**](org.vcell.api.dto.data.TimeSeries.md)


### Authorization

[openId](../README.md#openId)

### HTTP request headers

- **Content-Type**: application/json
- **Accept**: application/json, application/vnd.apache.arrow.stream, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
| **200** | The values. |  * Cache-Control - private, no-cache: revalidate before reuse. <br>  |
| **400** | Problem bad-request: the body is not JSON of this shape. Problem validation-failed: an id in the path is not valid (code invalid-id); meshId, the window, a series, region or sample list, or a variable is missing (code required); an unknown points or region kind or selection, crossings with several series, of the wrong length or on a membrane selection, a range that is not a pair with 0 &lt;&#x3D; start &lt;&#x3D; end, a negative index, or every below 1 (code invalid-value); a time index outside info.times, toTimeIndex before fromTimeIndex, or an index outside the variable&#39;s values (code out-of-range); a name the results do not have (code unknown-name); a variable whose kind does not fit the selection or crossings, or a region with no element in its variable&#39;s domain (code wrong-domain); results that are not spatial or of another format than finite volume, Chombo or moving boundary (codes not-spatial, unsupported-format); a variable without element values here (post-processing, contour: code unsupported-variable); more elements in a region than its variable has values, or more than 50 functions (code too-many); and the function codes of queryFieldValues (expression-rejected, duplicate). |  -  |
| **401** | Problem not-authenticated: a token was sent but is invalid or expired, or this server does not allow anonymous data reads and the caller is anonymous or its login has no linked VCell account. |  * WWW-Authenticate - Bearer <br>  |
| **403** | Problem forbidden: a token was sent for a login linked to more than one VCell account. |  -  |
| **404** | Problem not-found: no such simulation, not one the caller can read, or no such job index. Problem no-results: the simulation has no results for this job yet (it has not run, or has written nothing readable yet). While a run of the simulation is active this can turn into results: ask again later; it does not mean the run failed. Also no mesh of that meshId, and for a line scan no values of the variable at that time. |  -  |
| **406** | Problem about:blank: neither JSON nor the Arrow stream is acceptable. |  -  |
| **411** | Problem about:blank: the request has no Content-Length (a chunked body); send the body with its length. |  -  |
| **413** | Problem request-too-large: a body over its limit (1 MB), more than 64 series or regions, more than 65,536 points a series, or more than 65,536 samples in a line scan (code too-many). Problem too-large: the answer would have more values than one response may carry (a line scan: more samples than the server&#39;s JSON limit), the request would read more values from storage than one request may (ask for fewer saved times per request), a time series or region statistics whose window has more saved times, counted after every, than the server&#39;s cap (512 by default; the problem&#39;s maxTimes carries it: split the window into requests of at most that many), RPC&#39;s own job-size rule, the JSON form over its limit (ask for application/vnd.apache.arrow.stream), or a function that, with the functions it uses substituted, has more than 10,000 operations or is more than 250 levels deep (code too-many on functions[i].expression; simplify the function). Also when a caller who is not signed in (no token, or a login with no linked VCell account) asks for more than this server reads for such callers at once: sign in. |  -  |
| **415** | Problem about:blank: the body is not application/json. |  -  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **429** | Problem too-many-requests: an anonymous caller (no token, or a login with no linked VCell account) is over its share of this server, per client address: a burst of requests, a rate a second or an hour, or a number of requests at once. The limits are this server&#39;s settings (per server instance; heavier requests cost more). The member &#39;reason&#39; says which: rate, hourly or concurrency. Wait Retry-After seconds and retry, or sign in, which removes these limits. |  * Retry-After - Seconds to wait before retrying. <br>  |
| **500** | Problem internal-error: unexpected server error, such as stored values that cannot be read. |  -  |
| **503** | Problem service-unavailable: simulation storage did not answer in time or is busy, or the server is reading too much data now. Retry after the Retry-After header&#39;s seconds. Also when this server&#39;s capacity for anonymous callers is full (sign in, or retry after Retry-After seconds). |  * Retry-After - Seconds to wait before retrying. <br>  |

## queryTimeSeriesWithHttpInfo

> ApiResponse<org.vcell.api.dto.data.TimeSeries> queryTimeSeries queryTimeSeriesWithHttpInfo(simulationId, jobIndex, orgVcellApiDtoDataTimeSeriesQuery)

Get the values at element indexes over saved times

**Transitional (RPC-shaped).** Temporary port of RPC D16 &#x60;getTimeSeriesValues&#x60; for the 2027-01-05 RPC-free desktop cutover; not the final shape of this API. Do not copy this shape or add capabilities to it; see the style guide §0, \&quot;Transitional RPC-shaped operations\&quot;.  Returns, for each series of the body (1 to 64, answered in order: a variable, a stored function or one of the body&#39;s functions, and up to 65,536 element indexes into its values: volume elements, membrane elements, volume regions or membrane regions by its kind), its values at those elements at each saved time of the window (fromTimeIndex to toTimeIndex, every every-th), as the desktop&#39;s time plots and kymographs read them. A single series may give, per index, the membrane element crossed there (crossingMembraneIndices, -1 for none), whose adjacent value replaces the volume value as the desktop&#39;s line plots show it. Values are in [series][point][time] order. As an Arrow IPC stream (one float64 column &#39;value&#39;; schema metadata vcell.meshId, vcell.timeIndexes, vcell.times, vcell.series and vcell.rowCount, which a reader must check) or JSON. One request reads at most the server&#39;s cap of saved times (512 by default), counted after every; a larger window is 413 too-large with the cap as the problem&#39;s maxTimes: split it into requests of at most that many. A safe, side-effect-free query: POST only because its body may be long. Readable by whoever can read the dataset&#39;s info; not cached. Finite-volume, Chombo and moving-boundary results only. Format: with no Accept header, or JSON and the Arrow stream at equal quality, the answer is JSON. A client that reads Arrow should send Accept: application/vnd.apache.arrow.stream alone (or rank JSON lower, for example application/json;q&#x3D;0.5).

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
        org.vcell.api.dto.data.TimeSeriesQuery orgVcellApiDtoDataTimeSeriesQuery = new org.vcell.api.dto.data.TimeSeriesQuery(); // org.vcell.api.dto.data.TimeSeriesQuery | 
        try {
            ApiResponse<org.vcell.api.dto.data.TimeSeries> response = apiInstance.queryTimeSeriesWithHttpInfo(simulationId, jobIndex, orgVcellApiDtoDataTimeSeriesQuery);
            System.out.println("Status code: " + response.getStatusCode());
            System.out.println("Response headers: " + response.getHeaders());
            System.out.println("Response body: " + response.getData());
        } catch (ApiException e) {
            System.err.println("Exception when calling SimulationDataApi#queryTimeSeries");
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
| **orgVcellApiDtoDataTimeSeriesQuery** | [**org.vcell.api.dto.data.TimeSeriesQuery**](org.vcell.api.dto.data.TimeSeriesQuery.md)|  | |

### Return type

ApiResponse<[**org.vcell.api.dto.data.TimeSeries**](org.vcell.api.dto.data.TimeSeries.md)>


### Authorization

[openId](../README.md#openId)

### HTTP request headers

- **Content-Type**: application/json
- **Accept**: application/json, application/vnd.apache.arrow.stream, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
| **200** | The values. |  * Cache-Control - private, no-cache: revalidate before reuse. <br>  |
| **400** | Problem bad-request: the body is not JSON of this shape. Problem validation-failed: an id in the path is not valid (code invalid-id); meshId, the window, a series, region or sample list, or a variable is missing (code required); an unknown points or region kind or selection, crossings with several series, of the wrong length or on a membrane selection, a range that is not a pair with 0 &lt;&#x3D; start &lt;&#x3D; end, a negative index, or every below 1 (code invalid-value); a time index outside info.times, toTimeIndex before fromTimeIndex, or an index outside the variable&#39;s values (code out-of-range); a name the results do not have (code unknown-name); a variable whose kind does not fit the selection or crossings, or a region with no element in its variable&#39;s domain (code wrong-domain); results that are not spatial or of another format than finite volume, Chombo or moving boundary (codes not-spatial, unsupported-format); a variable without element values here (post-processing, contour: code unsupported-variable); more elements in a region than its variable has values, or more than 50 functions (code too-many); and the function codes of queryFieldValues (expression-rejected, duplicate). |  -  |
| **401** | Problem not-authenticated: a token was sent but is invalid or expired, or this server does not allow anonymous data reads and the caller is anonymous or its login has no linked VCell account. |  * WWW-Authenticate - Bearer <br>  |
| **403** | Problem forbidden: a token was sent for a login linked to more than one VCell account. |  -  |
| **404** | Problem not-found: no such simulation, not one the caller can read, or no such job index. Problem no-results: the simulation has no results for this job yet (it has not run, or has written nothing readable yet). While a run of the simulation is active this can turn into results: ask again later; it does not mean the run failed. Also no mesh of that meshId, and for a line scan no values of the variable at that time. |  -  |
| **406** | Problem about:blank: neither JSON nor the Arrow stream is acceptable. |  -  |
| **411** | Problem about:blank: the request has no Content-Length (a chunked body); send the body with its length. |  -  |
| **413** | Problem request-too-large: a body over its limit (1 MB), more than 64 series or regions, more than 65,536 points a series, or more than 65,536 samples in a line scan (code too-many). Problem too-large: the answer would have more values than one response may carry (a line scan: more samples than the server&#39;s JSON limit), the request would read more values from storage than one request may (ask for fewer saved times per request), a time series or region statistics whose window has more saved times, counted after every, than the server&#39;s cap (512 by default; the problem&#39;s maxTimes carries it: split the window into requests of at most that many), RPC&#39;s own job-size rule, the JSON form over its limit (ask for application/vnd.apache.arrow.stream), or a function that, with the functions it uses substituted, has more than 10,000 operations or is more than 250 levels deep (code too-many on functions[i].expression; simplify the function). Also when a caller who is not signed in (no token, or a login with no linked VCell account) asks for more than this server reads for such callers at once: sign in. |  -  |
| **415** | Problem about:blank: the body is not application/json. |  -  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **429** | Problem too-many-requests: an anonymous caller (no token, or a login with no linked VCell account) is over its share of this server, per client address: a burst of requests, a rate a second or an hour, or a number of requests at once. The limits are this server&#39;s settings (per server instance; heavier requests cost more). The member &#39;reason&#39; says which: rate, hourly or concurrency. Wait Retry-After seconds and retry, or sign in, which removes these limits. |  * Retry-After - Seconds to wait before retrying. <br>  |
| **500** | Problem internal-error: unexpected server error, such as stored values that cannot be read. |  -  |
| **503** | Problem service-unavailable: simulation storage did not answer in time or is busy, or the server is reading too much data now. Retry after the Retry-After header&#39;s seconds. Also when this server&#39;s capacity for anonymous callers is full (sign in, or retry after Retry-After seconds). |  * Retry-After - Seconds to wait before retrying. <br>  |

