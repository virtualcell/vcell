# NonSpatialColumn

One column of a non-spatial table: a data column with one value per row, or a function column with its expression (of the data columns only) and no values.

## Properties
Name | Type | Description | Notes
------------ | ------------- | ------------- | -------------
**name** | **str** | The column&#39;s name: &#39;t&#39; (or &#39;TrialNo&#39; for the histogram form of multi-trial stochastic results) first, then the variables and functions. | 
**display_name** | **str** | The name to show for the column. | 
**kind** | [**NonSpatialColumnKind**](NonSpatialColumnKind.md) |  | 
**parameter_name** | **str** | The parameter a sensitivity column is the sensitivity to; null otherwise. | [optional] 
**expression** | **str** | A function column&#39;s expression, in VCell infix syntax, of the data columns only (functions of functions are already substituted); null for a data column. A row where the expression divides by zero or leaves its domain evaluates to NaN. | [optional] 
**values** | **List[float]** | A data column&#39;s values, one per row (Float64: a number, or \&quot;NaN\&quot;, \&quot;Infinity\&quot;, \&quot;-Infinity\&quot;); null for a function column. | [optional] 

## Example

```python
from vcell_client.models.non_spatial_column import NonSpatialColumn

# TODO update the JSON string below
json = "{}"
# create an instance of NonSpatialColumn from a JSON string
non_spatial_column_instance = NonSpatialColumn.from_json(json)
# print the JSON string representation of the object
print NonSpatialColumn.to_json()

# convert the object into a dict
non_spatial_column_dict = non_spatial_column_instance.to_dict()
# create an instance of NonSpatialColumn from a dict
non_spatial_column_form_dict = non_spatial_column.from_dict(non_spatial_column_dict)
```
[[Back to Model list]](../README.md#documentation-for-models) [[Back to API list]](../README.md#documentation-for-api-endpoints) [[Back to README]](../README.md)


