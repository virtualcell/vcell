# ErrorReport

An error report for the VCell team, as the VCell desktop sends it when the user agrees to report an error. Delivered to VCell support by email. Every field is optional, but a report must have at least one.

## Properties
Name | Type | Description | Notes
------------ | ------------- | ------------- | -------------
**user_name** | **str** | The VCell user name the client says it is signed in as; absent when it is not signed in. Not verified by the server. | [optional] 
**user_message** | **str** | What the user wrote about the error. | [optional] 
**exception_message** | **str** | The exception: its type and message. | [optional] 
**stack_trace** | **str** | The exception&#39;s stack trace. | [optional] 
**software_version** | **str** | The client&#39;s VCell software version. | [optional] 
**platform** | **str** | The client&#39;s Java and operating system. | [optional] 
**report_version** | **int** | The report&#39;s layout: absent or 1, the client log is in exceptionMessage and at the head of stackTrace; 2, each part has its own field. | [optional] 
**model_info** | **str** | Layout 2: the model the user was working on. | [optional] 
**client_log** | **str** | Layout 2: the client&#39;s recent log. | [optional] 
**user_events** | **str** | Layout 2: the user&#39;s recorded actions before the error. | [optional] 

## Example

```python
from vcell_client.models.error_report import ErrorReport

# TODO update the JSON string below
json = "{}"
# create an instance of ErrorReport from a JSON string
error_report_instance = ErrorReport.from_json(json)
# print the JSON string representation of the object
print ErrorReport.to_json()

# convert the object into a dict
error_report_dict = error_report_instance.to_dict()
# create an instance of ErrorReport from a dict
error_report_form_dict = error_report.from_dict(error_report_dict)
```
[[Back to Model list]](../README.md#documentation-for-models) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to README]](../README.md)


