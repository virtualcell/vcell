# LineScanQuery

Asks for the values of one variable at one saved time at the samples of a curve, already sampled into element indexes on the dataset's mesh.

## Properties
Name | Type | Description | Notes
------------ | ------------- | ------------- | -------------
**mesh_id** | **str** | The mesh the samples&#39; element indexes refer to. | 
**time_index** | **int** | The saved time, an index into info.times. | 
**variable** | **str** | The variable, a function stored with the results, or one of the query&#39;s functions. | 
**selection** | [**LineScanSelection**](LineScanSelection.md) |  | 
**samples** | [**IndexPoints**](IndexPoints.md) |  | 
**functions** | [**List[FunctionDefinition]**](FunctionDefinition.md) | Functions defined for this request (at most 50); absent or empty for none. | [optional] 

## Example

```python
from vcell_client.models.line_scan_query import LineScanQuery

# TODO update the JSON string below
json = "{}"
# create an instance of LineScanQuery from a JSON string
line_scan_query_instance = LineScanQuery.from_json(json)
# print the JSON string representation of the object
print LineScanQuery.to_json()

# convert the object into a dict
line_scan_query_dict = line_scan_query_instance.to_dict()
# create an instance of LineScanQuery from a dict
line_scan_query_form_dict = line_scan_query.from_dict(line_scan_query_dict)
```
[[Back to Model list]](../README.md#documentation-for-models) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to README]](../README.md)


