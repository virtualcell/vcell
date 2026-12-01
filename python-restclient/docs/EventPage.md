# EventPage

One poll of the event log, oldest first. Poll again with 'after' set to 'nextCursor'; every response has one, even when it has no events.

## Properties
Name | Type | Description | Notes
------------ | ------------- | ------------- | -------------
**items** | [**List[Event]**](Event.md) | The events since the cursor, oldest first; an empty list when there are none. | 
**next_cursor** | **str** | Opaque cursor to pass as &#39;after&#39; in the next poll. | 
**has_more** | **bool** | True when more events are waiting: poll again at once. | 

## Example

```python
from vcell_client.models.event_page import EventPage

# TODO update the JSON string below
json = "{}"
# create an instance of EventPage from a JSON string
event_page_instance = EventPage.from_json(json)
# print the JSON string representation of the object
print EventPage.to_json()

# convert the object into a dict
event_page_dict = event_page_instance.to_dict()
# create an instance of EventPage from a dict
event_page_form_dict = event_page.from_dict(event_page_dict)
```
[[Back to Model list]](../README.md#documentation-for-models) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to README]](../README.md)


