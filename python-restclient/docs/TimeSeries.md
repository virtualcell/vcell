# TimeSeries

Time series: the saved times read and, per series of the query, in its order, the values at its points.

## Properties
Name | Type | Description | Notes
------------ | ------------- | ------------- | -------------
**mesh_id** | **str** | The mesh the points refer to. | 
**time_indexes** | **List[int]** | The saved times read, indexes into info.times. | 
**times** | **List[float]** | Those saved times themselves, in seconds (Float64). | 
**series** | [**List[TimeSeriesValues]**](TimeSeriesValues.md) | One per series of the query, in its order. | 

## Example

```python
from vcell_client.models.time_series import TimeSeries

# TODO update the JSON string below
json = "{}"
# create an instance of TimeSeries from a JSON string
time_series_instance = TimeSeries.from_json(json)
# print the JSON string representation of the object
print TimeSeries.to_json()

# convert the object into a dict
time_series_dict = time_series_instance.to_dict()
# create an instance of TimeSeries from a dict
time_series_form_dict = time_series.from_dict(time_series_dict)
```
[[Back to Model list]](../README.md#documentation-for-models) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to README]](../README.md)


