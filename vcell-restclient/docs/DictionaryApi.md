# DictionaryApi

All URIs are relative to *https://vcell.cam.uchc.edu*

| Method | HTTP request | Description |
|------------- | ------------- | -------------|
| [**getModelReactionModelVcml**](DictionaryApi.md#getModelReactionModelVcml) | **GET** /api/v2/dictionary/reactions/{reactionId}/model | Get a reaction&#39;s model as VCML |
| [**getModelReactionModelVcmlWithHttpInfo**](DictionaryApi.md#getModelReactionModelVcmlWithHttpInfo) | **GET** /api/v2/dictionary/reactions/{reactionId}/model | Get a reaction&#39;s model as VCML |
| [**listDictionaryCompounds**](DictionaryApi.md#listDictionaryCompounds) | **GET** /api/v2/dictionary/compounds | Search the dictionary&#39;s compounds |
| [**listDictionaryCompoundsWithHttpInfo**](DictionaryApi.md#listDictionaryCompoundsWithHttpInfo) | **GET** /api/v2/dictionary/compounds | Search the dictionary&#39;s compounds |
| [**listDictionaryEnzymes**](DictionaryApi.md#listDictionaryEnzymes) | **GET** /api/v2/dictionary/enzymes | Search the dictionary&#39;s enzymes |
| [**listDictionaryEnzymesWithHttpInfo**](DictionaryApi.md#listDictionaryEnzymesWithHttpInfo) | **GET** /api/v2/dictionary/enzymes | Search the dictionary&#39;s enzymes |
| [**listDictionaryProteins**](DictionaryApi.md#listDictionaryProteins) | **GET** /api/v2/dictionary/proteins | Search the dictionary&#39;s proteins |
| [**listDictionaryProteinsWithHttpInfo**](DictionaryApi.md#listDictionaryProteinsWithHttpInfo) | **GET** /api/v2/dictionary/proteins | Search the dictionary&#39;s proteins |
| [**listModelReactions**](DictionaryApi.md#listModelReactions) | **GET** /api/v2/dictionary/reactions | Search reactions in saved models |
| [**listModelReactionsWithHttpInfo**](DictionaryApi.md#listModelReactionsWithHttpInfo) | **GET** /api/v2/dictionary/reactions | Search reactions in saved models |
| [**listReactionSources**](DictionaryApi.md#listReactionSources) | **GET** /api/v2/dictionary/reaction-sources | List BioModels containing reactions |
| [**listReactionSourcesWithHttpInfo**](DictionaryApi.md#listReactionSourcesWithHttpInfo) | **GET** /api/v2/dictionary/reaction-sources | List BioModels containing reactions |
| [**listSpeciesNameMatches**](DictionaryApi.md#listSpeciesNameMatches) | **GET** /api/v2/dictionary/species-name-matches | Find BioModels by species names |
| [**listSpeciesNameMatchesWithHttpInfo**](DictionaryApi.md#listSpeciesNameMatchesWithHttpInfo) | **GET** /api/v2/dictionary/species-name-matches | Find BioModels by species names |



## getModelReactionModelVcml

> String getModelReactionModelVcml(reactionId)

Get a reaction&#39;s model as VCML

**Transitional (RPC-shaped).** Temporary port of RPC B12 &#x60;getReactionStepAsModel&#x60; for the 2027-01-05 RPC-free desktop cutover; not the final shape of this API. Do not copy this shape or add capabilities to it; see the style guide §0, \&quot;Transitional RPC-shaped operations\&quot;.  Returns, as a VCML &lt;Model&gt; element, the whole physiology (species, structures and reactions) of the BioModel that contains the reaction, so a client can copy the reaction with its kinetics. Readable when the caller can read a BioModel version that contains it (its owner, members of the group it is shared with, anyone when it is public, administrators); anyone else gets 404 (not-found), as for a reaction that does not exist. Requires a signed-in user with a linked VCell account: anonymous callers get 401 (not-authenticated), a login with no linked account 403 (account-not-linked).

### Example

```java
// Import classes:
import org.vcell.restclient.ApiClient;
import org.vcell.restclient.ApiException;
import org.vcell.restclient.Configuration;
import org.vcell.restclient.auth.*;
import org.vcell.restclient.models.*;
import org.vcell.restclient.api.DictionaryApi;

public class Example {
    public static void main(String[] args) {
        ApiClient defaultClient = Configuration.getDefaultApiClient();
        defaultClient.setBasePath("https://vcell.cam.uchc.edu");
        
        // Configure OAuth2 access token for authorization: openId
        OAuth openId = (OAuth) defaultClient.getAuthentication("openId");
        openId.setAccessToken("YOUR ACCESS TOKEN");

        DictionaryApi apiInstance = new DictionaryApi(defaultClient);
        String reactionId = "91347998"; // String | The reaction.
        try {
            String result = apiInstance.getModelReactionModelVcml(reactionId);
            System.out.println(result);
        } catch (ApiException e) {
            System.err.println("Exception when calling DictionaryApi#getModelReactionModelVcml");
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
| **reactionId** | **String**| The reaction. | |

### Return type

**String**


### Authorization

[openId](../README.md#openId)

### HTTP request headers

- **Content-Type**: Not defined
- **Accept**: application/xml, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
| **200** | The physiology, as VCML. |  -  |
| **400** | Problem validation-failed: the reaction id is not a number (errors[] code invalid-id). |  -  |
| **401** | Problem not-authenticated: no valid sign-in. |  -  |
| **403** | Problem account-not-linked: the login has no linked VCell account; or forbidden: the login is linked to more than one VCell account. |  -  |
| **404** | Problem not-found: no such reaction, or not one the caller can read. |  -  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **500** | Problem internal-error: unexpected server error. |  -  |

## getModelReactionModelVcmlWithHttpInfo

> ApiResponse<String> getModelReactionModelVcml getModelReactionModelVcmlWithHttpInfo(reactionId)

Get a reaction&#39;s model as VCML

**Transitional (RPC-shaped).** Temporary port of RPC B12 &#x60;getReactionStepAsModel&#x60; for the 2027-01-05 RPC-free desktop cutover; not the final shape of this API. Do not copy this shape or add capabilities to it; see the style guide §0, \&quot;Transitional RPC-shaped operations\&quot;.  Returns, as a VCML &lt;Model&gt; element, the whole physiology (species, structures and reactions) of the BioModel that contains the reaction, so a client can copy the reaction with its kinetics. Readable when the caller can read a BioModel version that contains it (its owner, members of the group it is shared with, anyone when it is public, administrators); anyone else gets 404 (not-found), as for a reaction that does not exist. Requires a signed-in user with a linked VCell account: anonymous callers get 401 (not-authenticated), a login with no linked account 403 (account-not-linked).

### Example

```java
// Import classes:
import org.vcell.restclient.ApiClient;
import org.vcell.restclient.ApiException;
import org.vcell.restclient.ApiResponse;
import org.vcell.restclient.Configuration;
import org.vcell.restclient.auth.*;
import org.vcell.restclient.models.*;
import org.vcell.restclient.api.DictionaryApi;

public class Example {
    public static void main(String[] args) {
        ApiClient defaultClient = Configuration.getDefaultApiClient();
        defaultClient.setBasePath("https://vcell.cam.uchc.edu");
        
        // Configure OAuth2 access token for authorization: openId
        OAuth openId = (OAuth) defaultClient.getAuthentication("openId");
        openId.setAccessToken("YOUR ACCESS TOKEN");

        DictionaryApi apiInstance = new DictionaryApi(defaultClient);
        String reactionId = "91347998"; // String | The reaction.
        try {
            ApiResponse<String> response = apiInstance.getModelReactionModelVcmlWithHttpInfo(reactionId);
            System.out.println("Status code: " + response.getStatusCode());
            System.out.println("Response headers: " + response.getHeaders());
            System.out.println("Response body: " + response.getData());
        } catch (ApiException e) {
            System.err.println("Exception when calling DictionaryApi#getModelReactionModelVcml");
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
| **reactionId** | **String**| The reaction. | |

### Return type

ApiResponse<**String**>


### Authorization

[openId](../README.md#openId)

### HTTP request headers

- **Content-Type**: Not defined
- **Accept**: application/xml, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
| **200** | The physiology, as VCML. |  -  |
| **400** | Problem validation-failed: the reaction id is not a number (errors[] code invalid-id). |  -  |
| **401** | Problem not-authenticated: no valid sign-in. |  -  |
| **403** | Problem account-not-linked: the login has no linked VCell account; or forbidden: the login is linked to more than one VCell account. |  -  |
| **404** | Problem not-found: no such reaction, or not one the caller can read. |  -  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **500** | Problem internal-error: unexpected server error. |  -  |


## listDictionaryCompounds

> org.vcell.api.dto.dictionary.DictionaryCompounds listDictionaryCompounds(pattern, field, limit, scope)

Search the dictionary&#39;s compounds

**Transitional (RPC-shaped).** Temporary port of RPC B9 &#x60;getDatabaseSpecies&#x60; (compounds) for the 2027-01-05 RPC-free desktop cutover; not the final shape of this API. Do not copy this shape or add capabilities to it; see the style guide §0, \&quot;Transitional RPC-shaped operations\&quot;.  Searches the reference dictionary&#39;s compounds whose chosen fields match a name pattern. &#39;scope&#39; chooses the entries: &#39;all&#39; (default), &#39;bound&#39; (only entries linked to a species in some saved model; each item then carries its &#39;bindingId&#39;), or &#39;mine&#39; (only entries linked in the caller&#39;s own models). Results come in the order of their entry ids. The search reads at most &#39;limit&#39; names, and an entry has one or more, so when &#39;truncated&#39; is true the last entry may lack some of its names and more may match. Requires a signed-in user with a linked VCell account: anonymous callers get 401 (not-authenticated), a login with no linked account 403 (account-not-linked).

### Example

```java
// Import classes:
import org.vcell.restclient.ApiClient;
import org.vcell.restclient.ApiException;
import org.vcell.restclient.Configuration;
import org.vcell.restclient.auth.*;
import org.vcell.restclient.models.*;
import org.vcell.restclient.api.DictionaryApi;

public class Example {
    public static void main(String[] args) {
        ApiClient defaultClient = Configuration.getDefaultApiClient();
        defaultClient.setBasePath("https://vcell.cam.uchc.edu");
        
        // Configure OAuth2 access token for authorization: openId
        OAuth openId = (OAuth) defaultClient.getAuthentication("openId");
        openId.setAccessToken("YOUR ACCESS TOKEN");

        DictionaryApi apiInstance = new DictionaryApi(defaultClient);
        String pattern = "%atp%"; // String | A name pattern in SQL LIKE syntax, compared without regard to case: '%' matches any run of characters, '_' any one character, and '/' makes the next character literal ('/%' is a percent sign, '//' a slash; any other character after '/' is refused). The desktop turns a typed '*' into '%' and searches for the text anywhere when it has no wildcard.
        List<String> field = Arrays.asList(); // List<String> | The fields to match, repeated (field=name&field=formula); default all. One of: 'name', 'kegg-id', 'cas-id', 'formula'.
        Integer limit = 200; // Integer | At most this many names are read, from 1 to 1000; default 200.
        String scope = "all"; // String | Which entries: 'all' (default), 'bound' or 'mine'.
        try {
            org.vcell.api.dto.dictionary.DictionaryCompounds result = apiInstance.listDictionaryCompounds(pattern, field, limit, scope);
            System.out.println(result);
        } catch (ApiException e) {
            System.err.println("Exception when calling DictionaryApi#listDictionaryCompounds");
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
| **pattern** | **String**| A name pattern in SQL LIKE syntax, compared without regard to case: &#39;%&#39; matches any run of characters, &#39;_&#39; any one character, and &#39;/&#39; makes the next character literal (&#39;/%&#39; is a percent sign, &#39;//&#39; a slash; any other character after &#39;/&#39; is refused). The desktop turns a typed &#39;*&#39; into &#39;%&#39; and searches for the text anywhere when it has no wildcard. | |
| **field** | [**List&lt;String&gt;**](String.md)| The fields to match, repeated (field&#x3D;name&amp;field&#x3D;formula); default all. One of: &#39;name&#39;, &#39;kegg-id&#39;, &#39;cas-id&#39;, &#39;formula&#39;. | [optional] |
| **limit** | **Integer**| At most this many names are read, from 1 to 1000; default 200. | [optional] [default to 200] |
| **scope** | **String**| Which entries: &#39;all&#39; (default), &#39;bound&#39; or &#39;mine&#39;. | [optional] [default to all] [enum: all, bound, mine] |

### Return type

[**org.vcell.api.dto.dictionary.DictionaryCompounds**](org.vcell.api.dto.dictionary.DictionaryCompounds.md)


### Authorization

[openId](../README.md#openId)

### HTTP request headers

- **Content-Type**: Not defined
- **Accept**: application/json, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
| **200** | The compounds found. |  -  |
| **400** | Problem validation-failed, with errors[] naming each invalid parameter: &#39;pattern&#39; (required, too-long, invalid-value: a &#39;/&#39; not before &#39;%&#39;, &#39;_&#39; or &#39;/&#39;), &#39;field&#39; or &#39;scope&#39; (invalid-value), &#39;limit&#39; (invalid-value, out-of-range). |  -  |
| **401** | Problem not-authenticated: no valid sign-in. |  -  |
| **403** | Problem account-not-linked: the login has no linked VCell account; or forbidden: the login is linked to more than one VCell account. |  -  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **500** | Problem internal-error: unexpected server error. |  -  |

## listDictionaryCompoundsWithHttpInfo

> ApiResponse<org.vcell.api.dto.dictionary.DictionaryCompounds> listDictionaryCompounds listDictionaryCompoundsWithHttpInfo(pattern, field, limit, scope)

Search the dictionary&#39;s compounds

**Transitional (RPC-shaped).** Temporary port of RPC B9 &#x60;getDatabaseSpecies&#x60; (compounds) for the 2027-01-05 RPC-free desktop cutover; not the final shape of this API. Do not copy this shape or add capabilities to it; see the style guide §0, \&quot;Transitional RPC-shaped operations\&quot;.  Searches the reference dictionary&#39;s compounds whose chosen fields match a name pattern. &#39;scope&#39; chooses the entries: &#39;all&#39; (default), &#39;bound&#39; (only entries linked to a species in some saved model; each item then carries its &#39;bindingId&#39;), or &#39;mine&#39; (only entries linked in the caller&#39;s own models). Results come in the order of their entry ids. The search reads at most &#39;limit&#39; names, and an entry has one or more, so when &#39;truncated&#39; is true the last entry may lack some of its names and more may match. Requires a signed-in user with a linked VCell account: anonymous callers get 401 (not-authenticated), a login with no linked account 403 (account-not-linked).

### Example

```java
// Import classes:
import org.vcell.restclient.ApiClient;
import org.vcell.restclient.ApiException;
import org.vcell.restclient.ApiResponse;
import org.vcell.restclient.Configuration;
import org.vcell.restclient.auth.*;
import org.vcell.restclient.models.*;
import org.vcell.restclient.api.DictionaryApi;

public class Example {
    public static void main(String[] args) {
        ApiClient defaultClient = Configuration.getDefaultApiClient();
        defaultClient.setBasePath("https://vcell.cam.uchc.edu");
        
        // Configure OAuth2 access token for authorization: openId
        OAuth openId = (OAuth) defaultClient.getAuthentication("openId");
        openId.setAccessToken("YOUR ACCESS TOKEN");

        DictionaryApi apiInstance = new DictionaryApi(defaultClient);
        String pattern = "%atp%"; // String | A name pattern in SQL LIKE syntax, compared without regard to case: '%' matches any run of characters, '_' any one character, and '/' makes the next character literal ('/%' is a percent sign, '//' a slash; any other character after '/' is refused). The desktop turns a typed '*' into '%' and searches for the text anywhere when it has no wildcard.
        List<String> field = Arrays.asList(); // List<String> | The fields to match, repeated (field=name&field=formula); default all. One of: 'name', 'kegg-id', 'cas-id', 'formula'.
        Integer limit = 200; // Integer | At most this many names are read, from 1 to 1000; default 200.
        String scope = "all"; // String | Which entries: 'all' (default), 'bound' or 'mine'.
        try {
            ApiResponse<org.vcell.api.dto.dictionary.DictionaryCompounds> response = apiInstance.listDictionaryCompoundsWithHttpInfo(pattern, field, limit, scope);
            System.out.println("Status code: " + response.getStatusCode());
            System.out.println("Response headers: " + response.getHeaders());
            System.out.println("Response body: " + response.getData());
        } catch (ApiException e) {
            System.err.println("Exception when calling DictionaryApi#listDictionaryCompounds");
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
| **pattern** | **String**| A name pattern in SQL LIKE syntax, compared without regard to case: &#39;%&#39; matches any run of characters, &#39;_&#39; any one character, and &#39;/&#39; makes the next character literal (&#39;/%&#39; is a percent sign, &#39;//&#39; a slash; any other character after &#39;/&#39; is refused). The desktop turns a typed &#39;*&#39; into &#39;%&#39; and searches for the text anywhere when it has no wildcard. | |
| **field** | [**List&lt;String&gt;**](String.md)| The fields to match, repeated (field&#x3D;name&amp;field&#x3D;formula); default all. One of: &#39;name&#39;, &#39;kegg-id&#39;, &#39;cas-id&#39;, &#39;formula&#39;. | [optional] |
| **limit** | **Integer**| At most this many names are read, from 1 to 1000; default 200. | [optional] [default to 200] |
| **scope** | **String**| Which entries: &#39;all&#39; (default), &#39;bound&#39; or &#39;mine&#39;. | [optional] [default to all] [enum: all, bound, mine] |

### Return type

ApiResponse<[**org.vcell.api.dto.dictionary.DictionaryCompounds**](org.vcell.api.dto.dictionary.DictionaryCompounds.md)>


### Authorization

[openId](../README.md#openId)

### HTTP request headers

- **Content-Type**: Not defined
- **Accept**: application/json, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
| **200** | The compounds found. |  -  |
| **400** | Problem validation-failed, with errors[] naming each invalid parameter: &#39;pattern&#39; (required, too-long, invalid-value: a &#39;/&#39; not before &#39;%&#39;, &#39;_&#39; or &#39;/&#39;), &#39;field&#39; or &#39;scope&#39; (invalid-value), &#39;limit&#39; (invalid-value, out-of-range). |  -  |
| **401** | Problem not-authenticated: no valid sign-in. |  -  |
| **403** | Problem account-not-linked: the login has no linked VCell account; or forbidden: the login is linked to more than one VCell account. |  -  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **500** | Problem internal-error: unexpected server error. |  -  |


## listDictionaryEnzymes

> org.vcell.api.dto.dictionary.DictionaryEnzymes listDictionaryEnzymes(pattern, field, limit, scope)

Search the dictionary&#39;s enzymes

**Transitional (RPC-shaped).** Temporary port of RPC B9 &#x60;getDatabaseSpecies&#x60; (enzymes) for the 2027-01-05 RPC-free desktop cutover; not the final shape of this API. Do not copy this shape or add capabilities to it; see the style guide §0, \&quot;Transitional RPC-shaped operations\&quot;.  Searches the reference dictionary&#39;s enzymes whose chosen fields match a name pattern. &#39;scope&#39; chooses the entries: &#39;all&#39; (default), &#39;bound&#39; (only entries linked to a species in some saved model; each item then carries its &#39;bindingId&#39;), or &#39;mine&#39; (only entries linked in the caller&#39;s own models). Results come in the order of their entry ids. The search reads at most &#39;limit&#39; names, and an entry has one or more, so when &#39;truncated&#39; is true the last entry may lack some of its names and more may match. Requires a signed-in user with a linked VCell account: anonymous callers get 401 (not-authenticated), a login with no linked account 403 (account-not-linked).

### Example

```java
// Import classes:
import org.vcell.restclient.ApiClient;
import org.vcell.restclient.ApiException;
import org.vcell.restclient.Configuration;
import org.vcell.restclient.auth.*;
import org.vcell.restclient.models.*;
import org.vcell.restclient.api.DictionaryApi;

public class Example {
    public static void main(String[] args) {
        ApiClient defaultClient = Configuration.getDefaultApiClient();
        defaultClient.setBasePath("https://vcell.cam.uchc.edu");
        
        // Configure OAuth2 access token for authorization: openId
        OAuth openId = (OAuth) defaultClient.getAuthentication("openId");
        openId.setAccessToken("YOUR ACCESS TOKEN");

        DictionaryApi apiInstance = new DictionaryApi(defaultClient);
        String pattern = "%kinase%"; // String | A name pattern in SQL LIKE syntax, compared without regard to case: '%' matches any run of characters, '_' any one character, and '/' makes the next character literal ('/%' is a percent sign, '//' a slash; any other character after '/' is refused). The desktop turns a typed '*' into '%' and searches for the text anywhere when it has no wildcard.
        List<String> field = Arrays.asList(); // List<String> | The fields to match, repeated (field=name&field=formula); default all. One of: 'name', 'ec-number', 'systematic-name', 'reaction', 'cas-id'.
        Integer limit = 200; // Integer | At most this many names are read, from 1 to 1000; default 200.
        String scope = "all"; // String | Which entries: 'all' (default), 'bound' or 'mine'.
        try {
            org.vcell.api.dto.dictionary.DictionaryEnzymes result = apiInstance.listDictionaryEnzymes(pattern, field, limit, scope);
            System.out.println(result);
        } catch (ApiException e) {
            System.err.println("Exception when calling DictionaryApi#listDictionaryEnzymes");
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
| **pattern** | **String**| A name pattern in SQL LIKE syntax, compared without regard to case: &#39;%&#39; matches any run of characters, &#39;_&#39; any one character, and &#39;/&#39; makes the next character literal (&#39;/%&#39; is a percent sign, &#39;//&#39; a slash; any other character after &#39;/&#39; is refused). The desktop turns a typed &#39;*&#39; into &#39;%&#39; and searches for the text anywhere when it has no wildcard. | |
| **field** | [**List&lt;String&gt;**](String.md)| The fields to match, repeated (field&#x3D;name&amp;field&#x3D;formula); default all. One of: &#39;name&#39;, &#39;ec-number&#39;, &#39;systematic-name&#39;, &#39;reaction&#39;, &#39;cas-id&#39;. | [optional] |
| **limit** | **Integer**| At most this many names are read, from 1 to 1000; default 200. | [optional] [default to 200] |
| **scope** | **String**| Which entries: &#39;all&#39; (default), &#39;bound&#39; or &#39;mine&#39;. | [optional] [default to all] [enum: all, bound, mine] |

### Return type

[**org.vcell.api.dto.dictionary.DictionaryEnzymes**](org.vcell.api.dto.dictionary.DictionaryEnzymes.md)


### Authorization

[openId](../README.md#openId)

### HTTP request headers

- **Content-Type**: Not defined
- **Accept**: application/json, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
| **200** | The enzymes found. |  -  |
| **400** | Problem validation-failed, with errors[] naming each invalid parameter: &#39;pattern&#39; (required, too-long, invalid-value: a &#39;/&#39; not before &#39;%&#39;, &#39;_&#39; or &#39;/&#39;), &#39;field&#39; or &#39;scope&#39; (invalid-value), &#39;limit&#39; (invalid-value, out-of-range). |  -  |
| **401** | Problem not-authenticated: no valid sign-in. |  -  |
| **403** | Problem account-not-linked: the login has no linked VCell account; or forbidden: the login is linked to more than one VCell account. |  -  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **500** | Problem internal-error: unexpected server error. |  -  |

## listDictionaryEnzymesWithHttpInfo

> ApiResponse<org.vcell.api.dto.dictionary.DictionaryEnzymes> listDictionaryEnzymes listDictionaryEnzymesWithHttpInfo(pattern, field, limit, scope)

Search the dictionary&#39;s enzymes

**Transitional (RPC-shaped).** Temporary port of RPC B9 &#x60;getDatabaseSpecies&#x60; (enzymes) for the 2027-01-05 RPC-free desktop cutover; not the final shape of this API. Do not copy this shape or add capabilities to it; see the style guide §0, \&quot;Transitional RPC-shaped operations\&quot;.  Searches the reference dictionary&#39;s enzymes whose chosen fields match a name pattern. &#39;scope&#39; chooses the entries: &#39;all&#39; (default), &#39;bound&#39; (only entries linked to a species in some saved model; each item then carries its &#39;bindingId&#39;), or &#39;mine&#39; (only entries linked in the caller&#39;s own models). Results come in the order of their entry ids. The search reads at most &#39;limit&#39; names, and an entry has one or more, so when &#39;truncated&#39; is true the last entry may lack some of its names and more may match. Requires a signed-in user with a linked VCell account: anonymous callers get 401 (not-authenticated), a login with no linked account 403 (account-not-linked).

### Example

```java
// Import classes:
import org.vcell.restclient.ApiClient;
import org.vcell.restclient.ApiException;
import org.vcell.restclient.ApiResponse;
import org.vcell.restclient.Configuration;
import org.vcell.restclient.auth.*;
import org.vcell.restclient.models.*;
import org.vcell.restclient.api.DictionaryApi;

public class Example {
    public static void main(String[] args) {
        ApiClient defaultClient = Configuration.getDefaultApiClient();
        defaultClient.setBasePath("https://vcell.cam.uchc.edu");
        
        // Configure OAuth2 access token for authorization: openId
        OAuth openId = (OAuth) defaultClient.getAuthentication("openId");
        openId.setAccessToken("YOUR ACCESS TOKEN");

        DictionaryApi apiInstance = new DictionaryApi(defaultClient);
        String pattern = "%kinase%"; // String | A name pattern in SQL LIKE syntax, compared without regard to case: '%' matches any run of characters, '_' any one character, and '/' makes the next character literal ('/%' is a percent sign, '//' a slash; any other character after '/' is refused). The desktop turns a typed '*' into '%' and searches for the text anywhere when it has no wildcard.
        List<String> field = Arrays.asList(); // List<String> | The fields to match, repeated (field=name&field=formula); default all. One of: 'name', 'ec-number', 'systematic-name', 'reaction', 'cas-id'.
        Integer limit = 200; // Integer | At most this many names are read, from 1 to 1000; default 200.
        String scope = "all"; // String | Which entries: 'all' (default), 'bound' or 'mine'.
        try {
            ApiResponse<org.vcell.api.dto.dictionary.DictionaryEnzymes> response = apiInstance.listDictionaryEnzymesWithHttpInfo(pattern, field, limit, scope);
            System.out.println("Status code: " + response.getStatusCode());
            System.out.println("Response headers: " + response.getHeaders());
            System.out.println("Response body: " + response.getData());
        } catch (ApiException e) {
            System.err.println("Exception when calling DictionaryApi#listDictionaryEnzymes");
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
| **pattern** | **String**| A name pattern in SQL LIKE syntax, compared without regard to case: &#39;%&#39; matches any run of characters, &#39;_&#39; any one character, and &#39;/&#39; makes the next character literal (&#39;/%&#39; is a percent sign, &#39;//&#39; a slash; any other character after &#39;/&#39; is refused). The desktop turns a typed &#39;*&#39; into &#39;%&#39; and searches for the text anywhere when it has no wildcard. | |
| **field** | [**List&lt;String&gt;**](String.md)| The fields to match, repeated (field&#x3D;name&amp;field&#x3D;formula); default all. One of: &#39;name&#39;, &#39;ec-number&#39;, &#39;systematic-name&#39;, &#39;reaction&#39;, &#39;cas-id&#39;. | [optional] |
| **limit** | **Integer**| At most this many names are read, from 1 to 1000; default 200. | [optional] [default to 200] |
| **scope** | **String**| Which entries: &#39;all&#39; (default), &#39;bound&#39; or &#39;mine&#39;. | [optional] [default to all] [enum: all, bound, mine] |

### Return type

ApiResponse<[**org.vcell.api.dto.dictionary.DictionaryEnzymes**](org.vcell.api.dto.dictionary.DictionaryEnzymes.md)>


### Authorization

[openId](../README.md#openId)

### HTTP request headers

- **Content-Type**: Not defined
- **Accept**: application/json, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
| **200** | The enzymes found. |  -  |
| **400** | Problem validation-failed, with errors[] naming each invalid parameter: &#39;pattern&#39; (required, too-long, invalid-value: a &#39;/&#39; not before &#39;%&#39;, &#39;_&#39; or &#39;/&#39;), &#39;field&#39; or &#39;scope&#39; (invalid-value), &#39;limit&#39; (invalid-value, out-of-range). |  -  |
| **401** | Problem not-authenticated: no valid sign-in. |  -  |
| **403** | Problem account-not-linked: the login has no linked VCell account; or forbidden: the login is linked to more than one VCell account. |  -  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **500** | Problem internal-error: unexpected server error. |  -  |


## listDictionaryProteins

> org.vcell.api.dto.dictionary.DictionaryProteins listDictionaryProteins(pattern, field, limit, scope)

Search the dictionary&#39;s proteins

**Transitional (RPC-shaped).** Temporary port of RPC B9 &#x60;getDatabaseSpecies&#x60; (proteins) for the 2027-01-05 RPC-free desktop cutover; not the final shape of this API. Do not copy this shape or add capabilities to it; see the style guide §0, \&quot;Transitional RPC-shaped operations\&quot;.  Searches the reference dictionary&#39;s proteins whose chosen fields match a name pattern. &#39;scope&#39; chooses the entries: &#39;all&#39; (default), &#39;bound&#39; (only entries linked to a species in some saved model; each item then carries its &#39;bindingId&#39;), or &#39;mine&#39; (only entries linked in the caller&#39;s own models). Results come in the order of their entry ids. The search reads at most &#39;limit&#39; names, and an entry has one or more, so when &#39;truncated&#39; is true the last entry may lack some of its names and more may match. Requires a signed-in user with a linked VCell account: anonymous callers get 401 (not-authenticated), a login with no linked account 403 (account-not-linked).

### Example

```java
// Import classes:
import org.vcell.restclient.ApiClient;
import org.vcell.restclient.ApiException;
import org.vcell.restclient.Configuration;
import org.vcell.restclient.auth.*;
import org.vcell.restclient.models.*;
import org.vcell.restclient.api.DictionaryApi;

public class Example {
    public static void main(String[] args) {
        ApiClient defaultClient = Configuration.getDefaultApiClient();
        defaultClient.setBasePath("https://vcell.cam.uchc.edu");
        
        // Configure OAuth2 access token for authorization: openId
        OAuth openId = (OAuth) defaultClient.getAuthentication("openId");
        openId.setAccessToken("YOUR ACCESS TOKEN");

        DictionaryApi apiInstance = new DictionaryApi(defaultClient);
        String pattern = "%actin%"; // String | A name pattern in SQL LIKE syntax, compared without regard to case: '%' matches any run of characters, '_' any one character, and '/' makes the next character literal ('/%' is a percent sign, '//' a slash; any other character after '/' is refused). The desktop turns a typed '*' into '%' and searches for the text anywhere when it has no wildcard.
        List<String> field = Arrays.asList(); // List<String> | The fields to match, repeated (field=name&field=formula); default all. One of: 'name', 'organism', 'accession', 'swiss-prot-id', 'keyword', 'description'.
        Integer limit = 200; // Integer | At most this many names are read, from 1 to 1000; default 200.
        String scope = "all"; // String | Which entries: 'all' (default), 'bound' or 'mine'.
        try {
            org.vcell.api.dto.dictionary.DictionaryProteins result = apiInstance.listDictionaryProteins(pattern, field, limit, scope);
            System.out.println(result);
        } catch (ApiException e) {
            System.err.println("Exception when calling DictionaryApi#listDictionaryProteins");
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
| **pattern** | **String**| A name pattern in SQL LIKE syntax, compared without regard to case: &#39;%&#39; matches any run of characters, &#39;_&#39; any one character, and &#39;/&#39; makes the next character literal (&#39;/%&#39; is a percent sign, &#39;//&#39; a slash; any other character after &#39;/&#39; is refused). The desktop turns a typed &#39;*&#39; into &#39;%&#39; and searches for the text anywhere when it has no wildcard. | |
| **field** | [**List&lt;String&gt;**](String.md)| The fields to match, repeated (field&#x3D;name&amp;field&#x3D;formula); default all. One of: &#39;name&#39;, &#39;organism&#39;, &#39;accession&#39;, &#39;swiss-prot-id&#39;, &#39;keyword&#39;, &#39;description&#39;. | [optional] |
| **limit** | **Integer**| At most this many names are read, from 1 to 1000; default 200. | [optional] [default to 200] |
| **scope** | **String**| Which entries: &#39;all&#39; (default), &#39;bound&#39; or &#39;mine&#39;. | [optional] [default to all] [enum: all, bound, mine] |

### Return type

[**org.vcell.api.dto.dictionary.DictionaryProteins**](org.vcell.api.dto.dictionary.DictionaryProteins.md)


### Authorization

[openId](../README.md#openId)

### HTTP request headers

- **Content-Type**: Not defined
- **Accept**: application/json, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
| **200** | The proteins found. |  -  |
| **400** | Problem validation-failed, with errors[] naming each invalid parameter: &#39;pattern&#39; (required, too-long, invalid-value: a &#39;/&#39; not before &#39;%&#39;, &#39;_&#39; or &#39;/&#39;), &#39;field&#39; or &#39;scope&#39; (invalid-value), &#39;limit&#39; (invalid-value, out-of-range). |  -  |
| **401** | Problem not-authenticated: no valid sign-in. |  -  |
| **403** | Problem account-not-linked: the login has no linked VCell account; or forbidden: the login is linked to more than one VCell account. |  -  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **500** | Problem internal-error: unexpected server error. |  -  |

## listDictionaryProteinsWithHttpInfo

> ApiResponse<org.vcell.api.dto.dictionary.DictionaryProteins> listDictionaryProteins listDictionaryProteinsWithHttpInfo(pattern, field, limit, scope)

Search the dictionary&#39;s proteins

**Transitional (RPC-shaped).** Temporary port of RPC B9 &#x60;getDatabaseSpecies&#x60; (proteins) for the 2027-01-05 RPC-free desktop cutover; not the final shape of this API. Do not copy this shape or add capabilities to it; see the style guide §0, \&quot;Transitional RPC-shaped operations\&quot;.  Searches the reference dictionary&#39;s proteins whose chosen fields match a name pattern. &#39;scope&#39; chooses the entries: &#39;all&#39; (default), &#39;bound&#39; (only entries linked to a species in some saved model; each item then carries its &#39;bindingId&#39;), or &#39;mine&#39; (only entries linked in the caller&#39;s own models). Results come in the order of their entry ids. The search reads at most &#39;limit&#39; names, and an entry has one or more, so when &#39;truncated&#39; is true the last entry may lack some of its names and more may match. Requires a signed-in user with a linked VCell account: anonymous callers get 401 (not-authenticated), a login with no linked account 403 (account-not-linked).

### Example

```java
// Import classes:
import org.vcell.restclient.ApiClient;
import org.vcell.restclient.ApiException;
import org.vcell.restclient.ApiResponse;
import org.vcell.restclient.Configuration;
import org.vcell.restclient.auth.*;
import org.vcell.restclient.models.*;
import org.vcell.restclient.api.DictionaryApi;

public class Example {
    public static void main(String[] args) {
        ApiClient defaultClient = Configuration.getDefaultApiClient();
        defaultClient.setBasePath("https://vcell.cam.uchc.edu");
        
        // Configure OAuth2 access token for authorization: openId
        OAuth openId = (OAuth) defaultClient.getAuthentication("openId");
        openId.setAccessToken("YOUR ACCESS TOKEN");

        DictionaryApi apiInstance = new DictionaryApi(defaultClient);
        String pattern = "%actin%"; // String | A name pattern in SQL LIKE syntax, compared without regard to case: '%' matches any run of characters, '_' any one character, and '/' makes the next character literal ('/%' is a percent sign, '//' a slash; any other character after '/' is refused). The desktop turns a typed '*' into '%' and searches for the text anywhere when it has no wildcard.
        List<String> field = Arrays.asList(); // List<String> | The fields to match, repeated (field=name&field=formula); default all. One of: 'name', 'organism', 'accession', 'swiss-prot-id', 'keyword', 'description'.
        Integer limit = 200; // Integer | At most this many names are read, from 1 to 1000; default 200.
        String scope = "all"; // String | Which entries: 'all' (default), 'bound' or 'mine'.
        try {
            ApiResponse<org.vcell.api.dto.dictionary.DictionaryProteins> response = apiInstance.listDictionaryProteinsWithHttpInfo(pattern, field, limit, scope);
            System.out.println("Status code: " + response.getStatusCode());
            System.out.println("Response headers: " + response.getHeaders());
            System.out.println("Response body: " + response.getData());
        } catch (ApiException e) {
            System.err.println("Exception when calling DictionaryApi#listDictionaryProteins");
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
| **pattern** | **String**| A name pattern in SQL LIKE syntax, compared without regard to case: &#39;%&#39; matches any run of characters, &#39;_&#39; any one character, and &#39;/&#39; makes the next character literal (&#39;/%&#39; is a percent sign, &#39;//&#39; a slash; any other character after &#39;/&#39; is refused). The desktop turns a typed &#39;*&#39; into &#39;%&#39; and searches for the text anywhere when it has no wildcard. | |
| **field** | [**List&lt;String&gt;**](String.md)| The fields to match, repeated (field&#x3D;name&amp;field&#x3D;formula); default all. One of: &#39;name&#39;, &#39;organism&#39;, &#39;accession&#39;, &#39;swiss-prot-id&#39;, &#39;keyword&#39;, &#39;description&#39;. | [optional] |
| **limit** | **Integer**| At most this many names are read, from 1 to 1000; default 200. | [optional] [default to 200] |
| **scope** | **String**| Which entries: &#39;all&#39; (default), &#39;bound&#39; or &#39;mine&#39;. | [optional] [default to all] [enum: all, bound, mine] |

### Return type

ApiResponse<[**org.vcell.api.dto.dictionary.DictionaryProteins**](org.vcell.api.dto.dictionary.DictionaryProteins.md)>


### Authorization

[openId](../README.md#openId)

### HTTP request headers

- **Content-Type**: Not defined
- **Accept**: application/json, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
| **200** | The proteins found. |  -  |
| **400** | Problem validation-failed, with errors[] naming each invalid parameter: &#39;pattern&#39; (required, too-long, invalid-value: a &#39;/&#39; not before &#39;%&#39;, &#39;_&#39; or &#39;/&#39;), &#39;field&#39; or &#39;scope&#39; (invalid-value), &#39;limit&#39; (invalid-value, out-of-range). |  -  |
| **401** | Problem not-authenticated: no valid sign-in. |  -  |
| **403** | Problem account-not-linked: the login has no linked VCell account; or forbidden: the login is linked to more than one VCell account. |  -  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **500** | Problem internal-error: unexpected server error. |  -  |


## listModelReactions

> org.vcell.api.dto.dictionary.ModelReactions listModelReactions(catalystDictionaryId, catalystName, limit, participantDictionaryId, participantName, productDictionaryId, productName, reactantDictionaryId, reactantName)

Search reactions in saved models

**Transitional (RPC-shaped).** Temporary port of RPC B18 &#x60;getUserReactionDescriptions&#x60; for the 2027-01-05 RPC-free desktop cutover; not the final shape of this API. Do not copy this shape or add capabilities to it; see the style guide §0, \&quot;Transitional RPC-shaped operations\&quot;.  Searches the reactions saved in BioModel versions the caller can read (their own, shared with them, or public): one item per reaction and version, by reaction id. A search names species either for any participant (&#39;participantName&#39;, &#39;participantDictionaryId&#39;) or by role (reactant or flux, catalyst, product), not both; within a role a name and an entry match either, and roles must all match. A search that names nothing returns every readable reaction, up to &#39;limit&#39;. Administrators search as users do. Requires a signed-in user with a linked VCell account: anonymous callers get 401 (not-authenticated), a login with no linked account 403 (account-not-linked).

### Example

```java
// Import classes:
import org.vcell.restclient.ApiClient;
import org.vcell.restclient.ApiException;
import org.vcell.restclient.Configuration;
import org.vcell.restclient.auth.*;
import org.vcell.restclient.models.*;
import org.vcell.restclient.api.DictionaryApi;

public class Example {
    public static void main(String[] args) {
        ApiClient defaultClient = Configuration.getDefaultApiClient();
        defaultClient.setBasePath("https://vcell.cam.uchc.edu");
        
        // Configure OAuth2 access token for authorization: openId
        OAuth openId = (OAuth) defaultClient.getAuthentication("openId");
        openId.setAccessToken("YOUR ACCESS TOKEN");

        DictionaryApi apiInstance = new DictionaryApi(defaultClient);
        String catalystDictionaryId = "1004"; // String | A catalyst's dictionary entry: a compound, enzyme or protein id, matched against the species bound to it.
        String catalystName = "catalystName_example"; // String | A catalyst's name pattern. A name pattern in SQL LIKE syntax, compared without regard to case: '%' matches any run of characters and '_' any one character. There is no escape character: every other character, '/' included, is literal.
        Integer limit = 1000; // Integer | At most this many reactions, from 1 to 5000; default 1000.
        String participantDictionaryId = "1004"; // String | Any participant's dictionary entry: a compound, enzyme or protein id, matched against the species bound to it.
        String participantName = "participantName_example"; // String | Any participant's name pattern. A name pattern in SQL LIKE syntax, compared without regard to case: '%' matches any run of characters and '_' any one character. There is no escape character: every other character, '/' included, is literal.
        String productDictionaryId = "1004"; // String | A product's dictionary entry: a compound, enzyme or protein id, matched against the species bound to it.
        String productName = "productName_example"; // String | A product's name pattern. A name pattern in SQL LIKE syntax, compared without regard to case: '%' matches any run of characters and '_' any one character. There is no escape character: every other character, '/' included, is literal.
        String reactantDictionaryId = "1004"; // String | A reactant's (or a flux's) dictionary entry: a compound, enzyme or protein id, matched against the species bound to it.
        String reactantName = "reactantName_example"; // String | A reactant's (or a flux's) name pattern. A name pattern in SQL LIKE syntax, compared without regard to case: '%' matches any run of characters and '_' any one character. There is no escape character: every other character, '/' included, is literal.
        try {
            org.vcell.api.dto.dictionary.ModelReactions result = apiInstance.listModelReactions(catalystDictionaryId, catalystName, limit, participantDictionaryId, participantName, productDictionaryId, productName, reactantDictionaryId, reactantName);
            System.out.println(result);
        } catch (ApiException e) {
            System.err.println("Exception when calling DictionaryApi#listModelReactions");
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
| **catalystDictionaryId** | **String**| A catalyst&#39;s dictionary entry: a compound, enzyme or protein id, matched against the species bound to it. | [optional] |
| **catalystName** | **String**| A catalyst&#39;s name pattern. A name pattern in SQL LIKE syntax, compared without regard to case: &#39;%&#39; matches any run of characters and &#39;_&#39; any one character. There is no escape character: every other character, &#39;/&#39; included, is literal. | [optional] |
| **limit** | **Integer**| At most this many reactions, from 1 to 5000; default 1000. | [optional] [default to 1000] |
| **participantDictionaryId** | **String**| Any participant&#39;s dictionary entry: a compound, enzyme or protein id, matched against the species bound to it. | [optional] |
| **participantName** | **String**| Any participant&#39;s name pattern. A name pattern in SQL LIKE syntax, compared without regard to case: &#39;%&#39; matches any run of characters and &#39;_&#39; any one character. There is no escape character: every other character, &#39;/&#39; included, is literal. | [optional] |
| **productDictionaryId** | **String**| A product&#39;s dictionary entry: a compound, enzyme or protein id, matched against the species bound to it. | [optional] |
| **productName** | **String**| A product&#39;s name pattern. A name pattern in SQL LIKE syntax, compared without regard to case: &#39;%&#39; matches any run of characters and &#39;_&#39; any one character. There is no escape character: every other character, &#39;/&#39; included, is literal. | [optional] |
| **reactantDictionaryId** | **String**| A reactant&#39;s (or a flux&#39;s) dictionary entry: a compound, enzyme or protein id, matched against the species bound to it. | [optional] |
| **reactantName** | **String**| A reactant&#39;s (or a flux&#39;s) name pattern. A name pattern in SQL LIKE syntax, compared without regard to case: &#39;%&#39; matches any run of characters and &#39;_&#39; any one character. There is no escape character: every other character, &#39;/&#39; included, is literal. | [optional] |

### Return type

[**org.vcell.api.dto.dictionary.ModelReactions**](org.vcell.api.dto.dictionary.ModelReactions.md)


### Authorization

[openId](../README.md#openId)

### HTTP request headers

- **Content-Type**: Not defined
- **Accept**: application/json, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
| **200** | The reactions found. |  -  |
| **400** | Problem validation-failed, with errors[] naming each invalid parameter: a name (too-long), a dictionary id (invalid-id), &#39;participantName&#39; or &#39;participantDictionaryId&#39; (invalid-value: given with a role), &#39;limit&#39; (invalid-value, out-of-range). |  -  |
| **401** | Problem not-authenticated: no valid sign-in. |  -  |
| **403** | Problem account-not-linked: the login has no linked VCell account; or forbidden: the login is linked to more than one VCell account. |  -  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **500** | Problem internal-error: unexpected server error. |  -  |

## listModelReactionsWithHttpInfo

> ApiResponse<org.vcell.api.dto.dictionary.ModelReactions> listModelReactions listModelReactionsWithHttpInfo(catalystDictionaryId, catalystName, limit, participantDictionaryId, participantName, productDictionaryId, productName, reactantDictionaryId, reactantName)

Search reactions in saved models

**Transitional (RPC-shaped).** Temporary port of RPC B18 &#x60;getUserReactionDescriptions&#x60; for the 2027-01-05 RPC-free desktop cutover; not the final shape of this API. Do not copy this shape or add capabilities to it; see the style guide §0, \&quot;Transitional RPC-shaped operations\&quot;.  Searches the reactions saved in BioModel versions the caller can read (their own, shared with them, or public): one item per reaction and version, by reaction id. A search names species either for any participant (&#39;participantName&#39;, &#39;participantDictionaryId&#39;) or by role (reactant or flux, catalyst, product), not both; within a role a name and an entry match either, and roles must all match. A search that names nothing returns every readable reaction, up to &#39;limit&#39;. Administrators search as users do. Requires a signed-in user with a linked VCell account: anonymous callers get 401 (not-authenticated), a login with no linked account 403 (account-not-linked).

### Example

```java
// Import classes:
import org.vcell.restclient.ApiClient;
import org.vcell.restclient.ApiException;
import org.vcell.restclient.ApiResponse;
import org.vcell.restclient.Configuration;
import org.vcell.restclient.auth.*;
import org.vcell.restclient.models.*;
import org.vcell.restclient.api.DictionaryApi;

public class Example {
    public static void main(String[] args) {
        ApiClient defaultClient = Configuration.getDefaultApiClient();
        defaultClient.setBasePath("https://vcell.cam.uchc.edu");
        
        // Configure OAuth2 access token for authorization: openId
        OAuth openId = (OAuth) defaultClient.getAuthentication("openId");
        openId.setAccessToken("YOUR ACCESS TOKEN");

        DictionaryApi apiInstance = new DictionaryApi(defaultClient);
        String catalystDictionaryId = "1004"; // String | A catalyst's dictionary entry: a compound, enzyme or protein id, matched against the species bound to it.
        String catalystName = "catalystName_example"; // String | A catalyst's name pattern. A name pattern in SQL LIKE syntax, compared without regard to case: '%' matches any run of characters and '_' any one character. There is no escape character: every other character, '/' included, is literal.
        Integer limit = 1000; // Integer | At most this many reactions, from 1 to 5000; default 1000.
        String participantDictionaryId = "1004"; // String | Any participant's dictionary entry: a compound, enzyme or protein id, matched against the species bound to it.
        String participantName = "participantName_example"; // String | Any participant's name pattern. A name pattern in SQL LIKE syntax, compared without regard to case: '%' matches any run of characters and '_' any one character. There is no escape character: every other character, '/' included, is literal.
        String productDictionaryId = "1004"; // String | A product's dictionary entry: a compound, enzyme or protein id, matched against the species bound to it.
        String productName = "productName_example"; // String | A product's name pattern. A name pattern in SQL LIKE syntax, compared without regard to case: '%' matches any run of characters and '_' any one character. There is no escape character: every other character, '/' included, is literal.
        String reactantDictionaryId = "1004"; // String | A reactant's (or a flux's) dictionary entry: a compound, enzyme or protein id, matched against the species bound to it.
        String reactantName = "reactantName_example"; // String | A reactant's (or a flux's) name pattern. A name pattern in SQL LIKE syntax, compared without regard to case: '%' matches any run of characters and '_' any one character. There is no escape character: every other character, '/' included, is literal.
        try {
            ApiResponse<org.vcell.api.dto.dictionary.ModelReactions> response = apiInstance.listModelReactionsWithHttpInfo(catalystDictionaryId, catalystName, limit, participantDictionaryId, participantName, productDictionaryId, productName, reactantDictionaryId, reactantName);
            System.out.println("Status code: " + response.getStatusCode());
            System.out.println("Response headers: " + response.getHeaders());
            System.out.println("Response body: " + response.getData());
        } catch (ApiException e) {
            System.err.println("Exception when calling DictionaryApi#listModelReactions");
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
| **catalystDictionaryId** | **String**| A catalyst&#39;s dictionary entry: a compound, enzyme or protein id, matched against the species bound to it. | [optional] |
| **catalystName** | **String**| A catalyst&#39;s name pattern. A name pattern in SQL LIKE syntax, compared without regard to case: &#39;%&#39; matches any run of characters and &#39;_&#39; any one character. There is no escape character: every other character, &#39;/&#39; included, is literal. | [optional] |
| **limit** | **Integer**| At most this many reactions, from 1 to 5000; default 1000. | [optional] [default to 1000] |
| **participantDictionaryId** | **String**| Any participant&#39;s dictionary entry: a compound, enzyme or protein id, matched against the species bound to it. | [optional] |
| **participantName** | **String**| Any participant&#39;s name pattern. A name pattern in SQL LIKE syntax, compared without regard to case: &#39;%&#39; matches any run of characters and &#39;_&#39; any one character. There is no escape character: every other character, &#39;/&#39; included, is literal. | [optional] |
| **productDictionaryId** | **String**| A product&#39;s dictionary entry: a compound, enzyme or protein id, matched against the species bound to it. | [optional] |
| **productName** | **String**| A product&#39;s name pattern. A name pattern in SQL LIKE syntax, compared without regard to case: &#39;%&#39; matches any run of characters and &#39;_&#39; any one character. There is no escape character: every other character, &#39;/&#39; included, is literal. | [optional] |
| **reactantDictionaryId** | **String**| A reactant&#39;s (or a flux&#39;s) dictionary entry: a compound, enzyme or protein id, matched against the species bound to it. | [optional] |
| **reactantName** | **String**| A reactant&#39;s (or a flux&#39;s) name pattern. A name pattern in SQL LIKE syntax, compared without regard to case: &#39;%&#39; matches any run of characters and &#39;_&#39; any one character. There is no escape character: every other character, &#39;/&#39; included, is literal. | [optional] |

### Return type

ApiResponse<[**org.vcell.api.dto.dictionary.ModelReactions**](org.vcell.api.dto.dictionary.ModelReactions.md)>


### Authorization

[openId](../README.md#openId)

### HTTP request headers

- **Content-Type**: Not defined
- **Accept**: application/json, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
| **200** | The reactions found. |  -  |
| **400** | Problem validation-failed, with errors[] naming each invalid parameter: a name (too-long), a dictionary id (invalid-id), &#39;participantName&#39; or &#39;participantDictionaryId&#39; (invalid-value: given with a role), &#39;limit&#39; (invalid-value, out-of-range). |  -  |
| **401** | Problem not-authenticated: no valid sign-in. |  -  |
| **403** | Problem account-not-linked: the login has no linked VCell account; or forbidden: the login is linked to more than one VCell account. |  -  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **500** | Problem internal-error: unexpected server error. |  -  |


## listReactionSources

> org.vcell.api.dto.dictionary.ReactionSources listReactionSources(reactionId)

List BioModels containing reactions

**Transitional (RPC-shaped).** Temporary port of RPC B13 &#x60;getReactionStepInfos&#x60; for the 2027-01-05 RPC-free desktop cutover; not the final shape of this API. Do not copy this shape or add capabilities to it; see the style guide §0, \&quot;Transitional RPC-shaped operations\&quot;.  For each given reaction, the BioModel versions the caller can read that contain it: the reaction&#39;s name and structure type, and the version&#39;s name, owner and save day. A reaction no readable version contains, or that does not exist, is left out. Requires a signed-in user with a linked VCell account: anonymous callers get 401 (not-authenticated), a login with no linked account 403 (account-not-linked).

### Example

```java
// Import classes:
import org.vcell.restclient.ApiClient;
import org.vcell.restclient.ApiException;
import org.vcell.restclient.Configuration;
import org.vcell.restclient.auth.*;
import org.vcell.restclient.models.*;
import org.vcell.restclient.api.DictionaryApi;

public class Example {
    public static void main(String[] args) {
        ApiClient defaultClient = Configuration.getDefaultApiClient();
        defaultClient.setBasePath("https://vcell.cam.uchc.edu");
        
        // Configure OAuth2 access token for authorization: openId
        OAuth openId = (OAuth) defaultClient.getAuthentication("openId");
        openId.setAccessToken("YOUR ACCESS TOKEN");

        DictionaryApi apiInstance = new DictionaryApi(defaultClient);
        List<String> reactionId = Arrays.asList(); // List<String> | A reaction id, repeated, 1 to 200.
        try {
            org.vcell.api.dto.dictionary.ReactionSources result = apiInstance.listReactionSources(reactionId);
            System.out.println(result);
        } catch (ApiException e) {
            System.err.println("Exception when calling DictionaryApi#listReactionSources");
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
| **reactionId** | [**List&lt;String&gt;**](String.md)| A reaction id, repeated, 1 to 200. | |

### Return type

[**org.vcell.api.dto.dictionary.ReactionSources**](org.vcell.api.dto.dictionary.ReactionSources.md)


### Authorization

[openId](../README.md#openId)

### HTTP request headers

- **Content-Type**: Not defined
- **Accept**: application/json, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
| **200** | The versions that contain the reactions. |  -  |
| **400** | Problem validation-failed, with errors[] naming &#39;reactionId&#39; (required, too-many, invalid-id). |  -  |
| **401** | Problem not-authenticated: no valid sign-in. |  -  |
| **403** | Problem account-not-linked: the login has no linked VCell account; or forbidden: the login is linked to more than one VCell account. |  -  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **500** | Problem internal-error: unexpected server error. |  -  |

## listReactionSourcesWithHttpInfo

> ApiResponse<org.vcell.api.dto.dictionary.ReactionSources> listReactionSources listReactionSourcesWithHttpInfo(reactionId)

List BioModels containing reactions

**Transitional (RPC-shaped).** Temporary port of RPC B13 &#x60;getReactionStepInfos&#x60; for the 2027-01-05 RPC-free desktop cutover; not the final shape of this API. Do not copy this shape or add capabilities to it; see the style guide §0, \&quot;Transitional RPC-shaped operations\&quot;.  For each given reaction, the BioModel versions the caller can read that contain it: the reaction&#39;s name and structure type, and the version&#39;s name, owner and save day. A reaction no readable version contains, or that does not exist, is left out. Requires a signed-in user with a linked VCell account: anonymous callers get 401 (not-authenticated), a login with no linked account 403 (account-not-linked).

### Example

```java
// Import classes:
import org.vcell.restclient.ApiClient;
import org.vcell.restclient.ApiException;
import org.vcell.restclient.ApiResponse;
import org.vcell.restclient.Configuration;
import org.vcell.restclient.auth.*;
import org.vcell.restclient.models.*;
import org.vcell.restclient.api.DictionaryApi;

public class Example {
    public static void main(String[] args) {
        ApiClient defaultClient = Configuration.getDefaultApiClient();
        defaultClient.setBasePath("https://vcell.cam.uchc.edu");
        
        // Configure OAuth2 access token for authorization: openId
        OAuth openId = (OAuth) defaultClient.getAuthentication("openId");
        openId.setAccessToken("YOUR ACCESS TOKEN");

        DictionaryApi apiInstance = new DictionaryApi(defaultClient);
        List<String> reactionId = Arrays.asList(); // List<String> | A reaction id, repeated, 1 to 200.
        try {
            ApiResponse<org.vcell.api.dto.dictionary.ReactionSources> response = apiInstance.listReactionSourcesWithHttpInfo(reactionId);
            System.out.println("Status code: " + response.getStatusCode());
            System.out.println("Response headers: " + response.getHeaders());
            System.out.println("Response body: " + response.getData());
        } catch (ApiException e) {
            System.err.println("Exception when calling DictionaryApi#listReactionSources");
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
| **reactionId** | [**List&lt;String&gt;**](String.md)| A reaction id, repeated, 1 to 200. | |

### Return type

ApiResponse<[**org.vcell.api.dto.dictionary.ReactionSources**](org.vcell.api.dto.dictionary.ReactionSources.md)>


### Authorization

[openId](../README.md#openId)

### HTTP request headers

- **Content-Type**: Not defined
- **Accept**: application/json, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
| **200** | The versions that contain the reactions. |  -  |
| **400** | Problem validation-failed, with errors[] naming &#39;reactionId&#39; (required, too-many, invalid-id). |  -  |
| **401** | Problem not-authenticated: no valid sign-in. |  -  |
| **403** | Problem account-not-linked: the login has no linked VCell account; or forbidden: the login is linked to more than one VCell account. |  -  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **500** | Problem internal-error: unexpected server error. |  -  |


## listSpeciesNameMatches

> org.vcell.api.dto.dictionary.SpeciesNameMatches listSpeciesNameMatches(speciesName, limit)

Find BioModels by species names

**Transitional (RPC-shaped).** Temporary port of RPC B9 &#x60;speciesMatchSearch&#x60; for the 2027-01-05 RPC-free desktop cutover; not the final shape of this API. Do not copy this shape or add capabilities to it; see the style guide §0, \&quot;Transitional RPC-shaped operations\&quot;.  Returns the BioModel versions the caller can read (their own, shared with them, or public) that have, for every &#39;speciesName&#39; pattern, a species whose name matches it, newest first, at most &#39;limit&#39;. Requires a signed-in user with a linked VCell account: anonymous callers get 401 (not-authenticated), a login with no linked account 403 (account-not-linked).

### Example

```java
// Import classes:
import org.vcell.restclient.ApiClient;
import org.vcell.restclient.ApiException;
import org.vcell.restclient.Configuration;
import org.vcell.restclient.auth.*;
import org.vcell.restclient.models.*;
import org.vcell.restclient.api.DictionaryApi;

public class Example {
    public static void main(String[] args) {
        ApiClient defaultClient = Configuration.getDefaultApiClient();
        defaultClient.setBasePath("https://vcell.cam.uchc.edu");
        
        // Configure OAuth2 access token for authorization: openId
        OAuth openId = (OAuth) defaultClient.getAuthentication("openId");
        openId.setAccessToken("YOUR ACCESS TOKEN");

        DictionaryApi apiInstance = new DictionaryApi(defaultClient);
        List<String> speciesName = Arrays.asList(); // List<String> | A species name pattern, repeated, 1 to 20; every one must match a species of the BioModel. A name pattern in SQL LIKE syntax, compared without regard to case: '%' matches any run of characters, '_' any one character, and '/' makes the next character literal ('/%' is a percent sign, '//' a slash; any other character after '/' is refused). The desktop turns a typed '*' into '%' and searches for the text anywhere when it has no wildcard.
        Integer limit = 1000; // Integer | At most this many versions, from 1 to 10000; default 1000.
        try {
            org.vcell.api.dto.dictionary.SpeciesNameMatches result = apiInstance.listSpeciesNameMatches(speciesName, limit);
            System.out.println(result);
        } catch (ApiException e) {
            System.err.println("Exception when calling DictionaryApi#listSpeciesNameMatches");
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
| **speciesName** | [**List&lt;String&gt;**](String.md)| A species name pattern, repeated, 1 to 20; every one must match a species of the BioModel. A name pattern in SQL LIKE syntax, compared without regard to case: &#39;%&#39; matches any run of characters, &#39;_&#39; any one character, and &#39;/&#39; makes the next character literal (&#39;/%&#39; is a percent sign, &#39;//&#39; a slash; any other character after &#39;/&#39; is refused). The desktop turns a typed &#39;*&#39; into &#39;%&#39; and searches for the text anywhere when it has no wildcard. | |
| **limit** | **Integer**| At most this many versions, from 1 to 10000; default 1000. | [optional] [default to 1000] |

### Return type

[**org.vcell.api.dto.dictionary.SpeciesNameMatches**](org.vcell.api.dto.dictionary.SpeciesNameMatches.md)


### Authorization

[openId](../README.md#openId)

### HTTP request headers

- **Content-Type**: Not defined
- **Accept**: application/json, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
| **200** | The matching BioModel versions. |  -  |
| **400** | Problem validation-failed, with errors[] naming each invalid parameter: &#39;speciesName&#39; (required, too-many, too-long, invalid-value: a &#39;/&#39; not before &#39;%&#39;, &#39;_&#39; or &#39;/&#39;), &#39;limit&#39; (invalid-value, out-of-range). |  -  |
| **401** | Problem not-authenticated: no valid sign-in. |  -  |
| **403** | Problem account-not-linked: the login has no linked VCell account; or forbidden: the login is linked to more than one VCell account. |  -  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **500** | Problem internal-error: unexpected server error. |  -  |

## listSpeciesNameMatchesWithHttpInfo

> ApiResponse<org.vcell.api.dto.dictionary.SpeciesNameMatches> listSpeciesNameMatches listSpeciesNameMatchesWithHttpInfo(speciesName, limit)

Find BioModels by species names

**Transitional (RPC-shaped).** Temporary port of RPC B9 &#x60;speciesMatchSearch&#x60; for the 2027-01-05 RPC-free desktop cutover; not the final shape of this API. Do not copy this shape or add capabilities to it; see the style guide §0, \&quot;Transitional RPC-shaped operations\&quot;.  Returns the BioModel versions the caller can read (their own, shared with them, or public) that have, for every &#39;speciesName&#39; pattern, a species whose name matches it, newest first, at most &#39;limit&#39;. Requires a signed-in user with a linked VCell account: anonymous callers get 401 (not-authenticated), a login with no linked account 403 (account-not-linked).

### Example

```java
// Import classes:
import org.vcell.restclient.ApiClient;
import org.vcell.restclient.ApiException;
import org.vcell.restclient.ApiResponse;
import org.vcell.restclient.Configuration;
import org.vcell.restclient.auth.*;
import org.vcell.restclient.models.*;
import org.vcell.restclient.api.DictionaryApi;

public class Example {
    public static void main(String[] args) {
        ApiClient defaultClient = Configuration.getDefaultApiClient();
        defaultClient.setBasePath("https://vcell.cam.uchc.edu");
        
        // Configure OAuth2 access token for authorization: openId
        OAuth openId = (OAuth) defaultClient.getAuthentication("openId");
        openId.setAccessToken("YOUR ACCESS TOKEN");

        DictionaryApi apiInstance = new DictionaryApi(defaultClient);
        List<String> speciesName = Arrays.asList(); // List<String> | A species name pattern, repeated, 1 to 20; every one must match a species of the BioModel. A name pattern in SQL LIKE syntax, compared without regard to case: '%' matches any run of characters, '_' any one character, and '/' makes the next character literal ('/%' is a percent sign, '//' a slash; any other character after '/' is refused). The desktop turns a typed '*' into '%' and searches for the text anywhere when it has no wildcard.
        Integer limit = 1000; // Integer | At most this many versions, from 1 to 10000; default 1000.
        try {
            ApiResponse<org.vcell.api.dto.dictionary.SpeciesNameMatches> response = apiInstance.listSpeciesNameMatchesWithHttpInfo(speciesName, limit);
            System.out.println("Status code: " + response.getStatusCode());
            System.out.println("Response headers: " + response.getHeaders());
            System.out.println("Response body: " + response.getData());
        } catch (ApiException e) {
            System.err.println("Exception when calling DictionaryApi#listSpeciesNameMatches");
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
| **speciesName** | [**List&lt;String&gt;**](String.md)| A species name pattern, repeated, 1 to 20; every one must match a species of the BioModel. A name pattern in SQL LIKE syntax, compared without regard to case: &#39;%&#39; matches any run of characters, &#39;_&#39; any one character, and &#39;/&#39; makes the next character literal (&#39;/%&#39; is a percent sign, &#39;//&#39; a slash; any other character after &#39;/&#39; is refused). The desktop turns a typed &#39;*&#39; into &#39;%&#39; and searches for the text anywhere when it has no wildcard. | |
| **limit** | **Integer**| At most this many versions, from 1 to 10000; default 1000. | [optional] [default to 1000] |

### Return type

ApiResponse<[**org.vcell.api.dto.dictionary.SpeciesNameMatches**](org.vcell.api.dto.dictionary.SpeciesNameMatches.md)>


### Authorization

[openId](../README.md#openId)

### HTTP request headers

- **Content-Type**: Not defined
- **Accept**: application/json, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
| **200** | The matching BioModel versions. |  -  |
| **400** | Problem validation-failed, with errors[] naming each invalid parameter: &#39;speciesName&#39; (required, too-many, too-long, invalid-value: a &#39;/&#39; not before &#39;%&#39;, &#39;_&#39; or &#39;/&#39;), &#39;limit&#39; (invalid-value, out-of-range). |  -  |
| **401** | Problem not-authenticated: no valid sign-in. |  -  |
| **403** | Problem account-not-linked: the login has no linked VCell account; or forbidden: the login is linked to more than one VCell account. |  -  |
| **426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
| **500** | Problem internal-error: unexpected server error. |  -  |

