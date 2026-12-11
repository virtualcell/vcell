# TimeWindow

The saved times to read: indexes into the dataset's info.times, from fromTimeIndex to toTimeIndex inclusive, every 'every'-th one (fromTimeIndex, fromTimeIndex + every, ... up to toTimeIndex).

## Properties
Name | Type | Description | Notes
------------ | ------------- | ------------- | -------------
**from_time_index** | **int** | The first saved time, an index into info.times. | 
**to_time_index** | **int** | The last saved time that may be read, inclusive, at or after fromTimeIndex. | 
**every** | **int** | Read every every-th saved time from fromTimeIndex; 1 (the default) for all. | [optional] 

## Example

```python
from vcell_client.models.time_window import TimeWindow

# TODO update the JSON string below
json = "{}"
# create an instance of TimeWindow from a JSON string
time_window_instance = TimeWindow.from_json(json)
# print the JSON string representation of the object
print TimeWindow.to_json()

# convert the object into a dict
time_window_dict = time_window_instance.to_dict()
# create an instance of TimeWindow from a dict
time_window_form_dict = time_window.from_dict(time_window_dict)
```
[[Back to Model list]](../README.md#documentation-for-models) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to README]](../README.md)


