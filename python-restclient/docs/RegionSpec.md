# RegionSpec

The elements statistics are computed over: branch on 'kind'. Today only 'elements' (ranges of element indexes); other kinds may be added.

## Properties
Name | Type | Description | Notes
------------ | ------------- | ------------- | -------------
**kind** | **str** | Always &#39;elements&#39;. | 
**ranges** | **List[List[int]]** | The ranges, each a pair [start, end] with start &lt;&#x3D; end. | 

## Example

```python
from vcell_client.models.region_spec import RegionSpec

# TODO update the JSON string below
json = "{}"
# create an instance of RegionSpec from a JSON string
region_spec_instance = RegionSpec.from_json(json)
# print the JSON string representation of the object
print RegionSpec.to_json()

# convert the object into a dict
region_spec_dict = region_spec_instance.to_dict()
# create an instance of RegionSpec from a dict
region_spec_form_dict = region_spec.from_dict(region_spec_dict)
```
[[Back to Model list]](../README.md#documentation-for-models) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to README]](../README.md)


