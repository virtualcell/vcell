# PostProcessingTimeSeries

Post-processing image values at pixels over post-processing times: the times read and one column per variable and pixel index of the query, variables in its order and each variable's indices in theirs.

## Properties
Name | Type | Description | Notes
------------ | ------------- | ------------- | -------------
**time_indexes** | **List[int]** | The post-processing times read, indexes into …/post-processing&#39;s times. | 
**times** | **List[float]** | Those times themselves, in seconds (Float64). | 
**columns** | [**List[PostProcessingTimeSeriesColumn]**](PostProcessingTimeSeriesColumn.md) | One column per variable and pixel index, in the query&#39;s order. | 

## Example

```python
from vcell_client.models.post_processing_time_series import PostProcessingTimeSeries

# TODO update the JSON string below
json = "{}"
# create an instance of PostProcessingTimeSeries from a JSON string
post_processing_time_series_instance = PostProcessingTimeSeries.from_json(json)
# print the JSON string representation of the object
print PostProcessingTimeSeries.to_json()

# convert the object into a dict
post_processing_time_series_dict = post_processing_time_series_instance.to_dict()
# create an instance of PostProcessingTimeSeries from a dict
post_processing_time_series_form_dict = post_processing_time_series.from_dict(post_processing_time_series_dict)
```
[[Back to Model list]](../README.md#documentation-for-models) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to README]](../README.md)


