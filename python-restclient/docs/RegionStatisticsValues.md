# RegionStatisticsValues

The statistics of one region at each time read, over the region's elements in the variable's own domain, weighted by element volume (volume variables) or membrane element area (membrane variables). A NaN value makes the statistics of its time NaN, min and max included. weightedMean, integral and regionSize are absent when the mesh lacks an element's area. A region with no element in the domain has min Infinity, max -Infinity, mean and weightedMean NaN, sum, integral and regionSize 0.

## Properties
Name | Type | Description | Notes
------------ | ------------- | ------------- | -------------
**variable** | **str** | The region&#39;s variable. | 
**kind** | [**VariableKind**](VariableKind.md) |  | 
**count** | **int** | The region&#39;s elements in the variable&#39;s own domain: those counted. | 
**missing_count** | **int** | The region&#39;s elements outside the variable&#39;s own domain: skipped. | 
**region_size** | **float** |  | [optional] 
**min** | **List[float]** | Per time read: the smallest value (Float64). | 
**max** | **List[float]** | Per time read: the largest value (Float64). | 
**mean** | **List[float]** | Per time read: the mean, unweighted (Float64). | 
**weighted_mean** | **List[float]** | Per time read: the mean weighted by volume or area (Float64); absent when weights are unavailable. | [optional] 
**sum** | **List[float]** | Per time read: the sum of the values (Float64). | 
**integral** | **List[float]** | Per time read: the sum of value times volume or area, about the total amount (Float64); absent when weights are unavailable. | [optional] 

## Example

```python
from vcell_client.models.region_statistics_values import RegionStatisticsValues

# TODO update the JSON string below
json = "{}"
# create an instance of RegionStatisticsValues from a JSON string
region_statistics_values_instance = RegionStatisticsValues.from_json(json)
# print the JSON string representation of the object
print RegionStatisticsValues.to_json()

# convert the object into a dict
region_statistics_values_dict = region_statistics_values_instance.to_dict()
# create an instance of RegionStatisticsValues from a dict
region_statistics_values_form_dict = region_statistics_values.from_dict(region_statistics_values_dict)
```
[[Back to Model list]](../README.md#documentation-for-models) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to README]](../README.md)


