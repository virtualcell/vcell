# AnnouncementEvent

The announcement to all users changed, or was cleared (message null). Sent to every user.

## Properties
Name | Type | Description | Notes
------------ | ------------- | ------------- | -------------
**type** | **str** | Always &#39;announcement&#39;. | 
**event_id** | **str** | The event&#39;s id. | 
**occurred_at** | **datetime** |  | 
**message** | **str** | The new announcement; null when it was cleared. | [optional] 

## Example

```python
from vcell_client.models.announcement_event import AnnouncementEvent

# TODO update the JSON string below
json = "{}"
# create an instance of AnnouncementEvent from a JSON string
announcement_event_instance = AnnouncementEvent.from_json(json)
# print the JSON string representation of the object
print AnnouncementEvent.to_json()

# convert the object into a dict
announcement_event_dict = announcement_event_instance.to_dict()
# create an instance of AnnouncementEvent from a dict
announcement_event_form_dict = announcement_event.from_dict(announcement_event_dict)
```
[[Back to Model list]](../README.md#documentation-for-models) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to README]](../README.md)


