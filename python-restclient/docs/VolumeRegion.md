# VolumeRegion

A volume region: a connected set of volume elements in one compartment subdomain. The volume elements table gives each element's region.

## Properties
Name | Type | Description | Notes
------------ | ------------- | ------------- | -------------
**index** | **int** | The region&#39;s index, as the volume elements table and region variables use it. | 
**subdomain** | **str** | The compartment subdomain the region belongs to; null when the results do not name their subdomains (results of old VCell versions). | [optional] 
**volume** | **float** | The region&#39;s volume, in cubic micrometres (square micrometres in 2D). | 
**subdomain_handle** | **int** | The compartment subdomain&#39;s handle: the number VCell&#39;s math gives it, also in the mesh&#39;s subdomains. | 

## Example

```python
from vcell_client.models.volume_region import VolumeRegion

# TODO update the JSON string below
json = "{}"
# create an instance of VolumeRegion from a JSON string
volume_region_instance = VolumeRegion.from_json(json)
# print the JSON string representation of the object
print VolumeRegion.to_json()

# convert the object into a dict
volume_region_dict = volume_region_instance.to_dict()
# create an instance of VolumeRegion from a dict
volume_region_form_dict = volume_region.from_dict(volume_region_dict)
```
[[Back to Model list]](../README.md#documentation-for-models) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to README]](../README.md)


