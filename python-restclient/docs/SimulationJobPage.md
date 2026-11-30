# SimulationJobPage

One page of a job query, newest first. Pass 'nextCursor' as 'cursor' to read the next page; it is null on the last page.

## Properties
Name | Type | Description | Notes
------------ | ------------- | ------------- | -------------
**items** | [**List[SimulationJobSummary]**](SimulationJobSummary.md) | The jobs on this page; an empty list when none match. | 
**next_cursor** | **str** | Opaque cursor of the next page; null on the last page. | [optional] 

## Example

```python
from vcell_client.models.simulation_job_page import SimulationJobPage

# TODO update the JSON string below
json = "{}"
# create an instance of SimulationJobPage from a JSON string
simulation_job_page_instance = SimulationJobPage.from_json(json)
# print the JSON string representation of the object
print SimulationJobPage.to_json()

# convert the object into a dict
simulation_job_page_dict = simulation_job_page_instance.to_dict()
# create an instance of SimulationJobPage from a dict
simulation_job_page_form_dict = simulation_job_page.from_dict(simulation_job_page_dict)
```
[[Back to Model list]](../README.md#documentation-for-models) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to README]](../README.md)


