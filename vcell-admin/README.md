# vcell-admin

Administrative command-line tools for VCell, run as `vcell-su <command>` (`org.vcell.admin.cli.AdminCLI`).
`vcell-su help` lists every command; `vcell-su <command> --help` shows its options.

## Reclaiming orphaned simulation-result files

Use **`result-set-reclaim`**. Its full procedure and rules are in
[docs/ops/result-set-reclaim.md](../docs/ops/result-set-reclaim.md).

> The tool has **never been run against real storage or a real database**. Every run, `report` included, needs the
> lead architect's explicit approval.

```bash
# 1. report (the default mode): classify every entry; writes a TSV report + summary to -o; changes no storage
vcell-su result-set-reclaim report -o /admin/reports \
    --expect-db-url '<jdbc url printed by the tool>' --expect-db-user '<db user>' \
    --user alice --user bob

# 2. quarantine: rename the reviewed orphan candidates into <root>/.vcell-reclaim-quarantine/<run>/<user>/
vcell-su result-set-reclaim quarantine --list reviewed.tsv --user alice --confirm -o /admin/reports \
    --expect-db-url '<jdbc url>' --expect-db-user '<db user>'

# 3. check that every quarantined entry is in the manifest (read-only)
vcell-su result-set-reclaim verify --manifest /admin/reports/reclaim-manifest-<run>.tsv --user alice

# 4a. undo it
vcell-su result-set-reclaim restore --manifest /admin/reports/reclaim-manifest-<run>.tsv --user alice

# 4b. or, after the waiting period, delete what the manifest lists
vcell-su result-set-reclaim purge --manifest /admin/reports/reclaim-manifest-<run>.tsv --older-than 30 \
    --user alice --confirm
```

Only entries classified `orphan_candidate` are ever acted on. The other classes are always kept:

- `claimed`
- `ambiguous`
- `recent`
- `unclassified`
- `symlink`
- `unknown_user_dir`

Exit codes:

| Code | Meaning |
|---|---|
| 0 | success |
| 1 | an error, a skipped entry, or a `verify` discrepancy |
| 2 | a safety gate or an invalid setting aborted the run |
| 3 | report complete, but a user failed a per-user gate |

### Disabled deleters

- **`result-set-crawler --remove`** refuses. Scan-only `result-set-crawler` still runs.
- **`DBBackupAndClean delsimsdisk2`** (in vcell-server) refuses.

Both misparse old-style names and would delete live data. See
[docs/ops/result-set-crawler-safety-audit.md](../docs/ops/result-set-crawler-safety-audit.md) and
[docs/ops/result-file-naming-catalog.md](../docs/ops/result-file-naming-catalog.md).
