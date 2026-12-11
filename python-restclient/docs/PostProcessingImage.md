# PostProcessingImage

One image variable of the post-processing results: its grid (sizeX by sizeY by sizeZ pixels; values x fastest, then y, then z) and its origin and extent in micrometres.

## Properties
Name | Type | Description | Notes
------------ | ------------- | ------------- | -------------
**name** | **str** | The image variable&#39;s name. | 
**size_x** | **int** | Pixels along x. | 
**size_y** | **int** | Pixels along y. | 
**size_z** | **int** | Pixels along z. | 
**origin_x** | **float** | The origin along x. | 
**origin_y** | **float** | The origin along y. | 
**origin_z** | **float** | The origin along z. | 
**extent_x** | **float** | The extent along x. | 
**extent_y** | **float** | The extent along y. | 
**extent_z** | **float** | The extent along z. | 

## Example

```python
from vcell_client.models.post_processing_image import PostProcessingImage

# TODO update the JSON string below
json = "{}"
# create an instance of PostProcessingImage from a JSON string
post_processing_image_instance = PostProcessingImage.from_json(json)
# print the JSON string representation of the object
print PostProcessingImage.to_json()

# convert the object into a dict
post_processing_image_dict = post_processing_image_instance.to_dict()
# create an instance of PostProcessingImage from a dict
post_processing_image_form_dict = post_processing_image.from_dict(post_processing_image_dict)
```
[[Back to Model list]](../README.md#documentation-for-models) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to README]](../README.md)


