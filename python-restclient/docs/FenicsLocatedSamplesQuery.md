# FenicsLocatedSamplesQuery

Lab-frame points to locate in a moving FEniCSx mesh row by row, with the values of some arrays there (desktop transport: the bundle's layout is the solver's, not a stable contract).

## Properties
Name | Type | Description | Notes
------------ | ------------- | ------------- | -------------
**mesh_path** | **str** | The segment&#39;s VTU mesh, relative to the bundle. | 
**coords_path** | **str** | The segment&#39;s point positions array, relative to the bundle. | 
**arrays** | **List[str]** | 0 to 16 array paths relative to the bundle, one value per mesh point. | 
**points** | **List[float]** | x, y, z of each point, flat: 1 to 4,096 points, finite numbers. | 
**snap** | **bool** | Move a point that falls outside the mesh onto it; false when absent. | [optional] 
**rows** | **List[int]** | 1 to 1,000 rows of the arrays. | 

## Example

```python
from vcell_client.models.fenics_located_samples_query import FenicsLocatedSamplesQuery

# TODO update the JSON string below
json = "{}"
# create an instance of FenicsLocatedSamplesQuery from a JSON string
fenics_located_samples_query_instance = FenicsLocatedSamplesQuery.from_json(json)
# print the JSON string representation of the object
print FenicsLocatedSamplesQuery.to_json()

# convert the object into a dict
fenics_located_samples_query_dict = fenics_located_samples_query_instance.to_dict()
# create an instance of FenicsLocatedSamplesQuery from a dict
fenics_located_samples_query_form_dict = fenics_located_samples_query.from_dict(fenics_located_samples_query_dict)
```
[[Back to Model list]](../README.md#documentation-for-models) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to README]](../README.md)


