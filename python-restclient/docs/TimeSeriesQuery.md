# TimeSeriesQuery

Asks for the values of one or more variables at given points over a window of saved times.

## Properties
Name | Type | Description | Notes
------------ | ------------- | ------------- | -------------
**mesh_id** | **str** | The mesh the points&#39; element indexes refer to, as info.meshes lists it. | 
**window** | [**TimeWindow**](TimeWindow.md) |  | 
**series** | [**List[TimeSeriesRequest]**](TimeSeriesRequest.md) | The series (1 to 64), each a variable and its points; answered in this order. | 
**functions** | [**List[FunctionDefinition]**](FunctionDefinition.md) | Functions defined for this request (at most 50), which a series may name as its variable; absent or empty for none. | [optional] 

## Example

```python
from vcell_client.models.time_series_query import TimeSeriesQuery

# TODO update the JSON string below
json = "{}"
# create an instance of TimeSeriesQuery from a JSON string
time_series_query_instance = TimeSeriesQuery.from_json(json)
# print the JSON string representation of the object
print TimeSeriesQuery.to_json()

# convert the object into a dict
time_series_query_dict = time_series_query_instance.to_dict()
# create an instance of TimeSeriesQuery from a dict
time_series_query_form_dict = time_series_query.from_dict(time_series_query_dict)
```
[[Back to Model list]](../README.md#documentation-for-models) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to README]](../README.md)


