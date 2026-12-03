# omex-census

Measures how much of an OMEX corpus fits the subset of SED-ML (and SBML) that VCell could
**convert into VCML documents**, instead of interpreting the SED-ML at run time. It answers
"what would we lose by converting?" with counts, before any converter exists.

## What it judges

Each SED-ML output is treated as one end-to-end path:
output ← data generators ← tasks ← models and simulations. Every element on a path gets
findings, and the path takes the worst one:

| Severity | Meaning | Examples |
|---|---|---|
| `OK` | Converts as-is | `task`, `uniformTimeCourse`, uniform/vector/functional ranges, nested repeated tasks with reset, `changeAttribute`, `computeChange`, generic KiSAO "ODE solver" |
| `TUNE` | Converts; only solver tuning changes | KiSAO id VCell substitutes (LSODA → CVODE), algorithm parameters VCell has no setting for |
| `APPROX` | Converts with a recorded loss | `addXML`/`removeXML`/`changeXML` applied directly to the model, `outputStartTime` ≠ `initialTime`, non-zero `initialTime`, repeats with no changes, functional ranges that read model values, SBML fast reactions, plot3D |
| `BLOCK` | Not expressible in VCML | `steadyState`, `resetModel=false`, repeated tasks over several distinct sub-tasks, data ranges, parameter estimation, VCML MathModel, CellML, remote sources, SBML delay / algebraic rules / conversion factors / variable compartments / required packages |

The archive verdict summarizes its paths: `FULL`, `FULL_SOLVER_TUNING_ONLY`, `FULL_WITH_LOSS`,
`PARTIAL` (some paths blocked), `NONE`, or `NO_SEDML`.

The KiSAO ids VCell supports are read from `SolverDescription.java`, `ErrorTolerance.java` and
`TimeStep.java` in this checkout, so the census follows the code.

## Limits

It is **structural**: it reads SED-ML and model XML only. Failures that appear only when VCell
generates math or runs a solver (non-integer stochastic amounts, solver failures, SBML that
fails to import) are invisible to it. `summary` cross-checks against the known CLI outcomes in
`vcell-cli/src/main/resources/test_cases.ndjson` so you can see those.

## Usage

```bash
R=vcell-cli/src/test/resources
python3 -I tools/omex-census/omex_census.py scan /tmp/census.ndjson \
    VCELL_QUANT_OMEX=$R/OmexWithThirdPartyResults VCELL_BIOMD=$R/bsts-omex/misc-projects \
    VCELL_BSTS_SBML_CORE=$R/bsts-omex/sbml-core VCELL_BSTS_SYNTHS=$R/bsts-omex/synths \
    VCELL_SPATIAL=$R/spatial SYSBIO_BIOMD=/path/to/Sys-Bio-Models/omex_files
```

```bash
python3 -I tools/omex-census/omex_census.py summary /tmp/census.ndjson
```

Collection names match `OmexTestingDatabase.TestCollection`, which is how known statuses are
attached. The output is one JSON record per archive, with each path's findings.

## Result on 2026-11-30 (1,181 archives)

| Verdict | Archives |
|---|---|
| FULL | 617 |
| FULL_SOLVER_TUNING_ONLY | 461 |
| FULL_WITH_LOSS | 41 |
| PARTIAL | 3 |
| NONE | 40 |
| NO_SEDML | 19 |

Every `NONE` archive is a known CLI failure with the same cause (steady state, delay, variable
compartments). No archive that passes today falls outside the subset. **No archive in either
corpus references VCML from its SED-ML**, so VCML-sourced archives need to be generated to cover
that side.
