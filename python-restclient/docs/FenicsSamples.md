# FenicsSamples

Values of some arrays of a FEniCSx results bundle at some indices, for a prefix of the rows asked for (ask again for the rest).

## Properties
Name | Type | Description | Notes
------------ | ------------- | ------------- | -------------
**rows** | **List[int]** | The rows answered: a prefix of the rows asked for. | 
**values** | **List[List[List[float]]]** | values[array][row][index]: an unwritten row holds the array&#39;s fill value (Float64). | 
**written** | **List[List[bool]]** | written[array][row]: false where the row is not written yet (a running solver). | 

## Example

```python
from vcell_client.models.fenics_samples import FenicsSamples

# TODO update the JSON string below
json = "{}"
# create an instance of FenicsSamples from a JSON string
fenics_samples_instance = FenicsSamples.from_json(json)
# print the JSON string representation of the object
print FenicsSamples.to_json()

# convert the object into a dict
fenics_samples_dict = fenics_samples_instance.to_dict()
# create an instance of FenicsSamples from a dict
fenics_samples_form_dict = fenics_samples.from_dict(fenics_samples_dict)
```
[[Back to Model list]](../README.md#documentation-for-models) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to README]](../README.md)


