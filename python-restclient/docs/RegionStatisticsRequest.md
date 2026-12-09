# RegionStatisticsRequest

One region: a variable, stored function or function of the query, and its elements.

## Properties
Name | Type | Description | Notes
------------ | ------------- | ------------- | -------------
**variable** | **str** | The variable, a function stored with the results, or one of the query&#39;s functions. | 
**region** | [**RegionSpec**](RegionSpec.md) |  | 

## Example

```python
from vcell_client.models.region_statistics_request import RegionStatisticsRequest

# TODO update the JSON string below
json = "{}"
# create an instance of RegionStatisticsRequest from a JSON string
region_statistics_request_instance = RegionStatisticsRequest.from_json(json)
# print the JSON string representation of the object
print RegionStatisticsRequest.to_json()

# convert the object into a dict
region_statistics_request_dict = region_statistics_request_instance.to_dict()
# create an instance of RegionStatisticsRequest from a dict
region_statistics_request_form_dict = region_statistics_request.from_dict(region_statistics_request_dict)
```
[[Back to Model list]](../README.md#documentation-for-models) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to README]](../README.md)


