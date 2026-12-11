# ExportRendering

How images are drawn: one display per variable, mirroring, outline thickness, scales, the mesh mode, whether variables are overlaid, and whether particles are drawn.

## Properties
Name | Type | Description | Notes
------------ | ------------- | ------------- | -------------
**displays** | [**List[ExportDisplay]**](ExportDisplay.md) | One per variable, in the order of &#39;variables&#39;. | 
**mirroring** | [**ExportMirroring**](ExportMirroring.md) |  | 
**outline_thickness** | **int** | The outline thickness of volume variables at membranes, in pixels. | 
**image_scale** | **int** | Pixels per mesh element. | 
**membrane_scale** | **int** | The membranes&#39; drawing scale; 0 when no membrane variable is drawn. | 
**mesh_mode** | [**ExportMeshMode**](ExportMeshMode.md) |  | 
**overlay** | **bool** | Whether all variables are drawn into one image. | 
**particle_mode** | [**ExportParticleMode**](ExportParticleMode.md) |  | 

## Example

```python
from vcell_client.models.export_rendering import ExportRendering

# TODO update the JSON string below
json = "{}"
# create an instance of ExportRendering from a JSON string
export_rendering_instance = ExportRendering.from_json(json)
# print the JSON string representation of the object
print ExportRendering.to_json()

# convert the object into a dict
export_rendering_dict = export_rendering_instance.to_dict()
# create an instance of ExportRendering from a dict
export_rendering_form_dict = export_rendering.from_dict(export_rendering_dict)
```
[[Back to Model list]](../README.md#documentation-for-models) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to README]](../README.md)


