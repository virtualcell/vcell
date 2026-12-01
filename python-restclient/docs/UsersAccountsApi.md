# vcell_client.UsersAccountsApi

All URIs are relative to *https://vcell.cam.uchc.edu*

Method | HTTP request | Description
------------- | ------------- | -------------
[**get_my_preferences**](UsersAccountsApi.md#get_my_preferences) | **GET** /api/v2/users/me/preferences | Get your preferences
[**replace_my_preferences**](UsersAccountsApi.md#replace_my_preferences) | **PUT** /api/v2/users/me/preferences | Replace your preferences


# **get_my_preferences**
> Preferences get_my_preferences()

Get your preferences

Returns all preferences stored for the signed-in user, sorted by key; an empty list if there are none. Requires a signed-in user with a linked VCell account, and acts on that user's own preferences only. Anonymous callers get 401 (not-authenticated): anonymous desktop users keep preferences locally. A login with no linked VCell account gets 403 (account-not-linked).

### Example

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
**500** | Problem internal-error: unexpected server error. |  -  |

[[Back to top]](#) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to Model list]](../README.md#documentation-for-models) [[Back to README]](../README.md)

# **replace_my_preferences**
> Preferences replace_my_preferences(preferences)

Replace your preferences

Replaces all preferences of the signed-in user with the ones sent, in one transaction, and returns what is now stored (sorted by key). Preferences not in the request are removed; an empty list removes them all. Keys must be unique; keys and values must be non-empty and at most 128 and 4000 characters as stored (a single quote is stored as 6 characters); at most 500 preferences. Requires a signed-in user with a linked VCell account, and acts on that user's own preferences only. Anonymous callers get 401 (not-authenticated): anonymous desktop users keep preferences locally. A login with no linked VCell account gets 403 (account-not-linked).

### Example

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
**500** | Problem internal-error: unexpected server error. |  -  |

[[Back to top]](#) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to Model list]](../README.md#documentation-for-models) [[Back to README]](../README.md)

