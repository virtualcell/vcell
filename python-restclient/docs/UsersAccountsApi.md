# vcell_client.UsersAccountsApi

All URIs are relative to *https://vcell.cam.uchc.edu*

Method | HTTP request | Description
------------- | ------------- | -------------
[**get_my_account**](UsersAccountsApi.md#get_my_account) | **GET** /api/v2/users/me | Get your VCell account and roles
[**get_my_preferences**](UsersAccountsApi.md#get_my_preferences) | **GET** /api/v2/users/me/preferences | Get your preferences
[**list_my_events**](UsersAccountsApi.md#list_my_events) | **GET** /api/v2/users/me/events | Poll your events
[**replace_my_preferences**](UsersAccountsApi.md#replace_my_preferences) | **PUT** /api/v2/users/me/preferences | Replace your preferences


# **get_my_account**
> MyAccount get_my_account()

Get your VCell account and roles

Returns the VCell account linked to the signed-in login: its user id and name, when it was linked, and the VCell roles it holds. Roles come from VCell's database, never from a claim in the sign-in token; a change of roles shows within a minute. A login with no linked VCell account gets 200 with linked false and no roles. Anonymous callers get 401 (not-authenticated).

### Example

* OAuth Authentication (openId):
```python
import time
import os
import vcell_client
from vcell_client.models.my_account import MyAccount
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
    api_instance = vcell_client.UsersAccountsApi(api_client)

    try:
        # Get your VCell account and roles
        api_response = api_instance.get_my_account()
        print("The response of UsersAccountsApi->get_my_account:\n")
        pprint(api_response)
    except Exception as e:
        print("Exception when calling UsersAccountsApi->get_my_account: %s\n" % e)
```



### Parameters
This endpoint does not need any parameter.

### Return type

[**MyAccount**](MyAccount.md)

### Authorization

[openId](../README.md#openId)

### HTTP request headers

 - **Content-Type**: Not defined
 - **Accept**: application/json, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
**200** | The caller&#39;s account, or linked false for a login with no linked VCell account. |  -  |
**401** | Problem not-authenticated: no valid sign-in. |  -  |
**403** | Problem forbidden: the login is linked to more than one VCell account. |  -  |
**426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
**500** | Problem internal-error: unexpected server error. |  -  |

[[Back to top]](#) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to Model list]](../README.md#documentation-for-models) [[Back to README]](../README.md)

# **get_my_preferences**
> Preferences get_my_preferences()

Get your preferences

Returns all preferences stored for the signed-in user, sorted by key; an empty list if there are none. Requires a signed-in user with a linked VCell account, and acts on that user's own preferences only. Anonymous callers get 401 (not-authenticated): anonymous desktop users keep preferences locally. A login with no linked VCell account gets 403 (account-not-linked).

### Example

* OAuth Authentication (openId):
```python
import time
import os
import vcell_client
from vcell_client.models.preferences import Preferences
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
    api_instance = vcell_client.UsersAccountsApi(api_client)

    try:
        # Get your preferences
        api_response = api_instance.get_my_preferences()
        print("The response of UsersAccountsApi->get_my_preferences:\n")
        pprint(api_response)
    except Exception as e:
        print("Exception when calling UsersAccountsApi->get_my_preferences: %s\n" % e)
```



### Parameters
This endpoint does not need any parameter.

### Return type

[**Preferences**](Preferences.md)

### Authorization

[openId](../README.md#openId)

### HTTP request headers

 - **Content-Type**: Not defined
 - **Accept**: application/json, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
**200** | The user&#39;s preferences. |  -  |
**401** | Problem not-authenticated: no valid sign-in. |  -  |
**403** | Problem account-not-linked: the login has no linked VCell account; or forbidden: the login is linked to more than one VCell account. |  -  |
**426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
**500** | Problem internal-error: unexpected server error. |  -  |

[[Back to top]](#) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to Model list]](../README.md#documentation-for-models) [[Back to README]](../README.md)

# **list_my_events**
> EventPage list_my_events(after=after, limit=limit)

Poll your events

Returns the signed-in user's events after a cursor, oldest first: changes of their simulation jobs and export jobs, and announcements to all users. Events are notifications; the resources they name are the truth. Start without 'after': the answer has no events and a cursor at the head of the log. Then poll with 'after' set to the last answer's nextCursor, which every answer carries, even an empty one; when hasMore is true, poll again at once. Events appear a few seconds after they happen (the server holds the newest back until they are settled). A cursor older than the log's retention (about a day), or one the server can no longer read (for example after a server change), is refused with 410 (cursor-expired): re-read the resources you follow (simulation run statuses, export jobs) and continue from the cursor the problem carries. Requires a signed-in user with a linked VCell account, and returns only that user's events and announcements; there is no way to name another user. Anonymous callers get 401 (not-authenticated); a login with no linked VCell account gets 403 (account-not-linked).

### Example

* OAuth Authentication (openId):
```python
import time
import os
import vcell_client
from vcell_client.models.event_page import EventPage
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
    api_instance = vcell_client.UsersAccountsApi(api_client)
    after = 'after_example' # str | The cursor to continue from: nextCursor of the previous answer, exactly as received. Omit it to start at the head of the log. (optional)
    limit = 500 # int | At most this many events, from 1 to 1000; default 500. (optional) (default to 500)

    try:
        # Poll your events
        api_response = api_instance.list_my_events(after=after, limit=limit)
        print("The response of UsersAccountsApi->list_my_events:\n")
        pprint(api_response)
    except Exception as e:
        print("Exception when calling UsersAccountsApi->list_my_events: %s\n" % e)
```



### Parameters

Name | Type | Description  | Notes
------------- | ------------- | ------------- | -------------
 **after** | **str**| The cursor to continue from: nextCursor of the previous answer, exactly as received. Omit it to start at the head of the log. | [optional] 
 **limit** | **int**| At most this many events, from 1 to 1000; default 500. | [optional] [default to 500]

### Return type

[**EventPage**](EventPage.md)

### Authorization

[openId](../README.md#openId)

### HTTP request headers

 - **Content-Type**: Not defined
 - **Accept**: application/json, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
**200** | The events after the cursor, with the next cursor. |  -  |
**400** | Problem validation-failed, with errors[] naming each invalid parameter: &#39;after&#39; (invalid-cursor: not in a cursor&#39;s form, or dated in the future), &#39;limit&#39; (invalid-value, out-of-range). |  -  |
**401** | Problem not-authenticated: no valid sign-in. |  -  |
**403** | Problem account-not-linked: the login has no linked VCell account; or forbidden: the login is linked to more than one VCell account. |  -  |
**410** | Problem cursor-expired: the cursor is older than the log&#39;s retention, or this server can no longer read it (it was issued before a server change, or not issued to you). Its &#39;cursor&#39; member is a head cursor: re-read the resources you follow, then poll with it. |  -  |
**426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
**500** | Problem internal-error: unexpected server error. |  -  |

[[Back to top]](#) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to Model list]](../README.md#documentation-for-models) [[Back to README]](../README.md)

# **replace_my_preferences**
> Preferences replace_my_preferences(preferences)

Replace your preferences

Replaces all preferences of the signed-in user with the ones sent, in one transaction, and returns what is now stored (sorted by key). Preferences not in the request are removed; an empty list removes them all. Keys must be unique; keys and values must be non-empty and at most 128 and 4000 characters as stored (a single quote is stored as 6 characters); at most 500 preferences. Requires a signed-in user with a linked VCell account, and acts on that user's own preferences only. Anonymous callers get 401 (not-authenticated): anonymous desktop users keep preferences locally. A login with no linked VCell account gets 403 (account-not-linked).

### Example

* OAuth Authentication (openId):
```python
import time
import os
import vcell_client
from vcell_client.models.preferences import Preferences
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
    api_instance = vcell_client.UsersAccountsApi(api_client)
    preferences = vcell_client.Preferences() # Preferences | 

    try:
        # Replace your preferences
        api_response = api_instance.replace_my_preferences(preferences)
        print("The response of UsersAccountsApi->replace_my_preferences:\n")
        pprint(api_response)
    except Exception as e:
        print("Exception when calling UsersAccountsApi->replace_my_preferences: %s\n" % e)
```



### Parameters

Name | Type | Description  | Notes
------------- | ------------- | ------------- | -------------
 **preferences** | [**Preferences**](Preferences.md)|  | 

### Return type

[**Preferences**](Preferences.md)

### Authorization

[openId](../README.md#openId)

### HTTP request headers

 - **Content-Type**: application/json
 - **Accept**: application/json, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
**200** | The preferences now stored. |  -  |
**400** | Problem validation-failed (with errors[] naming each invalid field: required, too-long, duplicate) or bad-request (unreadable body). |  -  |
**401** | Problem not-authenticated: no valid sign-in. |  -  |
**403** | Problem account-not-linked: the login has no linked VCell account; or forbidden: the login is linked to more than one VCell account. |  -  |
**413** | Problem request-too-large: more than 500 preferences. |  -  |
**415** | Problem about:blank: the request body is not application/json. |  -  |
**426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
**500** | Problem internal-error: unexpected server error. |  -  |

[[Back to top]](#) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to Model list]](../README.md#documentation-for-models) [[Back to README]](../README.md)

