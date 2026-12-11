# TableSimulation

A simulation of a CSV or HDF5 export: the jobs read, and optional header text.

## Properties
Name | Type | Description | Notes
------------ | ------------- | ------------- | -------------
**simulation_id** | **str** | The simulation&#39;s id. | 
**job_indexes** | **List[int]** | The jobs read, at least one. With several simulations every entry lists the same jobs. | 
**name** | **str** | Header text: the simulation&#39;s name. | [optional] 
**scan_constant_names** | **List[str]** | Header text: the scan&#39;s constant names. | [optional] 
**scan_constant_values** | **List[List[str]]** | Header text: per entry of jobIndexes, the values of the scan constants. | [optional] 

## Example

```python
from vcell_client.models.table_simulation import TableSimulation

# TODO update the JSON string below
json = "{}"
# create an instance of TableSimulation from a JSON string
table_simulation_instance = TableSimulation.from_json(json)
# print the JSON string representation of the object
print TableSimulation.to_json()

# convert the object into a dict
table_simulation_dict = table_simulation_instance.to_dict()
# create an instance of TableSimulation from a dict
table_simulation_form_dict = table_simulation.from_dict(table_simulation_dict)
```
[[Back to Model list]](../README.md#documentation-for-models) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to README]](../README.md)


