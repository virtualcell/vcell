# NonSpatialTable

One table of a job's non-spatial results: its columns in order (data columns, then function columns), each data column with one value per row.

## Properties
Name | Type | Description | Notes
------------ | ------------- | ------------- | -------------
**table** | [**NonSpatialTableId**](NonSpatialTableId.md) |  | 
**table_version** | **str** | Opaque version of this table; changes whenever it does. Also sent as the response&#39;s ETag. | 
**modified** | **int** | When the results&#39; data file was last modified, in milliseconds since 1970-01-01T00:00:00Z. | 
**row_count** | **int** | The number of rows: the length of every data column&#39;s values. | 
**columns** | [**List[NonSpatialColumn]**](NonSpatialColumn.md) | The columns, data columns first, in the results&#39; order. | 

## Example

```python
from vcell_client.models.non_spatial_table import NonSpatialTable

# TODO update the JSON string below
json = "{}"
# create an instance of NonSpatialTable from a JSON string
non_spatial_table_instance = NonSpatialTable.from_json(json)
# print the JSON string representation of the object
print NonSpatialTable.to_json()

# convert the object into a dict
non_spatial_table_dict = non_spatial_table_instance.to_dict()
# create an instance of NonSpatialTable from a dict
non_spatial_table_form_dict = non_spatial_table.from_dict(non_spatial_table_dict)
```
[[Back to Model list]](../README.md#documentation-for-models) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to README]](../README.md)


