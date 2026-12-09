# FenicsBundleFiles

Files of a FEniCSx results bundle, for a prefix of the paths asked for, in request order (ask again for the rest).

## Properties
Name | Type | Description | Notes
------------ | ------------- | ------------- | -------------
**files** | [**List[FenicsBundleFile]**](FenicsBundleFile.md) | One entry per answered path. | 

## Example

```python
from vcell_client.models.fenics_bundle_files import FenicsBundleFiles

# TODO update the JSON string below
json = "{}"
# create an instance of FenicsBundleFiles from a JSON string
fenics_bundle_files_instance = FenicsBundleFiles.from_json(json)
# print the JSON string representation of the object
print FenicsBundleFiles.to_json()

# convert the object into a dict
fenics_bundle_files_dict = fenics_bundle_files_instance.to_dict()
# create an instance of FenicsBundleFiles from a dict
fenics_bundle_files_form_dict = fenics_bundle_files.from_dict(fenics_bundle_files_dict)
```
[[Back to Model list]](../README.md#documentation-for-models) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to README]](../README.md)


