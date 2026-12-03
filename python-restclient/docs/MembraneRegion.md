# MembraneRegion

A membrane region: a connected set of membrane elements between two volume regions. The membrane elements table gives each element's region.

## Properties
Name | Type | Description | Notes
------------ | ------------- | ------------- | -------------
**index** | **int** | The region&#39;s index, as the membrane elements table and region variables use it. | 
**membrane** | **str** | The membrane the region belongs to; null when the results do not name their subdomains (results of old VCell versions). | [optional] 
**inside_volume_region** | **int** | The volume region on the solver&#39;s inside of the region. | 
**outside_volume_region** | **int** | The volume region on the solver&#39;s outside of the region. | 
**area** | **float** | The region&#39;s area, in square micrometres (micrometres in 2D). | 

## Example

```python
from vcell_client.models.membrane_region import MembraneRegion

# TODO update the JSON string below
json = "{}"
# create an instance of MembraneRegion from a JSON string
membrane_region_instance = MembraneRegion.from_json(json)
# print the JSON string representation of the object
print MembraneRegion.to_json()

# convert the object into a dict
membrane_region_dict = membrane_region_instance.to_dict()
# create an instance of MembraneRegion from a dict
membrane_region_form_dict = membrane_region.from_dict(membrane_region_dict)
```
[[Back to Model list]](../README.md#documentation-for-models) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to README]](../README.md)


