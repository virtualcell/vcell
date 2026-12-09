# FenicsBundleFilesQuery

Files of a FEniCSx results bundle, by their paths relative to the bundle (desktop transport: the bundle's layout is the solver's, not a stable contract).

## Properties
Name | Type | Description | Notes
------------ | ------------- | ------------- | -------------
**paths** | **List[str]** | 1 to 256 paths relative to the bundle, such as &#39;cyto/u/3.0&#39; or &#39;.zattrs&#39;. | 

## Example

```python
from vcell_client.models.fenics_bundle_files_query import FenicsBundleFilesQuery

# TODO update the JSON string below
json = "{}"
# create an instance of FenicsBundleFilesQuery from a JSON string
fenics_bundle_files_query_instance = FenicsBundleFilesQuery.from_json(json)
# print the JSON string representation of the object
print FenicsBundleFilesQuery.to_json()

# convert the object into a dict
fenics_bundle_files_query_dict = fenics_bundle_files_query_instance.to_dict()
# create an instance of FenicsBundleFilesQuery from a dict
fenics_bundle_files_query_form_dict = fenics_bundle_files_query.from_dict(fenics_bundle_files_query_dict)
```
[[Back to Model list]](../README.md#documentation-for-models) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to README]](../README.md)


