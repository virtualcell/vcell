# FenicsLocatedSamples

Points located in a moving FEniCSx mesh row by row, for a prefix of the rows asked for (ask again for the rest), with the located cells' vertices, their positions and the arrays' values there.

## Properties
Name | Type | Description | Notes
------------ | ------------- | ------------- | -------------
**rows** | **List[int]** | The rows answered: a prefix of the rows asked for. | 
**cells** | **List[List[int]]** | cells[row][point]: the cell holding the point, -1 outside. | 
**cell_vertices** | **List[List[List[int]]]** | cellVertices[row][point]: that cell&#39;s vertices, empty outside. | 
**cell_types** | **List[List[int]]** | cellTypes[row][point]: that cell&#39;s VTK type, -1 outside. | 
**snapped** | **List[List[float]]** | snapped[row]: empty when no point of the row was moved; else x, y, z per point where the snap moved it, NaN where it did not (Float64). | 
**vertices** | **List[List[int]]** | vertices[row]: the located cells&#39; vertices, strictly increasing. | 
**coords** | **List[List[float]]** | coords[row]: x, y, z of each of vertices[row] in that row&#39;s mesh (Float64). | 
**coords_written** | **List[bool]** | coordsWritten[row]: false where the row&#39;s point positions are not written yet. | 
**values** | **List[List[List[float]]]** | values[array][row][i]: the array&#39;s value at vertices[row][i] (Float64). | 
**written** | **List[List[bool]]** | written[array][row]: false where the row is not written yet. | 

## Example

```python
from vcell_client.models.fenics_located_samples import FenicsLocatedSamples

# TODO update the JSON string below
json = "{}"
# create an instance of FenicsLocatedSamples from a JSON string
fenics_located_samples_instance = FenicsLocatedSamples.from_json(json)
# print the JSON string representation of the object
print FenicsLocatedSamples.to_json()

# convert the object into a dict
fenics_located_samples_dict = fenics_located_samples_instance.to_dict()
# create an instance of FenicsLocatedSamples from a dict
fenics_located_samples_form_dict = fenics_located_samples.from_dict(fenics_located_samples_dict)
```
[[Back to Model list]](../README.md#documentation-for-models) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to README]](../README.md)


