# TableExportRequest

A CSV or HDF5 export of one or more simulations.

## Properties
Name | Type | Description | Notes
------------ | ------------- | ------------- | -------------
**simulations** | [**List[TableSimulation]**](TableSimulation.md) | The simulations, at least one. The first&#39;s first job is the export&#39;s own run. | 
**variables** | **List[str]** | The variables exported, at least one: names of the dataset&#39;s variables and functions, or of &#39;functions&#39;. | 
**begin_time_index** | **int** | The first time exported, an index into the dataset&#39;s times. | 
**end_time_index** | **int** | The last time exported, an index into the dataset&#39;s times, at least beginTimeIndex. | 
**functions** | [**List[FunctionDefinition]**](FunctionDefinition.md) | Functions defined for this export only. | [optional] 
**data_type** | [**TableDataType**](TableDataType.md) |  | 
**geometry** | [**ExportGeometry**](ExportGeometry.md) |  | [optional] 
**switch_rows_columns** | **bool** | Whether rows and columns are swapped. | 
**layout** | [**CsvLayout**](CsvLayout.md) |  | [optional] 
**context_name** | **str** | Header text: the model or context name. | [optional] 
**labels** | [**ExportLabels**](ExportLabels.md) |  | [optional] 

## Example

```python
from vcell_client.models.table_export_request import TableExportRequest

# TODO update the JSON string below
json = "{}"
# create an instance of TableExportRequest from a JSON string
table_export_request_instance = TableExportRequest.from_json(json)
# print the JSON string representation of the object
print TableExportRequest.to_json()

# convert the object into a dict
table_export_request_dict = table_export_request_instance.to_dict()
# create an instance of TableExportRequest from a dict
table_export_request_form_dict = table_export_request.from_dict(table_export_request_dict)
```
[[Back to Model list]](../README.md#documentation-for-models) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to README]](../README.md)


