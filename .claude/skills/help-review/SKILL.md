---
name: help-review
description: Review recent changes to the VCell user help (vcell-client/UserDocumentation) against its style guide, find Ann Cowan's unmerged or overwritten help edits, and report suggestions for Ann. Use monthly, before a public release, or when asked to "review the help", "check the help against the style guide" or "did Ann's edits make it in".
---

# help-review

The rules are in `vcell-client/UserDocumentation/STYLE.md`. Read it first; it wins over this file.

## 1. Scope

The base is the newest "Reviewed up to" commit in `vcell-client/UserDocumentation/REVIEWS.md`.

```bash
git fetch origin
git log --no-merges --format='%h %cs %an [%(trailers:key=Co-Authored-By,valueonly,separator=;)] %s' \
  <base>..origin/master -- vcell-client/UserDocumentation
git diff --word-diff=plain <base> origin/master -- vcell-client/UserDocumentation/pages
```

If more than about 25 pages changed, take the ones with the most added words, and record in
REVIEWS.md which pages are left.

## 2. A person's work, before style

- **Unmerged:** run the command in STYLE.md, "Rules for AI assistants", rule 3. List every hit.
- **Overwritten:** for each AI commit in scope, on a page without the "AI-drafted page" note, read what
  it removed. Was each removed sentence made wrong by the software change? If not, it is a finding:
  quote the old and new text, with the commit.

## 3. Style

Read each changed page whole, as a VCell user would. For each breach of STYLE.md, record the page and
line, the rule, the text, and a suggested replacement. Also list pictures that no longer match the
text around them. Check a suggested replacement against the running client or the code: a clearer
sentence that is wrong is worse. Report what matters, not every comma.

## 4. Act

- **Page with the "AI-drafted page" note:** correct it. Keep the note.
- **Any other page:** change nothing. Put the suggestion in the pull request, as Before and After.
- Add a row to REVIEWS.md, run `HelpBookTest`, and open one pull request that asks Ann
  (`ACowan0105`) for review. Put section 2's findings first. Write it for a reader who is not a
  software developer.
- If Ann refused a suggestion before, do not repeat it. If the refusals share a reason, propose a
  change to STYLE.md.
