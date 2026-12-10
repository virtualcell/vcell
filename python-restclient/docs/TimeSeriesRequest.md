# TimeSeriesRequest

One series: a variable, stored function or function of the query, and its points.

## Properties
Name | Type | Description | Notes
------------ | ------------- | ------------- | -------------
**variable** | **str** | The variable, a function stored with the results, or one of the query&#39;s functions. | 
**points** | [**PointSpec**](PointSpec.md) |  | 

## Example

```python
from vcell_client.models.time_series_request import TimeSeriesRequest

# TODO update the JSON string below
json = "{}"
# create an instance of TimeSeriesRequest from a JSON string
time_series_request_instance = TimeSeriesRequest.from_json(json)
# print the JSON string representation of the object
print TimeSeriesRequest.to_json()

# convert the object into a dict
time_series_request_dict = time_series_request_instance.to_dict()
# create an instance of TimeSeriesRequest from a dict
time_series_request_form_dict = time_series_request.from_dict(time_series_request_dict)
```
[[Back to Model list]](../README.md#documentation-for-models) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to README]](../README.md)


