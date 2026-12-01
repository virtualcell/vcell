# UsersAccountsApi

All URIs are relative to *https://vcell.cam.uchc.edu*

| Method | HTTP request | Description |
|------------- | ------------- | -------------|
| [**getMyPreferences**](UsersAccountsApi.md#getMyPreferences) | **GET** /api/v2/users/me/preferences | Get your preferences |
| [**getMyPreferencesWithHttpInfo**](UsersAccountsApi.md#getMyPreferencesWithHttpInfo) | **GET** /api/v2/users/me/preferences | Get your preferences |
| [**replaceMyPreferences**](UsersAccountsApi.md#replaceMyPreferences) | **PUT** /api/v2/users/me/preferences | Replace your preferences |
| [**replaceMyPreferencesWithHttpInfo**](UsersAccountsApi.md#replaceMyPreferencesWithHttpInfo) | **PUT** /api/v2/users/me/preferences | Replace your preferences |



## getMyPreferences

> org.vcell.api.dto.users.Preferences getMyPreferences()

Get your preferences

Returns all preferences stored for the signed-in user, sorted by key; an empty list if there are none. Requires a signed-in user with a linked VCell account, and acts on that user&#39;s own preferences only. Anonymous callers get 401 (not-authenticated): anonymous desktop users keep preferences locally. A login with no linked VCell account gets 403 (account-not-linked).

### Example

```java
// Import classes:
import org.vcell.restclient.ApiClient;
import org.vcell.restclient.ApiException;
import org.vcell.restclient.Configuration;
import org.vcell.restclient.auth.*;
import org.vcell.restclient.models.*;
import org.vcell.restclient.api.UsersAccountsApi;

public class Example {
    public static void main(String[] args) {
        ApiClient defaultClient = Configuration.getDefaultApiClient();
        defaultClient.setBasePath("https://vcell.cam.uchc.edu");
        

        UsersAccountsApi apiInstance = new UsersAccountsApi(defaultClient);
        try {
            org.vcell.api.dto.users.Preferences result = apiInstance.getMyPreferences();
            System.out.println(result);
        } catch (ApiException e) {
            System.err.println("Exception when calling UsersAccountsApi#getMyPreferences");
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

[**org.vcell.api.dto.users.Preferences**](org.vcell.api.dto.users.Preferences.md)


### Authorization

[openId](../README.md#openId)

### HTTP request headers

- **Content-Type**: Not defined
- **Accept**: application/json, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
| **200** | The user&#39;s preferences. |  -  |
| **401** | Problem not-authenticated: no valid sign-in. |  -  |
| **403** | Problem account-not-linked: the login has no linked VCell account; or forbidden: the login is linked to more than one VCell account. |  -  |
| **500** | Problem internal-error: unexpected server error. |  -  |

## getMyPreferencesWithHttpInfo

> ApiResponse<org.vcell.api.dto.users.Preferences> getMyPreferences getMyPreferencesWithHttpInfo()

Get your preferences

Returns all preferences stored for the signed-in user, sorted by key; an empty list if there are none. Requires a signed-in user with a linked VCell account, and acts on that user&#39;s own preferences only. Anonymous callers get 401 (not-authenticated): anonymous desktop users keep preferences locally. A login with no linked VCell account gets 403 (account-not-linked).

### Example

```java
// Import classes:
import org.vcell.restclient.ApiClient;
import org.vcell.restclient.ApiException;
import org.vcell.restclient.ApiResponse;
import org.vcell.restclient.Configuration;
import org.vcell.restclient.auth.*;
import org.vcell.restclient.models.*;
import org.vcell.restclient.api.UsersAccountsApi;

public class Example {
    public static void main(String[] args) {
        ApiClient defaultClient = Configuration.getDefaultApiClient();
        defaultClient.setBasePath("https://vcell.cam.uchc.edu");
        

        UsersAccountsApi apiInstance = new UsersAccountsApi(defaultClient);
        try {
            ApiResponse<org.vcell.api.dto.users.Preferences> response = apiInstance.getMyPreferencesWithHttpInfo();
            System.out.println("Status code: " + response.getStatusCode());
            System.out.println("Response headers: " + response.getHeaders());
            System.out.println("Response body: " + response.getData());
        } catch (ApiException e) {
            System.err.println("Exception when calling UsersAccountsApi#getMyPreferences");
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

ApiResponse<[**org.vcell.api.dto.users.Preferences**](org.vcell.api.dto.users.Preferences.md)>


### Authorization

[openId](../README.md#openId)

### HTTP request headers

- **Content-Type**: Not defined
- **Accept**: application/json, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
| **200** | The user&#39;s preferences. |  -  |
| **401** | Problem not-authenticated: no valid sign-in. |  -  |
| **403** | Problem account-not-linked: the login has no linked VCell account; or forbidden: the login is linked to more than one VCell account. |  -  |
| **500** | Problem internal-error: unexpected server error. |  -  |


## replaceMyPreferences

> org.vcell.api.dto.users.Preferences replaceMyPreferences(orgVcellApiDtoUsersPreferences)

Replace your preferences

Replaces all preferences of the signed-in user with the ones sent, in one transaction, and returns what is now stored (sorted by key). Preferences not in the request are removed; an empty list removes them all. Keys must be unique; keys and values must be non-empty and at most 128 and 4000 characters as stored (a single quote is stored as 6 characters); at most 500 preferences. Requires a signed-in user with a linked VCell account, and acts on that user&#39;s own preferences only. Anonymous callers get 401 (not-authenticated): anonymous desktop users keep preferences locally. A login with no linked VCell account gets 403 (account-not-linked).

### Example

```java
// Import classes:
import org.vcell.restclient.ApiClient;
import org.vcell.restclient.ApiException;
import org.vcell.restclient.Configuration;
import org.vcell.restclient.auth.*;
import org.vcell.restclient.models.*;
import org.vcell.restclient.api.UsersAccountsApi;

public class Example {
    public static void main(String[] args) {
        ApiClient defaultClient = Configuration.getDefaultApiClient();
        defaultClient.setBasePath("https://vcell.cam.uchc.edu");
        

        UsersAccountsApi apiInstance = new UsersAccountsApi(defaultClient);
        org.vcell.api.dto.users.Preferences orgVcellApiDtoUsersPreferences = new org.vcell.api.dto.users.Preferences(); // org.vcell.api.dto.users.Preferences | 
        try {
            org.vcell.api.dto.users.Preferences result = apiInstance.replaceMyPreferences(orgVcellApiDtoUsersPreferences);
            System.out.println(result);
        } catch (ApiException e) {
            System.err.println("Exception when calling UsersAccountsApi#replaceMyPreferences");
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
| **orgVcellApiDtoUsersPreferences** | [**org.vcell.api.dto.users.Preferences**](org.vcell.api.dto.users.Preferences.md)|  | |

### Return type

[**org.vcell.api.dto.users.Preferences**](org.vcell.api.dto.users.Preferences.md)


### Authorization

[openId](../README.md#openId)

### HTTP request headers

- **Content-Type**: application/json
- **Accept**: application/json, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
| **200** | The preferences now stored. |  -  |
| **400** | Problem validation-failed (with errors[] naming each invalid field: required, too-long, duplicate) or bad-request (unreadable body). |  -  |
| **401** | Problem not-authenticated: no valid sign-in. |  -  |
| **403** | Problem account-not-linked: the login has no linked VCell account; or forbidden: the login is linked to more than one VCell account. |  -  |
| **413** | Problem request-too-large: more than 500 preferences. |  -  |
| **415** | Problem about:blank: the request body is not application/json. |  -  |
| **500** | Problem internal-error: unexpected server error. |  -  |

## replaceMyPreferencesWithHttpInfo

> ApiResponse<org.vcell.api.dto.users.Preferences> replaceMyPreferences replaceMyPreferencesWithHttpInfo(orgVcellApiDtoUsersPreferences)

Replace your preferences

Replaces all preferences of the signed-in user with the ones sent, in one transaction, and returns what is now stored (sorted by key). Preferences not in the request are removed; an empty list removes them all. Keys must be unique; keys and values must be non-empty and at most 128 and 4000 characters as stored (a single quote is stored as 6 characters); at most 500 preferences. Requires a signed-in user with a linked VCell account, and acts on that user&#39;s own preferences only. Anonymous callers get 401 (not-authenticated): anonymous desktop users keep preferences locally. A login with no linked VCell account gets 403 (account-not-linked).

### Example

```java
// Import classes:
import org.vcell.restclient.ApiClient;
import org.vcell.restclient.ApiException;
import org.vcell.restclient.ApiResponse;
import org.vcell.restclient.Configuration;
import org.vcell.restclient.auth.*;
import org.vcell.restclient.models.*;
import org.vcell.restclient.api.UsersAccountsApi;

public class Example {
    public static void main(String[] args) {
        ApiClient defaultClient = Configuration.getDefaultApiClient();
        defaultClient.setBasePath("https://vcell.cam.uchc.edu");
        

        UsersAccountsApi apiInstance = new UsersAccountsApi(defaultClient);
        org.vcell.api.dto.users.Preferences orgVcellApiDtoUsersPreferences = new org.vcell.api.dto.users.Preferences(); // org.vcell.api.dto.users.Preferences | 
        try {
            ApiResponse<org.vcell.api.dto.users.Preferences> response = apiInstance.replaceMyPreferencesWithHttpInfo(orgVcellApiDtoUsersPreferences);
            System.out.println("Status code: " + response.getStatusCode());
            System.out.println("Response headers: " + response.getHeaders());
            System.out.println("Response body: " + response.getData());
        } catch (ApiException e) {
            System.err.println("Exception when calling UsersAccountsApi#replaceMyPreferences");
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
| **orgVcellApiDtoUsersPreferences** | [**org.vcell.api.dto.users.Preferences**](org.vcell.api.dto.users.Preferences.md)|  | |

### Return type

ApiResponse<[**org.vcell.api.dto.users.Preferences**](org.vcell.api.dto.users.Preferences.md)>


### Authorization

[openId](../README.md#openId)

### HTTP request headers

- **Content-Type**: application/json
- **Accept**: application/json, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
| **200** | The preferences now stored. |  -  |
| **400** | Problem validation-failed (with errors[] naming each invalid field: required, too-long, duplicate) or bad-request (unreadable body). |  -  |
| **401** | Problem not-authenticated: no valid sign-in. |  -  |
| **403** | Problem account-not-linked: the login has no linked VCell account; or forbidden: the login is linked to more than one VCell account. |  -  |
| **413** | Problem request-too-large: more than 500 preferences. |  -  |
| **415** | Problem about:blank: the request body is not application/json. |  -  |
| **500** | Problem internal-error: unexpected server error. |  -  |

