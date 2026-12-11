# PostProcessingInfo

The post-processing results of a job: the post-processing times, each statistic with its value at every one of them, and each image variable's grid. Read an image's values at …/post-processing/images/{variable}?timeIndex= (an index into these times, which can differ from info.times).

## Properties
Name | Type | Description | Notes
------------ | ------------- | ------------- | -------------
**post_processing_version** | **str** | Opaque version of the post-processing results; changes whenever they do. Also sent as the response&#39;s ETag. | 
**times** | **List[float]** | The post-processing times, in seconds (Float64), in the order stored. | 
**statistics** | [**List[PostProcessingStatistic]**](PostProcessingStatistic.md) | The statistic channels, in the order stored. | 
**images** | [**List[PostProcessingImage]**](PostProcessingImage.md) | The image variables, in the order stored. | 

## Example

```python
from vcell_client.models.post_processing_info import PostProcessingInfo

# TODO update the JSON string below
json = "{}"
# create an instance of PostProcessingInfo from a JSON string
post_processing_info_instance = PostProcessingInfo.from_json(json)
# print the JSON string representation of the object
print PostProcessingInfo.to_json()

# convert the object into a dict
post_processing_info_dict = post_processing_info_instance.to_dict()
# create an instance of PostProcessingInfo from a dict
post_processing_info_form_dict = post_processing_info.from_dict(post_processing_info_dict)
```
[[Back to Model list]](../README.md#documentation-for-models) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to README]](../README.md)


