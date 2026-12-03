# ElementCenters

Where a volume element lies. 'nodes': element i of an axis is at origin + i * extent / (N - 1), the first element on the origin and the last on origin + extent (VCell's finite volume solvers); 'cell-centers': element i is at origin + (i + 0.5) * extent / N (the moving boundary solver). On an axis with one element, the element is at origin + extent / 2. A client must accept values it does not know.

## Properties
Name | Type | Description | Notes
------------ | ------------- | ------------- | -------------

[[Back to Model list]](../README.md#documentation-for-models) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to README]](../README.md)


