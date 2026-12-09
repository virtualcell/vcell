# FenicsSamplesQuery

Some values of some arrays of a FEniCSx results bundle: for each array, at each row, the values at the indices (desktop transport: the bundle's layout is the solver's, not a stable contract).

## Properties
Name | Type | Description | Notes
------------ | ------------- | ------------- | -------------
**arrays** | **List[str]** | 1 to 16 array paths relative to the bundle, all with the same row length. | 
**indices** | **List[int]** | 1 to 65,536 indices within a row, strictly increasing. | 
**rows** | **List[int]** | 1 to 1,000 rows of the arrays. | 

## Example

```python
from vcell_client.models.fenics_samples_query import FenicsSamplesQuery

# TODO update the JSON string below
json = "{}"
# create an instance of FenicsSamplesQuery from a JSON string
fenics_samples_query_instance = FenicsSamplesQuery.from_json(json)
# print the JSON string representation of the object
print FenicsSamplesQuery.to_json()

# convert the object into a dict
fenics_samples_query_dict = fenics_samples_query_instance.to_dict()
# create an instance of FenicsSamplesQuery from a dict
fenics_samples_query_form_dict = fenics_samples_query.from_dict(fenics_samples_query_dict)
```
[[Back to Model list]](../README.md#documentation-for-models) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to README]](../README.md)


