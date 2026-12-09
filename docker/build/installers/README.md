# Desktop installers (install4j)

`VCell.install4j` is the install4j project for the desktop client installers. It is compiled inside the
`vcell-clientgen` image (`docker/build/Dockerfile-clientgen-dev`) by `build_installers.sh`, which passes the
site's values to `install4jc` as compiler variables (`-D name=value,...`). The CD-sites workflow
(`.github/workflows/site_deploy.yml`) runs that image through `docker/swarm/generate_installers.sh`, which reads
the values from the site config file that `docker/swarm/serverconfig-uch.sh` writes.

`VCell.install4j` has CRLF line endings. Edit it without changing them (check `git diff --stat`).

## Client feature gates

Three experimental features are switched on or off in each installer's launcher `vmoptions`:

| Feature | vmoption | install4j compiler variable | site config key |
|---|---|---|---|
| Browser 3D field viewer ("View in 3D") | `-Dvcell.fieldViewer.enabled` | `fieldViewerEnabled` | `VCELL_FIELDVIEWER_ENABLED` |
| FEniCSx solver | `-Dvcell.fenics.enabled` | `fenicsEnabled` | `VCELL_FENICS_ENABLED` |
| Time series, region statistics and line scans over API v2 | `-Dvcell.desktop.dataV2.timeSeries` | `timeSeriesV2Enabled` | `VCELL_TIMESERIES_V2_ENABLED` |

The values are fixed when the installer is built; they are not server settings.

| Site | Field viewer | FEniCSx | Time series over v2 |
|---|---|---|---|
| `rel` (prod) | on | on | off |
| `alpha` (dev) | on | on | **on** |
| `test` (stage) | on | on | off |

The time-series gate defaults to `false` (above the `case` block, in `build_installers.sh`, the Dockerfile and
`generate_installers.sh`'s fallback for a config without the key) and only the `ALPHA` case turns it on.

**The per-site rule is in one place: `docker/swarm/serverconfig-uch.sh`.** Both gates default to `true` above its
`case $VCELL_SITE` block, and the `REL` case sets them explicitly (prod ships both on from the Jan 5, 2027 cutover,
team decision 2026-12-07; the line is the prod kill switch):

```bash
	REL)
		...
		_client_fieldviewer_enabled=true; _client_fenics_enabled=true
```

The value travels: `serverconfig-uch.sh` (`VCELL_*_ENABLED` in the config file) → `generate_installers.sh`
(`-e compiler_fieldViewerEnabled=... -e compiler_fenicsEnabled=...`) → `build_installers.sh`
(`-D fieldViewerEnabled=...,fenicsEnabled=...`) → `VCell.install4j` (`${compiler:fieldViewerEnabled}` in the four
launcher vmoptions blocks).

Every step falls back to `true`, the behaviour before the gates were per-site: the variables are declared in
`VCell.install4j` with value `true`, the Dockerfile sets `compiler_*Enabled=true`, `build_installers.sh` defaults an
unset or empty value to `true`, and `generate_installers.sh` uses `true` when the config file has no such key (a
config written before this change). `generate_installers.sh` stops with an error if a key holds anything but `true`
or `false`, so a typo cannot build an installer with a gate silently off or an empty `-Dvcell.fenics.enabled=`.

### Turning a feature off (or back on) for prod

1. In `docker/swarm/serverconfig-uch.sh`, set the feature's `_client_*_enabled` value in the `REL` case to `false`
   (or back to `true`). Merge it.
2. Cut a release that contains the change (`docs/RELEASING.md`, release-cut procedure).
3. Run CD-sites for `vcell_site=rel` with that release: the first run builds the installers (and rolls the server);
   after the rollout is verified, the `publish_installers_only` run publishes them to `webstart/Rel`
   (`tools/release/release-and-deploy.sh` and `tools/release/publish-installers.sh` do both). Prod releases need the
   lead architect's permission.

Only installers built after the change carry the new value. A user can also turn a feature on or off for their own
install by editing its `vmoptions` file (`-Dvcell.fieldViewer.enabled=false`); the client reads the file at launch.
