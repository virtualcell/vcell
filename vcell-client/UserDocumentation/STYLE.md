# Style guide for the VCell help

**Draft for Ann Cowan to correct.** Ann edits the VCell help and has the last word on it, and on
this guide. The rules under "Wording" and "Content" come from edits Ann made in 2026, most of them
to pages an AI assistant had written. The "Before" and "After" text is taken from those edits, shortened.
Rules marked *(proposed)* have no such edit behind them yet.

The [README](README.md) covers the mechanics: files, links, images, checks. This guide covers what
the text says. It applies to everyone, and AI assistants must follow it.

## Who reads the help

A biologist or modeler using VCell. They know their science and may be new to VCell. They have not
seen the source code and do not need to know how VCell works inside.

## Wording

**Say it literally.** No figures of speech, and no clever or dramatic sentences.

| Before | After |
|---|---|
| reactions happen when the right two sites meet | reactions happen when two binding sites approach within a binding distance with a probability determined from the specified rate constant |
| which sites are sprung together | how sites are linked together |
| when the answer depends on where things are | when the answer depends on both the sizes and locations of molecular species |
| when the membrane is doing real work | *(deleted)* |

**Claim only what is always true.** Use "may", "typically" and "currently" where they apply.

| Before | After |
|---|---|
| the geometry of the complex is the answer | the geometry of the complex may affect the system behavior |
| has the following limitations | currently imposes the following requirements and limitations |
| sites of roughly 1 to 10 nm | sites are typically 1 to 10 nm in diameter |

**Use VCell's names for things, spelled as VCell spells them.** Capitalize the parts of a model:
Physiology, Application, Structure. Use one name for one thing.

| Before | After |
|---|---|
| the model must have exactly 3 structures | the Physiology must have exactly 3 structures |
| 200 nm of cytosol and 200 nm outside | 200 nm of Intracellular and 200 nm of Extracellular |
| how often the counters are sampled | how frequently the simulation results are sampled |
| cost grows quickly with particle number | simulation time grows quickly with particle number |

**Use American spelling:** color, recognized, neighbor, behavior, modeling. "Grey" is fine.

**Use the present tense for what VCell does:** "**Duplicate** creates an exact copy", not "will
create".

## Content

**Leave out how VCell is built.** Say what the user must do, not why the code needs it.

| Before | After |
|---|---|
| ...a membrane named "Membrane". The names are not conventions - the solver input is written by looking them up. | ...a membrane named "Membrane". |
| Every site needs attributes the rest of VCell has no use for | Every site must be assigned the following attributes |

**Give defaults, limits and exceptions** beside the thing they apply to: "Initial default values are
assigned", "maximum parallel simulations is 50", "although the reverse rate may be 0".

**Say what does not work,** as well as what does: "currently, not every rule-based Physiology is
compatible with SpringSaLaD".

**Say where things are on the screen:** "the Observables Properties Pane in the bottom right of the
overall workspace".

**Explain a term where it is first used,** or link it to its entry in
[Definitions](pages/Appendix/Definitions.md): "creates a spring (i.e. bond)".

**Get the science right.** A statement about biology, physics or a numerical method needs a source:
an existing help page, a paper, or a person. If you have none, leave it out and say so in the pull
request. Do not infer science from the source code.

## Shape of a page

1. One or two sentences: what this is and what it is for.
2. What the window or panel shows, with a picture.
3. What the user can do. Start each paragraph with the action in bold: "**Delete** molecules by
   selecting the row...".

- **Keep it short** *(proposed)*. Describe the usual way to do something first. Do not list every
  button, shortcut and message; the "?" and tooltips cover those. If an edit adds more than about
  100 words to a page, ask whether the page needs them.
- **One idea per sentence** *(proposed)*. Avoid long sentences joined with semicolons, colons and
  parentheses.
- **Pictures must match the current VCell.** If a change makes a picture wrong, take a new one or
  list the picture in the pull request.

## Rules for AI assistants

1. **Read this guide and the whole page before changing it.**
2. **A page is people's work unless it carries the "AI-drafted page" note.** On such a page, change
   only the sentences that the software change made wrong. Do not reword, reorder, shorten or
   expand anything else, even to follow this guide.
3. **Look for Ann's unmerged work first.** Do not edit a page that it touches; bring that work to
   `master` first.

   ```bash
   git fetch origin
   git log --remotes=origin --not origin/master --since=2026-10-01 --author=Cowan -i --stat \
     --format='%h %cs %S %s' -- vcell-client/UserDocumentation
   ```
4. **Keep the "AI-drafted page" note on a new page.** Only a person who has checked the page
   removes it.
5. **Never settle a conflict by discarding a person's wording.** Keep theirs and correct only the
   facts, or ask.
6. **Put help changes in their own commit,** and list in the pull request each page changed, why,
   and anything you were unsure of.
7. **When Ann corrects AI-written text, learn from it.** If the correction shows a rule that is not
   here, propose adding it, with the before and after.

## Questions for Ann

- "The user can..." or "you can..."? The help uses both.
- Is "sign in" right everywhere, or "login" in some places?
- Should short dashes (" - ") introduce explanations in lists, as they do now?
- Are the two *(proposed)* rules right?
- Which existing page is the best example to copy?
