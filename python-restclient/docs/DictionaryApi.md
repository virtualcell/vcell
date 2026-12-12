# vcell_client.DictionaryApi

All URIs are relative to *https://vcell.cam.uchc.edu*

Method | HTTP request | Description
------------- | ------------- | -------------
[**get_model_reaction_model_vcml**](DictionaryApi.md#get_model_reaction_model_vcml) | **GET** /api/v2/dictionary/reactions/{reactionId}/model | Get a reaction&#39;s model as VCML
[**list_dictionary_compounds**](DictionaryApi.md#list_dictionary_compounds) | **GET** /api/v2/dictionary/compounds | Search the dictionary&#39;s compounds
[**list_dictionary_enzymes**](DictionaryApi.md#list_dictionary_enzymes) | **GET** /api/v2/dictionary/enzymes | Search the dictionary&#39;s enzymes
[**list_dictionary_proteins**](DictionaryApi.md#list_dictionary_proteins) | **GET** /api/v2/dictionary/proteins | Search the dictionary&#39;s proteins
[**list_model_reactions**](DictionaryApi.md#list_model_reactions) | **GET** /api/v2/dictionary/reactions | Search reactions in saved models
[**list_reaction_sources**](DictionaryApi.md#list_reaction_sources) | **GET** /api/v2/dictionary/reaction-sources | List BioModels containing reactions
[**list_species_name_matches**](DictionaryApi.md#list_species_name_matches) | **GET** /api/v2/dictionary/species-name-matches | Find BioModels by species names


# **get_model_reaction_model_vcml**
> str get_model_reaction_model_vcml(reaction_id)

Get a reaction's model as VCML

**Transitional (RPC-shaped).** Temporary port of RPC B12 `getReactionStepAsModel` for the 2027-01-05 RPC-free desktop cutover; not the final shape of this API. Do not copy this shape or add capabilities to it; see the style guide §0, \"Transitional RPC-shaped operations\".  Returns, as a VCML <Model> element, the whole physiology (species, structures and reactions) of the BioModel that contains the reaction, so a client can copy the reaction with its kinetics. Readable when the caller can read a BioModel version that contains it (its owner, members of the group it is shared with, anyone when it is public, administrators); anyone else gets 404 (not-found), as for a reaction that does not exist. Requires a signed-in user with a linked VCell account: anonymous callers get 401 (not-authenticated), a login with no linked account 403 (account-not-linked).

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
    api_instance = vcell_client.DictionaryApi(api_client)
    reaction_id = '91347998' # str | The reaction.

    try:
        # Get a reaction's model as VCML
        api_response = api_instance.get_model_reaction_model_vcml(reaction_id)
        print("The response of DictionaryApi->get_model_reaction_model_vcml:\n")
        pprint(api_response)
    except Exception as e:
        print("Exception when calling DictionaryApi->get_model_reaction_model_vcml: %s\n" % e)
```



### Parameters

Name | Type | Description  | Notes
------------- | ------------- | ------------- | -------------
 **reaction_id** | **str**| The reaction. | 

### Return type

**str**

### Authorization

[openId](../README.md#openId)

### HTTP request headers

 - **Content-Type**: Not defined
 - **Accept**: application/xml, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
**200** | The physiology, as VCML. |  -  |
**400** | Problem validation-failed: the reaction id is not a number (errors[] code invalid-id). |  -  |
**401** | Problem not-authenticated: no valid sign-in. |  -  |
**403** | Problem account-not-linked: the login has no linked VCell account; or forbidden: the login is linked to more than one VCell account. |  -  |
**404** | Problem not-found: no such reaction, or not one the caller can read. |  -  |
**426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
**500** | Problem internal-error: unexpected server error. |  -  |

[[Back to top]](#) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to Model list]](../README.md#documentation-for-models) [[Back to README]](../README.md)

# **list_dictionary_compounds**
> DictionaryCompounds list_dictionary_compounds(pattern, field=field, limit=limit, scope=scope)

Search the dictionary's compounds

**Transitional (RPC-shaped).** Temporary port of RPC B9 `getDatabaseSpecies` (compounds) for the 2027-01-05 RPC-free desktop cutover; not the final shape of this API. Do not copy this shape or add capabilities to it; see the style guide §0, \"Transitional RPC-shaped operations\".  Searches the reference dictionary's compounds whose chosen fields match a name pattern. 'scope' chooses the entries: 'all' (default), 'bound' (only entries linked to a species in some saved model; each item then carries its 'bindingId'), or 'mine' (only entries linked in the caller's own models). Results come in the order of their entry ids. The search reads at most 'limit' names, and an entry has one or more, so when 'truncated' is true the last entry may lack some of its names and more may match. Requires a signed-in user with a linked VCell account: anonymous callers get 401 (not-authenticated), a login with no linked account 403 (account-not-linked).

### Example

* OAuth Authentication (openId):
```python
import time
import os
import vcell_client
from vcell_client.models.dictionary_compounds import DictionaryCompounds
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
    api_instance = vcell_client.DictionaryApi(api_client)
    pattern = '%atp%' # str | A name pattern in SQL LIKE syntax, compared without regard to case: '%' matches any run of characters, '_' any one character, and '/' makes the next character literal ('/%' is a percent sign, '//' a slash; any other character after '/' is refused). The desktop turns a typed '*' into '%' and searches for the text anywhere when it has no wildcard.
    field = ['field_example'] # List[str] | The fields to match, repeated (field=name&field=formula); default all. One of: 'name', 'kegg-id', 'cas-id', 'formula'. (optional)
    limit = 200 # int | At most this many names are read, from 1 to 1000; default 200. (optional) (default to 200)
    scope = 'all' # str | Which entries: 'all' (default), 'bound' or 'mine'. (optional) (default to 'all')

    try:
        # Search the dictionary's compounds
        api_response = api_instance.list_dictionary_compounds(pattern, field=field, limit=limit, scope=scope)
        print("The response of DictionaryApi->list_dictionary_compounds:\n")
        pprint(api_response)
    except Exception as e:
        print("Exception when calling DictionaryApi->list_dictionary_compounds: %s\n" % e)
```



### Parameters

Name | Type | Description  | Notes
------------- | ------------- | ------------- | -------------
 **pattern** | **str**| A name pattern in SQL LIKE syntax, compared without regard to case: &#39;%&#39; matches any run of characters, &#39;_&#39; any one character, and &#39;/&#39; makes the next character literal (&#39;/%&#39; is a percent sign, &#39;//&#39; a slash; any other character after &#39;/&#39; is refused). The desktop turns a typed &#39;*&#39; into &#39;%&#39; and searches for the text anywhere when it has no wildcard. | 
 **field** | [**List[str]**](str.md)| The fields to match, repeated (field&#x3D;name&amp;field&#x3D;formula); default all. One of: &#39;name&#39;, &#39;kegg-id&#39;, &#39;cas-id&#39;, &#39;formula&#39;. | [optional] 
 **limit** | **int**| At most this many names are read, from 1 to 1000; default 200. | [optional] [default to 200]
 **scope** | **str**| Which entries: &#39;all&#39; (default), &#39;bound&#39; or &#39;mine&#39;. | [optional] [default to &#39;all&#39;]

### Return type

[**DictionaryCompounds**](DictionaryCompounds.md)

### Authorization

[openId](../README.md#openId)

### HTTP request headers

 - **Content-Type**: Not defined
 - **Accept**: application/json, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
**200** | The compounds found. |  -  |
**400** | Problem validation-failed, with errors[] naming each invalid parameter: &#39;pattern&#39; (required, too-long, invalid-value: a &#39;/&#39; not before &#39;%&#39;, &#39;_&#39; or &#39;/&#39;), &#39;field&#39; or &#39;scope&#39; (invalid-value), &#39;limit&#39; (invalid-value, out-of-range). |  -  |
**401** | Problem not-authenticated: no valid sign-in. |  -  |
**403** | Problem account-not-linked: the login has no linked VCell account; or forbidden: the login is linked to more than one VCell account. |  -  |
**426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
**500** | Problem internal-error: unexpected server error. |  -  |

[[Back to top]](#) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to Model list]](../README.md#documentation-for-models) [[Back to README]](../README.md)

# **list_dictionary_enzymes**
> DictionaryEnzymes list_dictionary_enzymes(pattern, field=field, limit=limit, scope=scope)

Search the dictionary's enzymes

**Transitional (RPC-shaped).** Temporary port of RPC B9 `getDatabaseSpecies` (enzymes) for the 2027-01-05 RPC-free desktop cutover; not the final shape of this API. Do not copy this shape or add capabilities to it; see the style guide §0, \"Transitional RPC-shaped operations\".  Searches the reference dictionary's enzymes whose chosen fields match a name pattern. 'scope' chooses the entries: 'all' (default), 'bound' (only entries linked to a species in some saved model; each item then carries its 'bindingId'), or 'mine' (only entries linked in the caller's own models). Results come in the order of their entry ids. The search reads at most 'limit' names, and an entry has one or more, so when 'truncated' is true the last entry may lack some of its names and more may match. Requires a signed-in user with a linked VCell account: anonymous callers get 401 (not-authenticated), a login with no linked account 403 (account-not-linked).

### Example

* OAuth Authentication (openId):
```python
import time
import os
import vcell_client
from vcell_client.models.dictionary_enzymes import DictionaryEnzymes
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
    api_instance = vcell_client.DictionaryApi(api_client)
    pattern = '%kinase%' # str | A name pattern in SQL LIKE syntax, compared without regard to case: '%' matches any run of characters, '_' any one character, and '/' makes the next character literal ('/%' is a percent sign, '//' a slash; any other character after '/' is refused). The desktop turns a typed '*' into '%' and searches for the text anywhere when it has no wildcard.
    field = ['field_example'] # List[str] | The fields to match, repeated (field=name&field=formula); default all. One of: 'name', 'ec-number', 'systematic-name', 'reaction', 'cas-id'. (optional)
    limit = 200 # int | At most this many names are read, from 1 to 1000; default 200. (optional) (default to 200)
    scope = 'all' # str | Which entries: 'all' (default), 'bound' or 'mine'. (optional) (default to 'all')

    try:
        # Search the dictionary's enzymes
        api_response = api_instance.list_dictionary_enzymes(pattern, field=field, limit=limit, scope=scope)
        print("The response of DictionaryApi->list_dictionary_enzymes:\n")
        pprint(api_response)
    except Exception as e:
        print("Exception when calling DictionaryApi->list_dictionary_enzymes: %s\n" % e)
```



### Parameters

Name | Type | Description  | Notes
------------- | ------------- | ------------- | -------------
 **pattern** | **str**| A name pattern in SQL LIKE syntax, compared without regard to case: &#39;%&#39; matches any run of characters, &#39;_&#39; any one character, and &#39;/&#39; makes the next character literal (&#39;/%&#39; is a percent sign, &#39;//&#39; a slash; any other character after &#39;/&#39; is refused). The desktop turns a typed &#39;*&#39; into &#39;%&#39; and searches for the text anywhere when it has no wildcard. | 
 **field** | [**List[str]**](str.md)| The fields to match, repeated (field&#x3D;name&amp;field&#x3D;formula); default all. One of: &#39;name&#39;, &#39;ec-number&#39;, &#39;systematic-name&#39;, &#39;reaction&#39;, &#39;cas-id&#39;. | [optional] 
 **limit** | **int**| At most this many names are read, from 1 to 1000; default 200. | [optional] [default to 200]
 **scope** | **str**| Which entries: &#39;all&#39; (default), &#39;bound&#39; or &#39;mine&#39;. | [optional] [default to &#39;all&#39;]

### Return type

[**DictionaryEnzymes**](DictionaryEnzymes.md)

### Authorization

[openId](../README.md#openId)

### HTTP request headers

 - **Content-Type**: Not defined
 - **Accept**: application/json, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
**200** | The enzymes found. |  -  |
**400** | Problem validation-failed, with errors[] naming each invalid parameter: &#39;pattern&#39; (required, too-long, invalid-value: a &#39;/&#39; not before &#39;%&#39;, &#39;_&#39; or &#39;/&#39;), &#39;field&#39; or &#39;scope&#39; (invalid-value), &#39;limit&#39; (invalid-value, out-of-range). |  -  |
**401** | Problem not-authenticated: no valid sign-in. |  -  |
**403** | Problem account-not-linked: the login has no linked VCell account; or forbidden: the login is linked to more than one VCell account. |  -  |
**426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
**500** | Problem internal-error: unexpected server error. |  -  |

[[Back to top]](#) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to Model list]](../README.md#documentation-for-models) [[Back to README]](../README.md)

# **list_dictionary_proteins**
> DictionaryProteins list_dictionary_proteins(pattern, field=field, limit=limit, scope=scope)

Search the dictionary's proteins

**Transitional (RPC-shaped).** Temporary port of RPC B9 `getDatabaseSpecies` (proteins) for the 2027-01-05 RPC-free desktop cutover; not the final shape of this API. Do not copy this shape or add capabilities to it; see the style guide §0, \"Transitional RPC-shaped operations\".  Searches the reference dictionary's proteins whose chosen fields match a name pattern. 'scope' chooses the entries: 'all' (default), 'bound' (only entries linked to a species in some saved model; each item then carries its 'bindingId'), or 'mine' (only entries linked in the caller's own models). Results come in the order of their entry ids. The search reads at most 'limit' names, and an entry has one or more, so when 'truncated' is true the last entry may lack some of its names and more may match. Requires a signed-in user with a linked VCell account: anonymous callers get 401 (not-authenticated), a login with no linked account 403 (account-not-linked).

### Example

* OAuth Authentication (openId):
```python
import time
import os
import vcell_client
from vcell_client.models.dictionary_proteins import DictionaryProteins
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
    api_instance = vcell_client.DictionaryApi(api_client)
    pattern = '%actin%' # str | A name pattern in SQL LIKE syntax, compared without regard to case: '%' matches any run of characters, '_' any one character, and '/' makes the next character literal ('/%' is a percent sign, '//' a slash; any other character after '/' is refused). The desktop turns a typed '*' into '%' and searches for the text anywhere when it has no wildcard.
    field = ['field_example'] # List[str] | The fields to match, repeated (field=name&field=formula); default all. One of: 'name', 'organism', 'accession', 'swiss-prot-id', 'keyword', 'description'. (optional)
    limit = 200 # int | At most this many names are read, from 1 to 1000; default 200. (optional) (default to 200)
    scope = 'all' # str | Which entries: 'all' (default), 'bound' or 'mine'. (optional) (default to 'all')

    try:
        # Search the dictionary's proteins
        api_response = api_instance.list_dictionary_proteins(pattern, field=field, limit=limit, scope=scope)
        print("The response of DictionaryApi->list_dictionary_proteins:\n")
        pprint(api_response)
    except Exception as e:
        print("Exception when calling DictionaryApi->list_dictionary_proteins: %s\n" % e)
```



### Parameters

Name | Type | Description  | Notes
------------- | ------------- | ------------- | -------------
 **pattern** | **str**| A name pattern in SQL LIKE syntax, compared without regard to case: &#39;%&#39; matches any run of characters, &#39;_&#39; any one character, and &#39;/&#39; makes the next character literal (&#39;/%&#39; is a percent sign, &#39;//&#39; a slash; any other character after &#39;/&#39; is refused). The desktop turns a typed &#39;*&#39; into &#39;%&#39; and searches for the text anywhere when it has no wildcard. | 
 **field** | [**List[str]**](str.md)| The fields to match, repeated (field&#x3D;name&amp;field&#x3D;formula); default all. One of: &#39;name&#39;, &#39;organism&#39;, &#39;accession&#39;, &#39;swiss-prot-id&#39;, &#39;keyword&#39;, &#39;description&#39;. | [optional] 
 **limit** | **int**| At most this many names are read, from 1 to 1000; default 200. | [optional] [default to 200]
 **scope** | **str**| Which entries: &#39;all&#39; (default), &#39;bound&#39; or &#39;mine&#39;. | [optional] [default to &#39;all&#39;]

### Return type

[**DictionaryProteins**](DictionaryProteins.md)

### Authorization

[openId](../README.md#openId)

### HTTP request headers

 - **Content-Type**: Not defined
 - **Accept**: application/json, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
**200** | The proteins found. |  -  |
**400** | Problem validation-failed, with errors[] naming each invalid parameter: &#39;pattern&#39; (required, too-long, invalid-value: a &#39;/&#39; not before &#39;%&#39;, &#39;_&#39; or &#39;/&#39;), &#39;field&#39; or &#39;scope&#39; (invalid-value), &#39;limit&#39; (invalid-value, out-of-range). |  -  |
**401** | Problem not-authenticated: no valid sign-in. |  -  |
**403** | Problem account-not-linked: the login has no linked VCell account; or forbidden: the login is linked to more than one VCell account. |  -  |
**426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
**500** | Problem internal-error: unexpected server error. |  -  |

[[Back to top]](#) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to Model list]](../README.md#documentation-for-models) [[Back to README]](../README.md)

# **list_model_reactions**
> ModelReactions list_model_reactions(catalyst_dictionary_id=catalyst_dictionary_id, catalyst_name=catalyst_name, limit=limit, participant_dictionary_id=participant_dictionary_id, participant_name=participant_name, product_dictionary_id=product_dictionary_id, product_name=product_name, reactant_dictionary_id=reactant_dictionary_id, reactant_name=reactant_name)

Search reactions in saved models

**Transitional (RPC-shaped).** Temporary port of RPC B18 `getUserReactionDescriptions` for the 2027-01-05 RPC-free desktop cutover; not the final shape of this API. Do not copy this shape or add capabilities to it; see the style guide §0, \"Transitional RPC-shaped operations\".  Searches the reactions saved in BioModel versions the caller can read (their own, shared with them, or public): one item per reaction and version, by reaction id. A search names species either for any participant ('participantName', 'participantDictionaryId') or by role (reactant or flux, catalyst, product), not both; within a role a name and an entry match either, and roles must all match. A search that names nothing returns every readable reaction, up to 'limit'. Administrators search as users do. Requires a signed-in user with a linked VCell account: anonymous callers get 401 (not-authenticated), a login with no linked account 403 (account-not-linked).

### Example

* OAuth Authentication (openId):
```python
import time
import os
import vcell_client
from vcell_client.models.model_reactions import ModelReactions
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
    api_instance = vcell_client.DictionaryApi(api_client)
    catalyst_dictionary_id = '1004' # str | A catalyst's dictionary entry: a compound, enzyme or protein id, matched against the species bound to it. (optional)
    catalyst_name = 'catalyst_name_example' # str | A catalyst's name pattern. A name pattern in SQL LIKE syntax, compared without regard to case: '%' matches any run of characters and '_' any one character. There is no escape character: every other character, '/' included, is literal. (optional)
    limit = 1000 # int | At most this many reactions, from 1 to 5000; default 1000. (optional) (default to 1000)
    participant_dictionary_id = '1004' # str | Any participant's dictionary entry: a compound, enzyme or protein id, matched against the species bound to it. (optional)
    participant_name = 'participant_name_example' # str | Any participant's name pattern. A name pattern in SQL LIKE syntax, compared without regard to case: '%' matches any run of characters and '_' any one character. There is no escape character: every other character, '/' included, is literal. (optional)
    product_dictionary_id = '1004' # str | A product's dictionary entry: a compound, enzyme or protein id, matched against the species bound to it. (optional)
    product_name = 'product_name_example' # str | A product's name pattern. A name pattern in SQL LIKE syntax, compared without regard to case: '%' matches any run of characters and '_' any one character. There is no escape character: every other character, '/' included, is literal. (optional)
    reactant_dictionary_id = '1004' # str | A reactant's (or a flux's) dictionary entry: a compound, enzyme or protein id, matched against the species bound to it. (optional)
    reactant_name = 'reactant_name_example' # str | A reactant's (or a flux's) name pattern. A name pattern in SQL LIKE syntax, compared without regard to case: '%' matches any run of characters and '_' any one character. There is no escape character: every other character, '/' included, is literal. (optional)

    try:
        # Search reactions in saved models
        api_response = api_instance.list_model_reactions(catalyst_dictionary_id=catalyst_dictionary_id, catalyst_name=catalyst_name, limit=limit, participant_dictionary_id=participant_dictionary_id, participant_name=participant_name, product_dictionary_id=product_dictionary_id, product_name=product_name, reactant_dictionary_id=reactant_dictionary_id, reactant_name=reactant_name)
        print("The response of DictionaryApi->list_model_reactions:\n")
        pprint(api_response)
    except Exception as e:
        print("Exception when calling DictionaryApi->list_model_reactions: %s\n" % e)
```



### Parameters

Name | Type | Description  | Notes
------------- | ------------- | ------------- | -------------
 **catalyst_dictionary_id** | **str**| A catalyst&#39;s dictionary entry: a compound, enzyme or protein id, matched against the species bound to it. | [optional] 
 **catalyst_name** | **str**| A catalyst&#39;s name pattern. A name pattern in SQL LIKE syntax, compared without regard to case: &#39;%&#39; matches any run of characters and &#39;_&#39; any one character. There is no escape character: every other character, &#39;/&#39; included, is literal. | [optional] 
 **limit** | **int**| At most this many reactions, from 1 to 5000; default 1000. | [optional] [default to 1000]
 **participant_dictionary_id** | **str**| Any participant&#39;s dictionary entry: a compound, enzyme or protein id, matched against the species bound to it. | [optional] 
 **participant_name** | **str**| Any participant&#39;s name pattern. A name pattern in SQL LIKE syntax, compared without regard to case: &#39;%&#39; matches any run of characters and &#39;_&#39; any one character. There is no escape character: every other character, &#39;/&#39; included, is literal. | [optional] 
 **product_dictionary_id** | **str**| A product&#39;s dictionary entry: a compound, enzyme or protein id, matched against the species bound to it. | [optional] 
 **product_name** | **str**| A product&#39;s name pattern. A name pattern in SQL LIKE syntax, compared without regard to case: &#39;%&#39; matches any run of characters and &#39;_&#39; any one character. There is no escape character: every other character, &#39;/&#39; included, is literal. | [optional] 
 **reactant_dictionary_id** | **str**| A reactant&#39;s (or a flux&#39;s) dictionary entry: a compound, enzyme or protein id, matched against the species bound to it. | [optional] 
 **reactant_name** | **str**| A reactant&#39;s (or a flux&#39;s) name pattern. A name pattern in SQL LIKE syntax, compared without regard to case: &#39;%&#39; matches any run of characters and &#39;_&#39; any one character. There is no escape character: every other character, &#39;/&#39; included, is literal. | [optional] 

### Return type

[**ModelReactions**](ModelReactions.md)

### Authorization

[openId](../README.md#openId)

### HTTP request headers

 - **Content-Type**: Not defined
 - **Accept**: application/json, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
**200** | The reactions found. |  -  |
**400** | Problem validation-failed, with errors[] naming each invalid parameter: a name (too-long), a dictionary id (invalid-id), &#39;participantName&#39; or &#39;participantDictionaryId&#39; (invalid-value: given with a role), &#39;limit&#39; (invalid-value, out-of-range). |  -  |
**401** | Problem not-authenticated: no valid sign-in. |  -  |
**403** | Problem account-not-linked: the login has no linked VCell account; or forbidden: the login is linked to more than one VCell account. |  -  |
**426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
**500** | Problem internal-error: unexpected server error. |  -  |

[[Back to top]](#) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to Model list]](../README.md#documentation-for-models) [[Back to README]](../README.md)

# **list_reaction_sources**
> ReactionSources list_reaction_sources(reaction_id)

List BioModels containing reactions

**Transitional (RPC-shaped).** Temporary port of RPC B13 `getReactionStepInfos` for the 2027-01-05 RPC-free desktop cutover; not the final shape of this API. Do not copy this shape or add capabilities to it; see the style guide §0, \"Transitional RPC-shaped operations\".  For each given reaction, the BioModel versions the caller can read that contain it: the reaction's name and structure type, and the version's name, owner and save day. A reaction no readable version contains, or that does not exist, is left out. Requires a signed-in user with a linked VCell account: anonymous callers get 401 (not-authenticated), a login with no linked account 403 (account-not-linked).

### Example

* OAuth Authentication (openId):
```python
import time
import os
import vcell_client
from vcell_client.models.reaction_sources import ReactionSources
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
    api_instance = vcell_client.DictionaryApi(api_client)
    reaction_id = ['reaction_id_example'] # List[str] | A reaction id, repeated, 1 to 200.

    try:
        # List BioModels containing reactions
        api_response = api_instance.list_reaction_sources(reaction_id)
        print("The response of DictionaryApi->list_reaction_sources:\n")
        pprint(api_response)
    except Exception as e:
        print("Exception when calling DictionaryApi->list_reaction_sources: %s\n" % e)
```



### Parameters

Name | Type | Description  | Notes
------------- | ------------- | ------------- | -------------
 **reaction_id** | [**List[str]**](str.md)| A reaction id, repeated, 1 to 200. | 

### Return type

[**ReactionSources**](ReactionSources.md)

### Authorization

[openId](../README.md#openId)

### HTTP request headers

 - **Content-Type**: Not defined
 - **Accept**: application/json, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
**200** | The versions that contain the reactions. |  -  |
**400** | Problem validation-failed, with errors[] naming &#39;reactionId&#39; (required, too-many, invalid-id). |  -  |
**401** | Problem not-authenticated: no valid sign-in. |  -  |
**403** | Problem account-not-linked: the login has no linked VCell account; or forbidden: the login is linked to more than one VCell account. |  -  |
**426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
**500** | Problem internal-error: unexpected server error. |  -  |

[[Back to top]](#) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to Model list]](../README.md#documentation-for-models) [[Back to README]](../README.md)

# **list_species_name_matches**
> SpeciesNameMatches list_species_name_matches(species_name, limit=limit)

Find BioModels by species names

**Transitional (RPC-shaped).** Temporary port of RPC B9 `speciesMatchSearch` for the 2027-01-05 RPC-free desktop cutover; not the final shape of this API. Do not copy this shape or add capabilities to it; see the style guide §0, \"Transitional RPC-shaped operations\".  Returns the BioModel versions the caller can read (their own, shared with them, or public) that have, for every 'speciesName' pattern, a species whose name matches it, newest first, at most 'limit'. Requires a signed-in user with a linked VCell account: anonymous callers get 401 (not-authenticated), a login with no linked account 403 (account-not-linked).

### Example

* OAuth Authentication (openId):
```python
import time
import os
import vcell_client
from vcell_client.models.species_name_matches import SpeciesNameMatches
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
    api_instance = vcell_client.DictionaryApi(api_client)
    species_name = ['species_name_example'] # List[str] | A species name pattern, repeated, 1 to 20; every one must match a species of the BioModel. A name pattern in SQL LIKE syntax, compared without regard to case: '%' matches any run of characters, '_' any one character, and '/' makes the next character literal ('/%' is a percent sign, '//' a slash; any other character after '/' is refused). The desktop turns a typed '*' into '%' and searches for the text anywhere when it has no wildcard.
    limit = 1000 # int | At most this many versions, from 1 to 10000; default 1000. (optional) (default to 1000)

    try:
        # Find BioModels by species names
        api_response = api_instance.list_species_name_matches(species_name, limit=limit)
        print("The response of DictionaryApi->list_species_name_matches:\n")
        pprint(api_response)
    except Exception as e:
        print("Exception when calling DictionaryApi->list_species_name_matches: %s\n" % e)
```



### Parameters

Name | Type | Description  | Notes
------------- | ------------- | ------------- | -------------
 **species_name** | [**List[str]**](str.md)| A species name pattern, repeated, 1 to 20; every one must match a species of the BioModel. A name pattern in SQL LIKE syntax, compared without regard to case: &#39;%&#39; matches any run of characters, &#39;_&#39; any one character, and &#39;/&#39; makes the next character literal (&#39;/%&#39; is a percent sign, &#39;//&#39; a slash; any other character after &#39;/&#39; is refused). The desktop turns a typed &#39;*&#39; into &#39;%&#39; and searches for the text anywhere when it has no wildcard. | 
 **limit** | **int**| At most this many versions, from 1 to 10000; default 1000. | [optional] [default to 1000]

### Return type

[**SpeciesNameMatches**](SpeciesNameMatches.md)

### Authorization

[openId](../README.md#openId)

### HTTP request headers

 - **Content-Type**: Not defined
 - **Accept**: application/json, application/problem+json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
**200** | The matching BioModel versions. |  -  |
**400** | Problem validation-failed, with errors[] naming each invalid parameter: &#39;speciesName&#39; (required, too-many, too-long, invalid-value: a &#39;/&#39; not before &#39;%&#39;, &#39;_&#39; or &#39;/&#39;), &#39;limit&#39; (invalid-value, out-of-range). |  -  |
**401** | Problem not-authenticated: no valid sign-in. |  -  |
**403** | Problem account-not-linked: the login has no linked VCell account; or forbidden: the login is linked to more than one VCell account. |  -  |
**426** | Problem client-too-old: a VCell desktop below this site&#39;s minimum client version (GET /api/v2/version) must be updated. |  -  |
**500** | Problem internal-error: unexpected server error. |  -  |

[[Back to top]](#) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to Model list]](../README.md#documentation-for-models) [[Back to README]](../README.md)

