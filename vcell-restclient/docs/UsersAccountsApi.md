# UsersAccountsApi

All URIs are relative to *https://vcell.cam.uchc.edu*

| Method | HTTP request | Description |
|------------- | ------------- | -------------|
| [**getMyAccount**](UsersAccountsApi.md#getMyAccount) | **GET** /api/v2/users/me | Get your VCell account and roles |
| [**getMyAccountWithHttpInfo**](UsersAccountsApi.md#getMyAccountWithHttpInfo) | **GET** /api/v2/users/me | Get your VCell account and roles |
| [**getMyPreferences**](UsersAccountsApi.md#getMyPreferences) | **GET** /api/v2/users/me/preferences | Get your preferences |
| [**getMyPreferencesWithHttpInfo**](UsersAccountsApi.md#getMyPreferencesWithHttpInfo) | **GET** /api/v2/users/me/preferences | Get your preferences |
| [**listMyEvents**](UsersAccountsApi.md#listMyEvents) | **GET** /api/v2/users/me/events | Poll your events |
| [**listMyEventsWithHttpInfo**](UsersAccountsApi.md#listMyEventsWithHttpInfo) | **GET** /api/v2/users/me/events | Poll your events |
| [**replaceMyPreferences**](UsersAccountsApi.md#replaceMyPreferences) | **PUT** /api/v2/users/me/preferences | Replace your preferences |
| [**replaceMyPreferencesWithHttpInfo**](UsersAccountsApi.md#replaceMyPreferencesWithHttpInfo) | **PUT** /api/v2/users/me/preferences | Replace your preferences |



## getMyAccount

> org.vcell.api.dto.users.MyAccount getMyAccount()

Get your VCell account and roles

Returns the VCell account linked to the signed-in login: its user id and name, when it was linked, and the VCell roles it holds. Roles come from VCell&#39;s database, never from a claim in the sign-in token; a change of roles shows within a minute. A login with no linked VCell account gets 200 with linked false and no roles. Anonymous callers get 401 (not-authenticated).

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
        
        // Configure OAuth2 access token for authorization: openId
        OAuth openId = (OAuth) defaultClient.getAuthentication("openId");
        openId.setAccessToken("YOUR ACCESS TOKEN");

        UsersAccountsApi apiInstance = new UsersAccountsApi(defaultClient);
        try {
            org.vcell.api.dto.users.MyAccount result = apiInstance.getMyAccount();
            System.out.println(result);
        } catch (ApiException e) {
            System.err.println("Exception when calling UsersAccountsApi#getMyAccount");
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

[**org.vcell.api.dto.users.MyAccount**](org.vcell.api.dto.users.MyAccount.md)


### Authorization

[openId](../README.md#openId)

### HTTP request headers

- **Content-Type**: Not defined
- **Accept**: application/json, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
| **200** | The caller&#39;s account, or linked false for a login with no linked VCell account. |  -  |
| **401** | Problem not-authenticated: no valid sign-in. |  -  |
| **403** | Problem forbidden: the login is linked to more than one VCell account. |  -  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **500** | Problem internal-error: unexpected server error. |  -  |

## getMyAccountWithHttpInfo

> ApiResponse<org.vcell.api.dto.users.MyAccount> getMyAccount getMyAccountWithHttpInfo()

Get your VCell account and roles

Returns the VCell account linked to the signed-in login: its user id and name, when it was linked, and the VCell roles it holds. Roles come from VCell&#39;s database, never from a claim in the sign-in token; a change of roles shows within a minute. A login with no linked VCell account gets 200 with linked false and no roles. Anonymous callers get 401 (not-authenticated).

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
        
        // Configure OAuth2 access token for authorization: openId
        OAuth openId = (OAuth) defaultClient.getAuthentication("openId");
        openId.setAccessToken("YOUR ACCESS TOKEN");

        UsersAccountsApi apiInstance = new UsersAccountsApi(defaultClient);
        try {
            ApiResponse<org.vcell.api.dto.users.MyAccount> response = apiInstance.getMyAccountWithHttpInfo();
            System.out.println("Status code: " + response.getStatusCode());
            System.out.println("Response headers: " + response.getHeaders());
            System.out.println("Response body: " + response.getData());
        } catch (ApiException e) {
            System.err.println("Exception when calling UsersAccountsApi#getMyAccount");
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

ApiResponse<[**org.vcell.api.dto.users.MyAccount**](org.vcell.api.dto.users.MyAccount.md)>


### Authorization

[openId](../README.md#openId)

### HTTP request headers

- **Content-Type**: Not defined
- **Accept**: application/json, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
| **200** | The caller&#39;s account, or linked false for a login with no linked VCell account. |  -  |
| **401** | Problem not-authenticated: no valid sign-in. |  -  |
| **403** | Problem forbidden: the login is linked to more than one VCell account. |  -  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **500** | Problem internal-error: unexpected server error. |  -  |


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
        
        // Configure OAuth2 access token for authorization: openId
        OAuth openId = (OAuth) defaultClient.getAuthentication("openId");
        openId.setAccessToken("YOUR ACCESS TOKEN");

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
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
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
        
        // Configure OAuth2 access token for authorization: openId
        OAuth openId = (OAuth) defaultClient.getAuthentication("openId");
        openId.setAccessToken("YOUR ACCESS TOKEN");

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
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **500** | Problem internal-error: unexpected server error. |  -  |


## listMyEvents

> org.vcell.api.dto.events.EventPage listMyEvents(after, limit)

Poll your events

Returns the signed-in user&#39;s events after a cursor, oldest first: changes of their simulation jobs and export jobs, and announcements to all users. Events are notifications; the resources they name are the truth. Start without &#39;after&#39;: the answer has no events and a cursor at the head of the log. Then poll with &#39;after&#39; set to the last answer&#39;s nextCursor, which every answer carries, even an empty one; when hasMore is true, poll again at once. Events appear a few seconds after they happen (the server holds the newest back until they are settled). A cursor older than the log&#39;s retention (about a day), or one the server can no longer read (for example after a server change), is refused with 410 (cursor-expired): re-read the resources you follow (simulation run statuses, export jobs) and continue from the cursor the problem carries. Requires a signed-in user with a linked VCell account, and returns only that user&#39;s events and announcements; there is no way to name another user. Anonymous callers get 401 (not-authenticated); a login with no linked VCell account gets 403 (account-not-linked).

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
        
        // Configure OAuth2 access token for authorization: openId
        OAuth openId = (OAuth) defaultClient.getAuthentication("openId");
        openId.setAccessToken("YOUR ACCESS TOKEN");

        UsersAccountsApi apiInstance = new UsersAccountsApi(defaultClient);
        String after = "after_example"; // String | The cursor to continue from: nextCursor of the previous answer, exactly as received. Omit it to start at the head of the log.
        Integer limit = 500; // Integer | At most this many events, from 1 to 1000; default 500.
        try {
            org.vcell.api.dto.events.EventPage result = apiInstance.listMyEvents(after, limit);
            System.out.println(result);
        } catch (ApiException e) {
            System.err.println("Exception when calling UsersAccountsApi#listMyEvents");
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
| **after** | **String**| The cursor to continue from: nextCursor of the previous answer, exactly as received. Omit it to start at the head of the log. | [optional] |
| **limit** | **Integer**| At most this many events, from 1 to 1000; default 500. | [optional] [default to 500] |

### Return type

[**org.vcell.api.dto.events.EventPage**](org.vcell.api.dto.events.EventPage.md)


### Authorization

[openId](../README.md#openId)

### HTTP request headers

- **Content-Type**: Not defined
- **Accept**: application/json, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
| **200** | The events after the cursor, with the next cursor. |  -  |
| **400** | Problem validation-failed, with errors[] naming each invalid parameter: &#39;after&#39; (invalid-cursor: not in a cursor&#39;s form, or dated in the future), &#39;limit&#39; (invalid-value, out-of-range). |  -  |
| **401** | Problem not-authenticated: no valid sign-in. |  -  |
| **403** | Problem account-not-linked: the login has no linked VCell account; or forbidden: the login is linked to more than one VCell account. |  -  |
| **410** | Problem cursor-expired: the cursor is older than the log&#39;s retention, or this server can no longer read it (it was issued before a server change, or not issued to you). Its &#39;cursor&#39; member is a head cursor: re-read the resources you follow, then poll with it. |  -  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **500** | Problem internal-error: unexpected server error. |  -  |

## listMyEventsWithHttpInfo

> ApiResponse<org.vcell.api.dto.events.EventPage> listMyEvents listMyEventsWithHttpInfo(after, limit)

Poll your events

Returns the signed-in user&#39;s events after a cursor, oldest first: changes of their simulation jobs and export jobs, and announcements to all users. Events are notifications; the resources they name are the truth. Start without &#39;after&#39;: the answer has no events and a cursor at the head of the log. Then poll with &#39;after&#39; set to the last answer&#39;s nextCursor, which every answer carries, even an empty one; when hasMore is true, poll again at once. Events appear a few seconds after they happen (the server holds the newest back until they are settled). A cursor older than the log&#39;s retention (about a day), or one the server can no longer read (for example after a server change), is refused with 410 (cursor-expired): re-read the resources you follow (simulation run statuses, export jobs) and continue from the cursor the problem carries. Requires a signed-in user with a linked VCell account, and returns only that user&#39;s events and announcements; there is no way to name another user. Anonymous callers get 401 (not-authenticated); a login with no linked VCell account gets 403 (account-not-linked).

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
        
        // Configure OAuth2 access token for authorization: openId
        OAuth openId = (OAuth) defaultClient.getAuthentication("openId");
        openId.setAccessToken("YOUR ACCESS TOKEN");

        UsersAccountsApi apiInstance = new UsersAccountsApi(defaultClient);
        String after = "after_example"; // String | The cursor to continue from: nextCursor of the previous answer, exactly as received. Omit it to start at the head of the log.
        Integer limit = 500; // Integer | At most this many events, from 1 to 1000; default 500.
        try {
            ApiResponse<org.vcell.api.dto.events.EventPage> response = apiInstance.listMyEventsWithHttpInfo(after, limit);
            System.out.println("Status code: " + response.getStatusCode());
            System.out.println("Response headers: " + response.getHeaders());
            System.out.println("Response body: " + response.getData());
        } catch (ApiException e) {
            System.err.println("Exception when calling UsersAccountsApi#listMyEvents");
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
| **after** | **String**| The cursor to continue from: nextCursor of the previous answer, exactly as received. Omit it to start at the head of the log. | [optional] |
| **limit** | **Integer**| At most this many events, from 1 to 1000; default 500. | [optional] [default to 500] |

### Return type

ApiResponse<[**org.vcell.api.dto.events.EventPage**](org.vcell.api.dto.events.EventPage.md)>


### Authorization

[openId](../README.md#openId)

### HTTP request headers

- **Content-Type**: Not defined
- **Accept**: application/json, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
| **200** | The events after the cursor, with the next cursor. |  -  |
| **400** | Problem validation-failed, with errors[] naming each invalid parameter: &#39;after&#39; (invalid-cursor: not in a cursor&#39;s form, or dated in the future), &#39;limit&#39; (invalid-value, out-of-range). |  -  |
| **401** | Problem not-authenticated: no valid sign-in. |  -  |
| **403** | Problem account-not-linked: the login has no linked VCell account; or forbidden: the login is linked to more than one VCell account. |  -  |
| **410** | Problem cursor-expired: the cursor is older than the log&#39;s retention, or this server can no longer read it (it was issued before a server change, or not issued to you). Its &#39;cursor&#39; member is a head cursor: re-read the resources you follow, then poll with it. |  -  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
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
        
        // Configure OAuth2 access token for authorization: openId
        OAuth openId = (OAuth) defaultClient.getAuthentication("openId");
        openId.setAccessToken("YOUR ACCESS TOKEN");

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
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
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
        
        // Configure OAuth2 access token for authorization: openId
        OAuth openId = (OAuth) defaultClient.getAuthentication("openId");
        openId.setAccessToken("YOUR ACCESS TOKEN");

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
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **500** | Problem internal-error: unexpected server error. |  -  |

