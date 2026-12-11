# PostProcessingStatistic

One statistic channel of the post-processing results, with its value at each post-processing time.

## Properties
Name | Type | Description | Notes
------------ | ------------- | ------------- | -------------
**name** | **str** | The statistic&#39;s name. | 
**unit** | **str** | Its unit as stored (may be empty); null when none is stored. | [optional] 
**values** | **List[float]** | Its value at each post-processing time, in the order of times (Float64: a number, or \&quot;NaN\&quot;, \&quot;Infinity\&quot;, \&quot;-Infinity\&quot;). | 

## Example

```python
from vcell_client.models.post_processing_statistic import PostProcessingStatistic

# TODO update the JSON string below
json = "{}"
# create an instance of PostProcessingStatistic from a JSON string
post_processing_statistic_instance = PostProcessingStatistic.from_json(json)
# print the JSON string representation of the object
print PostProcessingStatistic.to_json()

# convert the object into a dict
post_processing_statistic_dict = post_processing_statistic_instance.to_dict()
# create an instance of PostProcessingStatistic from a dict
post_processing_statistic_form_dict = post_processing_statistic.from_dict(post_processing_statistic_dict)
```
[[Back to Model list]](../README.md#documentation-for-models) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to README]](../README.md)


