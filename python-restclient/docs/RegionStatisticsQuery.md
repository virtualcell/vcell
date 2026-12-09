# RegionStatisticsQuery

Asks for statistics over regions of one or more variables, per saved time of a window.

## Properties
Name | Type | Description | Notes
------------ | ------------- | ------------- | -------------
**mesh_id** | **str** | The mesh the regions&#39; element indexes refer to, as info.meshes lists it. | 
**window** | [**TimeWindow**](TimeWindow.md) |  | 
**regions** | [**List[RegionStatisticsRequest]**](RegionStatisticsRequest.md) | The regions (1 to 64), each a variable and its elements; answered in this order. | 
**functions** | [**List[FunctionDefinition]**](FunctionDefinition.md) | Functions defined for this request (at most 50), which a region may name as its variable; absent or empty for none. | [optional] 

## Example

```python
from vcell_client.models.region_statistics_query import RegionStatisticsQuery

# TODO update the JSON string below
json = "{}"
# create an instance of RegionStatisticsQuery from a JSON string
region_statistics_query_instance = RegionStatisticsQuery.from_json(json)
# print the JSON string representation of the object
print RegionStatisticsQuery.to_json()

# convert the object into a dict
region_statistics_query_dict = region_statistics_query_instance.to_dict()
# create an instance of RegionStatisticsQuery from a dict
region_statistics_query_form_dict = region_statistics_query.from_dict(region_statistics_query_dict)
```
[[Back to Model list]](../README.md#documentation-for-models) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to README]](../README.md)


