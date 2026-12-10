# TimeSeriesValues

The values of one series: for each point in the query's order, its values at each time read (point-major: the value of point p at the answer's t-th time is values[p * times.length + t]). NaN and infinities are the strings \"NaN\", \"Infinity\", \"-Infinity\".

## Properties
Name | Type | Description | Notes
------------ | ------------- | ------------- | -------------
**variable** | **str** | The series&#39; variable. | 
**kind** | [**VariableKind**](VariableKind.md) |  | 
**point_count** | **int** | The number of points. | 
**values** | **List[float]** | pointCount times the number of times read values (Float64), point-major. | 

## Example

```python
from vcell_client.models.time_series_values import TimeSeriesValues

# TODO update the JSON string below
json = "{}"
# create an instance of TimeSeriesValues from a JSON string
time_series_values_instance = TimeSeriesValues.from_json(json)
# print the JSON string representation of the object
print TimeSeriesValues.to_json()

# convert the object into a dict
time_series_values_dict = time_series_values_instance.to_dict()
# create an instance of TimeSeriesValues from a dict
time_series_values_form_dict = time_series_values.from_dict(time_series_values_dict)
```
[[Back to Model list]](../README.md#documentation-for-models) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to README]](../README.md)


