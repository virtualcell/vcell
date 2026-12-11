# ExportN5Location

Where a finished N5 export is read: the container's URL (S3-compatible, readable by TensorStore and n5-aws-s3) with the dataset name.

## Properties
Name | Type | Description | Notes
------------ | ------------- | ------------- | -------------
**container_url** | **str** |  | 
**dataset_name** | **str** |  | 

## Example

```python
from vcell_client.models.export_n5_location import ExportN5Location

# TODO update the JSON string below
json = "{}"
# create an instance of ExportN5Location from a JSON string
export_n5_location_instance = ExportN5Location.from_json(json)
# print the JSON string representation of the object
print ExportN5Location.to_json()

# convert the object into a dict
export_n5_location_dict = export_n5_location_instance.to_dict()
# create an instance of ExportN5Location from a dict
export_n5_location_form_dict = export_n5_location.from_dict(export_n5_location_dict)
```
[[Back to Model list]](../README.md#documentation-for-models) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to README]](../README.md)


