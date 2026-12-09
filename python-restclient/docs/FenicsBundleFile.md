# FenicsBundleFile

One file of a FEniCSx results bundle: absent (no content) when the bundle has no such file yet.

## Properties
Name | Type | Description | Notes
------------ | ------------- | ------------- | -------------
**path** | **str** | The path asked for, relative to the bundle. | 
**content** | **bytearray** | The file&#39;s bytes (base64 in JSON); absent when the bundle has no such file (yet). | [optional] 

## Example

```python
from vcell_client.models.fenics_bundle_file import FenicsBundleFile

# TODO update the JSON string below
json = "{}"
# create an instance of FenicsBundleFile from a JSON string
fenics_bundle_file_instance = FenicsBundleFile.from_json(json)
# print the JSON string representation of the object
print FenicsBundleFile.to_json()

# convert the object into a dict
fenics_bundle_file_dict = fenics_bundle_file_instance.to_dict()
# create an instance of FenicsBundleFile from a dict
fenics_bundle_file_form_dict = fenics_bundle_file.from_dict(fenics_bundle_file_dict)
```
[[Back to Model list]](../README.md#documentation-for-models) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to README]](../README.md)


