# Desktop installers (install4j)

`VCell.install4j` is the install4j project for the desktop client installers. It is compiled inside the
`vcell-clientgen` image (`docker/build/Dockerfile-clientgen-dev`) by `build_installers.sh`, which passes the
site's values to `install4jc` as compiler variables (`-D name=value,...`). The CD-sites workflow
(`.github/workflows/site_deploy.yml`) runs that image through `docker/swarm/generate_installers.sh`, which reads
the values from the site config file that `docker/swarm/serverconfig-uch.sh` writes.

`VCell.install4j` has CRLF line endings. Edit it without changing them (check `git diff --stat`).

## Client feature gates

Eleven features are switched on or off in each installer's launcher `vmoptions`:

| Feature | vmoption | install4j compiler variable | site config key |
|---|---|---|---|
| Browser 3D field viewer ("View in 3D") | `-Dvcell.fieldViewer.enabled` | `fieldViewerEnabled` | `VCELL_FIELDVIEWER_ENABLED` |
| FEniCSx solver | `-Dvcell.fenics.enabled` | `fenicsEnabled` | `VCELL_FENICS_ENABLED` |
| The 3D viewer's data over `/api/v2` (FEniCSx bundles, Chombo and moving-boundary VTU, Chombo meshes) | `-Dvcell.desktop.dataV2.viewerData` | `dataV2ViewerDataEnabled` | `VCELL_DATAV2_VIEWERDATA_ENABLED` |
| Non-spatial results over `/api/v2` (ODE, stochastic, NFSim and SpringSaLaD tables, trajectories, species; NS-6) | `-Dvcell.desktop.dataV2.nonSpatial` | `dataV2NonSpatialEnabled` | `VCELL_DATAV2_NONSPATIAL_ENABLED` |
| Post-processing results over `/api/v2` (the post-processing tab, the statistics plot, VirtualFRAP import; PP-7) | `-Dvcell.desktop.dataV2.postProcessing` | `dataV2PostProcessingEnabled` | `VCELL_DATAV2_POSTPROCESSING_ENABLED` |
| Signed-in events from `/api/v2` only: the v2 event poll is the heartbeat, v0 `/events` is read only while an RPC export or background time series waits for its events (EV-1) | `-Dvcell.desktop.eventsV2` | `eventsV2Enabled` | `VCELL_EVENTS_V2_ENABLED` |
| Time series, region statistics and line scans over API v2 | `-Dvcell.desktop.dataV2.timeSeries` | `timeSeriesV2Enabled` | `VCELL_TIMESERIES_V2_ENABLED` |
| The connection's user from `/api/v2/users/me` and the power-user checks from it; the legacy `/api/v0` token only when first needed (G8, G9) | `-Dvcell.desktop.identityV2` | `identityV2Enabled` | `VCELL_IDENTITY_V2_ENABLED` |
| Exports over `/api/v2/data/exports` instead of RPC: the request, its progress and the download (streamed through the session); N5 and merged datasets stay on the old path (exports design §6) | `-Dvcell.desktop.dataV2.exports` | `dataV2ExportsEnabled` | `VCELL_DATAV2_EXPORTS_ENABLED` |
| Error reports to `POST /api/v2/support/error-reports` instead of v0 `/contactus`, signed in or not (CD-118) | `-Dvcell.desktop.errorReportsV2` | `errorReportsV2Enabled` | `VCELL_ERRORREPORTS_V2_ENABLED` |
| The species and reaction dictionary over API v2 (database-families design §2.9) | `-Dvcell.desktop.dictionaryV2` | `dictionaryV2Enabled` | `VCELL_DICTIONARY_V2_ENABLED` |

The values are fixed when the installer is built; they are not server settings.

| Site | Field viewer | FEniCSx | 3D viewer data over v2 | Non-spatial results over v2 | Post-processing results over v2 | Events from v2 only | Time series over v2 | Identity from v2 | Exports over v2 | Error reports over v2 | Dictionary over v2 |
|---|---|---|---|---|---|---|---|---|---|---|---|
| `rel` (prod) | on | on | **off** (decided Dec 22-26, before the RC) | **off** (decided Dec 22-26, before the RC) | **off** (decided Dec 22-26, before the RC) | **off** (decided Dec 22-26, before the RC) | off | **off** (decided Dec 22-26, before the RC) | **off** (decided Dec 22-26, before the RC) | **off** (decided Dec 22-26, before the RC) | off |
| `alpha` (dev) | on | on | on | on | on | on | on | on | on | on | on |
| `test` (stage) | on | on | on | on | on | on | on | on | **off** (until stage's export endpoints and mount are on; Jim, 2026-12-11) | on | on |

_Corrected 2026-12-16:_ prod's settings for the Jan 5 release are decided Dec 22-26, before the release candidate
(plan D-25 point 8, §5.1.1 fallback rule 2), not at the Dec 29 candidate itself.

The time-series and dictionary gates default to `false` (above the `case` block, in `build_installers.sh`, the Dockerfile and
`generate_installers.sh`'s fallback for a config without the key) and the `ALPHA` and `TEST` cases turn them on.

**The per-site rule is in one place: `docker/swarm/serverconfig-uch.sh`.** Nine of the eleven gates default to `true` (the time-series and dictionary gates to `false`) above
its `case $VCELL_SITE` block, and the `REL` case sets them explicitly (prod ships the field viewer and FEniCSx on from
the Jan 5, 2027 cutover, team decision 2026-12-07; the 3D viewer's data over v2 stays off for prod until the lead
architect decides it Dec 22-26, before the RC, after a soak on dev (lead architect 2026-12-09; D-25 point 8); non-spatial results over v2 likewise, NS-6;
post-processing results over v2 likewise, PP-7, decided Dec 22-26; the events switch likewise, EV-1; the identity switch likewise, G8/G9; error reports over v2
likewise, CD-118; exports over v2 off for prod and stage until Dec 22-26, Jim 2026-12-11; the dictionary until the lead architect turns it on, D-21; the lines are the prod kill switch):

```bash
	REL)
		...
		_client_fieldviewer_enabled=true; _client_fenics_enabled=true
		_client_datav2_viewerdata_enabled=false
		_client_datav2_nonspatial_enabled=false
		_client_datav2_postprocessing_enabled=false
		_client_events_v2_enabled=false
		_client_identity_v2_enabled=false
		_client_datav2_exports_enabled=false
		_client_timeseries_v2_enabled=false
		_client_errorreports_v2_enabled=false
		_client_dictionary_v2_enabled=false
	TEST)
		...
		_client_timeseries_v2_enabled=true
		_client_datav2_exports_enabled=false   # until stage's export endpoints and mount are on (Jim, 2026-12-11)
```

The value travels: `serverconfig-uch.sh` (`VCELL_*_ENABLED` in the config file) → `generate_installers.sh`
(`-e compiler_fieldViewerEnabled=... -e compiler_fenicsEnabled=... -e compiler_dataV2ViewerDataEnabled=...
-e compiler_dataV2NonSpatialEnabled=... -e compiler_dataV2PostProcessingEnabled=... -e compiler_eventsV2Enabled=...
-e compiler_identityV2Enabled=... -e compiler_dataV2ExportsEnabled=... -e compiler_timeSeriesV2Enabled=...
-e compiler_errorReportsV2Enabled=... -e compiler_dictionaryV2Enabled=...`) → `build_installers.sh` (`-D fieldViewerEnabled=...,
fenicsEnabled=...,dataV2ViewerDataEnabled=...,dataV2NonSpatialEnabled=...,dataV2PostProcessingEnabled=...,eventsV2Enabled=...,
identityV2Enabled=...,dataV2ExportsEnabled=...,timeSeriesV2Enabled=...,errorReportsV2Enabled=...,dictionaryV2Enabled=...`) → `VCell.install4j`
(`${compiler:fieldViewerEnabled}` and the others in the four launcher vmoptions blocks).

Every step falls back to the behaviour before the gate was per-site: `true` for the field viewer and FEniCSx,
`false` for the 3D viewer's data, the non-spatial results and the post-processing results over v2, for the events and
identity switches, for exports over v2, for time series over v2, for error reports over v2 and for the dictionary over
v2 (the client's own defaults). The variables are declared in `VCell.install4j`
with those values, the Dockerfile sets `compiler_*Enabled` to them, `build_installers.sh` defaults an unset or empty
value to them, and `generate_installers.sh` uses them when the config file has no such key (a config written before
the gate existed). `generate_installers.sh` stops with an error if a key holds anything but `true` or `false`, so a
typo cannot build an installer with a gate silently off or an empty `-Dvcell.fenics.enabled=`.

### Turning a feature off (or back on) for prod

1. In `docker/swarm/serverconfig-uch.sh`, set the feature's `_client_*_enabled` value in the `REL` case to `false`
   (or back to `true`). Merge it.
2. Cut a release that contains the change (`docs/RELEASING.md`, release-cut procedure).
3. Run CD-sites for `vcell_site=rel` with that release: the first run builds the installers (and rolls the server);
   after the rollout is verified, the `publish_installers_only` run publishes them to `webstart/Rel`
   (`tools/release/release-and-deploy.sh` and `tools/release/publish-installers.sh` do both). Prod releases need the
   lead architect's permission.

Only installers built after the change carry the new value. A user can also turn a feature on or off for their own
install by editing its `vmoptions` file (`-Dvcell.fieldViewer.enabled=false`,
`-Dvcell.desktop.dataV2.viewerData=true`, `-Dvcell.desktop.dataV2.nonSpatial=true`, `-Dvcell.desktop.eventsV2=true`,
`-Dvcell.desktop.errorReportsV2=true`); the client reads the file at
launch.
