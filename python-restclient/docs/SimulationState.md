# SimulationState

The state of a simulation's latest run, aggregated over its jobs: 'never-ran' when there is no run; otherwise the highest job state in the order dispatched < waiting < queued < running < completed < failed < stopped, except that an end state (completed, failed, stopped) counts as 'running' while another job is still active. A client must accept values it does not know.

## Properties
Name | Type | Description | Notes
------------ | ------------- | ------------- | -------------

[[Back to Model list]](../README.md#documentation-for-models) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to README]](../README.md)


