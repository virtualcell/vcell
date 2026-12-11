# PostProcessingTimeSeriesQuery

Image variables of the post-processing results, the pixel indices to read of each (x fastest, then y, then z), and the post-processing times to read: indexes into …/post-processing's times, from fromTimeIndex to toTimeIndex inclusive, every step-th one.

## Properties
Name | Type | Description | Notes
------------ | ------------- | ------------- | -------------
**variables** | **List[str]** | The image variables, 1 to 16. | 
**indices** | **List[List[int]]** | The pixel indices of each variable, one list per variable in its order; at most 65,536 indices in all. | 
**from_time_index** | **int** | The first post-processing time, an index into …/post-processing&#39;s times. | 
**to_time_index** | **int** | The last post-processing time that may be read, inclusive, at or after fromTimeIndex. | 
**step** | **int** | Read every step-th post-processing time from fromTimeIndex; 1 (the default) for all. | [optional] 

## Example

```python
from vcell_client.models.post_processing_time_series_query import PostProcessingTimeSeriesQuery

# TODO update the JSON string below
json = "{}"
# create an instance of PostProcessingTimeSeriesQuery from a JSON string
post_processing_time_series_query_instance = PostProcessingTimeSeriesQuery.from_json(json)
# print the JSON string representation of the object
print PostProcessingTimeSeriesQuery.to_json()

# convert the object into a dict
post_processing_time_series_query_dict = post_processing_time_series_query_instance.to_dict()
# create an instance of PostProcessingTimeSeriesQuery from a dict
post_processing_time_series_query_form_dict = post_processing_time_series_query.from_dict(post_processing_time_series_query_dict)
```
[[Back to Model list]](../README.md#documentation-for-models) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to README]](../README.md)


