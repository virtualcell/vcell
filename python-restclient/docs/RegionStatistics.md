# RegionStatistics

Region statistics: the saved times read and, per region of the query, in its order, its statistics at each of those times.

## Properties
Name | Type | Description | Notes
------------ | ------------- | ------------- | -------------
**mesh_id** | **str** | The mesh the regions refer to. | 
**time_indexes** | **List[int]** | The saved times read, indexes into info.times. | 
**times** | **List[float]** | Those saved times themselves, in seconds (Float64). | 
**regions** | [**List[RegionStatisticsValues]**](RegionStatisticsValues.md) | One per region of the query, in its order. | 

## Example

```python
from vcell_client.models.region_statistics import RegionStatistics

# TODO update the JSON string below
json = "{}"
# create an instance of RegionStatistics from a JSON string
region_statistics_instance = RegionStatistics.from_json(json)
# print the JSON string representation of the object
print RegionStatistics.to_json()

# convert the object into a dict
region_statistics_dict = region_statistics_instance.to_dict()
# create an instance of RegionStatistics from a dict
region_statistics_form_dict = region_statistics.from_dict(region_statistics_dict)
```
[[Back to Model list]](../README.md#documentation-for-models) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to README]](../README.md)


