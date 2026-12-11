# PointSpec

Where a time series is read: branch on 'kind'. Today only 'indices' (element indexes of the variable's own array); other kinds may be added.

## Properties
Name | Type | Description | Notes
------------ | ------------- | ------------- | -------------
**kind** | **str** | Always &#39;indices&#39;. | 
**indices** | **List[int]** | The element indexes, in the order the answer gives their values; for a point variable, 0: the point&#39;s single value. | 
**crossing_membrane_indices** | **List[int]** | For a volume variable only: per index, the membrane element the point sits on, whose side&#39;s value is read there instead of the voxel&#39;s, or -1 for none. Absent for none. | [optional] 

## Example

```python
from vcell_client.models.point_spec import PointSpec

# TODO update the JSON string below
json = "{}"
# create an instance of PointSpec from a JSON string
point_spec_instance = PointSpec.from_json(json)
# print the JSON string representation of the object
print PointSpec.to_json()

# convert the object into a dict
point_spec_dict = point_spec_instance.to_dict()
# create an instance of PointSpec from a dict
point_spec_form_dict = point_spec.from_dict(point_spec_dict)
```
[[Back to Model list]](../README.md#documentation-for-models) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to README]](../README.md)


