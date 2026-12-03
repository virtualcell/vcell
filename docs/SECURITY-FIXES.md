# Landing a security fix

How a fix to a vulnerability lands in VCell without describing the vulnerability in public.
`virtualcell/vcell` is a public repository: every commit, branch, PR, issue, CHANGELOG line and release
note is readable by anyone the moment it is pushed or published. The practice below keeps the specifics
out of all of it.

## Where it lands

- **On `master` only.** A security fix is an ordinary change to `master`: a PR, the required checks, an
  admin merge with a merge commit, and the next release from `master` (`docs/RELEASING.md`).
- **No backport to a prod line** (`vc8.1-prod`, an older tag) unless the lead architect decides otherwise
  for that specific fix. Do not branch from a prod tag or cut a release off a prod line on your own
  initiative. If you think one is warranted, say so and let him decide.
- **Prod still needs his explicit permission** to roll, as for every release.

## What may be said in public

PR titles and descriptions, commit messages, branch names, issues, CHANGELOG entries and release notes
state **what the code now does**, in neutral terms: "bind caller-supplied values in user queries",
"check read access before returning a dataset". They never say what an attacker could do to the old
code, which versions or sites were affected, how it was found, or how long it was exposed. A CHANGELOG
`### Security` entry, when one is warranted, names the area and the fixed version and nothing more.
Old commit messages cannot be taken back, so get the wording right the first time.

## Where the specifics go

The specifics (what is vulnerable, how it is reached, severity, affected versions, when and how it was
fixed) are kept in **private notes**: a draft GitHub security advisory (repo, Security, Advisories) or the
lead architect's own notes. Not in the repo, an issue, a PR, Slack or a doc under `docs/`. Publishing an
advisory, requesting a CVE, and any disclosure are the lead architect's call.

## Review before merge

A security fix gets an **independent correctness review before it merges**: a reviewer that did not write
the change reads the diff fresh, with the failure mode in mind, and the author verifies each finding. For
work under the API v2 migration this is a round of the `refactor-review` skill (plan section 5.2). The
review comments stay as neutral as the PR.

## Checklist

1. Fix on a branch from `master`; neutral names everywhere.
2. Tests that pin the new behavior, plus a negative control that fails on the old code (run it locally;
   do not describe it in the PR).
3. Independent correctness review; fix what it finds.
4. Admin merge once the required checks are green; `gh workflow run regression.yml --ref master` after
   (`CLAUDE.md`, CI/CD).
5. Neutral CHANGELOG and release-notes wording; specifics only in the private notes.
6. Ask the lead architect before anything reaches prod.
