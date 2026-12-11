# ElementRanges

Elements given as ranges of element indexes of the variable's own array, each [start, end] inclusive, in the order given (the order of a sum). Only elements in the variable's own domain are counted.

## Properties
Name | Type | Description | Notes
------------ | ------------- | ------------- | -------------
**kind** | **str** | Always &#39;elements&#39;. | 
**ranges** | **List[List[int]]** | The ranges, each a pair [start, end] with start &lt;&#x3D; end. | 

## Example

```python
from vcell_client.models.element_ranges import ElementRanges

# TODO update the JSON string below
json = "{}"
# create an instance of ElementRanges from a JSON string
element_ranges_instance = ElementRanges.from_json(json)
# print the JSON string representation of the object
print ElementRanges.to_json()

# convert the object into a dict
element_ranges_dict = element_ranges_instance.to_dict()
# create an instance of ElementRanges from a dict
element_ranges_form_dict = element_ranges.from_dict(element_ranges_dict)
```
[[Back to Model list]](../README.md#documentation-for-models) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to README]](../README.md)


