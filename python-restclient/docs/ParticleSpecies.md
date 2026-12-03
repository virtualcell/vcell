# ParticleSpecies

The particles of one species: each position is [x, y, z] in micrometres (Float64), in the order the results store them.

## Properties
Name | Type | Description | Notes
------------ | ------------- | ------------- | -------------
**name** | **str** | The species&#39; name. | 
**count** | **int** | The number of particles: the length of positions. | 
**positions** | **List[List[float]]** | The positions, [[x, y, z], …] (each a Float64: a number, or \&quot;NaN\&quot;, \&quot;Infinity\&quot;, \&quot;-Infinity\&quot;). | 

## Example

```python
from vcell_client.models.particle_species import ParticleSpecies

# TODO update the JSON string below
json = "{}"
# create an instance of ParticleSpecies from a JSON string
particle_species_instance = ParticleSpecies.from_json(json)
# print the JSON string representation of the object
print ParticleSpecies.to_json()

# convert the object into a dict
particle_species_dict = particle_species_instance.to_dict()
# create an instance of ParticleSpecies from a dict
particle_species_form_dict = particle_species.from_dict(particle_species_dict)
```
[[Back to Model list]](../README.md#documentation-for-models) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to README]](../README.md)


