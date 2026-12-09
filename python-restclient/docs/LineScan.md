# LineScan

The values of a line scan: one per sample of the query, in its order. NaN and infinities are the strings \"NaN\", \"Infinity\", \"-Infinity\".

## Properties
Name | Type | Description | Notes
------------ | ------------- | ------------- | -------------
**variable** | **str** | The variable. | 
**kind** | [**VariableKind**](VariableKind.md) |  | 
**time_index** | **int** | The saved time read, an index into info.times. | 
**time** | **float** | That saved time itself, in seconds. | 
**values** | **List[float]** | One value per sample (Float64). | 

## Example

```python
from vcell_client.models.line_scan import LineScan

# TODO update the JSON string below
json = "{}"
# create an instance of LineScan from a JSON string
line_scan_instance = LineScan.from_json(json)
# print the JSON string representation of the object
print LineScan.to_json()

# convert the object into a dict
line_scan_dict = line_scan_instance.to_dict()
# create an instance of LineScan from a dict
line_scan_form_dict = line_scan.from_dict(line_scan_dict)
```
[[Back to Model list]](../README.md#documentation-for-models) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to README]](../README.md)


