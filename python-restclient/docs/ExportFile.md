# ExportFile

The finished export's file.

## Properties
Name | Type | Description | Notes
------------ | ------------- | ------------- | -------------
**file_name** | **str** |  | 
**bytes** | **int** | Its size in bytes. | 
**media_type** | **str** |  | 
**location** | **str** | Where to download it: this API&#39;s download path. | 

## Example

```python
from vcell_client.models.export_file import ExportFile

# TODO update the JSON string below
json = "{}"
# create an instance of ExportFile from a JSON string
export_file_instance = ExportFile.from_json(json)
# print the JSON string representation of the object
print ExportFile.to_json()

# convert the object into a dict
export_file_dict = export_file_instance.to_dict()
# create an instance of ExportFile from a dict
export_file_form_dict = export_file.from_dict(export_file_dict)
```
[[Back to Model list]](../README.md#documentation-for-models) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to README]](../README.md)


