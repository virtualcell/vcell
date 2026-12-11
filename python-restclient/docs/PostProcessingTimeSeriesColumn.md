# PostProcessingTimeSeriesColumn

A post-processing image variable's values at one pixel, one per time read.

## Properties
Name | Type | Description | Notes
------------ | ------------- | ------------- | -------------
**variable** | **str** | The image variable. | 
**index** | **int** | The pixel index (x fastest, then y, then z). | 
**values** | **List[float]** | The values, one per time read (Float64). | 

## Example

```python
from vcell_client.models.post_processing_time_series_column import PostProcessingTimeSeriesColumn

# TODO update the JSON string below
json = "{}"
# create an instance of PostProcessingTimeSeriesColumn from a JSON string
post_processing_time_series_column_instance = PostProcessingTimeSeriesColumn.from_json(json)
# print the JSON string representation of the object
print PostProcessingTimeSeriesColumn.to_json()

# convert the object into a dict
post_processing_time_series_column_dict = post_processing_time_series_column_instance.to_dict()
# create an instance of PostProcessingTimeSeriesColumn from a dict
post_processing_time_series_column_form_dict = post_processing_time_series_column.from_dict(post_processing_time_series_column_dict)
```
[[Back to Model list]](../README.md#documentation-for-models) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to README]](../README.md)


