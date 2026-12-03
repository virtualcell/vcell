# Particles

The positions of the particles at one saved time, per species.

## Properties
Name | Type | Description | Notes
------------ | ------------- | ------------- | -------------
**time_index** | **int** | The saved time, an index into the dataset&#39;s times. | 
**time** | **float** | The saved time itself, in seconds. | 
**species** | [**List[ParticleSpecies]**](ParticleSpecies.md) | The species with particles at that time, by name. | 

## Example

```python
from vcell_client.models.particles import Particles

# TODO update the JSON string below
json = "{}"
# create an instance of Particles from a JSON string
particles_instance = Particles.from_json(json)
# print the JSON string representation of the object
print Particles.to_json()

# convert the object into a dict
particles_dict = particles_instance.to_dict()
# create an instance of Particles from a dict
particles_form_dict = particles.from_dict(particles_dict)
```
[[Back to Model list]](../README.md#documentation-for-models) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to README]](../README.md)


