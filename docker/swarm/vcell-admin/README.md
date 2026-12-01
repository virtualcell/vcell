# VCell admin CLI

# To Build
install build tool **poetry**
```bash
pip install poetry
```
create local virtual environment and install package with dependencies
```bash
cd /docker/swarm/vcell-admin
poetry install
```

# Run CLI in Poetry VM (get man page)
runs module from within virtual environment
```bash
cd /docker/swarm/vcell-admin
poetry run python -m vcell_admin.cli --help
```

```text
Usage: python -m vcell_admin.cli [OPTIONS] COMMAND [ARGS]...

Options:
  --install-completion [bash|zsh|fish|powershell|pwsh]
                                  Install completion for the specified shell.
  --show-completion [bash|zsh|fish|powershell|pwsh]
                                  Show completion for the specified shell, to
                                  copy it or customize the installation.
  --help                          Show this message and exit.

Commands:
  health     site status - as formerly queried by Nagios
  killjobs   kill simulation job (from a vcell-batch container)
  logjobs    show simulation job logs (from MongoDB)
  showjobs   show all users' simulation jobs (API v2, admin)
  slurmjobs  query slurm running jobs
```

# showjobs (API v2)
`showjobs` reads `GET /api/v2/admin/simulation-jobs` and follows its `nextCursor` until the last page
or `--limit` jobs (default 500). It needs a VCell administrator's access token (an Auth0 access token
for a login linked to a user in VCell's `admins` list) in `VCELL_API_TOKEN`; it has no login flow of
its own. `--base-url` (or `VCELL_API_BASE_URL`) picks the server, default `https://vcell.cam.uchc.edu`.
```bash
export VCELL_API_TOKEN='<access token>'
poetry run python -m vcell_admin.cli showjobs --status a --site REL --from 2026-11-01T00:00:00-05:00 --limit 50
poetry run python -m vcell_admin.cli showjobs --userId 123456 --json
```
`--status` takes letters (default `wqdr`): a-all, w-waiting, q-queued, d-dispatched, r-running,
c-completed, s-stopped, f-failed. Other filters: `--simId`, `--taskId`, `--computeHost`,
`--hasData`/`--noData`, `--to`. A refused token (401), a non-administrator (403), an invalid filter
(`validation-failed`) or a refused cursor (`invalid-cursor`) is reported on stderr with exit code 1.