# PublicationResourceApi

All URIs are relative to *https://vcell.cam.uchc.edu*

| Method | HTTP request | Description |
|------------- | ------------- | -------------|
| [**createPublication**](PublicationResourceApi.md#createPublication) | **POST** /api/v1/publications | Create publication |
| [**createPublicationWithHttpInfo**](PublicationResourceApi.md#createPublicationWithHttpInfo) | **POST** /api/v1/publications | Create publication |
| [**deletePublication**](PublicationResourceApi.md#deletePublication) | **DELETE** /api/v1/publications/{id} | Delete publication |
| [**deletePublicationWithHttpInfo**](PublicationResourceApi.md#deletePublicationWithHttpInfo) | **DELETE** /api/v1/publications/{id} | Delete publication |
| [**getPublicationById**](PublicationResourceApi.md#getPublicationById) | **GET** /api/v1/publications/{id} | Get publication by ID |
| [**getPublicationByIdWithHttpInfo**](PublicationResourceApi.md#getPublicationByIdWithHttpInfo) | **GET** /api/v1/publications/{id} | Get publication by ID |
| [**getPublications**](PublicationResourceApi.md#getPublications) | **GET** /api/v1/publications | Get all publications |
| [**getPublicationsWithHttpInfo**](PublicationResourceApi.md#getPublicationsWithHttpInfo) | **GET** /api/v1/publications | Get all publications |
| [**publishBioModels**](PublicationResourceApi.md#publishBioModels) | **PUT** /api/v1/publications/{id}/publish | Publish selected BioModels and MathModels associated with a publication |
| [**publishBioModelsWithHttpInfo**](PublicationResourceApi.md#publishBioModelsWithHttpInfo) | **PUT** /api/v1/publications/{id}/publish | Publish selected BioModels and MathModels associated with a publication |
| [**updatePublication**](PublicationResourceApi.md#updatePublication) | **PUT** /api/v1/publications | Update publication |
| [**updatePublicationWithHttpInfo**](PublicationResourceApi.md#updatePublicationWithHttpInfo) | **PUT** /api/v1/publications | Update publication |



## createPublication

> Long createPublication(publication)

Create publication

### Example

```java
// Import classes:
import org.vcell.restclient.ApiClient;
import org.vcell.restclient.ApiException;
import org.vcell.restclient.Configuration;
import org.vcell.restclient.auth.*;
import org.vcell.restclient.models.*;
import org.vcell.restclient.api.PublicationResourceApi;

public class Example {
    public static void main(String[] args) {
        ApiClient defaultClient = Configuration.getDefaultApiClient();
        defaultClient.setBasePath("https://vcell.cam.uchc.edu");
        
        // Configure OAuth2 access token for authorization: openId
        OAuth openId = (OAuth) defaultClient.getAuthentication("openId");
        openId.setAccessToken("YOUR ACCESS TOKEN");

        PublicationResourceApi apiInstance = new PublicationResourceApi(defaultClient);
        Publication publication = new Publication(); // Publication | 
        try {
            Long result = apiInstance.createPublication(publication);
            System.out.println(result);
        } catch (ApiException e) {
            System.err.println("Exception when calling PublicationResourceApi#createPublication");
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
| **publication** | [**Publication**](Publication.md)|  | [optional] |

### Return type

**Long**


### Authorization

[openId](../README.md#openId)

### HTTP request headers

- **Content-Type**: application/json
- **Accept**: application/json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
| **200** | OK |  -  |
| **400** | Bad Request. |  -  |
| **401** | Not Authenticated |  -  |
| **403** | Not Allowed |  -  |
| **500** | Data Access Exception |  -  |

## createPublicationWithHttpInfo

> ApiResponse<Long> createPublication createPublicationWithHttpInfo(publication)

Create publication

### Example

```java
// Import classes:
import org.vcell.restclient.ApiClient;
import org.vcell.restclient.ApiException;
import org.vcell.restclient.ApiResponse;
import org.vcell.restclient.Configuration;
import org.vcell.restclient.auth.*;
import org.vcell.restclient.models.*;
import org.vcell.restclient.api.PublicationResourceApi;

public class Example {
    public static void main(String[] args) {
        ApiClient defaultClient = Configuration.getDefaultApiClient();
        defaultClient.setBasePath("https://vcell.cam.uchc.edu");
        
        // Configure OAuth2 access token for authorization: openId
        OAuth openId = (OAuth) defaultClient.getAuthentication("openId");
        openId.setAccessToken("YOUR ACCESS TOKEN");

        PublicationResourceApi apiInstance = new PublicationResourceApi(defaultClient);
        Publication publication = new Publication(); // Publication | 
        try {
            ApiResponse<Long> response = apiInstance.createPublicationWithHttpInfo(publication);
            System.out.println("Status code: " + response.getStatusCode());
            System.out.println("Response headers: " + response.getHeaders());
            System.out.println("Response body: " + response.getData());
        } catch (ApiException e) {
            System.err.println("Exception when calling PublicationResourceApi#createPublication");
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
| **publication** | [**Publication**](Publication.md)|  | [optional] |

### Return type

ApiResponse<**Long**>


### Authorization

[openId](../README.md#openId)

### HTTP request headers

- **Content-Type**: application/json
- **Accept**: application/json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
| **200** | OK |  -  |
| **400** | Bad Request. |  -  |
| **401** | Not Authenticated |  -  |
| **403** | Not Allowed |  -  |
| **500** | Data Access Exception |  -  |


## deletePublication

> void deletePublication(id)

Delete publication

### Example

```java
// Import classes:
import org.vcell.restclient.ApiClient;
import org.vcell.restclient.ApiException;
import org.vcell.restclient.Configuration;
import org.vcell.restclient.auth.*;
import org.vcell.restclient.models.*;
import org.vcell.restclient.api.PublicationResourceApi;

public class Example {
    public static void main(String[] args) {
        ApiClient defaultClient = Configuration.getDefaultApiClient();
        defaultClient.setBasePath("https://vcell.cam.uchc.edu");
        
        // Configure OAuth2 access token for authorization: openId
        OAuth openId = (OAuth) defaultClient.getAuthentication("openId");
        openId.setAccessToken("YOUR ACCESS TOKEN");

        PublicationResourceApi apiInstance = new PublicationResourceApi(defaultClient);
        Long id = 56L; // Long | 
        try {
            apiInstance.deletePublication(id);
        } catch (ApiException e) {
            System.err.println("Exception when calling PublicationResourceApi#deletePublication");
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
| **id** | **Long**|  | |

### Return type


null (empty response body)

### Authorization

[openId](../README.md#openId)

### HTTP request headers

- **Content-Type**: Not defined
- **Accept**: application/json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
| **204** | No Content |  -  |
| **401** | Not Authenticated |  -  |
| **403** | Not Allowed |  -  |
| **404** | Not found |  -  |
| **500** | Data Access Exception |  -  |

## deletePublicationWithHttpInfo

> ApiResponse<Void> deletePublication deletePublicationWithHttpInfo(id)

Delete publication

### Example

```java
// Import classes:
import org.vcell.restclient.ApiClient;
import org.vcell.restclient.ApiException;
import org.vcell.restclient.ApiResponse;
import org.vcell.restclient.Configuration;
import org.vcell.restclient.auth.*;
import org.vcell.restclient.models.*;
import org.vcell.restclient.api.PublicationResourceApi;

public class Example {
    public static void main(String[] args) {
        ApiClient defaultClient = Configuration.getDefaultApiClient();
        defaultClient.setBasePath("https://vcell.cam.uchc.edu");
        
        // Configure OAuth2 access token for authorization: openId
        OAuth openId = (OAuth) defaultClient.getAuthentication("openId");
        openId.setAccessToken("YOUR ACCESS TOKEN");

        PublicationResourceApi apiInstance = new PublicationResourceApi(defaultClient);
        Long id = 56L; // Long | 
        try {
            ApiResponse<Void> response = apiInstance.deletePublicationWithHttpInfo(id);
            System.out.println("Status code: " + response.getStatusCode());
            System.out.println("Response headers: " + response.getHeaders());
        } catch (ApiException e) {
            System.err.println("Exception when calling PublicationResourceApi#deletePublication");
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
| **id** | **Long**|  | |

### Return type


ApiResponse<Void>

### Authorization

[openId](../README.md#openId)

### HTTP request headers

- **Content-Type**: Not defined
- **Accept**: application/json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
| **204** | No Content |  -  |
| **401** | Not Authenticated |  -  |
| **403** | Not Allowed |  -  |
| **404** | Not found |  -  |
| **500** | Data Access Exception |  -  |


## getPublicationById

> Publication getPublicationById(id)

Get publication by ID

### Example

```java
// Import classes:
import org.vcell.restclient.ApiClient;
import org.vcell.restclient.ApiException;
import org.vcell.restclient.Configuration;
import org.vcell.restclient.models.*;
import org.vcell.restclient.api.PublicationResourceApi;

public class Example {
    public static void main(String[] args) {
        ApiClient defaultClient = Configuration.getDefaultApiClient();
        defaultClient.setBasePath("https://vcell.cam.uchc.edu");

        PublicationResourceApi apiInstance = new PublicationResourceApi(defaultClient);
        Long id = 56L; // Long | 
        try {
            Publication result = apiInstance.getPublicationById(id);
            System.out.println(result);
        } catch (ApiException e) {
            System.err.println("Exception when calling PublicationResourceApi#getPublicationById");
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
| **id** | **Long**|  | |

### Return type

[**Publication**](Publication.md)


### Authorization

No authorization required

### HTTP request headers

- **Content-Type**: Not defined
- **Accept**: application/json, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
| **200** | OK |  -  |
| **429** | Problem too-many-requests: an anonymous caller (no token, or a login with no linked VCell account) is over its share of this server, per client address: a burst of requests, a rate a second or an hour, or a number of requests at once. The limits are this server&#39;s settings (per server instance; heavier requests cost more). The member &#39;reason&#39; says which: rate, hourly or concurrency. Wait Retry-After seconds and retry, or sign in, which removes these limits. |  * Retry-After - Seconds to wait before retrying. <br>  |
| **500** | Data Access Exception |  -  |
| **503** | Problem service-unavailable: this server&#39;s capacity for anonymous callers is full. Retry after Retry-After seconds, or sign in. |  * Retry-After - Seconds to wait before retrying. <br>  |

## getPublicationByIdWithHttpInfo

> ApiResponse<Publication> getPublicationById getPublicationByIdWithHttpInfo(id)

Get publication by ID

### Example

```java
// Import classes:
import org.vcell.restclient.ApiClient;
import org.vcell.restclient.ApiException;
import org.vcell.restclient.ApiResponse;
import org.vcell.restclient.Configuration;
import org.vcell.restclient.models.*;
import org.vcell.restclient.api.PublicationResourceApi;

public class Example {
    public static void main(String[] args) {
        ApiClient defaultClient = Configuration.getDefaultApiClient();
        defaultClient.setBasePath("https://vcell.cam.uchc.edu");

        PublicationResourceApi apiInstance = new PublicationResourceApi(defaultClient);
        Long id = 56L; // Long | 
        try {
            ApiResponse<Publication> response = apiInstance.getPublicationByIdWithHttpInfo(id);
            System.out.println("Status code: " + response.getStatusCode());
            System.out.println("Response headers: " + response.getHeaders());
            System.out.println("Response body: " + response.getData());
        } catch (ApiException e) {
            System.err.println("Exception when calling PublicationResourceApi#getPublicationById");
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
| **id** | **Long**|  | |

### Return type

ApiResponse<[**Publication**](Publication.md)>


### Authorization

No authorization required

### HTTP request headers

- **Content-Type**: Not defined
- **Accept**: application/json, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
| **200** | OK |  -  |
| **429** | Problem too-many-requests: an anonymous caller (no token, or a login with no linked VCell account) is over its share of this server, per client address: a burst of requests, a rate a second or an hour, or a number of requests at once. The limits are this server&#39;s settings (per server instance; heavier requests cost more). The member &#39;reason&#39; says which: rate, hourly or concurrency. Wait Retry-After seconds and retry, or sign in, which removes these limits. |  * Retry-After - Seconds to wait before retrying. <br>  |
| **500** | Data Access Exception |  -  |
| **503** | Problem service-unavailable: this server&#39;s capacity for anonymous callers is full. Retry after Retry-After seconds, or sign in. |  * Retry-After - Seconds to wait before retrying. <br>  |


## getPublications

> List<Publication> getPublications()

Get all publications

### Example

```java
// Import classes:
import org.vcell.restclient.ApiClient;
import org.vcell.restclient.ApiException;
import org.vcell.restclient.Configuration;
import org.vcell.restclient.models.*;
import org.vcell.restclient.api.PublicationResourceApi;

public class Example {
    public static void main(String[] args) {
        ApiClient defaultClient = Configuration.getDefaultApiClient();
        defaultClient.setBasePath("https://vcell.cam.uchc.edu");

        PublicationResourceApi apiInstance = new PublicationResourceApi(defaultClient);
        try {
            List<Publication> result = apiInstance.getPublications();
            System.out.println(result);
        } catch (ApiException e) {
            System.err.println("Exception when calling PublicationResourceApi#getPublications");
            System.err.println("Status code: " + e.getCode());
            System.err.println("Reason: " + e.getResponseBody());
            System.err.println("Response headers: " + e.getResponseHeaders());
            e.printStackTrace();
        }
    }
}
```

### Parameters

This endpoint does not need any parameter.

### Return type

[**List&lt;Publication&gt;**](Publication.md)


### Authorization

No authorization required

### HTTP request headers

- **Content-Type**: Not defined
- **Accept**: application/json, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
| **200** | OK |  -  |
| **429** | Problem too-many-requests: an anonymous caller (no token, or a login with no linked VCell account) is over its share of this server, per client address: a burst of requests, a rate a second or an hour, or a number of requests at once. The limits are this server&#39;s settings (per server instance; heavier requests cost more). The member &#39;reason&#39; says which: rate, hourly or concurrency. Wait Retry-After seconds and retry, or sign in, which removes these limits. |  * Retry-After - Seconds to wait before retrying. <br>  |
| **500** | Data Access Exception |  -  |
| **503** | Problem service-unavailable: this server&#39;s capacity for anonymous callers is full. Retry after Retry-After seconds, or sign in. |  * Retry-After - Seconds to wait before retrying. <br>  |

## getPublicationsWithHttpInfo

> ApiResponse<List<Publication>> getPublications getPublicationsWithHttpInfo()

Get all publications

### Example

```java
// Import classes:
import org.vcell.restclient.ApiClient;
import org.vcell.restclient.ApiException;
import org.vcell.restclient.ApiResponse;
import org.vcell.restclient.Configuration;
import org.vcell.restclient.models.*;
import org.vcell.restclient.api.PublicationResourceApi;

public class Example {
    public static void main(String[] args) {
        ApiClient defaultClient = Configuration.getDefaultApiClient();
        defaultClient.setBasePath("https://vcell.cam.uchc.edu");

        PublicationResourceApi apiInstance = new PublicationResourceApi(defaultClient);
        try {
            ApiResponse<List<Publication>> response = apiInstance.getPublicationsWithHttpInfo();
            System.out.println("Status code: " + response.getStatusCode());
            System.out.println("Response headers: " + response.getHeaders());
            System.out.println("Response body: " + response.getData());
        } catch (ApiException e) {
            System.err.println("Exception when calling PublicationResourceApi#getPublications");
            System.err.println("Status code: " + e.getCode());
            System.err.println("Response headers: " + e.getResponseHeaders());
            System.err.println("Reason: " + e.getResponseBody());
            e.printStackTrace();
        }
    }
}
```

### Parameters

This endpoint does not need any parameter.

### Return type

ApiResponse<[**List&lt;Publication&gt;**](Publication.md)>


### Authorization

No authorization required

### HTTP request headers

- **Content-Type**: Not defined
- **Accept**: application/json, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
| **200** | OK |  -  |
| **429** | Problem too-many-requests: an anonymous caller (no token, or a login with no linked VCell account) is over its share of this server, per client address: a burst of requests, a rate a second or an hour, or a number of requests at once. The limits are this server&#39;s settings (per server instance; heavier requests cost more). The member &#39;reason&#39; says which: rate, hourly or concurrency. Wait Retry-After seconds and retry, or sign in, which removes these limits. |  * Retry-After - Seconds to wait before retrying. <br>  |
| **500** | Data Access Exception |  -  |
| **503** | Problem service-unavailable: this server&#39;s capacity for anonymous callers is full. Retry after Retry-After seconds, or sign in. |  * Retry-After - Seconds to wait before retrying. <br>  |


## publishBioModels

> void publishBioModels(id, publishModelsRequest)

Publish selected BioModels and MathModels associated with a publication

Sets the listed BioModel and MathModel versions of the publication to Published (curators only: the caller needs the publicationEditors claim, else 403). With no request body, or a null list, every version of that type linked to the publication is published. Every listed key must be a version linked to this publication, and every version must already be archived and public: its owner shares it with everyone and archives it first. Publishing does not change a version&#39;s access. If any version is refused, nothing is published, and the answer is 409 with a message naming each refused version and what it lacks (also when a version is made private or un-archived while the publish runs). Publishing a version that is already published is harmless.

### Example

```java
// Import classes:
import org.vcell.restclient.ApiClient;
import org.vcell.restclient.ApiException;
import org.vcell.restclient.Configuration;
import org.vcell.restclient.auth.*;
import org.vcell.restclient.models.*;
import org.vcell.restclient.api.PublicationResourceApi;

public class Example {
    public static void main(String[] args) {
        ApiClient defaultClient = Configuration.getDefaultApiClient();
        defaultClient.setBasePath("https://vcell.cam.uchc.edu");
        
        // Configure OAuth2 access token for authorization: openId
        OAuth openId = (OAuth) defaultClient.getAuthentication("openId");
        openId.setAccessToken("YOUR ACCESS TOKEN");

        PublicationResourceApi apiInstance = new PublicationResourceApi(defaultClient);
        Long id = 56L; // Long | 
        PublishModelsRequest publishModelsRequest = new PublishModelsRequest(); // PublishModelsRequest | 
        try {
            apiInstance.publishBioModels(id, publishModelsRequest);
        } catch (ApiException e) {
            System.err.println("Exception when calling PublicationResourceApi#publishBioModels");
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
| **id** | **Long**|  | |
| **publishModelsRequest** | [**PublishModelsRequest**](PublishModelsRequest.md)|  | [optional] |

### Return type


null (empty response body)

### Authorization

[openId](../README.md#openId)

### HTTP request headers

- **Content-Type**: application/json
- **Accept**: application/json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
| **204** | No Content |  -  |
| **401** | Not Authenticated |  -  |
| **403** | Not Allowed |  -  |
| **404** | Not found |  -  |
| **409** | Conflict with server state. |  -  |
| **500** | Data Access Exception |  -  |

## publishBioModelsWithHttpInfo

> ApiResponse<Void> publishBioModels publishBioModelsWithHttpInfo(id, publishModelsRequest)

Publish selected BioModels and MathModels associated with a publication

Sets the listed BioModel and MathModel versions of the publication to Published (curators only: the caller needs the publicationEditors claim, else 403). With no request body, or a null list, every version of that type linked to the publication is published. Every listed key must be a version linked to this publication, and every version must already be archived and public: its owner shares it with everyone and archives it first. Publishing does not change a version&#39;s access. If any version is refused, nothing is published, and the answer is 409 with a message naming each refused version and what it lacks (also when a version is made private or un-archived while the publish runs). Publishing a version that is already published is harmless.

### Example

```java
// Import classes:
import org.vcell.restclient.ApiClient;
import org.vcell.restclient.ApiException;
import org.vcell.restclient.ApiResponse;
import org.vcell.restclient.Configuration;
import org.vcell.restclient.auth.*;
import org.vcell.restclient.models.*;
import org.vcell.restclient.api.PublicationResourceApi;

public class Example {
    public static void main(String[] args) {
        ApiClient defaultClient = Configuration.getDefaultApiClient();
        defaultClient.setBasePath("https://vcell.cam.uchc.edu");
        
        // Configure OAuth2 access token for authorization: openId
        OAuth openId = (OAuth) defaultClient.getAuthentication("openId");
        openId.setAccessToken("YOUR ACCESS TOKEN");

        PublicationResourceApi apiInstance = new PublicationResourceApi(defaultClient);
        Long id = 56L; // Long | 
        PublishModelsRequest publishModelsRequest = new PublishModelsRequest(); // PublishModelsRequest | 
        try {
            ApiResponse<Void> response = apiInstance.publishBioModelsWithHttpInfo(id, publishModelsRequest);
            System.out.println("Status code: " + response.getStatusCode());
            System.out.println("Response headers: " + response.getHeaders());
        } catch (ApiException e) {
            System.err.println("Exception when calling PublicationResourceApi#publishBioModels");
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
| **id** | **Long**|  | |
| **publishModelsRequest** | [**PublishModelsRequest**](PublishModelsRequest.md)|  | [optional] |

### Return type


ApiResponse<Void>

### Authorization

[openId](../README.md#openId)

### HTTP request headers

- **Content-Type**: application/json
- **Accept**: application/json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
| **204** | No Content |  -  |
| **401** | Not Authenticated |  -  |
| **403** | Not Allowed |  -  |
| **404** | Not found |  -  |
| **409** | Conflict with server state. |  -  |
| **500** | Data Access Exception |  -  |


## updatePublication

> Publication updatePublication(publication)

Update publication

### Example

```java
// Import classes:
import org.vcell.restclient.ApiClient;
import org.vcell.restclient.ApiException;
import org.vcell.restclient.Configuration;
import org.vcell.restclient.auth.*;
import org.vcell.restclient.models.*;
import org.vcell.restclient.api.PublicationResourceApi;

public class Example {
    public static void main(String[] args) {
        ApiClient defaultClient = Configuration.getDefaultApiClient();
        defaultClient.setBasePath("https://vcell.cam.uchc.edu");
        
        // Configure OAuth2 access token for authorization: openId
        OAuth openId = (OAuth) defaultClient.getAuthentication("openId");
        openId.setAccessToken("YOUR ACCESS TOKEN");

        PublicationResourceApi apiInstance = new PublicationResourceApi(defaultClient);
        Publication publication = new Publication(); // Publication | 
        try {
            Publication result = apiInstance.updatePublication(publication);
            System.out.println(result);
        } catch (ApiException e) {
            System.err.println("Exception when calling PublicationResourceApi#updatePublication");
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
| **publication** | [**Publication**](Publication.md)|  | [optional] |

### Return type

[**Publication**](Publication.md)


### Authorization

[openId](../README.md#openId)

### HTTP request headers

- **Content-Type**: application/json
- **Accept**: application/json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
| **200** | OK |  -  |
| **400** | Bad Request. |  -  |
| **401** | Not Authenticated |  -  |
| **403** | Not Allowed |  -  |
| **500** | Data Access Exception |  -  |

## updatePublicationWithHttpInfo

> ApiResponse<Publication> updatePublication updatePublicationWithHttpInfo(publication)

Update publication

### Example

```java
// Import classes:
import org.vcell.restclient.ApiClient;
import org.vcell.restclient.ApiException;
import org.vcell.restclient.ApiResponse;
import org.vcell.restclient.Configuration;
import org.vcell.restclient.auth.*;
import org.vcell.restclient.models.*;
import org.vcell.restclient.api.PublicationResourceApi;

public class Example {
    public static void main(String[] args) {
        ApiClient defaultClient = Configuration.getDefaultApiClient();
        defaultClient.setBasePath("https://vcell.cam.uchc.edu");
        
        // Configure OAuth2 access token for authorization: openId
        OAuth openId = (OAuth) defaultClient.getAuthentication("openId");
        openId.setAccessToken("YOUR ACCESS TOKEN");

        PublicationResourceApi apiInstance = new PublicationResourceApi(defaultClient);
        Publication publication = new Publication(); // Publication | 
        try {
            ApiResponse<Publication> response = apiInstance.updatePublicationWithHttpInfo(publication);
            System.out.println("Status code: " + response.getStatusCode());
            System.out.println("Response headers: " + response.getHeaders());
            System.out.println("Response body: " + response.getData());
        } catch (ApiException e) {
            System.err.println("Exception when calling PublicationResourceApi#updatePublication");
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
| **publication** | [**Publication**](Publication.md)|  | [optional] |

### Return type

ApiResponse<[**Publication**](Publication.md)>


### Authorization

[openId](../README.md#openId)

### HTTP request headers

- **Content-Type**: application/json
- **Accept**: application/json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
| **200** | OK |  -  |
| **400** | Bad Request. |  -  |
| **401** | Not Authenticated |  -  |
| **403** | Not Allowed |  -  |
| **500** | Data Access Exception |  -  |

