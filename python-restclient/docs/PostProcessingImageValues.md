# PostProcessingImageValues

The values of a post-processing image at one post-processing time: one per pixel of its grid, x fastest, then y, then z (see the image's sizes in …/post-processing). NaN and infinities are the strings \"NaN\", \"Infinity\", \"-Infinity\".

## Properties
Name | Type | Description | Notes
------------ | ------------- | ------------- | -------------
**variable** | **str** | The image variable&#39;s name. | 
**time_index** | **int** | The post-processing time, an index into …/post-processing&#39;s times. | 
**time** | **float** | The post-processing time itself, in seconds. | 
**values_version** | **str** | Opaque version of these values; changes whenever they do. Also sent as the response&#39;s ETag. | 
**values** | **List[float]** | The values (Float64). | 

## Example

```python
from vcell_client.models.post_processing_image_values import PostProcessingImageValues

# TODO update the JSON string below
json = "{}"
# create an instance of PostProcessingImageValues from a JSON string
post_processing_image_values_instance = PostProcessingImageValues.from_json(json)
# print the JSON string representation of the object
print PostProcessingImageValues.to_json()

# convert the object into a dict
post_processing_image_values_dict = post_processing_image_values_instance.to_dict()
# create an instance of PostProcessingImageValues from a dict
post_processing_image_values_form_dict = post_processing_image_values.from_dict(post_processing_image_values_dict)
```
[[Back to Model list]](../README.md#documentation-for-models) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to README]](../README.md)


